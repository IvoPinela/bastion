"""What ``BastionApp`` does with the files the user picks."""

import flet as ft

from attachment import AttachmentError, make_attachment
from data.repository import RepositoryError
from i18n import tr


class FilesMixin:
    """Statements, photos and documents coming from the file pickers."""

    def _statement_picked(self, e) -> None:
        if not e.files or not e.files[0].bytes:
            return
        image = e.files[0].bytes
        token = object()
        self.statement.clear()
        self.statement.update(busy=True, token=token)
        self._show_statement()

        def work():
            try:
                found = self.repo.read_statement_image(image)
            except RepositoryError as error:
                found, problem = None, str(error)
            if self.statement.get("token") is not token:
                return  # another picture was picked meanwhile
            self.statement.update(busy=False, text=found or None)
            shown = self._show_statement()
            if found is None:
                self.notify(problem)
            elif not found:
                self.notify(tr("No payment found on the picture."))
            elif not shown:
                self.notify(tr("The statement is read. Open Spending to check it."))

        run = getattr(self.page, "run_thread", None)
        run(work) if run else work()

    def _show_statement(self) -> bool:
        """Update the spending section if it is on screen; False when it is not."""
        if not self.statement_view:
            return False
        self.statement_view()
        return True

    def _invoice_picked(self, e) -> None:
        if self.form_screen and e.files:  # Empty when the user cancels.
            self.form_screen.read_invoice(e.files[:1])

    def _files_picked(self, e: ft.FilePickerResultEvent) -> None:
        if self.form_screen and e.files:  # Empty when the user cancels.
            self.form_screen.add_files(e.files)
        elif e.files and self.tenant_target:
            self.attempt(lambda: self.add_tenant_files(e.files))
        elif e.files and self.photo_room:
            self.attempt(lambda: self.add_photos(e.files))
        elif e.files:
            self.attempt(lambda: self.add_documents(e.files))

    def add_photos(self, files) -> None:
        for picked in files:
            try:
                file = make_attachment(picked.name, picked.size, picked.bytes)
            except AttachmentError as error:
                self.notify(str(error))
                return
            self.repo.add_photo(self.house.id, self.photo_room, self.wall, file)
        self.render()
        self.notify(tr("Photo saved."))

    def add_tenant_files(self, files) -> None:
        tenant_id, phase = self.tenant_target
        for picked in files:
            try:
                file = make_attachment(picked.name, picked.size, picked.bytes)
            except AttachmentError as error:
                self.notify(str(error))
                return
            self.repo.add_tenant_file(self.house.id, tenant_id, phase, file)
        self.render()
        self.notify(tr("Photo saved."))

    def add_documents(self, files) -> None:
        for picked in files:
            try:
                file = make_attachment(picked.name, picked.size, picked.bytes)
            except AttachmentError as error:
                self.notify(str(error))
                return
            self.repo.add_document(self.house.id, self.document_kind, file)
        self.render()
        self.notify(tr("Document saved."))
