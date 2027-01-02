"""Quick expense entry: essentials first, everything else on demand."""

import asyncio
from datetime import date, datetime
from decimal import Decimal

import flet as ft

from attachment import ALLOWED_EXTENSIONS, MAX_FILE_BYTES, AttachmentError, format_size, make_attachment
from data.models import LineKind
from data.repository import RepositoryError
from logic.formatting import day, money, rate
from logic.forms import (
    MAX_LINES, ExpenseForm, LineForm, fill_from_invoice, line_values, totals, validate,
)
from logic.insights import recent_suppliers
from screens.common import (
    DECIMAL_KEYBOARD, M, S, TOUCH, card, heading, muted, secondary_button, status_line, title,
)
from i18n import tr

_NEW = "new"
_NONE = "none"


class AddExpenseScreen:
    def __init__(self, app, form: ExpenseForm):
        self.app = app
        self.form = form
        self.errors: dict[str, str] = {}
        self.file_error = ""
        self.open_lines: set[int] = set()
        self.show_more = False
        self.reading: object | None = None
        """A new object for each invoice being read; None when not reading."""
        self.reading_text = muted("")
        self.read_note = ""
        self.total_text = ft.Text(size=20, weight=ft.FontWeight.W_700)
        self.vat_text = muted("")
        self.line_texts: list[ft.Text] = []
        self.error_line: ft.Control = ft.Container()
        # Set by the app shell, which owns the scrolling layout.
        self.body = ft.Column()
        self.header: list[ft.Control] = []

    # Events

    def _text(self, target, name: str, key: str):
        """on_change handler: store the text and clear that field's error."""

        def handle(e):
            setattr(target, name, e.control.value)
            if name == "rate":
                target.rate_chosen = True
            if self.errors.pop(key, None):
                e.control.error = None
            self.error_line.visible = bool(self.errors)
            self._update_totals()

        return handle

    def _field(self, target, name: str, key: str, label: str, **kwargs) -> ft.TextField:
        return ft.TextField(
            label=label,
            value=getattr(target, name) or "",
            error=self.errors.get(key),
            error_max_lines=3,
            on_change=self._text(target, name, key),
            **kwargs,
        )

    def _update_totals(self) -> None:
        net, vat = totals(self.form)
        self.total_text.value = tr('Total {0}', money(net + vat))
        self.vat_text.value = tr('Before VAT {0} + VAT {1}', money(net), money(vat))
        for line, text in zip(self.form.lines, self.line_texts):
            values = line_values(line)
            if values:
                net, vat_rate, vat = values
                text.value = tr('With VAT {0}: {1}', rate(vat_rate), money(net + vat))
            else:
                text.value = tr('VAT rate {0}%', line.rate or '?')
        self.app.page.update()

    def _refresh(self) -> None:
        """Replace the fields only, so the page keeps its scroll position."""
        self.body.controls = [*self.header, *self.build()]
        self.error_line.visible = bool(self.errors)
        self.app.page.update()

    def _set_supplier(self, name: str) -> None:
        self.form.supplier = name
        self.errors.pop("supplier", None)
        self._refresh()

    def _toggle(self, index: int) -> None:
        self.open_lines ^= {index}
        self._refresh()

    def _toggle_more(self) -> None:
        self.show_more = not self.show_more
        self._refresh()

    def _add_line(self) -> None:
        last = self.form.lines[-1]
        self.form.lines.append(LineForm(room_id=last.room_id, rate=last.rate, kind=last.kind))
        self._refresh()

    def _remove_line(self, index: int) -> None:
        del self.form.lines[index]
        # Errors and open sections are tied to positions.
        self.errors = {}
        self.open_lines = set()
        self._refresh()

    def _pick_date(self) -> None:
        def chosen(e):
            value = e.control.value
            if isinstance(value, datetime):
                # The client sends UTC; bring it back to the local day.
                value = value.astimezone().date() if value.tzinfo else value.date()
            self.form.spent_on = value
            self.form.date_chosen = True
            self._refresh()

        self.app.page.show_dialog(
            ft.DatePicker(
                value=datetime.combine(self.form.spent_on, datetime.min.time()).replace(hour=12),
                first_date=datetime(2000, 1, 1),
                last_date=datetime(date.today().year + 1, 12, 31),
                on_change=chosen,
            )
        )

    def add_files(self, files) -> None:
        self.file_error = ""
        for picked in files:
            try:
                self.form.attachments.append(
                    make_attachment(picked.name, picked.size, picked.bytes)
                )
            except AttachmentError as error:
                self.file_error = str(error)
        self._refresh()

    def _remove_file(self, index: int) -> None:
        del self.form.attachments[index]
        self._refresh()

    def read_invoice(self, files) -> None:
        """Attach the picked invoice and let the local AI fill in what is still empty."""
        count = len(self.form.attachments)
        self.add_files(files)
        if len(self.form.attachments) == count:
            return  # refused: add_files says why
        data = self.form.attachments[count].data
        self.reading = token = object()
        self.read_note = ""
        self.reading_text.value = tr("Reading the invoice. This can take over a minute.")
        self._refresh()

        def work():
            try:
                found = self.app.repo.read_invoice(self.form.house_id, data)
            except RepositoryError as error:
                found, note = None, str(error)
            # Cancelled, or the form is no longer open.
            if self.reading is not token or self.app.form_screen is not self:
                return
            self.reading = None
            if found is not None:
                note = self._apply(found)
            self.read_note = note
            self._refresh()

        page = self.app.page
        run = getattr(page, "run_thread", None)
        run(work) if run else work()
        ticker = getattr(page, "run_task", None)
        if ticker and self.reading is token:
            ticker(self._tick, token)

    async def _tick(self, token) -> None:
        seconds = 0
        while self.reading is token and self.app.form_screen is self:
            self.reading_text.value = tr(
                "Reading the invoice: {0} s. This can take over a minute.", seconds)
            try:
                self.reading_text.update()
            except RuntimeError:  # being redrawn
                pass
            await asyncio.sleep(1)
            seconds += 1

    def _apply(self, found: dict) -> str:
        """Fill the form and say what the user should look at."""
        if not (found["supplier"] or found["date"] or found["lines"] or found["total"]):
            return tr("Nothing could be read on it. Type the expense by hand.")
        complete = fill_from_invoice(self.form, found)
        self.errors = {}
        self.open_lines = {i for i, line in enumerate(self.form.lines) if line.vat}
        notes = [tr("Check everything before saving.")]
        if not complete:
            notes.append(tr("What you had already typed was not changed."))
        if found["total"]:
            notes.append(tr("Total on the invoice: {0}.", money(Decimal(found["total"]))))
        if not found["checked"]:
            notes.append(tr("The amounts read do not add up to it: check them."))
        return " ".join(notes)

    def cancel_reading(self) -> None:
        self.reading = None
        self.read_note = ""
        self._refresh()

    def _read_card(self) -> ft.Control | None:
        picker = getattr(self.app, "invoice_picker", None)
        if picker is None:
            return None
        if self.reading:
            return card(
                ft.ProgressBar(bar_height=8, border_radius=4),
                self.reading_text,
                muted(tr("You can keep typing: what you type is not replaced.")),
                secondary_button(
                    tr("Cancel and type by hand"), lambda e: self.cancel_reading(), ft.Icons.CLOSE),
            )
        controls: list[ft.Control] = [
            ft.OutlinedButton(
                tr("Read an invoice"), icon=ft.Icons.DOCUMENT_SCANNER_OUTLINED, height=TOUCH,
                action=ft.PickFiles(
                    picker, file_type=ft.FilePickerFileType.CUSTOM,
                    allowed_extensions=["jpg", "jpeg", "png", "pdf"], with_data=True),
            ),
            muted(tr("The AI on your computer fills in the expense. You check it and save.")),
        ]
        if self.read_note:
            controls.append(status_line(ft.Icons.INFO_OUTLINE, self.read_note))
        return card(*controls)

    def save(self) -> None:
        new, self.errors = validate(self.form)
        if new is None:
            # Open every section that holds an error, so it can be seen.
            for key in self.errors:
                index, _, name = key.partition(".")
                if name in ("rate", "vat", "material"):
                    self.open_lines.add(int(index))
                if key == "note":
                    self.show_more = True
            self._refresh()
            return
        try:
            self.app.save(self.form, new)
        except RepositoryError as error:
            self.app.notify(str(error))

    # View

    def _line_card(self, index: int, line: LineForm, rooms, materials) -> ft.Control:
        many = len(self.form.lines) > 1
        amount = self._field(
            line, "amount", f"{index}.amount", tr("Amount before VAT"), prefix="€ ",
            keyboard_type=DECIMAL_KEYBOARD, autofocus=index == 0 and not line.amount,
        )

        def set_room(e):
            line.room_id = next((r.id for r in rooms if str(r.id) == e.control.value), None)

        room = ft.Dropdown(
            label=tr("Room"),
            value=str(line.room_id) if line.room_id else _NONE,
            expanded_insets=ft.Padding.all(0),
            options=[ft.DropdownOption(key=str(r.id), text=r.name) for r in rooms]
            + [ft.DropdownOption(key=_NONE, text=tr("No room"))],
            on_select=set_room,
        )
        line_text = muted("")
        self.line_texts.append(line_text)

        controls: list[ft.Control] = []
        if many:
            controls.append(
                ft.Row(
                    controls=[
                        ft.Container(expand=True, content=heading(tr('Line {0}', index + 1))),
                        ft.IconButton(
                            ft.Icons.DELETE_OUTLINE, tooltip=tr('Remove line {0}', index + 1),
                            width=TOUCH, height=TOUCH,
                            on_click=lambda e: self._remove_line(index),
                        ),
                    ]
                )
            )
        controls.append(amount)
        if index == 0:
            expenses = self.app.repo.list_expenses(self.form.house_id)
            controls.append(self._field(self.form, "supplier", "supplier", tr("Supplier")))
            recent = recent_suppliers(expenses)
            if recent:
                controls.append(
                    ft.Row(
                        wrap=True, spacing=S, run_spacing=S,
                        controls=[
                            ft.Chip(
                                label=ft.Text(name),
                                selected=name == self.form.supplier,
                                on_click=lambda e, n=name: self._set_supplier(n),
                            )
                            for name in recent
                        ],
                    )
                )
        controls += [room, line_text]

        opened = index in self.open_lines
        controls.append(
            ft.TextButton(
                tr("Fewer details") if opened else tr("VAT, kind and material"),
                icon=ft.Icons.EXPAND_LESS if opened else ft.Icons.EXPAND_MORE,
                height=TOUCH, on_click=lambda e: self._toggle(index),
            )
        )
        if opened:
            controls += self._details(index, line, materials)
        return card(*controls, spacing=M)

    def _details(self, index: int, line: LineForm, materials) -> list[ft.Control]:
        def set_kind(e):
            line.kind = LineKind(e.control.value)

        def set_material(e):
            value = e.control.value
            line.new_material = "" if value == _NEW else None
            line.material_id = next((m.id for m in materials if str(m.id) == value), None)
            self._refresh()

        if line.new_material is not None:
            material_value = _NEW
        else:
            material_value = str(line.material_id) if line.material_id else _NONE
        controls: list[ft.Control] = [
            self._field(
                line, "rate", f"{index}.rate", tr("VAT rate"), suffix="%",
                keyboard_type=DECIMAL_KEYBOARD,
            ),
            self._field(
                line, "vat", f"{index}.vat", tr("VAT on the invoice, if different"), prefix="€ ",
                keyboard_type=DECIMAL_KEYBOARD,
            ),
            ft.Dropdown(
                label=tr("Kind"), value=line.kind.value, expanded_insets=ft.Padding.all(0),
                options=[
                    ft.DropdownOption(key=k.value, text=tr(k.value.capitalize())) for k in LineKind
                ],
                on_select=set_kind,
            ),
            ft.Dropdown(
                label=tr("Material"), value=material_value, expanded_insets=ft.Padding.all(0),
                options=[ft.DropdownOption(key=_NONE, text=tr("No material"))]
                + [ft.DropdownOption(key=str(m.id), text=m.name) for m in materials]
                + [ft.DropdownOption(key=_NEW, text=tr("New material..."))],
                on_select=set_material,
            ),
        ]
        if line.new_material is not None:
            controls.append(
                self._field(line, "new_material", f"{index}.material", tr("Material name"))
            )
        controls.append(self._field(line, "description", f"{index}.description", tr("Description")))
        return controls

    def _invoice_card(self) -> ft.Control:
        controls: list[ft.Control] = [heading(tr("Invoice"))]
        for index, file in enumerate(self.form.attachments):
            if file.preview:
                controls.append(
                    ft.Image(
                        src=file.preview, height=160, fit=ft.BoxFit.CONTAIN,
                        error_content=muted(tr("This image cannot be displayed.")),
                    )
                )
            controls.append(
                ft.Row(
                    controls=[
                        ft.Text(file.label, expand=True),
                        ft.IconButton(
                            ft.Icons.CLOSE, tooltip=tr('Remove {0}', file.name),
                            width=TOUCH, height=TOUCH,
                            on_click=lambda e, i=index: self._remove_file(i),
                        ),
                    ]
                )
            )
        if self.file_error:
            controls.append(status_line(ft.Icons.ERROR_OUTLINE, self.file_error, ft.Colors.ERROR))
        controls += [
            # PickFiles opens the dialog inside the click gesture, which some
            # mobile browsers require.
            ft.OutlinedButton(
                tr("Attach photo or PDF"), icon=ft.Icons.ATTACH_FILE, height=TOUCH,
                action=ft.PickFiles(
                    self.app.picker,
                    file_type=ft.FilePickerFileType.CUSTOM,
                    allowed_extensions=ALLOWED_EXTENSIONS,
                    with_data=True,
                ),
            ),
            muted(tr('Optional. Up to {0} each.', format_size(MAX_FILE_BYTES))),
        ]
        page = self.app.page
        if page.platform == ft.PagePlatform.ANDROID and not page.web:
            # The system file picker cannot take a photo.
            controls.append(muted(tr("For a paper invoice, take a photo first, then attach it.")))
        return card(*controls)

    def build(self) -> list[ft.Control]:
        repo = self.app.repo
        rooms = repo.list_rooms(self.form.house_id)
        materials = repo.list_materials(self.form.house_id)
        self.line_texts = []

        controls: list[ft.Control] = [
            ft.Row(
                controls=[
                    ft.IconButton(
                        ft.Icons.ARROW_BACK, tooltip=tr("Back (keeps a draft)"),
                        width=TOUCH, height=TOUCH, on_click=lambda e: self.app.leave_form(),
                    ),
                    title(tr("Add expense")),
                ]
            )
        ]
        reader = self._read_card()
        if reader:
            controls.append(reader)
        controls += [
            self._line_card(i, line, rooms, materials) for i, line in enumerate(self.form.lines)
        ]
        if len(self.form.lines) < MAX_LINES:
            controls.append(
                secondary_button(tr("Add another line"), lambda e: self._add_line(), ft.Icons.ADD)
            )
        controls.append(self._invoice_card())

        more: list[ft.Control] = [
            ft.TextButton(
                tr('Date: {0}', day(self.form.spent_on)) + ("" if self.show_more else tr(" · add a note")),
                icon=ft.Icons.EXPAND_LESS if self.show_more else ft.Icons.EXPAND_MORE,
                height=TOUCH, on_click=lambda e: self._toggle_more(),
            )
        ]
        if self.show_more:
            more += [
                secondary_button(
                    tr("Change date"), lambda e: self._pick_date(), ft.Icons.CALENDAR_MONTH_OUTLINED
                ),
                self._field(
                    self.form, "note", "note", tr("Note"), multiline=True, min_lines=2, max_lines=5
                ),
            ]
        controls.append(card(*more))
        self._update_totals()
        return controls

    def footer(self) -> ft.Control:
        """Total and save button, always visible."""
        # In the footer, not a snack bar, which would cover the save button.
        self.error_line = status_line(
            ft.Icons.ERROR_OUTLINE, tr("Check the highlighted fields."), ft.Colors.ERROR
        )
        self.error_line.visible = bool(self.errors)
        bar = ft.Row(
            controls=[
                ft.Column(
                    expand=True, tight=True, spacing=0,
                    controls=[self.total_text, self.vat_text],
                ),
                ft.FilledButton(tr("Save expense"), height=TOUCH, on_click=lambda e: self.save()),
            ]
        )
        return ft.Container(
            padding=ft.Padding.symmetric(horizontal=M, vertical=S),
            bgcolor=ft.Colors.SURFACE_CONTAINER,
            content=ft.Column(tight=True, spacing=S, controls=[self.error_line, bar]),
        )
