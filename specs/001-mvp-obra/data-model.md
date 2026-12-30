# Data model 001

| Table | Main fields |
|---|---|
| `houses` | id, name, budget numeric(12,2), created_by, created_at |
| `house_members` | house_id, user_id, role (`owner`, `editor`, `viewer`) |
| `rooms` | id, house_id, name, budget numeric(12,2) |
| `materials` | id, house_id, name |
| `expenses` | id, house_id, spent_on, supplier, note |
| `expense_lines` | id, house_id, expense_id, room_id (optional), kind (`material`, `labour`, `equipment`, `licence`, `other`), material_id (optional), description, net_amount numeric(12,2) > 0, vat_rate numeric(5,2) >= 0, vat_amount numeric(12,2) >= 0 |
| `attachments` | id, house_id, expense_id, storage_path, mime_type |

An invoice is one `expense`. It may have several lines with different VAT rates, materials and rooms.
A line's total is `net_amount + vat_amount`. VAT is computed from the rate (rounded half up to cents) and can be overridden to match the invoice.

## Access rules (RLS)
- Read: be a member of the house.
- Write: role `owner` or `editor`.
- Manage members and delete the house: `owner` only.
- Whoever creates a house automatically becomes its `owner`.
- A line's room, material and expense must belong to the same house (composite foreign keys with `house_id`).
