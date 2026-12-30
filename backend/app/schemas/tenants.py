"""Tenants of a house and their files."""

import datetime as dt
from decimal import Decimal
from typing import Annotated, Literal
from uuid import UUID

from pydantic import Field, StringConstraints, model_validator

from app.schemas.common import Money, RequestModel, ResponseModel

Name = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=120)]


class TenantWrite(RequestModel):
    name: Name
    start_date: dt.date
    end_date: dt.date | None = None
    rent: Money = Decimal(0)
    deposit: Money = Decimal(0)
    deposit_returned: Money = Decimal(0)
    monthly_costs: Money = Decimal(0)
    unpaid_months: int = Field(0, ge=0, le=1200)
    repairs: Money = Decimal(0)
    note: str = Field("", max_length=500)
    phone: str = Field("", max_length=40)
    email: str = Field("", max_length=120)

    @model_validator(mode="after")
    def _ordered(self):
        if self.end_date and self.end_date < self.start_date:
            raise ValueError("end_date is before start_date")
        return self


class TenantRead(ResponseModel):
    id: UUID
    name: str
    start_date: dt.date
    end_date: dt.date | None
    rent: Decimal
    deposit: Decimal
    deposit_returned: Decimal
    monthly_costs: Decimal
    unpaid_months: int
    repairs: Decimal
    note: str
    phone: str = ""
    email: str = ""


class EventWrite(RequestModel):
    tenant_id: UUID
    happened: dt.date
    kind: Literal["payment", "repair", "contact", "note"]
    amount: Money = Decimal(0)
    detail: str = Field("", max_length=500)
    item: str = Field("", max_length=120)
    place: str = Field("", max_length=60)
    cause: Literal["", "wear", "damage", "accident", "building", "other"] = ""
    paid_by: Literal["owner", "tenant", "deposit", "insurance"] = "owner"
    fixed: bool = True


class PersonWrite(RequestModel):
    tenant_id: UUID
    name: Name
    birth_year: int = Field(0, ge=0, le=2200)
    relation: str = Field("", max_length=60)
    phone: str = Field("", max_length=40)
    email: str = Field("", max_length=120)


class PersonRead(ResponseModel):
    id: UUID
    tenant_id: UUID
    name: str
    birth_year: int
    relation: str
    phone: str
    email: str


class EventRead(ResponseModel):
    id: UUID
    tenant_id: UUID
    happened: dt.date
    kind: str
    amount: Decimal
    detail: str
    item: str = ""
    place: str = ""
    cause: str = ""
    paid_by: str = "owner"
    fixed: bool = True


class TenantFileRead(ResponseModel):
    id: UUID
    tenant_id: UUID
    phase: str
    name: str
