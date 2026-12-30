"""Home Assistant devices of the one house named in HA_HOUSE_ID.

Members of other houses are told it is not configured. In that house only owners
and editors may see or switch devices: the database roles decide, as elsewhere.
"""

from dataclasses import dataclass
from typing import Annotated
from uuid import UUID

import httpx
from fastapi import APIRouter, Depends, HTTPException, Path
from pydantic import SecretStr

from app.config import Settings, get_settings
from app.routes.common import User, UserDb, database, require_role
from app.schemas.smart import SmartDeviceRead, SmartHomeRead, SmartSwitch
from app.services.home_assistant import (
    CONTROLLABLE, HomeAssistant, HomeAssistantError, TokenRefused, device,
)

router = APIRouter(prefix="/houses/{house_id}/smart", tags=["smart home"])

NOT_CONFIGURED = "Smart home is not configured for this house"
UNREACHABLE = "Home Assistant is unreachable"
REFUSED = "Home Assistant refused the token"
NOT_FOUND = "Home Assistant device not found"
# Only these domains can even be named: no locks, alarms, covers or scripts.
EntityId = Annotated[
    str, Path(max_length=255, pattern=rf"^({'|'.join(CONTROLLABLE)})\.[a-z0-9_]+$")
]


def ha_transport() -> httpx.BaseTransport | None:
    """Replaced by the tests."""
    return None


@dataclass(frozen=True)
class SmartConfig:
    house_id: UUID
    ha: HomeAssistant


def smart_config(
    settings: Annotated[Settings, Depends(get_settings)],
    transport: Annotated[httpx.BaseTransport | None, Depends(ha_transport)],
) -> SmartConfig | None:
    token = getattr(settings, "ha_token", "")
    if isinstance(token, SecretStr):
        token = token.get_secret_value()
    ha = HomeAssistant.configure(getattr(settings, "ha_url", ""), token, transport)
    try:
        house_id = UUID(str(getattr(settings, "ha_house_id", "")).strip())
    except ValueError:
        return None
    return SmartConfig(house_id, ha) if ha else None


Config = Annotated[SmartConfig | None, Depends(smart_config)]


def _allowed(db, house_id: UUID, user, config: SmartConfig | None) -> HomeAssistant | None:
    """The connection for this house, if it has one and the user may use it."""
    with database():
        require_role(db, house_id, user, "owner", "editor", "viewer")
        if config is None or config.house_id != house_id:
            return None
        require_role(db, house_id, user, "owner", "editor")
        return config.ha


@router.get("", response_model=SmartHomeRead)
def read_smart_home(house_id: UUID, db: UserDb, user: User, config: Config):
    ha = _allowed(db, house_id, user, config)
    if ha is None:
        return {"status": "not_configured"}
    try:
        rows = ha.states()
    except TokenRefused:
        return {"status": "token_refused"}
    except HomeAssistantError:
        return {"status": "unreachable"}
    areas = ha.areas()
    found = [d for row in rows if (d := device(row, areas or {}))]
    found.sort(key=lambda d: (d["area"] is None, d["area"] or "", d["name"].casefold()))
    return {"status": "ok", "areas_known": areas is not None, "devices": found}


@router.put("/devices/{entity_id}", response_model=SmartDeviceRead)
def switch_device(
    house_id: UUID, entity_id: EntityId, body: SmartSwitch,
    db: UserDb, user: User, config: Config,
):
    ha = _allowed(db, house_id, user, config)
    if ha is None:
        raise HTTPException(404, NOT_CONFIGURED)
    try:
        if ha.state(entity_id) is None:
            raise HTTPException(404, NOT_FOUND)
        changed = ha.switch(entity_id, body.on)
        row = next(
            (r for r in changed if isinstance(r, dict) and r.get("entity_id") == entity_id),
            None,
        ) or ha.state(entity_id)
    except TokenRefused:
        # Not 401 or 403: those are about the caller's own session.
        raise HTTPException(502, REFUSED) from None
    except HomeAssistantError:
        raise HTTPException(503, UNREACHABLE) from None
    found = device(row, {})
    if found is None:
        raise HTTPException(404, NOT_FOUND)
    return found
