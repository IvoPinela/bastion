"""Command line entry point: scan the configured ranges once and upload the result."""

import argparse
import json
import logging
import os
import sys
from pathlib import Path

from . import nmap
from .config import ConfigError, load
from .guard import RangeError
from .upload import UploadError, upload

ENV_FILE = Path(__file__).resolve().parent.parent / ".env"
log = logging.getLogger("bastion_scanner")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="bastion_scanner", description=__doc__)
    parser.add_argument("--dry-run", action="store_true", help="scan and print the result without uploading")
    args = parser.parse_args(argv)
    logging.basicConfig(level=logging.INFO, format="%(levelname)s %(message)s")

    try:
        config = load(os.environ, ENV_FILE, need_upload=not args.dry_run)
        executable = nmap.find(config.nmap_path)
        log.info("Scanning %s", ", ".join(map(str, config.ranges)))
        result = nmap.parse(nmap.run(executable, config.ranges), config.ranges)
        if result.timed_out:
            log.warning("Skipped %d host(s) that timed out", result.timed_out)
        if result.without_mac:
            log.warning("Skipped %d host(s) without a MAC address (this computer is one)", result.without_mac)
            if not result.payload["devices"]:
                raise nmap.ScanError("No MAC addresses found. Check Npcap and that the range is your own subnet")
        if args.dry_run:
            print(json.dumps(result.payload, indent=2))
            return 0
        summary = upload(config.api_url, config.token, result.payload)
    except (ConfigError, RangeError, nmap.ScanError, UploadError) as error:
        log.error("%s", error)
        return 1
    alerts = summary.get("alerts") if isinstance(summary, dict) else None
    log.info("Uploaded %d device(s); new alerts: %s", len(result.payload["devices"]),
             alerts if isinstance(alerts, int) else "unknown")
    return 0


if __name__ == "__main__":
    sys.exit(main())
