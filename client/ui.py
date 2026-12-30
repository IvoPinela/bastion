"""Flet view for picking an invoice and showing its details."""

import flet as ft

from attachment import (
    ALLOWED_EXTENSIONS,
    MAX_FILE_BYTES,
    Attachment,
    AttachmentError,
    Kind,
    format_size,
    make_attachment,
)

PREVIEW_HEIGHT = 320


def _message(icon: ft.IconData, text: str, color: str | None = None) -> ft.Control:
    return ft.Column(
        horizontal_alignment=ft.CrossAxisAlignment.CENTER,
        controls=[
            ft.Icon(icon, size=56, color=color),
            ft.Text(text, text_align=ft.TextAlign.CENTER, color=color),
        ],
    )


def _details(attachment: Attachment) -> list[ft.Control]:
    if attachment.preview:
        preview = ft.Image(
            src=attachment.preview,
            height=PREVIEW_HEIGHT,
            fit=ft.BoxFit.CONTAIN,
            error_content=_message(
                ft.Icons.BROKEN_IMAGE_OUTLINED, "This image cannot be displayed."
            ),
        )
    elif attachment.kind is Kind.PDF:
        preview = _message(ft.Icons.PICTURE_AS_PDF_OUTLINED, "PDF selected")
    else:
        preview = _message(
            ft.Icons.IMAGE_OUTLINED, "Preview not available for this format."
        )

    return [
        preview,
        ft.Text(attachment.name, weight=ft.FontWeight.W_600, selectable=True),
        ft.Text(f"{attachment.kind.value} · {attachment.size_label}"),
    ]


def build_page(page: ft.Page) -> None:
    page.title = "Casa · Invoice"
    page.theme = ft.Theme(color_scheme_seed=ft.Colors.TEAL)
    page.scroll = ft.ScrollMode.AUTO

    result = ft.Column(
        horizontal_alignment=ft.CrossAxisAlignment.CENTER,
        controls=[_message(ft.Icons.RECEIPT_LONG_OUTLINED, "No file selected")],
    )

    def show_file(e: ft.FilePickerResultEvent) -> None:
        if not e.files:  # The user cancelled: keep the current selection.
            return
        picked = e.files[0]
        try:
            attachment = make_attachment(picked.name, picked.size, picked.bytes)
        except AttachmentError as error:
            result.controls = [
                _message(ft.Icons.ERROR_OUTLINE, str(error), ft.Colors.ERROR)
            ]
        else:
            result.controls = _details(attachment)

    picker = ft.FilePicker(on_result=show_file)

    # PickFiles opens the dialog inside the click gesture, which some mobile
    # browsers require.
    pick_button = ft.FilledButton(
        "Choose photo or PDF",
        icon=ft.Icons.ATTACH_FILE,
        action=ft.PickFiles(
            picker,
            file_type=ft.FilePickerFileType.CUSTOM,
            allowed_extensions=ALLOWED_EXTENSIONS,
            with_data=True,
        ),
    )

    page.add(
        ft.SafeArea(
            content=ft.Column(
                horizontal_alignment=ft.CrossAxisAlignment.STRETCH,
                spacing=16,
                controls=[
                    ft.Text("Invoice", size=24, weight=ft.FontWeight.W_600),
                    ft.Text(f"Photo or PDF, up to {format_size(MAX_FILE_BYTES)}."),
                    pick_button,
                    ft.Card(content=ft.Container(padding=24, content=result)),
                ],
            )
        )
    )
