"""The first screen: choose one of the modes."""

from datetime import date, timedelta
from decimal import Decimal

import flet as ft

from data.repository import ConflictError, RepositoryError
from i18n import tr
from logic import budget as b
from logic import wealth as w
from logic.formatting import day, money
from screens.agenda import _TITLES as TITLES
from screens.agenda import backup_once, due_alerts
from screens.budget import CATEGORIES, _dialog, _field, _number, housing
from screens.common import (
    card, grid, heading, muted, pair, primary_button, secondary_button, title,
)


def _mode(app, icon, name: str, text: str, tab: int, rows: list) -> ft.Control:
    return card(
        ft.Row(spacing=12, controls=[ft.Icon(icon, size=40), ft.Container(
            expand=True, content=heading(name))]),
        muted(text),
        *rows,
        secondary_button(tr("Open"), lambda e: app.go(tab), ft.Icons.ARROW_FORWARD),
    )


def _summary(app, security: list) -> ft.Control:
    """The figures that matter now, and the one thing done every day."""
    rows: list[ft.Control] = [heading(tr("Summary"))]
    today = date.today()
    try:
        budget = app.repo.budget()
        spent = sum((v for _, v in w.spending(budget, f"{today:%Y-%m}")), Decimal(0))
        if budget.salary:
            left = b.month_plan(budget, housing(app), today.month).left
            rows.append(pair(tr("Left this month"), money(left)))
        rows.append(pair(tr("Spent this month"), money(spent)))
    except RepositoryError:
        pass
    try:
        for alert in sorted(due_alerts(app), key=lambda a: a.due)[:3]:
            name = alert.subject if alert.kind == "reminder" else tr(TITLES[alert.kind])
            rows.append(pair(name, day(alert.due)))
    except RepositoryError:
        pass
    rows += security
    rows.append(primary_button(tr("Add expense"), lambda e: quick_expense(app), ft.Icons.ADD))
    return card(*rows)


def quick_expense(app) -> None:
    amount = _field(tr("Amount, €"))
    what = ft.TextField(label=tr("What was it?"), max_length=60)
    kind = ft.Dropdown(label=tr("Category"), value="", options=[
        ft.DropdownOption(key="", text=tr("Automatic")),
        *[ft.DropdownOption(key=k, text=tr(v)) for k, v in CATEGORIES.items()]])

    def submit():
        value = _number(amount)
        if not value:
            amount.error = tr("Enter a number.")
            return False
        def add():
            app.repo.save_budget(w.add_expense(
                app.repo.budget(), date.today(), value, what.value or "", kind.value or ""))

        try:
            add()
        except ConflictError:
            add()  # only adds a line, so it is safe over the newer budget
        return True

    _dialog(app, tr("Add expense"), [amount, what, kind], submit)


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
        title(tr("Today")),
        _summary(app, security),
        title(tr("What do you want to do?")),
        grid([
            _mode(app, ft.Icons.REAL_ESTATE_AGENT_OUTLINED, tr("Property and works"),
                  tr("Budget, expenses, loan, value and floor plan."), 0,
                  [pair(tr("Spent"), money(summary.house.spent.total))]),
            _mode(app, ft.Icons.TIMELINE_OUTLINED, tr("House timeline"),
                  tr("Works, payments, tenants, repairs and photos, newest first."), 10, []),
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
