# CashFlow Development Status

**Active Development Branch:** `dev` (branched from `feat/phase-1-foundation` @ `6e4cbf7`)  
**Last Updated:** 2026-12-04 (Post-rc18 UI polish: search/chips, snackbars, empty Add, skeletons)  
**Build Verification Command:** `./gradlew assembleDebug testDebugUnitTest :core:test --rerun-tasks`

### UI stack honesty (current)

CashFlow Compose UI is on **Material 3 `1.5.0`** (BOM `2026.08.00`) with a **real** Expressive theme host and selected library components. This is **partial, production-honest Expressive adoption** — not every Expressive surface in the Material catalog.

#### Honesty checklist — library Expressive API vs CashFlow wrapper

| Surface | Status | Notes |
| --- | --- | --- |
| `MaterialExpressiveTheme` | **Library** | Hosts brand color/type/shape inside `CashFlowTheme` |
| `MotionScheme.expressive()` / `MaterialTheme.motionScheme` | **Library** | Stock M3 components inherit; wrappers/nav icons use theme specs |
| Increased shape roles (`largeIncreased`, …) | **Library tokens** | Defined; used selectively (heroes/CTAs), not every list row |
| `ContainedLoadingIndicator` | **Library (opt-in)** | Via `CashFlowLoadingIndicator`; needs `@OptIn(ExperimentalMaterial3ExpressiveApi)` |
| `CashFlowPrimaryButton` / `CashFlowTonalButton` / `CashFlowCard` | **M3 + brand chrome** | M3 Button/Card + calm press scale + brand border/min-height |
| `CashFlowHeroCard`, OTP PIN, brand logo, status badges | **Custom product** | Kept intentionally |
| Bottom navigation | **Standard M3 `NavigationBar`** | `ShortNavigationBar` skipped for 5-tab financial IA |
| Sheets | **M3 `ModalBottomSheet` + `rememberBottomSheetState`** | Hidden/Expanded only |
| Selection | **M3 `SegmentedButton` / `FilterChip` / `Switch`** | Already correct; no ButtonGroup forced onto dense ledgers |
| Emphasized typography roles | **Not customized** | Defaults from Expressive theme; amounts stay on `tnum` paths |
| ButtonGroup / SplitButton / FAB menu / floating toolbars | **Not adopted** | Non-goal for calm ledger UX in this pass |

**Do claim:** library Expressive **theme + motion** are live; loader uses official ContainedLoadingIndicator.  
**Do not claim:** every Material Expressive component catalog item is wired app-wide.

**Toolchain note (Phase 1):** material3 `1.5.0` requires `compileSdk 37` and AGP `9.1+`. CashFlow now uses AGP `9.1.1`, Gradle `9.3.1`, Kotlin/KSP `2.2.21`, Hilt `2.57.2`, with temporary `android.builtInKotlin=false` + `android.newDsl=false` so existing module scripts keep working. `targetSdk` remains `35`. Robolectric unit tests pin `sdk=35` via `robolectric.properties`.

---

## Phase Overview

| Phase | Title | Status | Branch / Ref | Test Summary |
| --- | --- | --- | --- | --- |
| **Phase 0** | Architecture, Security & Threat Model Specification | Approved | — | Architecture, threat model, database schema, and security design signed off |
| **Phase 1** | Multi-Module Project Foundation & Security Scaffolding | Completed & Tested | `feat/phase-1-foundation` (`6e4cbf7`, merged into `dev`) | 16/16 baseline tests passing (`assembleDebug`, `testDebugUnitTest`, `:core:test`) |
| **Phase 2** | Cryptographic Vault, Authentication, Hardening & MASVS Controls | Completed & Tested | `dev` (`641bfdb`) | 37/37 unit & Robolectric tests passing (`assembleDebug`, `testDebugUnitTest`, `:core:test`) |
| **Phase 3** | Database Schema v2, Financial Data Model, Repositories & Seeding | Completed & Tested | `dev` (`56d1727`) | 46/46 unit & Robolectric tests passing (`assembleDebug`, `testDebugUnitTest`, `:core:test`) |
| **Phase 4** | SMS Monitoring, Parsing Engine & Read-Only Historical Import | Completed & Tested | `dev` (`4707d41`) | 53/53 unit & Robolectric tests passing (`assembleDebug`, `testDebugUnitTest`, `:core:test`) |
| **Phase 5** | Transaction Classification, 3-Layer Dedup & Local Merchant Intelligence | Completed & Tested | `dev` (`422ea49`) | 61/61 unit & Robolectric tests passing (`assembleDebug`, `testDebugUnitTest`, `:core:test`) |
| **Phase 6** | Smart Transaction Assistant (Actionable Notifications & Clarification Sheet) | Completed & Tested | `dev` (`a63b933`) | 67/67 unit & Robolectric tests passing (`assembleDebug`, `testDebugUnitTest`, `:core:test`) |
| **Phase 7** | Transaction Management, Categories & Merchants | Completed & Tested | `dev` (`d1888aa`) | 71/71 unit & Robolectric tests passing (`assembleDebug`, `testDebugUnitTest`, `:core:test`) |
| **Phase 8** | Subscription and Recurring Payment Intelligence | Completed & Tested | `dev` (`57ed275`) | 77/77 unit & Robolectric tests passing (`assembleDebug`, `testDebugUnitTest`, `:core:test`) |
| **Phase 9** | Account Management | Completed & Tested | `dev` (`613c8b6`) | 81/81 unit & Robolectric tests passing (`assembleDebug`, `testDebugUnitTest`, `:core:test`) |
| **Phase 10** | Financial Dashboard and Insights | Completed & Tested | `dev` (`2cfddba`) | 84/84 unit & Robolectric tests passing (`assembleDebug`, `testDebugUnitTest`, `:core:test`) |
| **Phase 11** | Budgets and Financial Goals | Completed & Tested | `dev` (`6a7dd0b`) | 88/88 unit & Robolectric tests passing (`assembleDebug`, `testDebugUnitTest`, `:core:test`) |
| **Phase 12** | Encrypted Backup, Restore, and Export | Completed & Tested | `dev` (`9a26b11`) | 94/94 unit & Robolectric tests passing (`assembleDebug`, `testDebugUnitTest`, `:core:test`) |
| **Phase 13** | Settings, Security/Privacy Screens & Complete 25-Screen Parity | Completed & Tested | `dev` (`81da816`) | 97/97 unit & Robolectric tests passing (`assembleDebug`, `testDebugUnitTest`, `:core:test`) |
| **Phase 14** | Notifications and Battery-Optimized Background Processing | Completed & Tested | `dev` (`90ffbef`) | 103/103 unit & Robolectric tests passing (`assembleDebug`, `testDebugUnitTest`, `:core:test`) |
| **Phase 15** | Comprehensive Testing and Quality Assurance | Completed & Tested | `dev` (`4800988`) | 111/111 unit & Robolectric tests passing (`assembleDebug`, `testDebugUnitTest`, `:core:test --rerun-tasks`) |
| **Phase 16** | Full End-to-End Integration, Polishing & Release Verification | Completed & Tested | `dev` (`4283828`) | 111/111 unit & Robolectric tests passing; 0 warnings (`assembleDebug`, `testDebugUnitTest`, `:core:test`) |
| **Phase 17** | Security Audit & OWASP MASVS Hardening | Completed & Tested | `dev` (`68f8758`) | 120/120 unit & Robolectric tests passing across 38 suites (`assembleDebug`, `testDebugUnitTest`, `:core:test --rerun-tasks`) |
| **Phase 18** | Financial Accuracy & Data Integrity | Completed & Tested | `dev` (`e1f6bd0`) | 127/127 unit & Robolectric tests passing across 40 suites (`assembleDebug`, `testDebugUnitTest`, `:core:test --rerun-tasks`) |
| **Phase 19** | Performance & Reliability | Completed & Tested | `dev` (`54f4cba`) | 133/133 unit & Robolectric tests passing across 42 suites (`assembleDebug`, `testDebugUnitTest`, `:core:test --rerun-tasks`) |
| **Phase 20** | UI/UX Polish | Completed & Tested | `dev` (`f304bbf`) | 138/138 unit & Robolectric tests passing across 44 suites (`assembleDebug`, `testDebugUnitTest`, `:core:test --rerun-tasks`) |
| **Phase 21** | Offline Verification & Backup Resilience | Completed & Tested | `dev` (`d6d764e`) | 144/144 unit & Robolectric tests passing across 45 suites (`assembleDebug`, `testDebugUnitTest`, `:core:test --rerun-tasks`) |
| **Phase 22** | Final Testing, Release Build & GitHub Release Workflow | Completed & Verified (Headless/CI) | `dev` (`a9c015b`) | 144/144 tests passing (45 suites); R8 signed release APK/AAB verified via `apksigner` v2/v3 & `aapt2` |
| **Phase 23** | Final Review | Completed | `dev` (`b446902`) | Final audit complete; release-candidate ready for physical-device QA & permanent signing secret setup |
| **Post-RC Update 1** | Android 13+ SMS Permission Onboarding & Restricted Settings Flow (Superseded) | Superseded | `dev` | 153/153 tests passing across 47 suites (superseded by zero-SMS `NotificationListenerService` migration) |
| **Post-RC Update 2** | Zero-SMS Privacy-First `NotificationListenerService` Migration | Completed & Tested | `dev` | 157/157 tests passing across 47 suites; R8 APK verified zero `RECEIVE_SMS`/`READ_SMS`/`INTERNET` via `aapt2` |
| **Post-RC Update 3** | Real-Device UI/UX Polish, Budget & Goal CRUD, Card Cleanup & INR Formatting | Completed & Tested | `dev` | 159/159 tests passing across 47 suites; 0 Kotlin warnings (`assembleDebug`, `testDebugUnitTest`, `:core:test --rerun-tasks`) |
| **Post-RC Update 4** | On-Demand Historical SMS Inbox Import (`READ_SMS`) Alongside Live Notification Access | Completed & Tested | `dev` | 172/172 tests passing across 50 suites; 0 Kotlin warnings (`:app:processReleaseMainManifest`, `assembleDebug`, `testDebugUnitTest`, `:core:test --rerun-tasks`) |
| **Overhaul Phase 1** | Schema v3, Non-Destructive `MIGRATION_2_3`, Domain Extensions & v2/v3 `.cfbk` Backup Compatibility | Completed & Tested | `dev` (`63480dd`) | 178/178 tests passing across 51 suites; 0 Kotlin warnings (`:app:processReleaseMainManifest`, `assembleDebug`, `testDebugUnitTest`, `:core:test --rerun-tasks`) |
| **Overhaul Phase 2** | Unified Indian Financial Classifier & Extraction Engine | Completed & Tested | `dev` (`b5f69f2`) | 191/191 tests passing across 52 suites; 0 Kotlin warnings (`:app:processReleaseMainManifest`, `assembleDebug`, `testDebugUnitTest`, `:core:test --rerun-tasks`) |
| **Overhaul Phase 3** | Ledger Accounting Accuracy, Credit Card & Loan Modeling, Transfers & Cross-Channel Dedup | Completed & Tested | `dev` (`081dc2b`) | 197/197 tests passing across 54 suites; 0 Kotlin warnings (`:app:processReleaseMainManifest`, `assembleDebug`, `testDebugUnitTest`, `:core:test --rerun-tasks`) |
| **Overhaul Phase 4** | Account Identity Resolution, Pending Ownership Confirmation & Atomic Account Merge | Completed & Tested | `dev` (`5e2d34a`) | 211/211 tests passing across 56 suites; 0 Kotlin warnings (`:app:processReleaseMainManifest`, `assembleDebug`, `testDebugUnitTest`, `:core:test --rerun-tasks`) |
| **Live Capture Hotfix** | Real-Device Notification Listener, DropBox Drain Stability, Default SMS Resolution & Incoming P2P/SBI Parsing | Completed & Tested | `dev` (`5f07a18`) | 213/213 tests passing across 56 suites; 0 Kotlin warnings (`:app:processReleaseMainManifest`, `assembleDebug`, `testDebugUnitTest`, `:core:test`) |
| **Overhaul Phase 5** | Optional Local Contact Matching, Counterparty Display & UPI Narration / User Notes | Completed & Tested | `dev` (`1a48fba`) | 220/220 tests passing across 58 suites; 0 Kotlin warnings (`:app:processReleaseMainManifest`, `assembleDebug`, `testDebugUnitTest`, `:core:test`) |
| **Overhaul Phase 6** | Dashboard & Insights Portfolio Net Worth, Liabilities, Pending Confirmations & Counterparty UX | Completed & Tested | `dev` (`f32a1be`) | 223/223 tests passing across 58 suites; 0 Kotlin warnings (`:app:processReleaseMainManifest`, `assembleDebug`, `testDebugUnitTest`, `:core:test`) |
| **Overhaul Phase 7** | Selective Atomic SMS-Imported Data Purge & End-to-End Release Verification | Completed & Tested | `dev` | 225/225 tests passing across 59 suites; 0 Kotlin warnings (`:app:processReleaseMainManifest`, `assembleDebug`, `testDebugUnitTest`, `:core:test --rerun-tasks`) |
| **Stabilization A** | Meal/Benefit Cards, Financial Obligations Schema v4, SMS Purge Preview Counts, Date Picker Limits | Completed & Tested | `naveen/stabilization-rc6-427e` (`aead7ab`) | Schema v4 + `MIGRATION_3_4`; `MEAL_BENEFIT` / `EMPLOYER_BENEFIT`; purge preview before delete |
| **Stabilization B** | Accounts Grouping, Compact Filters, Login Branding, Screen Capture Toggle, Obligations UI | Completed & Tested | `naveen/stabilization-rc6-427e` (`c152386`) | Grouped Accounts; selection components; Welcome Back branding; opt-in screen capture (default off) |
| **Stabilization C** | Interactive Insights, Merchant/Contact Spend, Local PDF & Excel Export | Completed & Tested | `naveen/stabilization-rc6-427e` (`417adc6`) | Selectable charts; PDF (`PdfDocument`) + OOXML XLSX; re-auth gated SAF exports |
| **Stabilization RC6** | Full verification + `v1.0.0-rc6` release packaging | Completed & Tested | `naveen/stabilization-rc6-427e` | 228/228 tests passing across 59 suites; 0 failures (`assembleDebug`, `testDebugUnitTest`, `:core:test --rerun-tasks`) |
| **Hotfix RC8** | Meal/prepaid SMS parser priority fix, Insights fixture API sync, `v1.0.0-rc8` release | Completed & Tested | `dev` | `:core:test` 95/95; Insights unit-test compile fixed (`Budget.name`/`limitAmountMinor`, `CREDIT_CARD_PAYMENT`) |
| **Account & Investment Management** | Schema v5 account groups, holdings, SIP schedules, F&O, valuation provenance, custom types, portfolio overview | Completed & Tested | `dev` | 232/232 tests across 60 suites; 0 failures (`assembleDebug`, `testDebugUnitTest`, `:core:test`); `v1.0.0-rc9` |
| **M3 Expressive Phase 0** | Correct false “Expressive” naming in README/theme/comments; document M3 + brand motion vs library Expressive | Completed & Tested | `dev` | Docs/comments only; suite green (`assembleDebug`, `testDebugUnitTest`, `:core:test`) |
| **M3 Expressive Phase 1** | material3 `1.5.0` + BOM `2026.08.00`; AGP 9.1.1 / Gradle 9.3.1 / Kotlin 2.2.21 / compileSdk 37 | Completed & Tested | `dev` | Suite green; Expressive APIs on classpath, theme not swapped yet |
| **M3 Expressive Phase 2** | `MaterialExpressiveTheme` + `MotionScheme.expressive()` inside `CashFlowTheme` (brand tokens kept) | Completed & Tested | `dev` | Theme + motion wired; lookalike wrappers still in use |
| **M3 Expressive Phase 3** | Library ContainedLoadingIndicator; calm theme-motion press on buttons/cards; keep hero/OTP/logo | Completed & Tested | `dev` | ContainedLoadingIndicator still ExperimentalMaterial3ExpressiveApi opt-in |
| **M3 Expressive Phase 4** | Keep NavigationBar; theme-motion nav icons; rememberBottomSheetState; keep SegmentedButton | Completed & Tested | `dev` | ShortNavigationBar skipped (5-tab IA) |
| **M3 Expressive Phase 5** | Contrast regression + honest DEVELOPMENT_STATUS checklist + `v1.0.0-rc10` | Completed & Tested | `dev` | See honesty checklist above; 233 tests |
| **Home Dashboard Redesign** | Calmer Home UX: financial period engine (salary / calendar / custom), savings-safe badges, tonal surfaces, progressive disclosure | Completed & Tested | `naveen/home-dashboard-redesign-e03e` | `:core` period resolver tests + `:feature-dashboard` ViewModel tests green; `assembleDebug` green → `v1.0.0-rc11` |
| **Home/UI Polish rc12** | Period config moved to Settings; dashboard display-only; single-line amount/chip/date fixes; working-day/holiday rules; category legend readability | Completed & Tested | `naveen/dashboard-ui-polish-e03e` | Period + dashboard tests + `assembleDebug` green → `v1.0.0-rc12` |
| **Complete UI/UX Phase 1** | Shared design-system / core-ui primitives: card variants, list/settings rows, single-line chips, tnum on title/label amount paths, denser spacing tokens | Completed & Merged | `naveen/ui-ux-phase1-design-system-b4ad` → `dev` (#5) | 242/242 tests across 61 suites |
| **Complete UI/UX Phases 2–7** | Home period selector + Net Savings; Transactions filter sheet; Insights shared period engine; Subscriptions/Settings polish; cross-screen consistency | Completed & Tested | `naveen/ui-ux-phases-2-7-b4ad` | 243/243 tests across 61 suites; 0 failures → `v1.0.0-rc13` |
| **Accounts / Login / Expense UX** | Four expandable Accounts groups; login biometric-first (no phone screen lock / no mPIN eye); Expense payment-source filtering + custom-type eligibility (schema v7) | Completed & Tested | `naveen/accounts-login-expense-ux-6bfc` → `dev` | 256/256 tests across 66 suites; 0 failures → `v1.0.0-rc15` |
| **Accounts layout + icons rc16** | Accounts overview cards (Net Worth / 4 assets / CC + Loans); mPIN attempt reset-on-success; bundled offline bank & UPI brand badges | Completed & Tested | `dev` | 259/259 tests across 67 suites; 0 failures → `v1.0.0-rc16` |
| **Review fixes (security/bugbot/code-review)** | Custom-type Net Worth grouping; holdings↔ledger fallback; SMS↔UPI confirmed-account preference; expense edit account clear; phone-lock Slot 3 teardown; fail-closed signing cert; budget period dedupe; release cert pin verify; biometric auto-offer; schema 5→7 test | Completed & Tested | `dev` | 267/267 unit tests; 0 failures |
| **Txn / Accounts nav & export (PR #8)** | Compact search + quick-filter chips; AccountCategoryDetail route; skeletons; Transactions SAF export (CSV/XLSX/PDF) | Completed & Merged | `naveen/txn-accounts-nav-ui-b4ad` → `dev` (#8) | Combined tip tagged `v1.0.0-rc17` (docs); signed release `v1.0.0-rc18` |
| **Combined signed RC18** | Review fixes + PR #8 nav/export; version bump; signed APK/AAB + SHA256SUMS | Completed & Released | `dev` @ `57c41cc` | [Release v1.0.0-rc18](https://github.com/mindteck-bel/CashFlow/releases/tag/v1.0.0-rc18); run [47258989292](https://github.com/mindteck-bel/CashFlow/actions/runs/47258989292) success |
| **Release cert parse fix** | `release.yml` APK verify: match `certificate SHA-256 digest` and take `$NF` (was printing `certificate`) | Completed | `dev` | `57c41cc`; retag `v1.0.0-rc18` (no prior GitHub Release) |
| **UI polish (post-rc18)** | Compact search alignment; denser pill chips; ephemeral status → M3 Snackbar; hide duplicate empty Add; skeletons match live layouts | Completed & Tested | `dev` | `assembleDebug` + touched-module unit tests green; no GitHub Release cut |

### Stabilization known limitations (honest)
- Compact searchable picker is available but not yet migrated on every selection surface (Transactions + Insights period done).
- Financial obligations UI lives under Subscriptions (no separate full-screen hub yet).
- PDF/Excel filter APIs support date/account/category; Backup UI still uses simplified export entry points.
- Login branding uses Lock icon + text (feature module cannot reference `:app` mipmap directly).
- Meal/benefit allowance vs salary is ledger-correct via `EMPLOYER_BENEFIT`; prepaid/meal SMS brand detection now prefers `IN_MEAL_BENEFIT_V2` over credit-card/wallet forced account types.
- Home dashboard financial period defaults to **Salary cycle** (configurable in **Settings → Preferences → Financial Period**). Dashboard only displays the configured window with prev/next. Insights keeps its own Monthly/Quarterly/Yearly filters.

---

## UI polish (post-rc18 screenshots)

**Status:** Completed & Tested on `dev` (2026-12-04) — no GitHub Release (coordinator decides).

- **Transactions search:** `CashFlowCompactSearchField` (48.dp) with DecorationBox padding so “Search name or note” is vertically centered next to Filters.
- **Quick chips:** Shared `CashFlowFilterChip` is 32.dp pill (`CircleShape`) with `labelMedium`.
- **Ephemeral feedback:** `FeatureShellScreen` hosts M3 Snackbar via `ephemeralMessage` / `onEphemeralMessageShown`. Replaced inline secondaryContainer / status cards on Subscriptions, Accounts, Categories/Merchants, Budgets & Goals, Backup, Security, Privacy.
- **Empty category Add:** Account category detail (and Accounts overview empty) hide the bottom full-width Add when the empty state already shows “Add account”; bottom CTA returns when the list has accounts or the form is open (“Close”).
- **Skeletons:** Transactions (compact search + pill chips), Accounts overview (net-worth / assets / liabilities), category detail (icon+row cards + CTA) updated to match live layouts.
- **Verification:** `assembleDebug`; `:core:test`; `:core-ui`, `:feature-accounts`, `:feature-subscriptions`, `:feature-insights`, `:feature-settings` unit tests green.

## Combined signed `v1.0.0-rc18` — review fixes + txn/accounts nav UI

**Status:** On `dev` (2026-12-04) — review findings + [PR #8](https://github.com/mindteck-bel/CashFlow/pull/8) merged; **signed GitHub Release published.**

- **Release:** https://github.com/mindteck-bel/CashFlow/releases/tag/v1.0.0-rc18 (pre-release)
- **Workflow:** https://github.com/mindteck-bel/CashFlow/actions/runs/47258989292 (success)
- **Artifacts:** `CashFlow-v1.0.0-rc18-release.apk`, `CashFlow-v1.0.0-rc18-release.aab`, `SHA256SUMS.txt`
- Combine tip (before version bump): `7561f09` (`v1.0.0-rc17` docs/tag; no published release required).
- Review-fix commit: `ebbd785`
- PR #8 merge commit: `c2f8832`
- Version bump: `c4c3de3`; cert-parse fix + tag tip: `57c41cc`

### Review-finding fixes
Addressed every finding from `/review-security`, `/review-bugbot`, and `/code-review` of `dev` vs `main`:

- **High — Custom accounts:** `AccountClassification` + portfolio/list/category detail grouping honor custom-type `accountGroup` / `assetLiabilityKind`.
- **Medium — Holdings ledger:** Empty/zero holdings no longer wipe investment account ledger balances.
- **Medium — Dedup accounts:** Prefer staging→confirmed, then bank/cash over wallet on confirmed↔confirmed SMS/UPI merges.
- **Medium — Expense edit:** Clear ineligible payment-source account ids on edit.
- **Medium — Phone lock Slot 3:** Enrollment removed; leftover slots auto-disable on Settings load / after unlock.
- **Medium — Signing fail-closed:** Non-empty expected cert mismatch/unavailable aborts before workers.
- **Medium — Budget dedupe:** Uses evaluated `periodLabel`.
- **Medium — Release workflow:** Pinned cert must match keystore; APK cert verified against expected SHA-256.
- **Low — Biometric auto-offer:** Consumed only after successful cipher prep + prompt launch.
- **Low — Schema 5→7:** Chained Room migration test for `source_app_code` + `is_payment_source_eligible`.

### Transactions, Accounts navigation & export (PR #8)
- Search height aligned with Filters; horizontal quick chips (All / Expenses / Income / Transfers / EMI / Credit Card / Needs Review).
- `CashFlowRoute.AccountCategoryDetail` so Back returns to Accounts; create-from-category with type locked.
- Skeletons for transactions, accounts overview, and category detail.
- Transactions SAF export (all/filtered, date range, CSV / XLSX / PDF) via `TransactionExportUseCase`.

### Known limitations
- Export from Transactions does not re-auth gate (vault already unlocked); Backup hub export still requires step-up re-auth.
- PDF export is a summary-style report (same builder as Backup), not a dense multi-page ledger dump.
- Physical-device Back/gesture QA still recommended for every account category.

## Accounts layout, mPIN reset & bank/UPI icons (`v1.0.0-rc16`)

**Status:** Completed & Tested on `dev`

- **Accounts overview:** Full-width Net Worth card (net worth + Total Assets/Liabilities + proportional % bar). No bank-reported balances, transfers, card bills, or available credit on this card. Four compact 2-column asset cards (Bank & Cash, Meal & Benefit, Investments, Retirement) navigate to detail lists. Separate Credit Cards and Loans cards (outstanding coral; available credit teal; utilisation bar; loan principal separate).
- **Colour / calc:** Reuses `PortfolioOverviewCalculator` (extended with CC vs loan split, limits, counts). Available credit is not an asset. Missing investment valuation → "—" / "No valuation yet". Net worth = eligible assets − liabilities without double-counting meal/retirement/investments.
- **Detail lists:** Keep name/type/masked #, balances, bank-reported + last updated, Matches Bank/Difference/Not Synced, edit/archive/details, prominent Add account.
- **mPIN attempts:** Counter exists for exponential lockout ("Incorrect PIN (attempt N)"). Resets to 0 after successful mPIN or biometric unlock; lock-screen reopen refreshes status so stale attempt text cannot linger. Lockout policy unchanged.
- **Bank & UPI icons:** Bundled monochrome/geometric badge vectors in `:core-ui` (`ic_brand_*`). Mapping via `InstitutionBrandCatalog` (institution name, SMS sender codes, UPI `sourceAppCode`, package names). Letter-badge fallback for unknowns. Offline-only — no CDN, no INTERNET.
  - **Icon sources:** CashFlow-original rounded badges and geometric UPI marks (not redistributed trademark logo packs / not Clearbit). Brand accent colours are approximate for recognition only. Documented here for redistribution honesty.
- **Verification:** `assembleDebug testDebugUnitTest :core:test` — 259/259 across 67 suites.

## Accounts / Login / Expense UX (`v1.0.0-rc15`)

**Status:** Completed & Tested on `naveen/accounts-login-expense-ux-6bfc` → `dev`

- **Accounts:** Exactly four expandable groups (Bank & Cash, Meal & Benefit, Credit Cards & Loans, Retirement & Investments). Net worth overview + separate available credit card. Meal balances stay out of Bank & cash aggregates.
- **Login:** Removed phone screen-lock unlock and mPIN visibility toggle. Forgot mPIN? under PIN boxes; OR divider + prominent biometric; auto-offer once without reopening after cancel.
- **Expense selection:** Payment-capable sources only (type/capability metadata). Custom types need explicit `isPaymentSourceEligible` (Room schema v7 / backup support through v7).
- **Verification:** `assembleDebug testDebugUnitTest :core:test` — 256/256 across 66 suites.

## Complete UI/UX Phases 2–7 (`v1.0.0-rc13`)

**Status:** Completed & Tested on `naveen/ui-ux-phases-2-7-b4ad`

- **Phase 2 Home:** Single-row `CashFlowPeriodSelector` (`[Kind ▼] [‹] [range] [›]`); Net Savings hero without duplicate Balance row; MoneyText / single-line / compact badges across net worth, bills, recent.
- **Phase 3 Transactions:** Filters move to `ModalBottomSheet`; searchable account/category pickers; dense list rows with `MoneyText` + shared status badges.
- **Phase 4 Insights:** Shares Home financial period prefs via `FinancialPeriodResolver` + `resolvedPeriod`; extreme `%` takeaways capped (`formatInsightPercent`); callout titles single-line.
- **Phase 5 Subscriptions:** Dense list rows, MoneyText portfolio/obligation/candidate amounts, scroll chip group for obligation kinds.
- **Phase 6 Settings:** Borderless settings rows (`CashFlowSettingsRow`), theme `CashFlowChipGroup(Flow)`, dynamic-color switch row; Insights period copy updated.
- **Phase 7:** Full `assembleDebug` + unit suite green (243 tests).

## Complete UI/UX Phase 1 — Shared Design System (2026-12-03)

**Status:** Completed & Merged via #5 into `dev`

- **Typography / amounts:** `titleMedium`, `titleSmall`, and `labelLarge` bake in tabular numerals; `CashFlowAmountStyles` + `CashFlowAmountText`; `MoneyText` ellipsis / end-align / string overload.
- **Surfaces / chips / list primitives:** `CashFlowSurfaceVariant`, `CashFlowListSurface`, `CashFlowFilterChip`, `CashFlowChipGroup`, `CashFlowListRow`, `CashFlowSettingsRow`, denser spacing tokens.

## Home/UI Polish (`v1.0.0-rc12`)

**Status:** Completed & Tested on `naveen/dashboard-ui-polish-e03e`

- **Financial Period settings screen:** Salary cycle / Calendar month / Custom range; salary start day; snap-to-last-working-day; excluded weekdays; optional holidays. All persisted locally via `AppPreferencesStore`.
- **Dashboard display-only period row:** Compact readable date range + day count; no bottom-sheet editing on Home.
- **Wrapping fixes:** `MoneyText`, status badges, buttons, segmented labels, and category legend use single-line / non-wrapping financial text; savings Balance moved to a full-width row so large amounts do not wrap mid-digit.
- **Highlights:** At most 2, skipping incomplete/top-category/upcoming/subscription duplicates already shown elsewhere.

---

## Home Dashboard Redesign (`v1.0.0-rc11`)

**Status:** Completed & Tested on `naveen/home-dashboard-redesign-e03e`

- **Financial period engine (`FinancialPeriodResolver` + prefs):** Salary cycle, calendar month, and custom range with prev/next offset; persisted via `AppPreferencesStore.financialPeriod` (Settings + Home sheet).
- **Savings overview:** Primary hero focus; shows deficit amount instead of misleading savings % when income is zero/very low.
- **Net worth / spending / highlights / bills / recent / quick actions:** Tonal surfaces instead of nested bordered cards; top categories with “view all”; ≤3 curated highlights (skips incomplete-data noise); overdue/today bill states; transfer/CC legs labeled neutrally and paired credit legs de-duplicated; compact quick actions.
- **Accounting:** Reuses `FinancialInsightsEngine` with explicit `resolvedPeriod` windows; transfers and CC settlements still excluded from income/expense totals.

---

## Phase 0 — Architecture, Security & Design Approval

**Status:** Approved

- Clean-architecture multi-module layout (`:app`, `:core`, `:core-database`, `:core-security`, `:core-design-system`, `:core-ui`, and 9 feature modules) approved.
- Strict offline-first security posture approved (zero `INTERNET` permission, SQLCipher AES-256 encrypted persistence, 4-slot DEK key hierarchy, OWASP MASVS alignment).

---

## Phase 1 — Multi-Module Project Foundation & Security Scaffolding

**Status:** Completed & Tested (`feat/phase-1-foundation` @ `6e4cbf7`, base of `dev`)

### Implemented & Verified
- **Gradle & Module Setup (15 modules):** Gradle Wrapper (`8.11.1`), Kotlin 2.1.x, AGP 8.7.x, Hilt DI, KSP, Jetpack Compose BOM, Material 3, Room + SQLCipher (`net.zetetic:sqlcipher-android`), Argon2id (`com.lambdapioneer.argon2kt`), AndroidX Biometric.
- **`:core` Domain Primitives:** `Money` (exact minor-unit arithmetic with currency validation), `AppResult` / `AppError`, `SafeLogger` (PII/secret redaction + release no-op), `WallClock` / `MonotonicClock`, and pure-domain `VaultContracts`.
- **`:core-database` Schema Foundation:** `CashFlowDatabase` (Room schema v1), core entities (`AccountEntity`, `TransactionEntity`, `CategoryEntity`, `SubscriptionEntity`, `SmsInboxEntity`, `ClarificationTaskEntity`, `SecurityEventEntity`), `FoundationDaos`, `SqlCipherDatabaseFactory` (`PRAGMA` hardening callbacks, `cipher_memory_security`, `secure_delete`), and `DatabaseModule`.
- **`:core-security` Baseline Scaffolding:** `Argon2idPasswordKdf`, `ClearableSecret` (auto-zeroing byte container), `VaultSessionManagerImpl`, `SecurityHardening`, and Hilt `SecurityModule`.
- **`:core-design-system` & `:core-ui`:** Material 3 theme, typography, color tokens, and reusable UI scaffolds.
- **`:app` & Manifest Security Controls:** `AndroidManifest.xml` with zero `INTERNET` permission, `allowBackup="false"`, `fullBackupContent` / `dataExtractionRules` denying all backup domains, `usesCleartextTraffic="false"`, and `ManifestSecurityVerificationTest`.

---

## Phase 2 — Cryptographic Vault, Authentication, Hardening & MASVS Controls

**Status:** Completed & Tested on `dev`

### Implemented & Verified by Passing Automated Tests
- **PIN Policy & Hash-Chained Audit Primitives (`:core`):**
  - `PinPolicy`: enforces minimum 8 characters (up to 64-char passphrases), rejects blank values, all-identical characters, and ascending/descending numeric sequences.
  - `SecurityAuditHashChain`: deterministic SHA-256 hash chain (`GENESIS` -> sequential rows) with `verify()` detecting payload tampering, deletion, and sequence reordering.
  - Verified by `PinPolicyAndAuditChainTest` (2 tests).

- **Cryptographic Primitives (`:core-security`):**
  - `AesGcmCipher`: JCA `AES/GCM/NoPadding` with 256-bit keys, random 96-bit IVs, 128-bit tags, and mandatory AAD.
  - `HkdfSha256`: RFC 5869 extract/expand with explicit intermediate byte zeroing.
  - `RecoveryKeyCodec`: 256-bit random Recovery Key encoded in Crockford Base32 (52 data chars + 4 SHA-256 checksum chars formatted as 8 groups of 7), normalizing ambiguous characters (`0/O`, `1/I/L`), plus verification quiz group selection.
  - `BackupKeyDerivation`: domain-separated per-backup random 256-bit `BACKUP_DEK` (never shares `DB_DEK`), Argon2id + HKDF password wrap, optional Recovery Key wrap, and header AAD binding.
  - `IntakeDropBox` & `IntakeDropBoxQueue`: EC P-256 (`secp256r1`) ephemeral ECDH + HKDF-SHA256 + AES-256-GCM asymmetric sealed drop-box allowing background sealing while locked and unsealing only when unlocked, with atomic file enqueueing and zero-overwrite secure deletion on drain.
  - Verified by `CryptoPrimitivesSecurityTest` (5 tests) and `Argon2idPasswordKdfTest` (2 tests).

- **4-Slot Key Hierarchy, Lockout & Vault Lifecycle (`:core-security`):**
  - `KeystoreProvider` / `AndroidKeystoreKeyManager` (StrongBox with TEE fallback for `KS_PIN_GATE`, `BIOMETRIC_STRONG` `KS_BIO_KEK` with `setInvalidatedByBiometricEnrollment(true)`, opt-in `KS_DEVCRED_KEK`, `KS_STATE_MAC` HMAC-SHA256) and `InMemoryKeystoreProvider` for deterministic unit tests.
  - `VaultHeaderStore`: atomic temp-file + `fsync` + rename persistence of `vault_header.bin` and `rekey_journal.bin` under `noBackupFilesDir`.
  - `BruteForceLockoutPolicy`: persisted exponential backoff (attempts 1-4: 0s; 5: 30s; 6: 2m; 7: 5m; 8: 15m; 9+: 30m), monotonic + wall-clock rollback guard, and `KS_STATE_MAC` HMAC tamper detection (30-minute protective lockout on disk tampering).
  - `VaultManager`:
    - Slot 1: PIN -> Argon2id -> HKDF -> AES-256-GCM inner wrap + StrongBox/TEE `KS_PIN_GATE` outer wrap.
    - Slot 2: `BIOMETRIC_STRONG` `CryptoObject` cipher enrollment/unlock + graceful recovery from `KeyPermanentlyInvalidatedException`.
    - Slot 3: Opt-in Device Credential slot (disabled by default; full cleanup on disable).
    - Slot 4: Hardware-independent 256-bit Recovery Key supporting PIN reset without data loss even after complete Keystore wipe.
    - PIN change, rollback-safe full `DB_DEK` rotation invoking `DatabaseRekeyHook`, and locked-state Intake Drop-Box sealing/draining.
  - `VaultSessionManagerImpl`: monotonic inactivity timeout, re-authentication freshness tracking, key replacement, and memory zeroing via `ClearableSecret`.
  - Verified by `VaultManagerMasvsSecurityTest` (6 tests) and `VaultSessionManagerTest` (2 tests).

- **Platform Hardening Controls (`:core-security`):**
  - `ClipboardSecurityGuard`: marks copied secrets with `ClipDescription.EXTRA_IS_SENSITIVE` (API 33+) and schedules 60-second auto-clear.
  - `NotificationPrivacyHelper`: enforces `VISIBILITY_PRIVATE` with redacted `publicVersion` (or `VISIBILITY_SECRET`) and `FLAG_IMMUTABLE` pending intents.
  - `EnvironmentIntegrityChecker`: advisory root/Magisk/test-keys/debugger detection (never silently bricks user data).
  - `SignatureIntegrityChecker`: `GET_SIGNING_CERTIFICATES` SHA-256 verification.
  - `IntentSecurityValidator`: allowlists `cashflow://` deep links and rejects unknown schemes, path traversal, and injection payloads.
  - Verified by `HardeningMasvsTest` (4 tests).

- **Database Audit Trail & Vault Locking Integration (`:core-database`):**
  - `SecurityEventAuditStore`: implements `SecurityEventSink`, refuses writes while vault is locked, persists hash-chained `SecurityEventEntity` rows in Room transactions when unlocked, and verifies chain integrity against raw SQL tampering.
  - `VaultDatabaseManager` & `SqlCipherDatabaseFactory`: enforces locked-vault refusal, closes SQLCipher DB immediately on lock, and implements `DatabaseRekeyHook` (`PRAGMA rekey`) for atomic `DB_DEK` rotation.
  - Verified by `SecurityEventAuditPersistenceTest` (1 test) and `CashFlowDatabaseTest` (3 tests).

- **Authentication UI, Onboarding & App Shell Integration (`:feature-authentication`, `:app`):**
  - `BiometricAuthHelper`: `BiometricPrompt` + `CryptoObject` cipher binding for `BIOMETRIC_STRONG` and opt-in Device Credential.
  - `OnboardingViewModel`, `VaultLockViewModel`, `ReauthViewModel`, `OnboardingScreens` (Welcome, Security Setup, PIN/Passphrase Creation, Biometrics/Device Credential Config, Recovery Key Display + Quiz + Acknowledgment, Environment Warning Banner), `VaultLockScreen`, `ReauthenticationDialog`, and `OnboardingFlowHost`.
  - `CashFlowApplication`: syncs vault initialization status, attaches `SecurityEventSink`, closes DB on lock and flushes buffered security audit events on unlock, and runs advisory environment/signature checks.
  - `MainActivity`: extends `FragmentActivity`, enforces `FLAG_SECURE` and `setRecentsScreenshotEnabled(false)` (API 33+), validates incoming intents via `IntentSecurityValidator`, and renders `PrivacyCurtainOverlay` on `onPause` / loss of window focus.
  - `CashFlowAppNavHost`: routes root state machine (`Uninitialized` -> Onboarding, `Locked` -> Vault Lock, `ReauthRequired` -> Re-auth Dialog, `Unlocked` -> App Content) with `PrivacyCurtainOverlay`.
  - Compiled cleanly into debug APK (`:app:assembleDebug`) and manifest/activity controls verified by `ManifestSecurityVerificationTest` (3 tests).

---

## Phase 3 — Database Schema v2, Financial Data Model, Repositories & Seeding

**Status:** Completed & Tested on `dev`

### Implemented & Verified by Passing Automated Tests
- **`:core` Domain Models, Enums, Repository Contracts & Financial Calculators:**
  - `FinancialEnums`: 26 domain enums covering accounts, categories, merchant aliases/rules, SMS retention/classification/processing, transactions, verification/confidence, clarifications, subscriptions, recurring patterns, budgets, goals, balance snapshots, and backups.
  - `FinancialModels`: Immutable domain models (`UserSecurityProfile`, `Account`, `TransactionCategory`, `Merchant`, `MerchantAlias`, `MerchantRule`, `SmsMessageRecord`, `SmsProcessingHistoryRecord`, `FinancialTransaction`, `PendingClarification`, `Subscription`, `RecurringPaymentPattern`, `Budget`, `FinancialGoal`, `BalanceSnapshot`, `BackupMetadataRecord`, `TransactionQueryFilter`) enforcing minor-unit `Long` amounts (zero `Double`/`Float` money fields), anti-double-count linkage fields (`counterpartyAccountId`, `linkedTransactionId`, `isExcludedFromTotals`), and minimal redacted SMS retention (`maskedAccountSuffix <= 4`, `redactedSnippet <= 160`, no raw full SMS body column).
  - `FinancialRepositories`: 11 reactive/suspend repository contracts (`UserSecurityRepository`, `AccountRepository`, `CategoryRepository`, `MerchantRepository`, `SmsAuditRepository`, `TransactionRepository`, `ClarificationRepository`, `SubscriptionRepository`, `BudgetGoalRepository`, `BalanceSnapshotRepository`, `BackupMetadataRepository`).
  - `FinancialSummaryCalculator`: exact `Long` minor-unit (`Math.addExact`/`Math.subtractExact`) and `BigDecimal` (`HALF_EVEN`) aggregation handling credits, debits, refunds, reversals, EMI, investments, subscription monthly normalization, and budget utilization while preventing double counting for internal transfers, ignored transactions, and tracked credit card settlements.
  - `AccountBalanceReconciler`: strictly separates ledger-calculated balances (`openingBalance + credits - debits` across non-ignored account movements) from bank-reported balances (`BalanceSnapshot` / `lastReportedBalance`), computing exact discrepancies and `RECONCILED` / `DISCREPANCY_DETECTED` / `UNREPORTED` statuses.
  - Verified by `FinancialSummaryCalculatorTest` (3 tests) and `AccountBalanceReconcilerTest` (2 tests).

- **`:core-database` Schema v2, 17 Domain Entities, DAOs, Non-Destructive Migration, Repositories & Seeder:**
  - All 17 financial/security Room entities (`UserSecurityEntity`, `AccountEntity`, `TransactionEntity`, `TransactionCategoryEntity`, `MerchantEntity`, `MerchantAliasEntity`, `MerchantRuleEntity`, `SmsMessageEntity`, `SmsProcessingHistoryEntity`, `PendingClarificationEntity`, `SubscriptionEntity`, `RecurringPaymentPatternEntity`, `BudgetEntity`, `FinancialGoalEntity`, `BalanceSnapshotEntity`, `SecurityEventEntity`, `BackupMetadataEntity`) plus preserved v1 `VaultMetadataEntity`.
  - Complete Room TypeConverters (`DatabaseConverters`), DAOs (`SecurityAndBackupDaos`, `AccountDaos`, `CatalogDaos`, `SmsDaos`, `TransactionDaos`, `PlanningDaos`, preserved `FoundationDaos`), entity-to-domain mappers (`EntityMappers`), foreign keys (`RESTRICT`, `CASCADE`, `SET_NULL`), composite indexes, and unique constraints (including `COLLATE NOCASE` merchant uniqueness).
  - Exported Room schema `2.json` alongside preserved `1.json` under `core-database/schemas/com.cashflow.core.database.CashFlowDatabase/`.
  - Explicit non-destructive `DatabaseMigrations.MIGRATION_1_2` registered in `SqlCipherDatabaseFactory` (zero `fallbackToDestructiveMigration`), preserving existing `vault_metadata` and hash-chained `security_events` rows verbatim.
  - All 11 Room-backed repositories (`RoomFinancialRepositories`) bound in Hilt via `DatabaseRepositoryBindingsModule`, including parameterized dynamic `TransactionQueryFilter` queries, atomic bidirectional transfer linking (`linkTransactions`), and SMS snippet purge (`purgeRedactedSnippets`).
  - Idempotent `DatabaseSeeder` (wired on vault unlock in `CashFlowApplication`) seeding 22 default transaction categories, 28 common Indian merchants (Swiggy, Zomato, Blinkit, Zepto, BigBasket, Uber, Ola, Rapido, IRCTC, Amazon, Flipkart, Myntra, Netflix, Spotify, YouTube Premium, Amazon Prime, JioHotstar, Jio, Airtel, Vi, ACT Fibernet, BookMyShow, Apollo Pharmacy, PharmEasy, etc.), 4 payment aggregators flagged `isAggregator = true` (Razorpay, PayU, BillDesk, Cashfree), and 33 normalized aliases without overwriting user edits.
  - Verified by `DatabaseMigration1To2Test` (1 test using `MigrationTestHelper` against `1.json` -> `2.json` and `SecurityEventAuditStore.verifyIntegrity()`) and `FinancialDataModelAndRepositoryTest` (3 tests covering full CRUD, FK `RESTRICT`/`CASCADE`/`SET_NULL`, all unique constraints, query filtering, SMS snippet purge, and idempotent seeding).

---

## Phase 4 — SMS Monitoring, Parsing Engine & Read-Only Historical Import

**Status:** Completed & Tested on `dev`

### Implemented & Verified by Passing Automated Tests
- **Modular Deterministic SMS Parsing Engine (`:core`):**
  - `SmsSenderClassifier`: normalizes Indian TRAI DLT prefixes/suffixes (`VM-`, `AD-`, `JX-`, `CP-`, `-S`, `-T`, etc.) and identifies 25+ Indian banks, credit cards, UPI apps, and wallets (HDFC, ICICI, SBI, Axis, Kotak, IDFC First, Yes Bank, IndusInd, PNB, BoB, Canara, Federal, Amex, Paytm, PhonePe, Google Pay, CRED, Amazon Pay, etc.).
  - `SmsPreFilter`: stateless RAM filter rejecting OTPs (even OTPs mentioning amounts), promotional offers, failed/declined attempts (`FAILED_TXN`), and routing balance-only alerts (`BALANCE_ONLY`) without creating fake transactions.
  - `SmsMultiTransactionSplitter`: splits consolidated multi-transaction SMS alerts without splitting trailing `Avl Bal` clauses.
  - `SmsParserRuleRegistry` & `SmsAmountAndDateExtractor`: prioritized rule packs (`RefundAndReversal`, `EmiAndMandate`, `CreditCard`, `Upi`, `Wallet`, `BankAccount`, `GenericFallback`) extracting exact minor-unit `Long` amounts (INR/₹/Rs., USD/$, EUR/€ and Indian lakh/crore comma notation), multiple Indian date formats, masked account suffixes, merchant/recipient names, UPI VPAs, UTR/RRN refs, available balances, SHA-256 hashes, and `<= 160` char redacted snippets.
  - Verified by `SmsParsingEngineTest` (4 tests across Indian banks, UPI, cards, wallets, refunds, reversals, EMIs, CC settlements, OTP/promo/failed rejection, balance-only alerts, multi-txn splitting, and snippet redaction).

- **Event-Driven SMS Capture, Sealed Drop-Box Drain, Historical Import & UI (`:feature-sms`, `:app`):**
  - `SmsBroadcastReceiver` (guarded in `AndroidManifest.xml` by `android:permission="android.permission.BROADCAST_SMS"`): reassembles multipart PDUs, runs RAM `SmsPreFilter`, seals financial candidates into EC P-256 `IntakeDropBoxQueue` (plaintext SMS never touches WorkManager's unencrypted DB), and enqueues expedited `SmsIngestionWorker` when unlocked (zero persistent background services, zero wake locks).
  - `IntakeDropBoxDrainCoordinator` (wired on vault unlock in `CashFlowApplication`) & `DefaultSmsPipelineProcessor`: unseals drop-box files, enforces L1 SMS deduplication, updates `BalanceSnapshot`s, and persists minimal redacted audit records.
  - `HistoricalSmsImportWorker` (`WorkManager`): explicit, strictly read-only `Telephony.Sms.Inbox` query with progress/results, never modifying/deleting SMS, with graceful fallback when `READ_SMS` is denied or vault is locked.
  - `SmsProcessingHistoryScreen` & `SmsHistoryViewModel`: permission fallback banner, date-range selector for Historical Import with live progress/cancel, redacted audit log, and one-tap redacted snippet purge.
  - Verified by `SmsIngestionAndReceiverTest` (3 Robolectric tests) and `ManifestSecurityVerificationTest` (3 tests, including `BROADCAST_SMS` verification).

---

## Phase 5 — Transaction Classification, 3-Layer Deduplication & Local Merchant Intelligence

**Status:** Completed & Tested on `dev`

### Implemented & Verified by Passing Automated Tests
- **Deterministic Classification, 3-Layer Dedup & Transfer/Settlement Engines (`:core`):**
  - `MerchantNormalizer`: strips payment rail/gateway prefixes (`UPI/`, `IMPS/`, `NEFT/`, `POS `, `RAZORPAY*`, `PAYU*`, `BILLDESK*`, `CASHFREE*`), strips trailing city/terminal noise, extracts gateway sub-merchants, detects aggregator-only descriptors, and classifies personal P2P UPI VPAs.
  - `DeduplicationEngine` (3 layers): L1 SMS key (`(sender, bodySha256, minuteBucket)` + `androidSmsId`), L2 exact UTR/RRN + amount + direction within ±24h with cross-channel field enrichment merge (e.g. bank alert + UPI alert -> single enriched transaction), and L3 same-account + amount + direction within ±120s (suppresses compatible duplicates; flags divergent merchants with `ClarificationPromptReason.POSSIBLE_DUPLICATE`).
  - `TransferAndSettlementMatcher`: pairs opposite-direction transactions of equal amount across user accounts within ±15 min (or matching UTR) as `INTERNAL_TRANSFER` (`isExcludedFromTotals = true`, bidirectionally linked); detects `CREDIT_CARD_PAYMENT` bill settlements and excludes them from totals when `trackCardPurchasesIndividually = true`; links `REFUND`/`REVERSAL` credits to prior debits within 30 days and inherits original category.
  - `TransactionClassificationEngine`: resolves enabled user `MerchantRule`s by descending priority -> exact `MerchantAlias` (VPA then descriptor) -> seeded Indian merchant catalog; computes deterministic 0–100 confidence routing **HIGH (`80..100`)** -> `AUTO_CATEGORIZED`, **MEDIUM (`50..79`)** -> `PENDING_CLARIFICATION`, **LOW (`0..49`)** -> manual review queue.
  - `MerchantLearningEngine`: 100% local learning with strict anti-over-generalization guards (blocks broad rules for payment aggregators such as Razorpay/PayU/BillDesk/Cashfree unless scoped to a specific sub-merchant/VPA; keeps personal P2P VPAs unchecked by default) plus full rule edit, enable/disable toggle, and deletion CRUD.
  - Verified by `TransactionIntelligenceTest` (5 pure-JVM unit tests).

- **End-to-End 8-Stage SMS Intelligence Pipeline (`:feature-sms`, `:core-database`):**
  - Upgraded `DefaultSmsPipelineProcessor` to run the complete end-to-end flow: Parse -> L1/L2/L3 Dedup (with merge re-classification) -> Transfer/CC Settlement/Refund matching & bidirectional linking -> Classification -> Persist `FinancialTransaction` + `PendingClarification` + `BalanceSnapshot` + account calculated balance update + rule hit-count tracking + decoupled `ClarificationNotificationDispatcher` callback.
  - Added indexed DAO/repository query helpers (`AccountRepository.getAll`, `MerchantRepository.getAllMerchants/Aliases/Rules`, `TransactionRepository.getInTimeWindow`, `ClarificationRepository.getById/observeActionableQueue`).
  - Verified by `SmsEndToEndIntelligencePipelineTest` (3 Robolectric + seeded Room integration tests).

---

## Phase 6 — Smart Transaction Assistant (Actionable Notifications & Clarification Sheet)

**Status:** Completed & Tested on `dev`

### Implemented & Verified by Passing Automated Tests
- **Zero-Overlay Security Architecture (`:feature-clarification`, `:app`):**
  - Strictly ZERO `SYSTEM_ALERT_WINDOW` permission anywhere in manifest or code (`ManifestSecurityVerificationTest` enforces this on both merged manifest XML and runtime `PackageManager`).
  - Uses actionable heads-up notifications + in-app Material 3 Clarification Sheet exclusively.

- **Interaction Modes, Anti-Interruption Rate Limiting & Lock-Screen Privacy (`:feature-clarification`):**
  - `ClarificationInteractionMode` & `SharedPrefsClarificationSettingsStore`: supports `SMART_NOTIFICATION` (actionable heads-up alerts with quick actions), `NOTIFICATION_ONLY` (silent standard alert opening in-app sheet), and `SILENT_REVIEW` (badge/queue only, zero notifications).
  - `ClarificationRateLimiter`: monotonic-clock cooldown (default 30s) and burst cap (max 3 alerts per 10 minutes); throttled items remain safely queued in `PendingClarifications`.
  - `SmartClarificationNotifier` (bound to `ClarificationNotificationDispatcher` via Hilt for live SMS pipeline dispatch): enforces `VISIBILITY_SECRET` on all channels and notifications, checks `NotificationPrivacyHelper.isDeviceKeyguardLocked()`, redacts all amounts/bank names/masked accounts/merchants and omits quick action buttons while locked, and uses `FLAG_IMMUTABLE` on every `PendingIntent`.
  - `ClarificationActionReceiver` (`android:exported="false"` in `AndroidManifest.xml`, verified in `ManifestSecurityVerificationTest`): validates every intent via `ClarificationActionIntentValidator` (strict action allowlist, safe ID regex, safe category ID regex) and refuses DB mutation while the vault is locked.
  - `ClarificationResolutionUseCase`: resolves clarifications (`USER_VERIFIED`, `RESOLVED`), integrates `MerchantLearningEngine` (enforcing aggregator/P2P anti-over-generalization guards), supports `remindLater` (`SNOOZED`, stays visible in queue), `ignoreTransaction` (`IGNORED` + `isExcludedFromTotals = true`), and `preserveOnDismiss` (dismissed prompts stay `OPEN` in queue).
  - Upgraded Room DAO `upsert` methods (`TransactionDao`, `PendingClarificationDao`, `AccountDao`, `MerchantDao`, `MerchantAliasDao`, `MerchantRuleDao`) to true `@Upsert` (`INSERT` then `UPDATE`) so updating existing rows never triggers SQLite `ON DELETE CASCADE` on child `pending_clarifications`.

- **Material 3 UI & Deep-Link Routing (`:feature-clarification`, `:app`):**
  - `PendingClarificationsScreen` & `PendingClarificationsViewModel` (Screen 11): interaction mode selector, confidence badges (`Medium`/`Low`/`Snoozed`), exact minor-unit `Money.formatDisplay()` amounts, bank + `••••1234`, inline quick category chips, Remind Later, and Ignore actions.
  - `SmartClarificationSheetScreen` & `SmartClarificationSheetViewModel` (Screen 12): `NEW TRANSACTION` header, formatted amount, bank + `••••1234`, `"What was this payment for?"`, the 8 required quick category options (`Food & Dining`, `Shopping`, `Transportation`, `Bills & Utilities`, `Entertainment`, `Healthcare`, `Personal Transfer`, `Other`), `"Choose another category"` picker, Merchant/Recipient & Description editors, opt-in local learning switch with aggregator/P2P safety explanations, `"Remind me later"`, and `"Ignore transaction"`.
  - `MainActivity` & `CashFlowAppNavHost`: routes validated `cashflow://clarification/<id>` deep links directly to `SmartClarificationSheet` after `VaultSessionState.Unlocked`.
  - Verified by `SmartTransactionAssistantTest` (6 Robolectric + seeded Room tests) and `ManifestSecurityVerificationTest` (3 tests verifying zero `SYSTEM_ALERT_WINDOW`, `BROADCAST_SMS`, and non-exported `ClarificationActionReceiver`).

---

## Phase 7 — Transaction Management, Categories & Merchants

**Status:** Completed & Tested on `dev`

### Implemented & Verified by Passing Automated Tests
- **Decimal-Safe Transaction CRUD & Ledger Consistency (`:feature-transactions`, `:core-database`):**
  - `TransactionManagementUseCase`: decimal-safe `Money.parse` entry (zero `Double`/`Float`), manual creation (`MANUALLY_ENTERED`), editing (`USER_VERIFIED` + optional local merchant learning respecting aggregator/P2P guards + auto-resolving open clarifications), deletion (reversing balance delta & unlinking paired transfers/refunds), date-wise descending grouping (`groupByDate`), and possible duplicate flagging (`detectPossibleDuplicateIds` within ±120s).
  - `CategoryAndMerchantManagementUseCase` & `CategoryRepository.deleteCustomCategory`: create/rename/delete custom categories while protecting system default categories and safely archiving in-use custom categories to preserve FK `RESTRICT` integrity; create/edit merchants, aliases, and learned `MerchantRule`s (including blocking broad payment-aggregator rules).
- **Material 3 Screens & ViewModels (`:feature-transactions`, `:feature-settings`):**
  - `TransactionListScreen` & `TransactionListViewModel` (Screen 7): pending clarifications banner, search bar (merchant, recipient, description, reference), expandable multi-facet filters (account, category, transaction type, verification status, date range, min/max amount), date-grouped ledger cards, duplicate indicator badge, and clear verification status badges (`Automatically categorised`, `User verified`, `Pending clarification`, `Manually entered`).
  - `TransactionDetailScreen` & `TransactionDetailViewModel` (Screen 8): hero amount & confidence/verification badge, full metadata, paired transfer/CC-settlement/refund link card, redacted SMS audit source card, edit & confirmed delete.
  - `AddEditTransactionScreen` & `AddEditTransactionViewModel` (Screens 9–10): decimal-safe currency input, type/account/category pickers, date/merchant/description/reference fields, and local merchant learning toggle with aggregator protection.
  - `CategoryManagementScreen` (Screen 18) & `MerchantManagementScreen` (Screen 19) migrated cleanly into `transactionsNavGraph` and linked from Settings Hub.
  - Verified by `TransactionManagementTest` (4 Robolectric + seeded Room integration tests covering CRUD, account balance & `FinancialSummaryCalculator` consistency, search/multi-facet filtering/date grouping/duplicate detection, custom category lifecycle & FK protection, and merchant rule CRUD + aggregator guard).

---

## Phase 8 — Subscription and Recurring Payment Intelligence

**Status:** Completed & Tested on `dev`

### Implemented & Verified by Passing Automated Tests
- **Deterministic Pure-Kotlin Detection Engine (`:core`):**
  - `SubscriptionDetectionEngine`: detects Monthly, Quarterly, Half-Yearly, Annual, and Custom recurring schedules with day-window and amount-variance tolerances (`±5%` standard, `±15%` utility when jitter ≤ 4d).
  - Strict false-positive guards reject frequent irregular everyday spending (Swiggy, Zomato, groceries, coffee, ride-hailing) and personal P2P transfers; never auto-activates subscriptions, always outputting `RecurringPaymentPattern` candidates (`DETECTED_PENDING_REVIEW`) requiring explicit user approval.
  - Computes next expected payment date (`computeNextExpectedDate`), exact monthly normalized total, and exact yearly normalized total (`summarizePortfolio`) exclusively across `ACTIVE` subscriptions (strictly excluding `PAUSED` and `CANCELLED`).
  - Verified by `SubscriptionDetectionEngineTest` (3 pure-JVM tests covering all 5 cadences + minor drift, Swiggy/grocery/coffee false-positive rejection, and portfolio monthly/yearly totals).
- **Subscription Dashboard, Detail & Approval Flow (`:feature-subscriptions`, `:core-database`):**
  - Upgraded `SubscriptionDao` and `RecurringPaymentPatternDao` to `@Upsert` to protect `transactions.subscription_id` foreign-key references on edits.
  - `SubscriptionManagementUseCase`: on-demand transaction scanning, explicit pattern approval (promotes to `ACTIVE` `Subscription` and links historical transactions), dismissal (`REJECTED_NOT_SUBSCRIPTION` prevents repeat nagging), decimal-safe manual subscription creation, Active/Paused/Cancelled state transitions, reminder lead-time configuration, and deletion.
  - `SubscriptionDashboardScreen` (Screen 14) & `SubscriptionDetailScreen` (Screen 15) with Material 3 cards, portfolio totals, upcoming payments, Approve/Dismiss candidate cards, grouped Active/Paused/Cancelled sections, manual entry form, reminder controls, and linked payment history.
  - Verified by `SubscriptionFeatureTest` (3 Robolectric + seeded Room integration tests covering scan/approval/transaction linking, dismissal persistence, and manual CRUD + status transitions + reminder edits).

---

## Phase 9 — Account Management

**Status:** Completed & Tested on `dev`

### Implemented & Verified by Passing Automated Tests
- **Account Management, Balance Reconciliation & SMS Suffix Matching (`:feature-accounts`):**
  - `AccountManagementUseCase`: full CRUD + archive/restore across `SAVINGS`, `SALARY`, `CREDIT_CARD`, `CASH`, `UPI_LINKED`, `WALLET`, and `CUSTOM` accounts with decimal-safe minor-unit opening balances & optional credit limits.
  - Explicitly separates **Bank-Reported Balance** (with UTC snapshot timestamp) from **Calculated Balance** via `AccountBalanceReconciler` without overwriting the ledger; supports two explicit manual adjustment modes (`RECORD_REPORTED_SNAPSHOT` preserving transparent discrepancy delta, and `ALIGN_OPENING_BALANCE` reconciling cleanly without distorting income/expense totals).
  - Computes net balance portfolio summary (`summarizePortfolio`) across active accounts without double-counting internal transfers or credit card bill settlements (`trackCardPurchasesIndividually`), displaying excluded transfer & CC settlement volumes alongside net calculated vs reported totals.
  - Deterministic SMS masked account suffix matching (`matchAccountBySmsHints` / `matchAccountInList`) resolving institution + 4-digit suffix or unique suffix across active accounts.
- **Material 3 UI (`:feature-accounts`):**
  - `AccountManagementScreen` & `AccountManagementViewModel` (Screen 16): net balance summary hero card, Add Account form supporting all 6+ account types, account cards displaying Bank-Reported Balance (with timestamp) vs Calculated Balance & reconciliation delta pill, Archive/Restore controls.
  - `AccountDetailScreen` & `AccountDetailViewModel` (Screen 17): opening balance, calculated vs bank-reported reconciliation delta, manual balance adjustment controls, SMS suffix & account settings editor, and account-wise transaction history with quick `+ Add Entry`.
  - Verified by `AccountManagementTest` (4 Robolectric + seeded Room integration tests covering CRUD across all account types & archiving, reported vs calculated reconciliation & both manual adjustment modes, credit card settlement & internal transfer anti-double-counting, and SMS masked account suffix matching).

---

## Phase 10 — Financial Dashboard and Insights

**Status:** Completed & Tested on `dev`

### Implemented & Verified by Passing Automated Tests
- **Pure-Kotlin Deterministic Analytics Engine (`:core`):**
  - `FinancialInsightsEngine`: strictly decimal-safe minor-unit `Long` and `BigDecimal` (`HALF_EVEN`) computations derived purely from stored records (zero speculation), supporting `MONTHLY`, `QUARTERLY`, and `YEARLY` period filters while strictly excluding internal transfers, ignored transactions, and tracked credit card bill settlements.
  - Computes total income, total expenses, net savings, savings %, total credits/debits, category-wise spending with % share & period-over-period delta, highest spending categories, 6/12-month spending & savings trends, daily spending trends, trailing 7-day weekly summary, active subscription totals, upcoming recurring payments (next 30 days), month-over-month comparison, pending clarifications count, and factual deterministic local insights (`EXPENSES_EXCEED_INCOME`, `TOP_CATEGORY`, `CATEGORY_CHANGE`, `UNUSUALLY_HIGH_SPEND`, `SUBSCRIPTION_SUMMARY`, `UPCOMING_RECURRING`, `PENDING_CLARIFICATIONS`).
  - Verified by `FinancialInsightsEngineTest` (1 comprehensive pure-JVM test suite covering all metrics, period filters, anti-double-counting, and insight generation).
- **Native Jetpack Compose Canvas Charts (`:core-ui`):**
  - `CashFlowCharts.kt`: zero third-party chart libraries; light/dark Material 3 semantic colors via `CashFlowTheme.semanticColors` with TalkBack accessible content descriptions (`IncomeVsExpenseBarChart`, `CategorySpendingDonutChart`, `MonthlySpendingTrendChart`, `SavingsTrendChart`, `SubscriptionBreakdownChart`).
- **Material 3 Dashboard & Insights Screens (`:feature-dashboard`, `:feature-insights`):**
  - `HomeDashboardScreen` & `DashboardViewModel` (Screen 6): hero net balance & savings card, pending clarifications alert banner, 7-day spend & monthly subscription KPI tiles, top spending categories donut chart, deterministic insights, upcoming recurring payments, quick navigation actions, and recent transactions.
  - `FinancialInsightsScreen` & `InsightsViewModel` (Screen 20): Monthly/Quarterly/Yearly filter chips, summary KPIs, deterministic insight cards, and all 5 native Canvas charts.
  - Verified by `DashboardFeatureTest` (1 Robolectric + seeded Room ViewModel test) and `InsightsFeatureTest` (1 Robolectric + seeded Room ViewModel test verifying period switching & transfer exclusion).

---

## Phase 11 — Budgets and Financial Goals

**Status:** Completed & Tested on `dev`

### Implemented & Verified by Passing Automated Tests
- **Pure-Kotlin Decimal-Safe Budget & Goal Calculator (`:core`):**
  - `BudgetAndGoalCalculator`: evaluates monthly, quarterly, and yearly overall & category-specific budgets against actual period spending derived via `FinancialSummaryCalculator.summarize` (strictly excluding internal transfers, ignored entries, and tracked credit card bill settlements).
  - Computes planned limit, actual spent, remaining amount, % used (`BigDecimal`, `HALF_EVEN`), and `BudgetHealthStatus` (`ON_TRACK`, `APPROACHING_LIMIT` at `>= warningThresholdPct`, `EXCEEDED` at `>= 100%`).
  - Evaluates savings goals: target amount, saved amount, remaining amount, progress %, completion state, days remaining, and required monthly savings pace toward `targetDateLocal`.
  - Verified by `BudgetAndGoalCalculatorTest` (2 pure-JVM unit tests).
- **Budgets & Goals CRUD, Live Room Sync & UI (`:feature-insights`, `:core-database`):**
  - Upgraded `BudgetDao.upsert` and `FinancialGoalDao.upsert` in `PlanningDaos.kt` to `@Upsert`.
  - `BudgetsAndGoalsUseCase` & `BudgetsAndGoalsViewModel`: decimal-safe (`Money.parse`) CRUD for overall & category budgets and savings goals, quick goal contributions with automatic `ACTIVE` -> `COMPLETED` promotion on target attainment, and live reactive recomputation whenever transactions change.
  - `BudgetsAndGoalsScreen` (Screen 21) wired into `insightsNavGraph` (accessible from Dashboard, Insights, and navigation): Material 3 budget progress cards with warning/exceeded badges, create/delete budget forms, savings goal cards with pace metrics, inline quick `+ Contribute`, and create/delete goal forms.
  - Verified by `BudgetsAndGoalsFeatureTest` (2 Robolectric + seeded Room integration tests verifying live transaction-driven threshold transitions and savings goal contributions).

---

## Phase 12 — Encrypted Backup, Restore, and Export

**Status:** Completed & Tested on `dev`

### Implemented & Verified by Passing Automated Tests
- **Authenticated `.cfbk` Encrypted Backup Engine (`:core-security`, `:core-database`, `:core`):**
  - `EncryptedBackupEngine`: generates a fresh domain-separated 256-bit `BACKUP_DEK` per backup (never reuses `DB_DEK`), wraps it via Argon2id(backupPassword) and optionally via the user's 256-bit Recovery Key, encrypts `CashFlowBackupSnapshot` with AES-256-GCM binding the canonical versioned metadata header (`magic = "CFBK"`, `formatVersion = 1`, `payloadSha256Hex`, `includesSmsHistory`, `recordCounts`) as AAD on both key slots and payload ciphertext.
  - `verifyAndDecrypt`: verifies framing, header AAD, key slot GCM tag, payload GCM tag, constant-time SHA-256 tamper manifest, and record-count manifest completely in memory without modifying live data.
  - `RoomBackupSnapshotStore` & `BackupSnapshotDao`: captures full logical snapshots and applies atomic replacement (`replaceAllDataAtomically`, including FK-safe parent-before-child ordering & two-pass self-linked transaction restoration) or confirmed financial data wipe (`wipeAllFinancialDataAtomically`) inside a single Room `withTransaction` block.
  - `SecureFileWiper`: overwrites temporary files with CSPRNG bytes + zeros + `fd.sync()` prior to deletion.
- **Local Exports (`:core`):**
  - `CsvTransactionExporter`: RFC 4180 CRLF CSV exporter with proper double-quote escaping and spreadsheet formula-injection neutralization (prefixing leading `=`, `+`, `-`, `@`, `\t`, `\r` with `'`).
  - `MonthlyFinancialReportGenerator`: formatted local Markdown monthly financial report (cash flow KPIs, category breakdown, active subscriptions, budget utilization, savings goals, and local insights).
  - Verified by `BackupExportGeneratorsTest` (2 pure-JVM unit tests).
- **Backup & Export Orchestration & UI (`:feature-backup`):**
  - `BackupAndExportUseCase`: enforces mandatory fresh re-authentication (`VaultSessionManager.isReauthFresh()`) before export, restore, CSV export, monthly report export, and confirmed vault data wipe; records `BackupMetadataRecord` entries and redaction-safe `SecurityEventLogger` events (`BACKUP_EXPORTED`, `BACKUP_RESTORED`, `CSV_EXPORTED`, `DATA_WIPED`).
  - `BackupViewModel` & `BackupAndRestoreScreen` (Screen 24) wired into `:app`: explicit permanent data-loss recovery notice, re-auth freshness banner, strictly local Android Storage Access Framework (`CreateDocument` / `OpenDocument`) file I/O (zero automatic uploads), password + optional Recovery Key backup export, read-only verify & atomic restore, CSV/Monthly Report export, history list, and confirmed `"DELETE ALL"` wipe flow.
  - Verified by `BackupAndExportSecurityTest` (4 Robolectric + seeded Room security tests covering password & Recovery Key round-trip backup/restore, tampered/truncated/wrong-password rejection leaving live data untouched, fresh re-auth enforcement, CSV/report exports, and secure file wipe).

---

## Phase 13 — Settings, Security/Privacy Screens & Complete 25-Screen Material 3 Parity

**Status:** Completed & Tested on `dev`

### Implemented & Verified by Passing Automated Tests
- **Persisted Appearance & Notification Preferences (`:core`, `:core-security`, `:app`):**
  - `AppPreferencesStore` & `SharedPrefsAppPreferencesStore`: persists `ThemeMode` (`SYSTEM`, `LIGHT`, `DARK`), `dynamicColorEnabled` (default `false` preserving Emerald & Graphite), `SmartAssistantMode` (`SMART_NOTIFICATION`, `NOTIFICATION_ONLY`, `SILENT_REVIEW`, synchronized with `cashflow_clarification_prefs`), and all 6 per-category notification toggles without persisting any sensitive financial data.
  - Wired `AppPreferencesStore.appearance` directly into `:app` `MainActivity` -> `CashFlowTheme(darkTheme = ..., dynamicColor = ...)`.
- **Vault Recovery Key Regeneration & Security Audit Reader (`:core`, `:core-security`, `:core-database`):**
  - Added `VaultManager.regenerateRecoveryKey()` requiring an unlocked vault and fresh re-auth to atomically replace Slot 4 (`recoverySlot`), invalidate the prior Recovery Key, and log `SecurityEventType.RECOVERY_KEY_CREATED`.
  - Added `SecurityAuditReader` contract implemented by `SecurityEventAuditStore` to expose chronological `ChainedSecurityEvent` records and live SHA-256 hash-chain integrity verification to the Settings UI.
- **Complete `:feature-settings` Screens & 25-Screen Parity (Zero Placeholders Remaining):**
  - `SettingsHomeScreen` & `SettingsViewModel`: immediate `"Lock Vault Now"` action, persisted Theme Mode + Dynamic Color controls, and full navigation hub to all 10 workspace/security destinations (Accounts, Categories, Merchants & Rules, Budgets & Goals, SMS Processing History, Pending Clarifications, Notification Preferences, Security Settings, Backup & Restore, Privacy & Data Management).
  - `NotificationPreferencesScreen` & `NotificationPreferencesViewModel` (Screen 22): Smart Assistant interaction mode selector, all 6 per-category notification toggles, lock-screen `VISIBILITY_SECRET` redaction disclosure, and live Android `POST_NOTIFICATIONS` permission status badge.
  - `SecuritySettingsScreen` & `SecuritySettingsViewModel` (Screen 23): fresh re-auth banner, Change PIN (enforcing `PinPolicy` 8+ digits & fresh re-auth), `BIOMETRIC_STRONG` toggle, opt-in Device Credential fallback toggle with explicit security trade-off notice, configurable auto-lock inactivity timeout chips, atomic `DB_DEK` key rotation (`VaultManager.rotateDatabaseKey`), Recovery Key regeneration with confirmation, live `EnvironmentIntegrityChecker` advisory status card, and tamper-evident Security Event Audit Log viewer with `INTACT`/`TAMPERED` hash-chain verification badge.
  - `PrivacyAndDataManagementScreen` & `PrivacyAndDataViewModel` (Screen 25): zero-network offline guarantee summary, live `RECEIVE_SMS` / `READ_SMS` permission status & read-only disclosure, live encrypted record counts across all tables, `"Clear Redacted SMS Snippets"` purge control, and `"Secure Local Vault Wipe"` gated by fresh re-auth + explicit `"DELETE ALL"` confirmation.
  - Verified by `SettingsFeatureTest` (3 Robolectric + Room integration tests covering preference persistence & vault lock, full security settings lifecycle + re-auth gating + PIN change + `DB_DEK` rotation + Recovery Key regeneration + hash-chain audit log, and privacy record counts + snippet purge + atomic local wipe).

---

## Phase 14 — Notifications and Battery-Optimized Background Processing

**Status:** Completed & Tested on `dev`

### Implemented & Verified by Passing Automated Tests
- **Unified Lock-Screen-Safe Notification Architecture (`:app`, `:core-security`):**
  - `CashFlowNotificationChannels` & `CashFlowNotificationCenter`: registers 6 dedicated Android notification channels (`cashflow_new_transactions`, `cashflow_pending_clarifications`, `cashflow_upcoming_subscriptions`, `cashflow_emi_reminders`, `cashflow_budget_warnings`, `cashflow_monthly_summaries`), all enforcing `Notification.VISIBILITY_SECRET` on lock screen.
  - Enforces per-category preferences from `AppPreferencesStore`, safe Android 13+ `POST_NOTIFICATIONS` permission checks (never crashes when denied), `FLAG_IMMUTABLE` on every `PendingIntent`, and strict locked-vault / locked-keyguard redaction (zero amounts, merchant names, balances, or account numbers leaked when either the vault or device keyguard is locked).
  - Enhanced `NotificationPrivacyHelper.isDeviceKeyguardLocked` to inspect both `isKeyguardLocked` and `isDeviceLocked`.
- **Battery-Optimized Doze-Friendly `WorkManager` Workers & Boot Rescheduling (`:app`):**
  - Strictly ZERO persistent foreground services, ZERO custom `<service>` elements, ZERO `WAKE_LOCK`, ZERO `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, and ZERO `SYSTEM_ALERT_WINDOW` (verified in `ManifestSecurityVerificationTest`).
  - `ReminderDeduplicationStore`: bounded persistent key store preventing duplicate alerts across retries, worker re-runs, and device restarts.
  - `UpcomingBillsAndEmiEvaluator` / `UpcomingBillsAndEmiWorker`: daily periodic worker (`setRequiresBatteryNotLow(true)`) reminding about active subscriptions within `reminderDaysBefore` and upcoming monthly EMIs, strictly deduplicated and locked-vault safe.
  - `BudgetThresholdAlertEvaluator` / `BudgetThresholdAlertWorker`: periodic worker (`setRequiresBatteryNotLow(true)`) emitting a single alert per threshold crossing (`APPROACHING_LIMIT` >=80% and `EXCEEDED` >=100%) per billing month, strictly locked-vault safe.
  - `MonthlySummaryEvaluator` / `MonthlySummaryWorker`: periodic worker (`setRequiresBatteryNotLow(true)`) generating a deterministic local monthly summary via `FinancialInsightsEngine` once per completed month, strictly locked-vault safe.
  - `BackgroundWorkScheduler` & `BootCompletedReschedulerReceiver`: schedules all 3 periodic workers (`ExistingPeriodicWorkPolicy.KEEP`) at app start and safely reschedules on `ACTION_BOOT_COMPLETED` / `ACTION_LOCKED_BOOT_COMPLETED` with strict action validation.
  - Verified by `NotificationAndBackgroundWorkerTest` (6 Robolectric + seeded Room + WorkManager tests) and `ManifestSecurityVerificationTest` (3 tests).

---

## Phase 15 — Comprehensive Testing and Quality Assurance

**Status:** Completed & Tested on `dev`

### Implemented & Verified by Passing Automated Tests
- **`:feature-authentication` ViewModel Tests (`AuthenticationViewModelsTest` — 3 Robolectric tests):**
  - `OnboardingViewModel`: enforces `PinPolicy` (rejects short, repeated, sequential, and blank PINs), confirmation mismatch rejection, vault creation with 8-group Recovery Key & 2-group quiz generation, mandatory permanent data-loss acknowledgment, wrong-quiz rejection, case-normalized quiz verification, and immediate secret clearing from UI state upon verification.
  - `VaultLockViewModel`: tracks 5 consecutive wrong PIN attempts, applies exponential backoff lockout (`lockoutRemainingSeconds > 0`), rejects mismatched Recovery Key PIN confirmation, executes full Recovery Key PIN reset, clears lockout, and unlocks cleanly with the new PIN.
  - `ReauthViewModel`: rejects invalid PINs without refreshing session freshness, and refreshes `VaultSessionManager.isReauthFresh()` upon valid PIN re-authentication.
- **Full Local Lifecycle Integration Suite (`:app` `CashFlowEndToEndLifecycleTest` — 2 Robolectric + seeded Room tests):**
  - Exercises the entire local offline workflow in one coherent integration scenario: seeded catalog + Savings & Credit Card accounts -> raw SMS intake (`DefaultSmsPipelineProcessor` + `SmsParsingEngine`) -> L2 UTR cross-channel deduplication merge -> Credit Card spend + Credit Card bill settlement anti-double-counting -> unknown merchant `PendingClarification` -> `ClarificationResolutionUseCase` with local `MerchantLearningEngine` rule creation -> subsequent SMS auto-categorized by learned rule -> `AccountBalanceReconciler` zero-discrepancy reconciliation -> `FinancialInsightsEngine` & `BudgetAndGoalCalculator` verification -> authenticated `.cfbk` encrypted backup (`BackupAndExportUseCase` + `EncryptedBackupEngine` + `RoomBackupSnapshotStore`) -> confirmed atomic wipe -> atomic restore -> bit-for-bit parity verification across all accounts, transactions, learned rules, budgets, and insight metrics.
  - Verifies all 27 distinct `CashFlowRoute` destinations (all 25 screens + `VaultLock` + `SettingsHub`), all 5 `TopLevelTab` entries, `IntentSecurityValidator` allowlist/traversal blocking, and graceful degradation when `RECEIVE_SMS`, `READ_SMS`, and `POST_NOTIFICATIONS` are all denied.
- **Multi-Currency, Calendar & Precision Edge Cases (`:core` `FinancialEdgeCasesTest` — 3 pure-JVM tests):**
  - Strict multi-currency isolation (`INR`, `USD`, `EUR`) across `FinancialSummaryCalculator`, `FinancialInsightsEngine`, and `BudgetAndGoalCalculator`.
  - Leap-year (`Jan 31, 2024` -> `Feb 29, 2024`; `Feb 29, 2024` annual -> `Feb 28, 2025`), non-leap month-end (`Jan 31, 2025` -> `Feb 28, 2025`), and year-boundary (`Dec 31, 2025` -> `Jan 1, 2026`) MoM & 6-month trend calculations.
  - Exact large minor-unit arithmetic (`₹9,99,99,999.99 + ₹0.01 = ₹10,00,00,000.00`) without floating-point drift.
- **Clean Full Re-run Verification:** `./gradlew assembleDebug testDebugUnitTest :core:test --rerun-tasks` passed **111/111 tests across 37 test suites** (0 failures, 0 errors, 0 skipped, 0 Kotlin compiler warnings).

---

## Phase 17 — Security Audit & Hardening (OWASP MASVS)

**Status:** Completed & Tested on `dev`

### Adversarial OWASP MASVS Audit Findings & Fixes Implemented
1. **Authentication, Brute-Force Lockout & Session Locking (`MASVS-AUTH`):**
   - **Fixed brute-force lockout bypass in `VaultManager.changePin()` and `VaultManager.rotateDatabaseKey()`:** Both methods previously unwrapped `currentPin` without checking `BruteForceLockoutPolicy.evaluate()` or recording failed attempts via `recordFailure()`. Both now enforce unlocked-vault guards, exponential backoff lockout, failure persistence, and tamper audit logging.
   - **Fixed tamper-lockout bypass in `unlockWithBiometric()` & `unlockWithDeviceCredential()`:** Both now evaluate persisted `lockoutState` HMAC integrity before unwrapping and refuse unlock with `LOCKOUT_TAMPER_DETECTED` if disk tampering occurred. `verifyPinForReauth()` now also logs `LOCKOUT_TAMPER_DETECTED` and resets lockout state on successful re-auth.
   - **Fixed locked-vault security mutation gaps:** `VaultManager.disableBiometric()`, `disableDeviceCredential()`, `updateInactivityTimeout()`, and `changePin()` now strictly require an unlocked vault; `SecuritySettingsViewModel.setBiometricEnabled()` and `setDeviceCredentialEnabled()` now enforce fresh re-authentication (`isReauthFresh()`).
   - **Fixed monotonic clock rollback fail-open in `VaultSessionManagerImpl`:** `isReauthFresh()` now returns `false` on backward clock deltas instead of `coerceAtLeast(0L)`, and `recordUserActivity()` / `onAppForegrounded()` fail closed by locking immediately (`CLOCK_ANOMALY`).
   - **Synced inactivity timeout on Recovery Key reset:** `resetPinWithRecoveryKey()` now applies `header.inactivityTimeoutSeconds` to `VaultSessionManager` upon unlock.
2. **Cryptography, Key Storage & Memory Hygiene (`MASVS-CRYPTO`, `MASVS-STORAGE`):**
   - **Fixed unzeroed `DB_DEK` heap leaks:** `VaultManager.prepareBiometricEnrollmentCipher()` and `prepareDeviceCredentialEnrollmentCipher()` previously discarded copied `DB_DEK` bytes without zeroing; replaced with `isVaultUnlocked()` wiping the temporary copy immediately. `rotateDatabaseKey()` and `regenerateRecoveryKey()` now guarantee `pinCopy` and `generated.rawKeyBytes` zeroization on all failure/early-return paths.
   - **Hardened `SqlCipherDatabaseFactory`:** Added strict 32-byte `DB_DEK` validation on both database open and `PRAGMA rekey`, and eliminated intermediate JVM `String` allocations in `encodeHexPassphraseBytes()` by encoding directly into ASCII hex `ByteArray`.
   - **Added `KdfParameters` upper bounds (Backup DoS protection):** Enforced maximum Argon2id bounds (`256 MiB`, `20` iterations, `8` threads, `128` output bytes) alongside minimum thresholds so untrusted `.cfbk` files cannot trigger OOM or CPU freeze attacks on restore.
   - **Enforced `0600` file permissions & temp hygiene:** `VaultHeaderStore` (`vault_header.bin` and `rekey_journal.bin`) and `IntakeDropBoxQueue` (`.enc` payloads) enforce owner-only readable/writable/non-executable permissions, zero serialized header buffers after writing, and delete `.tmp` files on error.
   - **Zeroed SMS intake plaintext buffers:** `SmsBroadcastReceiver.handleCandidates()` now zeroes `payloadBytes` immediately after sealing into `IntakeDropBoxQueue`.
3. **Sensitive Data Leakage Prevention (`MASVS-STORAGE`, `MASVS-CODE`):**
   - **Redacted secret-bearing `toString()` implementations:** Overrode `toString()` on `VaultCreationResult`, `RecoveryKeyCodec.GeneratedRecoveryKey`, `IntakeKeyPairMaterial`, `WrappedBackupKeySlots`, `VaultHeader`, `PinWrappedSlot`, `KeystoreWrappedSlot`, `RecoveryWrappedSlot`, and `SealedSmsPayload` so raw secrets/keys/SMS bodies never leak if interpolated.
   - **Automatic sensitive clipboard wipe on vault lock:** `CashFlowApplication` now invokes `ClipboardSecurityGuard.clearSensitiveClipboardNow()` whenever the vault transitions to `Locked` or `Uninitialized`.
   - **Deep-link replay hardening:** `MainActivity` clears `pendingDeepLinkRoute` on manual lock or cancelled re-auth.
   - **Confirmed zero production `android.util.Log` / `println` / `printStackTrace` leaks** (debug logging strictly isolated behind `SafeLogger` / `SensitiveRedactor` and `NoOpSafeLogger` in release builds).
4. **Manifest, Permissions, Dependencies & Release Hardening (`MASVS-PLATFORM`, `MASVS-RESILIENCE`):**
   - **Removed transitive `FOREGROUND_SERVICE` permission:** Audit of the merged APK manifest revealed `androidx.work:work-runtime` transitively injecting `android.permission.FOREGROUND_SERVICE`; explicitly stripped via `tools:node="remove"` in `app/src/main/AndroidManifest.xml` and added to `ManifestSecurityVerificationTest` forbidden permissions.
   - **Verified merged Release `AndroidManifest.xml`:** Confirmed zero forbidden permissions (`INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `AD_ID`, `SYSTEM_ALERT_WINDOW`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, `WAKE_LOCK`, `FOREGROUND_SERVICE`), `allowBackup="false"`, `usesCleartextTraffic="false"`, zero `android:debuggable`, zero `PreviewActivity`, strict `BROADCAST_SMS` protection on `SmsBroadcastReceiver`, `exported="false"` on `ClarificationActionReceiver` and `InitializationProvider`, and non-`BROWSABLE` `cashflow://clarification` intent filter.
   - **Audited `releaseRuntimeClasspath` dependencies:** Verified zero network, HTTP, analytics, cloud, Firebase, Play Services, Crashlytics, or tracking SDKs in resolved release runtime dependencies.
   - **Hardened `app/proguard-rules.pro`:** Added `kotlin.io.ConsoleKt` (`print`/`println`) stripping alongside `android.util.Log` stripping, plus explicit R8 keep rules for BouncyCastle Argon2id, SQLCipher JNI, Room databases, Hilt `CoroutineWorker`s, and `kotlinx.serialization`.
5. **Security Regression Tests Added:**
   - `:core-security` `Phase17SecurityHardeningRegressionTest` (6 tests), `:app` `ManifestSecurityVerificationTest` (+1 test + `FOREGROUND_SERVICE` ban), `:core-database` `CashFlowDatabaseTest` (+1 test), and `:feature-settings` `SettingsFeatureTest` (+1 test).

---

## Phase 18 — Financial Accuracy & Data Integrity

**Status:** Completed & Tested (`dev` @ `e1f6bd0`)

### Audit Findings & Fixes
1. **Un-comma'd Multi-Digit SMS Balance & Amount Regex Truncation (`SmsAmountAndDateExtractor`):**
   - Fixed a critical regex alternation bug in `BALANCE_CLAUSE_REGEX` and `CURRENCY_AMOUNT_REGEX` where `\d{1,3}(?:,\d{2,3})*` allowed zero commas and matched only the first 3 digits of un-comma'd balances `>= 1000` (e.g., `Avl Bal Rs.48000.00` parsed as `₹480.00` and `Avl Bal Rs.122807.78` parsed as `₹122.00`). Changed to `\d{1,3}(?:,\d{2,3})+` before the `\d+` fallback with a `(?!\d)` boundary guard.
2. **Aggregate-Bill Credit Card Settlement Math Parity (`FinancialInsightsEngine`):**
   - Fixed `isExcludedMovement()` where a `SAVINGS` account's default `trackCardPurchasesIndividually = true` caused `CREDIT_CARD_PAYMENT` debits toward an aggregate-bill credit card (`trackCardPurchasesIndividually = false`) to be excluded from `totalDebits`. Now checks `accountType == AccountType.CREDIT_CARD` first, matching `FinancialSummaryCalculator`.
3. **Partial Refund Linking & `IGNORED` Record Isolation (`TransferAndSettlementMatcher`, `SmsPipelineProcessor`):**
   - Enabled partial refund matching (`candidate.amountMinor in 1L until txn.amountMinor` with matching UTR or same-account compatible merchant) while ranking exact-amount matches higher (`+30`), so partial refunds link to the original debit, inherit its category, and reduce net category expense without inflating income.
   - Excluded `VerificationStatus.IGNORED` transactions from refund, credit-card settlement, and internal-transfer pairing.
   - Extended Stage 7 lookback window in `DefaultSmsPipelineProcessor` to 30 days (`REFUND_LOOKBACK_MS`) whenever `SmsSignalFlag.REFUND_REVERSAL` is present.
4. **Out-of-Order Historical Balance Protection & Cross-Currency Dedup Isolation (`SmsPipelineProcessor`, `DeduplicationEngine`):**
   - Updated `recordBalanceSnapshot()` so importing an older historical SMS still persists the `BalanceSnapshot` row without overwriting a newer `account.lastReportedBalanceMinor`.
   - Added currency matching (`existing.currency == candidate.currency`) to Layer 2 (UTR/RRN) and Layer 3 (±120s fuzzy) deduplication in `DeduplicationEngine`.
5. **Transaction Edit / Ignore Balance & Timestamp Integrity (`TransactionManagementUseCase`, `ClarificationResolutionUseCase`):**
   - Fixed `ClarificationResolutionUseCase.ignoreTransaction()` to reverse the transaction's signed delta on `account.calculatedBalanceMinor` when marking a transaction `IGNORED`, keeping stored account balances in sync with `AccountBalanceReconciler`.
   - Fixed `TransactionManagementUseCase.updateTransaction()` so editing a previously `IGNORED` transaction clears `isExcludedFromTotals` when promoted to `USER_VERIFIED` (unless `INTERNAL_TRANSFER` / `CREDIT_CARD_PAYMENT`), and preserves the exact intra-day `occurredAtEpochMs` timestamp when `localDate` is unchanged.
6. **Phase 18 Regression Suites Added:**
   - `:core` `Phase18FinancialAccuracyTest` (4 tests) and `:app` `Phase18DataIntegrityIntegrationTest` (3 tests) covering all accounting types, partial refunds, balance reconciliation, edit/delete/ignore flows, out-of-order historical imports, and full `.cfbk` backup/restore entity fidelity.

---

## Phase 19 — Performance & Reliability

**Status:** Completed & Tested (`dev` @ `54f4cba`)

### Audit Findings & Fixes
1. **Eliminated N+1 Catalog & Account DB Queries on Large SMS Imports (`SmsPipelineProcessor`, `HistoricalSmsImportWorker`):**
   - Added `processBatch(...)` with an in-memory `BatchCatalogCache` (`enabledRules`, `aliasesByKey`, `merchantsById`, `accountsById`) to `SmsPipelineProcessor` / `DefaultSmsPipelineProcessor`, removing 4 full-table Room queries per SMS (~10,000+ redundant queries eliminated on a 2,500–3,000 SMS historical import) while keeping cached accounts synchronized on account creation and balance updates.
   - Updated `HistoricalSmsImportWorker` to process inbox cursor rows in 200-message chunks (`IMPORT_BATCH_CHUNK_SIZE = 200`) via `processBatch(...)` with vault-lock/cancellation guards and incremental WorkManager progress updates.
2. **Eliminated Full-Table Transaction Scans (`TransactionDaos`, `FinancialRepositories`, `RoomFinancialRepositories`, `SubscriptionViewModels`, `BackgroundWorkers`):**
   - Added indexed `TransactionDao.getBySubscriptionId(subscriptionId)` (using `index_transactions_subscription_id`) and wired `SubscriptionDetailViewModel.load()` to query directly instead of scanning and filtering the entire ledger in Kotlin.
   - Scoped `BudgetThresholdAlertEvaluator` (current calendar year) and `MonthlySummaryEvaluator` (6-month trend window) to `transactionRepository.observeByDateRange(...)` using `index_transactions_date_type_excluded`.
3. **Offloaded Heavy Analytics, Reconciliation & Grouping Off `Dispatchers.Main`:**
   - Added `.flowOn(Dispatchers.Default)` to all 6 compute-heavy ViewModel `combine` pipelines (`DashboardViewModel`, `InsightsViewModel`, `BudgetsAndGoalsViewModel`, `TransactionListViewModel`, `AccountManagementViewModel`, `SubscriptionDashboardViewModel`), and eliminated duplicate `accounts.associateBy { it.id }` map allocation in `TransactionListViewModel`.
4. **Compose `LazyColumn` Slot Reuse (`contentType`) & Duplicate-Key Crash Protection:**
   - Fixed potential Compose duplicate-key crashes in `DashboardFeature` and `InsightsFeature` (`itemsIndexed` with index-scoped keys) and added explicit `contentType` across heterogeneous `LazyColumn` screens (`DashboardFeature`, `InsightsFeature`, `BudgetsAndGoalsFeature`, `TransactionsFeature`, `AccountsFeature`, `SubscriptionsFeature`, `ClarificationFeature`, `SmsFeature`, `BackupFeature`, `SettingsFeature`, `SecuritySettingsFeature`).
5. **Intake Drop-Box Concurrency Serialization, Plaintext Hygiene & Broadcast Hardening (`IntakeDropBoxDrainCoordinator`, `SmsBroadcastReceiver`):**
   - Serialized `IntakeDropBoxDrainCoordinator.drainIfUnlocked()` with a `Mutex` (`drainMutex.withLock`) so concurrent vault-unlock observers and `SmsIngestionWorker` executions cannot race or double-drain `.enc` files; zeroed decrypted `item.value` payload bytes in `finally`.
   - Guarded `SmsBroadcastReceiver.enqueueExpeditedIngestion()` with `runCatching` so edge-case WorkManager unavailability during direct boot cannot crash the broadcast receiver.
6. **Stress-Test Discovered Real-World SMS Dedup & UPI Noun-Phrase Fixes (`DeduplicationEngine`, `SmsPreFilter`, `SmsParserRules`):**
   - Fixed Layer 3 (±120s fuzzy) deduplication in `DeduplicationEngine` so two same-account/same-amount transactions carrying **distinct** UTR/RRN reference numbers (e.g., back-to-back identical purchases or date-only same-day SMS) are never collapsed into a single transaction.
   - Added `(?:upi|imps|neft|rtgs)\s+(?:debit|credit)` phrase support to `SmsPreFilter` and `SmsParserRules` so cross-channel Indian bank/UPI alerts such as `"UPI debit of Rs.200.00..."` parse and merge cleanly on UTR.
7. **Phase 19 Automated Stress & Reliability Suites Added:**
   - `:core` `Phase19PerformanceStressTest` (2 tests): 3,000 mixed SMS parsing throughput & zero OTP/promo misclassification; 5,500-transaction ledger reconciliation, 4-period insights, subscription detection (rejecting irregular Swiggy spend), and budget evaluation.
   - `:app` `Phase19ReliabilityAndScaleTest` (4 tests): 2,500 mixed SMS batch import + cross-channel UTR deduplication + distinct-UTR burst guard; 5,000-transaction Room ledger filtering, indexed `getBySubscriptionId`, duplicate detection, and encrypted `.cfbk` backup -> wipe -> restore round-trip; cold process restart + locked-vault EC P-256 sealed drop-box + 3-way concurrent unlock drain serialization; runtime permission revocation (`READ_SMS`, `RECEIVE_SMS`, `POST_NOTIFICATIONS`) + `BootCompletedReschedulerReceiver` + `WorkManager` unique-work idempotency.

---

## Phase 20 — UI/UX Polish

**Status:** Completed & Tested (`dev` @ `f304bbf`)

### Audit Findings & Polish Improvements
1. **WCAG 2.1 AA Contrast Hardening & On-Hero Semantic Tokens (`:core-design-system`):**
   - Audited all light and dark `ColorScheme` and `CashFlowSemanticColors` pairs against WCAG 2.1 AA (`>= 4.5:1` contrast ratio) and corrected failing tokens:
     - `TealPrimaryLight` (`#0D9488` -> `#0F766E`, `5.47:1` on white/light surface)
     - `CashFlowLightColorScheme.error` & `LightSemanticColors.expense` (`#DC2626` -> `#B91C1C`, `6.47:1` on canvas, `4.96:1` on `expenseContainer`)
     - `LightSemanticColors.securityVerified` (`#0D9488` -> `#0F766E`, `4.81:1` on `securityVerifiedContainer`)
     - `GraphiteMutedInkDark` (`#8B949E` -> `#94A3B8`, `5.28:1` on `GraphiteSurfaceContainerHighDark`)
     - `DarkSemanticColors.securityCritical` (`#EF4444` -> `#F87171`, `5.79:1` on `securityCriticalContainer`)
   - Added dedicated on-hero semantic tokens (`heroContent`, `heroContentMuted`, `heroIncome`, `heroExpense`) to `CashFlowSemanticColors`, eliminating low-contrast light-mode income/expense text rendered over the dark dashboard hero gradient (`~1.5:1` -> `>= 9.0:1`).
2. **Typography, Tabular Numerals & Touch Target Polish (`:core-design-system`):**
   - Extended OpenType tabular numerals (`tnum`) to `headlineMedium`, `headlineSmall`, and `titleLarge` so financial totals and KPI rows align cleanly across all screens.
   - Raised `CashFlowSectionHeader` action button minimum height to `48.dp`, added a `1.dp` translucent border on `CashFlowHeroCard` for crisp dark-mode separation, and enforced single-line ellipsis on `CashFlowPrimaryButton` / `CashFlowTonalButton`.
3. **Theme-Aware Compose Charts & Empty/Edge States (`:core-ui` `CashFlowCharts.kt`):**
   - Replaced hardcoded light-only `CHART_PALETTE` with theme-aware `themeChartPalette()` backed by `CashFlowTheme.semanticColors` and `MaterialTheme.colorScheme`.
   - Added `formatShortMonthLabel("2026-05") -> "May"`, clean empty-data states for all 5 charts, single-point rendering for `MonthlySpendingTrendChart`, subtle horizontal baselines, `Surplus`/`Deficit` legend and month labels on `SavingsTrendChart`, ellipsized legend labels, and tabular numerals on formatted chart amounts.
4. **Screen & Navigation Polish (`DashboardFeature`, `TransactionsFeature`, `ClarificationFeature`, `InsightsFeature`, `CashFlowAppNavHost`):**
   - `DashboardFeature`: Applied on-hero tokens on the Net Balance hero card, added tabular numerals, ellipsis, and semantic income/expense colors on Recent Activity, made metric cards tappable, added `"View All"` / `"All"` section shortcuts, and fixed `onTertiaryContainer` text styling on the pending clarifications banner.
   - `TransactionsFeature`: Formatted human-readable sticky date headers (`"20 May 2026"` with entry count), color-coded `VerificationStatus` (all 5 states) and duplicate badges using semantic container/content pairs, enforced tabular numerals + ellipsis on transaction rows, and raised `+ Add` and `Filters` action buttons to `>= 48.dp` touch targets.
   - `ClarificationFeature`: Fixed blank loading state in `SmartClarificationSheetScreen` by rendering `CashFlowLoadingView`, added an instant-classify hint on `PendingClarificationsScreen`, and applied tabular numerals + ellipsis.
   - `InsightsFeature`: Added explicit matching `contentColor` on severity insight cards and ellipsized `KpiRow` labels with tabular values.
   - `CashFlowAppNavHost`: Unified top-level tab navigation shortcuts with the bottom bar's `popUpTo(startDestination) + saveState + restoreState + launchSingleTop` behavior, added a `HomeDashboard` fallback on empty back-stack in `goBack` to prevent deep-link dead ends, and added `TextOverflow.Ellipsis` on bottom navigation labels.
5. **Phase 20 Automated Design-System & UI Formatting Suites Added:**
   - `:core-design-system` `DesignSystemAccessibilityAndTokensTest` (3 tests): verifies WCAG 2.1 AA (`>= 4.5:1`) contrast across all light & dark `ColorScheme` pairs, semantic container/content pairs, and hero gradient pairs, plus tabular numeral `tnum` coverage and monotonic spacing tokens.
   - `:core-ui` `ChartAndUiFormattingTest` (2 tests): verifies `formatShortMonthLabel` across all 12 months + malformed input fallback, `TopLevelTab` uniqueness, and `AsyncUiState` wrappers.

---

## Phase 21 — Offline Verification & Backup Resilience

**Status:** Completed & Tested (`dev` @ `d6d764e`)

### Audit Findings, Hardening Fixes & Verification
1. **Debug & Release Merged Manifest Verification (`app/build.gradle.kts`, `Phase21OfflineAndBackupVerificationTest`):**
   - Wired `:app:testDebugUnitTest` to depend on `:app:processReleaseMainManifest` so both debug and release merged manifests are always freshly generated and verified on every test run.
   - Verified both debug and release merged manifests strip all 8 forbidden permissions (`INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `AD_ID`, `SYSTEM_ALERT_WINDOW`, `FOREGROUND_SERVICE`, `WAKE_LOCK`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`), enforce `allowBackup="false"` and `usesCleartextTraffic="false"`, and bind `fullBackupContent="@xml/backup_rules"` & `dataExtractionRules="@xml/data_extraction_rules"`. Verified release manifest also drops `debuggable` and `PreviewActivity`.
   - Parsed `backup_rules.xml` and `data_extraction_rules.xml` via XML DOM to verify all 5 sensitive domains (`root`, `file`, `database`, `sharedpref`, `external`) are excluded across `<full-backup-content>`, `<cloud-backup>`, and `<device-transfer>` with zero `<include>` rules.
2. **Zero-Network Static Code & Dependency Audit (`Phase21OfflineAndBackupVerificationTest`):**
   - Verified across all production Kotlin sources (`src/main/**/*.kt` across all 15 modules), `gradle/libs.versions.toml`, and all `build.gradle.kts` files that zero network/HTTP/Socket/WebView APIs or third-party telemetry/analytics SDKs exist in CashFlow.
3. **In-Memory Backup Schema & Referential Integrity Hardening (`EncryptedBackupEngine`, `BackupAndExportUseCase`):**
   - Added strict `schemaVersion` range validation (`1..MAX_SUPPORTED_SCHEMA_VERSION`) and in-memory referential integrity checks (`transaction.accountId`, `transaction.categoryId`, `transaction.linkedTransactionId`, `budget.categoryId`) inside `EncryptedBackupEngine.verifyAndDecrypt(...)` so even a validly encrypted malformed or dangling-FK snapshot is rejected before touching live database tables.
   - Wrapped `snapshotStore.replaceAllDataAtomically(...)` in `BackupAndExportUseCase.restoreEncryptedBackupAtomically(...)` with `runCatching` returning `AppResult.Failure(AppError.Storage(...))` so any unexpected Room transaction error rolls back cleanly without uncaught exceptions or partial state.
4. **Consistent Step-Up Re-Auth Trigger on Local Wipe (`NotificationAndPrivacyFeature`):**
   - Updated `PrivacyAndDataViewModel.wipeAllLocalData(...)` to call `vaultSessionManager.requestReauth(...)` when re-auth is stale, matching `BackupAndExportUseCase` consistently across every export, restore, and wipe entry point.
5. **Phase 21 Adversarial Backup, Recovery & Offline Verification Suite (`:app` `Phase21OfflineAndBackupVerificationTest`, 6 tests):**
   - Dual-variant (debug + release) merged manifest & XML backup exclusion verification.
   - Full-repo production source & Gradle dependency zero-exfiltration verification.
   - Encrypted `.cfbk` backup & atomic restore round-trip via Password AND via Recovery Key (with Crockford normalization and plaintext non-leakage check).
   - Full forgot-PIN recovery workflow via Recovery Key after simulated total Android Keystore wipe, confirming exact `DB_DEK` preservation, old-PIN invalidation, new-PIN unlock, and 100% live DB survival.
   - 17-case adversarial tamper/corruption matrix (empty file, truncated header, wrong magic, unsupported format version, truncated ciphertext, trailing garbage, single bit-flips in header AAD / payload IV / ciphertext / GCM auth tag / wrapped DEK tag, wrong password, wrong recovery keys, validly encrypted invalid JSON payload, unsupported `schemaVersion = 99`, and dangling account FK) proving every case returns `AppResult.Failure` and leaves live Room records 100% intact.
   - Re-authentication & locked-vault refusal verification across all 6 export/restore/wipe entry points (`createEncryptedBackup`, `restoreEncryptedBackupAtomically`, `exportTransactionsCsv`, `exportMonthlyReport`, `wipeAllFinancialDataConfirmed`, `PrivacyAndDataViewModel.wipeAllLocalData`).

---

## Phase 22 — Final Testing, Release Build & GitHub Actions Release Workflow

**Status:** Completed & Verified (`dev` @ `a9c015b`)

### Implemented & Verified
1. **Production Release Build & Signing Configuration (`app/build.gradle.kts`, `app/proguard-rules.pro`, `CashFlowApplication.kt`, `gradle.properties`):**
   - Audited `:app:dependencies --configuration releaseRuntimeClasspath` across all 16 modules confirming zero debug/test/network libraries (`ui-tooling`, `ui-test`, `robolectric`, `junit`, `mockk`, `okhttp`, `retrofit`, `ktor`, `firebase`, etc.) leak into release builds.
   - Configured `release` build type with `isDebuggable = false`, `isMinifyEnabled = true`, `isShrinkResources = true`, `versionCode = 100` / `versionName = "1.0.0"` (overridable via `CASHFLOW_VERSION_CODE` / `CASHFLOW_VERSION_NAME`), and `signingConfigs.create("release")` reading `CASHFLOW_KEYSTORE_PATH`, `CASHFLOW_KEYSTORE_PASSWORD`, `CASHFLOW_KEY_ALIAS`, `CASHFLOW_KEY_PASSWORD` with `enableV1Signing = false`, `enableV2Signing = true`, `enableV3Signing = true`.
   - Wired optional `CASHFLOW_EXPECTED_CERT_SHA256` -> `BuildConfig.EXPECTED_SIGNING_CERT_SHA256` -> `SignatureIntegrityChecker.verifySigningCertificate(...)` in `CashFlowApplication`.
   - Strengthened `app/proguard-rules.pro` with explicit `kotlinx.serialization` serializer/companion keep rules for `com.cashflow.**` and removed the deprecated `android.defaults.buildfeatures.buildconfig=true` flag from `gradle.properties`.
2. **Ephemeral Local Release R8 + Signing Smoke Test (Keystore Wiped Immediately After Verification):**
   - Executed full `./gradlew :app:assembleRelease :app:bundleRelease` with an ephemeral `/tmp/cashflow-verify.jks` keystore (deleted immediately on exit): `:app:lintVitalRelease`, `:app:minifyReleaseWithR8`, `app-release.apk` (25 MB), and `app-release.aab` (17 MB) built cleanly.
   - Verified with `$ANDROID_HOME/build-tools/35.0.0/apksigner verify --verbose --print-certs`: `v1=false`, `v2=true`, `v3=true`.
   - Verified with `$ANDROID_HOME/build-tools/35.0.0/aapt2 dump permissions`: zero `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `AD_ID`, `SYSTEM_ALERT_WINDOW`, `FOREGROUND_SERVICE`, `WAKE_LOCK`, or `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`.
3. **GitHub Actions CI & Release Workflows (`.github/workflows/ci.yml`, `.github/workflows/release.yml`):**
   - `ci.yml`: builds debug APK, verifies merged release manifest, runs all unit/Robolectric tests on pushes/PRs to `main` and `dev`, and uploads test reports on failure.
   - `release.yml`: triggered on `v*` tag push or `workflow_dispatch`; enforces that all 4 permanent repository signing secrets (`CASHFLOW_KEYSTORE_BASE64`, `CASHFLOW_KEYSTORE_PASSWORD`, `CASHFLOW_KEY_ALIAS`, `CASHFLOW_KEY_PASSWORD`) are configured (refuses unsigned or ephemeral-key releases), runs all tests, builds signed R8 APK + AAB, verifies v2/v3 signatures via `apksigner` and offline-only permissions via `aapt2`, generates `SHA256SUMS.txt`, wipes the runner keystore in an `always()` step, and publishes a GitHub Release with `RELEASE_NOTES.md`.
4. **Release & Installation Documentation (`README.md`, `docs/RELEASE_AND_INSTALL.md`, `RELEASE_NOTES.md`):**
   - Documented permanent 4096-bit RSA PKCS12 keystore generation, Base64 encoding, GitHub secret setup, local signed release build commands, SHA-256 verification, and Android sideloading steps (including Google Play Protect prompts and Android 13+ Restricted Settings for SMS permissions).

---

## Phase 23 — Final Review

**Status:** Completed on `dev`

### Summary & Release Readiness Verdict
- **Verdict:** **Conditionally Ready (Release Candidate — Pending Physical Android Device QA & Permanent Signing Secrets).** CashFlow is **not** yet claimed production-verified for end-user rollout until the hardware-only verification items and permanent signing keystore provisioning below are completed.
- **Verified Automatically (100% Passing):**
  - All 16 Gradle modules compile cleanly with 0 Kotlin warnings under JDK 21 / AGP 8.7.3 / Kotlin 2.0.21.
  - **144/144 automated tests across 45 suites** pass via `./gradlew assembleDebug testDebugUnitTest :core:test --rerun-tasks` (0 failures, 0 errors, 0 skipped), spanning cryptography, OWASP MASVS regression tests, financial accuracy, large-scale 3,000-SMS / 5,500-transaction stress benchmarks, WCAG 2.1 AA design-system contrast checks, offline manifest/source audits, and 17-case adversarial `.cfbk` tamper tests.
  - Full R8 minified + resource-shrunk release packaging (`:app:assembleRelease` 25 MB APK, `:app:bundleRelease` 17 MB AAB, `:app:lintVitalRelease`), APK Signature Scheme v2/v3 (`v1=false`, `v2=true`, `v3=true` via `apksigner`), release dependency audit (`releaseRuntimeClasspath`), and `aapt2` zero-network permission verification all pass.
- **Remaining Before End-User Rollout:**
  1. Provision a permanent local 4096-bit RSA PKCS12 release keystore and configure the 4 GitHub Actions secrets (`CASHFLOW_KEYSTORE_BASE64`, `CASHFLOW_KEYSTORE_PASSWORD`, `CASHFLOW_KEY_ALIAS`, `CASHFLOW_KEY_PASSWORD`) per `docs/RELEASE_AND_INSTALL.md`.
  2. Execute physical Android device / emulator QA (`connectedDebugAndroidTest` + manual install of the signed release APK) covering hardware StrongBox/TEE `AndroidKeyStore`, `BiometricPrompt` + `CryptoObject`, native SQLCipher `.so` encryption and `PRAGMA rekey`, live carrier SMS intake + Android 13+ Restricted Settings sideload flow, and Compose UI / TalkBack accessibility.
  3. Trigger the first tagged `v1.0.0` release via `.github/workflows/release.yml` once signing secrets are provisioned and device QA signs off.

---

## Post-RC Update — Android 13+ SMS Permission Onboarding & Restricted Settings Flow

**Status:** Completed & Tested on `dev`

- Added `CashFlowRoute.SmsPermissionSetup` as the final onboarding step after recovery-key verification (`SmsPermissionSetupScreen`) requesting `RECEIVE_SMS` and `READ_SMS` via standard runtime permissions with a skippable manual-entry option.
- Added the same runtime SMS permission request and `ON_RESUME` permission re-check to `SmsProcessingHistoryScreen` and `PrivacyAndDataManagementScreen` for users who skipped onboarding.
- Added pure-Kotlin `SmsPermissionStateReducer` (`:core`) and shared `SmsRestrictedSettingsCard` (`:core-ui`) to detect Android 13+ sideloaded Restricted Settings blocks (immediate denial without system dialog / denial without rationale), open `Settings.ACTION_APPLICATION_DETAILS_SETTINGS`, show numbered unlock steps, and re-check on return without adding any network or restricted permissions.
- Added unit tests in `SmsPermissionStateMachineTest` (7 tests) and `SmsPermissionFlowTest` (2 Robolectric tests).

---

## Post-RC Update 2 — Zero-SMS Privacy-First `NotificationListenerService` Migration

**Status:** Completed & Tested on `dev`

- **Removed All SMS Permissions & Telephony Dependencies:** Removed `RECEIVE_SMS`, `READ_SMS`, `android.hardware.telephony`, `SmsBroadcastReceiver`, `HistoricalSmsImportWorker`, and all `Telephony.Sms` / `content://sms` reads. Added explicit `tools:node="remove"` entries for `RECEIVE_SMS` and `READ_SMS` in `app/src/main/AndroidManifest.xml` and added both to the `.github/workflows/release.yml` `aapt2 dump permissions` gate, `ManifestSecurityVerificationTest`, and `Phase21OfflineAndBackupVerificationTest`.
- **Implemented `CashFlowNotificationListenerService` (`BIND_NOTIFICATION_LISTENER_SERVICE`):**
  - Strictly ignores self notifications (`packageName == applicationContext.packageName`), ongoing (`FLAG_ONGOING_EVENT`), foreground-service (`FLAG_FOREGROUND_SERVICE`), and group-summary (`FLAG_GROUP_SUMMARY`) alerts.
  - Enforces a curated on-device **Financial & SMS Source Allowlist** (`FinancialNotificationSourceCatalog`: standard Android/OEM SMS apps plus major Indian UPI, bank, card, and wallet apps) with per-category and per-app local toggles persisted in `AppPreferencesStore`. Personal chat/social apps (WhatsApp, Telegram, Signal, Instagram, etc.), OTPs, promos, and payment requests are discarded immediately in memory without persistence or logging.
  - Seals financial candidates into the existing EC P-256 `IntakeDropBoxQueue` when the vault is locked (zeroing plaintext bytes immediately) and processes through the 8-stage pipeline when unlocked.
- **Direct UPI / Bank Push Parsing & Cross-Channel Deduplication:**
  - Added `NotificationAlertNormalizer` (`EXTRA_TITLE`, `EXTRA_TEXT`, `EXTRA_BIG_TEXT`, `EXTRA_SUB_TEXT`) and extended `SmsSenderClassifier`, `SmsPreFilter`, and `SmsParserRules` for direct UPI/bank app push alerts (GPay, PhonePe, Paytm, CRED, Amazon Pay, bank push alerts).
  - Added Layer 3b cross-channel deduplication (`DeduplicationVerdict.MergeCrossChannel`) in `DeduplicationEngine` / `DefaultSmsPipelineProcessor` so simultaneous bank SMS notifications and UPI app push alerts within ±120s merge cleanly into a single enriched transaction.
- **Onboarding, Alert Capture & Settings/Privacy UX:**
  - Replaced `SmsPermissionSetup` with `NotificationAccessSetup` after Recovery Key verification (`Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS`, transparent offline privacy copy, skippable manual mode, `ON_RESUME` re-check via `NotificationManagerCompat.getEnabledListenerPackages`, and Android 13+ Restricted Settings guidance card opening `Settings.ACTION_APPLICATION_DETAILS_SETTINGS`).
  - Updated `SmsFeature` ("Alert Capture & Audit") with Notification Access status, Allowed Notification Sources category/package toggles, and real-time capture + manual entry + `.cfbk` restore guidance (replacing old `READ_SMS` historical inbox import UI), plus updated `NotificationPreferencesScreen` and `PrivacyAndDataManagementScreen`.
- **Tests & R8 Release Smoke Verification:**
  - Added `NotificationAccessAndFilterTest` (10 JVM tests) and `NotificationListenerPipelineTest` (3 Robolectric + Room integration tests), and updated `ManifestSecurityVerificationTest` & `Phase21OfflineAndBackupVerificationTest`.
  - Full build & tests: `./gradlew :app:processReleaseMainManifest assembleDebug testDebugUnitTest :core:test --rerun-tasks --console=plain` — **157/157 passed across 47 suites, 0 failures, 0 Kotlin compiler warnings**.
  - R8 release smoke test (`:app:assembleRelease :app:bundleRelease :app:lintVitalRelease`) with ephemeral `/tmp` keystore (deleted immediately afterward): `app-release.apk` (25 MB) and `app-release.aab` (17 MB) built cleanly, `apksigner` verified v2/v3, and `aapt2 dump permissions` confirmed ZERO `RECEIVE_SMS`, ZERO `READ_SMS`, and ZERO `INTERNET`/forbidden permissions.

---

## Post-RC Update 3 — Real-Device UI/UX Polish, Budget & Goal CRUD, Card Cleanup & INR Formatting

**Status:** Completed & Tested on `dev`

- **Compact Top App Bar & Single Status-Bar Inset:**
  - Eliminated triple vertical overhead (~320dp) by setting `contentWindowInsets = WindowInsets(0, 0, 0, 0)` + `consumeWindowInsets(innerPadding)` on the outer `Scaffold` in `CashFlowAppNavHost`, replacing `LargeTopAppBar` with compact single-row `TopAppBar` in `FeatureShellScreen`, and removing the redundant top `header_card` banner across feature screens.
- **Full Budget & Goal Management UI (`BudgetsAndGoalsFeature`):**
  - Added modal bottom sheets and dialogs to create, edit, and delete overall/category budgets (period, INR limit, warning threshold) and create, edit, contribute to (custom + quick chips), and delete savings goals (target, saved, target date, notes), with direct actions in header, section headers, and empty states.
- **Concise Copy & Consistent Spacing:**
  - Removed verbose/AI-style copy and internal screen numbering across all screens; normalized horizontal screen margins (`16.dp`), card spacing (`12.dp`), and card padding (`16.dp`/`14.dp`).
- **Clean Transaction & Dashboard Cards:**
  - Removed `"Automatically categorized"` / `"Automatically categorised"` badges from all cards; cards now only surface actionable indicators (`"Needs review"`, `"Ignored"`, `"Duplicate"`, `"Excluded"`).
- **Indian Numbering INR Formatting Everywhere:**
  - Updated `Money.formatDisplay()` and `CurrencyFormatter.format()` to consistently apply Indian lakh/crore comma grouping (`₹500`, `₹1,250`, `₹12,500`, `₹1,00,000`, `₹12,34,567.50`, `-₹1,05,400`, `+₹2,50,000`) across Dashboard, Transactions, Subscriptions, Accounts, Insights, Charts, Budgets & Goals, Clarifications, and Notifications.

---

## Post-RC Update 4 — On-Demand Historical SMS Inbox Import (`READ_SMS`) Alongside Live Notification Access

**Status:** Completed & Tested on `dev`

- **Minimal Permission Boundary (`AndroidManifest.xml`, Security Tests & Release Gate):**
  - Re-added optional on-demand `android.permission.READ_SMS` (with `android.hardware.telephony` `required="false"`) strictly for user-initiated historical SMS inbox import, while keeping `RECEIVE_SMS` and all network/background permissions (`INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `AD_ID`, `SYSTEM_ALERT_WINDOW`, `FOREGROUND_SERVICE`, `WAKE_LOCK`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`) stripped via `tools:node="remove"`.
  - Kept `CashFlowNotificationListenerService` (`BIND_NOTIFICATION_LISTENER_SERVICE`) untouched for live incoming bank/UPI alerts.
  - Updated `ManifestSecurityVerificationTest`, `Phase21OfflineAndBackupVerificationTest`, and `.github/workflows/release.yml` (`aapt2 dump permissions`) to allow `READ_SMS` while still strictly asserting zero `RECEIVE_SMS`, zero network/forbidden permissions, and strictly read-only SMS access (`Telephony.Sms.Inbox.CONTENT_URI` query only).
- **Read-Only Chunked Historical SMS Inbox Importer (`HistoricalSmsInboxScanner` & `HistoricalSmsImportWorker`):**
  - Queries `content://sms/inbox` read-only with date-range bounds (**Last 30 days**, **Last 90 days**, **Last 1 year**, **All messages**, or custom **From** / **To** `dd/MM/yyyy` dates).
  - Processes messages in cancelable 200-SMS chunks through `DefaultSmsPipelineProcessor.processBatch(...)` with `BatchCatalogCache`, full 3-layer deduplication (zero duplicates on re-scan; previously ignored OTPs/promos remain ignored), vault-lock guards before start and between batches, and live progress + plain result summary (`checked`, `imported`, `needsReview`, `duplicatesSkipped`, `ignoredNonFinancial`).
- **On-Demand UI & Android 13+ Restricted Settings Flow:**
  - Added `"Import past SMS"` card to `Alerts & SMS Import` (`SmsFeature`), `"Import SMS"` actions on Transactions (header + empty state), `"Import past SMS"` link in Settings / Privacy, and a non-blocking hint during Notification Access onboarding.
  - Requests `READ_SMS` only when tapping `"Import messages"`, detects Android 13+ sideloaded Restricted Settings silent denial, shows `"Open App Info"` guidance, and automatically re-checks `READ_SMS` on `ON_RESUME`.

---

## Post-RC Update 5 — Custom HD Launcher Icons, Tracked App Versioning & Android 17 Release Verification

**Status:** Completed & Tested

- **Custom HD Adaptive Launcher Icons (`app/src/main/res/` & `docs/assets/`):**
  - Integrated the custom HD CashFlow icon package (`mipmap-anydpi-v26/ic_launcher.xml`, `values/colors.xml` `#BDF7DE` background, and density-specific `ic_launcher.png` + `ic_launcher_foreground.png` across `mdpi` through `xxxhdpi`) and archived the `1024x1024` master artwork at `docs/assets/cashflow_icon_master_1024.png` (outside APK resources).
  - Wired `android:icon="@mipmap/ic_launcher"` and `android:roundIcon="@mipmap/ic_launcher"` in `app/src/main/AndroidManifest.xml` and enforced both in `ManifestSecurityVerificationTest`.
- **Single-Source-of-Truth App Versioning (`version.properties`, `app/build.gradle.kts`, `.github/workflows/release.yml`, `SettingsFeature`):**
  - Added root `version.properties` (`VERSION_NAME=1.0.0-rc4`, `VERSION_CODE=1000004`) read in a Gradle configuration-cache-safe manner by `app/build.gradle.kts`, with CI tag overrides (`CASHFLOW_VERSION_NAME` / `CASHFLOW_VERSION_CODE`).
  - Updated `.github/workflows/release.yml` to strictly validate semantic tags (`vX.Y.Z` or `vX.Y.Z-rcN`/`alphaN`/`betaN`) and derive strictly monotonic `versionCode` values (`(MAJOR * 10000 + MINOR * 100 + PATCH) * 100 + N` for pre-releases, `+ 99` for stable releases).
  - Surfaced the real build version (`v<VERSION_NAME> (<VERSION_CODE>)` from `BuildConfig`) in **Settings -> About** so installed builds are immediately verifiable on-device.
- **Android 17 Compatibility & Release Verification Gates:**
  - Enforced `packaging.jniLibs.useLegacyPackaging = false` in `app/build.gradle.kts` for guaranteed uncompressed 16 KB page-aligned native libraries (`arm64-v8a` `libsqlcipher.so`).
  - Added `zipalign -c -P 16 -v 4`, `apksigner verify --min-sdk-version 26`, and `aapt2 dump badging` (icon, version metadata, `arm64-v8a`) gates to `.github/workflows/release.yml`, and updated `docs/RELEASE_AND_INSTALL.md` with Android 15–17 Pixel / India Play Protect & ADB installation guidance.

---

## Overhaul Phase 1 — Schema v3, Non-Destructive `MIGRATION_2_3` & v2/v3 Backup Compatibility

**Status:** Completed & Tested on `dev`

- **Room Schema v3 & Non-Destructive Migration (`:core-database`):**
  - Exported `core-database/schemas/com.cashflow.core.database.CashFlowDatabase/3.json` alongside preserved `1.json` and `2.json` and bumped `CashFlowDatabase.SCHEMA_VERSION = 3`.
  - Implemented explicit non-destructive `DatabaseMigrations.MIGRATION_2_3` preserving all existing v2 user accounts, transactions, SMS audit records, balance snapshots, budgets, goals, and hash-chained `security_events`.
  - Added `ignored_account_references` table (`IgnoredAccountReferenceEntity`, `IgnoredAccountReferenceDao`, `RoomIgnoredAccountReferenceRepository`) with unique `(canonical_institution_key, masked_number, account_type)` index.
  - Added 3 default loan categories (`CAT_LOAN_INTEREST`, `CAT_LOAN_PRINCIPAL`, `CAT_LOAN_DISBURSEMENT`) in `DatabaseSeeder` with defensive FK-safe alias seeding.
- **Domain Model & Enum Extensions (`:core`):**
  - Extended `AccountType` with `BANK` and `LOAN` (`isBankAccount`, `isLiability`), added `AccountOwnershipStatus`, `FinancialMessageCategory`, and `SmsSourceChannel`, and extended `TransactionType` (`LOAN_DISBURSEMENT`, `LOAN_REPAYMENT`), `SmsClassificationOutcome`, `ClarificationPromptReason`, and `SecurityEventType` (`SMS_IMPORTED_DATA_DELETED`).
  - Extended `Account` (ownership/auto-created status, `canonicalInstitutionKey`, credit card `availableCreditLimitMinor` / `creditCardOutstandingMinor`, loan principal/rate/EMI fields), `FinancialTransaction` (counterparty, matched contact, UPI narration, user note, principal/interest split, detected account hint, `messageCategory`), and `SmsMessageRecord` (`messageCategory`, `sourceChannel`) with backward-compatible defaults.
- **Backward-Compatible `.cfbk` Backup & Restore (`:core`, `:core-security`, `:core-database`):**
  - Updated `CashFlowBackupSnapshot` (`schemaVersion = 3`, `ignoredAccountReferences`), `RoomBackupSnapshotStore`, and `EncryptedBackupEngine` (`MAX_SUPPORTED_SCHEMA_VERSION = 3`, `ignoreUnknownKeys = true`) while preserving exact 14-key v2 manifest verification for legacy v2 `.cfbk` archives.
- **Tests Run & Remaining Phases:**
  - Added `DatabaseMigration2To3Test` (2 tests: realistic v2->v3 data/schema validation + full 1->2->3 chain) and expanded `BackupAndExportSecurityTest` (+2 tests: full v3 round-trip + authentic stripped legacy v2 `.cfbk` restore into v3 DB).
  - Verified **178/178 tests passing across 51 suites** with 0 Kotlin warnings.
  - **Remaining Overhaul Phases:** Phase 2 (Unified Indian Financial Classifier & Extraction Engine), Phase 3 (Account Deduplication, Confirmation & Loan/CC Modeling), Phase 4 (Counterparty, Contacts & Narration/Notes), Phase 5 (Transaction/Account Editing & SMS Data Purge), Phase 6 (Dashboard/Analytics/Insights & UI/UX Polish), Phase 7 (End-to-End Integration & Release Verification).
  - **Known Limitations:** New Phase 1 columns and `ignored_account_references` are persisted and backed up, while classifier population, account confirmation UI, and SMS-imported data deletion workflows land in Phases 2–5.

---

## Overhaul Phase 2 — Unified Indian Financial Classifier & Extraction Engine

**Status:** Completed & Tested on `dev`

- **Single Centralized Classifier & Extractor (`:core`):**
  - Implemented `FinancialMessageClassifier` as the single deterministic classification authority shared by BOTH live `NotificationListenerService` capture (`NotificationAlertNormalizer`) and historical `READ_SMS` inbox import (`HistoricalSmsInboxScanner` -> `SmsParsingEngine`), removing duplicated rejection regexes from `SmsPreFilter`.
  - Enforced strict rejection precedence before any settled transaction parsing:
    1. `OTP_AUTH` (OTPs with monetary amounts, 3DS, HSP, SafeKey, approval/secret/login codes, "don't share", expiry windows, "use NNNN to approve", with guard so `"failed due to invalid MPIN"` stays `FAILED_DECLINED_PAYMENT`).
    2. `FAILED_DECLINED_PAYMENT` (declined, insufficient funds/balance, bounced NACH, limit exceeded, future-reversal disclaimers `"if debited, will be reversed"`, while allowing genuine settled auto-reversals/refunds).
    3. `LOAN_ADVERTISEMENT` (TRAI DLT `-P` senders + loan/EMI keywords, `"credited in 2 mins"`, `"disbursed in 5 mins"`, `"pre-approved loan"`, `"EMI starting at / of Rs X/mo"`, `"SmartEMI / convert to EMI"`, `"credit line up to"`, evaluated strictly BEFORE settled verbs).
    4. `PROMOTIONAL_MARKETING` (all TRAI DLT `-P` promotional senders, cashback/voucher/card-upgrade/limit-increase/scratch-card/refer-and-earn promos).
    5. `BILL_REMINDER` & `STATEMENT_IGNORED` (RBI 24-hour e-Mandate pre-debit notifications `"will be auto-debited"` / `"scheduled to be debited"`, credit card statements `"statement generated"` / `"Total Amount Due"`, bill due reminders, UPI collect requests — with settled CC payment confirmation guard).
    6. `MANDATE_OR_INFO_NOTICE` (UPI/e-Mandate created/paused/revoked, monthly spend summaries/digests, card dispatch, KYC, credit limit revisions).
    7. `BALANCE_ALERT` (bank balance-only and credit-card available-limit-only alerts — never fabricating transactions).
    8. Non-financial messages that merely contain a monetary amount (order shipment, delivery, ticket fare, chat) are strictly rejected as `UNPARSED`.
  - Implemented `FinancialMessageExtractor` and upgraded `SmsAmountAndDateExtractor` + `SmsSenderClassifier`:
    - Preserves TRAI DLT category tags (`-T`, `-S`, `-P`, `-G`), emits `canonicalInstitutionKey`, and recognizes major Indian NBFC/digital lenders.
    - Multi-amount disambiguation separating primary transaction amount from bank `Avl Bal`, credit card `Avl Lmt` (`availableCreditLimitMinor` — never polluting bank balance snapshots), `Total Due` / `Min Due`, secondary fees/GST/cashback, and loan EMI `principalMinor` / `interestMinor`.
    - Subject vs beneficiary account mask separation (owner's account vs `to beneficiary A/c XX9988`, regardless of order, and never promoting a beneficiary-only mask to the owner's account).
    - Credit card purchase vs repayment classification (handling both bank-debit leg and card-credit receipt leg as `CREDIT_CARD_PAYMENT`, never `INCOME`), loan disbursement (`LOAN_DISBURSEMENT`), loan EMI/prepayment (`EMI` / `LOAN_REPAYMENT`), refunds/reversals, and UPI narration/remarks extraction (`Remarks:`, quoted notes, NPCI slash trailing remarks).
- **Pipeline & Channel Propagation (`:core`, `:feature-sms`):**
  - Propagated `SmsSourceChannel` (`SMS_INBOX`, `NOTIFICATION_SMS`, `NOTIFICATION_UPI`, `NOTIFICATION_BANK`) through `NotificationAlertNormalizer`, `RawSmsInput`, `SealedSmsPayload`, `CashFlowNotificationListenerService`, and `DefaultSmsPipelineProcessor`.
  - Persisted `messageCategory`, `sourceChannel`, `counterpartyName`, `upiNarration`, `principalMinor`, `interestMinor`, and `detectedAccountHint` into Room entities and bumped `SmsParsingEngine.PARSER_VERSION = 2`.
- **Tests Run & Remaining Phases:**
  - Added `FinancialMessageClassifierCorpusTest` (13 test groups covering OTPs/3DS/HSP, failed/declined, loan ads, promos/DLT `-P`, RBI pre-debit notices, statements/bill reminders, mandate notices, non-financial amounts, balance/limit alerts, multi-amount disambiguation, subject vs beneficiary masks, CC purchase vs both repayment legs, loan disbursement/EMI/refunds/reversals, UPI remarks, missing-info edge cases, and live-notification vs historical-SMS parity) and updated `SmsParsingEngineTest`.
  - Verified **191/191 tests passing across 52 suites** with 0 Kotlin compiler warnings.
  - **Remaining Overhaul Phases:** Phase 3 (Account Deduplication, Confirmation & Loan/CC Modeling), Phase 4 (Counterparty, Contacts & Narration/Notes), Phase 5 (Transaction/Account Editing & SMS Data Purge), Phase 6 (Dashboard/Analytics/Insights & UI/UX Polish), Phase 7 (End-to-End Integration & Release Verification).
  - **Known Limitations:** Credit card `availableCreditLimitMinor` is now extracted cleanly without polluting bank `lastReportedBalanceMinor`, while updating credit card limit/outstanding balances and preventing silent auto-creation of unconfirmed accounts land in Phases 3–4; optional local Contacts matching and manual note editing land in Phases 5–6.

---

## Overhaul Phase 3 — Ledger Accounting Accuracy, Credit Card & Loan Modeling, Transfers & Cross-Channel Dedup

**Status:** Completed & Tested on `dev`

- **Strict P&L Accounting Rules (`:core` — `FinancialSummaryCalculator`, `FinancialInsightsEngine`):**
  - Eliminated credit card bill-payment double counting: card-side `CREDIT` settlements are always excluded (never counted as income or negative expense), and bank-side `DEBIT` settlements default to excluded unless explicitly linked to a card with `trackCardPurchasesIndividually == false`.
  - Enforced loan accounting invariants: `LOAN_DISBURSEMENT` never inflates income (tracked in `loanDisbursementInflow`), and `LOAN_REPAYMENT` / `EMI` counts only `interestMinor` as operating expense when split (while routing `principalMinor` to `loanPrincipalRepaymentOutflow` and never double-counting loan-ledger `CREDIT` legs).
  - Routed `INVESTMENT` credits to `investmentInflow` instead of operating income.
  - Added safe refund/reversal netting (`netExpenses` safely clamped at `>= 0` with overflow tracked in `excessRefundCredit` while preserving `netCashFlow = grossIncome - netExpenses + excessRefundCredit`) and exposed `verifiedTransactionCount`, `pendingClarificationCount`, `pendingClarificationExpenseTotal`, `uncategorizedExpenseTotal`, and `uncategorizedTransactionCount`.
- **Liability-Aware Reconciliation & Authoritative Balance Recomputation (`:core`, `:feature-accounts`, `:feature-transactions`, `:feature-clarification`, `:feature-sms`):**
  - Upgraded `AccountBalanceReconciler` with `isLiabilityAccount(AccountType)` for `CREDIT_CARD` and `LOAN`: computes `outstandingLiability`, signed `calculatedBalance = -rawLiability`, separate `availableCreditLimit` (never summed into cash or net worth), and loan `totalPrincipalRepaid` / `totalInterestPaid`.
  - Added `AccountBalanceReconciler.reconcileAndPersistAccountBalance(...)` and replaced incremental `applyBalanceDelta` mutations across `TransactionManagementUseCase`, `ClarificationResolutionUseCase`, and `DefaultSmsPipelineProcessor` so every insert, edit, delete, ignore, and SMS ingestion recomputes balances authoritatively from persisted ledger rows.
  - Upgraded `AccountManagementUseCase.summarizePortfolio` (`totalAssets`, `totalLiabilities`, `netWorth`, `totalAvailableCreditLimit`) excluding `UNASSIGNED_SYSTEM` and archived accounts while keeping available credit limits strictly separate from net worth.
  - Added paired two-legged manual transaction creation/editing/deletion in `TransactionManagementUseCase` for `INTERNAL_TRANSFER`, `CREDIT_CARD_PAYMENT`, `LOAN_REPAYMENT`/`EMI` (with `principalInput` / `interestInput` split), and `LOAN_DISBURSEMENT`.
- **Transfer, Settlement & Cross-Channel Dedup (`:core` — `TransferAndSettlementMatcher`, `TransactionClassificationEngine`, `DeduplicationEngine`):**
  - Widened `INTERNAL_TRANSFER_WINDOW_MS` to ±24h (covering delayed NEFT/IMPS settlements), added exact UTR pairing, own-account beneficiary mask matching, unpaired CC repayment handling on both bank-debit and card-credit legs, and `TransferSettlementMatch.LoanSettlement` for loan disbursements & repayments while excluding `UNASSIGNED_SYSTEM` accounts.
  - Upgraded `DeduplicationEngine` with ±5-minute `CROSS_CHANNEL_WINDOW_MS` SMS + UPI push merging (VPA local-part, token overlap, and aggregator-aware matching), strict distinct-UTR non-collapse protection, and complementary field merging (`counterpartyName`, `upiNarration`, `principalMinor`, `interestMinor`, `messageCategory`).
- **Tests Run & Remaining Phases:**
  - Added `LedgerAccuracyAndLiabilityTest` (5 comprehensive unit tests in `:core`) and `Phase3LedgerIntegrationTest` (end-to-end Room + Robolectric integration test in `:app` verifying two-legged transfers, CC purchases/repayments, split loan EMI, net-worth conservation, and paired deletion).
  - Verified **197/197 tests passing across 54 suites** with 0 Kotlin compiler warnings.
  - **Remaining Overhaul Phases:** Phase 4 (Account Identity Resolution, Pending Confirmation & Atomic Account Merge), Phase 5 (Counterparty, Contacts & Narration/Notes), Phase 6 (Dashboard/Analytics/Insights & Transaction/Account UX), Phase 7 (SMS-Imported Data Purge & End-to-End Release Verification).
  - **Known Limitations:** Automatic SMS account matching still uses legacy creation until Phase 4 introduces `AccountIdentityResolver`, hidden `acc_unassigned_inbox` staging, ownership confirmation actions, and atomic `mergeAccounts`.

---

## Overhaul Phase 4 — Account Identity Resolution, Pending Ownership Confirmation & Atomic Account Merge

**Status:** Completed & Tested on `dev`

- **Canonical Institution Normalization & Deterministic Account Identity Resolver (`:core` — `SmsSenderClassifier`, `AccountIdentityResolver`):**
  - Expanded `SmsSenderClassifier.canonicalizeInstitutionKey(...)` with canonical Indian bank, card, lender, and wallet aliases (e.g., `"HDFC"`, `"HDFC Bank"`, `"HDFCBK"`, `"HDFC Bank MobileBanking"` → `"hdfc_bank"`; `"SBI"`, `"State Bank of India"`, `"SBIINB"`, `"YONO SBI"` → `"sbi"`; `"SBI Card"` → `"sbi_card"`; `"ICICI"`, `"ICICI Bank"`, `"iMobile"` → `"icici_bank"`).
  - Added pure-Kotlin `AccountIdentityResolver` with `AccountMatchClass` (`BANK` grouping `BANK`/`SAVINGS`/`SALARY`/`UPI_LINKED`, while keeping `CREDIT_CARD`, `LOAN`, `WALLET`, `CASH`, and `CUSTOM` isolated) and a strict deterministic resolution hierarchy:
    1. Exact `(canonicalInstitutionKey, exact4DigitMask, compatibleClass)` match against active `CONFIRMED` accounts.
    2. Unique exact 4-digit mask in compatible class (for accounts created before institution metadata was entered).
    3. Unique `canonicalInstitutionKey` in compatible class **only** when the incoming alert omits an account mask (preventing sibling accounts or beneficiary masks from ever collapsing onto an owned account).
    4. Check `ignored_account_references` → `SuppressedIgnored` without creating accounts, transactions, or clarifications.
    5. Otherwise `UnconfirmedNeedsStaging` on hidden system account `acc_unassigned_inbox` (`AccountOwnershipStatus.UNASSIGNED_SYSTEM`) with `detectedAccountHint` and `ClarificationPromptReason.CONFIRM_ACCOUNT_OWNERSHIP`.
- **Zero Auto-Created Accounts & Hidden Staging Inbox (`:core-database`, `:feature-sms`):**
  - Updated `AccountDao.observeActive()` and `AccountDao.observeAll()` to exclude `ownership_status = 'UNASSIGNED_SYSTEM'` so staged alerts never appear in visible account lists or pollute portfolio net worth, while `getAll()` / `getById()` remain intact for internal pipeline and backup routines.
  - Replaced legacy `resolveOrCreateAccount` in `DefaultSmsPipelineProcessor` with `AccountIdentityResolver.resolve(...)`: unrecognized accounts never silently create confirmed accounts; balance-only alerts for unknown accounts are safely ignored; unrecognized transactions stage in `acc_unassigned_inbox` with `VerificationStatus.PENDING_CLARIFICATION` and an actionable `CONFIRM_ACCOUNT_OWNERSHIP` prompt.
- **Atomic 6-Table Account Merge & Ownership Confirmation Flows (`:core`, `:core-database`, `:feature-accounts`, `:feature-clarification`):**
  - Added `AccountMaintenanceDao` and `RoomAccountMaintenanceStore` (`db.withTransaction { ... }`) implementing atomic `mergeAccountsAtomic` across `transactions.account_id`, `transactions.counterparty_account_id` (nulling self-references first), `balance_snapshots`, `subscriptions`, `recurring_payment_patterns`, and `financial_goals`, while backfilling missing metadata on the target, recomputing authoritative balances via `AccountBalanceReconciler`, and deleting the source cleanly without FK errors.
  - Added `reassignStagedTransactionsAtomic` for atomic staging-to-account promotion and metadata backfill.
  - Implemented all 3 ownership confirmation actions in both `AccountManagementUseCase` and `ClarificationResolutionUseCase`:
    1. **Link to existing account** (reassigns all matching staged transactions, backfills missing institution/mask, reconciles balances).
    2. **Add as new account** (creates a `CONFIRMED` Bank, Credit Card, Loan, Wallet, Cash, or Custom account, moves staged transactions, reconciles balances).
    3. **Not my account** (marks staged transactions `IGNORED`, persists in `ignored_account_references` to suppress future alerts cleanly).
  - Updated `AccountsFeature` and `AccountViewModels` with Net Worth / Assets / Liabilities / Available Credit Limit portfolio summary, Pending Account Confirmation banner & sheet, `LOAN` & `WALLET` creation/editing, credit card outstanding + available limit display, and "Merge duplicate account" flow on `AccountDetailScreen`.
  - Updated `ClarificationFeature` and `ClarificationViewModels` with dedicated `CONFIRM_ACCOUNT_OWNERSHIP` cards and resolution sheet supporting all 3 actions.
- **Tests Run & Remaining Phases:**
  - Added `AccountIdentityResolverTest` (7 pure JVM unit tests in `:core`) and `AccountIdentityAndMergeTest` (7 full Room + Robolectric integration tests in `:app` verifying zero duplicates across aliases/types, beneficiary-mask isolation, hidden staging + credit card confirmation, linking to existing account with metadata backfill, ignoring unowned references + future alert suppression, atomic 6-table merge with self-counterparty nulling, and loan/portfolio liability reporting).
  - Verified **211/211 tests passing across 56 suites** with 0 Kotlin compiler warnings.
  - **Remaining Overhaul Phases:** Phase 5 (Counterparty, Contacts & Narration/Notes), Phase 6 (Dashboard/Analytics/Insights & Transaction/Account UX), Phase 7 (SMS-Imported Data Purge & End-to-End Release Verification).

---

## Verified Automated Test Results (Latest Run on `dev`)

Command executed: `./gradlew :app:processReleaseMainManifest assembleDebug testDebugUnitTest :core:test --rerun-tasks --console=plain`  
Result: **BUILD SUCCESSFUL — 211/211 tests passed, 0 failed, 0 errors, 0 skipped, 0 Kotlin compiler warnings.**

---

## Live Capture Hotfix — Real-Device Notification Listener, DropBox Drain Stability & P2P/SBI Parsing

**Status:** Completed & Tested (`5f07a18` on `dev`)

### Implemented & Verified
- **Fixed `collectLatest` Drain Cancellation on Every Tap (`CashFlowApplication.kt`):** Mapped `vaultSessionManager.sessionState` to coarse lifecycle phases with `.distinctUntilChanged()` so `MainActivity.onUserInteraction()` -> `recordUserActivity()` never cancels `seedIfNeeded` or `intakeDropBoxDrainCoordinator.drainIfUnlocked()`; added `ProcessLifecycleOwner` foreground-resume drain when unlocked.
- **Richer Notification Extraction & Immediate Drain (`CashFlowNotificationListenerService.kt`, `NotificationAlertNormalizer.kt`, `FinancialNotificationSources.kt`):** Added `MessagingStyle` (`EXTRA_MESSAGES`) and `InboxStyle` (`EXTRA_TEXT_LINES`) text extraction, `onListenerConnected`/`onListenerDisconnected` + `requestRebind` + `isListenerConnected: StateFlow<Boolean>`, immediate in-process `drainIfUnlocked` after sealing while unlocked, dynamic default SMS app package resolution (`Settings.Secure` / `PackageManager.resolveActivity`, zero `Telephony.Sms` usage), expanded OEM SMS & Indian bank/UPI allowlists, and preservation of action-summary titles (`Payment Successful`, `Money Received`).
- **Real-Device Bank/UPI Parser Improvements (`SmsAmountAndDateExtractor.kt`, `FinancialMessageClassifier.kt`, `FinancialMessageExtractor.kt`):** Added bare bank-verb amount fallback (`credited by 10.0`), incoming P2P credit direction (`paid you`, `sent you`, `transferred to you`), `refno` merchant terminator, and multi-match merchant scanning.

---

## Overhaul Phase 5 — Optional Local Contact Matching, Counterparty Display & UPI Narration / User Notes

**Status:** Completed & Tested (`1a48fba` on `dev`)

### Implemented & Verified
- **Pure-Kotlin Contact Matcher (`ContactMatcher.kt`):** Indian 10-digit phone normalization (`+91`/`0` stripping), phone extraction from UPI VPAs (`9876543210@ybl`), exact normalized name matching, unambiguous multi-token name matching, and commercial brand/aggregator exclusion.
- **Strictly Opt-In Local Android Lookup (`AndroidLocalContactsLookup.kt`, `AppPreferences.kt`, `SharedPrefsAppPreferencesStore.kt`, `NotificationAndPrivacyFeature.kt`):** Read-only `ContactsContract` lookup gated by BOTH user opt-in toggle (`contactMatchingEnabled`, default `false`) AND runtime `READ_CONTACTS` permission (never requested on launch).
- **Pipeline, Transaction & Clarification Display (`SmsPipelineProcessor.kt`, `TransactionViewModels.kt`, `TransactionsFeature.kt`, `ClarificationViewModels.kt`, `ClarificationFeature.kt`):** Populates `matchedContactName` and preserves `upiNarration` across new and cross-channel merged entries; surfaces `matchedContactName ?: counterpartyName ?: recipientName ?: rawMerchantText`, editable `userNote`, read-only `upiNarration`, paired 2-legged transfer/CC/EMI/loan counterparty account picker (excluding `UNASSIGNED_SYSTEM`), and loan principal/interest split inputs.
- **Automated Tests:** `ContactMatcherTest` (5 unit tests) + `Phase5CounterpartyAndContactsTest` (2 Room + Robolectric integration tests).

---

## Overhaul Phase 6 — Dashboard & Insights Portfolio Net Worth, Liabilities & Counterparty UX

**Status:** Completed & Tested (`f32a1be` on `dev`)

### Implemented & Verified
- **Shared Portfolio Net Worth Aggregation (`AccountBalanceReconciler.summarizePortfolio`, `FinancialInsightsEngine.kt`):** Added `PortfolioNetWorthSummary` (`totalAssets`, `totalLiabilities`, `netWorth`, `totalAvailableCreditLimit`, `ownedAccountCount`) excluding archived and hidden `UNASSIGNED_SYSTEM` staging accounts and never adding credit limits to cash assets or net worth; added `pendingAccountConfirmationsCount`.
- **Dashboard & Insights UX (`DashboardFeature.kt`, `InsightsFeature.kt`, `AccountsFeature.kt`):** Added Portfolio Net Worth / Assets / Liabilities / Available Credit Limit cards to Dashboard and Insights, fixed `activeAccountCount` to exclude `UNASSIGNED_SYSTEM`, filtered `IGNORED` entries from Recent Transactions, surfaced pending account confirmations in the Dashboard review banner, added Refunds Netted / Loan Principal Repaid / Investments / Uncategorized Spend rows in Insights, and updated Recent & Account Detail transaction rows to prefer `matchedContactName ?: counterpartyName ?: recipientName` with note/UPI remark preview.
- **Automated Tests:** Extended `FinancialInsightsEngineTest`, `DashboardFeatureTest`, and `InsightsFeatureTest` (+3 integration/domain tests).

---

## Overhaul Phase 7 — Selective Atomic SMS-Imported Data Purge & End-to-End Release Verification

**Status:** Completed & Tested (`dev`)

### Implemented & Verified
- **Atomic Selective SMS Data Purge (`SmsDataPurgeStore`, `RoomSmsDataPurgeStore`, `AccountMaintenanceDao`, `DatabaseModule`):** Runs inside a single Room `withTransaction` to unlink manual references to deleted SMS transactions, delete SMS-linked `pending_clarifications`, delete `SMS_AUTO`/`SMS_IMPORT` transactions, delete `SMS_REPORTED` balance snapshots, delete `sms_processing_history` and `sms_messages`, and authoritatively recompute every remaining account's `calculatedBalanceMinor`, credit card outstanding/available limit, and `lastReportedBalanceMinor` from remaining manual records/snapshots — while preserving 100% of manual transactions, accounts, categories, budgets, financial goals, subscriptions, and custom merchant rules.
- **Re-Auth Gated Privacy & Data UI (`NotificationAndPrivacyFeature.kt`):** Added **"Clear Imported SMS & Alert Data"** card in `PrivacyAndDataManagementScreen` gated behind `vaultSessionManager.isReauthFresh()` + explicit confirmation dialog + security audit logging (`USER_CONFIRMED_SMS_DATA_PURGE`).
- **End-to-End Release Verification (`Phase7SmsPurgeAndReleaseVerificationTest`):** Verified atomic purge preservation/reconciliation + stale re-auth refusal, and executed full `--rerun-tasks` build + test run across all 16 modules with 0 failures and 0 Kotlin warnings.

---

## Latest Full Verification Summary (`./gradlew :app:processReleaseMainManifest assembleDebug testDebugUnitTest :core:test --rerun-tasks`)

| Module | Test Suite | Passed | Failed |
| --- | --- | ---: | ---: |
| `:app` | `com.cashflow.app.AccountIdentityAndMergeTest` | 7 | 0 |
| `:app` | `com.cashflow.app.CashFlowEndToEndLifecycleTest` | 2 | 0 |
| `:app` | `com.cashflow.app.ManifestSecurityVerificationTest` | 5 | 0 |
| `:app` | `com.cashflow.app.NotificationAndBackgroundWorkerTest` | 6 | 0 |
| `:app` | `com.cashflow.app.Phase18DataIntegrityIntegrationTest` | 3 | 0 |
| `:app` | `com.cashflow.app.Phase19ReliabilityAndScaleTest` | 4 | 0 |
| `:app` | `com.cashflow.app.Phase21OfflineAndBackupVerificationTest` | 6 | 0 |
| `:app` | `com.cashflow.app.Phase3LedgerIntegrationTest` | 1 | 0 |
| `:app` | `com.cashflow.app.Phase7SmsPurgeAndReleaseVerificationTest` | 2 | 0 |
| `:core` | `com.cashflow.core.backup.BackupExportGeneratorsTest` | 2 | 0 |
| `:core` | `com.cashflow.core.error.AppResultTest` | 2 | 0 |
| `:core` | `com.cashflow.core.finance.AccountBalanceReconcilerTest` | 2 | 0 |
| `:core` | `com.cashflow.core.finance.BudgetAndGoalCalculatorTest` | 2 | 0 |
| `:core` | `com.cashflow.core.finance.FinancialEdgeCasesTest` | 3 | 0 |
| `:core` | `com.cashflow.core.finance.FinancialInsightsEngineTest` | 2 | 0 |
| `:core` | `com.cashflow.core.finance.FinancialSummaryCalculatorTest` | 3 | 0 |
| `:core` | `com.cashflow.core.finance.LedgerAccuracyAndLiabilityTest` | 5 | 0 |
| `:core` | `com.cashflow.core.finance.Phase18FinancialAccuracyTest` | 4 | 0 |
| `:core` | `com.cashflow.core.finance.Phase19PerformanceStressTest` | 2 | 0 |
| `:core` | `com.cashflow.core.intelligence.AccountIdentityResolverTest` | 7 | 0 |
| `:core` | `com.cashflow.core.intelligence.ContactMatcherTest` | 5 | 0 |
| `:core` | `com.cashflow.core.intelligence.SubscriptionDetectionEngineTest` | 3 | 0 |
| `:core` | `com.cashflow.core.intelligence.TransactionIntelligenceTest` | 5 | 0 |
| `:core` | `com.cashflow.core.logging.SafeLoggerTest` | 2 | 0 |
| `:core` | `com.cashflow.core.money.MoneyTest` | 5 | 0 |
| `:core` | `com.cashflow.core.security.PinPolicyAndAuditChainTest` | 2 | 0 |
| `:core` | `com.cashflow.core.sms.FinancialMessageClassifierCorpusTest` | 13 | 0 |
| `:core` | `com.cashflow.core.sms.NotificationAccessAndFilterTest` | 11 | 0 |
| `:core` | `com.cashflow.core.sms.ReadSmsAndHistoricalRangeTest` | 4 | 0 |
| `:core` | `com.cashflow.core.sms.SmsParsingEngineTest` | 4 | 0 |
| `:core` | `com.cashflow.core.time.CashFlowDateFormatterTest` | 5 | 0 |
| `:core-database` | `com.cashflow.core.database.CashFlowDatabaseTest` | 4 | 0 |
| `:core-database` | `com.cashflow.core.database.DatabaseMigration1To2Test` | 1 | 0 |
| `:core-database` | `com.cashflow.core.database.DatabaseMigration2To3Test` | 2 | 0 |
| `:core-database` | `com.cashflow.core.database.FinancialDataModelAndRepositoryTest` | 3 | 0 |
| `:core-database` | `com.cashflow.core.database.SecurityEventAuditPersistenceTest` | 1 | 0 |
| `:core-design-system` | `com.cashflow.core.designsystem.DesignSystemAccessibilityAndTokensTest` | 3 | 0 |
| `:core-security` | `com.cashflow.core.security.Argon2idPasswordKdfTest` | 2 | 0 |
| `:core-security` | `com.cashflow.core.security.CryptoPrimitivesSecurityTest` | 5 | 0 |
| `:core-security` | `com.cashflow.core.security.HardeningMasvsTest` | 4 | 0 |
| `:core-security` | `com.cashflow.core.security.Phase17SecurityHardeningRegressionTest` | 6 | 0 |
| `:core-security` | `com.cashflow.core.security.VaultManagerMasvsSecurityTest` | 6 | 0 |
| `:core-security` | `com.cashflow.core.security.VaultSessionManagerTest` | 2 | 0 |
| `:core-ui` | `com.cashflow.core.ui.ChartAndUiFormattingTest` | 2 | 0 |
| `:feature-accounts` | `com.cashflow.feature.accounts.AccountManagementTest` | 4 | 0 |
| `:feature-authentication` | `com.cashflow.feature.authentication.AuthenticationViewModelsTest` | 3 | 0 |
| `:feature-backup` | `com.cashflow.feature.backup.BackupAndExportSecurityTest` | 6 | 0 |
| `:feature-clarification` | `com.cashflow.feature.clarification.SmartTransactionAssistantTest` | 6 | 0 |
| `:feature-dashboard` | `com.cashflow.feature.dashboard.DashboardFeatureTest` | 2 | 0 |
| `:feature-insights` | `com.cashflow.feature.insights.BudgetsAndGoalsFeatureTest` | 3 | 0 |
| `:feature-insights` | `com.cashflow.feature.insights.InsightsFeatureTest` | 2 | 0 |
| `:feature-settings` | `com.cashflow.feature.settings.SettingsFeatureTest` | 5 | 0 |
| `:feature-sms` | `com.cashflow.feature.sms.HistoricalSmsInboxImportTest` | 3 | 0 |
| `:feature-sms` | `com.cashflow.feature.sms.NotificationListenerPipelineTest` | 4 | 0 |
| `:feature-sms` | `com.cashflow.feature.sms.Phase5CounterpartyAndContactsTest` | 2 | 0 |
| `:feature-sms` | `com.cashflow.feature.sms.SmsEndToEndIntelligencePipelineTest` | 3 | 0 |
| `:feature-sms` | `com.cashflow.feature.sms.SmsIngestionAndReceiverTest` | 3 | 0 |
| `:feature-subscriptions` | `com.cashflow.feature.subscriptions.SubscriptionFeatureTest` | 3 | 0 |
| `:feature-transactions` | `com.cashflow.feature.transactions.TransactionManagementTest` | 6 | 0 |
| **Total** | **59 test suites** | **225** | **0** |

---

## Known Gaps & Device-Level Verification Deferred

All 225 automated tests above are verified on headless JVM and Robolectric (`:core:test` and `testDebugUnitTest`). The following device-level instrumentation checks (`connectedDebugAndroidTest`) cannot execute without an Android emulator or physical device and remain to be verified on target hardware:

1. **Hardware StrongBox / TEE `AndroidKeyStore` (`AndroidKeystoreKeyManager`):** Unit tests exercise the full vault protocol via `InMemoryKeystoreProvider` with real JCA AES-256-GCM/HMAC-SHA256 primitives; hardware StrongBox fallback and real biometric enrollment invalidation require an Android device/emulator.
2. **Real `BiometricPrompt` + `CryptoObject` UI (`BiometricAuthHelper`):** Compiled and wired to `FragmentActivity`, requires emulator/device biometric hardware to exercise interactively.
3. **SQLCipher Native `.so` Encryption & `PRAGMA rekey` Runtime:** `CashFlowDatabaseTest` and `SecurityEventAuditPersistenceTest` validate Room schema, DAOs, and audit hash chaining using Robolectric's SQLite driver; native SQLCipher file encryption and `PRAGMA rekey` require Android ABI execution (`connectedDebugAndroidTest`).
4. **Compose UI Pixel / Accessibility / TalkBack Instrumentation Tests:** All 25 screens, ViewModels, navigation routes, and Canvas charts compile cleanly and have ViewModel/use-case coverage, while interactive Jetpack Compose UI instrumentation tests (`createAndroidComposeRule`), screen-reader traversal, and light/dark visual rendering verification require an Android emulator or physical device.
5. **Permanent Release Keystore Provisioning (GitHub Actions Secrets):** `CASHFLOW_EXPECTED_CERT_SHA256` pinning is wired into `CashFlowApplication` and auto-derived in `.github/workflows/release.yml`; the repository owner still needs to generate a permanent local release keystore and configure the 4 signing secrets (`CASHFLOW_KEYSTORE_BASE64`, `CASHFLOW_KEYSTORE_PASSWORD`, `CASHFLOW_KEY_ALIAS`, `CASHFLOW_KEY_PASSWORD`) before publishing the first signed GitHub Release.
