"""Tenants and their photos and papers, for both repositories."""

from dataclasses import replace
from datetime import date
from decimal import Decimal
from uuid import UUID, uuid4

import httpx

from attachment import Attachment
from data.repository import RepositoryError
from i18n import tr
from logic.tenants import (
    CAUSES, KINDS, PAYERS, PHASES, Person, Tenant, TenantEvent, TenantFile,
)

FILE_TYPES = {".jpg", ".jpeg", ".png", ".webp", ".pdf"}


def _checked(tenant: Tenant) -> Tenant:
    name = tenant.name.strip()[:120]
    if not name:
        raise RepositoryError(tr("Enter a name."))
    if tenant.end and tenant.end < tenant.start:
        raise RepositoryError(tr("The date they left is before the date they came in."))
    return replace(tenant, name=name, note=tenant.note.strip()[:500],
                   phone=tenant.phone.strip()[:40], email=tenant.email.strip()[:120])


def _checked_event(event: TenantEvent) -> TenantEvent:
    detail = event.detail.strip()[:500]
    item, place = event.item.strip()[:120], event.place.strip()[:60]
    if (event.kind not in KINDS or event.cause not in CAUSES or event.paid_by not in PAYERS
            or (not event.amount and not detail and not item)):
        raise RepositoryError(tr("Write an amount or what happened."))
    return replace(event, detail=detail, item=item, place=place)


def _checked_person(person: Person) -> Person:
    name = person.name.strip()[:120]
    if not name:
        raise RepositoryError(tr("Enter a name."))
    return replace(person, name=name, relation=person.relation.strip()[:60],
                   phone=person.phone.strip()[:40], email=person.email.strip()[:120])


def _checked_file(phase: str, file: Attachment) -> None:
    suffix = "." + file.name.rsplit(".", 1)[-1].lower()
    if phase not in PHASES or suffix not in FILE_TYPES or not file.data:
        raise RepositoryError(tr("Use a JPEG, PNG or WebP photo, or a PDF."))


class TenantsMemory:
    def tenants(self, house_id: UUID) -> list[Tenant]:
        self._house(house_id)
        found = self.__dict__.setdefault("_tenants", {}).get(house_id, ())
        return sorted(found, key=lambda t: t.start, reverse=True)

    def save_tenant(self, house_id: UUID, tenant: Tenant) -> None:
        tenant = _checked(tenant)
        kept = [t for t in self.tenants(house_id) if t.id != tenant.id]
        self._tenants[house_id] = (*kept, replace(tenant, id=tenant.id or uuid4()))

    def delete_tenant(self, house_id: UUID, tenant_id: UUID) -> None:
        kept = tuple(t for t in self.tenants(house_id) if t.id != tenant_id)
        self._tenants[house_id] = kept
        for p in self.tenant_people(house_id):
            if p.tenant_id == tenant_id:
                self.delete_tenant_person(house_id, p.id)
        for e in self.tenant_events(house_id):
            if e.tenant_id == tenant_id:
                self.delete_tenant_event(house_id, e.id)
        for f in self.tenant_files(house_id):
            if f.tenant_id == tenant_id:
                self.delete_tenant_file(house_id, f.id)

    def tenant_people(self, house_id: UUID) -> list[Person]:
        self._house(house_id)
        return list(self.__dict__.setdefault("_tenant_people", {}).get(house_id, ()))

    def add_tenant_person(self, house_id: UUID, person: Person) -> None:
        if all(t.id != person.tenant_id for t in self.tenants(house_id)):
            raise RepositoryError(tr("This tenant no longer exists."))
        people = (*self.tenant_people(house_id), replace(_checked_person(person), id=uuid4()))
        self._tenant_people[house_id] = people

    def delete_tenant_person(self, house_id: UUID, person_id: UUID) -> None:
        kept = tuple(p for p in self.tenant_people(house_id) if p.id != person_id)
        self._tenant_people[house_id] = kept

    def tenant_events(self, house_id: UUID) -> list[TenantEvent]:
        self._house(house_id)
        return list(self.__dict__.setdefault("_tenant_events", {}).get(house_id, ()))

    def add_tenant_event(self, house_id: UUID, event: TenantEvent) -> None:
        if all(t.id != event.tenant_id for t in self.tenants(house_id)):
            raise RepositoryError(tr("This tenant no longer exists."))
        events = (*self.tenant_events(house_id), replace(_checked_event(event), id=uuid4()))
        self._tenant_events[house_id] = events

    def delete_tenant_event(self, house_id: UUID, event_id: UUID) -> None:
        kept = tuple(e for e in self.tenant_events(house_id) if e.id != event_id)
        self._tenant_events[house_id] = kept

    def tenant_files(self, house_id: UUID) -> list[TenantFile]:
        self._house(house_id)
        return list(self.__dict__.setdefault("_tenant_files", {}).get(house_id, ()))

    def add_tenant_file(self, house_id: UUID, tenant_id: UUID, phase: str,
                        file: Attachment) -> None:
        if all(t.id != tenant_id for t in self.tenants(house_id)):
            raise RepositoryError(tr("This tenant no longer exists."))
        _checked_file(phase, file)
        kept = TenantFile(uuid4(), tenant_id, phase, file.name)
        files = (*self.tenant_files(house_id), kept)
        self._tenant_files[house_id] = files
        self.__dict__.setdefault("_tenant_data", {})[kept.id] = file.data

    def tenant_file_data(self, house_id: UUID, file: TenantFile) -> bytes | None:
        self._house(house_id)
        return self.__dict__.get("_tenant_data", {}).get(file.id)

    def delete_tenant_file(self, house_id: UUID, file_id: UUID) -> None:
        self._tenant_files[house_id] = tuple(
            f for f in self.tenant_files(house_id) if f.id != file_id)
        self.__dict__.get("_tenant_data", {}).pop(file_id, None)


def _money(value) -> Decimal:
    return Decimal(str(value)).quantize(Decimal("0.01"))


def _tenant_from(r: dict) -> Tenant:
    return Tenant(
        UUID(r["id"]), r["name"], date.fromisoformat(r["start_date"]),
        date.fromisoformat(r["end_date"]) if r["end_date"] else None, _money(r["rent"]),
        _money(r["deposit"]), _money(r["deposit_returned"]), _money(r["monthly_costs"]),
        r["unpaid_months"], _money(r["repairs"]), r["note"], r["phone"], r["email"])


class TenantsHttp:
    def tenants(self, house_id: UUID) -> list[Tenant]:
        return self._list(f"/houses/{house_id}/tenants", _tenant_from)

    def save_tenant(self, house_id: UUID, tenant: Tenant) -> None:
        t = _checked(tenant)
        body = {
            "name": t.name, "start_date": t.start.isoformat(),
            "end_date": t.end.isoformat() if t.end else None, "rent": str(t.rent),
            "deposit": str(t.deposit), "deposit_returned": str(t.deposit_returned),
            "monthly_costs": str(t.monthly_costs), "unpaid_months": t.unpaid_months,
            "repairs": str(t.repairs), "note": t.note, "phone": t.phone, "email": t.email,
        }
        path = f"/houses/{house_id}/tenants"
        if t.id is None:
            self._write("POST", path, json=body)
        else:
            self._write("PUT", f"{path}/{t.id}", json=body)

    def delete_tenant(self, house_id: UUID, tenant_id: UUID) -> None:
        self._write("DELETE", f"/houses/{house_id}/tenants/{tenant_id}")

    def tenant_people(self, house_id: UUID) -> list[Person]:
        return self._list(f"/houses/{house_id}/tenant-people", lambda r: Person(
            UUID(r["id"]), UUID(r["tenant_id"]), r["name"], r["birth_year"], r["relation"],
            r["phone"], r["email"]))

    def add_tenant_person(self, house_id: UUID, person: Person) -> None:
        p = _checked_person(person)
        self._write("POST", f"/houses/{house_id}/tenant-people", json={
            "tenant_id": str(p.tenant_id), "name": p.name, "birth_year": p.birth_year,
            "relation": p.relation, "phone": p.phone, "email": p.email})

    def delete_tenant_person(self, house_id: UUID, person_id: UUID) -> None:
        self._write("DELETE", f"/houses/{house_id}/tenant-people/{person_id}")

    def tenant_events(self, house_id: UUID) -> list[TenantEvent]:
        return self._list(f"/houses/{house_id}/tenant-events", lambda r: TenantEvent(
            UUID(r["id"]), UUID(r["tenant_id"]), date.fromisoformat(r["happened"]),
            r["kind"], _money(r["amount"]), r["detail"], r["item"], r["place"], r["cause"],
            r["paid_by"], r["fixed"]))

    def add_tenant_event(self, house_id: UUID, event: TenantEvent) -> None:
        e = _checked_event(event)
        self._write("POST", f"/houses/{house_id}/tenant-events", json={
            "tenant_id": str(e.tenant_id), "happened": e.happened.isoformat(), "kind": e.kind,
            "amount": str(e.amount), "detail": e.detail, "item": e.item, "place": e.place,
            "cause": e.cause, "paid_by": e.paid_by, "fixed": e.fixed})

    def delete_tenant_event(self, house_id: UUID, event_id: UUID) -> None:
        self._write("DELETE", f"/houses/{house_id}/tenant-events/{event_id}")

    def tenant_files(self, house_id: UUID) -> list[TenantFile]:
        return self._list(f"/houses/{house_id}/tenant-files", lambda r: TenantFile(
            UUID(r["id"]), UUID(r["tenant_id"]), r["phase"], r["name"]))

    def add_tenant_file(self, house_id: UUID, tenant_id: UUID, phase: str,
                        file: Attachment) -> None:
        _checked_file(phase, file)
        self._write(
            "POST", f"/houses/{house_id}/tenants/{tenant_id}/files",
            params={"filename": file.name, "phase": phase}, content=file.data,
            headers={"Content-Type": "application/octet-stream"}, timeout=60)

    def tenant_file_data(self, house_id: UUID, file: TenantFile) -> bytes | None:
        url = self._link(f"/houses/{house_id}/tenant-files/{file.id}/url")
        if url is None:
            return None
        try:
            response = self._files.get(url)
        except httpx.HTTPError:
            raise RepositoryError(tr("Cannot download the file.")) from None
        return response.content if response.is_success else None

    def delete_tenant_file(self, house_id: UUID, file_id: UUID) -> None:
        self._write("DELETE", f"/houses/{house_id}/tenant-files/{file_id}")
