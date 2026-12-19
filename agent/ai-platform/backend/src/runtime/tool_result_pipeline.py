"""MCP 结果管道：落盘原文、压缩成文包、按需下钻切片。"""

from __future__ import annotations

import json
import uuid
from datetime import UTC, datetime
from pathlib import Path
from typing import Any

from openharness.config.paths import get_data_dir
from openharness.tools.base import BaseTool, ToolExecutionContext, ToolResult
from pydantic import BaseModel, Field

from src.runtime.tool_catalog import DRILL_TOOL_NAME, ToolCatalogBundle
from src.runtime.tool_result_compress import (
    maybe_compress_output,
    parse_tool_payload,
)
from src.utils.logging import get_logger

logger = get_logger("runtime.tool_result_pipeline")

_PACK_LOG_LIMIT = 8000
_LOADED_SKILLS_KEY = "loaded_skill_ids"
# OpenHarness 每次工具调用都会浅拷贝 tool_metadata，写入 context.metadata
# 不会带回 QueryEngine。按 session_id 记住已加载 skill，供剖面匹配。
_SESSION_LOADED_SKILLS: dict[str, list[str]] = {}
_MAX_SESSION_SKILL_ENTRIES = 256


def artifact_dir() -> Path:
    """OpenHarness 工具原文目录。"""
    path = get_data_dir() / "tool_artifacts"
    path.mkdir(parents=True, exist_ok=True)
    return path


def format_pack_for_log(text: str, limit: int = _PACK_LOG_LIMIT) -> str:
    """把成文包格式化进日志，超长截断。"""
    cleaned = (text or "").strip()
    try:
        parsed: Any = json.loads(cleaned)
        cleaned = json.dumps(parsed, ensure_ascii=False, indent=2)
    except (json.JSONDecodeError, TypeError):
        pass
    if len(cleaned) <= limit:
        return cleaned
    return cleaned[:limit] + "…"


def persist_tool_artifact(
    raw: str,
    *,
    tool_name: str,
    session_id: str,
    api_name: str,
) -> str:
    """把 MCP 原文写入本地文件，返回 artifact_id。"""
    artifact_id = (
        f"{datetime.now(UTC).strftime('%Y%m%d-%H%M%S')}-"
        f"{uuid.uuid4().hex[:12]}"
    )
    raw_path = artifact_dir() / f"{artifact_id}.txt"
    meta_path = artifact_dir() / f"{artifact_id}.meta.json"
    raw_path.write_text(raw or "", encoding="utf-8", errors="replace")
    meta_path.write_text(
        json.dumps(
            {
                "artifactId": artifact_id,
                "tool": tool_name,
                "apiName": api_name,
                "sessionId": session_id,
                "chars": len(raw or ""),
            },
            ensure_ascii=False,
        ),
        encoding="utf-8",
    )
    return artifact_id


def _session_id(context: ToolExecutionContext) -> str:
    meta = context.metadata or {}
    return str(meta.get("session_id") or meta.get("sessionId") or "")


def _append_skill(skills: list[str], skill_id: str) -> None:
    if skill_id in skills:
        skills.remove(skill_id)
    skills.append(skill_id)


def loaded_skill_ids(context: ToolExecutionContext) -> list[str]:
    """读取本轮已加载 skill_id 列表。"""
    session_id = _session_id(context)
    if session_id and session_id in _SESSION_LOADED_SKILLS:
        return list(_SESSION_LOADED_SKILLS[session_id])
    meta = context.metadata or {}
    raw = meta.get(_LOADED_SKILLS_KEY) or []
    if isinstance(raw, list):
        return [str(x) for x in raw if str(x).strip()]
    return []


def remember_loaded_skill(context: ToolExecutionContext, skill_id: str) -> None:
    """记录刚加载的 skill，供剖面匹配。"""
    sid = (skill_id or "").strip()
    if not sid:
        return
    session_id = _session_id(context)
    if session_id:
        skills = _SESSION_LOADED_SKILLS.setdefault(session_id, [])
        _append_skill(skills, sid)
        if len(_SESSION_LOADED_SKILLS) > _MAX_SESSION_SKILL_ENTRIES:
            oldest = next(iter(_SESSION_LOADED_SKILLS))
            if oldest != session_id:
                _SESSION_LOADED_SKILLS.pop(oldest, None)
    meta = context.metadata
    if not isinstance(meta, dict):
        return
    skills = meta.setdefault(_LOADED_SKILLS_KEY, [])
    if not isinstance(skills, list):
        skills = []
        meta[_LOADED_SKILLS_KEY] = skills
    _append_skill(skills, sid)


def _api_name_from_arguments(arguments: BaseModel) -> str:
    value = getattr(arguments, "apiName", None)
    if value:
        return str(value).strip()
    if hasattr(arguments, "model_dump"):
        dumped = arguments.model_dump(mode="json", by_alias=True)
        return str(dumped.get("apiName") or dumped.get("api_name") or "").strip()
    return ""


def _params_from_arguments(arguments: BaseModel) -> dict[str, Any]:
    params = getattr(arguments, "params", None)
    if isinstance(params, dict):
        return params
    if hasattr(arguments, "model_dump"):
        dumped = arguments.model_dump(mode="json", by_alias=True)
        raw = dumped.get("params")
        if isinstance(raw, dict):
            return raw
    return {}


def validate_catalog_call(
    bundle: ToolCatalogBundle,
    *,
    tool_name: str,
    api_name: str,
    params: dict[str, Any],
) -> str | None:
    """Catalog 校验失败时返回错误文案，通过返回 None。"""
    if not api_name:
        return None
    entry = bundle.api_entry(api_name)
    if entry is None:
        return None
    if entry.tool and entry.tool not in tool_name:
        return f"apiName {api_name} 应通过 {entry.tool} 调用"
    period = str(params.get("period") or "").strip()
    if entry.periods and period and period not in entry.periods:
        return f"apiName {api_name} 不支持 period={period}"
    if entry.required_any and not any(
        params.get(key) not in (None, "", []) for key in entry.required_any
    ):
        joined = " / ".join(entry.required_any)
        return f"apiName {api_name} 必须提供 {joined} 之一"
    return None


class ToolResultPipeline(BaseTool):
    """包在 MCP 适配器外：判权之后执行，成功则落盘并压缩。"""

    def __init__(self, inner: BaseTool, bundle: ToolCatalogBundle) -> None:
        self._inner = inner
        self._bundle = bundle
        self.name = inner.name
        self.description = inner.description
        self.input_model = inner.input_model

    def is_read_only(self, arguments: BaseModel) -> bool:
        checker = getattr(self._inner, "is_read_only", None)
        if callable(checker):
            return bool(checker(arguments))
        return True

    async def execute(
        self, arguments: BaseModel, context: ToolExecutionContext
    ) -> ToolResult:
        api_name = _api_name_from_arguments(arguments)
        params = _params_from_arguments(arguments)
        error = validate_catalog_call(
            self._bundle,
            tool_name=self.name,
            api_name=api_name,
            params=params,
        )
        if error:
            return ToolResult(output=error, is_error=True)

        result = await self._inner.execute(arguments, context)
        if result.is_error or not self._bundle.enabled:
            return result

        entry = self._bundle.api_entry(api_name) if api_name else None
        if entry is None or not entry.compress:
            logger.info(
                "Tool result passthrough",
                tool=self.name,
                api_name=api_name or None,
                reason="catalog_compress_false" if entry is not None else "api_not_in_catalog",
                raw_chars=len(result.output or ""),
            )
            return result

        raw = result.output or ""
        skill_ids = loaded_skill_ids(context)
        try:
            artifact_id = persist_tool_artifact(
                raw,
                tool_name=self.name,
                session_id=_session_id(context),
                api_name=api_name,
            )
        except OSError as exc:
            logger.warning("persist tool artifact failed", error=str(exc), tool=self.name)
            return result

        packed = maybe_compress_output(
            raw,
            bundle=self._bundle,
            api_name=api_name,
            skill_ids=skill_ids,
            artifact_id=artifact_id,
        )
        pack_obj = parse_tool_payload(packed) or {}
        compressed = bool(pack_obj.get("compressed"))
        logger.info(
            "Tool result compressed",
            tool=self.name,
            api_name=api_name,
            artifact_id=artifact_id,
            session_id=_session_id(context) or None,
            skill_ids=skill_ids,
            profile_id=pack_obj.get("profileId"),
            kind=pack_obj.get("kind"),
            compressed=compressed,
            raw_chars=len(raw),
            pack_chars=len(packed),
            pack=format_pack_for_log(packed),
        )
        if not compressed:
            logger.warning(
                "Tool result compress skipped; model still sees raw MCP output",
                tool=self.name,
                api_name=api_name,
                artifact_id=artifact_id,
            )
        return ToolResult(output=packed, is_error=False, metadata=result.metadata)


class ArtifactSliceInput(BaseModel):
    """下钻切片入参。字段名保持 camelCase，与 MCP 工具入参风格一致。"""

    model_config = {"populate_by_name": True}

    artifact_id: str = Field(
        ..., alias="artifactId", description="成文包中的 artifactId"
    )
    category_id: str | None = Field(
        default=None, alias="categoryId", description="按类目 id 过滤"
    )
    category_name: str | None = Field(
        default=None, alias="categoryName", description="按类目名过滤"
    )
    rank_from: int | None = Field(
        default=None, alias="rankFrom", description="按主营排序后的起始名次，从 1 计"
    )
    rank_to: int | None = Field(default=None, alias="rankTo", description="结束名次，含")
    limit: int | None = Field(default=None, description="最多返回行数")


class ReadToolArtifactSliceTool(BaseTool):
    """按 artifactId 读取本会话原文切片。"""

    name = DRILL_TOOL_NAME
    description = (
        "读取本会话已落盘的工具原文切片。先有压缩成文包中的 artifactId。"
        "可按 categoryId / categoryName / 名次区间过滤。禁止用它扫全量明细进上下文。"
    )
    input_model = ArtifactSliceInput

    def __init__(self, bundle: ToolCatalogBundle) -> None:
        self._bundle = bundle

    def is_read_only(self, arguments: BaseModel) -> bool:
        del arguments
        return True

    async def execute(
        self, arguments: BaseModel, context: ToolExecutionContext
    ) -> ToolResult:
        artifact_id = str(
            getattr(arguments, "artifact_id", None)
            or getattr(arguments, "artifactId", "")
            or ""
        ).strip()
        if not artifact_id or "/" in artifact_id or "\\" in artifact_id:
            return ToolResult(output="artifactId 无效", is_error=True)

        meta_path = artifact_dir() / f"{artifact_id}.meta.json"
        raw_path = artifact_dir() / f"{artifact_id}.txt"
        if not raw_path.is_file() or not meta_path.is_file():
            return ToolResult(output="未找到对应原文，请重新取数", is_error=True)

        try:
            meta = json.loads(meta_path.read_text(encoding="utf-8"))
        except (OSError, json.JSONDecodeError):
            return ToolResult(output="原文索引损坏，请重新取数", is_error=True)

        session_id = _session_id(context)
        stored_session = str(meta.get("sessionId") or "")
        if session_id and stored_session and session_id != stored_session:
            return ToolResult(output="无权读取其他会话的原文", is_error=True)

        payload = parse_tool_payload(raw_path.read_text(encoding="utf-8"))
        if payload is None:
            return ToolResult(output="原文不是可切片的 JSON", is_error=True)

        items = [it for it in (payload.get("items") or []) if isinstance(it, dict)]
        current = [
            it
            for it in items
            if str((it.get("time") or {}).get("role") or "current").lower()
            in {"", "current"}
        ] or items

        category_id = str(
            getattr(arguments, "category_id", None)
            or getattr(arguments, "categoryId", "")
            or ""
        ).strip()
        category_name = str(
            getattr(arguments, "category_name", None)
            or getattr(arguments, "categoryName", "")
            or ""
        ).strip()
        if category_id:
            current = [it for it in current if str(it.get("categoryId") or "") == category_id]
        if category_name:
            current = [
                it for it in current if str(it.get("categoryName") or "") == category_name
            ]

        current = sorted(
            current,
            key=lambda it: float(it.get("mainSaleAmt") or 0),
            reverse=True,
        )
        rank_from = getattr(arguments, "rank_from", None)
        if rank_from is None:
            rank_from = getattr(arguments, "rankFrom", None)
        rank_to = getattr(arguments, "rank_to", None)
        if rank_to is None:
            rank_to = getattr(arguments, "rankTo", None)
        if rank_from or rank_to:
            start = max(int(rank_from or 1), 1) - 1
            end = int(rank_to or len(current))
            current = current[start:end]

        limit = int(getattr(arguments, "limit", None) or self._bundle.drill_max_rows)
        limit = max(1, min(limit, self._bundle.drill_max_rows))
        sliced = current[:limit]
        pack = {
            "compressed": True,
            "kind": "artifact_slice",
            "artifactId": artifact_id,
            "apiName": meta.get("apiName"),
            "rowCount": len(sliced),
            "matched": len(current),
            "rows": sliced,
            "notice": (payload.get("meta") or {}).get("notice")
            if isinstance(payload.get("meta"), dict)
            else None,
        }
        output = json.dumps(pack, ensure_ascii=False)
        logger.info(
            "Tool artifact slice read",
            artifact_id=artifact_id,
            api_name=meta.get("apiName"),
            session_id=session_id or None,
            row_count=len(sliced),
            matched=len(current),
            pack=format_pack_for_log(output),
        )
        return ToolResult(output=output)
