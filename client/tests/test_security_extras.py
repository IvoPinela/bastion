"""Action plan, week's changes and security report."""

import io
import zipfile
from datetime import UTC, datetime
from types import SimpleNamespace

from data.demo import demo_repository
from logic.security_plan import actions, recent_changes
from screens.security import assess, find_risk
from screens.security_extras import guide_card, overview, report_pdf, report_xlsx


def _demo():
    repo = demo_repository()
    house = repo.list_houses()[0]
    devices = repo.list_devices(house.id)
    status = assess(repo.list_scanners(house.id), devices, repo.list_alerts(house.id),
                    datetime.now(UTC))
    return repo, house, devices, status


def test_the_most_urgent_comes_first():
    _, _, devices, status = _demo()
    found = actions(devices, status.stale, True, find_risk)
    assert found[0].severity == "critical" and found[0].subject == "Hall camera"
    assert [a.severity for a in found] == sorted(
        (a.severity for a in found), key=["critical", "warning", "info"].index)
    assert any("recognise" in a.why for a in found)
    assert actions([], True, True, find_risk)[0].subject == ""
    assert actions([], False, False, find_risk) == []


def test_changes_of_the_week():
    _, _, devices, _ = _demo()
    assert recent_changes(devices, datetime.now(UTC)) == (0, 0)
    assert recent_changes(devices, devices[0].first_seen_at)[0] == len(devices)


def test_reports_and_cards():
    repo, house, devices, status = _demo()
    data = report_pdf(house.name, devices, status, find_risk)
    assert data.startswith(b"%PDF") and b"Hall camera" in data
    with zipfile.ZipFile(io.BytesIO(report_xlsx(devices, status, find_risk))) as book:
        assert "Hall camera" in book.read("xl/worksheets/sheet1.xml").decode()
    app = SimpleNamespace(house=house, repo=repo)
    assert overview(app, devices, status, find_risk) and guide_card()
