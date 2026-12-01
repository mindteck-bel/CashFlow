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

## 4. Triggering an Automated GitHub Release

The workflow `.github/workflows/release.yml` runs the full unit test suite, builds R8-minified signed APK + AAB artifacts (APK Signature Scheme v2 & v3), verifies signatures with `apksigner`, verifies zero forbidden permissions (`RECEIVE_SMS`, `INTERNET`, etc.; optional on-demand `READ_SMS` is allowed only for past-message import) with `aapt2`, generates `SHA256SUMS.txt`, wipes the runner keystore, and publishes a GitHub Release.

- **Option A — Tag Push:**
  ```bash
  git tag v1.0.0
  git push origin v1.0.0
  ```
- **Option B — Manual Dispatch:**
  Open **Actions -> Release APK & AAB -> Run workflow**, enter `release_tag` (e.g., `v1.0.0`), and click **Run workflow**.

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

### Step 3: Google Play Protect Notice (Expected for Sideloaded Personal APKs)
CashFlow declares **zero network permissions** (`INTERNET` stripped) and **no `RECEIVE_SMS` permission**. It declares only optional on-demand `READ_SMS` for user-triggered past-message import, while using `NotificationListenerService` for live bank/UPI alerts. Because a sideloaded APK is installed directly from GitHub Releases rather than the Play Store, **Google Play Protect** may show an *"Unrecognized app"* prompt on first install:
- Tap **More details -> Install anyway**.
- You can verify before installing that the APK contains **zero network permissions and zero `RECEIVE_SMS`** (`aapt2 dump permissions`) and matches the published `SHA256SUMS.txt`.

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
