"""Excel and PDF files written with the standard library only.

A sheet is (name, rows). A cell is text, a number (Decimal or int) or a
``Formula``. Text is always stored as text, so a supplier name that starts with
"=" never runs in the spreadsheet.
"""

import io
import zipfile
from dataclasses import dataclass
from decimal import Decimal
from xml.sax.saxutils import escape


@dataclass(frozen=True)
class Formula:
    text: str
    """Without the leading "=". English function names, as the file format asks."""


def column(index: int) -> str:
    name = ""
    index += 1
    while index:
        index, rest = divmod(index - 1, 26)
        name = chr(65 + rest) + name
    return name


def _clean(text: str) -> str:
    return "".join(c for c in text if c >= " " or c in "\t\n")


def _cell(value, ref: str) -> str:
    if isinstance(value, Formula):
        return f'<c r="{ref}" s="1"><f>{escape(value.text)}</f></c>'
    if isinstance(value, Decimal | int) and not isinstance(value, bool):
        style = ' s="1"' if isinstance(value, Decimal) else ""
        return f'<c r="{ref}"{style}><v>{value}</v></c>'
    if value in (None, ""):
        return ""
    return (f'<c r="{ref}" t="inlineStr"><is><t xml:space="preserve">'
            f'{escape(_clean(str(value)))}</t></is></c>')


def _sheet_name(name: str, used: set[str]) -> str:
    base = "".join(c for c in _clean(name) if c not in "[]:*?/\\")[:28] or "Sheet"
    found, number = base, 2
    while found.lower() in used:
        found, number = f"{base} {number}", number + 1
    used.add(found.lower())
    return found


_HEAD = '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
_MAIN = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
_REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
_PKG = "http://schemas.openxmlformats.org/package/2006"
_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml"


def xlsx(sheets: list[tuple[str, list[list]]]) -> bytes:
    used: set[str] = set()
    names = [_sheet_name(name, used) for name, _ in sheets]
    numbers = range(1, len(sheets) + 1)
    parts = {
        "[Content_Types].xml": f'{_HEAD}<Types xmlns="{_PKG}/content-types">'
        '<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.'
        'relationships+xml"/><Default Extension="xml" ContentType="application/xml"/>'
        f'<Override PartName="/xl/workbook.xml" ContentType="{_TYPE}.sheet.main+xml"/>'
        f'<Override PartName="/xl/styles.xml" ContentType="{_TYPE}.styles+xml"/>'
        + "".join(
            f'<Override PartName="/xl/worksheets/sheet{i}.xml" '
            f'ContentType="{_TYPE}.worksheet+xml"/>' for i in numbers)
        + "</Types>",
        "_rels/.rels": f'{_HEAD}<Relationships xmlns="{_PKG}/relationships">'
        f'<Relationship Id="rId1" Type="{_REL}/officeDocument" Target="xl/workbook.xml"/>'
        "</Relationships>",
        "xl/workbook.xml": f'{_HEAD}<workbook xmlns="{_MAIN}" xmlns:r="{_REL}"><sheets>'
        + "".join(
            f'<sheet name="{escape(n, {chr(34): "&quot;"})}" sheetId="{i}" r:id="rId{i}"/>'
            for i, n in zip(numbers, names))
        + '</sheets><calcPr fullCalcOnLoad="1"/></workbook>',
        "xl/_rels/workbook.xml.rels": f'{_HEAD}<Relationships xmlns="{_PKG}/relationships">'
        + "".join(
            f'<Relationship Id="rId{i}" Type="{_REL}/worksheet" '
            f'Target="worksheets/sheet{i}.xml"/>' for i in numbers)
        + f'<Relationship Id="rId{len(sheets) + 1}" Type="{_REL}/styles" Target="styles.xml"/>'
        "</Relationships>",
        # Style 1 shows two decimals with thousands separators (built-in format 4).
        "xl/styles.xml": f'{_HEAD}<styleSheet xmlns="{_MAIN}">'
        '<fonts count="1"><font><sz val="11"/><name val="Calibri"/></font></fonts>'
        '<fills count="1"><fill><patternFill patternType="none"/></fill></fills>'
        '<borders count="1"><border/></borders>'
        '<cellStyleXfs count="1"><xf/></cellStyleXfs>'
        '<cellXfs count="2"><xf/><xf numFmtId="4" applyNumberFormat="1"/></cellXfs>'
        "</styleSheet>",
    }
    for i, (_, rows) in zip(numbers, sheets):
        body = "".join(
            f'<row r="{r}">'
            + "".join(_cell(v, f"{column(c)}{r}") for c, v in enumerate(row))
            + "</row>"
            for r, row in enumerate(rows, 1))
        parts[f"xl/worksheets/sheet{i}.xml"] = (
            f'{_HEAD}<worksheet xmlns="{_MAIN}"><cols>'
            '<col min="1" max="1" width="34" customWidth="1"/>'
            '<col min="2" max="8" width="18" customWidth="1"/></cols>'
            f"<sheetData>{body}</sheetData></worksheet>")
    out = io.BytesIO()
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as file:
        for name, text in parts.items():
            file.writestr(name, text)
    return out.getvalue()


LINES_PER_PAGE = 54


def pdf(title: str, sections: list[tuple[str, list[str]]]) -> bytes:
    """A plain A4 report: a title, then headed blocks of lines."""
    lines: list[tuple[str, int]] = [(title, 16), ("", 10)]
    for heading, rows in sections:
        lines += [(heading, 13), *((row, 10) for row in rows), ("", 10)]
    pages = [lines[i:i + LINES_PER_PAGE] for i in range(0, len(lines), LINES_PER_PAGE)]

    def text(value: str) -> bytes:
        raw = _clean(value).replace("→", "->").encode("cp1252", "replace")
        return raw.replace(b"\\", b"\\\\").replace(b"(", b"\\(").replace(b")", b"\\)")

    # 1 catalog, 2 page list, 3 font, then a page and its content for each page.
    objects: list[bytes] = [
        b"<< /Type /Catalog /Pages 2 0 R >>",
        b"<< /Type /Pages /Kids [%s] /Count %d >>" % (
            b" ".join(b"%d 0 R" % (4 + 2 * i) for i in range(len(pages))), len(pages)),
        b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>",
    ]
    for number, page in enumerate(pages):
        stream, y = [], 800
        for value, size in page:
            if value:
                stream.append(b"BT /F1 %d Tf 50 %d Td (%s) Tj ET" % (size, y, text(value)))
            y -= 14
        content = b"\n".join(stream)
        objects.append(
            b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] "
            b"/Resources << /Font << /F1 3 0 R >> >> /Contents %d 0 R >>" % (5 + 2 * number))
        objects.append(b"<< /Length %d >>\nstream\n%s\nendstream" % (len(content), content))
    out = bytearray(b"%PDF-1.4\n")
    offsets = []
    for number, body in enumerate(objects, 1):
        offsets.append(len(out))
        out += b"%d 0 obj\n%s\nendobj\n" % (number, body)
    start = len(out)
    out += b"xref\n0 %d\n0000000000 65535 f \n" % (len(objects) + 1)
    out += b"".join(b"%010d 00000 n \n" % offset for offset in offsets)
    out += b"trailer\n<< /Size %d /Root 1 0 R >>\nstartxref\n%d\n%%%%EOF\n" % (
        len(objects) + 1, start)
    return bytes(out)
