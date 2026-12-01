# CashFlow v1.0.0

CashFlow is an offline-first, privacy-focused personal finance manager for Android. Every transaction, account, budget, goal, subscription, and audit event stays exclusively on your device inside an AES-256 encrypted SQLCipher vault.

## Highlights

- **Strictly Offline & Zero SMS Permissions:** Declares zero network permissions and zero SMS permissions (`RECEIVE_SMS`, `READ_SMS`, `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `AD_ID`, `SYSTEM_ALERT_WINDOW`, `FOREGROUND_SERVICE`, `WAKE_LOCK`, and `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` are explicitly stripped from both debug and release manifests). Android Auto Backup and cloud data extraction are disabled across all domains.
- **4-Slot Cryptographic Vault:** Argon2id + StrongBox/TEE-backed PIN/passphrase slot, `BIOMETRIC_STRONG` `CryptoObject` unlock, opt-in device credential fallback (off by default), and a hardware-independent 256-bit Crockford Base32 Recovery Key supporting PIN reset even after Keystore loss.
- **Privacy-First On-Device Financial Notification Intelligence:** Play-Store-compatible `NotificationListenerService` restricted by a user-configurable curated Financial & SMS app allowlist (SMS apps + major Indian UPI, bank, card, and wallet apps; personal chat apps ignored by default), supporting both bank SMS notifications and direct UPI/bank app push alerts with cross-channel deduplication, merchant learning, internal-transfer / credit-card settlement / partial-refund matching, and EC P-256 sealed intake drop-box while the vault is locked.
- **Smart Transaction Assistant:** Lock-screen-safe actionable notifications (`VISIBILITY_SECRET`) and one-tap Quick Transaction Clarification sheet for unknown debits.
- **Complete 25-Screen Material 3 Expressive UI:** WCAG 2.1 AA contrast-verified light & dark themes, tabular numerals (`tnum`), interactive Compose charts, Dashboard, Transactions, Accounts, Subscriptions, Insights, Budgets & Goals, Alert Capture & Allowed Sources, Encrypted Backup/Restore, Security Settings, and Privacy & Data Management.
- **Encrypted `.cfbk` Backup, Restore & Local Export:** Per-backup domain-separated 256-bit AES-256-GCM encryption with Argon2id + optional Recovery Key slot, header AAD, SHA-256 payload manifest, in-memory schema/referential integrity verification, atomic Room restore, formula-safe CSV export, and monthly Markdown reports.

## Artifacts Included

- `CashFlow-v1.0.0-release.apk` — Signed (APK Signature Scheme v2 & v3), R8-minified APK for direct Android installation (Android 8.0 / API 26+).
- `CashFlow-v1.0.0-release.aab` — Signed Android App Bundle.
- `SHA256SUMS.txt` — SHA-256 verification checksums for all release artifacts.

## Installation & Sideloading Notes

1. Verify `SHA256SUMS.txt` before installing (`sha256sum -c SHA256SUMS.txt`).
2. **Google Play Protect:** CashFlow requests zero SMS permissions and zero network permissions. For directly sideloaded APKs, Play Protect may still prompt to confirm an unrecognized source (*More details -> Install anyway*).
3. **Optional Notification Access & Android 13+ Restricted Settings:** Enable **CashFlow Financial Alert Capture** in Notification Access settings during onboarding (or skip for manual-only mode). On Android 13+ sideloads, if the toggle is restricted, tap **Open App Info** (or **Settings -> Apps -> CashFlow -> ⋮ -> Allow restricted settings**) and authenticate first.
4. See [`docs/RELEASE_AND_INSTALL.md`](docs/RELEASE_AND_INSTALL.md) for complete setup and verification instructions.

## Hardware Verification Note

Automated JVM and Robolectric test suites (47 suites, 157 tests) plus R8 release packaging, `apksigner` v2/v3 verification, and `aapt2` zero-SMS/zero-network permission audits are verified in CI. Hardware-backed StrongBox/TEE Keystore behavior, physical `BiometricPrompt` UX, native SQLCipher `.so` runtime rekeying, live NotificationListenerService delivery on OEM ROMs, and TalkBack/Compose UI visual checks should be validated on a physical Android device prior to wide rollout.
