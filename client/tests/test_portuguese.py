"""Fails when a new text has no Portuguese, and checks how dates and euros are written."""

import ast
import re
from datetime import date, datetime
from decimal import Decimal
from pathlib import Path

import pytest

import i18n
from data.demo import demo_repository
from logic.formatting import date_text, date_time_text, money, month_text, parse_day, rate
from screens.chart_kit import short

CLIENT = Path(__file__).resolve().parents[1]
PT = i18n.CATALOG["pt"]
SOURCES = [p for p in CLIENT.rglob("*.py")
           if p.relative_to(CLIENT).parts[0] not in ("build", "tests", "tools")]
# Names that are the same in Portuguese.
# Names, units and addresses that are the same in Portuguese.
SAME = {"Bastion", "Euribor", "MAC ", "PDF", "{value} cm", "https://",
        "\u00a9 OpenStreetMap contributors"}
UI_CALLS = {"Text", "TextSpan", "heading", "muted", "title", "answer", "notify",
            "primary_button", "secondary_button", "empty_state"}
UI_ARGUMENTS = {"label", "tooltip", "hint_text", "helper_text", "text", "semantics_label"}


def trees(paths):
    return [(p, ast.parse(p.read_text(encoding="utf-8"))) for p in paths]


def name_of(call: ast.Call) -> str:
    return getattr(call.func, "attr", getattr(call.func, "id", ""))


def constants(node) -> list[str]:
    if isinstance(node, ast.Constant) and isinstance(node.value, str):
        return [node.value]
    if isinstance(node, ast.IfExp):
        return constants(node.body) + constants(node.orelse)
    return []


def test_every_text_passed_to_tr_has_portuguese():
    missing = [
        f"{path.name}:{node.lineno} {text!r}"
        for path, tree in trees(SOURCES) for node in ast.walk(tree)
        if isinstance(node, ast.Call) and name_of(node) == "tr" and node.args
        for text in constants(node.args[0]) if text not in PT
    ]
    assert not missing


def test_no_text_reaches_the_screen_without_tr():
    missing = []
    for path, tree in trees(SOURCES):
        for node in ast.walk(tree):
            if not isinstance(node, ast.Call):
                continue
            shown = [k.value for k in node.keywords if k.arg in UI_ARGUMENTS]
            if name_of(node) in UI_CALLS:
                shown += node.args[:1]
            missing += [f"{path.name}:{node.lineno} {text!r}"
                        for value in shown for text in constants(value)
                        if re.search(r"[A-Za-z]{2}", re.sub(r"\{\w*\}", "", text))
                        and text not in SAME]
    assert not missing


def test_every_server_message_has_portuguese():
    backend = CLIENT.parent / "backend" / "app"
    parsed = trees(backend.rglob("*.py"))
    named = {target.id: node.value.value
             for _, tree in parsed for node in ast.walk(tree)
             if isinstance(node, ast.Assign) and isinstance(node.value, ast.Constant)
             for target in node.targets if isinstance(target, ast.Name)}
    found = set()
    for _, tree in parsed:
        for node in ast.walk(tree):
            if isinstance(node, ast.Call) and (
                    name_of(node) == "HTTPException" or name_of(node).endswith("Error")):
                for argument in node.args:
                    if isinstance(argument, ast.Name):
                        found.add(named.get(argument.id, ""))
                    found.update(constants(argument))
            # The refusals of the database, by error code: {"23505": (409, "...")}
            elif isinstance(node, ast.Tuple) and len(node.elts) == 2:
                found.update(constants(node.elts[1]))
    # Messages for the person are sentences; the rest are settings checks and codes.
    messages = {m for m in found if re.match(r"[A-Z][a-z]* .+ ", m) and "SUPABASE" not in m}
    assert messages and not sorted(messages - PT.keys())


def test_label_tables_have_portuguese():
    """Words kept in module tables and passed to ``tr`` later."""
    allowed = SAME | set(i18n.LANGUAGES.values())
    missing = []
    for path, tree in trees(SOURCES):
        if path.parent.name not in ("screens", "logic"):
            continue
        for node in tree.body:
            if not isinstance(node, ast.Assign) or not isinstance(node.targets[0], ast.Name):
                continue
            name = node.targets[0].id
            if not name.lstrip("_").startswith(("CAUSES", "KINDS", "PAYERS", "PHASES",
                                                "CATEGORIES", "MONTHS", "WEEKDAYS", "GROUPS",
                                                "BILL_NAMES", "SUB_NAMES")):
                continue
            values = node.value.values if isinstance(node.value, ast.Dict) else []
            for value in values:
                if isinstance(value, ast.Constant) and isinstance(value.value, str):
                    if re.match(r"[A-Z][a-z]", value.value) and value.value not in PT:
                        if value.value not in allowed:
                            missing.append(f"{path.name} {name} {value.value!r}")
    assert not missing


@pytest.fixture
def portuguese(monkeypatch):
    monkeypatch.setattr(i18n, "_fallback", "pt")


def test_dates_and_euros_in_portuguese(portuguese):
    assert money(Decimal("1234.5")) == "1\u00a0234,50\u00a0€"
    assert money(Decimal("-12")) == "-12,00\u00a0€"
    assert rate(Decimal("2.50")) == "2,5%"
    assert rate(Decimal("23")) == "23%"
    assert short(1500) == "1,5k\u00a0€"
    assert date_text(date(2027, 1, 22)) == "22/01/2027"
    assert date_time_text(datetime(2027, 1, 22, 9, 5)) == "22/01/2027 09:05"
    assert month_text("2027-01") == month_text(date(2027, 1, 22)) == "01/2027"


def test_dates_and_euros_in_other_languages():
    assert money(Decimal("1234.5")) == "€1,234.50"
    assert rate(Decimal("2.50")) == "2.5%"
    assert short(1500) == "€1.5k"
    assert date_text(date(2027, 1, 22)) == "22/01/2027"


def test_typed_dates():
    assert parse_day("22/01/2027") == parse_day("2027-01-22") == date(2027, 1, 22)
    for wrong in ("31/02/2027", "22/01", "yesterday"):
        with pytest.raises(ValueError):
            parse_day(wrong)


def test_demo_is_in_portuguese(portuguese):
    repo = demo_repository()
    home = repo.list_houses()[0]
    assert home.name == PT["Oak Street house"]
    assert PT["Kitchen"] in [room.name for room in repo.list_rooms(home.id)]
    assert repo.tenants(home.id)[0].name.startswith("Inquilino")
