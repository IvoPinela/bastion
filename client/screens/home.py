"""The first screen: choose one of the modes."""

from datetime import date, timedelta

import flet as ft

from data.repository import RepositoryError
from i18n import tr
from logic.formatting import money
from screens.agenda import backup_once, due_alerts
from screens.common import card, grid, heading, muted, pair, secondary_button, title


def _mode(app, icon, name: str, text: str, tab: int, rows: list) -> ft.Control:
    return card(
        ft.Row(spacing=12, controls=[ft.Icon(icon, size=40), ft.Container(
            expand=True, content=heading(name))]),
        muted(text),
        *rows,
        secondary_button(tr("Open"), lambda e: app.go(tab), ft.Icons.ARROW_FORWARD),
    )


def home_view(app) -> list[ft.Control]:
    house_id = app.house.id
    summary = app.repo.summary(house_id)
    security: list[ft.Control] = []
    try:
        found = app.repo.list_devices(house_id)
        open_alerts = [a for a in app.repo.list_alerts(house_id) if a.acknowledged_at is None]
        security = [pair(tr("Open alerts"), str(len(open_alerts)))]
    except RepositoryError:
        pass  # the menu still works without the network data
    due: list[ft.Control] = []
    try:
        limit = date.today() + timedelta(days=30)
        due = [pair(tr("Deadlines this month"),
                    str(sum(a.due <= limit for a in due_alerts(app))))]
    except RepositoryError:
        pass
    backup_once(app)
    return [
        title(tr("What do you want to do?")),
        grid([
            _mode(app, ft.Icons.REAL_ESTATE_AGENT_OUTLINED, tr("Property and works"),
                  tr("Budget, expenses, loan, value and floor plan."), 0,
                  [pair(tr("Spent"), money(summary.house.spent.total))]),
            _mode(app, ft.Icons.SECURITY_OUTLINED, tr("Cybersecurity"),
                  tr("Devices on your network, open ports and alerts."), 5, security),
            _mode(app, ft.Icons.LIGHTBULB_OUTLINE, tr("Smart home"),
                  tr("Lights and sockets through Home Assistant."), 6, []),
            _mode(app, ft.Icons.SAVINGS_OUTLINED, tr("My money"),
                  tr("Salary, pockets, savings certificates and what is left each month."), 7, []),
            _mode(app, ft.Icons.TRAVEL_EXPLORE_OUTLINED, tr("Similar houses"),
                  tr("Homes like yours for sale or rent, with links and a map."), 8, []),
            _mode(app, ft.Icons.NOTIFICATIONS_ACTIVE_OUTLINED, tr("Deadlines and taxes"),
                  tr("Late rent, contracts, insurance, IMI and the summary for the tax return."),
                  9, due),
        ]),
    ]
