"""Check the Gmail settings by saving, reading and binning one small test file.

Run from the repository root:  .venv\\Scripts\\python backend\\check_gmail.py
"""

import sys
from uuid import uuid4

from app.config import get_settings
from app.services.gmail_files import GmailError
from app.storage import gmail_store


def main() -> int:
    store = gmail_store(get_settings())
    if store is None:
        print("Set GMAIL_ADDRESS and GMAIL_APP_PASSWORD in .env first.")
        return 1
    path, data = f"check/{uuid4().hex}-test.pdf", b"%PDF-1.7 Bastion test"
    try:
        store.upload(path, data, "application/pdf", "Bastion test")
        try:
            same = store.download(path) == data
        finally:
            store.remove([path])
        gone = store.download(path) is None
    except GmailError as error:
        print(f"Failed: {error}.")
        return 1
    print("Gmail works." if same and gone else f"Failed: read back={same}, removed={gone}.")
    return 0 if same and gone else 1


if __name__ == "__main__":
    sys.exit(main())
