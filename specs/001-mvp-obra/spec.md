# Specification 001: Houses, rooms and expenses

2026-12-30 · Status: clarified

## Goal
For each house and room, know what was budgeted, what has been spent and where each invoice is.

## User stories
- **US1 (P1)** As an owner, I sign in and create one or more houses.
- **US2 (P1)** As an owner, I create rooms in a house and give each a budget.
- **US3 (P1)** As an owner, I record an expense with date, supplier and an invoice photo or PDF, in one or more lines. Each line has a net amount, VAT rate, kind, material and room.
- **US4 (P1)** As an owner, I see budget, spent and variance per room and for the house, with VAT shown separately and totals by kind and material.
- **US5 (P3, later)** As an owner, I invite another person to a house, to edit or only view.

## Acceptance criteria
- US1: with two houses, switching house shows only that house's data.
- US2: deleting a room that has expenses is refused, with an explanation.
- US3: a line with a missing, zero or negative amount is refused. Only house members can open an invoice.
- US4: the house total spent equals the sum of the rooms plus the lines without a room. Net + VAT = total.
- US5: a viewer cannot create, change or delete anything.

## Requirements
- FR1: email and password authentication.
- FR2: amounts in euros, stored with exact decimal precision.
- FR3: UI usable in a phone browser.
- FR4: an expense line may have no room (for example, licences).
- FR5: the house has a total budget and each room its own. Budgets include VAT.
- FR6: kinds: material, labour, equipment, licence, other. The material (for example tile or paint) comes from an editable list.
- FR7: the VAT rate is chosen per line; the app does not decide which applies.
- NFR1: isolation between houses is enforced in the database, not only in the application.
- NFR2: the API serves web now and Android later without duplicating rules.

## Out of scope
| Spec | Content |
|---|---|
| 002 | Wall photos and tasks with dependencies |
| 003 | Network inventory and local agent |
| 004 | Alerts and periodic scans |
| 005 | Chatbot over house data (local model, Ollama) |
| 006 | Android app (packaging, camera, notifications) |

## Clarifications (2026-12-30)
- VAT is recorded separately.
- Budgets exist per room and for the whole house.
- Material type is recorded.
- The chatbot uses a local model (Ollama).
- There is a single user for now; more may come later. Schema and access rules already support this.
