"""Gmail file storage, against an in-memory mailbox (no network)."""

import imaplib
import re
from email import message_from_bytes, policy

import pytest
from pydantic import SecretStr

from app.services import file_links
from app.services.gmail_files import LABEL, GmailError, GmailFiles
from app.storage import get_files
from tests.test_api import PDF, api, base, db, expense, house, ok, room, upload  # noqa: F401


class FakeMailbox:
    """The few IMAP commands Bastion uses."""

    def __init__(self):
        self.messages: dict[bytes, bytes] = {}
        self.trash: list[bytes] = []
        self.password = "abcdabcdabcdabcd"

    def __call__(self, host, **kwargs):
        assert host == "imap.gmail.com" and kwargs["ssl_context"].check_hostname
        return self

    def login(self, address, password):
        if password != self.password:
            raise imaplib.IMAP4.error(f"bad credentials {password}")

    def create(self, label):
        return "NO", [b"exists"]

    def select(self, label):
        assert label == LABEL
        return "OK", [b"1"]

    def logout(self):
        pass

    def append(self, label, flags, date, data):
        self.messages[str(len(self.messages) + len(self.trash) + 1).encode()] = data
        return "OK", []

    def uid(self, command, *args):
        if command == "SEARCH":
            wanted = args[2].strip('"')
            found = [uid for uid, data in self.messages.items()
                     if message_from_bytes(data, policy=policy.default)["Message-ID"] == wanted]
            return "OK", [b" ".join(found)]
        if command == "FETCH":
            return "OK", [(b"header", self.messages[args[0]]), b")"]
        assert args[1:] == ("+X-GM-LABELS", "(\\Trash)")
        self.trash.append(self.messages.pop(args[0]))
        return "OK", []


@pytest.fixture
def mailbox():
    return FakeMailbox()


@pytest.fixture
def store(mailbox):
    return GmailFiles("x@gmail.com", mailbox.password, connect=mailbox)


def test_round_trip_and_bin(store, mailbox):
    store.upload("h/e/1-fatura.pdf", PDF, "application/pdf", "2026-12-01 Loja Açúcar\nLda")
    subject = message_from_bytes(mailbox.messages[b"1"], policy=policy.default)["Subject"]
    assert subject == "2026-12-01 Loja Açúcar Lda fatura.pdf"
    assert store.download("h/e/1-fatura.pdf") == PDF
    assert store.download("h/e/2-other.pdf") is None
    store.remove(["h/e/1-fatura.pdf", "h/e/missing"])
    assert not mailbox.messages and len(mailbox.trash) == 1


def test_refused_sign_in_does_not_leak_the_password(mailbox):
    store = GmailFiles("x@gmail.com", "wrong-secret", connect=mailbox)
    with pytest.raises(GmailError) as error:
        store.download("h/e/1-a.pdf")
    assert "wrong-secret" not in str(error.value) and error.value.__suppress_context__


def test_link_tokens(monkeypatch):
    token = file_links.make_token("h/e/1-a.pdf", 60)
    assert file_links.read_token(token) == "h/e/1-a.pdf"
    body, _, signature = token.partition(".")
    other = file_links.make_token("h/e/2-b.pdf", 60).partition(".")[0]
    for forged in (f"{other}.{signature}", body, "", "é.é", f"{body}.é"):
        assert file_links.read_token(forged) is None
    assert file_links.read_token(file_links.make_token("h/e/1-a.pdf", -1)) is None


def test_api_uses_gmail_when_configured(api, db, base, expense, settings, mailbox, monkeypatch):
    settings.gmail_address = "x@gmail.com"
    settings.gmail_app_password = SecretStr(mailbox.password)
    original = GmailFiles.__init__
    monkeypatch.setattr(
        GmailFiles, "__init__", lambda self, a, p: original(self, a, p, connect=mailbox)
    )
    assert get_files not in api.app.dependency_overrides
    stored = ok(upload(api, base, expense), 201)
    assert not db.files and len(mailbox.messages) == 1

    path = f"{base}/expenses/{expense['id']}/attachments/{stored['id']}"
    link = ok(api.get(f"{path}/url"))["url"]
    del api.headers["Authorization"]  # the link alone opens the file
    response = api.get(link)
    assert response.content == PDF and response.headers["content-type"] == "application/pdf"
    assert response.headers["cache-control"] == "no-store"
    assert api.get("/files/forged.token").status_code == 404


def test_deleting_an_expense_bins_its_files(api, base, expense, settings, mailbox, monkeypatch):
    settings.gmail_address = "x@gmail.com"
    settings.gmail_app_password = SecretStr(mailbox.password)
    original = GmailFiles.__init__
    monkeypatch.setattr(
        GmailFiles, "__init__", lambda self, a, p: original(self, a, p, connect=mailbox)
    )
    ok(upload(api, base, expense), 201)
    ok(api.delete(f"{base}/expenses/{expense['id']}"), 204)
    assert not mailbox.messages and len(mailbox.trash) == 1
