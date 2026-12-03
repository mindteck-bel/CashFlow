# CashFlow v1.0.0-rc13

CashFlow is an offline-first, privacy-focused personal finance manager for Android. Every transaction, account, budget, goal, subscription, and audit event stays exclusively on your device inside an AES-256 encrypted SQLCipher vault.

## What's new in rc13

- **Complete UI/UX refinement (Phases 1–7):** Shared design-system primitives plus Home, Transactions, Insights, Subscriptions, and Settings polish.
- **Home:** Single-row period selector (`Kind ▼` + range + prev/next) and a cleaner Net Savings hero.
- **Transactions:** Compact filter bottom sheet with full account/category pickers; denser ledger rows that keep amounts on one line.
- **Insights:** Uses the same financial period engine as Home; extreme percentage takeaways are capped so titles stay readable.
- **Subscriptions & Settings:** Shared list/settings rows, MoneyText amounts, and calmer chip grouping.

## Highlights

- **Strictly Offline & Zero SMS Permissions:** Network permissions, `RECEIVE_SMS`, and `READ_SMS` remain stripped. Live bank, card, and UPI capture runs on-device via `NotificationListenerService`.
- **4-Slot Cryptographic Vault:** Argon2id + StrongBox/TEE PIN/passphrase, biometric unlock, recovery key.
- **On-Device Financial Notification Intelligence:** Allowlisted NotificationListenerService with deterministic Indian banking classification.
- **Ledger Accuracy:** Transfers, credit-card repayments, loan disbursements/principal, refunds, meal allowances, and investment contributions follow validated accounting rules.
- **Encrypted `.cfbk` Backup:** Domain-separated AES-256-GCM backups with schema v5 investment tables and v4 restore compatibility.

## Artifacts Included

- `CashFlow-v1.0.0-rc13-release.apk` — Signed (APK Signature Scheme v2 & v3), R8-minified APK (Android 8.0 / API 26+).
- `CashFlow-v1.0.0-rc13-release.aab` — Signed Android App Bundle.
- `SHA256SUMS.txt` — SHA-256 verification checksums.

## Installation & Sideloading Notes

1. Verify `SHA256SUMS.txt` before installing (`sha256sum -c SHA256SUMS.txt`).
2. Play Protect may still prompt for unrecognized sideloads even though CashFlow requests zero SMS/network permissions.
3. Enable **CashFlow Financial Alert Capture** in Notification Access during onboarding (or skip for manual-only mode). On Android 13+ sideloads, allow restricted settings first if needed.
4. See [`docs/RELEASE_AND_INSTALL.md`](docs/RELEASE_AND_INSTALL.md).

## Hardware Verification Note

Automated JVM suites plus R8 packaging, `apksigner` v2/v3, and `aapt2` permission audits are verified in CI. StrongBox/TEE, live NotificationListenerService OEM behavior, and TalkBack visual checks should be validated on a physical device before wide rollout.
