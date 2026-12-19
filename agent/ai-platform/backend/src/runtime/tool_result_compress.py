"""按剖面把 MCP 原文压成成文包。"""

from __future__ import annotations

import json
from typing import Any

from src.runtime.tool_catalog import CompressProfile, ToolCatalogBundle

_WAN = 10000.0


def parse_tool_payload(raw: str) -> dict[str, Any] | None:
    """解析工具 JSON；失败返回 None。"""
    text = (raw or "").strip()
    if not text:
        return None
    try:
        data = json.loads(text)
    except json.JSONDecodeError:
        return None
    return data if isinstance(data, dict) else None


def _as_float(value: Any) -> float | None:
    if value is None or value == "":
        return None
    try:
        return float(value)
    except (TypeError, ValueError):
        return None


def _item_role(item: dict[str, Any]) -> str:
    time_obj = item.get("time")
    if isinstance(time_obj, dict):
        role = str(time_obj.get("role") or "").strip().lower()
        if role:
            return role
    return "current"


def _filter_period(items: list[dict[str, Any]], keep_period: str) -> list[dict[str, Any]]:
    if keep_period in {"", "all"}:
        return items
    wanted = keep_period.lower()
    filtered = [it for it in items if _item_role(it) == wanted]
    return filtered or items


def _convert_money(value: Any) -> float | None:
    num = _as_float(value)
    if num is None:
        return None
    return round(num / _WAN, 2)


def _convert_rate(value: Any) -> float | None:
    num = _as_float(value)
    if num is None:
        return None
    if abs(num) <= 1.5:
        num *= 100.0
    return round(num, 1)


def _pct_change(current: Any, previous: Any) -> float | None:
    cur = _as_float(current)
    prev = _as_float(previous)
    if cur is None or prev is None or prev == 0:
        return None
    return round((cur - prev) / abs(prev) * 100.0, 1)


def _project_row(
    item: dict[str, Any],
    profile: CompressProfile,
    *,
    store_main: float | None = None,
) -> dict[str, Any]:
    fields = profile.fields or [
        "categoryId",
        "categoryName",
        "mainSaleAmt",
        "frontMarginRateExTax",
        "lossRateAbs",
        "promoSalesRatio",
    ]
    row: dict[str, Any] = {}
    for key in fields:
        if key == "share":
            main = _as_float(item.get("mainSaleAmt"))
            if store_main and main is not None and store_main:
                row["share"] = _convert_rate(main / store_main)
            elif "turnoverShare" in item:
                row["share"] = _convert_rate(item.get("turnoverShare"))
            continue
        if key not in item:
            continue
        value = item.get(key)
        if key in profile.money_fields:
            converted = _convert_money(value)
            row[key] = converted
            row[f"{key}Unit"] = "万元"
        elif key in profile.rate_fields:
            row[key] = _convert_rate(value)
        else:
            row[key] = value
    if "categoryId" in item and "categoryId" not in row:
        row["categoryId"] = item.get("categoryId")
    if "categoryName" in item and "categoryName" not in row:
        row["categoryName"] = item.get("categoryName")
    return row


def _store_main(items: list[dict[str, Any]]) -> float:
    total = 0.0
    for item in items:
        num = _as_float(item.get("mainSaleAmt"))
        if num:
            total += num
    return total


def _previous_map(items: list[dict[str, Any]]) -> dict[str, dict[str, Any]]:
    out: dict[str, dict[str, Any]] = {}
    for item in items:
        if _item_role(item) != "previous":
            continue
        key = str(item.get("categoryId") or item.get("storeId") or "")
        if key:
            out[key] = item
    return out


def _sorted_items(items: list[dict[str, Any]], sort_by: str) -> list[dict[str, Any]]:
    def key_fn(item: dict[str, Any]) -> float:
        return _as_float(item.get(sort_by)) or 0.0

    return sorted(items, key=key_fn, reverse=True)


def compress_category_overview(
    payload: dict[str, Any],
    profile: CompressProfile,
) -> dict[str, Any]:
    """品类总览：本期排序 TOP N，对照只留 TOP 行升降。"""
    items = [it for it in (payload.get("items") or []) if isinstance(it, dict)]
    current = _filter_period(items, profile.keep_period)
    ranked = _sorted_items(current, profile.sort_by)
    top_n = max(1, profile.top_n)
    top = ranked[:top_n]
    omitted = ranked[top_n:]
    store_main = _store_main(current)
    prev_map = _previous_map(items) if profile.compare_on_top_rows else {}
    rows = []
    for item in top:
        row = _project_row(item, profile, store_main=store_main)
        cid = str(item.get("categoryId") or "")
        if cid and cid in prev_map:
            row["mainSaleAmtChangePct"] = _pct_change(
                item.get("mainSaleAmt"), prev_map[cid].get("mainSaleAmt")
            )
        rows.append(row)
    pack: dict[str, Any] = {
        "kind": "category_overview",
        "rows": rows,
        "omitted": len(omitted),
        "omittedLabel": profile.omitted_label.format(n=len(omitted)),
        "storeMainSaleAmt": _convert_money(store_main),
        "storeMainSaleAmtUnit": "万元",
    }
    if profile.index_omitted:
        pack["omittedIndex"] = [
            {
                "categoryId": it.get("categoryId"),
                "categoryName": it.get("categoryName"),
            }
            for it in omitted
        ]
    return pack


def compress_role_matrix(
    payload: dict[str, Any],
    profile: CompressProfile,
) -> dict[str, Any]:
    """四象限：按角色汇总，不回传全量类目行。"""
    items = [it for it in (payload.get("items") or []) if isinstance(it, dict)]
    current = _filter_period(items, profile.keep_period)
    groups: dict[str, list[dict[str, Any]]] = {}
    for item in current:
        role = str(item.get("role") or "未分类")
        groups.setdefault(role, []).append(item)
    order = ["利润品", "客流品", "结构品", "问题品"]
    roles = []
    for role in order + [r for r in groups if r not in order]:
        members = _sorted_items(groups.get(role) or [], profile.sort_by)
        if not members:
            continue
        total = sum(_as_float(it.get("mainSaleAmt")) or 0.0 for it in members)
        roles.append(
            {
                "role": role,
                "count": len(members),
                "mainSaleAmt": _convert_money(total),
                "mainSaleAmtUnit": "万元",
                "representatives": [
                    it.get("categoryName") for it in members[:3] if it.get("categoryName")
                ],
            }
        )
    first = current[0] if current else {}
    return {
        "kind": "role_matrix",
        "roles": roles,
        "shareMedian": _convert_rate(first.get("shareMedian")),
        "marginRateMedian": _convert_rate(first.get("marginRateMedian")),
        "omitted": max(0, len(current)),
        "omittedLabel": "类目明细未展开，需要时按下钻切片读取",
    }


def compress_abc(payload: dict[str, Any], profile: CompressProfile) -> dict[str, Any]:
    """ABC：按主营重算累计占比，接口 abcClass 仅作对照。"""
    items = [it for it in (payload.get("items") or []) if isinstance(it, dict)]
    current = _sorted_items(_filter_period(items, profile.keep_period), profile.sort_by)
    store_main = _store_main(current) or 1.0
    buckets: dict[str, list[dict[str, Any]]] = {"A": [], "B": [], "C": []}
    running = 0.0
    for item in current:
        running += _as_float(item.get("mainSaleAmt")) or 0.0
        share = running / store_main
        if share <= 0.80 or not buckets["A"]:
            klass = "A"
        elif share <= 0.95 or not buckets["B"]:
            klass = "B"
        else:
            klass = "C"
        buckets[klass].append(item)
    classes = []
    cumulative = 0.0
    for klass in ("A", "B", "C"):
        members = buckets[klass]
        part = sum(_as_float(it.get("mainSaleAmt")) or 0.0 for it in members)
        cumulative += part
        classes.append(
            {
                "abcClass": klass,
                "count": len(members),
                "mainSaleAmt": _convert_money(part),
                "cumulativeShare": _convert_rate(cumulative / store_main),
                "representatives": [
                    it.get("categoryName") for it in members[:3] if it.get("categoryName")
                ],
            }
        )
    return {
        "kind": "abc",
        "classes": classes,
        "limitation": "类目级非单品；动销率/供应商集中度不覆盖",
    }


def _sale_changes(
    current: dict[str, Any],
    previous: dict[str, Any],
    profile: CompressProfile,
) -> dict[str, Any]:
    changes: dict[str, Any] = {}
    if not profile.compare_on_top_rows or not previous:
        return changes
    for key in profile.money_fields + profile.rate_fields:
        if key in current and key in previous:
            changes[key] = _pct_change(current.get(key), previous.get(key))
    return changes


def compress_sale_overview(
    payload: dict[str, Any],
    profile: CompressProfile,
) -> dict[str, Any]:
    """门店总览：保留本期指标，对照只留升降；多店保留全部当期店。"""
    items = [it for it in (payload.get("items") or []) if isinstance(it, dict)]
    current_items = _filter_period(items, profile.keep_period)
    previous_items = [it for it in items if _item_role(it) == "previous"]
    prev_map: dict[str, dict[str, Any]] = {}
    for item in previous_items:
        key = str(item.get("storeId") or "")
        if key:
            prev_map[key] = item
    summary = payload.get("summary") if isinstance(payload.get("summary"), dict) else {}

    def previous_for(current: dict[str, Any]) -> dict[str, Any]:
        key = str(current.get("storeId") or "")
        if key and key in prev_map:
            return prev_map[key]
        if len(previous_items) == 1:
            return previous_items[0]
        return {}

    if len(current_items) <= 1:
        current = current_items[0] if current_items else {}
        return {
            "kind": "sale_overview",
            "metrics": _project_row(current, profile),
            "changes": _sale_changes(current, previous_for(current), profile),
            "summary": summary or None,
        }

    rows = []
    for current in current_items:
        rows.append(
            {
                "metrics": _project_row(current, profile),
                "changes": _sale_changes(current, previous_for(current), profile),
            }
        )
    return {
        "kind": "sale_overview",
        "rows": rows,
        "storeCount": len(rows),
        "summary": summary or None,
    }


def compress_list_top(payload: dict[str, Any], profile: CompressProfile) -> dict[str, Any]:
    """通用列表：排序截断。"""
    items = [it for it in (payload.get("items") or []) if isinstance(it, dict)]
    current = _sorted_items(_filter_period(items, profile.keep_period), profile.sort_by)
    top = current[: max(1, profile.top_n)]
    omitted = current[len(top) :]
    store_main = _store_main(current)
    return {
        "kind": "list_top",
        "rows": [_project_row(it, profile, store_main=store_main) for it in top],
        "omitted": len(omitted),
        "omittedLabel": profile.omitted_label.format(n=len(omitted)),
    }


def _looks_money_field(key: str) -> bool:
    if key in {"ticketPrice", "onlineTicketPrice"}:
        return False
    return "Amt" in key


def _looks_rate_field(key: str) -> bool:
    return key.endswith(("Rate", "Ratio", "Share")) or "Rate" in key or "Share" in key


def _scalar_fields(sample: dict[str, Any]) -> list[str]:
    skip = {"time"}
    fields: list[str] = []
    for key, value in sample.items():
        if key in skip or isinstance(value, (dict, list)):
            continue
        fields.append(str(key))
    return fields


def _infer_default_profile(api_name: str, payload: dict[str, Any]) -> CompressProfile:
    """无剖面时按样本推断：品类列表 / 明细列表 / 门店指标。"""
    items = payload.get("items") if isinstance(payload.get("items"), list) else []
    sample = items[0] if items and isinstance(items[0], dict) else {}
    current = [
        it
        for it in items
        if isinstance(it, dict) and _item_role(it) in {"", "current"}
    ] or [it for it in items if isinstance(it, dict)]
    if sample.get("categoryName"):
        kind = "category_overview"
    elif sample.get("platform") or len(current) > 5:
        kind = "list_top"
    else:
        kind = "sale_overview"
    fields = (
        [
            "categoryId",
            "categoryName",
            "mainSaleAmt",
            "share",
            "frontMarginRateExTax",
            "lossRateAbs",
            "promoSalesRatio",
        ]
        if kind == "category_overview"
        else _scalar_fields(sample)
        or ["storeId", "storeName", "mainSaleAmt", "ticketCount", "ticketPrice"]
    )
    money_fields = [key for key in fields if _looks_money_field(key)]
    rate_fields = [key for key in fields if _looks_rate_field(key)]
    sort_by = "mainSaleAmt"
    if kind == "list_top" and "saleAmt" in sample and "mainSaleAmt" not in sample:
        sort_by = "saleAmt"
    return CompressProfile(
        profile_id=f"default.{api_name}",
        api_name=api_name,
        kind=kind,
        fields=fields,
        money_fields=money_fields or ["mainSaleAmt"],
        rate_fields=rate_fields,
        sort_by=sort_by,
        compare_on_top_rows=kind == "sale_overview",
    )


def compress_payload(
    payload: dict[str, Any],
    profile: CompressProfile,
    *,
    api_name: str,
    artifact_id: str,
) -> dict[str, Any]:
    """按剖面 kind 生成成文包。"""
    kind = profile.kind
    if kind == "category_overview":
        body = compress_category_overview(payload, profile)
    elif kind == "role_matrix":
        body = compress_role_matrix(payload, profile)
    elif kind == "abc":
        body = compress_abc(payload, profile)
    elif kind == "sale_overview":
        body = compress_sale_overview(payload, profile)
    else:
        body = compress_list_top(payload, profile)

    meta = payload.get("meta") if isinstance(payload.get("meta"), dict) else {}
    pack = {
        "compressed": True,
        "profileId": profile.profile_id,
        "apiName": api_name,
        "artifactId": artifact_id,
        "meta": {
            "period": meta.get("period"),
            "times": meta.get("times"),
            "notice": meta.get("notice"),
            "categoryLevel": meta.get("categoryLevel"),
            "scope": meta.get("scope"),
        },
        **body,
        "drillHint": (
            "需要某类明细、后续名次或更多字段时，调用 read_tool_artifact_slice，"
            "传入 artifactId；不要重拉全量 MCP。"
        ),
    }
    return pack


def enforce_pack_budget(pack: dict[str, Any], max_chars: int) -> dict[str, Any]:
    """超预算时先丢省略索引，再缩短代表行。"""
    encoded = json.dumps(pack, ensure_ascii=False)
    if len(encoded) <= max_chars:
        return pack
    trimmed = dict(pack)
    trimmed.pop("omittedIndex", None)
    encoded = json.dumps(trimmed, ensure_ascii=False)
    if len(encoded) <= max_chars:
        trimmed["budgetTrimmed"] = "dropped_omitted_index"
        return trimmed
    rows = trimmed.get("rows")
    if isinstance(rows, list) and len(rows) > 5:
        trimmed["rows"] = rows[:5]
        trimmed["budgetTrimmed"] = "shrunk_rows"
    return trimmed


def maybe_compress_output(
    raw: str,
    *,
    bundle: ToolCatalogBundle,
    api_name: str,
    skill_ids: list[str],
    artifact_id: str,
) -> str:
    """需要压缩则返回成文包 JSON，否则原文。"""
    entry = bundle.api_entry(api_name)
    if entry is None or not entry.compress:
        return raw
    payload = parse_tool_payload(raw)
    if payload is None:
        return raw
    profile = bundle.resolve_profile(api_name, skill_ids)
    if profile is None:
        profile = _infer_default_profile(api_name, payload)
    pack = compress_payload(
        payload, profile, api_name=api_name, artifact_id=artifact_id
    )
    pack = enforce_pack_budget(pack, bundle.max_pack_chars)
    return json.dumps(pack, ensure_ascii=False)
