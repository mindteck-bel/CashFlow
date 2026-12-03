# CashFlow v1.0.0-rc15

CashFlow is an offline-first, privacy-focused personal finance manager for Android. Every transaction, account, budget, goal, subscription, and audit event stays exclusively on your device inside an AES-256 encrypted SQLCipher vault.

## What's new in rc15

- **Accounts page:** Four expandable groups — Bank & Cash, Meal & Benefit Cards, Credit Cards & Loans, Retirement & Investments — with net worth overview and available credit kept separate from assets.
- **Login:** Fingerprint/face unlock is prominent; phone screen-lock unlock and mPIN show/hide are removed. Biometrics auto-offer once, then fall back to mPIN without nagging.
- **Expense entry:** Only payment-capable accounts appear (bank/cash/card/meal/eligible wallets). Loans, NPS/EPF, and investments stay out of everyday spending selectors unless you opt a custom type in.

## Highlights

- **Strictly Offline & Zero SMS Permissions:** Network permissions, `RECEIVE_SMS`, and `READ_SMS` remain stripped. Live bank, card, and UPI capture runs on-device via `NotificationListenerService`.
- **Cryptographic Vault:** Argon2id + StrongBox/TEE mPIN, strong biometric unlock, recovery key. Phone screen lock is not used as CashFlow auth.
- **On-Device Financial Notification Intelligence:** Allowlisted NotificationListenerService with deterministic Indian banking classification.
- **Ledger Accuracy:** Transfers, credit-card repayments, loan workflows, meal allowances, and investment contributions follow validated accounting rules.
- **Encrypted `.cfbk` Backup:** Domain-separated AES-256-GCM backups with schema v7 payment-source eligibility on custom account types.

## Artifacts Included

- `CashFlow-v1.0.0-rc15-release.apk` — Signed (APK Signature Scheme v2 & v3), R8-minified APK (Android 8.0 / API 26+).
- `CashFlow-v1.0.0-rc15-release.aab` — Signed Android App Bundle.
- `SHA256SUMS.txt` — SHA-256 verification checksums.

## Installation & Sideloading Notes

1. Verify `SHA256SUMS.txt` before installing (`sha256sum -c SHA256SUMS.txt`).
2. Play Protect may still prompt for unrecognized sideloads even though CashFlow requests zero SMS/network permissions.
3. Enable **CashFlow Financial Alert Capture** in Notification Access during onboarding (or skip for manual-only mode). On Android 13+ sideloads, allow restricted settings first if needed.
4. See [`docs/RELEASE_AND_INSTALL.md`](docs/RELEASE_AND_INSTALL.md).

## Hardware Verification Note

Automated JVM suites plus R8 packaging, `apksigner` v2/v3, and `aapt2` permission audits are verified in CI. StrongBox/TEE, live NotificationListenerService OEM behavior, and TalkBack visual checks should be validated on a physical device before wide rollout.
