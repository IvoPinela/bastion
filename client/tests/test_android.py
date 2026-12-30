import ast
import asyncio
import struct
import sys
import tomllib
from pathlib import Path
from types import SimpleNamespace

import pytest

from logic.navigation import Back, back_target
from screens.back_button import bind_back_button

CLIENT = Path(__file__).resolve().parents[1]
CONFIG = tomllib.loads((CLIENT / "pyproject.toml").read_text(encoding="utf-8"))
EXCLUDED = CONFIG["tool"]["flet"]["app"]["exclude"]


def packaged_sources():
    for path in CLIENT.rglob("*.py"):
        if path.relative_to(CLIENT).parts[0] not in [*EXCLUDED, "build"]:
            yield path


# Imported inside try, for the computer only: there is no Android build of them.
OPTIONAL = {"pypdfium2"}


def test_every_import_is_packaged():
    local = {p.stem for p in CLIENT.glob("*.py")} | {
        p.name for p in CLIENT.iterdir() if p.is_dir() and p.name not in EXCLUDED
    }
    declared = {
        d.split("==")[0].split(">=")[0].split("[")[0].strip().replace("-", "_")
        for d in CONFIG["project"]["dependencies"]
    }
    missing = set()
    for path in packaged_sources():
        for node in ast.walk(ast.parse(path.read_text(encoding="utf-8"))):
            if isinstance(node, ast.Import):
                names = [a.name for a in node.names]
            elif isinstance(node, ast.ImportFrom) and not node.level:
                names = [node.module]
            else:
                continue
            for name in names:
                top = name.split(".")[0]
                if top not in local | declared | OPTIONAL | sys.stdlib_module_names:
                    missing.add(f"{path.name}: {top}")
    assert not missing


def test_only_internet_permission():
    assert CONFIG["tool"]["flet"]["android"]["permission"] == {
        "android.permission.INTERNET": True
    }


@pytest.mark.parametrize("name", ["icon.png", "splash.png", "splash_dark.png"])
def test_artwork_is_square_1024(name):
    data = (CLIENT / "assets" / name).read_bytes()
    assert data.startswith(b"\x89PNG")
    assert struct.unpack(">II", data[16:24]) == (1024, 1024)


@pytest.mark.parametrize(
    ("form_open", "tab", "expected"),
    [
        (True, 0, Back.CLOSE_FORM),
        (True, 2, Back.CLOSE_FORM),
        (False, 2, Back.HOME),
        (False, 0, Back.EXIT),
    ],
)
def test_back_target(form_open, tab, expected):
    assert back_target(form_open, tab) is expected


@pytest.mark.parametrize(
    ("form_open", "tab", "call", "leaves"),
    [(True, 0, "leave_form", False), (False, 1, "go", False), (False, 0, None, True)],
)
def test_back_button_handler(form_open, tab, call, leaves):
    calls, answers = [], []

    async def confirm_pop(value):
        answers.append(value)

    app = SimpleNamespace(
        form_screen=object() if form_open else None,
        tab=tab,
        leave_form=lambda: calls.append("leave_form"),
        go=lambda target: calls.append("go"),
    )
    root = SimpleNamespace(can_pop=True)
    bind_back_button(SimpleNamespace(views=[root]), lambda: app)
    asyncio.run(root.on_confirm_pop(SimpleNamespace(control=SimpleNamespace(confirm_pop=confirm_pop))))

    assert root.can_pop is False
    assert calls == ([call] if call else [])
    assert answers == [leaves]
