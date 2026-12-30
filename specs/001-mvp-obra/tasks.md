# Tasks 001

## Setup
- [x] T001 Folder structure, virtual environment, dependencies, `.gitignore`, `.env.example`
- [x] T002 Create the Supabase project and fill in `.env` (done by the owner)
- [ ] T003 Flet proof of concept: pick a photo on the web and on an Android phone

## Foundation
- [x] T004 Migration: tables and constraints
- [x] T005 Migration: RLS policies and private bucket
- [x] T006 Isolation tests: user B can neither read nor write user A's house
- [x] T007 FastAPI: JWT verification and per-request Supabase client

## US1 and US2: houses and rooms
- [x] T008 Tests and endpoints for houses and rooms
- [ ] T009 Sign-in, house selector and room screens

## US3: expenses
- [x] T010 Tests and endpoints for expenses, lines (VAT, kind, material, room), materials and attachments
- [ ] T011 New expense screen with multiple lines and invoice

## US4: summary
- [x] T012 Tests and calculation of budget, spent and variance, VAT separate, totals by room, house, kind and material
- [ ] T013 Summary screen

## US5: sharing (later)
- [ ] T014 Invitations and roles, with tests
