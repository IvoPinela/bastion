"""The app shell and sign-in screen build without a running client."""

import asyncio
from types import SimpleNamespace
from uuid import uuid4

import flet as ft
import pytest

import ui
from config import Config
from data.demo import demo_repository
from data.memory import InMemoryRepository
from data.repository import RepositoryError, SignedOutError


class Page(SimpleNamespace):
    def __init__(self, web=True):
        super().__init__(width=375, web=web, controls=[], views=[SimpleNamespace()], dialogs=[])

    def update(self):
        pass

    def show_dialog(self, dialog):
        self.dialogs.append(dialog)


def texts(control):
    """Every string shown by a control and its children."""
    if isinstance(control, str):
        return [control]
    if isinstance(control, list):
        return [t for child in control for t in texts(child)]
    found = []
    for name in ("value", "content", "controls", "label", "title"):
        child = getattr(control, name, None)
        if isinstance(child, (str, list, ft.Control)):
            found += texts(child)
    return found


def shown(page):
    return " | ".join(texts(page.controls))


class Broken(InMemoryRepository):
    def __init__(self, error):
        super().__init__()
        self.error = error

    def list_houses(self):
        raise self.error


def test_demo_renders():
    page = Page()
    ui.BastionApp(page, demo_repository()).render()
    assert "Oak Street house" in shown(page) or "Left to spend" in shown(page)


def test_account_without_houses():
    page = Page()
    ui.BastionApp(page, InMemoryRepository()).render()
    assert "No houses yet" in shown(page)


def test_unreachable_server_shows_a_retry():
    page = Page()
    ui.BastionApp(page, Broken(RepositoryError("Cannot reach the API"))).render()
    assert "Cannot reach the API" in shown(page) and "Try again" in shown(page)


def test_ended_session_returns_to_sign_in():
    messages = []
    app = ui.BastionApp(Page(), Broken(SignedOutError("Session ended")), messages.append)
    app.render()
    assert messages == ["Session ended"]


@pytest.mark.parametrize("web", [True, False])
def test_sign_in_screen_and_demo(monkeypatch, web):
    config = Config("http://10.0.0.2:8000", "https://x.supabase.co", "sb_publishable_x")
    monkeypatch.setattr(ui, "load_config", lambda: config)
    page = Page(web)
    ui.build_page(page)
    assert "Sign in" in shown(page) and "Try the demo" in shown(page)
    assert ("Server address" in shown(page)) is (not web)


def test_without_settings_sign_in_is_disabled(monkeypatch):
    monkeypatch.setattr(ui, "load_config", lambda: Config())
    page = Page()
    ui.build_page(page)
    assert "Sign-in is not set up" in shown(page)
