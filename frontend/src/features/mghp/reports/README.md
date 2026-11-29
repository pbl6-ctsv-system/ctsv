# MGHP reports

- `ReportsWorkspace`: route orchestration, authorized round filters and independent overview/comparison/trends/detail state. The backend supplies all domain counts and rates.
- `ReportCharts`: SVG/bar rendering and accessible legend controls. Chart color/status labels belong to this feature; other modules must not import MGHP components.
- `ReportComparisons`: round processing comparisons and semester/policy breakdown; missing actual dates are never replaced by plans.
- `model.mjs`: query construction and Vietnamese presentation formatting; no benefit calculation.
- `types.ts`: dashboard wire only, not Entity types.

Shared dependencies: `RoundFilterBar`/filter model, AuthClient, React AppShell/navigation/tokens. Backend owns object scope, sources, DISTINCT and denominator; the UI never aggregates pages of application APIs. PP/PHT reuse the results view with backend-enforced completed + published sources; no specialist mutation capability is granted.

Keep report source/metrics shared within MGHP. A future module should define its own authorized read model; only extract a neutral chart renderer when there is an actual second consumer, rather than copy domain formulas or build a scheduling/report engine.

Verification: `node --test tests/mghp-reports.test.mjs tests/mghp-round-filter.test.mjs`, `npm run build`; real DEV browser harness `e2e/reports-dev.cjs`. Contract/plan in `nghiepvu/01-thiet-ke/ctsv/api-contracts/mghp-statistics-api.md` and `nghiepvu/09-trien-khai/mghp-statistics-implementation-plan.md`.
