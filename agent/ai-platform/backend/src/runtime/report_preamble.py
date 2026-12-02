"""超市报表（spm-report）对用户可见正文：剥掉加载 skill 开场白。"""

from __future__ import annotations

import re

SPM_REPORT_AGENT_ID = "spm-report"

_CACHE_BANNER = "> 来自缓存"
_LOAD_LINE = re.compile(
    r"^(i('ll| will| need to) load\b|load the (diary|weekly|monthly) report\b|"
    r".*\bskill first\b|现加载|已为您打开.*参数卡|\[\[?ai\.report\.open_card)",
    re.IGNORECASE,
)


def is_spm_report_agent(agent_id: str | None) -> bool:
    return (agent_id or "").strip() == SPM_REPORT_AGENT_ID


def is_preamble_line(line: str) -> bool:
    t = line.strip()
    if not t:
        return False
    return _LOAD_LINE.match(t) is not None


def strip_report_preamble(content: str | None) -> str:
    """从文首连续去掉「I'll load the skill」类短句，保留成文。"""
    t = (content or "").replace("\r\n", "\n")
    cache_banner = ""
    trimmed = t.lstrip()
    if trimmed.startswith(_CACHE_BANNER):
        start = t.find(_CACHE_BANNER)
        nl = t.find("\n", start)
        if nl < 0:
            return t.strip()
        cache_banner = t[start:nl].rstrip()
        t = t[nl + 1 :]
    lines = t.split("\n")
    i = 0
    while i < len(lines):
        line = lines[i]
        if not line.strip() or is_preamble_line(line):
            i += 1
            continue
        break
    rest = "\n".join(lines[i:]).strip()
    if cache_banner:
        return f"{cache_banner}\n\n{rest}" if rest else cache_banner
    return rest


def maybe_strip_spm_report_preamble(agent_id: str | None, content: str | None) -> str:
    """仅超市报表 Worker 剥开场白；其它 Agent 原文返回。"""
    text = content or ""
    if not is_spm_report_agent(agent_id):
        return text
    return strip_report_preamble(text)
