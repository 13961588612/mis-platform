"""Session API 路由 — 会话生命周期和消息处理。

运行时端点（既有）：
- POST   /api/v1/sessions                 — 创建新会话
- GET    /api/v1/sessions/{session_id}    — 获取会话详情
- DELETE /api/v1/sessions/{session_id}    — 关闭 / 删除会话
- POST   /api/v1/sessions/{session_id}/messages — 发送消息（非流式）
- POST   /api/v1/sessions/{session_id}/transcript — 只落库追加消息（不跑 Agent）
- POST   /api/v1/sessions/{session_id}/feedback — 对助手回答点赞 / 吐槽
- GET    /api/v1/sessions/{session_id}/messages — 获取会话消息
- POST   /api/v1/sessions/route           — 路由请求（AgentRouter）

运营端点（T04 #27–#31，本次新增）：
- GET    /api/v1/sessions                 — #27 会话列表（分页 + 过滤）
- POST   /api/v1/sessions/batch-delete    — #31 批量删除会话

读路径一律走 PostgreSQL（``agent_session`` / ``agent_session_message``）：
Redis 没有分页 / 范围过滤能力，``KEYS`` 扫描在生产是禁用项。
PG 查不到时会自动回落 Redis，保证「刚建的会话点不开详情」不会发生。
"""

from __future__ import annotations

import uuid
from datetime import UTC, datetime
from typing import Any

from fastapi import APIRouter, Depends, Header, Query, status
from pydantic import BaseModel, Field

from src.agent.manager import AgentInstance
from src.agent.session import SessionManager
from src.agent.session_store import (
    WIRE_CHANNELS,
    FeedbackPage,
    FeedbackQuery,
    MessagePage,
    SessionListQuery,
    SessionPage,
)
from src.agent.session_timing import RedisTimingStore
from src.api.deps import (
    _prepare_acl_context,
    get_agent_manager_dep,
    get_agent_router_dep,
    get_current_user,
    get_optional_current_user,
    get_session_manager_dep,
    get_trace_id,
    resolve_request_mis_user_id,
)
from src.api.response import error_response, success
from src.cluster.session_lock import get_shared_redis_session_lock
from src.config import get_settings
from src.coordinator.catalog import ADMIN_HELPER_AGENT_IDS
from src.models.agent_feedback import (
    FEEDBACK_RATING_DOWN,
    FEEDBACK_RATING_UP,
    FEEDBACK_STATUS_HANDLED,
    FEEDBACK_STATUS_IGNORED,
    FEEDBACK_STATUS_PENDING,
)
from src.router.agent_router import AgentRouter
from src.router.models import RouteResult, UserRequest
from src.skills.acl import SkillAclDenied, get_skill_acl_guard
from src.utils.exceptions import (
    AgentNotFoundError,
    FeedbackNotFoundError,
    FeedbackStatusIllegalError,
    SessionNotFoundError,
)
from src.utils.logging import get_logger

logger = get_logger("api.routes.session")

router = APIRouter(prefix="/sessions", tags=["sessions"])

#: 列表接口单页上限。防止前端传 page_size=100000 把 PG 拖死。
MAX_PAGE_SIZE: int = 200

#: 单次批量删除的会话数上限。
MAX_BATCH_DELETE: int = 200

#: 单次批量标记的反馈数上限（CF-03，与设计 §3.4 一致）。
MAX_BATCH_FEEDBACK: int = 200


def _parse_iso_datetime(value: str | None, field_name: str) -> datetime | None:
    """把前端传来的 ISO 时间串解析成带时区的 datetime。

    前端用 ``Date.toISOString()`` 生成，形如 ``2025-07-01T00:00:00.000Z``。
    Python 3.10 的 ``fromisoformat`` 不认结尾的 ``Z``，这里统一换成 ``+00:00``；
    解析出来还是 naive 的（前端也可能传不带时区的本地串）就补 UTC，
    否则和 ``TIMESTAMPTZ`` 列比较时会被按服务器时区解释，产生 8 小时偏移。

    Args:
        value: ISO 时间字符串，可能为 ``None`` 或空串。
        field_name: 字段名，用于报错信息。

    Returns:
        带时区的 datetime；入参为空时返回 ``None``。

    Raises:
        ValueError: 字符串无法解析为时间。
    """
    if value is None:
        return None
    text: str = value.strip()
    if not text:
        return None
    normalized: str = text[:-1] + "+00:00" if text.endswith("Z") else text
    try:
        parsed: datetime = datetime.fromisoformat(normalized)
    except ValueError as exc:
        raise ValueError(f"Invalid datetime for '{field_name}': {value}") from exc
    if parsed.tzinfo is None:
        parsed = parsed.replace(tzinfo=UTC)
    return parsed


class BatchDeleteSessionsRequest(BaseModel):
    """#31 批量删除会话的请求体。

    字段名 ``ids`` 与前端 ``batchDeleteSessions`` 的 ``{ ids }`` 一致。
    """

    ids: list[str] = Field(default_factory=list, description="待删除的 session_id 列表")


class FeedbackProcessRequest(BaseModel):
    """CF-03 单条反馈标记处理的请求体。

    字段名与前端 ``processAgentFeedback`` 的 ``{ status, note? }`` 一致。
    """

    status: str = Field(..., description="handled 已处理 / ignored 已忽略")
    note: str | None = Field(default=None, max_length=500, description="处理备注")


class BatchFeedbackProcessRequest(BaseModel):
    """CF-03 批量反馈标记处理的请求体。

    字段名 ``ids`` 与前端 ``batchProcessAgentFeedback`` 的 ``{ ids, status, note? }`` 一致。
    """

    ids: list[int] = Field(default_factory=list, description="反馈行主键列表")
    status: str = Field(..., description="handled 已处理 / ignored 已忽略")
    note: str | None = Field(default=None, max_length=500, description="处理备注")


# ===== 请求/响应模型 =====


class CreateSessionRequest(BaseModel):
    """创建新会话的请求体。"""

    agent_id: str = Field(..., description="绑定到此会话的 Agent ID")
    user_id: str = Field(..., description="用户标识符")
    channel: str = Field(default="web", description="来源渠道：web | wecom_h5 | wecom_bot")
    runtime_type: str = Field(default="openharness")
    user_mobile: str = Field(default="", description="用户手机号（透传至 MCP identity）")
    channel_user_id: str = Field(default="", description="渠道侧 userId（透传至 MCP identity）")
    user_name: str = Field(default="", description="用户展示名（运营台 Web 由 BFF 注入）")


class SendMessageRequest(BaseModel):
    """在会话中发送消息的请求体。"""

    content: str = Field(..., description="消息内容")
    role: str = Field(default="user", description="消息角色：user | system")
    metadata: dict[str, Any] = Field(default_factory=dict)


class TranscriptMessageItem(BaseModel):
    """只落库、不跑 Agent 的单条会话消息。"""

    role: str = Field(..., description="user | assistant | system")
    content: str = Field(..., description="消息正文")
    metadata: dict[str, Any] = Field(default_factory=dict)
    message_id: str | None = Field(default=None, description="可选消息 UUID")


class AppendTranscriptRequest(BaseModel):
    """追加会话 transcript（模板报告模拟结果等旁路写入）。"""

    messages: list[TranscriptMessageItem] = Field(
        ...,
        min_length=1,
        max_length=20,
        description="按序追加的消息列表",
    )
    agent_id: str = Field(
        default="mis-copilot",
        description="会话不存在时 ensure 用的 Agent（前端本地 sid 尚未经 WS 建会话）",
    )
    channel: str = Field(default="web", description="ensure 时的渠道")


class RouteRequest(BaseModel):
    """通过 AgentRouter 路由用户请求的请求体。"""

    text: str = Field(..., description="用户输入文本")
    user_id: str = Field(..., description="用户标识符")
    session_id: str = Field(..., description="会话标识符")
    channel: str = Field(default="web")
    department: str = Field(default="")
    metadata: dict[str, Any] = Field(default_factory=dict)


class SessionResponse(BaseModel):
    """会话详情响应（与前端 ``Session`` 契约对齐）。

    ``status`` / ``runtime_type`` 是契约外的附加字段，供运营排障用；
    TypeScript 侧多出的键无害。
    """

    session_id: str
    agent_id: str
    agent_name: str | None = None
    channel: str
    user_id: str | None = None
    user_name: str | None = None
    title: str | None = None
    status: str = "active"
    runtime_type: str | None = None
    message_count: int = 0
    created_at: str
    updated_at: str


class MessageResponse(BaseModel):
    """会话中的一条消息（与前端 ``SessionMessage`` 契约对齐）。

    字段名是 ``timestamp`` / ``metadata``（**不是** ``created_at`` / ``meta``），
    改名会让 ``agent-message-stream.tsx`` 的时间戳与 metadata 展开区直接失效。
    """

    id: str
    session_id: str = ""
    role: str
    content: str
    metadata: dict[str, Any] = Field(default_factory=dict)
    timestamp: str


class MessageFeedbackRequest(BaseModel):
    """对助手回答点赞 / 吐槽。

    前端流式气泡的 ``id`` 与后端 ``Message.id`` 不是同一套，所以
    ``message_id`` 可选；用 ``content`` 对齐那一条回答，都缺则落到最近助手消息。
    """

    rating: str = Field(..., description="up 点赞 / down 吐槽")
    comment: str = Field(default="", max_length=500, description="吐槽说明；点赞可空")
    message_id: str | None = Field(default=None, description="后端消息 UUID")
    content: str | None = Field(default=None, description="助手正文，用于对齐前端气泡")


def _identity_keys(user: dict[str, Any]) -> set[str]:
    """收集当前登录身份可能出现在 ``session.user_id`` 上的键。

    Copilot H5 建会话用 JWT 的 ``userId``/``sub``，MIS 验签后的
    ``UserContext.user_id`` 却是 ``employeeId``，两边对不上会让点赞 404。
    所以把 user_id / employeeId / mis_user_id 都收进来比对。
    """
    keys: set[str] = set()

    def add(value: Any) -> None:
        text = str(value).strip() if value is not None else ""
        if text and text.lower() not in {"none", "null"}:
            keys.add(text)

    add(user.get("user_id"))
    add(user.get("username"))
    add(user.get("mis_user_id"))
    profile = user.get("profile") if isinstance(user.get("profile"), dict) else {}
    for key in ("user_id", "employeeId", "employee_id", "mis_user_id", "sub"):
        add(profile.get(key))
    return keys


def _session_owned_by(session: Any, user: dict[str, Any]) -> bool:
    """当前登录用户是否拥有该会话（不匹配按不存在处理，避免泄露）。"""
    keys = _identity_keys(user)
    sid = str(getattr(session, "user_id", "") or "").strip()
    if sid and sid in keys:
        return True
    session_mis = getattr(session, "mis_user_id", None)
    return session_mis is not None and str(session_mis).strip() in keys


def _session_record_owned_by(record: dict[str, Any] | None, user: dict[str, Any]) -> bool:
    """字典形态会话（#28 get_session_record）是否属当前用户。"""
    if not record:
        return False
    keys = _identity_keys(user)
    sid = str(record.get("user_id") or "").strip()
    if sid and sid in keys:
        return True
    mis = record.get("mis_user_id")
    return mis is not None and str(mis).strip() in keys


def _is_session_scope_all(scope_header: str | None) -> bool:
    """BFF 透传 ``X-Mis-Session-Scope: all`` 时允许运营看/删全部。"""
    return (scope_header or "").strip().lower() == "all"


def _primary_user_id(user: dict[str, Any]) -> str | None:
    """列表强制本人时优先用的 user_id（与 Copilot 建会话一致：JWT sub / userId）。"""
    keys = _identity_keys(user)
    profile = user.get("profile") if isinstance(user.get("profile"), dict) else {}
    for key in ("mis_user_id", "user_id", "sub"):
        raw = profile.get(key) if key in profile else user.get(key)
        text = str(raw).strip() if raw is not None else ""
        if text and text in keys:
            return text
    return next(iter(keys), None)


def _require_owned_session_or_404(
    session: Any,
    user: dict[str, Any],
    session_id: str,
    *,
    scope_all: bool,
) -> dict[str, Any] | None:
    """非 all 范围时校验归属；失败返回 404 信封，成功返回 None。"""
    if scope_all:
        return None
    if session is None or not _session_owned_by(session, user):
        return error_response(
            9000, f"Session not found: {session_id}", status.HTTP_404_NOT_FOUND
        )
    return None


def _operator_identity(
    user: dict[str, Any],
    x_user_id: str,
    x_username: str,
) -> tuple[str | None, str | None]:
    """从透传头 + 登录身份提取运营操作人（``handler_id`` / ``handler_name``，CF-03）。

    BFF 的 ``AgentOpsTransport`` 会注入 ``X-User-Id`` / ``X-Username`` 头，
    **优先**采用（与设计「操作人从透传头取」一致）；缺失时回落到
    ``get_current_user`` 的 MIS 身份（``profile.mis_user_id`` / ``username``）。

    Args:
        user: :func:`get_current_user` 返回的身份字典。
        x_user_id: ``X-User-Id`` 头原始值（可能为空串）。
        x_username: ``X-Username`` 头原始值（可能为空串）。

    Returns:
        ``(handler_id, handler_name)`` 二元组；均可能为 ``None``。
    """
    header_id: str = (x_user_id or "").strip()
    header_name: str = (x_username or "").strip()
    if header_id:
        return header_id, header_name or None

    profile = user.get("profile") if isinstance(user.get("profile"), dict) else {}
    handler_id = profile.get("mis_user_id") or user.get("mis_user_id") or user.get("user_id")
    handler_name = (
        user.get("display_name")
        or user.get("username")
        or (str(handler_id) if handler_id is not None else None)
    )
    return (
        str(handler_id) if handler_id is not None else None,
        str(handler_name) if handler_name else None,
    )


# ===== 运营端点（T04 #27 / #31）=====
#
# 声明顺序有讲究：``POST /batch-delete`` 必须排在任何 ``POST /{...}`` 形式的
# 路由之前，否则 FastAPI 会把字面量 "batch-delete" 当成路径参数吃掉。
# 当前文件里没有 ``POST /{session_id}``，但把它放在最前面能避免后人新增时踩坑。


@router.get("")
async def list_sessions(
    page: int = Query(default=1, ge=1, description="页码，从 1 开始"),
    page_size: int = Query(
        default=20, ge=1, le=MAX_PAGE_SIZE, description="每页条数", alias="page_size"
    ),
    agent_id: str | None = Query(default=None, description="按 Agent 过滤"),
    channel: str | None = Query(
        default=None, description="按渠道过滤：web | wecom | api | unknown"
    ),
    user_id: str | None = Query(default=None, description="按用户过滤"),
    keyword: str | None = Query(
        default=None, description="关键字，匹配标题 / session_id / user_id"
    ),
    time_from: str | None = Query(
        default=None, alias="from", description="更新时间下界（ISO 8601）"
    ),
    time_to: str | None = Query(
        default=None, alias="to", description="更新时间上界（ISO 8601）"
    ),
    include_empty: bool = Query(
        default=False,
        description="为 true 时包含 message_count=0 的空会话；默认隐藏",
    ),
    include_worker_sessions: bool = Query(
        default=False,
        description="为 true 时包含 Worker 子会话与 mis_bff 旁路孤儿；默认隐藏",
    ),
    session_manager: SessionManager = Depends(get_session_manager_dep),
    current_user: dict[str, Any] = Depends(get_current_user),
    x_mis_session_scope: str | None = Header(default=None, alias="X-Mis-Session-Scope"),
) -> dict[str, Any]:
    """#27 会话列表：分页 + 按 Agent / 渠道 / 用户 / 关键字 / 更新时间过滤。

    数据来自 PostgreSQL ``agent_session``（Redis 无分页与范围查询能力）。
    查询参数名与前端 ``SessionQuery`` 完全一致，其中 ``from`` 是 Python 关键字，
    故用 ``alias`` 映射到 ``time_from``。``from``/``to`` 按 ``updated_at`` 过滤。
    默认不返回无消息空会话，也不返回 Worker/旁路子会话。

    无 ``X-Mis-Session-Scope: all`` 时强制 ``user_id`` 为当前登录身份（纵深防御）。

    Returns:
        ``AgentPage<Session>`` 形状：``{items, total, page, page_size}``。
    """
    try:
        parsed_from = _parse_iso_datetime(time_from, "from")
        parsed_to = _parse_iso_datetime(time_to, "to")
    except ValueError as exc:
        return error_response(4000, str(exc), status.HTTP_400_BAD_REQUEST)

    normalized_channel: str | None = None
    if channel:
        candidate: str = channel.strip().lower()
        # 'all' 前端本来就不会发；这里再挡一层，避免把它当成真渠道查出空列表。
        if candidate and candidate != "all":
            if candidate not in WIRE_CHANNELS:
                return error_response(
                    4000,
                    f"Unsupported channel: {channel}",
                    status.HTTP_400_BAD_REQUEST,
                )
            normalized_channel = candidate

    effective_user_id = (user_id or "").strip() or None
    if not _is_session_scope_all(x_mis_session_scope):
        pinned = _primary_user_id(current_user)
        if not pinned:
            return error_response(40100, "未认证", status.HTTP_401_UNAUTHORIZED)
        effective_user_id = pinned

    query: SessionListQuery = SessionListQuery(
        page=page,
        page_size=page_size,
        agent_id=(agent_id or "").strip() or None,
        channel=normalized_channel,
        user_id=effective_user_id,
        keyword=(keyword or "").strip() or None,
        time_from=parsed_from,
        time_to=parsed_to,
        min_message_count=0 if include_empty else 1,
        include_worker_sessions=bool(include_worker_sessions),
    )

    try:
        result: SessionPage = await session_manager.list_sessions(query)
        return success(data=result.to_wire())
    except Exception as exc:  # noqa: BLE001
        logger.error("Failed to list sessions", error=str(exc))
        return error_response(9001, str(exc), status.HTTP_500_INTERNAL_SERVER_ERROR)


@router.post("/batch-delete")
async def batch_delete_sessions(
    req: BatchDeleteSessionsRequest,
    session_manager: SessionManager = Depends(get_session_manager_dep),
    current_user: dict[str, Any] = Depends(get_current_user),
    x_mis_session_scope: str | None = Header(default=None, alias="X-Mis-Session-Scope"),
) -> dict[str, Any]:
    """#31 批量删除会话（PG 软删除 + Redis 热数据清理）。

    去重后执行，返回实际删除条数。请求里含不存在的 ID **不算错误**——
    批量删除的语义是「让这些 ID 消失」，已经不在了就是达成目标；
    为个别脏 ID 整批失败只会让运营反复重试。

    无 ``X-Mis-Session-Scope: all`` 时只删本人会话。

    Returns:
        ``{"deleted": <实际软删除行数>, "requested": <去重后请求条数>}``。
    """
    unique_ids: list[str] = []
    seen: set[str] = set()
    for raw_id in req.ids:
        candidate: str = (raw_id or "").strip()
        if candidate and candidate not in seen:
            seen.add(candidate)
            unique_ids.append(candidate)

    if not unique_ids:
        return error_response(4000, "ids must not be empty", status.HTTP_400_BAD_REQUEST)
    if len(unique_ids) > MAX_BATCH_DELETE:
        return error_response(
            4000,
            f"Too many ids: {len(unique_ids)} > {MAX_BATCH_DELETE}",
            status.HTTP_400_BAD_REQUEST,
        )

    scope_all = _is_session_scope_all(x_mis_session_scope)
    deletable: list[str] = unique_ids
    if not scope_all:
        deletable = []
        for sid in unique_ids:
            try:
                session = await session_manager.get_session(sid)
            except SessionNotFoundError:
                continue
            except Exception:  # noqa: BLE001
                continue
            if _session_owned_by(session, current_user):
                deletable.append(sid)
        if not deletable:
            return success(
                data={"deleted": 0, "requested": len(unique_ids)},
                message="Sessions deleted",
            )

    try:
        deleted: int = await session_manager.delete_sessions(deletable)
        return success(
            data={"deleted": deleted, "requested": len(unique_ids)},
            message="Sessions deleted",
        )
    except Exception as exc:  # noqa: BLE001
        logger.error("Failed to batch delete sessions", error=str(exc))
        return error_response(9001, str(exc), status.HTTP_500_INTERNAL_SERVER_ERROR)


# ===== 会话反馈运营端点（CF-01 / CF-03 / CF-05）=====
#
# 声明顺序有讲究：``GET /feedback`` 字面量必须排在 ``GET /{session_id}`` 之前，
# 否则 FastAPI 会把 "feedback" 当成路径参数吃掉（与 ``batch-delete`` 同款约束）。
# 四个端点统一走 PG ``agent_feedback`` 表（运营读侧权威）。


@router.get("/feedback")
async def list_feedback(
    page: int = Query(default=1, ge=1, description="页码，从 1 开始"),
    page_size: int = Query(
        default=20, ge=1, le=MAX_PAGE_SIZE, description="每页条数", alias="page_size"
    ),
    rating: str | None = Query(default=None, description="按评价过滤：up / down"),
    comment_only: bool = Query(
        default=False, description="只看带说明的吐槽（comment 非空）"
    ),
    agent_id: str | None = Query(default=None, description="按 Agent 过滤"),
    channel: str | None = Query(
        default=None, description="按渠道过滤：web | wecom | api | unknown"
    ),
    time_from: str | None = Query(
        default=None, alias="from", description="创建时间下界（ISO 8601）"
    ),
    time_to: str | None = Query(
        default=None, alias="to", description="创建时间上界（ISO 8601）"
    ),
    keyword: str | None = Query(default=None, description="关键字，匹配吐槽说明"),
    process_status: str | None = Query(
        default=None, alias="status", description="按处理状态过滤：pending / handled / ignored"
    ),
    session_manager: SessionManager = Depends(get_session_manager_dep),
    _user: dict[str, Any] = Depends(get_current_user),
) -> dict[str, Any]:
    """CF-01 会话反馈列表：分页 + rating/comment_only/agent_id/channel/from/to/keyword/status 过滤。

    默认排序「吐槽且带说明优先，再按创建时间倒序」——运营最需要优先跟进的负面反馈
    排在最前。``answer_brief`` 由后端按 message_id 截断填充（≤60 字）。

    Returns:
        ``AgentPage<AgentFeedbackItem>`` 形状：``{items, total, page, page_size}``。
    """
    try:
        parsed_from = _parse_iso_datetime(time_from, "from")
        parsed_to = _parse_iso_datetime(time_to, "to")
    except ValueError as exc:
        return error_response(4000, str(exc), status.HTTP_400_BAD_REQUEST)

    normalized_channel: str | None = None
    if channel:
        candidate: str = channel.strip().lower()
        if candidate and candidate != "all":
            if candidate not in WIRE_CHANNELS:
                return error_response(
                    4000,
                    f"Unsupported channel: {channel}",
                    status.HTTP_400_BAD_REQUEST,
                )
            normalized_channel = candidate

    normalized_rating: str | None = None
    if rating:
        candidate_rating: str = rating.strip().lower()
        if candidate_rating not in {FEEDBACK_RATING_UP, FEEDBACK_RATING_DOWN}:
            return error_response(
                4000,
                f"Unsupported rating: {rating}",
                status.HTTP_400_BAD_REQUEST,
            )
        normalized_rating = candidate_rating

    normalized_status: str | None = None
    if process_status:
        candidate_status: str = process_status.strip().lower()
        if candidate_status not in {
            FEEDBACK_STATUS_PENDING,
            FEEDBACK_STATUS_HANDLED,
            FEEDBACK_STATUS_IGNORED,
        }:
            return error_response(
                4000,
                f"Unsupported status: {process_status}",
                status.HTTP_400_BAD_REQUEST,
            )
        normalized_status = candidate_status

    query: FeedbackQuery = FeedbackQuery(
        page=page,
        page_size=page_size,
        rating=normalized_rating,
        comment_only=comment_only,
        agent_id=(agent_id or "").strip() or None,
        channel=normalized_channel,
        time_from=parsed_from,
        time_to=parsed_to,
        keyword=(keyword or "").strip() or None,
        status=normalized_status,
    )

    try:
        result: FeedbackPage = await session_manager.list_feedback(query)
        return success(data=result.to_wire())
    except Exception as exc:  # noqa: BLE001
        logger.error("Failed to list feedback", error=str(exc))
        return error_response(9001, str(exc), status.HTTP_500_INTERNAL_SERVER_ERROR)


@router.get("/feedback/stats")
async def get_feedback_stats(
    agent_id: str | None = Query(default=None, description="按 Agent 过滤"),
    channel: str | None = Query(
        default=None, description="按渠道过滤：web | wecom | api | unknown"
    ),
    time_from: str | None = Query(
        default=None, alias="from", description="创建时间下界（ISO 8601）"
    ),
    time_to: str | None = Query(
        default=None, alias="to", description="创建时间上界（ISO 8601）"
    ),
    session_manager: SessionManager = Depends(get_session_manager_dep),
    _user: dict[str, Any] = Depends(get_current_user),
) -> dict[str, Any]:
    """CF-05 会话反馈统计：基础计数 + 按 Agent + 按日趋势。

    Returns:
        ``AgentFeedbackStats`` 契约：``{total, up, down, up_rate, down_rate,
        pending, by_agent, by_day}``。
    """
    try:
        parsed_from = _parse_iso_datetime(time_from, "from")
        parsed_to = _parse_iso_datetime(time_to, "to")
    except ValueError as exc:
        return error_response(4000, str(exc), status.HTTP_400_BAD_REQUEST)

    normalized_channel: str | None = None
    if channel:
        candidate: str = channel.strip().lower()
        if candidate and candidate != "all":
            if candidate not in WIRE_CHANNELS:
                return error_response(
                    4000,
                    f"Unsupported channel: {channel}",
                    status.HTTP_400_BAD_REQUEST,
                )
            normalized_channel = candidate

    try:
        data = await session_manager.feedback_stats(
            agent_id=(agent_id or "").strip() or None,
            channel=normalized_channel,
            time_from=parsed_from,
            time_to=parsed_to,
        )
        return success(data=data)
    except Exception as exc:  # noqa: BLE001
        logger.error("Failed to get feedback stats", error=str(exc))
        return error_response(9001, str(exc), status.HTTP_500_INTERNAL_SERVER_ERROR)


@router.post("/feedback/{feedback_id}/process")
async def process_feedback(
    feedback_id: int,
    req: FeedbackProcessRequest,
    session_manager: SessionManager = Depends(get_session_manager_dep),
    current_user: dict[str, Any] = Depends(get_current_user),
    x_user_id: str = Header(default="", alias="X-User-Id"),
    x_username: str = Header(default="", alias="X-Username"),
) -> dict[str, Any]:
    """CF-03 单条标记处理：pending → handled / ignored（单向终态）。

    操作人从透传头（``X-User-Id`` / ``X-Username``）取，缺失回落登录身份。

    Returns:
        更新后的反馈行 wire dict。
    """
    handler_id, handler_name = _operator_identity(current_user, x_user_id, x_username)
    try:
        data = await session_manager.process_feedback(
            feedback_id=feedback_id,
            status=req.status,
            handler_id=handler_id,
            handler_name=handler_name,
            note=req.note,
        )
        return success(data=data, message="反馈已处理")
    except FeedbackNotFoundError as exc:
        return error_response(exc.code, exc.message, status.HTTP_404_NOT_FOUND)
    except FeedbackStatusIllegalError as exc:
        return error_response(exc.code, exc.message, status.HTTP_400_BAD_REQUEST)
    except Exception as exc:  # noqa: BLE001
        logger.error(
            "Failed to process feedback",
            error=str(exc),
            feedback_id=feedback_id,
        )
        return error_response(9001, str(exc), status.HTTP_500_INTERNAL_SERVER_ERROR)


@router.post("/feedback/batch-process")
async def batch_process_feedback(
    req: BatchFeedbackProcessRequest,
    session_manager: SessionManager = Depends(get_session_manager_dep),
    current_user: dict[str, Any] = Depends(get_current_user),
    x_user_id: str = Header(default="", alias="X-User-Id"),
    x_username: str = Header(default="", alias="X-Username"),
) -> dict[str, Any]:
    """CF-03 批量标记处理：只更新 status=pending 的行，单次上限 200。

    去重后执行，返回实际更新条数。请求里含终态 / 不存在的 ID **不算错误**——
    批量标记的语义是「让这些反馈不再待处理」，已经处理过就是达成目标。

    Returns:
        ``{"processed": <实际更新行数>, "requested": <去重后请求条数>}``。
    """
    unique_ids: list[int] = list(dict.fromkeys(int(i) for i in req.ids))
    if not unique_ids:
        return error_response(4000, "ids must not be empty", status.HTTP_400_BAD_REQUEST)
    if len(unique_ids) > MAX_BATCH_FEEDBACK:
        return error_response(
            4000,
            f"Too many ids: {len(unique_ids)} > {MAX_BATCH_FEEDBACK}",
            status.HTTP_400_BAD_REQUEST,
        )

    handler_id, handler_name = _operator_identity(current_user, x_user_id, x_username)
    try:
        processed: int = await session_manager.batch_process_feedback(
            feedback_ids=unique_ids,
            status=req.status,
            handler_id=handler_id,
            handler_name=handler_name,
            note=req.note,
        )
        return success(
            data={"processed": processed, "requested": len(unique_ids)},
            message="批量处理完成",
        )
    except FeedbackStatusIllegalError as exc:
        return error_response(exc.code, exc.message, status.HTTP_400_BAD_REQUEST)
    except Exception as exc:  # noqa: BLE001
        logger.error("Failed to batch process feedback", error=str(exc))
        return error_response(9001, str(exc), status.HTTP_500_INTERNAL_SERVER_ERROR)


# ===== 会话耗时（A-5 / A-6，T01）=====
#
# 只读 Redis 中的调试态耗时（TTL 24h），不经过 PG；过期 / 不存在返回 None，
# 前端统一显示「已过期 / 暂无」，不影响会话本身的可读性。


class BatchSessionTimingRequest(BaseModel):
    """A-6 批量查询当前页会话耗时的请求体。"""

    ids: list[str] = Field(default_factory=list, description="待查询耗时的 session_id 列表")


@router.get("/{session_id}/timing")
async def get_session_timing(
    session_id: str,
    _user: dict[str, Any] = Depends(get_current_user),
) -> dict[str, Any]:
    """A-5 获取单会话**按轮**的各阶段耗时（per-turn map，Redis，TTL 24h）。

    返回结构（2.1 改造后）：:

        {
          "turns": { "<assistant_message_id>": {total_ms, stages, sampled_at, ...}, ... },
          "last":  "<assistant_message_id>" | null   # 最近一轮的 turn_key（兼容旧调用方）
        }

    ``turns`` 为空 / 会话不存在返回 ``data=null``，前端显示「已过期 / 暂无」。
    """
    try:
        store = RedisTimingStore(get_settings())
        turns = await store.get(session_id)
        if not turns:
            return success(data=None)
        # last：按 sampled_at 取最近一轮的 turn_key（兼容旧消费方）。
        last = max(turns.items(), key=lambda kv: str(kv[1].get("sampled_at", "")))[0]
        return success(data={"turns": turns, "last": last})
    except Exception as exc:  # noqa: BLE001
        logger.error("Failed to get session timing", error=str(exc), session_id=session_id)
        return error_response(9001, str(exc), status.HTTP_500_INTERNAL_SERVER_ERROR)


@router.post("/timing/batch")
async def batch_session_timing(
    req: BatchSessionTimingRequest,
    _user: dict[str, Any] = Depends(get_current_user),
) -> dict[str, Any]:
    """A-6 批量获取当前页会话**按轮**耗时（pipeline 一次往返），用于列表「耗时」列。

    返回 ``{session_id: {"turns": {...}, "last": "..."} | null}``。
    """
    try:
        store = RedisTimingStore(get_settings())
        raw = await store.get_many(req.ids)
        result: dict[str, Any] = {}
        for sid, turns in raw.items():
            if not turns:
                result[sid] = None
                continue
            last = max(turns.items(), key=lambda kv: str(kv[1].get("sampled_at", "")))[0]
            result[sid] = {"turns": turns, "last": last}
        return success(data=result)
    except Exception as exc:  # noqa: BLE001
        logger.error("Failed to batch get session timing", error=str(exc))
        return error_response(9001, str(exc), status.HTTP_500_INTERNAL_SERVER_ERROR)


# ===== 端点 =====


async def require_admin_helper_access(
    req: CreateSessionRequest,
    authorization: str = Header(default=""),
) -> None:
    """会话门（硬约束·闸④）：仅当 ``agent_id`` 为后台操作员专属 Agent 时强制鉴权。

    判定策略（与 T03 fail-closed 一致）：
    - ``req.agent_id`` 不在 ``ADMIN_HELPER_AGENT_IDS``（如 mis-admin-helper）→ 直接放行，
      对其它 Agent 的建会话行为零影响；
    - 命中则必须持有有效 token 且具备 ``agent:skill:manage`` 权限码，否则
      fail-closed 拒绝（无 token → 401；缺码 / 源不可达 → 403）。

    Args:
        req: 创建会话请求体（含 ``agent_id``）。
        authorization: 原始 ``Authorization`` 头。

    Raises:
        HTTPException: 401（无 token）/ 403（无权限 / 权限源不可用）。
    """
    if req.agent_id not in ADMIN_HELPER_AGENT_IDS:
        return
    # 以下分支需要认证身份：无 token / token 无效 → 401（由 get_current_user 抛出）
    identity: dict[str, Any] = await get_current_user(authorization=authorization)
    ctx: dict[str, Any] = await _prepare_acl_context(authorization, identity)
    guard = get_skill_acl_guard()
    try:
        await guard.assert_has_permission(
            ctx, "agent:skill:manage", skill_id="mis-admin-helper"
        )
    except SkillAclDenied as denied:
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN, detail=denied.to_payload()
        )


@router.post("", status_code=status.HTTP_201_CREATED)
async def create_session(
    req: CreateSessionRequest,
    session_manager: SessionManager = Depends(get_session_manager_dep),
    mis_user_id: int | None = Depends(resolve_request_mis_user_id),
    _admin_helper_gate: None = Depends(require_admin_helper_access),
) -> dict[str, Any]:
    """创建带有渠道特定 ID 命名的新聊天会话。

    T03 S9：在此创建点解析一次 MIS userId 并写入会话，后续全链透传；
    解析不出（``None``）不阻断建会话，但下游 E1–E5 会 fail-closed 拒绝执行。
    """
    try:
        session: dict[str, Any] = await session_manager.create_session(
            agent_id=req.agent_id,
            user_id=req.user_id,
            channel=req.channel,
            runtime_type=req.runtime_type,
            user_mobile=req.user_mobile,
            channel_user_id=req.channel_user_id,
            mis_user_id=mis_user_id,
            user_name=req.user_name,
        )
        return success(
            data={
                "session_id": session.session_id,
                "agent_id": session.agent_id,
                "user_id": session.user_id,
                "channel": session.channel,
                "runtime_type": session.runtime_type,
            },
            message="Session created",
        )
    except Exception as exc:
        logger.error("Failed to create session", error=str(exc))
        return error_response(9000, str(exc), status.HTTP_500_INTERNAL_SERVER_ERROR)


@router.get("/{session_id}")
async def get_session(
    session_id: str,
    session_manager: SessionManager = Depends(get_session_manager_dep),
    current_user: dict[str, Any] = Depends(get_current_user),
    x_mis_session_scope: str | None = Header(default=None, alias="X-Mis-Session-Scope"),
) -> dict[str, Any]:
    """#28 获取会话详情（PG 优先，Redis 兜底）。

    返回的字段集与 #27 列表项**完全一致**，前端详情抽屉才能直接复用列表行做兜底
    （``fallbackSession``）。PG 查不到时回落 Redis 现场拼装，保证「刚创建的会话
    点不开详情」不会发生。

    无 ``X-Mis-Session-Scope: all`` 时仅返回本人会话。

    Returns:
        前端 ``Session`` 契约的对象。
    """
    try:
        record: dict[str, Any] | None = await session_manager.get_session_record(session_id)
    except Exception as exc:  # noqa: BLE001
        logger.error("Failed to get session", error=str(exc), session_id=session_id)
        return error_response(9001, str(exc), status.HTTP_500_INTERNAL_SERVER_ERROR)

    if record is None:
        return error_response(
            9000, f"Session not found: {session_id}", status.HTTP_404_NOT_FOUND
        )
    if not _is_session_scope_all(x_mis_session_scope) and not _session_record_owned_by(
        record, current_user
    ):
        return error_response(
            9000, f"Session not found: {session_id}", status.HTTP_404_NOT_FOUND
        )
    return success(data=record)


@router.delete("/{session_id}")
async def close_session(
    session_id: str,
    session_manager: SessionManager = Depends(get_session_manager_dep),
    current_user: dict[str, Any] = Depends(get_current_user),
    x_mis_session_scope: str | None = Header(default=None, alias="X-Mis-Session-Scope"),
) -> dict[str, Any]:
    """#30 删除会话：PG 软删除（``deleted_at`` 置位）+ Redis 热数据清理。

    ⚠ 语义变更说明：改造前这里只做「关闭」（删 Redis key）。#30 在运营控制台的
    语义是**删除**，会话必须从列表里消失，因此现在会同时把 PG 记录软删除。
    选软删除而不是物理删除，是为了保留审计追溯——误点删除按钮不该让消息永久蒸发。

    删除不存在的会话返回成功（幂等）：目标状态「这个会话不在了」已经达成。
    无 ``X-Mis-Session-Scope: all`` 时仅可删本人会话。
    """
    if not _is_session_scope_all(x_mis_session_scope):
        try:
            session = await session_manager.get_session(session_id)
        except SessionNotFoundError:
            return success(data={"deleted": 0}, message="Session deleted")
        denied = _require_owned_session_or_404(
            session, current_user, session_id, scope_all=False
        )
        if denied is not None:
            return denied
    try:
        deleted: int = await session_manager.delete_sessions([session_id])
        return success(data={"deleted": deleted}, message="Session deleted")
    except SessionNotFoundError as exc:
        return error_response(exc.code, exc.message, status.HTTP_404_NOT_FOUND)
    except Exception as exc:  # noqa: BLE001
        logger.error("Failed to delete session", error=str(exc), session_id=session_id)
        return error_response(9001, str(exc), status.HTTP_500_INTERNAL_SERVER_ERROR)


@router.post("/{session_id}/transcript")
async def append_transcript(
    session_id: str,
    req: AppendTranscriptRequest,
    session_manager: SessionManager = Depends(get_session_manager_dep),
    current_user: dict[str, Any] | None = Depends(get_optional_current_user),
    mis_user_id: int | None = Depends(resolve_request_mis_user_id),
) -> dict[str, Any]:
    """只落库追加消息，不触发 Agent（供模板报告 execute 旁路结果写入会话管理）。

    Copilot 的 sessionId 多为前端本地生成，若用户尚未经 WS 发过话，Redis/PG
    尚无该会话；此处对齐 Gateway ``ensure_session``，按给定 sid 惰性建壳后再写消息。
    """
    try:
        allowed = {"user", "assistant", "system"}
        user_id = ""
        user_name = ""
        if isinstance(current_user, dict):
            user_id = str(
                current_user.get("user_id")
                or current_user.get("username")
                or current_user.get("sub")
                or ""
            )
            user_name = str(
                current_user.get("display_name")
                or current_user.get("username")
                or user_id
                or ""
            )
        if not user_id and mis_user_id is not None:
            user_id = str(mis_user_id)
        if not user_id:
            user_id = "anonymous"

        agent_id = (req.agent_id or "").strip() or "mis-copilot"
        channel = (req.channel or "").strip() or "web"
        await session_manager.ensure_session(
            session_id=session_id,
            agent_id=agent_id,
            user_id=user_id,
            channel=channel,
            mis_user_id=mis_user_id,
            user_name=user_name,
        )

        saved: list[dict[str, Any]] = []
        for item in req.messages:
            role = (item.role or "").strip().lower()
            if role not in allowed:
                return error_response(
                    4000,
                    f"非法 role: {item.role}",
                    status.HTTP_400_BAD_REQUEST,
                )
            content = (item.content or "").strip()
            if not content:
                return error_response(4000, "消息 content 不能为空", status.HTTP_400_BAD_REQUEST)
            msg = await session_manager.add_message(
                session_id=session_id,
                role=role,
                content=content,
                metadata=item.metadata or {},
                message_id=item.message_id,
            )
            saved.append(
                {
                    "id": msg.id,
                    "role": msg.role,
                    "content": msg.content,
                }
            )
        return success(
            data={"session_id": session_id, "appended": len(saved), "messages": saved},
            message="Transcript appended",
        )
    except SessionNotFoundError as exc:
        return error_response(exc.code, exc.message, status.HTTP_404_NOT_FOUND)
    except Exception as exc:  # noqa: BLE001
        logger.error("Failed to append transcript", error=str(exc), session_id=session_id)
        return error_response(9001, str(exc), status.HTTP_500_INTERNAL_SERVER_ERROR)


@router.get("/{session_id}/messages")
async def get_messages(
    session_id: str,
    page: int = Query(default=1, ge=1, description="页码，从 1 开始"),
    page_size: int = Query(
        default=MAX_PAGE_SIZE, ge=1, le=1000, description="每页条数"
    ),
    session_manager: SessionManager = Depends(get_session_manager_dep),
    current_user: dict[str, Any] = Depends(get_current_user),
    x_mis_session_scope: str | None = Header(default=None, alias="X-Mis-Session-Scope"),
) -> dict[str, Any]:
    """#29 获取会话消息（PG 优先，Redis 兜底）。

    ⚠ 返回的是**扁平数组**而非分页对象：前端 ``listSessionMessages`` 的签名是
    ``Promise<SessionMessage[]>``，套一层 ``{items,...}`` 会让详情抽屉直接崩。
    ``page`` / ``page_size`` 仍然保留，供超长会话按需截取，默认一次给到
    ``MAX_PAGE_SIZE`` 条，覆盖绝大多数会话。

    无 ``X-Mis-Session-Scope: all`` 时仅可读本人会话消息。

    Returns:
        ``SessionMessage[]``：每项含 ``id / session_id / role / content /
        timestamp / metadata``。
    """
    if not _is_session_scope_all(x_mis_session_scope):
        try:
            session = await session_manager.get_session(session_id)
        except SessionNotFoundError as exc:
            return error_response(exc.code, exc.message, status.HTTP_404_NOT_FOUND)
        denied = _require_owned_session_or_404(
            session, current_user, session_id, scope_all=False
        )
        if denied is not None:
            return denied
    try:
        result: MessagePage = await session_manager.list_session_messages(
            session_id, page=page, page_size=page_size
        )
        messages: list[dict[str, Any]] = [
            MessageResponse(
                id=str(item.get("id") or ""),
                session_id=str(item.get("session_id") or session_id),
                role=str(item.get("role") or "unknown"),
                content=str(item.get("content") or ""),
                metadata=dict(item.get("metadata") or {}),
                timestamp=str(item.get("timestamp") or ""),
            ).model_dump()
            for item in result.items
        ]
        return success(data=messages)
    except SessionNotFoundError as exc:
        return error_response(exc.code, exc.message, status.HTTP_404_NOT_FOUND)
    except Exception as exc:  # noqa: BLE001
        logger.error("Failed to list messages", error=str(exc), session_id=session_id)
        return error_response(9001, str(exc), status.HTTP_500_INTERNAL_SERVER_ERROR)


@router.post("/{session_id}/feedback")
async def submit_message_feedback(
    session_id: str,
    req: MessageFeedbackRequest,
    session_manager: SessionManager = Depends(get_session_manager_dep),
    current_user: dict[str, Any] = Depends(get_current_user),
) -> dict[str, Any]:
    """对当前会话的一条助手回答点赞或吐槽。

    写入 ``message.metadata.feedback``，Redis 权威、PG 尽力同步。
    吐槽必须带说明；点赞可只点一下。
    """
    rating = (req.rating or "").strip().lower()
    if rating not in {"up", "down"}:
        return error_response(4001, "rating 必须是 up 或 down", status.HTTP_400_BAD_REQUEST)
    comment = (req.comment or "").strip()
    if rating == "down" and not comment:
        return error_response(4001, "吐槽请填写说明", status.HTTP_400_BAD_REQUEST)
    try:
        session = await session_manager.get_session(session_id)
        if not _session_owned_by(session, current_user):
            return error_response(2005, f"Session not found: {session_id}", status.HTTP_404_NOT_FOUND)
        data = await session_manager.set_message_feedback(
            session_id,
            rating=rating,
            comment=comment,
            message_id=(req.message_id or "").strip() or None,
            content=req.content,
        )
        return success(data=data, message="已记录反馈")
    except SessionNotFoundError as exc:
        return error_response(exc.code, exc.message, status.HTTP_404_NOT_FOUND)
    except ValueError as exc:
        return error_response(4001, str(exc), status.HTTP_400_BAD_REQUEST)
    except Exception as exc:  # noqa: BLE001
        logger.error("Failed to submit message feedback", error=str(exc), session_id=session_id)
        return error_response(9001, str(exc), status.HTTP_500_INTERNAL_SERVER_ERROR)


async def _run_session_kb_qa(
    *,
    session: Any,
    instance: AgentInstance,
    req: SendMessageRequest,
    current_user: dict[str, Any] | None,
    authorization: str,
    tenant_id: str,
    app_id: str,
    trace_id: str,
) -> tuple[str, str | None, list[str]]:
    """运营台本地对话命中 ``mis-rag`` 时走 KB 检索管线。

    与 BFF ``POST /api/v1/agents/mis-rag/chat`` 共用 :class:`KbQaPipeline`，
    差异仅在于回复要整理成可读 Markdown（不要 JSON 信封）。
    """
    from src.adapters.kb_client import KbClientError
    from src.agent.mis_rag import (
        KbQaPipeline,
        KbQaRequest,
        build_kb_call_context,
        format_kb_answer_for_chat,
    )
    from src.agent.session import Message
    from src.config import get_settings
    from src.runtime.events import AgentEventType

    settings = get_settings()
    kb_req = KbQaRequest.from_message(
        req.content,
        req.metadata,
        default_top_k=settings.MIS_KB_RETRIEVE_TOP_K,
    )
    ctx = build_kb_call_context(
        current_user,
        authorization=authorization,
        trace_id=trace_id,
        tenant_id=tenant_id,
        app_id=app_id,
        metadata=req.metadata,
    )

    captured_error: str | None = None
    captured_tool_errors: list[str] = []

    async def _generate(prompt: str) -> str:
        nonlocal captured_error, captured_tool_errors
        parts: list[str] = []
        async for event in instance.process_message(
            session=session,
            message=Message(role=req.role, content=prompt, metadata=req.metadata),
        ):
            if event.type == AgentEventType.TEXT_DELTA and event.content:
                parts.append(event.content)
            elif event.type == AgentEventType.TOOL_RESULT and event.result:
                err: Any | None = event.result.get("error")
                if err:
                    captured_tool_errors.append(f"{event.tool_name}: {err}")
            elif event.type == AgentEventType.ERROR:
                captured_error = event.message or "Agent runtime error"
        return "".join(parts)

    pipeline = KbQaPipeline()
    try:
        answer = await pipeline.run(kb_req, ctx, _generate, structured=False)
    except KbClientError as exc:
        logger.warning(
            "KB QA retrieve failed in local chat",
            agent_id=session.agent_id,
            error=str(exc),
            trace_id=trace_id,
        )
        return f"知识库检索失败：{exc}", None, []
    finally:
        await pipeline.aclose()

    return format_kb_answer_for_chat(answer), captured_error, captured_tool_errors


@router.post("/{session_id}/messages")
async def send_message(
    session_id: str,
    req: SendMessageRequest,
    session_manager: SessionManager = Depends(get_session_manager_dep),
    agent_manager=Depends(get_agent_manager_dep),
    current_user: dict[str, Any] | None = Depends(get_optional_current_user),
    authorization: str = Header(default=""),
    x_tenant_id: str = Header(default="", alias="X-Tenant-Id"),
    x_app_id: str = Header(default="", alias="X-App-Id"),
    trace_id: str = Depends(get_trace_id),
) -> dict[str, Any]:
    """Send a message to a session and collect the non-streaming response."""
    try:
        from src.agent.mis_rag import is_kb_qa_request
        from src.agent.session import Message
        from src.runtime.events import AgentEventType

        session = await session_manager.get_session(session_id)
        lock = await get_shared_redis_session_lock()
        async with lock.acquire(session_id) as lock_result:
            if not lock_result.locked:
                return error_response(4090, "Session is busy", status.HTTP_409_CONFLICT)

            user_msg: Message = await session_manager.add_message(
                session_id=session_id,
                role=req.role,
                content=req.content,
                metadata=req.metadata,
            )
            instance: AgentInstance = await agent_manager.ensure_agent_ready(session.agent_id)
            assistant_id: str = str(uuid.uuid4())

            if is_kb_qa_request(session.agent_id, req.metadata):
                response_text, runtime_error, tool_errors = await _run_session_kb_qa(
                    session=session,
                    instance=instance,
                    req=req,
                    current_user=current_user,
                    authorization=authorization if isinstance(authorization, str) else "",
                    tenant_id=x_tenant_id if isinstance(x_tenant_id, str) else "",
                    app_id=x_app_id if isinstance(x_app_id, str) else "",
                    trace_id=trace_id if isinstance(trace_id, str) else "",
                )
            else:
                response_parts: list[str] = []
                runtime_error: str | None = None
                tool_errors: list[str] = []
                async for event in instance.process_message(
                    session=session,
                    message=Message(role=req.role, content=req.content, metadata=req.metadata),
                    assistant_message_id=assistant_id,
                ):
                    if event.type == AgentEventType.TEXT_DELTA and event.content:
                        response_parts.append(event.content)
                    elif event.type == AgentEventType.TOOL_RESULT and event.result:
                        err: Any | None = event.result.get("error")
                        if err:
                            tool_errors.append(f"{event.tool_name}: {err}")
                    elif event.type == AgentEventType.ERROR:
                        runtime_error = event.message or "Agent runtime error"
                response_text = "".join(response_parts)

            if runtime_error and not response_text.strip():
                return error_response(9000, runtime_error, status.HTTP_500_INTERNAL_SERVER_ERROR)
            if runtime_error:
                logger.warning(
                    "Agent completed with runtime warning",
                    session_id=session_id,
                    error=runtime_error,
                    tool_errors=tool_errors,
                )

            await session_manager.add_message(
                session_id=session_id,
                role="assistant",
                content=response_text,
                message_id=assistant_id,
            )
            return success(
                data={
                    "message_id": user_msg.id,
                    "response": response_text,
                    "session_id": session_id,
                    "warnings": [runtime_error] if runtime_error else [],
                    "tool_errors": tool_errors,
                },
                message="Message processed",
            )
    except SessionNotFoundError as exc:
        return error_response(exc.code, exc.message, status.HTTP_404_NOT_FOUND)
    except AgentNotFoundError as exc:
        return error_response(exc.code, exc.message, status.HTTP_404_NOT_FOUND)
    except Exception as exc:
        logger.error("Failed to process message", error=str(exc), session_id=session_id)
        return error_response(9000, str(exc), status.HTTP_500_INTERNAL_SERVER_ERROR)


@router.post("/route")
async def route_request(
    req: RouteRequest,
    agent_router: AgentRouter = Depends(get_agent_router_dep),
) -> dict[str, Any]:
    """
    通过 AgentRouter 策略链路由用户请求。

    返回匹配的 agent_id、使用的策略和置信度分数。
    不处理消息——请使用 /sessions/{id}/messages 处理消息。
    """
    try:
        user_request: UserRequest = UserRequest(
            text=req.text,
            user_id=req.user_id,
            session_id=req.session_id,
            channel=req.channel,
            department=req.department,
            metadata=req.metadata,
        )

        result: RouteResult = await agent_router.route(user_request)

        return success(
            data={
                "agent_id": result.agent_id,
                "strategy_used": result.strategy_used,
                "confidence": result.confidence,
                "latency_ms": result.latency_ms,
                "metadata": result.metadata,
            },
            message="Route completed",
        )
    except Exception as exc:
        logger.error("Routing failed", error=str(exc))
        return error_response(9000, str(exc), status.HTTP_500_INTERNAL_SERVER_ERROR)
