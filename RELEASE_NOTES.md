# CashFlow v1.0.0-rc9

CashFlow is an offline-first, privacy-focused personal finance manager for Android. Every transaction, account, budget, goal, subscription, and audit event stays exclusively on your device inside an AES-256 encrypted SQLCipher vault.

## What's new in rc9

- **Complete Account & Investment Management (schema v5):** Banking (including Current, FD, RD), credit & loans (with loan kinds), retirement schemes (EPF/VPF/PPF/NPS/APY/SSY — PRAN stored as NPS field), investments (mutual funds, brokerage, bonds, SGB, gold, F&O), and everyday money.
- **Correct modelling:** SIP is a schedule (not an account type); mutual fund schemes are holdings; F&O has positions/trades with brokerage, charges, and realized P&L; contributions transfer into assets and are not treated as spending.
- **Portfolio overview:** Total assets, liabilities, investment value, retirement savings, bank & cash, card/loan outstanding, and net worth — with clear valuation provenance (manual / statement / cost-only; never invented market prices).
- **Custom account types:** Create, rename, colour, archive without deleting history; system types stay separate.
- **Backup compatibility:** `.cfbk` schemaVersion 5 with empty defaults so v4 backups still restore.

## Highlights

- **Strictly Offline & Zero SMS Permissions:** Network permissions, `RECEIVE_SMS`, and `READ_SMS` remain stripped. Live bank, card, and UPI capture runs on-device via `NotificationListenerService`.
- **4-Slot Cryptographic Vault:** Argon2id + StrongBox/TEE PIN/passphrase, biometric unlock, recovery key.
- **On-Device Financial Notification Intelligence:** Allowlisted NotificationListenerService with deterministic Indian banking classification.
- **Ledger Accuracy:** Transfers, credit-card repayments, loan disbursements/principal, refunds, meal allowances, and investment contributions follow validated accounting rules.
- **Encrypted `.cfbk` Backup:** Domain-separated AES-256-GCM backups with schema v5 investment tables and v4 restore compatibility.

## Artifacts Included

- `CashFlow-v1.0.0-rc9-release.apk` — Signed (APK Signature Scheme v2 & v3), R8-minified APK (Android 8.0 / API 26+).
- `CashFlow-v1.0.0-rc9-release.aab` — Signed Android App Bundle.
- `SHA256SUMS.txt` — SHA-256 verification checksums.

## Installation & Sideloading Notes

1. Verify `SHA256SUMS.txt` before installing (`sha256sum -c SHA256SUMS.txt`).
2. Play Protect may still prompt for unrecognized sideloads even though CashFlow requests zero SMS/network permissions.
3. Enable **CashFlow Financial Alert Capture** in Notification Access during onboarding (or skip for manual-only mode). On Android 13+ sideloads, allow restricted settings first if needed.
4. See [`docs/RELEASE_AND_INSTALL.md`](docs/RELEASE_AND_INSTALL.md).

## Hardware Verification Note

Automated JVM suites plus R8 packaging, `apksigner` v2/v3, and `aapt2` permission audits are verified in CI. StrongBox/TEE, live NotificationListenerService OEM behavior, and TalkBack visual checks should be validated on a physical device before wide rollout.
