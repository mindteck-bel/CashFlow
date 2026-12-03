# CashFlow v1.0.0-rc16

CashFlow is an offline-first, privacy-focused personal finance manager for Android. Every transaction, account, budget, goal, subscription, and audit event stays exclusively on your device inside an AES-256 encrypted SQLCipher vault.

## What's new in rc16

- **Accounts overview redesign:** Full-width Net Worth card (assets, liabilities, proportional bar) plus a 2×2 asset grid (Bank & Cash, Meal & Benefit, Investments, Retirement) and separate Credit Cards / Loans cards. Tap any card for its detail list. Missing investment valuation shows "—" / "No valuation yet" (never ₹0). Available credit stays off assets/net worth.
- **mPIN attempt counter:** Incorrect PIN still shows "Incorrect PIN (attempt N)" for lockout security; the counter resets to 0 after a successful mPIN or biometric unlock (and on lock-screen reopen).
- **Bank & UPI icons:** Bundled offline brand badges for major Indian banks and UPI apps (PhonePe, GPay, Paytm, BHIM, …), mapped by institution name / sender / `sourceAppCode`, with letter-badge fallback. No runtime CDN and no INTERNET permission.

## Highlights

- **Strictly Offline & Zero SMS Permissions:** Network permissions, `RECEIVE_SMS`, and `READ_SMS` remain stripped. Live bank, card, and UPI capture runs on-device via `NotificationListenerService`.
- **Cryptographic Vault:** Argon2id + StrongBox/TEE mPIN, strong biometric unlock, recovery key. Phone screen lock is not used as CashFlow auth.
- **On-Device Financial Notification Intelligence:** Allowlisted NotificationListenerService with deterministic Indian banking classification.
- **Ledger Accuracy:** Transfers, credit-card repayments, loan workflows, meal allowances, and investment contributions follow validated accounting rules.
- **Encrypted `.cfbk` Backup:** Domain-separated AES-256-GCM backups with schema v7 payment-source eligibility on custom account types.

## Artifacts Included

- `CashFlow-v1.0.0-rc16-release.apk` — Signed (APK Signature Scheme v2 & v3), R8-minified APK (Android 8.0 / API 26+).
- `CashFlow-v1.0.0-rc16-release.aab` — Signed Android App Bundle.
- `SHA256SUMS.txt` — SHA-256 verification checksums.

## Installation & Sideloading Notes

1. Verify `SHA256SUMS.txt` before installing (`sha256sum -c SHA256SUMS.txt`).
2. Play Protect may still prompt for unrecognized sideloads even though CashFlow requests zero SMS/network permissions.
3. Enable **CashFlow Financial Alert Capture** in Notification Access during onboarding (or skip for manual-only mode). On Android 13+ sideloads, allow restricted settings first if needed.
4. See [`docs/RELEASE_AND_INSTALL.md`](docs/RELEASE_AND_INSTALL.md).

## Hardware Verification Note

Automated JVM suites plus R8 packaging, `apksigner` v2/v3, and `aapt2` permission audits are verified in CI. StrongBox/TEE, live NotificationListenerService OEM behavior, and TalkBack visual checks should be validated on a physical device before wide rollout.
