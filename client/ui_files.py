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
        reading, done = self.statement_reading
        image = e.files[0].bytes

        def work():
            reading(True)
            try:
                done(self.repo.read_statement_image(image))
            except RepositoryError as error:
                reading(False)
                self.notify(str(error))

        run = getattr(self.page, "run_thread", None)
        run(work) if run else work()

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
