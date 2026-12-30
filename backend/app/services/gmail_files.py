"""Invoice files kept as messages in a dedicated Gmail mailbox, over IMAP.

Each file is one message under the ``Bastion`` label. The database keeps the same
``storage_path`` as with Supabase Storage; its hash is the message's Message-ID.
Who may reach a path is decided by the caller, through Row Level Security.
"""

import hashlib
import imaplib
import ssl
from collections.abc import Iterator
from contextlib import contextmanager
from email import message_from_bytes, policy
from email.message import EmailMessage

HOST = "imap.gmail.com"
LABEL = "Bastion"
TIMEOUT = 30


class GmailError(Exception):
    """Gmail could not be reached or refused. The message carries no credentials."""


def message_id(path: str) -> str:
    return f"<{hashlib.sha256(path.encode()).hexdigest()}@bastion.invalid>"


class GmailFiles:
    def __init__(self, address: str, password: str, connect=imaplib.IMAP4_SSL):
        self.address = address
        self._password = password
        self._connect = connect

    @contextmanager
    def _mailbox(self) -> Iterator[imaplib.IMAP4]:
        try:
            box = self._connect(HOST, ssl_context=ssl.create_default_context(), timeout=TIMEOUT)
            try:
                box.login(self.address, self._password)
                box.create(LABEL)  # answers NO when it already exists
                _ok(box.select(LABEL))
                yield box
            finally:
                box.logout()
        except (imaplib.IMAP4.error, OSError, UnicodeError):
            raise GmailError("Gmail is unavailable or refused the sign-in") from None

    def upload(self, path: str, data: bytes, mime_type: str, title: str = "") -> None:
        name = path.rsplit("/", 1)[-1].partition("-")[2] or "file"
        message = EmailMessage()
        message["From"] = message["To"] = self.address
        message["Subject"] = " ".join(f"{title} {name}".split())
        message["Message-ID"] = message_id(path)
        message.set_content(f"Saved by Bastion. Do not edit this message.\n{path}\n")
        maintype, subtype = mime_type.split("/", 1)
        message.add_attachment(data, maintype=maintype, subtype=subtype, filename=name)
        with self._mailbox() as box:
            _ok(box.append(LABEL, "(\\Seen)", None, message.as_bytes(policy=policy.SMTP)))

    def download(self, path: str) -> bytes | None:
        """The file's content, or None if there is no message for it."""
        with self._mailbox() as box:
            for uid in _find(box, path):
                parts = _ok(box.uid("FETCH", uid, "(BODY.PEEK[])"))
                message = message_from_bytes(parts[0][1], policy=policy.default)
                for attachment in message.iter_attachments():
                    return attachment.get_payload(decode=True)
        return None

    def remove(self, paths: list[str]) -> None:
        """Move the files to Gmail's bin. A file already gone is not an error."""
        if not paths:
            return
        with self._mailbox() as box:
            for path in paths:
                for uid in _find(box, path):
                    _ok(box.uid("STORE", uid, "+X-GM-LABELS", "(\\Trash)"))


def _ok(reply: tuple) -> list:
    status, data = reply
    if status != "OK":
        raise imaplib.IMAP4.error("command refused")
    return data


def _find(box: imaplib.IMAP4, path: str) -> list[bytes]:
    data = _ok(box.uid("SEARCH", "HEADER", "Message-ID", f'"{message_id(path)}"'))
    return data[0].split() if data and data[0] else []
