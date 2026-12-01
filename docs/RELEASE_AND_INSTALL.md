# CashFlow Release Signing & Android Installation Guide

CashFlow is distributed as a **100% offline, self-contained Android APK and AAB** signed with your own private release keystore. Because Android ties app upgrades to the signing certificate, keep your release keystore backed up safely and never commit it to Git.

---

## 1. Generate Your Permanent Release Keystore

Run the following `keytool` command on your trusted local machine (JDK 17+ or 21):

```bash
keytool -genkeypair -v \
  -keystore cashflow-release.jks \
  -storetype PKCS12 \
  -keyalg RSA \
  -keysize 4096 \
  -validity 10000 \
  -alias cashflow-release
```

Store `cashflow-release.jks` and both passwords in your password manager or offline backup vault. Never add `.jks` or `.keystore` files to the repository.

### Inspect Your Signing Certificate SHA-256 Fingerprint

```bash
keytool -list -v -keystore cashflow-release.jks -alias cashflow-release
```

Copy the `SHA256:` line (you may optionally pin this digest via `CASHFLOW_EXPECTED_CERT_SHA256` so `SignatureIntegrityChecker` detects unexpected re-signing at runtime).

---

## 2. Base64-Encode the Keystore for GitHub Actions

- **Linux / macOS:**
  ```bash
  base64 -w 0 cashflow-release.jks
  # On macOS (BSD base64):
  base64 -i cashflow-release.jks | tr -d '\n'
  ```
- **Windows (PowerShell):**
  ```powershell
  [Convert]::ToBase64String([IO.File]::ReadAllBytes("cashflow-release.jks"))
  ```

---

## 3. Configure GitHub Repository Secrets

In your GitHub repository go to **Settings -> Secrets and variables -> Actions -> New repository secret** and add:

| Secret Name | Required | Description |
| --- | --- | --- |
| `CASHFLOW_KEYSTORE_BASE64` | Yes | Single-line Base64 encoding of `cashflow-release.jks` |
| `CASHFLOW_KEYSTORE_PASSWORD` | Yes | Keystore password chosen during `keytool` generation |
| `CASHFLOW_KEY_ALIAS` | Yes | Key alias (e.g., `cashflow-release`) |
| `CASHFLOW_KEY_PASSWORD` | Yes | Private key password (same as keystore password for PKCS12) |
| `CASHFLOW_EXPECTED_CERT_SHA256` | Optional | Expected signing cert SHA-256 hex digest (auto-derived from keystore in workflow if omitted) |

---

## 4. Versioning & Triggering an Automated GitHub Release

### Single Source of Truth (`version.properties`)
Default local and debug builds read `VERSION_NAME` and `VERSION_CODE` directly from `version.properties` at the repository root (and surface the live build version in **Settings -> About** as `v<VERSION_NAME> (<VERSION_CODE>)`).

Both `version.properties` and `.github/workflows/release.yml` use the same strictly monotonic `versionCode` formula so Android upgrades never collide across release candidates and stable releases:

- `BASE = (MAJOR * 10000 + MINOR * 100 + PATCH) * 100`
- Pre-release (`vX.Y.Z-rcN`, `-alphaN`, or `-betaN`, `N` in `1..98`): `versionCode = BASE + N` (for example `v1.0.0-rc4` -> `1000004`)
- Stable release (`vX.Y.Z`): `versionCode = BASE + 99` (for example `v1.0.0` -> `1000099`)

### Release Bump & Tagging Workflow
1. Update `VERSION_NAME` and `VERSION_CODE` in `version.properties` to match the upcoming release tag (for example `1.0.0-rc4` / `1000004` or `1.0.0` / `1000099`), commit, and push to `dev`.
2. Push the matching semantic Git tag (or run **Actions -> Release APK & AAB -> Run workflow** with `release_tag`). Invalid or out-of-range tags fail fast before building.

The workflow `.github/workflows/release.yml` runs the full unit test suite, builds R8-minified signed APK + AAB artifacts (APK Signature Scheme v2 & v3) overriding `CASHFLOW_VERSION_NAME` and `CASHFLOW_VERSION_CODE` from the tag, verifies 16 KB page alignment (`zipalign -c -P 16 -v 4`), verifies signatures (`apksigner verify --min-sdk-version 26`), verifies launcher icon / version metadata / `arm64-v8a` native libraries (`aapt2 dump badging`), verifies zero forbidden permissions (`RECEIVE_SMS`, `INTERNET`, etc.; optional on-demand `READ_SMS` is allowed only for past-message import) with `aapt2`, generates `SHA256SUMS.txt`, wipes the runner keystore, and publishes a GitHub Release.

- **Option A — Tag Push:**
  ```bash
  git tag v1.0.0-rc4
  git push origin v1.0.0-rc4
  ```
- **Option B — Manual Dispatch:**
  Open **Actions -> Release APK & AAB -> Run workflow**, enter `release_tag` (e.g., `v1.0.0-rc4` or `v1.0.0`), and click **Run workflow**.

### Building a Signed Release Locally

```bash
CASHFLOW_KEYSTORE_PATH="/path/to/cashflow-release.jks" \
CASHFLOW_KEYSTORE_PASSWORD="your-store-password" \
CASHFLOW_KEY_ALIAS="cashflow-release" \
CASHFLOW_KEY_PASSWORD="your-key-password" \
./gradlew :app:assembleRelease :app:bundleRelease
```

Outputs:
- `app/build/outputs/apk/release/app-release.apk`
- `app/build/outputs/bundle/release/app-release.aab`

---

## 5. Installing CashFlow on Android (Sideloading Guide)

### Step 1: Download & Verify Checksum
1. Download `CashFlow-v1.0.0-release.apk` and `SHA256SUMS.txt` from the GitHub Releases page.
2. Verify the SHA-256 digest before installing:
   ```bash
   sha256sum -c SHA256SUMS.txt
   ```

### Step 2: Install the APK
1. Tap the downloaded `CashFlow-v1.0.0-release.apk` on your Android device.
2. If prompted, tap **Settings** and allow **Install unknown apps** for your browser or file manager, then return and tap **Install**.

### Step 3: Android 15–17 Sideloading, Google Play Protect & Advanced Protection
CashFlow declares **zero network permissions** (`INTERNET` stripped) and **no `RECEIVE_SMS` permission**. It declares only optional on-demand `READ_SMS` for user-triggered past-message import and `CashFlowNotificationListenerService` (`BIND_NOTIFICATION_LISTENER_SERVICE`) for live bank/UPI alerts.

On **Google Pixel / Android 15–17** (especially in **India** and other markets where Google Play Protect Enhanced Fraud Protection is active), installing an APK from Chrome, WhatsApp, or **Files by Google** can be blocked with **"You can't install the app on your device."**, **"App blocked to protect your device"**, or **"App developer unverified"** for three OS-level reasons (not an APK corruption error):

1. **Google Play Protect Enhanced Fraud Protection (India & 185+ markets):** Automatically blocks browser/file-manager sideloaded APKs declaring `READ_SMS`, `BIND_NOTIFICATION_LISTENER_SERVICE`, `RECEIVE_SMS`, or `BIND_ACCESSIBILITY_SERVICE`, often without an *"Install anyway"* button.
2. **Android 16/17 Device-Level Advanced Protection:** When enabled under **Settings -> Security & privacy -> Advanced Protection**, Android blocks all sideloaded APKs outside Google Play.
3. **Android 17 Developer Verification:** Blocks unregistered sideloaded APKs via standard on-device installers while allowing ADB installations.

#### Recommended Install Method on Pixel / Android 17 (USB or Wireless ADB)
Installing over ADB keeps Google Play Protect enabled, avoids browser/file-manager sideload blocks, and prints exact `INSTALL_FAILED_*` diagnostics if anything device-specific fails:

```bash
# Verify SHA-256 first
sha256sum -c SHA256SUMS.txt

# Enable Developer options -> USB debugging (or Wireless debugging), then install:
adb install CashFlow-v1.0.0-rc4-release.apk
# Or upgrade cleanly in place over an earlier CashFlow build signed with the same keystore:
adb install -r CashFlow-v1.0.0-rc4-release.apk
```

After installation, open **Settings -> About** in CashFlow to confirm the installed `v<VERSION_NAME> (<VERSION_CODE>)` build.

#### On-Device Sideloading Fallback (Without a Computer)
1. Confirm **Settings -> Security & privacy -> Advanced Protection** is turned off (if previously enabled).
2. Confirm the downloaded file matches `SHA256SUMS.txt` and is not a partial download.
3. If Play Protect shows *"Unrecognized app"* with **More details**, tap **More details -> Install anyway**.
4. If Play Protect Enhanced Fraud Protection blocks installation without an *"Install anyway"* button (or **Files by Google** shows *"You can't install the app on your device."*):
   - Open **Google Play Store -> Profile icon (top right) -> Play Protect -> Settings (gear icon)**.
   - Temporarily pause **Scan apps with Play Protect**.
   - Install the verified `CashFlow-v1.0.0-rc4-release.apk`.
   - Immediately return to **Play Protect -> Settings** and turn **Scan apps with Play Protect** back on.

### Step 4: Live Notification Access, Optional Past SMS Import & Android 13+ Restricted Settings
CashFlow captures live transaction alerts on-device via Android's **Notification Access** (`NotificationListenerService`) using a curated Financial & SMS app allowlist (standard SMS apps + Indian UPI/bank/card/wallet apps; personal chat/social apps are never inspected by default).

You can also import existing bank/UPI SMS messages anytime from **Transactions -> Import SMS** or **Settings -> Alerts & SMS import** (or **Privacy & Data Management**). CashFlow requests `READ_SMS` only when you tap **Import messages** and reads `content://sms/inbox` strictly read-only with 3-layer deduplication.

During onboarding or later in Settings:
1. Tap **Open Notification Access Settings** and enable **CashFlow Financial Alert Capture** (or tap **Skip for Now** to use manual entry or on-demand past SMS import).
2. On **Android 13+ (API 33+)** for sideloaded APKs, if Android greys out **Notification Access** or blocks **SMS (`READ_SMS`)** as a restricted setting:
   - Tap **Open App Info** in CashFlow (or go to **Settings -> Apps -> See all apps -> CashFlow**).
   - Tap the **⋮** menu icon in the top-right corner.
   - Tap **Allow restricted settings** and authenticate with your device lock/biometric.
   - Return to CashFlow to enable **Notification Access** or tap **Import messages** again.

---

## 6. First-Launch Security Checklist

1. Create a strong **8+ character PIN or passphrase** (sequential digits and repeated characters are blocked by `PinPolicy`).
2. Write down or store your **256-bit Recovery Key** offline — CashFlow is strictly offline and has no cloud password reset.
3. Optionally enable **Strong Biometrics** in Security Settings (`BIOMETRIC_STRONG`).
4. Periodically export an **encrypted `.cfbk` backup** to your preferred local storage or external drive via Android Storage Access Framework.
