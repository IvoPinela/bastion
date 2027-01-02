"""Deadlines of the house, the summary for the income tax and the backup."""

import threading
from datetime import date

import flet as ft

from data.repository import RepositoryError
from i18n import tr
from logic.agenda import REPEATS, Alert, Reminder, alerts, tax_csv, tax_rows, totals
from logic.export import pdf
from logic.formatting import money
from screens.common import card, grid, heading, muted, pair, secondary_button, title
from screens.plan import _dialog
from screens.tenants import _date_text, _parse_date

_TITLES = {
    "rent": "Rent of this month not written down", "contract_end": "Contract ends",
    "anniversary": "Contract anniversary: the rent may be updated",
    "certificate": "Energy certificate expires", "imi": "Property tax (IMI) to pay",
    "insurance": "Insurance ends",
}
_ICONS = {
    "rent": ft.Icons.PAYMENTS_OUTLINED, "contract_end": ft.Icons.EVENT_BUSY_OUTLINED,
    "anniversary": ft.Icons.CAKE_OUTLINED, "certificate": ft.Icons.ENERGY_SAVINGS_LEAF_OUTLINED,
    "imi": ft.Icons.ACCOUNT_BALANCE_OUTLINED,
    "insurance": ft.Icons.SHIELD_OUTLINED, "reminder": ft.Icons.NOTIFICATIONS_OUTLINED,
}


def due_alerts(app) -> list[Alert]:
    repo, house_id = app.repo, app.house.id
    found = repo.property(house_id)
    return alerts(date.today(), repo.tenants(house_id), repo.tenant_events(house_id),
                  found.profile.energy_year, found.costs, repo.reminders(house_id))


def backup_once(app) -> None:
    """One copy a day, made quietly the first time the app is opened."""
    if app.repo.is_demo or getattr(app, "backed_up", False):
        return
    app.backed_up = True

    def run() -> None:
        try:
            app.repo.backup(auto=True)
        except RepositoryError:
            pass  # the button in the screen says why

    threading.Thread(target=run, daemon=True).start()


def _add(app) -> None:
    house_id = app.house.id
    name = ft.TextField(label=tr("What to remember"), autofocus=True,
                        hint_text=tr("Home insurance"))
    due = ft.TextField(label=tr("Date (day/month/year)"), hint_text="01/02/2027")
    repeat = ft.Dropdown(label=tr("Repeat"), value="12", options=[
        ft.DropdownOption(key=str(k), text=tr(v)) for k, v in REPEATS.items()])

    def submit():
        day = _parse_date(due.value or "")
        due.error = None if day else tr("Use day/month/year.")
        name.error = None if (name.value or "").strip() else tr("Enter a name.")
        if due.error or name.error:
            return False
        app.repo.add_reminder(house_id, Reminder(None, name.value, day, int(repeat.value)))

    _dialog(app, tr("Add reminder"), [name, due, repeat], submit)


def _alert_card(app, alert: Alert) -> ft.Control:
    house_id, today = app.house.id, date.today()
    days = (alert.due - today).days
    when = (tr("{0} days late", -days) if days < 0 else
            tr("Today") if days == 0 else tr("In {0} days", days))
    name = alert.subject if alert.kind == "reminder" else tr(_TITLES[alert.kind])
    rows: list[ft.Control] = [
        ft.Row(spacing=12, controls=[
            ft.Icon(_ICONS[alert.kind], color=ft.Colors.ERROR if days <= 7 else None),
            ft.Container(expand=True, content=heading(name))]),
        pair(_date_text(alert.due), when),
    ]
    if alert.kind != "reminder" and alert.subject:
        rows.append(muted(alert.subject))
    if alert.amount:
        rows.append(pair(tr("Amount"), money(alert.amount)))
    if alert.reminder_id:
        def finish(e):
            app.attempt(lambda: app.repo.finish_reminder(house_id, alert.reminder_id))
            app.render()

        def remove(e):
            app.attempt(lambda: app.repo.delete_reminder(house_id, alert.reminder_id))
            app.render()

        rows.append(ft.Row(wrap=True, controls=[
            secondary_button(tr("Done"), finish, ft.Icons.CHECK),
            secondary_button(tr("Delete"), remove, ft.Icons.DELETE_OUTLINE)]))
    return card(*rows)


def _tax_card(app) -> ft.Control:
    repo, house_id, today = app.repo, app.house.id, date.today()
    year = getattr(app, "tax_year", today.year - 1 if today.month <= 6 else today.year)
    spent = [(e.spent_on, e.supplier,
              sum(line.net_amount + line.vat_amount for line in e.lines))
             for e in repo.list_expenses(house_id)]
    rows = tax_rows(year, today, repo.tenants(house_id), repo.tenant_events(house_id),
                    repo.property(house_id).costs, spent)
    sums = totals(rows)
    name = app.house.name

    def pick(e):
        app.tax_year = int(e.control.value)
        app.render()

    def save(extension: str):
        async def run() -> None:
            if extension == "csv":
                data = tax_csv(name, year, rows)
            else:
                lines = [f"{_date_text(r.day) or '-'}  {r.text}: {money(r.amount)}"
                         f"{' *' if r.estimated else ''}" for r in rows]
                data = pdf(f"{name} - IRS {year}", [
                    (tr("Rent received"), [money(sums["income"])]),
                    (tr("Expenses that may count"), [money(sums["expense"])]),
                    (tr("Lines (* is an estimate)"), lines)])
            await app.picker.save_file(
                file_name=f"Bastion-IRS-{year}.{extension}", src_bytes=data,
                file_type=ft.FilePickerFileType.CUSTOM, allowed_extensions=[extension])
            app.notify(tr("File created."))

        return lambda e: app.page.run_task(run)

    return card(
        heading(tr("Summary for the income tax")),
        ft.Dropdown(label=tr("Year"), value=str(year), on_select=pick, options=[
            ft.DropdownOption(key=str(y), text=str(y))
            for y in range(today.year, today.year - 6, -1)]),
        pair(tr("Rent received"), money(sums["income"])),
        pair(tr("Expenses that may count"), money(sums["expense"])),
        pair(tr("Works to check"), money(sums["check"])),
        ft.Row(wrap=True, controls=[
            secondary_button(tr("Excel (CSV)"), save("csv"), ft.Icons.TABLE_VIEW_OUTLINED),
            secondary_button("PDF", save("pdf"), ft.Icons.PICTURE_AS_PDF_OUTLINED)]),
        muted(tr("Rents are the payments you wrote down; for a tenant with none, an estimate.")),
        muted(tr("A help to fill in the tax return, not tax advice. Confirm what counts "
                 "with an accountant or on the Portal das Finanças.")),
    )


def _backup_card(app) -> ft.Control:
    def run(e):
        try:
            name = app.repo.backup()
        except RepositoryError as error:
            app.notify(str(error))
            return
        app.notify(tr("Copy saved: {0}", name))

    return card(
        heading(tr("Backup")),
        muted(tr("A copy of your data goes to your Google Drive once a day. It holds "
                 "personal data: do not share that folder.")),
        secondary_button(tr("Make a copy now"), run, ft.Icons.BACKUP_OUTLINED),
    )


def agenda_view(app) -> list[ft.Control]:
    try:
        found = due_alerts(app)
        tax = _tax_card(app)
    except RepositoryError as error:
        return [card(ft.Text(str(error)))]
    add = secondary_button(tr("Add reminder"), lambda e: _add(app), ft.Icons.ADD_ALERT_OUTLINED)
    shown = (grid([_alert_card(app, a) for a in found]) if found else
             muted(tr("Nothing to deal with for now.")))
    return [title(tr("Deadlines and taxes")), add, shown, grid([tax, _backup_card(app)])]
