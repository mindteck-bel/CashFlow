# CashFlow v1.0.0-rc6

CashFlow is an offline-first, privacy-focused personal finance manager for Android. Every transaction, account, budget, goal, subscription, and audit event stays exclusively on your device inside an AES-256 encrypted SQLCipher vault.

## What's new in rc6

- **Meal / benefit cards:** `MEAL_BENEFIT` accounts with remaining balance tracking; employer allowance credits use `EMPLOYER_BENEFIT` so they do not inflate salary/income totals.
- **Financial obligations:** Schema v4 `financial_obligations` for utility, EMI, credit-card, insurance, and subscription reminders with upcoming/overdue/paid states (Subscriptions UI section + repository).
- **Accounts grouping:** Bank, Credit Cards, Loans, Meal/Benefit, Wallets, Cash sections with relevant balances and outstanding amounts.
- **SMS purge preview:** Confirmation dialog shows how many imported records will be removed before delete; manual data preserved.
- **Compact filters:** Shared segmented / horizontal filter components; Transactions and Insights period controls tightened.
- **Date pickers:** Future dates blocked for transactions and historical filters; still allowed for due dates and obligations.
- **Interactive Insights:** Selectable charts, merchant/contact spend, incomplete-data warnings, and savings opportunity insights.
- **Local PDF & Excel export:** Re-auth gated SAF exports with totals from the validated ledger calculator.
- **Screen capture:** Opt-in Allow Screen Capture (off by default) respecting `FLAG_SECURE`.
- **Login branding:** CashFlow name, tagline “Your money. Your control.”, and Welcome Back unlock UX.

## Highlights

- **Strictly Offline & Zero SMS Permissions:** Network permissions, `RECEIVE_SMS`, and `READ_SMS` remain stripped. Live bank, card, and UPI capture runs on-device via `NotificationListenerService`.
- **4-Slot Cryptographic Vault:** Argon2id + StrongBox/TEE PIN/passphrase, biometric unlock, recovery key.
- **On-Device Financial Notification Intelligence:** Allowlisted NotificationListenerService with deterministic Indian banking classification (OTP / promo / bill reminder / loan ad rejection).
- **Ledger Accuracy:** Transfers, credit-card repayments, loan disbursements/principal, refunds, and meal allowances follow validated accounting rules.
- **Encrypted `.cfbk` Backup:** Domain-separated AES-256-GCM backups with schema v4 obligation support and v3 restore compatibility.

## Artifacts Included

- `CashFlow-v1.0.0-rc6-release.apk` — Signed (APK Signature Scheme v2 & v3), R8-minified APK (Android 8.0 / API 26+).
- `CashFlow-v1.0.0-rc6-release.aab` — Signed Android App Bundle.
- `SHA256SUMS.txt` — SHA-256 verification checksums.

## Installation & Sideloading Notes

1. Verify `SHA256SUMS.txt` before installing (`sha256sum -c SHA256SUMS.txt`).
2. Play Protect may still prompt for unrecognized sideloads even though CashFlow requests zero SMS/network permissions.
3. Enable **CashFlow Financial Alert Capture** in Notification Access during onboarding (or skip for manual-only mode). On Android 13+ sideloads, allow restricted settings first if needed.
4. See [`docs/RELEASE_AND_INSTALL.md`](docs/RELEASE_AND_INSTALL.md).

## Hardware Verification Note

Automated JVM/Robolectric suites (59 suites, 228 tests) plus R8 packaging, `apksigner` v2/v3, and `aapt2` permission audits are verified in CI. StrongBox/TEE, live NotificationListenerService OEM behavior, and TalkBack visual checks should be validated on a physical device before wide rollout.
