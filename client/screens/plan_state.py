"""What the floor plan remembers between renders."""

from dataclasses import dataclass
from uuid import UUID

from data.plan import PlanRoom


@dataclass
class PlanState:
    """What the screen remembers between renders."""

    house_id: UUID
    three_d: bool = False
    t: float = 0.0
    """How far the view has turned: 0 flat, 1 isometric."""
    yaw: float = 0.0
    """Extra turn of the 3D house, in radians."""
    room_yaw: float = 0.0
    """The same for the room being visited."""
    marking: bool = False
    first: tuple[float, float] | None = None
    """First corner tapped, in pixels of the frame."""
    inside: UUID | None = None
    """Room being visited through its photos."""
    wall: str = "north"
    run: int = 0
    """Changes when a new animation replaces the current one."""
    piece: UUID | None = None
    """Furniture selected in the room being visited."""
    entering: bool = False
    """True when the room has just been entered, to animate it."""


def _state(app) -> PlanState:
    state = getattr(app, "plan_state", None)
    if state is None or state.house_id != app.house.id:
        state = app.plan_state = PlanState(app.house.id)
    return state


def _enter(app, room: PlanRoom) -> None:
    state = _state(app)
    state.inside, state.wall = room.id, "north"
    state.piece, state.entering, state.room_yaw = None, True, 0.0
    app.render()
