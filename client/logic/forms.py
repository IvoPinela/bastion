"""State and validation of the "add expense" form. Text stays as typed."""

from dataclasses import dataclass, field
from datetime import date
from decimal import Decimal
from uuid import UUID, uuid4

from attachment import Attachment
from core.money import MAX_AMOUNT, MAX_RATE, resolve_vat
from data.models import LineKind, NewExpense, NewLine
from logic.formatting import parse_amount
from i18n import tr

MAX_LINES = 200
MAX_NAME = 200
MAX_TEXT = 2000
DEFAULT_RATE = "23"


@dataclass
class LineForm:
    amount: str = ""
    room_id: UUID | None = None
    rate: str = DEFAULT_RATE
    vat: str = ""
    """VAT printed on the invoice, only if it differs from the computed one."""
    kind: LineKind = LineKind.MATERIAL
    material_id: UUID | None = None
    new_material: str | None = None
    """Not None while the user is typing a material that is not in the list."""
    description: str = ""
    rate_chosen: bool = False
    """True once the user types a rate, so a read invoice leaves the line alone."""


@dataclass
class ExpenseForm:
    house_id: UUID
    spent_on: date
    supplier: str = ""
    note: str = ""
    lines: list[LineForm] = field(default_factory=lambda: [LineForm()])
    attachments: list[Attachment] = field(default_factory=list)
    id: UUID = field(default_factory=uuid4)
    date_chosen: bool = False

    def has_content(self) -> bool:
        """Whether there is typed input worth keeping as a draft."""
        return bool(
            self.supplier.strip()
            or self.note.strip()
            or self.attachments
            or any(
                line.amount.strip()
                or line.vat.strip()
                or line.description.strip()
                or (line.new_material or "").strip()
                for line in self.lines
            )
        )


def fill_from_invoice(form: ExpenseForm, found: dict) -> bool:
    """Put what was read on an invoice into the fields the user has not filled.

    ``found`` is the answer of ``vision.check_invoice``. Lines are replaced only
    when none was typed into. False when some of it was left out for that reason.
    """
    kept = False
    if found["supplier"]:
        if not form.supplier.strip():
            form.supplier = found["supplier"]
        else:
            kept = True
    if found["date"]:
        if not form.date_chosen:
            form.spent_on = date.fromisoformat(found["date"])
        else:
            kept = True
    if not found["lines"]:
        return not kept
    typed = len(form.lines) > 1 or any(
        line.amount.strip() or line.vat.strip() or line.description.strip()
        or line.new_material is not None or line.rate_chosen
        for line in form.lines)
    if typed:
        return False
    first = form.lines[0]
    form.lines = [
        LineForm(amount=line["amount"], rate=line["rate"], vat=line["vat"],
                 description=line["description"], room_id=first.room_id,
                 kind=first.kind, material_id=first.material_id)
        for line in found["lines"]
    ]
    return not kept


def line_values(line: LineForm) -> tuple[Decimal, Decimal, Decimal] | None:
    """(net, rate, VAT) of a line, or None while it cannot be computed."""
    net, vat_rate = parse_amount(line.amount), parse_amount(line.rate)
    override = parse_amount(line.vat) if line.vat.strip() else None
    if net is None or vat_rate is None or (line.vat.strip() and override is None):
        return None
    try:
        return net, vat_rate, resolve_vat(net, vat_rate, override)
    except ValueError:
        return None


def totals(form: ExpenseForm) -> tuple[Decimal, Decimal]:
    """(net, VAT) of the lines that are complete enough to count."""
    values = [v for v in map(line_values, form.lines) if v]
    zero = Decimal("0.00")
    return sum((v[0] for v in values), zero), sum((v[2] for v in values), zero)


def validate(form: ExpenseForm) -> tuple[NewExpense | None, dict[str, str]]:
    """Return the expense to store, or the errors keyed by field.

    Line fields are keyed as ``<index>.<field>``.
    """
    errors: dict[str, str] = {}
    supplier = form.supplier.strip()
    if not supplier:
        errors["supplier"] = tr("Enter the supplier.")
    elif len(supplier) > MAX_NAME:
        errors["supplier"] = tr('Use at most {0} characters.', MAX_NAME)
    note = form.note.strip()
    if len(note) > MAX_TEXT:
        errors["note"] = tr('Use at most {0} characters.', MAX_TEXT)

    lines = []
    for index, line in enumerate(form.lines):
        net = parse_amount(line.amount)
        if net is None or not 0 < net <= MAX_AMOUNT:
            errors[f"{index}.amount"] = tr("Enter an amount above zero, for example 125.50.")
        vat_rate = parse_amount(line.rate)
        if vat_rate is None or vat_rate > MAX_RATE:
            errors[f"{index}.rate"] = tr("Enter a VAT rate, for example 23.")
        override = None
        if line.vat.strip():
            override = parse_amount(line.vat)
            if override is None or override > MAX_AMOUNT:
                errors[f"{index}.vat"] = tr("Enter the VAT in euros, or leave it empty.")
        new_material = None
        if line.new_material is not None:
            new_material = line.new_material.strip()
            if not new_material or len(new_material) > MAX_NAME:
                errors[f"{index}.material"] = tr('Name the material (up to {0} characters).', MAX_NAME)
        if any(key.startswith(f"{index}.") for key in errors):
            continue
        lines.append(
            NewLine(
                net_amount=net,
                vat_rate=vat_rate,
                vat_amount=resolve_vat(net, vat_rate, override),
                kind=line.kind,
                room_id=line.room_id,
                material_id=None if new_material else line.material_id,
                new_material=new_material,
                description=line.description.strip()[:MAX_TEXT],
            )
        )

    if errors:
        return None, errors
    expense = NewExpense(
        spent_on=form.spent_on,
        supplier=supplier,
        lines=tuple(lines),
        note=note or None,
        attachments=tuple(form.attachments),
    )
    return expense, {}
