# Changelog

All notable changes to **Servy** are documented in this file.

The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

---

## [Unreleased]

---

## [1.0.2] - 2026-12-10

**Build `#3`** — Settings About polish.

### Changed
- **Cleaner Settings → About Card:** Removed the internal `Build` row so **Settings → About** displays only the app `Version`.

---

## [1.0.1] - 2026-12-10

**Build `#2`** — Remote multi-device playback streaming & seeking speed upgrade.

### Changed
- **Faster Remote Media Startup & Seeking:** Pre-warms fMP4 segment `0` during REMUX `init.mp4` generation, schedules 2-segment REMUX lookahead, pre-fetches DirectPlay MP4/WebM head blocks immediately, and shrinks background MKV decile probes to `96 KB` prioritized strictly behind urgent startup reads.
- **Single-Pass MKV Extraction & Expanded Block Cache:** Merged remote MKV block header peeking and payload extraction into a single zero-allocation pass, widened the per-file `512 KB` block cache to `192` blocks with up to `8`-block sequential prefetch, bounded active file caches to `3`, and flushed DirectPlay HTTP streams every `512 KB`.
- **Higher-Throughput Host WebSocket & MSE Player:** Unrolled 4-byte XOR unmasking in `WebSocketHostSession`, prioritized urgent seek reads over background reads cleanly on the browser host (`768 KB` backpressure threshold and dual-queue cancel pruning), and ramped steady remote REMUX MSE lookahead up to `4` parallel segment fetches (`48s` buffer) with `1`-time segment retry before Remux-to-Transcode fallback and faster micro-gap recovery.

### Fixed
- **Startup Sequential Prefetch & Mid-Stream Seek Continuity:** Fixed block `0` after tail header inspection to count as sequential for immediate block `1+` prefetch, added stream epoch tracking to abort stale prefetch tasks after seek jumps, and kept `mse.lastSeekTarget` intact until playback seeks cleanly to the target anchor.

---

## [1.0.0] - 2026-12-10

**Build `#1`** — Initial public release.

### Added
- **Local Encrypted File Server:** Serve folders and individual files over Wi-Fi, 5 GHz Mobile Hotspot, USB Tethering, or Ethernet using Storage Access Framework with zero broad-storage permissions.
- **QR Quick-Connect:** Single-use QR code (5-minute expiry) with session token authentication and one-tap enlarge/rotate/revoke controls.
- **Multi-Device Hub (`+ Add Device`):** Connect additional laptops or phones as remote hosts over WebSocket into the central Android hub.
- **Activity Hub Telemetry:** Live hub metrics (`ONLINE HOSTS`, `TOTAL SHARED`, `CONNECTED VIEWERS`, `HUB SESSIONS`), per-device sharing totals, uptime, viewer list, and connection timeline history.
- **Synchronized High-Speed Media Engine:** GOP-aligned fMP4/MSE playback for both local and remote hosts, background segment prefetch, fast seek caching, multi-track audio switching, FFmpeg software audio decoding (E-AC-3, AC-3, DTS, FLAC, Opus), volume boost, audio delay sync, subtitles, and chapters.
- **High-Speed LAN Transfers:** Parallel multi-stream downloads, drag-and-drop uploads, live transfer queue & speed test, and streaming folder ZIP downloads.
- **Hardened Local Security:** Self-signed ECDSA TLS, salted PBKDF2 Access PIN with brute-force lockout, `HttpOnly` session cookies, Read-Only mode, and per-start port & TLS keypair rotation.
- **Adaptive Steel UI & Typography:** Material 3 phone UI (Home, Files, Activity, Settings) and synced Light/Dark/System web dashboard with Playfair Display headings, Plus Jakarta Sans UI typography, JetBrains Mono technical readouts, adaptive monochrome launcher icon, and Settings About card.
- **CI & Release Automation:** GitHub Actions workflows for unit tests, Android Lint, debug APK artifacts, and automated `v*` tag releases.
