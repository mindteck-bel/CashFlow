# CashFlow

CashFlow is an offline-first, privacy-focused personal finance manager for Android built with Kotlin, Jetpack Compose (Material 3), Room + SQLCipher, Hilt, and WorkManager.

## Core Privacy & Security Guarantees

- **100% Offline, Zero Network & Zero SMS Permissions:** `RECEIVE_SMS`, `READ_SMS`, `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `AD_ID`, `SYSTEM_ALERT_WINDOW`, `FOREGROUND_SERVICE`, `WAKE_LOCK`, and `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` are explicitly removed (`tools:node="remove"`) from the merged debug and release Android manifests. Zero analytics, telemetry, or cloud SDKs are bundled.
- **Play-Store-Compatible, Ethical Notification Capture:** Optional automatic transaction capture uses Android's `NotificationListenerService` (`BIND_NOTIFICATION_LISTENER_SERVICE`) restricted by a user-configurable curated Financial & SMS app allowlist (standard Android/OEM SMS apps plus Indian UPI, bank, card, and wallet apps). Personal chat/social apps (WhatsApp, Telegram, Signal, Instagram, etc.), self notifications, ongoing/group-summary alerts, OTPs, and promos are discarded immediately in RAM without persistence.
- **No Automatic Cloud Backups:** `android:allowBackup="false"`, `backup_rules.xml`, and `data_extraction_rules.xml` exclude every Android backup domain (`root`, `file`, `database`, `sharedpref`, `external`).
- **Encrypted Local Storage:** All financial records are stored locally in a SQLCipher AES-256 encrypted Room database protected by a 4-slot key hierarchy (Argon2id + StrongBox/TEE PIN gate, `BIOMETRIC_STRONG` `CryptoObject`, opt-in Device Credential, and a hardware-independent 256-bit Recovery Key).
- **Tamper-Evident Security Controls:** SHA-256 hash-chained security audit log, HMAC-authenticated brute-force lockout backoff, `FLAG_SECURE` + recents privacy curtain, lock-screen redacted notifications, and EC P-256 sealed intake drop-box for financial alerts received while locked.
- **Authenticated Local Backups (`.cfbk`):** Per-backup random 256-bit AES-256-GCM encryption via Argon2id password and optional Recovery Key slot, header AAD, SHA-256 tamper manifest, in-memory validation, and atomic Room restore via Android Storage Access Framework.

## Multi-Module Architecture (16 Modules)

- `:app` — Application shell, `MainActivity`, navigation graph, WorkManager scheduling, and integration/security verification suites
- `:core` — Pure Kotlin domain models, exact minor-unit `Money` arithmetic, financial calculators, SMS parser, deduplication, and merchant/subscription intelligence
- `:core-security` — Vault manager, 4-slot key hierarchy, Argon2id/HKDF/AES-GCM/ECDH primitives, encrypted `.cfbk` engine, and OWASP MASVS hardening
- `:core-database` — SQLCipher Room schema v2, DAOs, repositories, migrations, audit store, and atomic backup snapshot store
- `:core-design-system` — Material 3 Expressive theme host (`MaterialExpressiveTheme` + `MotionScheme.expressive`), graphite/teal light/dark WCAG 2.1 AA schemes, typography (`tnum`), and reusable components (see honesty checklist in `DEVELOPMENT_STATUS.md`)
- `:core-ui` — Shared UI state wrappers, navigation routes, and Canvas financial charts
- Feature modules: `:feature-authentication`, `:feature-dashboard`, `:feature-transactions`, `:feature-sms`, `:feature-clarification`, `:feature-subscriptions`, `:feature-accounts`, `:feature-insights`, `:feature-settings`, `:feature-backup`

## Local Build & Verification

Requires **JDK 21** and **Android SDK 35** (`ANDROID_HOME` configured).

```bash
# Build debug APK and run all unit & Robolectric tests across all modules
./gradlew assembleDebug testDebugUnitTest :core:test --rerun-tasks

# Verify release merged manifest
./gradlew :app:processReleaseMainManifest
```

## Release Signing & Android Installation

See [`docs/RELEASE_AND_INSTALL.md`](docs/RELEASE_AND_INSTALL.md) for permanent release keystore generation, GitHub Actions signing secrets, SHA-256 verification, and Android sideloading instructions (including Play Protect and Android 13+ Restricted Settings).

See [`DEVELOPMENT_STATUS.md`](DEVELOPMENT_STATUS.md) for the complete phase-by-phase build log and automated test matrix.
