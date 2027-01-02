"""Invented network data for the demo."""

from datetime import UTC, datetime, timedelta
from uuid import uuid4

from i18n import tr
from data.security import Alert, Device, Port, Scanner


def seed_security(repo, house_id) -> None:
    """Invented devices and alerts for the demo. ``repo`` is a ``SecurityMemory``."""
    now = datetime.now(UTC)
    scanned, before = now - timedelta(hours=3), now - timedelta(days=20)
    rooms = {r.name: r.id for r in repo.list_rooms(house_id)}

    def device(last, name, hostname, vendor, known, ports=(), room=None):
        return Device(
            uuid4(), house_id, f"3c:52:82:00:00:{last:02x}", f"192.168.1.{last}", hostname,
            vendor, name, rooms.get(tr(room) if room else None), known, before, scanned,
            tuple(Port(n, "tcp", s, True, before, scanned) for n, s in ports),
        )

    router = device(1, tr("Router"), "gateway", "Example Networks", True,
                    ((53, "domain"), (80, "http"), (443, "https")))
    camera = device(23, tr("Hall camera"), "ipcam", "Example Cameras", True,
                    ((23, "telnet"), (554, "rtsp")), "Living room")
    stranger = device(57, None, "android-7f3a", None, False)

    def alert(found, kind, severity, message):
        return Alert(uuid4(), house_id, found.id, kind, severity, message, scanned)

    repo.add_security_data(
        scanners=[Scanner(uuid4(), house_id, tr("Office PC"), None, scanned)],
        devices=[router, camera, stranger],
        alerts=[
            alert(camera, "risky_port", "critical",
                  f"Risky open port on {camera.ip} ({camera.mac}): 23/tcp."),
            alert(stranger, "new_device", "warning",
                  f"A new device joined your network: {stranger.ip} ({stranger.mac})."),
        ],
    )
