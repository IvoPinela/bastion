import sys
from pathlib import Path

# Make the client modules importable from any working directory.
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import pytest  # noqa: E402


@pytest.fixture(autouse=True)
def _no_real_gmail(monkeypatch):
    """Tests must never reach the mailbox configured in ``.env``."""
    monkeypatch.setenv("GMAIL_ADDRESS", "")
    monkeypatch.setenv("GMAIL_APP_PASSWORD", "")
