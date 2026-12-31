"""Repository that keeps everything in memory. Nothing survives a restart."""

from copy import deepcopy
from dataclasses import replace
from decimal import Decimal
from uuid import UUID, uuid4

from attachment import Attachment, Kind
from core.finance import Finance
from core.money import MAX_AMOUNT, resolve_vat
from core.summary import LineAmount, RoomBudget, Summary, summarise
from data.tenants import TenantsMemory
from data.agenda import AgendaMemory
from data.models import Comparable, Document, Expense, FixedCost, House, Material, NewExpense
from data.models import NewLine, Payment, Profile, Property, Room
from data.invest import InvestMemory
from data.loan import LoanMemory
from data.budget import BudgetMemory
from data.outlook import OutlookMemory
from data.listings import ListingsMemory
from data.vision import VisionMemory
from data.smart import SmartMemory
from data.plan import PlanMemory
from data.repository import RepositoryError
from logic.pdf_image import first_page_png
from logic.forms import MAX_LINES, MAX_NAME, ExpenseForm
from i18n import tr
from data.security import SecurityMemory


def _name(name: str) -> str:
    name = name.strip()
    if not name:
        raise RepositoryError(tr("Enter a name."))
    if len(name) > MAX_NAME:
        raise RepositoryError(tr('Use at most {0} characters.', MAX_NAME))
    return name


def _budget(budget: Decimal) -> Decimal:
    if not 0 <= budget <= MAX_AMOUNT:
        raise RepositoryError(tr("Enter a budget of zero or more."))
    return budget


class InMemoryRepository(PlanMemory, SecurityMemory, LoanMemory, SmartMemory, InvestMemory, OutlookMemory, VisionMemory, ListingsMemory, BudgetMemory, TenantsMemory, AgendaMemory):
    is_demo = False

    def __init__(self) -> None:
        self._houses: dict[UUID, House] = {}
        self._rooms: dict[UUID, Room] = {}
        self._materials: dict[UUID, Material] = {}
        self._expenses: dict[UUID, Expense] = {}
        self._drafts: dict[UUID, ExpenseForm] = {}
        self._properties: dict[UUID, Property] = {}
        self.places: dict[str, tuple[float, float]] = {}
        """Postal code to position, for the demo and tests."""

    def refresh(self) -> None:
        """Nothing is cached."""

    def attachment_url(self, expense: Expense, file: Attachment) -> str | None:
        return None

    # Houses

    def list_houses(self) -> list[House]:
        return list(self._houses.values())

    def add_house(self, name: str, budget: Decimal) -> House:
        house = House(uuid4(), _name(name), _budget(budget))
        self._houses[house.id] = house
        return house

    def update_house(self, house_id: UUID, name: str, budget: Decimal) -> House:
        self._house(house_id)
        house = House(house_id, _name(name), _budget(budget))
        self._houses[house_id] = house
        return house

    def _house(self, house_id: UUID) -> House:
        try:
            return self._houses[house_id]
        except KeyError:
            raise RepositoryError(tr("This house no longer exists.")) from None

    # Rooms

    def list_rooms(self, house_id: UUID) -> list[Room]:
        return [room for room in self._rooms.values() if room.house_id == house_id]

    def _room(self, house_id: UUID, room_id: UUID) -> Room:
        room = self._rooms.get(room_id)
        if room is None or room.house_id != house_id:
            raise RepositoryError(tr("This room does not belong to the house."))
        return room

    def _unique_room(self, house_id: UUID, name: str, room_id: UUID | None = None) -> str:
        name = _name(name)
        for room in self.list_rooms(house_id):
            if room.id != room_id and room.name.casefold() == name.casefold():
                raise RepositoryError(tr("A room with this name already exists."))
        return name

    def add_room(self, house_id: UUID, name: str, budget: Decimal) -> Room:
        self._house(house_id)
        room = Room(uuid4(), house_id, self._unique_room(house_id, name), _budget(budget))
        self._rooms[room.id] = room
        return room

    def update_room(self, house_id: UUID, room_id: UUID, name: str, budget: Decimal) -> Room:
        self._room(house_id, room_id)
        name = self._unique_room(house_id, name, room_id)
        room = Room(room_id, house_id, name, _budget(budget))
        self._rooms[room_id] = room
        return room

    def delete_room(self, house_id: UUID, room_id: UUID) -> None:
        room = self._room(house_id, room_id)
        used = sum(
            any(line.room_id == room_id for line in expense.lines)
            for expense in self.list_expenses(house_id)
        )
        if used:
            raise RepositoryError(tr(
                "{0} cannot be deleted because expenses use it ({1}). Delete those expenses first.",
                room.name, used,
            ))
        del self._rooms[room_id]

    # Materials

    def list_materials(self, house_id: UUID) -> list[Material]:
        found = [m for m in self._materials.values() if m.house_id == house_id]
        return sorted(found, key=lambda material: material.name.casefold())

    def add_material(self, house_id: UUID, name: str) -> Material:
        """Return the material with this name, creating it if needed."""
        self._house(house_id)
        name = _name(name)
        for material in self.list_materials(house_id):
            if material.name.casefold() == name.casefold():
                return material
        material = Material(uuid4(), house_id, name)
        self._materials[material.id] = material
        return material

    # Expenses

    def list_expenses(self, house_id: UUID) -> list[Expense]:
        """Newest first; on the same day, the last one entered comes first."""
        found = [e for e in self._expenses.values() if e.house_id == house_id]
        return sorted(reversed(found), key=lambda e: e.spent_on, reverse=True)

    def _check_line(self, house_id: UUID, line: NewLine) -> None:
        if line.room_id is not None:
            self._room(house_id, line.room_id)
        if line.material_id is not None:
            material = self._materials.get(line.material_id)
            if material is None or material.house_id != house_id:
                raise RepositoryError(tr("This material does not belong to the house."))
        try:
            resolve_vat(line.net_amount, line.vat_rate, line.vat_amount)
        except ValueError as error:
            raise RepositoryError(str(error)) from None

    def add_expense(self, house_id: UUID, new: NewExpense) -> Expense:
        self._house(house_id)
        supplier = _name(new.supplier)
        if not 1 <= len(new.lines) <= MAX_LINES:
            raise RepositoryError(tr('An expense has 1 to {0} lines.', MAX_LINES))
        # Check every line before creating anything.
        for line in new.lines:
            self._check_line(house_id, line)

        lines = tuple(
            replace(
                line,
                material_id=self.add_material(house_id, line.new_material).id,
                new_material=None,
            )
            if line.new_material
            else line
            for line in new.lines
        )
        expense = Expense(
            spent_on=new.spent_on,
            supplier=supplier,
            lines=lines,
            note=new.note,
            attachments=new.attachments,
            id=uuid4(),
            house_id=house_id,
        )
        self._expenses[expense.id] = expense
        return expense

    def delete_expense(self, house_id: UUID, expense_id: UUID) -> Expense:
        expense = self._expenses.get(expense_id)
        if expense is None or expense.house_id != house_id:
            raise RepositoryError(tr("This expense no longer exists."))
        return self._expenses.pop(expense_id)

    def restore_expense(self, expense: Expense) -> None:
        for line in expense.lines:
            self._check_line(expense.house_id, line)
        self._expenses[expense.id] = expense

    # Drafts

    def list_drafts(self, house_id: UUID) -> list[ExpenseForm]:
        return [deepcopy(d) for d in self._drafts.values() if d.house_id == house_id]

    def save_draft(self, form: ExpenseForm) -> None:
        self._house(form.house_id)
        self._drafts[form.id] = deepcopy(form)

    def delete_draft(self, house_id: UUID, draft_id: UUID) -> None:
        draft = self._drafts.get(draft_id)
        if draft is not None and draft.house_id == house_id:
            del self._drafts[draft_id]

    # Summary

    def summary(self, house_id: UUID) -> Summary:
        house = self._house(house_id)
        return summarise(
            house.budget,
            [RoomBudget(r.id, r.name, r.budget) for r in self.list_rooms(house_id)],
            [
                LineAmount(l.net_amount, l.vat_amount, l.kind.value, l.room_id, l.material_id)
                for expense in self.list_expenses(house_id)
                for l in expense.lines
            ],
        )

    # Property

    def property(self, house_id: UUID) -> Property:
        self._house(house_id)
        return self._properties.get(house_id, Property())

    def _change(self, house_id: UUID, **changes) -> None:
        self._properties[house_id] = replace(self.property(house_id), **changes)

    def save_profile(self, house_id: UUID, profile: Profile) -> None:
        self._change(house_id, profile=profile)

    def add_cost(self, house_id: UUID, cost: FixedCost) -> None:
        items = (*self.property(house_id).costs, replace(cost, id=uuid4()))
        self._change(house_id, costs=items)

    def delete_cost(self, house_id: UUID, cost_id: UUID) -> None:
        items = self.property(house_id).costs
        self._change(house_id, costs=tuple(c for c in items if c.id != cost_id))

    def lookup_postal_code(self, code: str) -> dict:
        raise RepositoryError(tr("Postal code search needs a signed-in account."))

    def locate(self, code: str) -> tuple[float, float] | None:
        return self.places.get(code)

    def save_finance(self, house_id: UUID, finance: Finance) -> None:
        self._change(house_id, finance=finance)

    def add_payment(self, house_id: UUID, payment: Payment) -> None:
        items = (*self.property(house_id).payments, replace(payment, id=uuid4()))
        self._change(house_id, payments=tuple(sorted(items, key=lambda p: p.paid_on)))

    def delete_payment(self, house_id: UUID, payment_id: UUID) -> None:
        items = self.property(house_id).payments
        self._change(house_id, payments=tuple(p for p in items if p.id != payment_id))

    def add_comparable(self, house_id: UUID, comparable: Comparable) -> None:
        items = (*self.property(house_id).comparables, replace(comparable, id=uuid4()))
        self._change(house_id, comparables=items)

    def delete_comparable(self, house_id: UUID, comparable_id: UUID) -> None:
        items = self.property(house_id).comparables
        self._change(house_id, comparables=tuple(c for c in items if c.id != comparable_id))

    def add_document(self, house_id: UUID, kind: str, file: Attachment) -> None:
        items = (*self.property(house_id).documents, Document(uuid4(), kind, file.name))
        self._change(house_id, documents=items)
        self.keep_plan_image(house_id, kind, file)
        if kind == "floor_plan" and file.name.lower().endswith(".pdf") and file.data:
            png = first_page_png(file.data)
            if png:  # the picture of the page, to draw the rooms on
                name = f"{file.name[:-4]}.png"
                self.add_document(house_id, kind, Attachment(name, len(png), Kind.IMAGE, data=png))

    def document_url(self, house_id: UUID, document: Document) -> str | None:
        return None

    def delete_document(self, house_id: UUID, document_id: UUID) -> None:
        items = self.property(house_id).documents
        self._change(house_id, documents=tuple(d for d in items if d.id != document_id))
