"""A screenshot read in the background is not lost by leaving the section."""

from types import SimpleNamespace

from data.repository import RepositoryError
from ui_files import FilesMixin

PICKED = SimpleNamespace(files=[SimpleNamespace(bytes=b"\x89PNG")])


def _app(read):
    app = FilesMixin()
    later, said = [], []
    app.statement, app.statement_view = {}, None
    app.page = SimpleNamespace(run_thread=later.append)
    app.repo = SimpleNamespace(read_statement_image=read)
    app.notify = said.append
    return app, later, said


def test_the_result_waits_while_the_section_is_closed():
    app, later, said = _app(lambda image: "2027-01-02;Lidl;20,50")
    app._statement_picked(PICKED)
    assert app.statement["busy"]
    later[0]()
    assert (app.statement["busy"], app.statement["text"]) == (False, "2027-01-02;Lidl;20,50")
    assert len(said) == 1 and "20,50" not in said[0]


def test_an_older_picture_and_a_failure_leave_nothing():
    def down(image):
        raise RepositoryError("off")

    app, later, said = _app(down)
    app._statement_picked(PICKED)
    app._statement_picked(PICKED)
    later[0]()
    assert app.statement["busy"] and not said
    later[1]()
    assert not app.statement["busy"] and said == ["off"]
