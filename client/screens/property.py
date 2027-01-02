"""Purchase, value, comparable houses and documents of the selected house.

The section switch is here; the House section is in ``property_house``.
"""

import flet as ft

from i18n import tr
from screens.common import title
from screens.invest import invest_view
from screens.loan import loan_view
from screens.outlook import outlook_view
from screens.property_cards import certificate_notice, purchase_card
from screens.property_house import house_section
from screens.tenants import tenants_view

__all__ = ["certificate_notice", "property_view", "purchase_card"]


def property_view(app) -> list[ft.Control]:
    repo, house_id = app.repo, app.house.id
    found = repo.property(house_id)
    works = repo.summary(house_id).house.spent.total
    section = getattr(app, "property_section", "house")

    def choose(e):
        app.property_section = next(iter(e.control.selected))  # a set or a list
        app.render()

    switch = ft.SegmentedButton(
        selected=[section], show_selected_icon=False, on_change=choose,
        segments=[
            ft.Segment(value="house", label=ft.Text(tr("House"))),
            ft.Segment(value="loan", label=ft.Text(tr("Loan"))),
            ft.Segment(value="value", label=ft.Text(tr("Renting"))),
            ft.Segment(value="outlook", label=ft.Text(tr("Outlook"))),
        ],
    )
    if section == "loan":
        body = loan_view(app)
    elif section == "value":
        part = getattr(app, "rent_part", "figures")

        def pick(e):
            app.rent_part = next(iter(e.control.selected))
            app.render()

        chooser = ft.SegmentedButton(
            selected=[part], show_selected_icon=False, on_change=pick,
            segments=[ft.Segment(value="figures", label=ft.Text(tr("Figures"))),
                      ft.Segment(value="tenants", label=ft.Text(tr("Tenants")))],
        )
        body = [chooser, *(tenants_view(app) if part == "tenants" else invest_view(app))]
    elif section == "outlook":
        body = outlook_view(app)
    else:
        body = house_section(app, found, works)
    return [title(tr("Property")), switch, *body]
