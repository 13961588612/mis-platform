"""附件转 Markdown：截断、文本回退、xlsx 表格、注入用户消息。"""

from __future__ import annotations

import zipfile
from io import BytesIO
from types import SimpleNamespace

import pytest

from src.storage.attachment_markdown import (
    ATTACHMENT_MARKDOWN_MAX_CHARS,
    attachment_markdown_block,
    bytes_to_markdown,
    file_extension,
    truncate_markdown,
)


def test_truncate_markdown_appends_note() -> None:
    long = "券号" * (ATTACHMENT_MARKDOWN_MAX_CHARS)
    out = truncate_markdown(long, max_chars=80)
    assert out.endswith("…（附件过长，已截断）")
    assert len(out) <= 80


def test_file_extension_from_name_and_mime() -> None:
    assert file_extension("退券.xlsx") == ".xlsx"
    assert file_extension("a", "application/pdf") == ".pdf"


def test_csv_becomes_markdown_table() -> None:
    data = "券号,门店\n12345678,泰兴城中店\n".encode()
    md = bytes_to_markdown(
        data,
        filename="退券.csv",
        mime_type="text/csv",
    )
    assert "12345678" in md
    assert "泰兴城中店" in md


def test_xlsx_sheet_to_markdown() -> None:
    openpyxl = pytest.importorskip("openpyxl")
    pytest.importorskip("markitdown")
    wb = openpyxl.Workbook()
    ws = wb.active
    assert ws is not None
    ws["A1"] = "券号"
    ws["B1"] = "门店"
    ws["A2"] = "12345678"
    ws["B2"] = "泰兴城中店"
    buf = BytesIO()
    wb.save(buf)
    md = bytes_to_markdown(
        buf.getvalue(),
        filename="退券.xlsx",
        mime_type="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    )
    assert "12345678" in md
    assert "泰兴城中店" in md


def test_markitdown_xlsx_uses_convert_stream(monkeypatch: pytest.MonkeyPatch) -> None:
    class _Result:
        markdown = "| 券号 | 门店 |\n| --- | --- |\n| 1 | 城中店 |"
        text_content = ""

    class _Md:
        def convert_stream(self, _stream: object, **_kwargs: object) -> _Result:
            return _Result()

    monkeypatch.setattr(
        "src.storage.attachment_markdown._get_converter",
        lambda: _Md(),
    )
    md = bytes_to_markdown(
        b"fake-xlsx",
        filename="退券.xlsx",
        mime_type="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    )
    assert "城中店" in md
    assert "券号" in md


def test_docx_zip_fallback_without_markitdown(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setattr(
        "src.storage.attachment_markdown._get_converter",
        lambda: (_ for _ in ()).throw(ModuleNotFoundError("markitdown")),
    )
    document = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:body>
    <w:p><w:r><w:t>收款人张三</w:t></w:r></w:p>
    <w:tbl>
      <w:tr>
        <w:tc><w:p><w:r><w:t>门店</w:t></w:r></w:p></w:tc>
        <w:tc><w:p><w:r><w:t>券号</w:t></w:r></w:p></w:tc>
      </w:tr>
      <w:tr>
        <w:tc><w:p><w:r><w:t>泰兴城中店</w:t></w:r></w:p></w:tc>
        <w:tc><w:p><w:r><w:t>12345678</w:t></w:r></w:p></w:tc>
      </w:tr>
    </w:tbl>
  </w:body>
</w:document>"""
    buf = BytesIO()
    with zipfile.ZipFile(buf, "w") as zf:
        zf.writestr("word/document.xml", document)
    md = bytes_to_markdown(
        buf.getvalue(),
        filename="收款信息登记表.docx",
        mime_type="application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    )
    assert "收款人张三" in md
    assert "泰兴城中店" in md
    assert "12345678" in md


def test_empty_bytes() -> None:
    assert bytes_to_markdown(b"", filename="a.xlsx") == "（空附件）"


def test_attachment_block_has_title() -> None:
    block = attachment_markdown_block(
        name="说明.txt",
        data="收款人张三".encode(),
        mime_type="text/plain",
    )
    assert block.startswith("--- 附件: 说明.txt ---")
    assert "张三" in block


def test_user_message_injects_document_markdown(monkeypatch: pytest.MonkeyPatch) -> None:
    from src.runtime import openharness as oh

    if oh.ImageBlock is None:
        pytest.skip("openharness 未安装")

    monkeypatch.setattr(
        "src.storage.local_files.read_file_bytes",
        lambda _fid: (
            SimpleNamespace(mime_type="text/csv", size=32, original_name="a.csv"),
            "券号,门店\n9,城中店\n".encode(),
        ),
    )
    msg = oh._user_message_with_attachments(
        "请填单",
        {
            "attachments": [
                {
                    "fileId": "a" * 32,
                    "name": "a.csv",
                    "mimeType": "text/csv",
                }
            ]
        },
    )
    texts = []
    for block in getattr(msg, "content", []) or []:
        texts.append(getattr(block, "text", "") or str(block))
    joined = "\n".join(texts)
    assert "请填单" in joined
    assert "已转为 Markdown" in joined
    assert "城中店" in joined
    assert "9" in joined
