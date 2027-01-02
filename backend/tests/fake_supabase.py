"""In-memory stand-in for the parts of the Supabase client the API uses.

It imitates what the database does for these tests: defaults, the unique names,
the "room in use" foreign keys, cascades, and Row Level Security for one user with
a role per house. The real policies are tested by supabase/tests.
"""

from copy import deepcopy
from datetime import UTC, datetime
from uuid import uuid4

from postgrest import APIError
from storage3.exceptions import StorageApiError

CHILDREN = ("rooms", "materials", "expenses", "expense_lines", "attachments",
            "house_finance", "payments", "comparables", "house_documents",
            "house_profile", "fixed_costs", "tenants", "tenant_files", "tenant_events",
            "tenant_people")
EMBEDS = {"lines:expense_lines(*)": ("lines", "expense_lines"),
          "attachments(*)": ("attachments", "attachments")}


def api_error(code):
    return APIError({"code": code, "message": "secret database detail", "hint": None,
                     "details": None})


class Result:
    def __init__(self, data):
        self.data = data


class Query:
    def __init__(self, db, table):
        self.db, self.table = db, table
        self.action, self.payload, self.columns = "select", None, "*"
        self.filters, self.orders, self.window = [], [], None

    def select(self, columns="*"):
        self.columns = columns
        return self

    def insert(self, payload, returning="representation"):
        self.action, self.payload = "insert", payload
        return self

    def update(self, payload):
        self.action, self.payload = "update", payload
        return self

    def delete(self):
        self.action = "delete"
        return self

    def eq(self, column, value):
        if (self.table, column) == ("user_budgets", "version") and not self.db.budget_versions:
            self.db.failures[(self.action, self.table)] = api_error("42703")
        self.filters.append(lambda row: str(row.get(column)) == str(value))
        return self

    def in_(self, column, values):
        allowed = {str(v) for v in values}
        self.filters.append(lambda row: str(row.get(column)) in allowed)
        return self

    def order(self, column, desc=False):
        self.orders.append((column, desc))
        return self

    def range(self, start, end):
        self.window = (start, end)
        return self

    def execute(self):
        self.db.calls.append((self.action, self.table))
        failure = self.db.failures.pop((self.action, self.table), None)
        if failure:
            raise failure
        return Result(getattr(self, f"_{self.action}")())

    def _matching(self):
        return [
            row for row in self.db.tables[self.table]
            if self.db.role(self.table, row) and all(f(row) for f in self.filters)
        ]

    def _select(self):
        rows = list(self._matching())
        for column, desc in reversed(self.orders):
            rows.sort(key=lambda row: str(row[column]), reverse=desc)
        if self.window:
            rows = rows[self.window[0] : self.window[1] + 1]
        rows = deepcopy(rows)
        for key, (name, table) in EMBEDS.items():
            if key in self.columns:
                for row in rows:
                    row[name] = deepcopy(
                        [c for c in self.db.tables[table] if c["expense_id"] == row["id"]])
        return rows

    def _insert(self):
        items = self.payload if isinstance(self.payload, list) else [self.payload]
        added = []
        for item in items:
            row = {"id": str(uuid4()), **item}
            if self.table == "houses":
                row.setdefault("created_by", self.db.user_id)
                row.setdefault("created_at", datetime.now(UTC).isoformat())
            elif self.table == "user_budgets":
                if row["user_id"] != self.db.user_id:
                    raise api_error("42501")
                if any(r["user_id"] == row["user_id"] for r in self.db.tables[self.table]):
                    raise api_error("23505")
                if self.db.budget_versions:  # the trigger numbers it
                    row["version"] = 1
            elif self.db.roles.get(row["house_id"]) not in ("owner", "editor"):
                raise api_error("42501")
            if "id" in item and any(r.get("id") == item["id"]
                                    for r in self.db.tables[self.table]):
                raise api_error("23505")
            self.db.check(self.table, row)
            added.append(row)
        for row in added:
            self.db.tables[self.table].append(row)
            if self.table == "houses":
                self.db.tables["house_members"].append(
                    {"house_id": row["id"], "user_id": self.db.user_id, "role": "owner"})
        return deepcopy(added)

    def _writable(self):
        needed = ("owner",) if (self.table, self.action) == ("houses", "delete") else (
            "owner", "editor")
        return [r for r in self._matching() if self.db.role(self.table, r) in needed]

    def _update(self):
        rows = self._writable()
        for row in rows:
            self.db.check(self.table, {**row, **self.payload})
            row.update(self.payload)
            if self.table == "user_budgets" and self.db.budget_versions:
                row["version"] += 1
        return deepcopy(rows)

    def _delete(self):
        rows = self._writable()
        for row in rows:
            self.db.remove(self.table, row)
        return deepcopy(rows)


class Bucket:
    def __init__(self, db):
        self.db = db

    def _can_write(self, path):
        return self.db.roles.get(path.split("/")[0]) in ("owner", "editor")

    def _fail(self, action):
        failure = self.db.failures.pop((action, "storage"), None)
        if failure:
            raise failure

    def upload(self, path, file, file_options=None):
        self._fail("upload")
        if not self._can_write(path):
            raise StorageApiError("row violates row-level security policy", "Unauthorized", 403)
        self.db.files[path] = (bytes(file), file_options["content-type"])

    def remove(self, paths):
        self._fail("remove")
        removed = [p for p in paths if self._can_write(p) and p in self.db.files]
        for path in removed:
            del self.db.files[path]
        return [{"name": p} for p in removed]

    def create_signed_url(self, path, expires_in):
        self._fail("sign")
        if path not in self.db.files:
            raise StorageApiError("Object not found", "not_found", 404)
        url = f"https://unit-test.supabase.co/sign/{path}?token=t&exp={expires_in}"
        return {"signedURL": url, "signedUrl": url}


class Storage:
    def __init__(self, db):
        self.db = db

    def from_(self, bucket):
        assert bucket == "attachments"
        return Bucket(self.db)


class FakeSupabase:
    def __init__(self, user_id):
        self.user_id = str(user_id)
        self.tables = {name: [] for name in ("houses", "house_members", "user_budgets", *CHILDREN)}
        self.files = {}
        self.calls = []
        self.failures = {}  # (action, table) -> exception raised once
        self.storage = Storage(self)
        self.budget_versions = True  # False: the version migration is not applied

    @property
    def roles(self):
        """House id -> role of the signed-in user, as recorded in house_members."""
        return {m["house_id"]: m["role"] for m in self.tables["house_members"]
                if m["user_id"] == self.user_id}

    def set_role(self, house_id, role):
        for member in self.tables["house_members"]:
            if member["house_id"] == house_id:
                member["role"] = role

    def table(self, name):
        return Query(self, name)

    def role(self, table, row):
        if table == "user_budgets":  # private to its user, not tied to a house
            return "owner" if row["user_id"] == self.user_id else None
        return self.roles.get(row["id"] if table == "houses" else row["house_id"])

    def check(self, table, row):
        others = [r for r in self.tables[table] if r["id"] != row.get("id")] \
            if table != "house_members" else []
        if table in ("rooms", "materials"):
            if any(r["house_id"] == row["house_id"]
                   and r["name"].strip().lower() == row["name"].strip().lower() for r in others):
                raise api_error("23505")
        if table == "expense_lines":
            for column, parent in (("room_id", "rooms"), ("material_id", "materials")):
                if row.get(column) and not any(
                    p["id"] == row[column] and p["house_id"] == row["house_id"]
                    for p in self.tables[parent]
                ):
                    raise api_error("23503")

    def remove(self, table, row):
        column = {"rooms": "room_id", "materials": "material_id"}.get(table)
        if column and any(l[column] == row["id"] for l in self.tables["expense_lines"]):
            raise api_error("23503")
        self.tables[table].remove(row)
        if table == "expenses":
            for child in ("expense_lines", "attachments"):
                self.tables[child] = [
                    c for c in self.tables[child] if c["expense_id"] != row["id"]]
        if table == "houses":
            for child in CHILDREN + ("house_members",):
                self.tables[child] = [
                    c for c in self.tables[child] if c["house_id"] != row["id"]]
