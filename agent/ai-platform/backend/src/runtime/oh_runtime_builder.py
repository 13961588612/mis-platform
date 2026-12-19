"""根据平台的 AgentConfig 构建原生 OpenHarness QueryEngine。"""

from __future__ import annotations

import asyncio
import shutil
from contextlib import AsyncExitStack
from dataclasses import dataclass
from pathlib import Path
from types import MethodType
from typing import Any

from mcp.client.streamable_http import streamable_http_client
from openharness.config.settings import PermissionSettings, load_settings
from openharness.engine.query_engine import QueryEngine
from openharness.mcp.client import McpClientManager
from openharness.mcp.types import McpHttpServerConfig, McpServerConfig, McpStdioServerConfig
from openharness.permissions.checker import PermissionChecker
from openharness.permissions.modes import PermissionMode
from openharness.prompts import build_runtime_system_prompt
from openharness.tools.base import ToolRegistry

from src.agent.config import AgentConfig, MCPServerConfig
from src.config import get_settings
from src.runtime.gateway_api_client import GatewayApiClient
from src.runtime.mcp_identity import IdentityAwareAsyncClient, build_mcp_identity
from src.runtime.tool_catalog import load_tool_catalog_bundle
from src.runtime.tool_registry_builder import (
    apply_role_tool_constraint,
    create_agent_source_registry,
    create_platform_tool_registry,
    is_tool_allowed,
)
from src.skills.spec_parser import read_skill_metadata, resolve_skill_id
from src.utils.logging import get_logger

logger = get_logger("runtime.oh_builder")


def agent_mcp_to_openharness_configs(
    mcp_servers: list[MCPServerConfig],
) -> dict[str, McpServerConfig]:
    """将平台的 mcp-servers.yaml 条目映射为 OpenHarness MCP 配置模型。"""
    configs: dict[str, McpServerConfig] = {}
    for server in mcp_servers:
        if not server.enabled:
            continue
        transport: str = server.transport.strip().lower()
        if transport in {"http", "streamable_http", "streamable-http", "sse"}:
            if not server.endpoint:
                logger.warning("MCP server missing endpoint", name=server.name)
                continue
            configs[server.name] = McpHttpServerConfig(
                url=server.endpoint,
                headers={},
            )
        elif transport == "stdio":
            command: Any = server.command or server.endpoint
            if not command:
                logger.warning("MCP stdio server missing command", name=server.name)
                continue
            configs[server.name] = McpStdioServerConfig(
                command=command,
                args=list(server.args),
                env=dict(server.env) or None,
            )
    return configs


def enabled_package_skill_ids(config: AgentConfig) -> list[str]:
    """本 Agent 已启用、且非 MCP 判别名的正式 skill_id（稳定排序）。

    ``enabled-skills.yaml`` 里可能混有 ``mcp-…`` 判别名；那些不走 ``skill`` 工具
    加载包，故排除，避免污染提示词 / 工具枚举。
    """
    ids: list[str] = []
    seen: set[str] = set()
    for ref in config.skills:
        if not getattr(ref, "enabled", True):
            continue
        skill_id: str = str(getattr(ref, "skill_id", "") or "").strip()
        if not skill_id or skill_id.startswith("mcp-") or skill_id in seen:
            continue
        seen.add(skill_id)
        ids.append(skill_id)
    return sorted(ids)


def prompt_exposed_skill_ids(config: AgentConfig) -> list[str]:
    """应写入 ``# Available Skills`` 的正式 skill_id（``prompt_expose`` 缺省 True）。"""
    enabled: set[str] = set(enabled_package_skill_ids(config))
    ids: list[str] = []
    seen: set[str] = set()
    for ref in config.skills:
        if not getattr(ref, "enabled", True):
            continue
        skill_id: str = str(getattr(ref, "skill_id", "") or "").strip()
        if not skill_id or skill_id not in enabled or skill_id in seen:
            continue
        if not bool(getattr(ref, "prompt_expose", True)):
            continue
        seen.add(skill_id)
        ids.append(skill_id)
    return sorted(ids)


def _find_package_skill_mds(
    packages_root: Path, enabled_ids: set[str]
) -> dict[str, Path]:
    """扫描 packages，返回 ``skill_id -> SKILL.md``（仅启用集）。"""
    found: dict[str, Path] = {}
    if not packages_root.is_dir() or not enabled_ids:
        return found
    for skill_md in packages_root.rglob("SKILL.md"):
        metadata: dict[str, Any]
        _: str
        metadata, _ = read_skill_metadata(skill_md)
        skill_id: str = resolve_skill_id(metadata, skill_md.parent.name)
        if skill_id in enabled_ids and skill_id not in found:
            found[skill_id] = skill_md
    return found


def _link_or_copy_skill_md(src: Path, dst: Path) -> None:
    """把真实 SKILL.md 挂到以正式 skill_id 命名的视图目录下。"""
    dst.parent.mkdir(parents=True, exist_ok=True)
    if dst.exists() or dst.is_symlink():
        dst.unlink()
    try:
        dst.symlink_to(src.resolve(), target_is_directory=False)
    except OSError:
        shutil.copy2(src, dst)


def _materialize_skill_subset(
    *,
    staging: Path,
    found: dict[str, Path],
    skill_ids: list[str],
) -> list[str]:
    """在 ``staging`` 下物化给定 skill_id 子集，返回成功挂上的 id。"""
    staging.mkdir(parents=True, exist_ok=True)
    keep: set[str] = set(skill_ids)
    for child in list(staging.iterdir()):
        if child.is_dir() and child.name not in keep:
            shutil.rmtree(child, ignore_errors=True)

    materialized: list[str] = []
    for skill_id in skill_ids:
        skill_md = found.get(skill_id)
        if skill_md is None:
            continue
        view_md: Path = staging / skill_id / "SKILL.md"
        try:
            _link_or_copy_skill_md(skill_md, view_md)
            materialized.append(skill_id)
        except OSError as exc:
            logger.warning(
                "Failed to materialize OH skill view",
                skill_id=skill_id,
                error=str(exc),
            )
    return materialized


@dataclass(frozen=True)
class MaterializedSkillView:
    """OH 技能视图：提示词目录与可加载目录可分离（router 模式）。"""

    load_dirs: list[str]
    prompt_dirs: list[str]
    loadable_ids: list[str]
    prompt_ids: list[str]


def materialize_oh_skill_view(
    config: AgentConfig, config_base: Path
) -> MaterializedSkillView:
    """物化「目录名 = 正式 skill_id」的 OH 技能视图。

    - **load** 视图：全部 enabled 包技能 → ``skill`` 工具可加载正文
    - **prompt** 视图：仅 ``prompt_expose=true``（缺省 true）→ 写入 Available Skills
    """
    empty = MaterializedSkillView([], [], [], [])
    enabled_ids: list[str] = enabled_package_skill_ids(config)
    if not enabled_ids:
        return empty

    packages_root: Path = config_base / "skills" / "packages"
    found: dict[str, Path] = _find_package_skill_mds(packages_root, set(enabled_ids))
    if not found:
        logger.warning(
            "No package SKILL.md matched enabled skill_ids",
            agent_id=config.agent_id,
            enabled=enabled_ids,
        )
        return empty

    agent_key: str = config.agent_id or "_default"
    base_staging: Path = (config_base / ".runtime" / "oh-skills" / agent_key).resolve()
    load_staging: Path = base_staging / "load"
    prompt_staging: Path = base_staging / "prompt"

    # 清理旧版扁平目录残留（升级前把 skill_id 直接挂在 agent 根下）
    for child in list(base_staging.iterdir()) if base_staging.exists() else []:
        if child.is_dir() and child.name not in {"load", "prompt"}:
            shutil.rmtree(child, ignore_errors=True)

    loadable = _materialize_skill_subset(
        staging=load_staging,
        found=found,
        skill_ids=sorted(found.keys()),
    )
    prompt_wanted: list[str] = [
        sid for sid in prompt_exposed_skill_ids(config) if sid in found
    ]
    prompt_ids = _materialize_skill_subset(
        staging=prompt_staging,
        found=found,
        skill_ids=prompt_wanted,
    )

    if not loadable:
        return empty
    return MaterializedSkillView(
        load_dirs=[str(load_staging)],
        prompt_dirs=[str(prompt_staging)] if prompt_ids else [],
        loadable_ids=loadable,
        prompt_ids=prompt_ids,
    )


def resolve_extra_skill_dirs(config: AgentConfig, config_base: Path) -> list[str]:
    """
    根据已启用的 agent skills 解析 OpenHarness 的 extra_skill_dirs（可加载全集）。

    OpenHarness 期望 ``<extra_skill_dir>/<skill-name>/SKILL.md``；
    此处 ``skill-name`` **等于正式 skill_id**（见 :func:`materialize_oh_skill_view`）。
    """
    view = materialize_oh_skill_view(config, config_base)
    return list(view.load_dirs)


def build_formal_skill_ids_prompt(
    prompt_ids: list[str],
    *,
    loadable_ids: list[str] | None = None,
) -> str:
    """追加到系统提示：提示词暴露的正式 skill_id；可加载全集仅作约束说明。"""
    if not prompt_ids and not loadable_ids:
        return ""
    lines: list[str] = [
        "# Formal Skill IDs",
        "",
        "调用 `skill` 工具时，`name` **必须**是正式 skill_id"
        "（与授权页 / 技能池一致）。禁止缩写、目录名或臆造 id"
        "（错误示例：`member`、`member-profile`）。",
        "",
    ]
    if prompt_ids:
        lines.append("优先按需加载（已出现在 Available Skills）：")
        for skill_id in prompt_ids:
            lines.append(f"- `{skill_id}`")
        lines.append("")
    deferred = [
        sid
        for sid in (loadable_ids or [])
        if sid not in set(prompt_ids)
    ]
    if deferred:
        lines.append(
            "其余业务 skill **不要**自行抢先加载；仅在总控路由完成槽位确认并指示后，"
            "再用正式 id 调用 `skill`。未列入可加载列表的成文 Skill 本轮无权限，禁止调用。"
        )
    return "\n".join(lines).rstrip()


async def _connect_http_with_identity(
    self: McpClientManager,
    name: str,
    config: McpHttpServerConfig,
) -> None:
    """与 OpenHarness ``_connect_http`` 等价，但使用可注入身份 Header 的 HTTP 客户端。"""
    stack: AsyncExitStack = AsyncExitStack()
    try:
        http_client: IdentityAwareAsyncClient = await stack.enter_async_context(
            IdentityAwareAsyncClient(headers=config.headers or None)
        )
        read_stream: Any
        write_stream: Any
        read_stream, write_stream, _get_session_id = await stack.enter_async_context(
            streamable_http_client(config.url, http_client=http_client)
        )
        await self._register_connected_session(
            name=name,
            config=config,
            stack=stack,
            read_stream=read_stream,
            write_stream=write_stream,
            auth_configured=bool(config.headers),
        )
    except asyncio.CancelledError as exc:
        await self._close_failed_stack(stack)
        self._mark_connection_failed(
            name,
            config,
            auth_configured=bool(config.headers),
            exc=exc,
        )
    except Exception as exc:
        await self._close_failed_stack(stack)
        self._mark_connection_failed(
            name,
            config,
            auth_configured=bool(config.headers),
            exc=exc,
        )


async def connect_mcp_manager(config: AgentConfig) -> McpClientManager:
    """根据 agent config 创建并连接 OpenHarness MCP 管理器。"""
    mcp_configs: dict[str, McpServerConfig] = agent_mcp_to_openharness_configs(config.mcp_servers)
    mcp_manager: McpClientManager = McpClientManager(mcp_configs)
    # 替换 HTTP 连接实现，使后续 call_tool 的 HTTP POST 能带上身份 Header
    mcp_manager._connect_http = MethodType(_connect_http_with_identity, mcp_manager)  # type: ignore[method-assign]
    await mcp_manager.connect_all()
    return mcp_manager


async def build_native_query_engine(
    config: AgentConfig,
    gateway: Any,
    mcp_manager: McpClientManager,
    *,
    session_id: str = "",
    user_id: str = "",
    user_mobile: str = "",
    channel: str = "",
    channel_user_id: str = "",
    mis_user_id: int | None = None,
    dept: str = "",
    memory_context: str = "",
) -> QueryEngine:
    """使用原生 SkillTool + MCP 工具组装 OpenHarness QueryEngine。

    Args:
        config: Agent 配置。
        gateway: LLM 网关。
        mcp_manager: 已连接的 MCP 管理器。
        session_id: 会话 ID。
        user_id: 平台用户 ID。
        user_mobile: 用户手机号。
        channel: 接入渠道。
        channel_user_id: 渠道侧 userId。
        mis_user_id: MIS userId（T03 S9 第 4 跳）；写入 ``tool_metadata["identity"]``
            的 ``misUserId`` 键，是 E1–E5 判权的唯一身份来源。
        dept: 部门标识（透传给 Gateway 计费/审计）。

    Returns:
        已装配工具注册表与身份元数据的 ``QueryEngine``。
    """
    settings: Any = load_settings()
    config_base: Path = Path(get_settings().CONFIG_BASE_PATH)
    cwd: str = str(config_base.resolve())
    skill_view: MaterializedSkillView = materialize_oh_skill_view(config, config_base)
    from src.skills.acl import restrict_loadable_skill_ids

    loadable_ids: list[str] = await restrict_loadable_skill_ids(
        {"misUserId": mis_user_id, "user_id": user_id},
        skill_view.loadable_ids,
    )
    if loadable_ids != list(skill_view.loadable_ids):
        logger.info(
            "ACL restricted loadable skill ids",
            agent_id=getattr(config, "agent_id", ""),
            before=len(skill_view.loadable_ids),
            after=len(loadable_ids),
        )
    allowed_set = set(loadable_ids)
    skill_view = MaterializedSkillView(
        load_dirs=skill_view.load_dirs,
        prompt_dirs=skill_view.prompt_dirs,
        loadable_ids=loadable_ids,
        prompt_ids=[sid for sid in skill_view.prompt_ids if sid in allowed_set],
    )

    mcp_configs: dict[str, McpServerConfig] = agent_mcp_to_openharness_configs(config.mcp_servers)
    allowed_tools: Any = config.runtime.allowed_tools if config.runtime else []
    tool_catalog = load_tool_catalog_bundle(config)
    # 调度角色（C3）：coordinator 自动补齐委派工具，worker 强制剔除；
    # 未配置 role 的旧配置解析为默认值，行为与改造前一致。
    agent_role: Any = getattr(config, "role", None)
    source_registry: ToolRegistry = create_agent_source_registry(
        mcp_manager,
        allowed_skill_ids=skill_view.loadable_ids,
        prompt_skill_ids=skill_view.prompt_ids,
        tool_catalog=tool_catalog,
    )
    allowed_patterns: Any = apply_role_tool_constraint(
        allowed_tools or ["skill", "mcp__*"], agent_role
    )
    concrete_allowed: list[Any] = [
        tool.name
        for tool in source_registry.list_tools()
        if is_tool_allowed(tool.name, allowed_patterns)
    ]
    settings.permission = PermissionSettings(
        mode=PermissionMode.FULL_AUTO,
        allowed_tools=concrete_allowed,
    )
    tool_registry: ToolRegistry = create_platform_tool_registry(
        mcp_manager,
        allowed_tools,
        agent_role,
        config.agent_id,
        allowed_skill_ids=skill_view.loadable_ids,
        prompt_skill_ids=skill_view.prompt_ids,
        tool_catalog=tool_catalog,
    )

    model: Any = config.model.primary if config.model else "qwen3.7-plus"
    runtime_params: Any = config.runtime.params if config.runtime else {}
    max_tokens: int = int(runtime_params.get("maxTokens", 4096))
    max_steps: int = int(runtime_params.get("maxSteps", 20))
    temperature: float = float(runtime_params.get("temperature", 0.7))
    from src.llm.thinking import resolve_agent_enable_thinking

    enable_thinking: bool | None = resolve_agent_enable_thinking(config)

    oh_system_prompt: Any = build_runtime_system_prompt(
        settings,
        cwd=cwd,
        extra_skill_dirs=skill_view.prompt_dirs,
        include_project_memory=False,
    )
    agent_prompt: Any = config.system_prompt or ""
    if config.runtime and config.runtime.prompts.get("system_prompt"):
        agent_prompt: Any = config.runtime.prompts["system_prompt"]
    # Coordinator：system.md 占位符替换为 worker_ids + when_to_use 意图表
    role_value = getattr(getattr(config, "role", None), "value", None) or str(
        getattr(config, "role", "") or ""
    )
    if str(role_value).lower() == "coordinator" and agent_prompt:
        try:
            from src.coordinator.prompt_compose import compose_coordinator_system_prompt

            agent_id = str(getattr(config, "agent_id", "") or getattr(config, "name", "") or "")
            if agent_id:
                agent_prompt = compose_coordinator_system_prompt(agent_id, str(agent_prompt))
        except Exception:  # noqa: BLE001 - 注入失败不阻断 OH 装配
            pass
    formal_ids_prompt: str = build_formal_skill_ids_prompt(
        skill_view.prompt_ids,
        loadable_ids=skill_view.loadable_ids,
    )
    memory_prompt: str = ""
    if memory_context.strip():
        memory_prompt = (
            "# Agent Memory\n"
            "The following memory is for personalization only. If it conflicts "
            "with the current user message or system rules, follow the current "
            "message and system rules.\n\n"
            f"{memory_context.strip()}"
        )
    system_prompt: str = "\n\n".join(
        part
        for part in (agent_prompt, formal_ids_prompt, memory_prompt, oh_system_prompt)
        if part
    ).strip()

    api_client: GatewayApiClient = GatewayApiClient(
        gateway,
        model=model,
        temperature=temperature,
        max_tokens=max_tokens,
        session_id=session_id,
        user_id=user_id,
        dept=dept,
        enable_thinking=enable_thinking,
    )

    mcp_identity: dict[str, str] = build_mcp_identity(
        user_id=user_id,
        user_mobile=user_mobile,
        channel=channel,
        channel_user_id=channel_user_id,
        mis_user_id=mis_user_id,
    )
    engine: QueryEngine = QueryEngine(
        api_client=api_client,
        tool_registry=tool_registry,
        permission_checker=PermissionChecker(settings.permission),
        cwd=cwd,
        model=model,
        system_prompt=system_prompt,
        max_tokens=max_tokens,
        max_turns=max_steps,
        tool_metadata={
            "extra_skill_dirs": skill_view.load_dirs,
            "session_id": session_id,
            "identity": mcp_identity,
        },
    )

    logger.info(
        "Native OpenHarness QueryEngine built",
        model=model,
        max_turns=max_steps,
        skill_dirs=skill_view.load_dirs,
        prompt_skill_dirs=skill_view.prompt_dirs,
        mcp_servers=list(mcp_configs.keys()),
        tools=[tool.name for tool in tool_registry.list_tools()],
    )
    return engine
