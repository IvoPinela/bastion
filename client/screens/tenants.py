"""Tenants: who stayed and when, profit or loss, deposits, photos before and after."""

from dataclasses import replace
from datetime import date
from decimal import Decimal

import flet as ft

from data.repository import RepositoryError
from i18n import tr
from logic.formatting import date_text, money, month_text, parse_amount, plain
from logic.tenants import (
    CAUSES, KINDS, PAYERS, PHASES, Person, Tenant, Style, TenantEvent, colours, folders_zip,
    history, result, timeline,
)
from screens.calendar_card import calendar_card
from screens.common import (
    DECIMAL_KEYBOARD, M, S, TOUCH, card, grid, heading, muted, pair, secondary_button,
)

ZERO = Decimal("0.00")
_AMOUNTS = (
    ("rent", "Monthly rent, €"), ("deposit", "Deposit paid to you, €"),
    ("deposit_returned", "Deposit you gave back, €"),
    ("monthly_costs", "Your costs per month (loan, condominium, insurance, IMI), €"),
    ("repairs", "Repairs and other costs of this tenant, €"),
)


def seed_tenants(repo, house_id) -> None:
    """Invented tenants for the demo."""
    year = date.today().year
    for t in (
        Tenant(None, tr("Example tenant A"), date(year - 4, 2, 1), date(year - 2, 7, 31),
               Decimal("750"), Decimal("1500"), Decimal("1100"), Decimal("580"), 1,
               Decimal("350")),
        Tenant(None, tr("Example tenant B"), date(year - 2, 9, 1), None, Decimal("850"),
               Decimal("1700"), ZERO, Decimal("580")),
    ):
        repo.save_tenant(house_id, t)
    newest = repo.tenants(house_id)[0]
    for when, kind, amount, detail, item, place, cause in (
        (date(year, 1, 5), "payment", "850", tr("Bank transfer"), "", "", ""),
        (date(year, 3, 12), "repair", "120", tr("Plumber came the same week"), tr("Tap leaking"),
         tr("Kitchen"), "wear"),
        (date(year, 6, 2), "contact", "0", tr("Asked about the contract renewal"), "", "", ""),
    ):
        repo.add_tenant_event(house_id, TenantEvent(
            None, newest.id, when, kind, Decimal(amount), detail, item, place, cause))
    repo.add_tenant_person(house_id, Person(None, newest.id, tr("Example person 1"), 1991,
                                            tr("Holder of the contract")))
    repo.add_tenant_person(house_id, Person(None, newest.id, tr("Example person 2"), 2018, tr("Child")))


def _date_text(value: date | None) -> str:
    return date_text(value) if value else ""


def _parse_date(text: str) -> date | None:
    try:
        day, month, year = (int(p) for p in text.strip().split("/"))
        return date(year, month, day) if 1950 <= year <= 2200 else None
    except ValueError:
        return None


def edit_tenant(app, tenant: Tenant | None) -> None:
    house_id = app.house.id
    name = ft.TextField(label=tr("Name of the tenant"), value=tenant.name if tenant else "",
                        autofocus=True)
    start = ft.TextField(label=tr("Came in (day/month/year)"),
                         value=_date_text(tenant.start if tenant else None),
                         hint_text="01/02/2025")
    end = ft.TextField(label=tr("Left (empty if still there)"),
                       value=_date_text(tenant.end if tenant else None))
    costs = ZERO if tenant else app.repo.property(house_id).monthly_costs()
    fields = {}
    for key, label in _AMOUNTS:
        value = getattr(tenant, key) if tenant else (costs if key == "monthly_costs" else ZERO)
        fields[key] = ft.TextField(label=tr(label), value=str(value) if value else "",
                                   keyboard_type=DECIMAL_KEYBOARD)
    unpaid = ft.TextField(label=tr("Months of rent not paid"),
                          value=str(tenant.unpaid_months) if tenant else "0",
                          keyboard_type=ft.KeyboardType.NUMBER)
    phone = ft.TextField(label=tr("Phone"), value=tenant.phone if tenant else "",
                         keyboard_type=ft.KeyboardType.PHONE)
    email = ft.TextField(label=tr("Email"), value=tenant.email if tenant else "",
                         keyboard_type=ft.KeyboardType.EMAIL)
    note = ft.TextField(label=tr("Note"), value=tenant.note if tenant else "", multiline=True)

    def save(e):
        came = _parse_date(start.value or "")
        left = _parse_date(end.value) if (end.value or "").strip() else None
        start.error = None if came else tr("Use day/month/year.")
        end.error = (None if not (end.value or "").strip() or (came and left and left >= came)
                     else tr("Use day/month/year, after the date they came in."))
        name.error = None if (name.value or "").strip() else tr("Enter a name.")
        amounts = {}
        for key, field in fields.items():
            amounts[key] = parse_amount((field.value or "").strip() or "0")
            field.error = None if amounts[key] is not None else tr("Enter a number.")
        count = (unpaid.value or "0").strip()
        unpaid.error = (None if count.isdecimal() and int(count) <= 1200
                        else tr("Enter a number."))
        if any(f.error for f in (name, start, end, unpaid, *fields.values())):
            app.page.update()
            return

        def action():
            app.repo.save_tenant(house_id, Tenant(
                tenant.id if tenant else None, name.value, came, left,
                unpaid_months=int(count), note=note.value or "", phone=phone.value or "",
                email=email.value or "", **amounts))

        app.close_dialog()
        app.attempt(action)
        app.render()

    app.page.show_dialog(ft.AlertDialog(
        title=ft.Text(tr("Edit tenant") if tenant else tr("Add tenant")), scrollable=True,
        content=ft.Column(width=360, tight=True, spacing=M,
                          horizontal_alignment=ft.CrossAxisAlignment.STRETCH,
                          controls=[name, phone, email, start, end, *fields.values(), unpaid, note]),
        actions=[
            ft.TextButton(tr("Cancel"), height=TOUCH, on_click=lambda e: app.close_dialog()),
            ft.FilledButton(tr("Save"), height=TOUCH, on_click=save),
        ],
    ))


def _dialog(app, name: str, fields: list, submit) -> None:
    def save(e):
        action = submit()
        if action is None:
            app.page.update()
            return
        app.close_dialog()
        app.attempt(action)
        app.render()

    app.page.show_dialog(ft.AlertDialog(
        title=ft.Text(name), scrollable=True,
        content=ft.Column(width=360, tight=True, spacing=M,
                          horizontal_alignment=ft.CrossAxisAlignment.STRETCH, controls=fields),
        actions=[
            ft.TextButton(tr("Cancel"), height=TOUCH, on_click=lambda e: app.close_dialog()),
            ft.FilledButton(tr("Save"), height=TOUCH, on_click=save),
        ],
    ))


def _choices(label: str, values: dict, value: str) -> ft.Dropdown:
    return ft.Dropdown(label=tr(label), value=value or "-", options=[
        ft.DropdownOption(key=k or "-", text=tr(v)) for k, v in values.items()])


def add_event(app, tenant: Tenant) -> None:
    house_id = app.house.id
    kind = _choices("What happened", KINDS, "repair")
    when = ft.TextField(label=tr("Date (day/month/year)"), value=_date_text(date.today()))
    item = ft.TextField(label=tr("What broke or had to be done"))
    place = ft.TextField(label=tr("Where (room)"))
    cause = _choices("Why", CAUSES, "")
    amount = ft.TextField(label=tr("Amount, € (if any)"), keyboard_type=DECIMAL_KEYBOARD)
    payer = _choices("Who paid", PAYERS, "owner")
    fixed = ft.Switch(label=tr("Already solved"), value=True)
    detail = ft.TextField(label=tr("Details"), multiline=True)

    def submit():
        day = _parse_date(when.value or "")
        value = parse_amount((amount.value or "").strip() or "0")
        when.error = None if day else tr("Use day/month/year.")
        amount.error = None if value is not None else tr("Enter a number.")
        if when.error or amount.error:
            return None
        event = TenantEvent(
            None, tenant.id, day, kind.value, value, detail.value or "", item.value or "",
            place.value or "", "" if cause.value == "-" else cause.value, payer.value,
            fixed.value)
        return lambda: app.repo.add_tenant_event(house_id, event)

    _dialog(app, tenant.name, [kind, when, item, place, cause, amount, payer, fixed, detail],
            submit)


def add_person(app, tenant: Tenant) -> None:
    house_id = app.house.id
    name = ft.TextField(label=tr("Name"), autofocus=True)
    age = ft.TextField(label=tr("Age"), keyboard_type=ft.KeyboardType.NUMBER)
    relation = ft.TextField(label=tr("Relation (holder, partner, child...)"))
    phone = ft.TextField(label=tr("Phone"), keyboard_type=ft.KeyboardType.PHONE)
    email = ft.TextField(label=tr("Email"), keyboard_type=ft.KeyboardType.EMAIL)

    def submit():
        years = (age.value or "").strip()
        name.error = None if (name.value or "").strip() else tr("Enter a name.")
        age.error = (None if not years or (years.isdecimal() and int(years) <= 120)
                     else tr("Enter a number."))
        if name.error or age.error:
            return None
        person = Person(None, tenant.id, name.value,
                        date.today().year - int(years) if years else 0, relation.value or "",
                        phone.value or "", email.value or "")
        return lambda: app.repo.add_tenant_person(house_id, person)

    _dialog(app, tr("Add a person"), [name, age, relation, phone, email], submit)


def _people_section(app, tenant: Tenant, people: list) -> list[ft.Control]:
    house_id = app.house.id

    def delete(person):
        def go(e):
            def action():
                app.repo.delete_tenant_person(house_id, person.id)
                app.render()
            app.attempt(action)
        return go

    rows: list[ft.Control] = [ft.Text(tr("Who lives there"), weight=ft.FontWeight.W_700)]
    for p in people:
        age = p.age(date.today())
        rows.append(ft.Row(controls=[
            ft.Icon(ft.Icons.PERSON_OUTLINE, size=20),
            ft.Column(expand=True, tight=True, spacing=0, controls=[
                ft.Text(p.name, weight=ft.FontWeight.W_500),
                muted(" · ".join(filter(None, [
                    tr("{0} years old", age) if age is not None else "", p.relation,
                    p.phone, p.email]))),
            ]),
            ft.IconButton(ft.Icons.DELETE_OUTLINE, tooltip=tr('Delete {0}', p.name),
                          width=TOUCH, height=TOUCH, on_click=delete(p)),
        ]))
    rows.append(secondary_button(tr("Add a person"), lambda e: add_person(app, tenant),
                                 ft.Icons.PERSON_ADD_ALT_OUTLINED))
    return rows


def _history_section(app, tenant: Tenant, events: list) -> list[ft.Control]:
    house_id = app.house.id

    def delete(event):
        def go(e):
            def action():
                app.repo.delete_tenant_event(house_id, event.id)
                app.render()
            app.attempt(action)
        return go

    rows: list[ft.Control] = [ft.Divider()]
    if tenant.phone:
        rows.append(pair(tr("Phone"), tenant.phone))
    if tenant.email:
        rows.append(pair(tr("Email"), tenant.email))
    for day, label, amount, detail, event in history(tenant, events):
        text = tr(label) + (f" · {money(amount)}" if amount else "")
        extra = []
        if event and event.kind == "repair":
            extra = [tr(CAUSES[event.cause]) if event.cause else "",
                     tr("Paid: {0}", tr(PAYERS[event.paid_by])),
                     "" if event.fixed else tr("Not solved yet")]
        rows.append(ft.Row(controls=[
            ft.Column(expand=True, tight=True, spacing=0, controls=[
                ft.Text(text, weight=ft.FontWeight.W_500),
                muted(" · ".join(filter(None, [_date_text(day), detail, *extra]))),
            ]),
            *([ft.IconButton(ft.Icons.DELETE_OUTLINE, tooltip=tr('Delete'), width=TOUCH,
                             height=TOUCH, on_click=delete(event))] if event else []),
        ]))
    rows.append(secondary_button(tr("Add to the history"), lambda e: add_event(app, tenant),
                                 ft.Icons.ADD))
    return rows


def _timeline_card(tenants: list[Tenant]) -> ft.Control:
    today = date.today()
    first, last, rows = timeline(tenants, today)
    controls: list[ft.Control] = [
        heading(tr("Who was there, and when")),
        muted(tr("Each colour is a tenant. Gaps are times with nobody.")),
    ]
    for tenant, left, width in rows:
        parts = [(left, None), (width, colours(tenants)[tenant.id]),
                 (1 - left - width, None)]
        controls += [
            muted(tenant.name),
            ft.Row(spacing=0, controls=[
                ft.Container(expand=max(int(part * 1000), 1), height=16, border_radius=4,
                             bgcolor=colour or ft.Colors.SURFACE_CONTAINER_HIGHEST)
                for part, colour in parts if part > 0.001
            ]),
        ]
    controls.append(ft.Row(alignment=ft.MainAxisAlignment.SPACE_BETWEEN, controls=[
        muted(month_text(first)), muted(month_text(last))]))
    return card(*controls)


def _files_section(app, tenant: Tenant, files: list) -> list[ft.Control]:
    house_id = app.house.id
    phase = getattr(app, "tenant_phase", "before")
    app.tenant_target = (tenant.id, phase)

    def choose(e):
        app.tenant_phase = e.control.value
        app.render()

    def delete(item):
        def go(e):
            def action():
                app.repo.delete_tenant_file(house_id, item.id)
                app.render()
            app.attempt(action)
        return go

    rows: list[ft.Control] = []
    for key, label in PHASES.items():
        mine = [f for f in files if f.tenant_id == tenant.id and f.phase == key]
        if not mine:
            continue
        rows.append(ft.Text(tr(label), weight=ft.FontWeight.W_600))
        tiles = []
        for item in mine:
            try:
                data = app.repo.tenant_file_data(house_id, item)
            except RepositoryError:
                data = None
            picture = (ft.Image(src=data, width=96, height=72, fit=ft.BoxFit.COVER,
                                border_radius=8)
                       if data and not item.name.lower().endswith(".pdf")
                       else ft.Icon(ft.Icons.DESCRIPTION_OUTLINED, size=48))
            tiles.append(ft.Column(tight=True, spacing=0, width=96, controls=[
                picture,
                ft.IconButton(ft.Icons.DELETE_OUTLINE, tooltip=tr('Delete {0}', item.name),
                              width=TOUCH, height=TOUCH, on_click=delete(item)),
            ]))
        rows.append(ft.Row(wrap=True, spacing=S, controls=tiles))
    rows += [
        ft.Dropdown(label=tr("What you are adding"), value=phase, on_select=choose,
                    options=[ft.DropdownOption(key=k, text=tr(v)) for k, v in PHASES.items()]),
        ft.OutlinedButton(
            tr("Add photo or PDF"), icon=ft.Icons.ADD_A_PHOTO_OUTLINED, height=TOUCH,
            action=ft.PickFiles(
                app.picker, file_type=ft.FilePickerFileType.CUSTOM,
                allowed_extensions=["jpg", "jpeg", "png", "webp", "pdf"],
                allow_multiple=True, with_data=True)),
    ]
    return rows


def _tenant_card(app, tenant: Tenant, files: list, events: list, colour: str,
                 people: list) -> ft.Control:
    r = result(tenant, date.today(), tuple(events))
    telling = getattr(app, "tenant_history", None) == tenant.id
    opened = getattr(app, "tenant_open", None) == tenant.id

    def toggle(e):
        app.tenant_open = None if opened else tenant.id
        app.render()

    def tell(e):
        app.tenant_history = None if telling else tenant.id
        app.render()

    def remove(e):
        def yes(e):
            app.close_dialog()
            app.attempt(lambda: app.repo.delete_tenant(app.house.id, tenant.id))
            app.render()

        app.page.show_dialog(ft.AlertDialog(
            title=ft.Text(tr('Delete {0}?', tenant.name)),
            content=ft.Text(tr("Their photos and papers are deleted too.")),
            actions=[
                ft.TextButton(tr("Cancel"), height=TOUCH, on_click=lambda e: app.close_dialog()),
                ft.FilledButton(tr("Delete"), height=TOUCH, on_click=yes),
            ],
        ))

    until = _date_text(tenant.end) if tenant.end else tr("today")
    rows: list[ft.Control] = [
        ft.Row(spacing=S, controls=[
            ft.Container(width=14, height=14, border_radius=7, bgcolor=colour),
            ft.Container(expand=True, content=heading(tenant.name))]),
        muted(tr("{0} to {1} · {2} months", _date_text(tenant.start), until, r.months)),
        ft.Text(tr("Profit {0}", money(r.profit)) if r.profit >= 0
                else tr("Loss {0}", money(-r.profit)), size=22, weight=ft.FontWeight.W_700,
                color=ft.Colors.PRIMARY if r.profit >= 0 else ft.Colors.ERROR),
        pair(tr("Rent received"), money(r.received)),
        pair(tr("Your costs"), money(r.costs)),
        pair(tr("Deposit paid to you"), money(tenant.deposit)),
        pair(tr("Deposit you kept") if tenant.end else tr("Deposit you are holding"),
             money(r.kept if tenant.end else tenant.deposit - tenant.deposit_returned)),
    ]
    here = [p for p in people if p.tenant_id == tenant.id]
    repairs = [e for e in events if e.tenant_id == tenant.id and e.kind == "repair"]
    contacts = sum(1 for e in events if e.tenant_id == tenant.id and e.kind == "contact")
    rows += [
        pair(tr("People"), str(len(here))),
        pair(tr("Contacts written down"), str(contacts)),
        pair(tr("Repairs"), f"{len(repairs)} · {money(sum((e.amount for e in repairs), ZERO))}"),
    ]
    waiting = sum(1 for e in repairs if not e.fixed)
    if waiting:
        rows.append(ft.Text(tr("{0} repairs still to solve", waiting), color=ft.Colors.ERROR))
    if tenant.unpaid_months:
        rows.append(pair(tr("Months of rent not paid"), str(tenant.unpaid_months)))
    if tenant.note:
        rows.append(muted(tenant.note))
    rows.append(ft.Row(wrap=True, controls=[
        ft.TextButton(tr("Hide history") if telling else tr("People and history"),
                      icon=ft.Icons.HISTORY, height=TOUCH, on_click=tell),
        ft.TextButton(tr("Hide photos") if opened else tr("Photos and papers"),
                      icon=ft.Icons.PHOTO_LIBRARY_OUTLINED, height=TOUCH, on_click=toggle),
        ft.TextButton(tr("Edit"), icon=ft.Icons.EDIT_OUTLINED, height=TOUCH,
                      on_click=lambda e: edit_tenant(app, tenant)),
        ft.IconButton(ft.Icons.DELETE_OUTLINE, tooltip=tr('Delete {0}', tenant.name),
                      width=TOUCH, height=TOUCH, on_click=remove),
    ]))
    if telling:
        rows += [ft.Divider(), *_people_section(app, tenant, here),
                 *_history_section(app, tenant, events)]
    if opened:
        rows += _files_section(app, tenant, files)
    return card(*rows)


def _export_card(app, tenants: list[Tenant], files: list, events: list) -> ft.Control:
    house_id = app.house.id

    def save(e):
        async def run() -> None:
            try:
                data = folders_zip(app.house.name, tenants, [
                    (f.tenant_id, f.phase, f.name, app.repo.tenant_file_data(house_id, f))
                    for f in files], date.today(), tuple(events), Style(tr, date_text, plain))
            except RepositoryError as error:
                app.notify(str(error))
                return
            await app.picker.save_file(
                file_name="Bastion-arrendamento.zip", src_bytes=data,
                file_type=ft.FilePickerFileType.CUSTOM, allowed_extensions=["zip"])
            app.notify(tr("File created."))

        app.page.run_task(run)

    return card(
        heading(tr("Folders for your Drive")),
        muted(tr("One folder per tenant, with Before, After, Deposit and Contract, and a "
                 "summary for Excel.")),
        secondary_button(tr("Download the folders (ZIP)"), save, ft.Icons.FOLDER_ZIP_OUTLINED),
        muted(tr("To copy them on their own, install Google Drive for desktop and set "
                 "BASTION_DRIVE_FOLDER in the .env file of the computer.")),
        muted(tr("These are other people's data: keep only what you need and share the "
                 "folder with nobody.")),
    )


def tenants_view(app) -> list[ft.Control]:
    house_id = app.house.id
    try:
        tenants = app.repo.tenants(house_id)
        files = app.repo.tenant_files(house_id)
        events = app.repo.tenant_events(house_id)
        people = app.repo.tenant_people(house_id)
    except RepositoryError as error:
        return [card(ft.Text(str(error)))]
    today = date.today()
    add = secondary_button(tr("Add tenant"), lambda e: edit_tenant(app, None),
                           ft.Icons.PERSON_ADD_ALT_OUTLINED)
    if not tenants:
        return [card(heading(tr("Start here")),
                     muted(tr("Add a tenant with the date they came in, the rent and the "
                              "deposit.")), add)]
    total = sum((result(t, today, tuple(events)).profit for t in tenants), ZERO)
    tint = colours(tenants)
    top = card(
        muted(tr("All tenants together")),
        ft.Text(tr("Profit {0}", money(total)) if total >= 0 else tr("Loss {0}", money(-total)),
                size=30, weight=ft.FontWeight.W_700),
        pair(tr("Tenants"), str(len(tenants))),
        pair(tr("Months rented"), str(sum(result(t, today).months for t in tenants))),
        add,
    )
    return [grid([top, _timeline_card(tenants)]),
            calendar_card(app, tenants),
            grid([_tenant_card(app, t, files, events, tint[t.id], people) for t in tenants]),
            _export_card(app, tenants, files, events)]
