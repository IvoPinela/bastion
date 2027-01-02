"""The home day by day, like a timesheet calendar: who was there and the empty days."""

import calendar
from datetime import date, timedelta
from decimal import Decimal

import flet as ft

from i18n import tr
from logic.formatting import date_text, money
from logic.tenants import Tenant, colours, gaps, tenant_on
from screens.common import TOUCH, card, heading, muted, pair, swatch

MONTHS = ("January", "February", "March", "April", "May", "June", "July", "August",
          "September", "October", "November", "December")
WEEKDAYS = ("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
_GAPS_SHOWN = 8


def _day_text(value: date) -> str:
    return date_text(value)


def calendar_card(app, tenants: list[Tenant]) -> ft.Control:
    today = date.today()
    first = min(t.start for t in tenants)
    tint = colours(tenants)
    year, month = getattr(app, "calendar_month", (today.year, today.month))
    picked = getattr(app, "calendar_day", None)

    def show(new_year: int, new_month: int) -> None:
        # Never before the first tenant nor after this month.
        wanted = min(max((new_year, new_month), (first.year, first.month)),
                     (today.year, today.month))
        app.calendar_month, app.calendar_day = wanted, None
        app.render()

    def turn(step: int):
        def go(e):
            index = year * 12 + month - 1 + step
            show(index // 12, index % 12 + 1)
        return go

    def pick(day: date):
        def go(e):
            app.calendar_day = day
            app.render()
        return go

    def counted(day: date) -> bool:
        return first <= day <= today

    def cell(day: date) -> ft.Control:
        if day.month != month:
            return ft.Container(expand=1, height=44)
        tenant = tenant_on(tenants, day, today)
        colour = ink = None
        if tenant:
            colour, ink = tint[tenant.id], ft.Colors.WHITE
        elif counted(day):
            colour, ink = ft.Colors.ERROR_CONTAINER, ft.Colors.ON_ERROR_CONTAINER
        # A stay reads as one band: it is rounded only where it starts and ends.
        column = (day.weekday() + 1) % 7
        starts = (column == 0 or day.day == 1
                  or tenant_on(tenants, day - timedelta(1), today) != tenant)
        ends = (column == 6 or (day + timedelta(1)).month != month
                or tenant_on(tenants, day + timedelta(1), today) != tenant)
        return ft.Container(
            expand=1, height=44, alignment=ft.Alignment.CENTER, bgcolor=colour, ink=True,
            tooltip=tenant.name if tenant else (tr("Empty") if counted(day) else None),
            border_radius=ft.BorderRadius.horizontal(
                left=22 if starts else 0, right=22 if ends else 0),
            border=ft.Border.all(2, ft.Colors.ON_SURFACE) if day in (picked, today) else None,
            on_click=pick(day),
            content=ft.Text(str(day.day), color=ink),
        )

    month_list = ft.Dropdown(
        value=str(month), width=170, dense=True,
        options=[ft.DropdownOption(key=str(i), text=tr(n)) for i, n in enumerate(MONTHS, 1)])
    month_list.on_select = lambda e: show(year, int(month_list.value))
    year_list = ft.Dropdown(
        value=str(year), width=130, dense=True,
        options=[ft.DropdownOption(key=str(y), text=str(y))
                 for y in range(first.year, today.year + 1)])
    year_list.on_select = lambda e: show(int(year_list.value), month)

    weeks = calendar.Calendar(firstweekday=6).monthdatescalendar(year, month)
    days = [d for week in weeks for d in week if d.month == month and counted(d)]
    busy = sum(1 for d in days if tenant_on(tenants, d, today))
    rows: list[ft.Control] = [
        heading(tr("Calendar")),
        ft.Row(alignment=ft.MainAxisAlignment.CENTER, wrap=True, controls=[
            ft.IconButton(ft.Icons.CHEVRON_LEFT, tooltip=tr("Month before"), width=TOUCH,
                          height=TOUCH, on_click=turn(-1),
                          disabled=(year, month) <= (first.year, first.month)),
            month_list, year_list,
            ft.IconButton(ft.Icons.CHEVRON_RIGHT, tooltip=tr("Month after"), width=TOUCH,
                          height=TOUCH, on_click=turn(1),
                          disabled=(year, month) >= (today.year, today.month)),
        ]),
        ft.Row(spacing=0, controls=[
            ft.Container(expand=1, alignment=ft.Alignment.CENTER, content=muted(tr(n)))
            for n in WEEKDAYS]),
        *[ft.Row(spacing=0, controls=[cell(d) for d in week]) for week in weeks],
        ft.Row(spacing=12, wrap=True, controls=[
            *[ft.Row(tight=True, spacing=4, controls=[swatch(tint[t.id]), muted(t.name)])
              for t in sorted(tenants, key=lambda t: t.start)],
            ft.Row(tight=True, spacing=4, controls=[
                swatch(ft.Colors.ERROR_CONTAINER), muted(tr("Empty"))]),
        ]),
    ]
    if picked:
        who = tenant_on(tenants, picked, today)
        rows.append(ft.Text(f"{_day_text(picked)}: "
                            f"{who.name if who else tr('Empty') if counted(picked) else '-'}",
                            weight=ft.FontWeight.W_600))
    rows += [
        pair(tr("Rented days this month"), str(busy)),
        pair(tr("Empty days this month"), str(len(days) - busy)),
    ]

    empty = gaps(tenants, today)
    this_year = sum(
        max((min(end, date(year, 12, 31)) - max(start, date(year, 1, 1))).days + 1, 0)
        for start, end in empty)
    total = sum((end - start).days + 1 for start, end in empty)
    rows += [
        ft.Divider(),
        heading(tr("Breaks between tenants")),
        pair(tr("Empty days in {0}", year), str(this_year)),
        pair(tr("Empty days since the first tenant"), str(total)),
    ]
    latest = max(tenants, key=lambda t: t.start).rent
    if total and latest:
        rows.append(muted(tr("At the latest rent, those days are about {0} not received.",
                             money((latest * 12 / Decimal(365) * total).quantize(
                                 Decimal("0.01"))))))
    for start, end in reversed(empty[-_GAPS_SHOWN:]):
        rows.append(pair(f"{_day_text(start)} - {_day_text(end)}",
                         tr("{0} days", (end - start).days + 1)))
    if not empty:
        rows.append(muted(tr("No breaks: there was always a tenant.")))
    return card(*rows)
