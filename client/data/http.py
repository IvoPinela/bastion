"""Repository that reads and writes through the Bastion API.

What a house holds is loaded once and reused until something is written or
``refresh`` is called, so drawing a screen does not repeat requests. Drafts have
no table: they stay in memory until the app closes.

Calls block. The screens run them on the UI loop, which suits one user on a home
network.
"""

import re
from copy import deepcopy
from dataclasses import asdict, replace
from datetime import date
from decimal import Decimal
from pathlib import PurePosixPath
from uuid import UUID

import httpx

from attachment import Attachment, Kind
from core.finance import Finance
from core.money import CENT
from core.summary import LineAmount, RoomBudget, Summary, summarise
from data.tenants import TenantsHttp
from data.agenda import AgendaHttp
from data.auth import TIMEOUT, Session, SupabaseAuth
from data.models import Expense, House, LineKind, Material, NewExpense, NewLine
from data.models import Comparable, Document, FixedCost, Payment, Profile, Property, Room
from data.invest import InvestHttp
from data.loan import LoanHttp
from data.budget import BudgetHttp
from data.outlook import OutlookHttp
from data.listings import ListingsHttp
from data.vision import VisionHttp
from data.smart import SmartHttp
from data.plan import PlanHttp
from data.repository import ConflictError, RepositoryError, SignedOutError
from data.security import SecurityHttp
from logic.forms import ExpenseForm
from i18n import language, tr

# Saving a large file to Gmail takes longer than an ordinary request.
UPLOAD_TIMEOUT = 90
UPLOADABLE = {".pdf", ".jpg", ".jpeg", ".png", ".webp", ".heic", ".heif"}


def _money(value) -> Decimal:
    return Decimal(str(value)).quantize(CENT)


def _house(row: dict) -> House:
    return House(UUID(row["id"]), row["name"], _money(row["budget"]))


def _room(row: dict) -> Room:
    return Room(UUID(row["id"]), UUID(row["house_id"]), row["name"], _money(row["budget"]))


def _material(row: dict) -> Material:
    return Material(UUID(row["id"]), UUID(row["house_id"]), row["name"])


def _attachment(row: dict) -> Attachment:
    # Stored as "<random>-<name>"; the size is not recorded.
    name = PurePosixPath(row["storage_path"]).name.partition("-")[2]
    kind = Kind.PDF if row["mime_type"] == "application/pdf" else Kind.IMAGE
    return Attachment(name or "invoice", 0, kind, remote_id=UUID(row["id"]))


def _profile(row: dict) -> Profile:
    values = dict(row)
    values["appraisal_value"] = _money(values["appraisal_value"])
    if values["appraisal_date"]:
        values["appraisal_date"] = date.fromisoformat(values["appraisal_date"])
    return Profile(**values)


def _property(body: dict) -> Property:
    return Property(
        Finance(**{key: _money(value) for key, value in body["finance"].items()}),
        tuple(
            Payment(UUID(p["id"]), date.fromisoformat(p["paid_on"]), p["description"],
                    _money(p["amount"]))
            for p in body["payments"]
        ),
        tuple(
            Comparable(UUID(c["id"]), c["description"], _money(c["price"]), _money(c["area_m2"]),
                       c["sold"], date.fromisoformat(c["seen_on"]), c["link"],
                       c.get("location", ""))
            for c in body["comparables"]
        ),
        tuple(
            Document(UUID(d["id"]), d["kind"],
                     PurePosixPath(d["storage_path"]).name.partition("-")[2])
            for d in body["documents"]
        ),
        _profile(body["profile"]),
        tuple(
            FixedCost(UUID(c["id"]), c["kind"], _money(c["amount"]), c["frequency"], c["note"])
            for c in body["costs"]
        ),
    )


def _optional(value: str | None) -> UUID | None:
    return UUID(value) if value else None


def _expense(row: dict) -> Expense:
    lines = tuple(
        NewLine(
            _money(line["net_amount"]),
            _money(line["vat_rate"]),
            _money(line["vat_amount"]),
            LineKind(line["kind"]),
            _optional(line["room_id"]),
            _optional(line["material_id"]),
            description=line["description"],
        )
        for line in row["lines"]
    )
    return Expense(
        spent_on=date.fromisoformat(row["spent_on"]),
        supplier=row["supplier"],
        lines=lines,
        note=row["note"],
        attachments=tuple(_attachment(a) for a in row["attachments"]),
        id=UUID(row["id"]),
        house_id=UUID(row["house_id"]),
    )


def _line_body(line: NewLine, material_id: UUID | None) -> dict:
    return {
        "room_id": str(line.room_id) if line.room_id else None,
        "material_id": str(material_id) if material_id else None,
        "kind": line.kind.value,
        "description": line.description,
        "net_amount": str(line.net_amount),
        "vat_rate": str(line.vat_rate),
        "vat_amount": str(line.vat_amount),
    }


# Server messages with a changing part, and the catalog text each one matches.
_SERVER_PATTERNS = (
    (re.compile(r"The room cannot be deleted because (\d+) expenses? uses? it\. .*"),
     "The room cannot be deleted because {0} expenses use it. Delete those expenses first."),
    (re.compile(r"The file is larger than (\d+) MB"), "The file is larger than {0} MB"),
    (re.compile(r"(.+) not found"), "{0} not found"),
)


def tr_server(detail: str) -> str:
    """A message of the API in the person's language; unknown ones stay as they are."""
    said = tr(detail)
    if said != detail or language() == "en":
        return said
    for pattern, text in _SERVER_PATTERNS:
        if found := pattern.fullmatch(detail):
            return tr(text, *(tr(value) for value in found.groups()))
    return said


def _detail(response: httpx.Response) -> str | None:
    try:
        detail = response.json()["detail"]
    except (KeyError, TypeError, ValueError):
        return None
    return detail if isinstance(detail, str) else None


class HttpRepository(PlanHttp, SecurityHttp, LoanHttp, SmartHttp, InvestHttp, OutlookHttp, VisionHttp, ListingsHttp, BudgetHttp, TenantsHttp, AgendaHttp):
    is_demo = False

    def __init__(
        self,
        api_url: str,
        auth: SupabaseAuth,
        session: Session,
        transport: httpx.BaseTransport | None = None,
    ):
        self.api_url = api_url
        self.auth = auth
        self.session = session
        self._api = httpx.Client(base_url=api_url, timeout=TIMEOUT, transport=transport)
        # Signed links are opened without the access token.
        self._files = httpx.Client(timeout=TIMEOUT, transport=transport)
        self._cache: dict = {}
        self._places: dict[str, tuple[float, float] | None] = {}
        self._drafts: dict[UUID, ExpenseForm] = {}

    # Transport

    def _send(self, method: str, path: str, **kwargs) -> httpx.Response:
        headers = kwargs.pop("headers", {})
        if self.session.expiring:
            self.session = self.auth.refresh(self.session)
        for renewed in (False, True):
            headers["Authorization"] = f"Bearer {self.session.access_token}"
            try:
                response = self._api.request(method, path, headers=headers, **kwargs)
            except httpx.HTTPError:
                raise RepositoryError(
                    tr('Cannot reach the Bastion API at {0}. Check that it is running and that this device is on the same network.', self.api_url)
                ) from None
            if response.status_code != 401:
                break
            if renewed:
                raise SignedOutError(tr("Your session was not accepted. Sign in again."))
            self.session = self.auth.refresh(self.session)
        if response.is_success:
            return response
        if response.status_code >= 500:
            message = tr_server(_detail(response) or "The server had a problem.")
            raise RepositoryError(tr("{0} Try again.", message))
        refused = ConflictError if response.status_code == 409 else RepositoryError
        raise refused(
            tr_server(_detail(response)) if _detail(response)
            else tr("The server refused the request ({0}).", response.status_code)
        )

    def _write(self, method: str, path: str, **kwargs) -> httpx.Response:
        try:
            return self._send(method, path, **kwargs)
        finally:
            # Even a failed write may have changed something.
            self._cache.clear()

    def _list(self, path: str, build) -> list:
        if path not in self._cache:
            self._cache[path] = [build(row) for row in self._send("GET", path).json()]
        return list(self._cache[path])

    def refresh(self) -> None:
        """Forget what was loaded, to see changes made elsewhere."""
        self._cache.clear()

    def sign_out(self) -> None:
        self.auth.sign_out(self.session)
        self._cache.clear()
        self._drafts.clear()

    # Houses

    def list_houses(self) -> list[House]:
        return self._list("/houses", _house)

    def add_house(self, name: str, budget: Decimal) -> House:
        body = {"name": name, "budget": str(budget)}
        return _house(self._write("POST", "/houses", json=body).json())

    def update_house(self, house_id: UUID, name: str, budget: Decimal) -> House:
        body = {"name": name, "budget": str(budget)}
        return _house(self._write("PATCH", f"/houses/{house_id}", json=body).json())

    # Rooms

    def list_rooms(self, house_id: UUID) -> list[Room]:
        return self._list(f"/houses/{house_id}/rooms", _room)

    def add_room(self, house_id: UUID, name: str, budget: Decimal) -> Room:
        body = {"name": name, "budget": str(budget)}
        return _room(self._write("POST", f"/houses/{house_id}/rooms", json=body).json())

    def update_room(self, house_id: UUID, room_id: UUID, name: str, budget: Decimal) -> Room:
        body = {"name": name, "budget": str(budget)}
        path = f"/houses/{house_id}/rooms/{room_id}"
        return _room(self._write("PATCH", path, json=body).json())

    def delete_room(self, house_id: UUID, room_id: UUID) -> None:
        self._write("DELETE", f"/houses/{house_id}/rooms/{room_id}")

    # Materials

    def list_materials(self, house_id: UUID) -> list[Material]:
        found = self._list(f"/houses/{house_id}/materials", _material)
        return sorted(found, key=lambda material: material.name.casefold())

    def add_material(self, house_id: UUID, name: str) -> Material:
        """Return the material with this name, creating it if needed."""
        path = f"/houses/{house_id}/materials"
        return _material(self._write("POST", path, json={"name": name}).json())

    # Expenses

    def list_expenses(self, house_id: UUID) -> list[Expense]:
        return self._list(f"/houses/{house_id}/expenses", _expense)

    def add_expense(self, house_id: UUID, new: NewExpense) -> Expense:
        """Save the expense with its files, or nothing."""
        for file in new.attachments:
            if PurePosixPath(file.name).suffix.lower() not in UPLOADABLE or not file.data:
                raise RepositoryError(
                    tr('{0} cannot be uploaded. Use a PDF, JPEG, PNG, WebP or HEIC file.', file.name)
                )
        lines = []
        for line in new.lines:
            material_id = line.material_id
            if line.new_material:
                material_id = self.add_material(house_id, line.new_material).id
            lines.append(_line_body(line, material_id))
        path = f"/houses/{house_id}/expenses"
        body = {
            "spent_on": new.spent_on.isoformat(),
            "supplier": new.supplier,
            "note": new.note,
            "lines": lines,
        }
        row = self._write("POST", path, json=body).json()
        try:
            for file in new.attachments:
                row["attachments"].append(
                    self._write(
                        "POST",
                        f"{path}/{row['id']}/attachments",
                        params={"filename": file.name},
                        content=file.data,
                        timeout=UPLOAD_TIMEOUT,
                        headers={"Content-Type": "application/octet-stream"},
                    ).json()
                )
        except RepositoryError as error:
            try:
                self._write("DELETE", f"{path}/{row['id']}")
            except RepositoryError:
                raise RepositoryError(
                    tr('{0} The expense was saved without all its files.', error)
                ) from None
            raise
        return _expense(row)

    def attachment_url(self, expense: Expense, file: Attachment) -> str | None:
        """A link that opens the file and expires within minutes."""
        if file.remote_id is None:
            return None
        path = (
            f"/houses/{expense.house_id}/expenses/{expense.id}"
            f"/attachments/{file.remote_id}/url"
        )
        return self._link(path)

    def _link(self, path: str) -> str | None:
        url = self._send("GET", path).json()["url"]
        if url.startswith("/files/"):  # served by the API itself
            return self.api_url.rstrip("/") + url
        return url if url.startswith("https://") else None

    def _download(self, expense: Expense, file: Attachment) -> Attachment:
        url = self.attachment_url(expense, file)
        try:
            response = self._files.get(url)
            response.raise_for_status()
        except (httpx.HTTPError, TypeError):
            raise RepositoryError(
                tr('{0} could not be downloaded, so the expense was not deleted.', file.name)
            ) from None
        data = response.content
        return replace(file, data=data, size=len(data), remote_id=None)

    def delete_expense(self, house_id: UUID, expense_id: UUID) -> Expense:
        """The files are fetched first, so that undo can upload them again."""
        self.refresh()
        expense = next((e for e in self.list_expenses(house_id) if e.id == expense_id), None)
        if expense is None:
            raise RepositoryError(tr("This expense no longer exists."))
        files = tuple(self._download(expense, f) for f in expense.attachments)
        self._write("DELETE", f"/houses/{house_id}/expenses/{expense_id}")
        return replace(expense, attachments=files)

    def restore_expense(self, expense: Expense) -> None:
        """Record a deleted expense again. It gets a new identifier."""
        self.add_expense(expense.house_id, expense)

    # Property

    def property(self, house_id: UUID) -> Property:
        path = f"/houses/{house_id}/property"
        if path not in self._cache:
            self._cache[path] = _property(self._send("GET", path).json())
        return self._cache[path]

    def save_profile(self, house_id: UUID, profile: Profile) -> None:
        body = asdict(profile)
        body["appraisal_value"] = str(profile.appraisal_value)
        body["appraisal_date"] = (
            profile.appraisal_date.isoformat() if profile.appraisal_date else None
        )
        self._write("PUT", f"/houses/{house_id}/property/profile", json=body)

    def add_cost(self, house_id: UUID, cost: FixedCost) -> None:
        body = {
            "kind": cost.kind,
            "amount": str(cost.amount),
            "frequency": cost.frequency,
            "note": cost.note,
        }
        if cost.ends_on:
            body["ends_on"] = cost.ends_on.isoformat()
        self._write("POST", f"/houses/{house_id}/property/costs", json=body)

    def delete_cost(self, house_id: UUID, cost_id: UUID) -> None:
        self._write("DELETE", f"/houses/{house_id}/property/costs/{cost_id}")

    def lookup_postal_code(self, code: str) -> dict:
        if not re.fullmatch(r"\d{4}-\d{3}", code):
            raise RepositoryError(tr("Use the form 1234-567."))
        return self._send("GET", f"/postal-codes/{code}").json()

    def locate(self, code: str) -> tuple[float, float] | None:
        """Position of a postal code, or None. Asked once while the app is open."""
        if code not in self._places:
            try:
                found = self.lookup_postal_code(code)
            except SignedOutError:
                raise
            except RepositoryError:
                return None
            latitude, longitude = found.get("latitude"), found.get("longitude")
            self._places[code] = None if latitude is None else (latitude, longitude)
        return self._places[code]

    def save_finance(self, house_id: UUID, finance: Finance) -> None:
        body = {key: str(value) for key, value in asdict(finance).items()}
        self._write("PUT", f"/houses/{house_id}/property/finance", json=body)

    def add_payment(self, house_id: UUID, payment: Payment) -> None:
        body = {
            "paid_on": payment.paid_on.isoformat(),
            "description": payment.description,
            "amount": str(payment.amount),
        }
        self._write("POST", f"/houses/{house_id}/property/payments", json=body)

    def delete_payment(self, house_id: UUID, payment_id: UUID) -> None:
        self._write("DELETE", f"/houses/{house_id}/property/payments/{payment_id}")

    def add_comparable(self, house_id: UUID, comparable: Comparable) -> None:
        body = {
            "description": comparable.description,
            "price": str(comparable.price),
            "area_m2": str(comparable.area_m2),
            "sold": comparable.sold,
            "seen_on": comparable.seen_on.isoformat(),
            "link": comparable.link,
            "location": comparable.location,
        }
        self._write("POST", f"/houses/{house_id}/property/comparables", json=body)

    def delete_comparable(self, house_id: UUID, comparable_id: UUID) -> None:
        self._write("DELETE", f"/houses/{house_id}/property/comparables/{comparable_id}")

    def add_document(self, house_id: UUID, kind: str, file: Attachment) -> None:
        if PurePosixPath(file.name).suffix.lower() not in UPLOADABLE or not file.data:
            raise RepositoryError(tr('{0} cannot be uploaded. Use a PDF or a photo.', file.name))
        self._write(
            "POST",
            f"/houses/{house_id}/property/documents",
            params={"filename": file.name, "kind": kind},
            content=file.data,
            headers={"Content-Type": "application/octet-stream"},
            timeout=UPLOAD_TIMEOUT,
        )

    def document_url(self, house_id: UUID, document: Document) -> str | None:
        return self._link(f"/houses/{house_id}/property/documents/{document.id}/url")

    def delete_document(self, house_id: UUID, document_id: UUID) -> None:
        self._write("DELETE", f"/houses/{house_id}/property/documents/{document_id}")

    # Drafts

    def list_drafts(self, house_id: UUID) -> list[ExpenseForm]:
        return [deepcopy(d) for d in self._drafts.values() if d.house_id == house_id]

    def save_draft(self, form: ExpenseForm) -> None:
        self._drafts[form.id] = deepcopy(form)

    def delete_draft(self, house_id: UUID, draft_id: UUID) -> None:
        draft = self._drafts.get(draft_id)
        if draft is not None and draft.house_id == house_id:
            del self._drafts[draft_id]

    # Summary

    def summary(self, house_id: UUID) -> Summary:
        house = next((h for h in self.list_houses() if h.id == house_id), None)
        if house is None:
            raise RepositoryError(tr("This house no longer exists."))
        rooms = self.list_rooms(house_id)
        known = {room.id for room in rooms}
        return summarise(
            house.budget,
            [RoomBudget(r.id, r.name, r.budget) for r in rooms],
            [
                LineAmount(
                    line.net_amount,
                    line.vat_amount,
                    line.kind.value,
                    # A room added elsewhere since the rooms were loaded.
                    line.room_id if line.room_id in known else None,
                    line.material_id,
                )
                for expense in self.list_expenses(house_id)
                for line in expense.lines
            ],
        )
