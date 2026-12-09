<div align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher_round.png" alt="Servy Logo" width="88" />
  <h1>Servy</h1>
  <h4>Local Wi-Fi &amp; 5 GHz Hotspot File Server with Encrypted Multi-Stream Transfers, QR Quick-Connect &amp; Multi-Device Media Hub</h4>
  <p>
    <img src="https://img.shields.io/badge/Version-v1.0.0-1F6FEB?style=flat-square" alt="Version v1.0.0" />
    <img src="https://img.shields.io/badge/Platform-Android%20(API%2024%2B)-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Platform Android API 24+" />
    <img src="https://img.shields.io/badge/Kotlin-2.4.21-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin 2.4.21" />
    <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose Material 3" />
    <img src="https://img.shields.io/badge/Media3-FFmpeg%201.6.1-FF6F00?style=flat-square&logo=android&logoColor=white" alt="Media3 FFmpeg 1.6.1" />
    <img src="https://img.shields.io/badge/Security-TLS%20%7C%20QR%20Auth-00897B?style=flat-square&logo=letsencrypt&logoColor=white" alt="TLS and QR Auth" />
  </p>
</div>

---

## Features

- **QR Quick-Connect** — Generates a QR code displaying the active local IP and a 5-minute single-use session token to authenticate browsers in one scan.
- **Multi-Device Hub & Live Telemetry** — Connect additional laptops or phones into the central hub via `+ Add Device` and track online status, bandwidth, connected viewers, and connection history on Android.
- **Instant-Seek Media Playback** — GOP-aligned fMP4/MSE video & audio streaming with background prefetch, multi-track audio switching, FFmpeg software decoding (E-AC-3, AC-3, DTS, FLAC, Opus), Volume Boost, Audio Delay sync, subtitles, and chapters.
- **High-Speed LAN Transfers** — 6-stream parallel downloads with a live transfer queue, LAN speed test, cancel controls, and one-click folder ZIP downloads.
- **Hardened Local Security** — Self-signed ECDSA HTTPS (TLS), salted PBKDF2 Access PIN with brute-force lockout, `HttpOnly` session cookies, Read-Only mode, and optional per-session port & keypair rotation.
- **Zero-Cloud Privacy** — Works 100% locally over Wi-Fi, 5 GHz Mobile Hotspot, USB Tethering, or Ethernet with zero external servers or telemetry.

---

## Download & Install (From GitHub Releases)

1. **Open the Releases Page**
   - On GitHub, click **Releases** in the right sidebar of this repository (or go to the `releases` tab) and select the latest release (**`v1.0.0`**).
2. **Download the APK**
   - Under **Assets**, tap **`Servy-v1.0.0.apk`** (requires **Android 7.0 / API 24** or newer) to download it to your phone or tablet.
3. **Allow APK Installation (First Time Only)**
   - Tap the downloaded `.apk` file from your browser downloads or file manager.
   - If Android displays a security prompt, tap **Settings** → enable **Allow from this source** for your browser/file manager, then go back.
4. **Install & Launch**
   - Tap **Install** → **Open** to launch **Servy**.

---

## How to Use Servy (Step by Step)

### Step 1 — Connect to Wi-Fi or Hotspot
1. Make sure your Android device and the receiving device (laptop, desktop, another phone, tablet, or smart TV) are on the **same Wi-Fi network**, **or** turn on your phone's **Mobile Hotspot** (5 GHz recommended for fastest transfers and 4K streaming).
2. On the **Home** tab in Servy, check the top status badge (`HOTSPOT DETECTED` or `WI-FI DETECTED`).
   - If it says `NO LOCAL NETWORK`, tap **Open Network Settings** to turn on Wi-Fi/Hotspot, then tap the **Refresh** button on the card.
   - If multiple connections are active, tap the filter chips (e.g., `Hotspot · 192.168...`, `Wi-Fi · 192.168...`) to pick which address to serve.

### Step 2 — Choose What to Share
1. On the **Home** tab under **Shared Items**:
   - Tap **Add Folder** to pick any folder via Android's Storage Access Framework (grants access only to the folders you choose).
   - **Quick Share** is included by default as a ready-to-use workspace folder.
2. Or open the **Files** tab anytime to browse shared contents, share extra **Folder** or **File** items, or tap the remove (`×`) button to unshare an item.

### Step 3 — Start the Server
1. On the **Home** tab, tap **Start Server**.
2. On Android 13+, allow **Notifications** when prompted so Servy's foreground notification keeps transfers and media streaming uninterrupted in the background.
3. When running, the top bar turns **LIVE** and the card displays your active server URL, single-use QR code, connection count, and TLS certificate SHA-256 fingerprint.

### Step 4 — Connect From a Browser (Laptop, Phone, or TV)
Choose either method on the other device's browser:
- **Option A — QR Quick-Connect (Fastest):**
  1. Tap the QR code on the **Home** card to enlarge it (**Scan to Connect**) and scan it with your second device's camera.
  2. The link signs in automatically with a **single-use token** (5-minute expiry).
  3. To pair another device later, tap **New QR** (or the refresh icon next to the token) to generate a fresh code.
- **Option B — Type URL + Access PIN:**
  1. Tap **Copy URL** (or type the `https://<IP>:<port>` address into any browser).
  2. Because Servy generates an on-device self-signed TLS certificate, click **Advanced → Proceed** once in your browser if prompted.
  3. Enter the **Browser PIN** and click **Unlock**. *(To view, change, or randomize the PIN on your phone, go to **Settings → Current PIN** and tap the eye icon or **Generate**.)*

### Step 5 — Download, Upload & Stream Media in the Browser
- **Browse & Filter:** Switch between **All**, **Video**, **Audio**, **Images**, and **Docs**, use **Filter...** to search, or switch between list and grid views.
- **Download Files or Folders:**
  - Click any file download button to pull it at high speed over parallel LAN streams.
  - Click **Download Zip** on any folder to download the entire directory as a ZIP stream.
  - Open the **Transfers** tab in the browser to watch live transfer speeds, cancel active downloads, check history, or run **Test LAN Speed**.
- **Upload to Your Phone:**
  - By default, **Read-Only Mode** is on to prevent accidental remote edits. To allow uploads, go to **Settings** on your phone, turn off **Read-Only Mode**, and tap **Apply Settings**.
  - Then drag & drop files/folders onto the browser dashboard, or click **Upload** / **Folder**.
- **Built-in Media Player:**
  - Tap any video or audio file to stream directly in the browser with instant timeline scrubbing.
  - Use player controls to switch **Audio Tracks** (hardware or FFmpeg server-decoded), boost **Volume**, fine-tune **Audio Delay**, toggle **Subtitles** & **Subtitle Size**, or jump between **Chapters**.

### Step 6 — Share Multiple Devices via the Central Hub (`+ Add Device`)
1. Open Servy's web dashboard on an extra laptop or phone that also holds files you want to share.
2. Click **`+ Add Device`** in the device tabs bar on the web dashboard and select a folder on that device.
3. That remote device connects cleanly to your phone's central hub—any browser connected to Servy can now switch to that device's tab, browse its files, download them, or stream its videos seamlessly.

### Step 7 — Monitor Everything in the `Activity` Tab
1. Open the **Activity** tab on your phone to view live Bento stats: **ONLINE HOSTS**, **TOTAL SHARED**, **CONNECTED VIEWERS**, and **HUB SESSIONS**.
2. Filter by **All**, **Devices**, **Viewers**, or **History**, tap any device card to expand per-device uptime, shared/uploaded bytes, and connection timeline, or tap the sweep icon in the top bar to clear transfer history.

### Step 8 — Customize Theme & Security (`Settings` Tab)
- **Appearance:** Choose **Light**, **Dark**, or **System** theme.
- **Server & Security:**
  - **Encrypted Transfers (HTTPS):** Toggle TLS encryption on/off (recommended on).
  - **Read-Only Mode:** Block or allow browser uploads and folder creation.
  - **Require Access PIN:** Toggle PIN protection, inspect the **Browser PIN**, tap the eye icon to reveal/hide, or tap **Generate** for a new random 6-digit PIN.
  - **Rotate Address on Start/Stop:** Automatically picks a fresh random port and TLS keypair on every restart, or switch it off to set a **Static Port (1024 – 65535)**.
  - **Built-in Quick Share:** Show or hide the default Quick Share workspace.
- Tap **Apply Settings** to save changes (automatically restarts a running server if needed), or tap **Revoke All** on the **Home** card to kick all signed-in browser sessions.

---

## Building & Releasing

Servy follows [Semantic Versioning](https://semver.org/) (`MAJOR.MINOR.PATCH`).

### Local Debug Build & Unit Tests

```bash
./gradlew testDebugUnitTest
./gradlew lintDebug
./gradlew assembleDebug
```

### Signed Release Bundle (Google Play)

Provide your upload keystore credentials via environment variables (never committed to git):

```bash
export KEYSTORE_PATH=/path/to/upload-key.jks
export STORE_PASSWORD=your_store_password
export KEY_PASSWORD=your_key_password

./gradlew bundleRelease
```

### Automated GitHub Releases

Pushing a SemVer tag (for example `git tag v1.0.0 && git push origin v1.0.0`) triggers `.github/workflows/release.yml` to run unit tests and Android Lint, build the `.apk` (and signed `.aab` if `KEYSTORE_BASE64`, `STORE_PASSWORD`, and `KEY_PASSWORD` repository secrets are configured), and publish the GitHub Release automatically.

---

## License

Licensed under the [MIT License](LICENSE).
