from src.runtime.report_preamble import (
    maybe_strip_spm_report_preamble,
    strip_report_preamble,
)


def test_strips_skill_load_chatter() -> None:
    raw = (
        "I'll load the diary report skill first.\n\n"
        "## 宜兴城中店 · 2026-11-29 · 经营数据综合分析（日报）\n\n"
        "**结论：** 当日主营销售 16.10 万元。"
    )
    out = strip_report_preamble(raw)
    assert out.startswith("## 宜兴城中店")
    assert "I'll load" not in out


def test_only_preamble_becomes_empty() -> None:
    assert strip_report_preamble("I'll load the diary report skill first.") == ""


def test_only_spm_report_agent_is_stripped() -> None:
    raw = "I'll load the diary report skill first.\n\n## 日报\n结论：1 万元"
    assert "I'll load" not in maybe_strip_spm_report_preamble("spm-report", raw)
    assert maybe_strip_spm_report_preamble("mis-copilot", raw).startswith("I'll load")
