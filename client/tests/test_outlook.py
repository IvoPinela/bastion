"""Land and price factors, equity, exports and the outlook screen."""

import io
import zipfile
from decimal import Decimal as D
from types import SimpleNamespace
from xml.dom.minidom import parseString

import flet as ft

from data.demo import demo_repository
from logic.export import Formula, column, pdf, xlsx
from logic.outlook import equity, estimate, share_of
from screens.outlook import outlook_view
from screens.report import report, workbook
from screens.security_help import security_help


def _app():
    repo = demo_repository()
    return SimpleNamespace(
        repo=repo, house=repo.list_houses()[0], page=SimpleNamespace(width=1024),
        wide=True, picker=ft.FilePicker(),
    )


def test_sums_by_hand():
    assert estimate(D("100"), D("2000"), D("5"), D("50"), D("100")) == (D("210000.00"), D("5000.00"))
    assert share_of(D("64000"), D("8.5")) == D("5440.00")
    years = equity(D("100000"), D("10"), [D("60000")] * 13)
    assert (years[1].value, years[1].debt, years[1].yours) == (
        D("110000.00"), D("60000"), D("50000.00"))
    assert years[-1].debt == 0


def test_workbook_is_well_formed_and_text_never_becomes_a_formula():
    data = xlsx([("A", [["=1+1", D("2.50"), Formula("B1*2")]]), ("A", [])])
    with zipfile.ZipFile(io.BytesIO(data)) as file:
        for name in file.namelist():
            parseString(file.read(name))
        sheet = file.read("xl/worksheets/sheet1.xml").decode()
    assert "<t xml:space=\"preserve\">=1+1</t>" in sheet and "<f>B1*2</f>" in sheet
    assert [column(i) for i in (0, 25, 26)] == ["A", "Z", "AA"]


def test_pdf_offsets_and_brackets():
    data = pdf("Casa (1)", [("Áreas €", ["a\\b"] * 120)])
    assert data.startswith(b"%PDF-1.4") and data.rstrip().endswith(b"%%EOF")
    assert b"/Count 3" in data and b"Casa \\(1\\)" in data
    start = int(data.split(b"startxref\n")[1].split()[0])
    assert data[start:start + 4] == b"xref"
    first = int(data[start:].split(b"\n")[3].split()[0])
    assert data[first:first + 7] == b"1 0 obj"


def test_demo_house_exports_and_draws():
    app = _app()
    with zipfile.ZipFile(io.BytesIO(workbook(app))) as file:
        assert len([n for n in file.namelist() if "worksheets" in n]) == 5
    assert report(app).startswith(b"%PDF")
    assert outlook_view(app) and security_help()
