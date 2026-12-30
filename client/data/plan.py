"""Rooms drawn on the floor plan, what is recorded in them, and how to reach them.

``PlanMemory`` and ``PlanHttp`` are mixins for ``InMemoryRepository`` and
``HttpRepository``. They keep their own state lazily, because neither repository
calls ``super().__init__()``.
"""

from dataclasses import dataclass, replace
from uuid import UUID, uuid4

import httpx

from attachment import Attachment
from data.models import Document
from data.repository import RepositoryError
from i18n import tr
from logic.furniture import MAX_ROOM_WIDTH, MIN_ROOM_WIDTH, Piece, is_color, valid

MAX_NAME = 100
MAX_DETAIL = 200
FIRST_YEAR, LAST_YEAR = 1500, 2200

# Recorded in a room or for the whole house.
ITEM_KINDS = {
    "water_heater": "Water heater",
    "central_heating": "Central heating",
    "window": "Window type",
    "paint": "Paint",
    "electrics": "Electrics",
    "plumbing": "Plumbing",
    "other": "Other",
}
FEATURE_KINDS = {"attic": "Attic", "garage": "Garage", "parking": "Private parking space"}
WORK_KINDS = {
    "insulation": "External insulation (ETICS)",
    "roof": "Roof",
    "lift": "Lift",
    "facade": "Facade",
}
ALL_KINDS = {**ITEM_KINDS, **FEATURE_KINDS, **WORK_KINDS}
STATUSES = {"": "Not set", "done": "Done", "planned": "Planned"}


@dataclass(frozen=True)
class PlanRoom:
    id: UUID | None
    name: str
    x: float
    y: float
    w: float
    h: float
    wall_color: str = ""
    """``#RRGGBB``, or empty for the standard colour."""
    floor_color: str = ""
    width_cm: int = 0
    """Real width of the room, to size its furniture. Zero means not set."""


@dataclass(frozen=True)
class PlanItem:
    id: UUID | None
    kind: str
    room_id: UUID | None = None
    """None means the whole house."""
    detail: str = ""
    year: int = 0
    """Zero means not set."""
    status: str = ""


WALLS = {"north": "Top wall", "east": "Right wall", "south": "Bottom wall",
         "west": "Left wall"}
PHOTO_TYPES = {".jpg", ".jpeg", ".png", ".webp"}


@dataclass(frozen=True)
class RoomPhoto:
    id: UUID
    room_id: UUID
    wall: str


def _checked_photo(wall: str, file: Attachment) -> None:
    suffix = "." + file.name.rsplit(".", 1)[-1].lower()
    if wall not in WALLS or suffix not in PHOTO_TYPES or not file.data:
        raise RepositoryError(tr("Use a JPEG, PNG or WebP photo."))


@dataclass(frozen=True)
class Plan:
    rooms: tuple[PlanRoom, ...] = ()
    items: tuple[PlanItem, ...] = ()

    def in_room(self, room_id: UUID) -> tuple[PlanItem, ...]:
        return tuple(i for i in self.items if i.room_id == room_id)

    def of_kinds(self, kinds) -> tuple[PlanItem, ...]:
        """Items of the whole house with one of these kinds."""
        return tuple(i for i in self.items if i.room_id is None and i.kind in kinds)


def _checked_room(room: PlanRoom) -> PlanRoom:
    name = room.name.strip()
    if not name:
        raise RepositoryError(tr("Enter a name."))
    if len(name) > MAX_NAME:
        raise RepositoryError(tr("Use at most {0} characters.", MAX_NAME))
    inside = (room.x >= 0 and room.y >= 0 and room.w > 0 and room.h > 0
              and room.x + room.w <= 1.00001 and room.y + room.h <= 1.00001)
    if not inside:
        raise RepositoryError(tr("The room must be inside the plan."))
    return replace(room, name=name)


def _checked_item(item: PlanItem) -> PlanItem:
    detail = item.detail.strip()
    if item.kind not in ALL_KINDS or item.status not in STATUSES:
        raise RepositoryError(tr("The data was rejected"))
    if len(detail) > MAX_DETAIL:
        raise RepositoryError(tr("Use at most {0} characters.", MAX_DETAIL))
    if item.year and not FIRST_YEAR <= item.year <= LAST_YEAR:
        raise RepositoryError(tr("Use a year between {0} and {1}.", FIRST_YEAR, LAST_YEAR))
    return replace(item, detail=detail)


def _checked_style(wall_color: str, floor_color: str, width_cm: int) -> dict:
    colors = (wall_color, floor_color)
    if any(c and not is_color(c) for c in colors) or (
            width_cm and not MIN_ROOM_WIDTH <= width_cm <= MAX_ROOM_WIDTH):
        raise RepositoryError(tr("The data was rejected"))
    return {"wall_color": wall_color.upper(), "floor_color": floor_color.upper(),
            "width_cm": width_cm}


def _checked_piece(piece: Piece) -> Piece:
    if not valid(piece):
        raise RepositoryError(tr("The data was rejected"))
    return replace(piece, color=piece.color.upper())


class PlanMemory:
    """Plan storage of ``InMemoryRepository``."""

    def _plan_store(self, name: str) -> dict:
        return self.__dict__.setdefault(name, {})

    def plan(self, house_id: UUID) -> Plan:
        self._house(house_id)
        return self._plan_store("_plans").get(house_id, Plan())

    def _set_plan(self, house_id: UUID, rooms, items) -> None:
        self._plan_store("_plans")[house_id] = Plan(tuple(rooms), tuple(items))

    def save_plan_room(self, house_id: UUID, room: PlanRoom) -> PlanRoom:
        """Add the room when it has no id, otherwise change it."""
        found = self.plan(house_id)
        room = _checked_room(room)
        if room.id is None:
            room = replace(room, id=uuid4())
            rooms = (*found.rooms, room)
        elif any(r.id == room.id for r in found.rooms):
            # Colours and size are changed only by ``save_room_style``.
            old = next(r for r in found.rooms if r.id == room.id)
            room = replace(room, wall_color=old.wall_color, floor_color=old.floor_color,
                           width_cm=old.width_cm)
            rooms = tuple(room if r.id == room.id else r for r in found.rooms)
        else:
            raise RepositoryError(tr("This room no longer exists."))
        self._set_plan(house_id, rooms, found.items)
        return room

    def delete_plan_room(self, house_id: UUID, room_id: UUID) -> None:
        """What is recorded in the room goes with it."""
        found = self.plan(house_id)
        if any(p.room_id == room_id for p in self.photos(house_id)):
            raise RepositoryError(tr("Delete the photos of this room first."))
        self._set_plan(
            house_id,
            (r for r in found.rooms if r.id != room_id),
            (i for i in found.items if i.room_id != room_id),
        )
        self._plan_store("_furniture")[house_id] = tuple(
            p for p in self.furniture(house_id) if p.room_id != room_id)

    def save_room_style(self, house_id: UUID, room_id: UUID, wall_color: str,
                        floor_color: str, width_cm: int) -> PlanRoom:
        found = self.plan(house_id)
        style = _checked_style(wall_color, floor_color, width_cm)
        room = next((r for r in found.rooms if r.id == room_id), None)
        if room is None:
            raise RepositoryError(tr("This room no longer exists."))
        room = replace(room, **style)
        self._set_plan(
            house_id, (room if r.id == room_id else r for r in found.rooms), found.items)
        return room

    def furniture(self, house_id: UUID) -> list[Piece]:
        self._house(house_id)
        return list(self._plan_store("_furniture").get(house_id, ()))

    def save_furniture(self, house_id: UUID, piece: Piece) -> Piece:
        """Add the piece when it has no id, otherwise change it."""
        piece = _checked_piece(piece)
        if all(r.id != piece.room_id for r in self.plan(house_id).rooms):
            raise RepositoryError(tr("This room no longer exists."))
        pieces = self.furniture(house_id)
        if piece.id is None:
            piece = replace(piece, id=uuid4())
            pieces.append(piece)
        elif any(p.id == piece.id for p in pieces):
            pieces = [piece if p.id == piece.id else p for p in pieces]
        else:
            raise RepositoryError(tr("This piece no longer exists."))
        self._plan_store("_furniture")[house_id] = tuple(pieces)
        return piece

    def delete_furniture(self, house_id: UUID, piece_id: UUID) -> None:
        self._plan_store("_furniture")[house_id] = tuple(
            p for p in self.furniture(house_id) if p.id != piece_id)

    def save_plan_item(self, house_id: UUID, item: PlanItem) -> PlanItem:
        found = self.plan(house_id)
        item = _checked_item(item)
        if item.room_id is not None and all(r.id != item.room_id for r in found.rooms):
            raise RepositoryError(tr("This room no longer exists."))
        if item.id is None:
            item = replace(item, id=uuid4())
            items = (*found.items, item)
        elif any(i.id == item.id for i in found.items):
            items = tuple(item if i.id == item.id else i for i in found.items)
        else:
            raise RepositoryError(tr("This record no longer exists."))
        self._set_plan(house_id, found.rooms, items)
        return item

    def delete_plan_item(self, house_id: UUID, item_id: UUID) -> None:
        found = self.plan(house_id)
        self._set_plan(house_id, found.rooms, (i for i in found.items if i.id != item_id))

    def photos(self, house_id: UUID) -> list[RoomPhoto]:
        self._house(house_id)
        return list(self._plan_store("_photos").get(house_id, ()))

    def add_photo(self, house_id: UUID, room_id: UUID, wall: str, file: Attachment) -> None:
        if all(r.id != room_id for r in self.plan(house_id).rooms):
            raise RepositoryError(tr("This room no longer exists."))
        _checked_photo(wall, file)
        photo = RoomPhoto(uuid4(), room_id, wall)
        self._plan_store("_photos")[house_id] = (*self.photos(house_id), photo)
        self._plan_store("_photo_data")[photo.id] = file.data

    def photo_data(self, house_id: UUID, photo: RoomPhoto) -> bytes | None:
        self._house(house_id)
        return self._plan_store("_photo_data").get(photo.id)

    def delete_photo(self, house_id: UUID, photo_id: UUID) -> None:
        self._plan_store("_photos")[house_id] = tuple(
            p for p in self.photos(house_id) if p.id != photo_id)
        self._plan_store("_photo_data").pop(photo_id, None)

    def keep_plan_image(self, house_id: UUID, kind: str, file: Attachment) -> None:
        """Call right after ``add_document``: keeps the bytes of a floor plan."""
        if kind == "floor_plan" and file.data:
            document = self.property(house_id).documents[-1]
            self._plan_store("_plan_images")[document.id] = file.data

    def plan_image(self, house_id: UUID, document: Document) -> bytes | None:
        self._house(house_id)
        return self._plan_store("_plan_images").get(document.id)


def _room_from(row: dict) -> PlanRoom:
    return PlanRoom(
        UUID(row["id"]), row["name"],
        float(row["x"]), float(row["y"]), float(row["w"]), float(row["h"]),
        row.get("wall_color") or "", row.get("floor_color") or "", row.get("width_cm") or 0,
    )


def _piece_from(row: dict) -> Piece:
    return Piece(
        UUID(row["id"]), UUID(row["room_id"]), row["kind"], float(row["x"]), float(row["y"]),
        row["width"], row["depth"], row["height"], row["rotation"], row["color"],
    )


def _item_from(row: dict) -> PlanItem:
    room = row.get("room_id")
    return PlanItem(
        UUID(row["id"]), row["kind"], UUID(room) if room else None,
        row["detail"], row["year"], row["status"],
    )


class PlanHttp:
    """Plan access of ``HttpRepository``, using its ``_cache``, ``_send`` and ``_write``."""

    def plan(self, house_id: UUID) -> Plan:
        path = f"/houses/{house_id}/plan"
        if path not in self._cache:
            body = self._send("GET", path).json()
            self._cache[path] = Plan(
                tuple(_room_from(r) for r in body["rooms"]),
                tuple(_item_from(i) for i in body["items"]),
            )
        return self._cache[path]

    def save_plan_room(self, house_id: UUID, room: PlanRoom) -> PlanRoom:
        room = _checked_room(room)
        body = {"name": room.name, "x": room.x, "y": room.y, "w": room.w, "h": room.h}
        path = f"/houses/{house_id}/plan/rooms"
        if room.id is None:
            return _room_from(self._write("POST", path, json=body).json())
        return _room_from(self._write("PUT", f"{path}/{room.id}", json=body).json())

    def delete_plan_room(self, house_id: UUID, room_id: UUID) -> None:
        self._write("DELETE", f"/houses/{house_id}/plan/rooms/{room_id}")

    def save_plan_item(self, house_id: UUID, item: PlanItem) -> PlanItem:
        item = _checked_item(item)
        body = {
            "kind": item.kind,
            "room_id": str(item.room_id) if item.room_id else None,
            "detail": item.detail,
            "year": item.year,
            "status": item.status,
        }
        path = f"/houses/{house_id}/plan/items"
        if item.id is None:
            return _item_from(self._write("POST", path, json=body).json())
        return _item_from(self._write("PUT", f"{path}/{item.id}", json=body).json())

    def delete_plan_item(self, house_id: UUID, item_id: UUID) -> None:
        self._write("DELETE", f"/houses/{house_id}/plan/items/{item_id}")

    def save_room_style(self, house_id: UUID, room_id: UUID, wall_color: str,
                        floor_color: str, width_cm: int) -> PlanRoom:
        body = _checked_style(wall_color, floor_color, width_cm)
        path = f"/houses/{house_id}/plan/rooms/{room_id}/style"
        return _room_from(self._write("PUT", path, json=body).json())

    def furniture(self, house_id: UUID) -> list[Piece]:
        path = f"/houses/{house_id}/plan/furniture"
        if path not in self._cache:
            self._cache[path] = [_piece_from(r) for r in self._send("GET", path).json()]
        return list(self._cache[path])

    def save_furniture(self, house_id: UUID, piece: Piece) -> Piece:
        piece = _checked_piece(piece)
        body = {
            "room_id": str(piece.room_id), "kind": piece.kind, "x": piece.x, "y": piece.y,
            "width": piece.width, "depth": piece.depth, "height": piece.height,
            "rotation": piece.rotation, "color": piece.color,
        }
        path = f"/houses/{house_id}/plan/furniture"
        if piece.id is None:
            return _piece_from(self._write("POST", path, json=body).json())
        return _piece_from(self._write("PUT", f"{path}/{piece.id}", json=body).json())

    def delete_furniture(self, house_id: UUID, piece_id: UUID) -> None:
        self._write("DELETE", f"/houses/{house_id}/plan/furniture/{piece_id}")

    def plan_image(self, house_id: UUID, document: Document) -> bytes | None:
        """The plan's bytes: its size is needed to place the rooms, and the client
        then needs no access to the storage address. A document never changes,
        so it is downloaded once."""
        images = self.__dict__.setdefault("_plan_images", {})
        if document.id not in images:
            url = self.document_url(house_id, document)
            if url is None:
                return None
            try:
                response = self._files.get(url)
                response.raise_for_status()
            except httpx.HTTPError:
                raise RepositoryError(tr("The floor plan could not be downloaded.")) from None
            images[document.id] = response.content
        return images[document.id]

    def photos(self, house_id: UUID) -> list[RoomPhoto]:
        path = f"/houses/{house_id}/plan/photos"
        if path not in self._cache:
            self._cache[path] = [
                RoomPhoto(UUID(r["id"]), UUID(r["room_id"]), r["wall"])
                for r in self._send("GET", path).json()
            ]
        return self._cache[path]

    def add_photo(self, house_id: UUID, room_id: UUID, wall: str, file: Attachment) -> None:
        _checked_photo(wall, file)
        self._write(
            "POST", f"/houses/{house_id}/plan/rooms/{room_id}/photos",
            params={"filename": file.name, "wall": wall}, content=file.data,
            headers={"Content-Type": "application/octet-stream"}, timeout=60,
        )

    def photo_data(self, house_id: UUID, photo: RoomPhoto) -> bytes | None:
        """Downloaded once: a photo never changes."""
        kept = self.__dict__.setdefault("_photo_data", {})
        if photo.id not in kept:
            url = self._link(f"/houses/{house_id}/plan/photos/{photo.id}/url")
            if url is None:
                return None
            try:
                response = self._files.get(url)
                response.raise_for_status()
            except httpx.HTTPError:
                raise RepositoryError(tr("The photo could not be downloaded.")) from None
            kept[photo.id] = response.content
        return kept[photo.id]

    def delete_photo(self, house_id: UUID, photo_id: UUID) -> None:
        self._write("DELETE", f"/houses/{house_id}/plan/photos/{photo_id}")
