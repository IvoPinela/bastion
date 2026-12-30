import re

import i18n
from i18n import CATALOG, tr


def test_every_translation_keeps_the_placeholders():
    for code, texts in CATALOG.items():
        for english, translated in texts.items():
            assert translated, (code, english)
            assert sorted(re.findall(r"\{\d\}", english)) == sorted(
                re.findall(r"\{\d\}", translated)), (code, english)


def test_translates_and_falls_back(monkeypatch):
    monkeypatch.setattr(i18n, "_fallback", "pt")
    assert tr("Save") == "Guardar"
    assert tr("{0} left", "€5.00") == "Restam €5.00"
    assert tr("Something new") == "Something new"
    monkeypatch.setattr(i18n, "_fallback", "en")
    assert tr("{0} left", "x") == "x left"
