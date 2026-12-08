"""把聊天附件转成 Markdown，供 Agent 当正文读取。

优先 MarkItDown；未安装或转换失败时，docx/xlsx 用标准库解 zip 抽文本，
txt/csv/md/json 本地解码。图片不在这里处理（运行时走识图）。
"""

from __future__ import annotations

import zipfile
from io import BytesIO
from pathlib import Path
from typing import Any
from xml.etree import ElementTree as ET

from src.utils.logging import get_logger

logger = get_logger("storage.attachment_markdown")

ATTACHMENT_MARKDOWN_MAX_CHARS = 8000
_TRUNCATION_NOTE = "\n\n…（附件过长，已截断）"

_TEXT_EXT = {".txt", ".csv", ".md", ".json"}
_MIME_EXT = {
    "application/pdf": ".pdf",
    "text/plain": ".txt",
    "text/csv": ".csv",
    "text/markdown": ".md",
    "application/json": ".json",
    "application/msword": ".doc",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document": ".docx",
    "application/vnd.ms-excel": ".xls",
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet": ".xlsx",
}

_converter: Any = None


def truncate_markdown(text: str, max_chars: int = ATTACHMENT_MARKDOWN_MAX_CHARS) -> str:
    body = (text or "").strip()
    if len(body) <= max_chars:
        return body
    keep = max(0, max_chars - len(_TRUNCATION_NOTE))
    return body[:keep].rstrip() + _TRUNCATION_NOTE


def file_extension(filename: str, mime_type: str = "") -> str:
    suffix = Path(filename or "").suffix.lower()
    if suffix:
        return suffix if suffix.startswith(".") else f".{suffix}"
    mime = (mime_type or "").split(";")[0].strip().lower()
    return _MIME_EXT.get(mime, "")


def attachment_markdown_block(*, name: str, data: bytes, mime_type: str = "") -> str:
    """单附件注入块：标题 + Markdown 正文（已截断）。"""
    title = (name or "附件").strip() or "附件"
    body = bytes_to_markdown(data, filename=title, mime_type=mime_type)
    return f"--- 附件: {title} ---\n{body}".strip()


def bytes_to_markdown(data: bytes, *, filename: str, mime_type: str = "") -> str:
    if not data:
        return "（空附件）"
    ext = file_extension(filename, mime_type)
    converted = _convert_with_markitdown(data, filename=filename, mime_type=mime_type, ext=ext)
    if converted:
        return truncate_markdown(converted)
    office = _office_zip_to_markdown(data, ext)
    if office:
        logger.info("attachment_markdown_zip_fallback", filename=filename, ext=ext)
        return truncate_markdown(office)
    if ext in _TEXT_EXT:
        return truncate_markdown(_decode_text(data))
    logger.warning("attachment_markdown_empty", filename=filename, mime=mime_type, ext=ext)
    return "（无法解析为 Markdown。扫描件请改传图片；Word/Excel 请用 docx/xlsx）"


def _convert_with_markitdown(
    data: bytes, *, filename: str, mime_type: str, ext: str
) -> str:
    try:
        converter = _get_converter()
    except Exception as exc:  # pragma: no cover - 缺依赖时走文本回退
        logger.warning("markitdown_unavailable", error=str(exc))
        return ""
    try:
        stream = BytesIO(data)
        kwargs: dict[str, Any] = {}
        try:
            from markitdown import StreamInfo

            kwargs["stream_info"] = StreamInfo(
                filename=filename,
                extension=ext or None,
                mimetype=(mime_type or "").split(";")[0].strip() or None,
            )
        except Exception:
            if ext:
                kwargs["file_extension"] = ext
        result = converter.convert_stream(stream, **kwargs)
        text = (
            getattr(result, "markdown", None)
            or getattr(result, "text_content", None)
            or ""
        )
        return str(text).strip()
    except Exception as exc:
        logger.warning(
            "markitdown_convert_failed",
            filename=filename,
            mime=mime_type,
            error=str(exc),
        )
        return ""


def _get_converter() -> Any:
    global _converter
    if _converter is None:
        from markitdown import MarkItDown

        _converter = MarkItDown(enable_plugins=False)
    return _converter


def _decode_text(data: bytes) -> str:
    for enc in ("utf-8-sig", "utf-8", "gb18030"):
        try:
            return data.decode(enc)
        except UnicodeDecodeError:
            continue
    return data.decode("utf-8", errors="replace")


_W = "{http://schemas.openxmlformats.org/wordprocessingml/2006/main}"
_X = "{http://schemas.openxmlformats.org/spreadsheetml/2006/main}"


def _office_zip_to_markdown(data: bytes, ext: str) -> str:
    if ext == ".docx":
        return _docx_zip_to_markdown(data)
    if ext == ".xlsx":
        return _xlsx_zip_to_markdown(data)
    return ""


def _docx_zip_to_markdown(data: bytes) -> str:
    try:
        with zipfile.ZipFile(BytesIO(data)) as zf:
            if "word/document.xml" not in zf.namelist():
                return ""
            root = ET.fromstring(zf.read("word/document.xml"))
    except (OSError, zipfile.BadZipFile, ET.ParseError) as exc:
        logger.warning("docx_zip_parse_failed", error=str(exc))
        return ""
    body = root.find(f"{_W}body")
    if body is None:
        body = root
    blocks: list[str] = []
    for child in list(body):
        if child.tag == f"{_W}tbl":
            table = _docx_table(child)
            if table:
                blocks.append(table)
        elif child.tag == f"{_W}p":
            line = _xml_texts(child, f"{_W}t")
            if line:
                blocks.append(line)
    return "\n\n".join(blocks).strip()


def _docx_table(tbl: ET.Element) -> str:
    rows: list[list[str]] = []
    for tr in tbl.findall(f"{_W}tr"):
        cells = [
            _xml_texts(tc, f"{_W}t").replace("|", "\\|").replace("\n", " ")
            for tc in tr.findall(f"{_W}tc")
        ]
        if cells:
            rows.append(cells)
    if not rows:
        return ""
    width = max(len(r) for r in rows)
    norm = [r + [""] * (width - len(r)) for r in rows]
    header = "| " + " | ".join(norm[0]) + " |"
    sep = "| " + " | ".join("---" for _ in range(width)) + " |"
    body = ["| " + " | ".join(r) + " |" for r in norm[1:]]
    return "\n".join([header, sep, *body])


def _xlsx_zip_to_markdown(data: bytes) -> str:
    try:
        with zipfile.ZipFile(BytesIO(data)) as zf:
            names = zf.namelist()
            strings: list[str] = []
            if "xl/sharedStrings.xml" in names:
                ss = ET.fromstring(zf.read("xl/sharedStrings.xml"))
                for si in ss.iter(f"{_X}si"):
                    strings.append(_xml_texts(si, f"{_X}t"))
            sheets = sorted(
                n for n in names if n.startswith("xl/worksheets/sheet") and n.endswith(".xml")
            )
            parts: list[str] = []
            for idx, path in enumerate(sheets, start=1):
                grid = _xlsx_sheet(ET.fromstring(zf.read(path)), strings)
                if not grid:
                    continue
                title = f"## Sheet{idx}"
                parts.append(title + "\n" + _md_table(grid))
            return "\n\n".join(parts).strip()
    except (OSError, zipfile.BadZipFile, ET.ParseError, KeyError) as exc:
        logger.warning("xlsx_zip_parse_failed", error=str(exc))
        return ""


def _xlsx_sheet(root: ET.Element, strings: list[str]) -> list[list[str]]:
    rows: list[list[str]] = []
    for row in root.iter(f"{_X}row"):
        cells: list[str] = []
        for c in row.findall(f"{_X}c"):
            ref_type = c.get("t")
            v = c.find(f"{_X}v")
            raw = (v.text or "").strip() if v is not None else ""
            if ref_type == "s" and raw.isdigit():
                i = int(raw)
                cells.append(strings[i] if 0 <= i < len(strings) else raw)
            else:
                cells.append(raw)
        if any(cells):
            rows.append(cells)
    return rows


def _md_table(rows: list[list[str]]) -> str:
    width = max(len(r) for r in rows)
    norm = [r + [""] * (width - len(r)) for r in rows]
    header = "| " + " | ".join(c.replace("|", "\\|") for c in norm[0]) + " |"
    sep = "| " + " | ".join("---" for _ in range(width)) + " |"
    body = ["| " + " | ".join(c.replace("|", "\\|") for c in r) + " |" for r in norm[1:]]
    return "\n".join([header, sep, *body]) if len(norm) > 1 else header + "\n" + sep


def _xml_texts(el: ET.Element, tag: str) -> str:
    return "".join((t.text or "") for t in el.iter(tag)).strip()
