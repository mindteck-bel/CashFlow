# CashFlow v1.0.0-rc5

CashFlow is an offline-first, privacy-focused personal finance manager for Android. Every transaction, account, budget, goal, subscription, and audit event stays exclusively on your device inside an AES-256 encrypted SQLCipher vault.

## What's new in rc5

- **Overhaul Phases 1–7 complete:** Schema v3, unified Indian financial classifier/extractor, ledger accuracy with credit-card & loan modeling, account identity resolution & merge, optional local contact matching, portfolio net worth / liabilities / available credit on Dashboard & Insights, and selective atomic SMS-imported data purge (manual data preserved).
- **Live capture hotfix:** Notification listener drain stability, default SMS resolution, and incoming P2P/SBI parsing fixes.
- **Release verification:** 225 automated tests across 59 suites; R8 signed APK/AAB with APK Signature Scheme v2 & v3.

## Highlights

- **Strictly Offline & Zero SMS Permissions:** Declares zero network permissions and zero SMS permissions (`RECEIVE_SMS`, `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `AD_ID`, `SYSTEM_ALERT_WINDOW`, `FOREGROUND_SERVICE`, `WAKE_LOCK`, and `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` are explicitly stripped from both debug and release manifests). Optional on-demand `READ_SMS` remains only for user-triggered past-message import. Android Auto Backup and cloud data extraction are disabled across all domains.
- **4-Slot Cryptographic Vault:** Argon2id + StrongBox/TEE-backed PIN/passphrase slot, `BIOMETRIC_STRONG` `CryptoObject` unlock, opt-in device credential fallback (off by default), and a hardware-independent 256-bit Crockford Base32 Recovery Key supporting PIN reset even after Keystore loss.
- **Privacy-First On-Device Financial Notification Intelligence:** Play-Store-compatible `NotificationListenerService` restricted by a user-configurable curated Financial & SMS app allowlist (SMS apps + major Indian UPI, bank, card, and wallet apps; personal chat apps ignored by default), supporting both bank SMS notifications and direct UPI/bank app push alerts with cross-channel deduplication, merchant learning, internal-transfer / credit-card settlement / partial-refund matching, and EC P-256 sealed intake drop-box while the vault is locked.
- **Smart Transaction Assistant:** Lock-screen-safe actionable notifications (`VISIBILITY_SECRET`) and one-tap Quick Transaction Clarification sheet for unknown debits.
- **Portfolio Net Worth & Insights:** Dashboard and Insights surface assets, liabilities, net worth, available credit limit, pending account confirmations, refunds netted, loan principal repaid, investments, and uncategorized spend.
- **Selective SMS Data Purge:** Settings → Privacy offers vault re-auth gated clearing of SMS-imported transactions/history while preserving manual transactions, confirmed accounts, budgets, goals, and rules.
- **Encrypted `.cfbk` Backup, Restore & Local Export:** Per-backup domain-separated 256-bit AES-256-GCM encryption with Argon2id + optional Recovery Key slot, header AAD, SHA-256 payload manifest, in-memory schema/referential integrity verification, atomic Room restore, formula-safe CSV export, and monthly Markdown reports.

## Artifacts Included

- `CashFlow-v1.0.0-rc5-release.apk` — Signed (APK Signature Scheme v2 & v3), R8-minified APK for direct Android installation (Android 8.0 / API 26+).
- `CashFlow-v1.0.0-rc5-release.aab` — Signed Android App Bundle.
- `SHA256SUMS.txt` — SHA-256 verification checksums for all release artifacts.

## Installation & Sideloading Notes

1. Verify `SHA256SUMS.txt` before installing (`sha256sum -c SHA256SUMS.txt`).
2. **Google Play Protect:** CashFlow requests zero SMS permissions and zero network permissions. For directly sideloaded APKs, Play Protect may still prompt to confirm an unrecognized source (*More details -> Install anyway*).
3. **Optional Notification Access & Android 13+ Restricted Settings:** Enable **CashFlow Financial Alert Capture** in Notification Access settings during onboarding (or skip for manual-only mode). On Android 13+ sideloads, if the toggle is restricted, tap **Open App Info** (or **Settings -> Apps -> CashFlow -> ⋮ -> Allow restricted settings**) and authenticate first.
4. See [`docs/RELEASE_AND_INSTALL.md`](docs/RELEASE_AND_INSTALL.md) for complete setup and verification instructions.

## Hardware Verification Note

Automated JVM and Robolectric test suites (59 suites, 225 tests) plus R8 release packaging, `apksigner` v2/v3 verification, and `aapt2` zero-SMS/zero-network permission audits are verified in CI. Hardware-backed StrongBox/TEE Keystore behavior, physical `BiometricPrompt` UX, native SQLCipher `.so` runtime rekeying, live NotificationListenerService delivery on OEM ROMs, and TalkBack/Compose UI visual checks should be validated on a physical Android device prior to wide rollout.
