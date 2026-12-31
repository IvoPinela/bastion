"""Reminders written by the owner, and the backup of everything."""

from dataclasses import replace
from datetime import date
from uuid import UUID, uuid4

from i18n import tr
from logic.agenda import Reminder, done


def _checked(reminder: Reminder) -> Reminder:
    title = reminder.title.strip()
    if not title or len(title) > 120 or reminder.every_months not in (0, 1, 3, 6, 12):
        from data.repository import RepositoryError
        raise RepositoryError(tr("Enter a title and a date."))
    return replace(reminder, title=title)


class AgendaMemory:
    def reminders(self, house_id: UUID) -> list[Reminder]:
        self._house(house_id)
        found = self.__dict__.setdefault("_reminders", {}).get(house_id, ())
        return sorted(found, key=lambda r: r.due)

    def add_reminder(self, house_id: UUID, reminder: Reminder) -> None:
        kept = (*self.reminders(house_id), replace(_checked(reminder), id=uuid4()))
        self._reminders[house_id] = kept

    def delete_reminder(self, house_id: UUID, reminder_id: UUID) -> None:
        self._reminders[house_id] = tuple(
            r for r in self.reminders(house_id) if r.id != reminder_id)

    def finish_reminder(self, house_id: UUID, reminder_id: UUID) -> None:
        for r in self.reminders(house_id):
            if r.id == reminder_id:
                self.delete_reminder(house_id, reminder_id)
                following = done(r)
                if following:
                    self._reminders[house_id] = (*self.reminders(house_id), following)

    def backup(self, auto: bool = False) -> str:
        from data.repository import RepositoryError
        raise RepositoryError(tr("The demo has nothing to back up."))


class AgendaHttp:
    def reminders(self, house_id: UUID) -> list[Reminder]:
        return self._list(f"/houses/{house_id}/reminders", lambda r: Reminder(
            UUID(r["id"]), r["title"], date.fromisoformat(r["due"]), r["every_months"]))

    def add_reminder(self, house_id: UUID, reminder: Reminder) -> None:
        r = _checked(reminder)
        self._write("POST", f"/houses/{house_id}/reminders", json={
            "title": r.title, "due": r.due.isoformat(), "every_months": r.every_months})

    def delete_reminder(self, house_id: UUID, reminder_id: UUID) -> None:
        self._write("DELETE", f"/houses/{house_id}/reminders/{reminder_id}")

    def finish_reminder(self, house_id: UUID, reminder_id: UUID) -> None:
        for r in self.reminders(house_id):
            if r.id != reminder_id:
                continue
            following = done(r)
            if following is None:
                self.delete_reminder(house_id, reminder_id)
            else:
                self._write("PUT", f"/houses/{house_id}/reminders/{reminder_id}", json={
                    "title": following.title, "due": following.due.isoformat(),
                    "every_months": following.every_months})

    def backup(self, auto: bool = False) -> str:
        response = self._send("POST", "/backup", params={"auto": auto}, timeout=120)
        return response.json()["file"]
