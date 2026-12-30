"""Entry point of the Bastion client (web and Android)."""

import argparse

import flet as ft

from ui import build_page

DEFAULT_PORT = 8550


def parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Run the Bastion client.")
    parser.add_argument(
        "--lan",
        action="store_true",
        help="listen on all network interfaces, so a phone on the same Wi-Fi can connect",
    )
    parser.add_argument("--port", type=int, default=DEFAULT_PORT)
    # Ignore unknown arguments that a packaged or wrapping runtime may add.
    return parser.parse_known_args(argv)[0]


def main() -> None:
    args = parse_args()
    ft.run(
        build_page,
        # Always a web view: the default desktop view would pip-install
        # flet-desktop at runtime. A packaged Android app ignores this.
        view=ft.AppView.WEB_BROWSER,
        # None binds all interfaces; the default is this computer only.
        host=None if args.lan else "127.0.0.1",
        port=args.port,
        # Serve the web engine locally instead of loading it from a CDN.
        no_cdn=True,
    )


if __name__ == "__main__":
    main()
