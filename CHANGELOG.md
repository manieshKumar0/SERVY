# Changelog

All notable changes to **Servy** are documented in this file.

The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

---

## [Unreleased]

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
