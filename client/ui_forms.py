"""The expense form of ``BastionApp``: open, draft, save and delete."""

from datetime import date

from data.repository import RepositoryError
from i18n import tr
from logic.forms import ExpenseForm
from logic.insights import new_form, saved_message
from screens.add_expense import AddExpenseScreen


class ExpenseMixin:
    """Actions on expenses and their drafts."""

    def add_expense(self) -> None:
        self.attempt(
            lambda: self.open_form(
                new_form(
                    self.house.id,
                    self.repo.list_expenses(self.house.id),
                    self.repo.list_rooms(self.house.id),
                    date.today(),
                )
            )
        )

    def open_form(self, form: ExpenseForm) -> None:
        self.attempt(lambda: self._open_form(form))

    def _open_form(self, form: ExpenseForm) -> None:
        # A room may have been deleted since a draft was saved.
        known = {r.id for r in self.repo.list_rooms(form.house_id)}
        for line in form.lines:
            if line.room_id not in known:
                line.room_id = None
        self.form_screen = AddExpenseScreen(self, form)
        self.render()

    def leave_form(self) -> None:
        form = self.form_screen.form
        self.form_screen = None
        if form.has_content():
            self.repo.save_draft(form)
            self.render()
            self.notify(tr("Draft saved. Resume it from the overview."))
        else:
            self.repo.delete_draft(form.house_id, form.id)
            self.render()

    def discard(self, form: ExpenseForm) -> None:
        self.repo.delete_draft(form.house_id, form.id)
        self.render()

        def undo():
            self.repo.save_draft(form)
            self.render()

        self.notify(tr("Draft discarded."), undo)

    def save(self, form: ExpenseForm, new) -> None:
        expense = self.repo.add_expense(form.house_id, new)
        self.repo.delete_draft(form.house_id, form.id)
        self.form_screen = None
        self.render()

        def undo():
            # Back to a draft, so nothing typed is lost.
            self.repo.delete_expense(expense.house_id, expense.id)
            self.repo.save_draft(form)
            self.render()
            self.notify(tr("Expense removed and kept as a draft."))

        try:
            message = saved_message(self.repo.summary(expense.house_id), expense)
        except RepositoryError:
            message = tr("Expense saved.")
        self.notify(message, undo)

    def delete(self, expense) -> None:
        self.close_dialog()

        def remove():
            removed = self.repo.delete_expense(expense.house_id, expense.id)
            self.render()

            def undo():
                self.repo.restore_expense(removed)
                self.render()

            self.notify(tr("Expense deleted."), undo)

        self.attempt(remove)
