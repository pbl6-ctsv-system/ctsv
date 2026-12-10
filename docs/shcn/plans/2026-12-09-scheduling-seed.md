# SHCN CV-06/CV-07 DEV scheduling data implementation plan

Owner request: seed complete data to resolve the missing timetable shown on the current round. This is explicit DEV provisioning authorization, separate from SQL integration tests. Execute inline on the existing dirty feature branch; preserve existing work. No migration, reset, Auth provisioning, backend/frontend changes, signing or destructive rehearsal.

**Goal:** prepare semester 2610 for both teachers in effective signed assignment 4/v2 and expose useful timetable, room, occupancy and lock scenarios through real scheduling APIs.

**Architecture:** standalone `tools/dev/shcn/seed-scheduling.ps1` v1.0.0 with `plan|seed|status`, reusing Dev.Common configuration and integrated SQL authentication. Pure fixture generator in `Scheduling.Fixture.ps1`; standalone offline assertions in `Scheduling.Fixture.Tests.ps1`. Verify exact DEV instance/database/owner/marker/V78/source/signed assignment. Backup COPY_ONLY/CHECKSUM and VERIFYONLY before insert-only transaction, take DEV fixture/import/scheduler locks, hash protected data and owned rows, record version/spec/tool hashes and append maintenance audit. Idempotent rerun must not rewrite edited data.

**Fixtures:** 2026-09-01 through 2027-01-31; two synthetic course mappings for DEV-SHCN-GV-001 and DEV-SHCN-GV-B; fourteen rooms (eleven active F/H/E/B/A/C/G/S plus locked/unused/absent examples); recurring teacher timetable with hidden/online/exam examples and room-only usage; Jan 1 holiday; three lock headers/details covering evening, weekend/morning and afternoon. Use reserved DEV codes and explicit synthetic ownership markers. All three current meetings remain untouched.

- [x] Capture status/diff/untracked hashes; inspect exact live schema, mappings, current audience date ranges and missing data. Expected: BGH 4/v2 unchanged, three meetings CHUA, zero target reference rows.
- [x] Red/green pure fixture tests: unique identifiers, exact teacher/course/semester joins, room groups/exclusions, valid periods/dates, flag semantics, no Sunday schedule candidates, sample dates for both engine rounds and manual availability. Test wrong target metadata rejection without SQL.
- [x] Implement guarded insert-only tool, schema and protected/owned hash checks, backup/verify, ledger/audit and status. Read SQL plan first; do not auto-migrate or take ownership of existing conflicting codes.
- [x] Run seed on verified DEV and run again to prove no-op. Confirm source/round/assignment/Flyway/triggers protected hashes and reference readback. Do not run fixed-fixture SQL IT on DEV.
- [x] Real HTTPS/Auth/SQL read-only smoke with existing DEV account: list current meetings and query teacher/room availability on busy/free, session, lock and holiday examples; inspect desktop manual dialog and start dialog readiness. Do not click start/retry/save or replace the owner's existing round schedules. Credentials in memory only; one login/account; no API interception.
- [x] Document seeded codes, date range, user steps for auto/retry/manual, exact evidence/results and remaining full SQL IT/DEV end-to-end gates. Update README/readiness; verify prior changes are preserved and close owned browser helpers.

Acceptance: original 409 missing-course condition has complete real reference mappings; usable active rooms and timetable occupancy exist for both signed teachers; APIs report expected busy/free rooms; all seed writes are audited, backed up and idempotent. Full engine write smoke remains a separate owner action unless explicitly needed to complete seed verification.
