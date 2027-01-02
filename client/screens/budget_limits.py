"""Bills, subscriptions and the monthly limits the owner sets."""

from dataclasses import replace

import flet as ft

from i18n import tr
from logic import budget as b
from logic import wealth as w
from logic.formatting import money
from screens import palette
from screens.budget_common import CATEGORIES, _bar, _dialog, _field, _number
from screens.common import card, heading, muted, secondary_button, status_line


BILL_NAMES = {"electricity": ("Electricity", ft.Icons.BOLT),
              "water": ("Water", ft.Icons.WATER_DROP),
              "gas": ("Gas", ft.Icons.LOCAL_FIRE_DEPARTMENT),
              "internet": ("Phone and internet", ft.Icons.WIFI),
              "gym": ("Gym", ft.Icons.FITNESS_CENTER),
              "netflix": ("Netflix", ft.Icons.MOVIE), "spotify": ("Spotify", ft.Icons.MUSIC_NOTE),
              "ai": ("AI plan", ft.Icons.AUTO_AWESOME)}


def _bills(app, budget: b.Budget, month: str) -> ft.Control:
    rows: list[ft.Control] = [heading(tr("Bills and subscriptions"))]
    for key, (name, icon) in BILL_NAMES.items():
        spent, limit = w.bill_spent(budget, month, key), w.limit_of(budget, key)
        if not spent and not limit:
            continue
        over = bool(limit) and spent > limit
        rows.append(_bar(tr(name), spent, limit or spent, None,
                         palette.DANGER if over else palette.BLUE, icon))
        if limit:
            rows.append(status_line(
                ft.Icons.WARNING_AMBER if over else ft.Icons.CHECK_CIRCLE_OUTLINE,
                tr("{0} over the limit of {1}.", money(spent - limit), money(limit)) if over
                else tr("{0} left of the limit of {1}.", money(limit - spent), money(limit)),
                palette.DANGER if over else None))
    if len(rows) == 1:
        rows.append(muted(tr("Set an allowance for the gym, water, Netflix and others.")))
    rows.append(secondary_button(tr("Allowances"), lambda e: edit_allowances(app),
                                 ft.Icons.TUNE))
    return card(*rows)


def edit_allowances(app) -> None:
    budget = app.repo.budget()
    fields = {k: _field(tr(n) + ", €", w.limit_of(budget, k)) for k, (n, _) in BILL_NAMES.items()}

    def submit():
        values = {k: _number(f) for k, f in fields.items()}
        if any(v is None or v < 0 for v in values.values()):
            return False
        limits = tuple(x for x in budget.limits if x.category not in BILL_NAMES)
        limits += tuple(b.Limit(k, v) for k, v in values.items() if v)
        app.repo.save_budget(replace(budget, limits=limits))
        return True

    _dialog(app, tr("Allowances"), [
        muted(tr("Leave a category empty to set no limit.")), *fields.values()], submit)


def edit_limits(app) -> None:
    budget = app.repo.budget()
    fields = {k: _field(tr(v) + ", €", w.limit_of(budget, k)) for k, v in CATEGORIES.items()}

    def submit():
        values = {k: _number(f) for k, f in fields.items()}
        if any(v is None or v < 0 for v in values.values()):
            return False
        limits = tuple(x for x in budget.limits if x.category not in CATEGORIES)
        limits += tuple(b.Limit(k, v) for k, v in values.items() if v)
        app.repo.save_budget(replace(budget, limits=limits))
        return True

    _dialog(app, tr("Monthly limits"), [
        muted(tr("Leave a category empty to set no limit.")), *fields.values()], submit)
