"""Suggestions of the local AI, for both repositories."""

from uuid import UUID

from data.repository import RepositoryError
from i18n import tr
from logic import pdf_image, vision
from logic.furniture import KINDS


def _picture(data: bytes) -> bytes:
    """The invoice as a picture the model reads: PNG or JPEG, the first page of a PDF."""
    if data.startswith(b"%PDF-"):
        data = pdf_image.first_page_png(data)
    if not data or not data.startswith((b"\x89PNG", b"\xff\xd8")):
        raise RepositoryError(tr("The AI reads JPG and PNG pictures and PDFs. Type this one."))
    return data


class VisionMemory:
    def read_invoice(self, house_id: UUID, data: bytes) -> dict:
        picture = _picture(data)
        try:
            return vision.invoice_in(picture)
        except vision.VisionError as error:
            raise RepositoryError(tr(str(error))) from None

    def read_statement_image(self, image: bytes) -> str:
        try:
            return vision.lines_in(image)
        except vision.VisionError as error:
            raise RepositoryError(tr(str(error))) from None

    def see_furniture(self, house_id: UUID, room_id: UUID) -> list[tuple[str, dict]]:
        """(wall, what was seen) for the newest photo of each wall."""
        newest = {p.wall: p for p in self.photos(house_id) if p.room_id == room_id}
        try:
            return [(wall, seen) for wall, photo in newest.items()
                    for seen in vision.furniture_in(
                        self.photo_data(house_id, photo), list(KINDS))]
        except vision.VisionError as error:
            raise RepositoryError(tr(str(error))) from None

    def see_rooms(self, house_id: UUID, document) -> list[dict]:
        try:
            return vision.rooms_in(self.plan_image(house_id, document))
        except vision.VisionError as error:
            raise RepositoryError(tr(str(error))) from None


class VisionHttp:
    def read_invoice(self, house_id: UUID, data: bytes) -> dict:
        return self._send("POST", f"/houses/{house_id}/vision/invoice", content=data,
                          headers={"Content-Type": "application/octet-stream"},
                          timeout=vision.TIMEOUT).json()

    def read_statement_image(self, image: bytes) -> str:
        return self._send("POST", "/budget/statement-image", content=image,
                          headers={"Content-Type": "application/octet-stream"},
                          timeout=vision.TIMEOUT).json()["text"]

    def see_furniture(self, house_id: UUID, room_id: UUID) -> list[tuple[str, dict]]:
        rows = self._send("POST", f"/houses/{house_id}/vision/rooms/{room_id}",
                          params={"kinds": ",".join(KINDS)}, timeout=vision.TIMEOUT * 4).json()
        return [(r["wall"], r) for r in rows]

    def see_rooms(self, house_id: UUID, document) -> list[dict]:
        return self._send("POST", f"/houses/{house_id}/vision/plan/{document.id}",
                          timeout=vision.TIMEOUT).json()
