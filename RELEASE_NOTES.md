# CashFlow v1.0.0-rc18

CashFlow is an offline-first, privacy-focused personal finance manager for Android. Every transaction, account, budget, goal, subscription, and audit event stays exclusively on your device inside an AES-256 encrypted SQLCipher vault.

## What's new in rc18

Signed release of the combined tip: review-finding fixes + txn/accounts nav UI (PR #8). The `v1.0.0-rc17` tag marked the same combine for docs; **rc18** is the published signed APK/AAB for that tip (plus this version bump).

- **Review fixes:** Custom account types now place correctly in Net Worth / Bank & Cash / Liabilities / Investments; empty holdings no longer wipe investment ledgers; SMS↔UPI merges prefer bank over wallet when both accounts are confirmed; expense edit clears ineligible payment sources; leftover phone screen-lock unlock is auto-disabled; pinned signing cert mismatches fail closed; budget alerts key by budget period; release workflow verifies keystore vs pinned cert and APK digest.
- **Transactions:** Search height matches Filters; horizontal quick chips (All / Expenses / Income / Transfers / EMI / Credit Card / Needs Review) compose with the advanced filter sheet; SAF export for all or filtered history (CSV / XLSX / PDF).
- **Accounts navigation:** Category tiles open a real `AccountCategoryDetail` route so toolbar and system Back return to Accounts; create-from-category with type preselected; overview and category skeletons.

## Highlights

- **Strictly Offline & Zero SMS Permissions:** Network permissions, `RECEIVE_SMS`, and `READ_SMS` remain stripped. Live bank, card, and UPI capture runs on-device via `NotificationListenerService`.
- **Cryptographic Vault:** Argon2id + StrongBox/TEE mPIN, strong biometric unlock, recovery key. Phone screen lock is not used as CashFlow auth.
- **On-Device Financial Notification Intelligence:** Allowlisted NotificationListenerService with deterministic Indian banking classification.
- **Ledger Accuracy:** Transfers, credit-card repayments, loan workflows, meal allowances, and investment contributions follow validated accounting rules.
- **Encrypted `.cfbk` Backup:** Domain-separated AES-256-GCM backups with schema v7 payment-source eligibility on custom account types.

## Artifacts Included

- `CashFlow-v1.0.0-rc18-release.apk` — Signed (APK Signature Scheme v2 & v3), R8-minified APK (Android 8.0 / API 26+).
- `CashFlow-v1.0.0-rc18-release.aab` — Signed Android App Bundle.
- `SHA256SUMS.txt` — SHA-256 verification checksums.

## Installation & Sideloading Notes

1. Verify `SHA256SUMS.txt` before installing (`sha256sum -c SHA256SUMS.txt`).
2. Play Protect may still prompt for unrecognized sideloads even though CashFlow requests zero SMS/network permissions.
3. Enable **CashFlow Financial Alert Capture** in Notification Access during onboarding (or skip for manual-only mode). On Android 13+ sideloads, allow restricted settings first if needed.
4. See [`docs/RELEASE_AND_INSTALL.md`](docs/RELEASE_AND_INSTALL.md).
