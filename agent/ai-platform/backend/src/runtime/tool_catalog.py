"""加载 Agent 的 API Catalog 与成文压缩剖面。"""

from __future__ import annotations

from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

import yaml

from src.agent.config import AgentConfig, CatalogRuntimeConfig
from src.config import get_settings
from src.utils.logging import get_logger

logger = get_logger("runtime.tool_catalog")

DRILL_TOOL_NAME = "read_tool_artifact_slice"


@dataclass
class ApiCatalogEntry:
    """单条 apiName 注册。"""

    api_name: str
    tool: str = ""
    compress: bool = False
    periods: list[str] = field(default_factory=list)
    required_any: list[str] = field(default_factory=list)
    permission: str = ""


@dataclass
class CompressProfile:
    """成文压缩剖面。"""

    profile_id: str
    api_name: str
    skill_id: str = ""
    kind: str = "list_top"
    keep_period: str = "current"
    sort_by: str = "mainSaleAmt"
    top_n: int = 10
    fields: list[str] = field(default_factory=list)
    money_fields: list[str] = field(default_factory=list)
    rate_fields: list[str] = field(default_factory=list)
    compare_on_top_rows: bool = False
    omitted_label: str = "另有 {n} 条未展开"
    index_omitted: bool = True
    optional: bool = False


@dataclass
class ToolCatalogBundle:
    """某 Agent 已加载的 Catalog + 剖面。"""

    enabled: bool = False
    agent_id: str = ""
    agent_dir: Path | None = None
    max_pack_chars: int = 8000
    drill_max_rows: int = 15
    apis: dict[str, ApiCatalogEntry] = field(default_factory=dict)
    profiles: list[CompressProfile] = field(default_factory=list)

    def api_entry(self, api_name: str) -> ApiCatalogEntry | None:
        """按 apiName 取注册项。"""
        return self.apis.get(api_name)

    def resolve_profile(self, api_name: str, skill_ids: list[str]) -> CompressProfile | None:
        """优先匹配已加载 skill，再回落仅 apiName 的默认剖面。"""
        skill_set = [sid for sid in skill_ids if sid]
        for skill_id in reversed(skill_set):
            for profile in self.profiles:
                if profile.api_name == api_name and profile.skill_id == skill_id:
                    return profile
        for profile in self.profiles:
            if profile.api_name == api_name and not profile.skill_id:
                return profile
        return None


def agent_dir_from_config(config: AgentConfig) -> Path:
    """解析 Agent 配置目录。"""
    if config.config_path:
        return Path(config.config_path).resolve().parent
    base = Path(get_settings().CONFIG_BASE_PATH)
    return (base / "agents" / (config.agent_id or config.name)).resolve()


def _load_yaml(path: Path) -> dict[str, Any]:
    if not path.is_file():
        return {}
    try:
        data = yaml.safe_load(path.read_text(encoding="utf-8")) or {}
    except (OSError, yaml.YAMLError) as exc:
        logger.warning("Failed to load catalog yaml", path=str(path), error=str(exc))
        return {}
    return data if isinstance(data, dict) else {}


def _parse_api_entry(api_name: str, raw: Any) -> ApiCatalogEntry:
    item = raw if isinstance(raw, dict) else {}
    return ApiCatalogEntry(
        api_name=api_name,
        tool=str(item.get("tool") or ""),
        compress=bool(item.get("compress", False)),
        periods=[str(p) for p in (item.get("periods") or [])],
        required_any=[str(x) for x in (item.get("required_any") or [])],
        permission=str(item.get("permission") or ""),
    )


def _parse_profile(raw: Any) -> CompressProfile | None:
    if not isinstance(raw, dict):
        return None
    match = raw.get("match") if isinstance(raw.get("match"), dict) else {}
    api_name = str(match.get("apiName") or raw.get("apiName") or "").strip()
    if not api_name:
        return None
    units = raw.get("units") if isinstance(raw.get("units"), dict) else {}
    money_fields = [str(x) for x in (raw.get("money_fields") or [])]
    rate_fields = [str(x) for x in (raw.get("rate_fields") or [])]
    if units.get("money") and not money_fields:
        money_fields = ["mainSaleAmt"]
    return CompressProfile(
        profile_id=str(raw.get("profile_id") or api_name),
        api_name=api_name,
        skill_id=str(match.get("skill_id") or raw.get("skill_id") or "").strip(),
        kind=str(raw.get("kind") or "list_top"),
        keep_period=str(raw.get("keep_period") or "current"),
        sort_by=str(raw.get("sort_by") or "mainSaleAmt"),
        top_n=int(raw.get("top_n") or 10),
        fields=[str(x) for x in (raw.get("fields") or [])],
        money_fields=money_fields,
        rate_fields=rate_fields,
        compare_on_top_rows=bool(raw.get("compare_on_top_rows", False)),
        omitted_label=str(raw.get("omitted_label") or "另有 {n} 条未展开"),
        index_omitted=bool(raw.get("index_omitted", True)),
        optional=bool(raw.get("optional", False)),
    )


def load_tool_catalog_bundle(config: AgentConfig | None) -> ToolCatalogBundle:
    """从 Agent 配置加载 Catalog；未启用时返回空 bundle。"""
    if config is None or config.runtime is None:
        return ToolCatalogBundle()
    catalog_cfg: CatalogRuntimeConfig = getattr(
        config.runtime, "catalog", CatalogRuntimeConfig()
    )
    if not catalog_cfg.enabled:
        return ToolCatalogBundle(agent_id=config.agent_id)

    agent_dir = agent_dir_from_config(config)
    api_path = agent_dir / catalog_cfg.api
    profile_path = agent_dir / catalog_cfg.compress
    api_doc = _load_yaml(api_path)
    profile_doc = _load_yaml(profile_path)

    apis: dict[str, ApiCatalogEntry] = {}
    raw_apis = api_doc.get("apis") if isinstance(api_doc.get("apis"), dict) else api_doc
    if isinstance(raw_apis, dict):
        for name, raw in raw_apis.items():
            if name in {"version", "apis"}:
                continue
            apis[str(name)] = _parse_api_entry(str(name), raw)

    profiles: list[CompressProfile] = []
    for raw in profile_doc.get("profiles") or []:
        parsed = _parse_profile(raw)
        if parsed is not None:
            profiles.append(parsed)

    bundle = ToolCatalogBundle(
        enabled=True,
        agent_id=config.agent_id,
        agent_dir=agent_dir,
        max_pack_chars=int(catalog_cfg.max_pack_chars or 8000),
        drill_max_rows=int(catalog_cfg.drill_max_rows or 15),
        apis=apis,
        profiles=profiles,
    )
    logger.info(
        "Tool catalog loaded",
        agent_id=config.agent_id,
        api_count=len(apis),
        profile_count=len(profiles),
        api_path=str(api_path),
        profile_path=str(profile_path),
    )
    return bundle
