"""Texts in English, Portuguese, Spanish, French and German.

The English text is the key. ``catalog.txt`` has one line per text:
``english|pt|es|fr|de``, with ``{0}``, ``{1}`` for the changing parts.
"""

from pathlib import Path

import flet as ft

LANGUAGES = {"en": "English", "pt": "Português", "es": "Español", "fr": "Français",
             "de": "Deutsch"}


def _load() -> dict[str, dict[str, str]]:
    catalog: dict[str, dict[str, str]] = {code: {} for code in LANGUAGES if code != "en"}
    text = "\n".join(
        f.read_text(encoding="utf-8") for f in sorted(Path(__file__).parent.glob("*.txt"))
    )
    for line in text.splitlines():
        if line:
            english, *others = line.split("|")
            for code, value in zip(catalog, others, strict=True):
                catalog[code][english] = value
    return catalog


CATALOG = _load()
_fallback = "en"


def _page():
    try:
        return ft.context.page
    except Exception:  # outside a running app
        return None


def language() -> str:
    """The language of the current session."""
    chosen = getattr(_page(), "data", None)
    return chosen if chosen in LANGUAGES else _fallback


def set_language(page, code: str) -> None:
    global _fallback
    if code not in LANGUAGES:
        return
    page.data = code
    if _page() is None:
        _fallback = code


def tr(text: str, *values) -> str:
    """``text`` in the current language; unknown texts stay as they are."""
    found = CATALOG.get(language(), {}).get(text, text)
    return found.format(*values) if values else found
