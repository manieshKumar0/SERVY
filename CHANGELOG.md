# Changelog

All notable changes to **Servy** are documented in this file.

The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

---

## [Unreleased]

---

## [1.3.6] - 2026-12-19

**Build `#34`** — Hotfix for Android server startup crash in `MoviePosterFetcher`.

### Fixed
- **Android ICU4C Regex Crash (`MoviePosterFetcher`):** Escaped literal `]` and `}` in `BRACKET_TAG_REGEX` (`\[[^\]]*\]|\{[^\}]*\}`), normalized `TV_PATTERN_REGEX` character classes, and switched companion regexes to `by lazy` so Android's ICU4C regex engine can no longer throw `PatternSyntaxException` / `ExceptionInInitializerError` / `NoClassDefFoundError` when starting the server.
- **Startup Error Diagnostics (`ServerService`):** Included the throwable class name when a non-`Exception` `Error` blocks server startup.

---

## [1.3.5] - 2026-12-19

**Build `#33`** — 4-column poster grid cards with floating top-right download, bottom name + three-dot menu, no card checkboxes, and permanent movie/series poster fetching.

### Added
- **Permanent Movie & Series Poster Fetcher (`MoviePosterFetcher`, `LocalHttpServer`, `ServerService`):**
  - Parses movie and TV series filenames (e.g., `Dune - Part One 2021 1080p...`, `Longlegs.2024.1080p.BluRay...`, `Breaking.Bad.S01E01...`), sharing one cached poster across all episodes of a series and skipping generic camera clips.
  - Fetches official posters from free, no-API-key public endpoints (**iTunes Search API** and **TVmaze**) when the central hub is online, validates JPEG/PNG/WebP magic bytes over HTTPS, and saves posters permanently under `filesDir/servy_posters/` so each title is downloaded once and served forever without re-fetching.
  - Added `GET /api/poster` and `GET /api/d/{id}/poster` endpoints with `ETag`, `304 Not Modified`, `immutable` caching, and `?force=1` refresh support; never caches network/offline failures as permanent misses.

### Changed
- **4-Column Poster Grid Cards (`WebDashboardHtml`):**
  - Widened the dashboard container to `1280px` and redesigned the grid into **4 tall poster containers per row** on desktop (responsive 3 / 2 / 1 on smaller screens) with `3:4` full-bleed posters/thumbnails and automatic fallback from movie poster → local video thumbnail → cinema icon.
  - Kept the **Download** button anchored in the top-right corner with a frosted translucent dark badge legible over any poster art.
  - Removed the multiselect checkbox from grid card containers while keeping batch selection accessible via the **three-dot menu (`⋮`) → Select**, **Shift/Ctrl+Click**, and **Select All**.
  - Added a clean bottom footer with the filename + size/resume time on the left and a **three-dot menu (`⋮`)** on the right (**Play / Open**, **Download / Download ZIP**, **Select**, **Refetch poster**, and **Copy link**).

---

## [1.3.4] - 2026-12-19

**Build `#32`** — Added Device relay & direct P2P download throughput optimizations for mobile and desktop browsers.

### Changed
- **Multi-Lane WebSocket Engine (`WebSocketTransport`):**
  - Increased `RECOMMENDED_LANES` from `3` to `4` parallel WebSocket data lanes so transfers overlap Wi-Fi congestion windows more smoothly.
  - Added bounded `1 MB` `PooledSlab` reuse (up to 20 slabs) and reusable per-connection frame header/mask buffers to eliminate repeated multi-megabyte GC churn during downloads.
  - Switched frame unmasking to an incremental, cache-hot, 8-byte unrolled loop that unmasks each socket/TLS slice immediately on read without redundant `and 0xFF` masking.
  - Guarded `DataLane.inFlightReads` decrements with `AtomicBoolean` so failed lane sends never drift slot accounting.
- **Hub Relay Pipeline & TLS Buffers (`LocalHttpServer`):**
  - Doubled native `SSLSocket` pooled stream buffers from `256 KB` to `512 KB` and flushed remote response headers immediately to lower time-to-first-byte.
  - Switched remote attachment downloads (`serveRemoteFile`) from `4 MB` unpooled slabs (depth 3–4) to `1 MB` pooled slabs pipelined `8–16` deep across all 4 data lanes, slashing head-of-line blocking and overlapping Host→Phone and Phone→Client hops continuously.
- **Browser Host Dispatcher & Direct WebRTC P2P (`WebDashboardHtml`):**
  - Replaced per-chunk double `Uint8Array` allocations in `createReadQueueDispatcher` with a reusable packet buffer, lowered buffer-full polling cadence (`12–18 ms → 4 ms`), and raised the `bgQueue` buffer cap (`384 KB → 4 MB`, `2 → 4` concurrent reads).
  - Fixed a WebRTC `DataChannel` backpressure deadlock where concurrent reads overwrote a single `waitBufferResolve` callback slot by switching to a `waitBufferResolvers` queue drained on `bufferedamountlow`, `close`, `error`, and `cancel`.
  - Negotiated adaptive SCTP slice sizes from `pc.sctp.maxMessageSize` (up to `256 KB`, previously hardcoded `64 KB`), raised the P2P buffer ceiling (`4 MB → 12 MB`), and reused a single per-channel send buffer.

---

## [1.3.3] - 2026-12-19

**Build `#31`** — Installable Web App (PWA) for laptops, tablets, and phones plus Saved Trusted Peer Bookmarks for one-tap reconnection in the Android Hub client.

### Added
- **Installable Web App / PWA (`PwaAssets`, `LocalHttpServer`, `ServerService`, `WebDashboardHtml`):**
  - Added self-contained `GET /manifest.webmanifest`, `GET /sw.js` (`Service-Worker-Allowed: /`), `GET /pwa-icon.svg`, `GET /pwa-icon-192.png`, `GET /pwa-icon-512.png`, and `GET /favicon.ico` endpoints — rendering 192×192 and 512×512 PNG icons directly from the app launcher icon with automatic SVG fallback.
  - Updated `DASHBOARD_CSP` with `manifest-src 'self'` and `worker-src 'self'` and wired LAN-safe Service Worker caching strictly for static shell assets (never caching `/api/*`, media streams, uploads, or downloads), with a themed offline reconnect fallback card when the host phone is unreachable.
  - Added an **Install App** button in the browser topbar (auto-shown when `beforeinstallprompt` is ready) plus an **Install Web App (PWA)** row inside **Web Settings** with Safari/iPadOS/Firefox **Add to Home Screen** instructions.
- **Saved Trusted Peer Bookmarks (`SavedPeerStore`, `RemoteClientController`, `RemoteHubModels`, `RemoteHubScreen`, `MainActivity`):**
  - Added atomic disk-backed `SavedPeerStore` (`filesDir/servy_saved_peers.json`, max 40 bookmarks, LRU-ordered) storing non-secret endpoint metadata, custom aliases, and TOFU TLS SHA-256 certificate pins (never session cookies or PINs).
  - Automatically remembers trusted hubs after successful authentication and pre-seeds in-memory certificate pinning on launch so reconnections verify seamlessly against the saved fingerprint while still warning if a certificate ever changes.
  - Added a **Saved Trusted Hubs** section in **Connect to Another Servy** with live mDNS **Online** detection, pinned TLS fingerprint badges, one-tap **Connect**, custom **Rename** dialog, and **Forget** actions (with Android TV D-pad focus support).

---

## [1.3.2] - 2026-12-19

**Build `#30`** — Resumable Download/Upload Auto-Retry (with Pause/Resume) across Web & Android clients, plus Android TV D-Pad & Leanback launcher polish.

### Added
- **Resumable Download/Upload Auto-Retry & Pause/Resume (`TransferRetryPolicy`, `ServyRemoteClient`, `RemoteClientController`, `RemoteHubScreen`, `WebDashboardHtml`):**
  - Added shared **`TransferRetryPolicy`** with exponential backoff (`500 ms → 1 s → 2 s → 4 s → 6 s → 10 s`) for transient Wi-Fi blips while failing fast on permanent HTTP errors (`400`, `401`, `403`, `404`, `405`, `416`).
  - Upgraded Android **`ServyRemoteClient.downloadFile`** to resume seamlessly via HTTP `Range` requests, strictly verifying `206 Partial Content` and matching `Content-Range` start offsets before appending so partial files can never be corrupted.
  - Upgraded Android **`ServyRemoteClient.uploadFile`** to retry transient chunk and finish failures without aborting server staging state (still calling `/upload/abort` on explicit cancel).
  - Added **Pause / Resume** buttons and live retry status notes (`"Paused"`, `"Retrying (n/5) · Wi-Fi blip…"`) to both the Android Hub client transfer card and browser **Transfers** queue cards.
  - Upgraded browser parallel download and chunked upload workers with Wi-Fi-blip-resilient backoff (`250 ms → 750 ms → 1.5 s → 3 s → 5 s → 8 s`), automatic `online`-event wake (`"Waiting for Wi-Fi…"`), and clean non-destructive Pause/Resume suspension.
- **Android TV D-Pad & Leanback Polish (`AndroidManifest.xml`, `TvFocusSupport`, `RemoteHubScreen`, `RemoteMediaPlayerScreen`, `HomeScreen`):**
  - Added optional `android.software.leanback` / `android.hardware.touchscreen` feature declarations, `LEANBACK_LAUNCHER` intent category, and a custom 16:9 brushed-steel `SERVY` TV launcher banner (`img_tv_banner_1797668512821.jpg`).
  - Added reusable **`Modifier.servyTvFocus(...)`** high-contrast amber focus ring and subtle zoom across Home's Nearby Servy entry button, discovered peer cards, Continue Watching cards, remote file rows, and player overlay controls.
  - Added Android TV remote key handling in **`RemoteMediaPlayerScreen`** (`DPAD_LEFT` / `MEDIA_REWIND` `-10s`, `DPAD_RIGHT` / `MEDIA_FAST_FORWARD` `+10s`, `MEDIA_PLAY_PAUSE` / `SPACE` toggle, `MEDIA_PLAY`, `MEDIA_PAUSE`) with a centered HUD seek/state feedback badge.

---

## [1.3.1] - 2026-12-19

**Build `#29`** — Optional Trusted Hotspot Wire-Speed (HTTP) shortcut and live Transfer Speed Limiter (Bandwidth Cap) for bulk transfers without starving live media streams.

### Added
- **Trusted Hotspot Wire-Speed (HTTP) Shortcut (`HomeScreen`, `MainViewModel`, `WebDashboardHtml`):**
  - Displays a compact **Trusted Hotspot Wire-Speed** shortcut on the Android **Home** card when serving over a Hotspot with HTTPS enabled, opening a trust confirmation dialog before restarting on plain HTTP for kernel zero-copy `FileChannel.transferTo` transfers of 20 GB+ files.
  - Enhances the active plain-HTTP banner with a one-tap **Enable HTTPS** button to flip back to encrypted TLS immediately.
  - Adds a **Trusted Hotspot Wire-Speed (HTTP)** status/guide banner inside the browser **Transfers** tab that highlights Hotspot detection and confirms when zero-copy sendfile mode is active, without allowing remote browsers to silently downgrade HTTPS on the host device.
- **Live Transfer Speed Limiter / Bandwidth Cap (`BandwidthLimiter`, `AppPreferences`, `LocalHttpServer`, `ServerService`, `SettingsScreen`, `WebDashboardHtml`):**
  - Added a thread-safe shared token-bucket **`BandwidthLimiter`** (`0` = Unlimited, `1..500 MB/s`) with live zero-restart rate updates persisted in DataStore (`bandwidthCapMbps`).
  - Applied throttling strictly to bulk downloads (`/api/download`, remote device downloads), ZIP archives, and uploads (`/api/upload`, `/api/upload/chunk`, multipart), while leaving live media streaming (`/api/stream`, `/api/audio-stream`, `/api/hls/*`, `/api/video-compat`) unthrottled so concurrent 4K playback stays smooth.
  - Exposed `hotspotMode`, `zeroCopyActive`, and `bandwidthCapMbps` in authenticated `GET /api/info`, and added authenticated, same-origin protected `POST /api/transfer-settings` validating integer limits in `0..500`.
  - Added synchronized **Transfer Speed Limit** sliders and preset chips (`20 MB/s`, `50 MB/s`, `100 MB/s`, `Unlimited`) in both Android **Settings** and the browser **Transfers** tab.

---

## [1.3.0] - 2026-12-18

**Build `#28`** — Zero-Config LAN Discovery (`NsdManager`) + Native Android & TV Hub Client Mode with Media3 (`ExoPlayer` + FFmpeg) streaming and app-to-app file transfers.

### Added
- **Zero-Config LAN Discovery (`ServyNsdAdvertiser`, `ServyNsdDiscovery`, `NsdPeerParser`, `ServerService`):**
  - Advertises running Servy hubs over mDNS (`_servy._tcp.`) with compact TXT metadata (`name`, `tls`, `pin`, `ro`, `fp`, `id`, `v`), cleanly unregistering on stop/destroy.
  - Scans the local Wi-Fi network for nearby Servy hubs using `WifiManager.MulticastLock` only while active discovery is open, handling both Android 14+ `ServiceInfoCallback` and legacy sequential `resolveService`, while automatically filtering out the device's own running instance.
- **Native "Connect to Another Servy" Client Mode & Media3 Cinema Player (`PeerTlsVerifier`, `ServyRemoteClient`, `RemoteClientController`, `RemoteHubScreen`, `RemoteMediaPlayerScreen`):**
  - Added **Connect to Another Servy** on the Home screen alongside a **Connect Manually (IP, URL, or QR Link)** option supporting single-use QR quick-connect links (`#s=`).
  - Added Trust-On-First-Use (TOFU) TLS SHA-256 certificate inspection and strict certificate-pinned `OkHttpClient` sessions (keeping `servy_auth` tokens solely in memory).
  - Enabled browsing remote Servy hubs (plus their connected `+ Add Device` laptops), chunked resumable file uploads, new folder creation, full-speed streaming file downloads via Android Storage Access Framework, and cross-device **Continue Watching** playback sync.
  - Built a fullscreen **Media3 (`ExoPlayer`)** cinema player with Jellyfin FFmpeg software audio decoding (`E-AC-3`, `AC-3`, `DTS`, `Opus`, `FLAC`), audio & subtitle track selection, playback speed cycling, resume timestamps, and a 30-second **Up Next** auto-advance card.

---

## [1.2.9] - 2026-12-18

**Build `#27`** — Cross-device "Continue Watching" video resume timestamps, file-card progress bars, and last-30-second "Next Episode" overlay with auto-next queueing.

### Added
- **Cross-Device Playback Progress Sync (`PlaybackProgressStore`, `LocalHttpServer`, `ServerService`):**
  - Added disk-backed `PlaybackProgressStore` (`filesDir/servy_playback_progress.json`, 200-entry LRU cap with atomic temp-file writes) keyed strictly by `(deviceId, path, fileSize)` so replaced or re-encoded files never inherit stale seek offsets.
  - Added authenticated, same-origin protected `GET`, `POST`, and `DELETE` `/api/playback-progress` and `/api/d/<id>/playback-progress` endpoints with automatic cleanup on playback completion (`>= 95%` or last `15s`) and device removal.
- **Continue Watching Strip & Auto-Next Episode Queue (`WebDashboardHtml`):**
  - Added a **Continue Watching** horizontal strip at the top of the **Video** filter with resume timestamp, duration, relative recency, amber progress fill, one-click resume across folders (with background sibling episode queue hydration), and remove buttons, plus inline progress bars on Grid and List video items.
  - Added automatic resume at the saved timestamp with a quick **From 0:00** restart pill, throttled + `keepalive` progress sync (`pause`, `seeked`, `modalClose`, `beforeunload`), Private Mode opt-out, and a last-30-second **Up Next** overlay (`Play Now`, countdown, `Cancel`, and dismiss) synced with the **Auto-Play Next** queue.

---

## [1.2.8] - 2026-12-18

**Build `#26`** — Bi-directional file uploads & folder creation for connected `+ Add Device` hub peers (from any browser or Android) and multi-select batch downloads in the web dashboard.

### Added
- **Bi-Directional Uploads to Connected Hub Devices (`DeviceHubRegistry`, `WebSocketTransport`, `LocalHttpServer`, `WebDashboardHtml`, `ServerService`, `ActivityScreen`):**
  - Connected browser hosts (`+ Add Device`) can opt into **Allow uploads to my shared folders** (`readwrite` File System Access permission with automatic fallback to `read` when read-only or unsupported) and advertise explicit `writableRoots` independently of the phone's own Read-Only setting.
  - Added binary chunked upload and folder-creation RPCs (`mkdir`, `write_init`, binary `write_chunk` across multi-lane WebSockets, `write_finish`, `write_abort`) plus `/api/d/<id>/mkdir`, `/api/d/<id>/upload`, `/api/d/<id>/upload/init`, `/api/d/<id>/upload/chunk`, `/api/d/<id>/upload/finish`, and `/api/d/<id>/upload/abort` endpoints.
  - Added **Send Files** (with writable root folder picker and document multi-select) directly inside the Android **Activity** tab's device telemetry card to push files straight from the phone into a connected laptop's shared folder.
- **Multi-Select Batch Operations (`LocalHttpServer`, `WebDashboardHtml`):**
  - Added selection checkboxes on every file and folder card/row in both **Grid** and **List** views, supporting **Select All**, **Invert**, **Clear**, Shift+click range selection, `Ctrl/Cmd+A`, and `Esc`.
  - Added `#batchActionBar` with **Download Selected (ZIP)** (`POST /api/zip` and `POST /api/d/<id>/zip` with collision-safe entry names and validation) and **Download Individual Files** (recursive subfolder expansion, 2-worker disk folder saving or paced fallback downloads), using themed in-app confirmation modals with zero native browser dialogs.

---

## [1.2.7] - 2026-12-17

**Build `#25`** — Persistent server-side media probe & segment caching and background container cue pre-warming for instant playback startup and zero-stall seeking.

### Added
- **Persistent Media Probe & Segment Caching (`MediaProbeCache`, `AndroidMediaAudioBridge`, `JellyfinMediaEngine`, `RemoteMediaBridge`, `LocalHttpServer`):**
  - Added a two-tier cache (`128`-entry in-memory LRU + atomic disk JSON files in `cacheDir/servy_media_cache/`) keyed by `(scope, path, size, lastModified)` for both `MediaInspectResult` track metadata and parsed container cue/segment tables (`MediaSegmentEntry`), automatically keeping dynamic external sibling subtitles fresh and pruning older entries at `512` files / `24 MB`.
  - Re-opening previously played local or connected-device videos—even after server restarts—returns track metadata, chapters, and seek segment maps with 0 ms probe delay, while any file size or modification-time update invalidates stale entries automatically.
- **Background Container Cue Pre-Warming (`LocalHttpServer`, `MediaAudioBridge`):**
  - Added a bounded 2-thread low-priority `mediaPrewarmExecutor` that pre-parses container tracks and cue/cluster seek tables in the background right after directory listings (`/api/files`), media info requests (`/api/media-info`), and direct-play opens (`/api/playback-info`) so sparse MKVs and non-faststart MP4s seek immediately without first-access stalls.

---

## [1.2.6] - 2026-12-17

**Build `#24`** — Socket stream buffer pooling, persistent JPEG thumbnail caching across restarts, directory metadata caching, and paginated/incremental large-folder browsing.

### Changed
- **Socket Stream Buffer Pooling (`LocalHttpServer`):**
  - Replaced per-connection `BufferedInputStream` (256 KB–512 KB) and `BufferedOutputStream` (256 KB–1 MB) allocations inside `handleClient()` with pooled `PooledBufferedInputStream` and `PooledBufferedOutputStream` wrappers backed by `bufferPool1M`, `bufferPool512K`, and `bufferPool256K` across plain HTTP, native `SSLSocket`, and `TlsStreamChannel` paths.
  - Passes large (`>= bufferSize`) reads/writes directly through without extra copies and guarantees single-release buffer return in `finally`.
- **Persistent Thumbnail & Directory Metadata Caching (`LocalHttpServer`, `ServerService`):**
  - Expanded the hot in-memory L1 `thumbCache` from 64 to 256 entries and added an L2 persistent JPEG cache inside `cacheDir/servy_thumbs/` keyed by SHA-256 of `(source, path, size, lastModified)` with bounded LRU pruning (`48 MB` / `3,500` files) and `ETag` / `If-None-Match` (`304 Not Modified`) responses.
  - Added a short-TTL (`5s`) `dirMetaCache` with automatic write invalidation (`upload`, `upload/finish`, `mkdir`) and optional `?offset=`, `?limit=`, `?kind=`, `?q=`, `?refresh=1` support on `/api/files` and `/api/d/<id>/files`.
- **Paginated & Incremental Large-Directory Rendering (`WebDashboardHtml`):**
  - Dashboard folders now fetch 200 items per page with auto-loading `IntersectionObserver` pagination, **Load more** / **Load all** controls, `80`-item `requestAnimationFrame` batched DOM insertion, and delegated row/card click handlers to keep 5,000+ item directories responsive.

---

## [1.2.5] - 2026-12-17

**Build `#23`** — Multi-lane WebSocket data channels and automatic Direct LAN Peer Handoff (`RTCDataChannel`) for `+ Add Device` host sessions.

### Added
- **Multi-Lane WebSocket Data Pooling (`WebSocketTransport`, `LocalHttpServer`, `WebDashboardHtml`):**
  - Primary host sessions now advertise a random `sessionNonce` and `recommendedLanes = 3` in the `welcome` handshake so connected browser hosts automatically open 3 parallel binary WebSocket data lanes (`/ws/host?deviceId=...&role=data&lane=1..3`) with independent TCP sockets and per-lane ping/reconnect handling.
  - Bulk read RPCs distribute least-loaded round-robin across open data lanes (while keeping metadata, heartbeats, and cancels ordered safely), removing single-WebSocket head-of-line blocking and serialized frame masking bottlenecks.
- **Automatic Direct LAN Peer Handoff (`DeviceHubRegistry`, `LocalHttpServer`, `WebDashboardHtml`):**
  - Added `/api/devices/p2p-connect` SDP offer/answer signaling over the authenticated host WebSocket and `/api/devices/p2p-report` P2P telemetry reporting.
  - When a downloading browser and a `+ Add Device` host browser share a local subnet over HTTPS, transfers negotiate a local host-ICE WebRTC `RTCDataChannel` (`64 KB` framed chunks with `bufferedAmount` backpressure) and stream bytes directly peer-to-peer without doubling Wi-Fi airtime through the phone—falling back seamlessly to the Multi-Lane Phone Hub if WebRTC fails or disconnects.

---

## [1.2.4] - 2026-12-17

**Build `#22`** — Native Android TLS (`SSLSocket` / Conscrypt) fast path and pooled `ByteBuffer` reuse for fallback `SSLEngine` connections.

### Changed
- **Native TLS `SSLSocket` Fast Path (`TlsStreamChannel`, `LocalHttpServer`):**
  - Added `TlsStreamChannel.tryCreateNativeServerSocket()` using `SSLSocketFactory.createSocket(Socket, InputStream, autoClose)` so TLS ClientHello (`0x16`) connections upgrade straight into the platform's native `SSLSocket` (Android Conscrypt / BoringSSL or JVM JSSE) while preserving same-port plain `http://` → `https://` `307` redirection.
  - Eliminates the Kotlin `SSLEngine` wrap/unwrap loop, duplicate `1 MB` `rawOut` buffer allocation, and `1.5 MB` per-socket `ByteBuffer` allocations on supported devices, cutting CPU and GC pressure across 4-stream encrypted transfers.
- **Bounded 512 KB `ByteBuffer` Pool for `TlsStreamChannel` Fallback:**
  - Implemented `Closeable` with an atomic single-release guard (`released`) and bounded 36-buffer `ArrayBlockingQueue` pool (`POOLED_BUFFER_BYTES = 512 KB`) inside `TlsStreamChannel` so older Android devices falling back to `SSLEngine` reuse existing buffers across repeated Range requests instead of allocating and GC'ing 1.5 MB per connection.

---

## [1.2.3] - 2026-12-17

**Build `#21`** — Chunked, parallel, and automatically resumable multi-stream uploads to the phone alongside 3x concurrent small-file uploads.

### Added
- **Chunked, Parallel & Resumable Upload Engine (`VirtualStorage`, `LocalHttpServer`, `ServerService`):**
  - Added `/api/upload/init`, `/api/upload/chunk`, `/api/upload/finish`, and `/api/upload/abort` endpoints supporting concurrent out-of-order offset writes via `FileChannel` (`pwrite`) directly into the target directory on local storage (instant zero-copy atomic rename on finish) and staged SAF writes.
  - Added upload session resume fingerprinting (`path + name + size + lastModified`) so interrupted multi-gigabyte uploads skip already-received chunks automatically when re-sent, while explicit aborts and server shutdown clean up temporary `.upload_*` files immediately.
- **3-Stream Browser Upload Pipeline (`WebDashboardHtml`):**
  - Uploads `>= 8 MB` automatically split into `4 MB / 8 MB / 16 MB` chunks across **3 parallel XHR streams** with `10s` stall detection, exponential-backoff retries, per-chunk high-water byte accounting, and accurate resumed speed/ETA metrics (`resumedBytes`).
  - Queued small files (`< 8 MB`) now upload **3 at a time concurrently** instead of strictly one-by-one.

---

## [1.2.2] - 2026-12-17

**Build `#20`** — Higher sustained LAN transfer speeds, steady EMA speed & monotonic time-left ETA, and continuous real-time disk writes without end-of-transfer finalizing pauses.

### Changed
- **Real-Time 4 MB Disk Writes & Zero End-of-Transfer Tail Queue (`WebDashboardHtml`):**
  - Switched both file and ZIP disk-picker writers to `MAX_IN_FLIGHT_WRITES = 1` with **4 MB zero-copy `.subarray()` slices** (`WRITE_SLICE_BYTES`), committing every chunk directly to disk during the transfer so `0 MB` of queued writes remain at 100%.
  - Guarded `writer.close()` behind a `400 ms` delayed timer so `Completing disk write...` only appears if the OS filesystem lock takes >400 ms instead of flashing/stalling at 99.9%.
  - Tuned browser parallel Range workers from 6 to **4 non-contended streams** (`Math.min(4, parts.length)`) to eliminate Android UFS flash random-read seek contention and sustain higher real-world throughput alongside updated **4-Stream** UI indicators and `runLanSpeedTest()`.
- **Consistent Speed & Monotonic Time-Left ETA (`WebDashboardHtml`):**
  - Upgraded `recordTransferSample()` to use a 6-second sample window blended (`65%` / `35%`) with cumulative rate, smoothed through a 2-second time-constant EMA (`emaSpeedBps`), and projected into an asymmetric smoothed ETA (`displayEtaSec`) that counts down steadily without jumping upward on minor speed dips, paired with `500 ms` text cadence updates in `updateTxCardInPlace()`.
- **Server TLS, WebSocket & Read-Ahead Throughput (`TlsStreamChannel`, `WebSocketTransport`, `LocalHttpServer`):**
  - Raised TLS `netIn` / `appIn` buffers to **512 KB** and batched consecutive already-buffered TLS records in `fillAppIn()` up to **128 KB** per read, removing 16 KB HTTPS upload/read unwrap stalls.
  - Eliminated the duplicate 4 MB `copyOfRange` allocation on incoming WebSocket binary RPC frames by splitting the 8-byte header directly inside `readFrame()`.
  - Enlarged `bufferPool2M` to **32**, deepened Path 2 read-ahead & remote urgent slab prefetch queues to **4** for large transfers, and capped Path 2's initial chunk at **512 KB** for faster first-byte response.

---

## [1.2.1] - 2026-12-16

**Build `#19`** — Sustained multi-gigabyte (8–10 GB+) LAN transfer throughput without mid-transfer pauses or 99.9% finalizing hangs.

### Added
- **Direct Stream Action in Download Dialog (`WebDashboardHtml`):** Added a **Direct Stream** button alongside **Confirm & Download** inside `#dlConfirmModal` so users saving huge files on Windows/Chromium can skip browser `.crswap` post-write security scanning at 100% whenever desired.
- **Seekable SAF Zero-Copy Channel (`VirtualStorage`):** Implemented `openFileChannel()` on `openUriStreamHandle()` when a SAF `ParcelFileDescriptor` is backed by a seekable file, unlocking kernel `FileChannel.transferTo` on SAF mounts in HTTP mode with safe active-descriptor cleanup.

### Changed
- **Adaptive 16 MB Chunking & Byte-Budgeted Reorder Window (`WebDashboardHtml`):**
  - Scaled browser multi-stream chunk size up to **16 MB** (`getOptimalChunkSize()`) for transfers `>= 2 GB`, cutting HTTP/TLS/SAF round trips by ~4x, and eliminated redundant intermediate `Uint8Array` coalescing copies for chunks `>= 2 MB`.
  - Replaced the fixed `MAX_READY_WINDOW = 6` cap with a byte-budgeted **128 MB / 24-part** sliding reorder window (`MAX_READY_BYTES`) so healthy streams never stall behind a momentary single-stream hiccup.
  - Lowered chunk stall timeouts from `9000 ms` to `3500 ms` (headers) / `4000 ms` (body) with fast backoff retries (`[60, 160, 320, 600, 1000]` ms) and `cache: 'no-store'`.
- **Server Socket, TLS, Upload & Remote Hub Pipelining (`LocalHttpServer`, `VirtualStorage`, `TlsStreamChannel`, `WebSocketTransport`):**
  - Wrapped local and SAF upload streams in **2 MB `BufferedOutputStream`** (`2 MB` copy buffer), raised socket buffers (`4 MB` `SO_RCVBUF`, `512 KB` `BufferedInputStream`, `1 MB` `BufferedOutputStream`), raised TLS `ByteBuffer` sizes (`256 KB` / `512 KB`), and extended `POST /api/upload` socket timeout to `60s`.
  - Upgraded `MultipartPartInputStream` to a `512 KB` lazy-compacted buffer with a **Boyer-Moore-Horspool** boundary scanner.
  - Added `60s` SAF directory/node cache TTL with per-directory query coalescing, avoided interrupting `readAheadExecutor` threads on clean EOF completions, and avoided redundant per-request `User-Agent` parsing.
  - Upgraded remote host (`+ Add Device`) attachment downloads to **4 MB** slabs with **3-deep urgent sliding prefetch (`12 MB` in flight)**, `MAX_FRAME_BYTES = 12 MB`, and `16 MB` WebSocket backpressure pacing.

### Fixed
- **99.9% Tail Flush & Disk Queue Bloat (`WebDashboardHtml`):** Strictly capped in-flight `FileSystemWritableFileStream.writer.write()` calls to **2** (`MAX_IN_FLIGHT_WRITES = 2`) in both single-file and ZIP disk-picker transfers so dirty OS page buffers never accumulate behind `writer.close()`, and updated `saving` status display to show `Completing disk write...` instead of a misleading `< 1s left`.

---

## [1.2.0] - 2026-12-16

**Build `#18`** — Zero-blink instant track switching, true direct 4K HEVC playback without false transcoding, and Activity summary preview + filterable All Activity inner page.

### Added
- **Capped Activity Summary & Inner "All Activity" View (`ActivityScreen`, `MainActivity`, `MainViewModel`):**
  - Capped each section on the **Activity** summary tab (**Central Hub Devices**, **Connected & Known Viewers**, **Recent Session Transfers**, **Hub & Device History**) to up to **5** items paired with a Material 3 **View all** action.
  - Added an **All Activity** inner view page featuring top category filters (**All**, **Devices**, **Viewers**, **Transfers**, **History**), full untruncated lists, system Back navigation, and an upper back button only in the top bar.
- **Local Phone Engine Prefetch & Segment Caching (`JellyfinMediaEngine`):** Added bounded LRU segment caching (`10` segments), in-flight segment deduplication, `prewarmRemuxStartup()`, background `seq + 1` / `seq + 2` segment prefetching, and GOP-aligned sparse MKV audio endpoints for local phone playback.

### Changed
- **Zero-Blink Double-Buffered Track & Audio Delay Switching (`WebDashboardHtml`):** Upgraded `performWarmMseSwap()` to derive updated track URLs locally without an extra `/playback-info` round trip and perform atomic standby `<video>` pre-roll (`standbySwapMse()`) synced to the active timestamp, eliminating visible `< 1s` flashes and `"Preparing audio..."` stalls.
- **Player Loading Copy Cleanup:** Removed `"Buffering..."`, `"Starting playback..."`, and `"Preparing audio..."` text overlays in favor of a spinner-only stall indicator and clean `'Loading...'` initial label.

### Fixed
- **False 4K 10-bit HEVC Hardware Transcode Fallback (`ContainerInspector`, `WebDashboardHtml`, `RemoteMediaBridge`, `JellyfinMediaEngine`):** Fixed RFC 6381 `buildRfcCodecString()` bit-reversal of HEVC `general_profile_compatibility_flags` (`Integer.reverse`) so 4K 10-bit MKVs advertise valid strings like `hvc1.2.4.L150.B0`, stopped cross-family MSE substitution to `avc1`, expanded HEVC `isTypeSupported` probing across `L120`/`L150`, and capped any genuine 4K fallback transcode at `1280x720` for smooth real-time Android encoding.

## [1.1.4] - 2026-12-16

**Build `#17`** — Instant startup, smooth uninterrupted Hub playback, and zero-pause track switching.

### Fixed
- **5–6 Second Mid-Playback Pauses & Stutters (`RemoteMediaBridge`, `LocalHttpServer`, `WebDashboardHtml`):**
  - Lowered remote MSE concurrent segment fetches to 2 (`lookaheadSec = 32s` / `20s`) and prioritized urgent active-playback reads on the host WebSocket ahead of throttled background prefetches so active frames never starve behind prefetch traffic.
  - Replaced single-attempt immediate `Remux` → `Transcode` resets with 4-attempt exponential backoff retries on transient HTTP/network blips, only falling back to transcoding on unrecoverable codec/container errors (`415`/`422`) or exhausted startup retries.
  - Aligned MKV sparse-keyframe remux audio/video segment endpoints to the actual GOP end boundary and flushed every `DirectPlay` media slab immediately after writing to eliminate trailing audio gaps and `BufferedOutputStream` stalls.
  - Pinned metadata probes no longer cancel sequential playback prefetches, cluster anchor discovery runs staggered 2-at-a-time after segment 1, and reduced LRU cache memory bounds prevent ART stop-the-world GC pauses.
- **Instant Playback Startup & Non-Blocking Audio Track / Delay Switching:**
  - Pre-warmed the target playback segment directly from `/playback-info?t=` and `/hls/init.mp4?startSeq=` for instant start on click, and added a non-blocking video loading/buffering overlay.
  - Upgraded audio track switching and debounced audio-delay adjustments (`performWarmMseSwap`) to pre-fetch the target `init.mp4` + live segment in memory while current playback keeps running, swapping seamlessly without freezing video.

---

## [1.1.3] - 2026-12-13

**Build `#16`** — Direct Android Settings deep links for Hotspot, Notifications, and Background Battery.

### Changed
- **Direct Hotspot & Wi-Fi Shortcuts (`HomeScreen`):** Added `DeviceSettingsNavigator` and replaced generic `ACTION_WIRELESS_SETTINGS` with direct Hotspot & Tethering (`WIFI_AP_SETTINGS`, `TETHER_SETTINGS`, AOSP/OneUI/MIUI/ColorOS `TetherSettingsActivity`) and dedicated **Hotspot Settings** + **Wi-Fi Settings** actions when offline.
- **Direct Notifications & Background Battery Settings (`HomeScreen` & `SettingsScreen`):** Split background protection in Settings into separate **Background Battery** (opens Battery Optimization / MIUI per-app battery saver directly instead of App Info) and **Notifications** (`ACTION_APP_NOTIFICATION_SETTINGS` for Servy directly), and routed the Home banner `Fix` button straight to Notifications when blocked or Battery Optimization when restricted.

---

## [1.1.2] - 2026-12-13

**Build `#15`** — Centered Servy container dialogs & cleaner browser save-location prompting.

### Changed
- **Download Save Picker Priority:** Updated the download confirmation dialog (`dlConfirmModal`) to prioritize `window.showSaveFilePicker` over `window.showDirectoryPicker({ mode: 'readwrite' })`, avoiding Chromium's top-center `"Allow this site to edit files?"` folder-permission bubble during file downloads.
- **Unified Centered Modal Containers:** Standardized all Servy web modals (`webSettingsModal`, `promptModal`, `noticeModal`, `dlConfirmModal`) with `.modal-backdrop.modal-center`, responsive viewport clamping, subtle entrance animation, close buttons, backdrop dismissal, and `Escape` key handling.

### Fixed
- **Browser-Default `alert()` Popups Removed:** Replaced native browser `alert()` calls in Multi-Device Hub controls (`addNewDeviceTab`, `renameCurrentDevice`, `removeCurrentDevice`) with Servy's centered `#noticeModal` (`openNotice()`).

---

## [1.1.1] - 2026-12-13

**Build `#14`** — Real-time disk-write progress and instant native browser download streaming.

### Fixed
- **Windows Post-100% "Finalizing file..." Stall:** Replaced serial single-chunk `writable.write()` awaits and network-ahead progress counting with a coalesced pipelined `writable.getWriter()` loop (`8 MB` batching + `writer.ready` backpressure) whose progress bar (`0%–99.9%`) and speed track actual committed disk writes, removing the trailing buffer backlog and the post-100% `"Finalizing file..."` stage.
- **Linux / Brave Late Save Prompt & Double Download:** Removed the in-memory `chunkBlobs` `Blob` buffer fallback so browsers without `showSaveFilePicker` (such as Brave default on Linux, Firefox, and HTTP mode) immediately start a real direct `/api/download` or `/api/zip` browser stream at byte 0—prompting for save location before downloading (when enabled in browser settings) and writing straight to disk with zero duplicate copy.

### Added
- **Custom Download Filename Support (`?name=`):** Added optional `?name=` query override to `/api/download` and `/api/zip` (both local and remote device hub routes) with UTF-8 `Content-Disposition` encoding.

---

## [1.1.0] - 2026-12-13

**Build `#13`** — Background & lock-screen server persistence hardening.

### Added
- **Background Protection Health & Quick Fix:** Live detection of battery optimization exemption and notification permission status (`ServerStateHolder.updateBackgroundHealth`), surfacing a conditional **Home** warning banner (`Fix`) and a **Settings → Keep Running When Locked** row (`Configure` / `Manage`) that open Servy's App Info battery settings directly without requesting restricted Play permissions.
- **Sticky Restart & Swipe-Away Resilience:** Persisted server running intent and port synchronously via `SharedPreferences` (`desired_running`, `desired_port`) so `START_STICKY` restarts (`intent == null`) reliably restore the same server port & TLS identity, and added `android:stopWithTask="false"` plus `onTaskRemoved()` lock/notification re-confirmation.
- **Android 15+ Foreground Service Timeout Handling:** Added `onTimeout(startId, fgsType)` to gracefully stop the HTTP server, clear running state, and display a helpful pause message when Android reaches its `dataSync` foreground execution limit.

### Changed
- **WakeLock & Wi-Fi Lock Renewal:** Switched both `PARTIAL_WAKE_LOCK` and `WIFI_MODE_FULL_HIGH_PERF` locks to non-reference-counted mode and added periodic lock verification and 30-minute WakeLock renewal during active foreground service monitoring.

---

## [1.0.11] - 2026-12-10

**Build `#12`** — Centered Activity summary tile contents.

### Changed
- **Activity Summary Alignment:** Centered the label, value, and subtext both horizontally and vertically inside each of the four Activity summary cards.

---

## [1.0.10] - 2026-12-10

**Build `#11`** — Compact single-row Activity summary widgets.

### Changed
- **Activity Summary Row:** Replaced the 2×2 stats grid on the **Activity** tab with a single horizontal row of four compact, equal-width, equal-height telemetry tiles (**HOSTS**, **SHARED**, **VIEWERS**, **SESSIONS**) with uniform spacing.

---

## [1.0.9] - 2026-12-10

**Build `#10`** — Recent Shared Items ordering and compact Files header icons.

### Changed
- **Home Recent Shared Items:** Renamed **Shared Items** to **Recent Shared Items** and placed the most recently shared files and folders at the very top above the default **Quick Share** workspace.
- **Files Tab Header Icons:** Removed the **All Shared Items** subheader and text-labeled **Folder** / **File** buttons, moving clean **Folder** and **File** icon actions directly into the top-right corner of the **Files** header bar.

---

## [1.0.8] - 2026-12-10

**Build `#9`** — Guard Start Server until a local network is detected.

### Changed
- **Network-Gated Start Server Button:** Kept **Start Server** grey and disabled (`enabled = false`) whenever no Wi-Fi, Hotspot, or local LAN interface is detected, while automatically monitoring foreground network changes so the button enables as soon as Wi-Fi or Hotspot connects (and keeps **Stop Server** enabled whenever the server is running).

---

## [1.0.7] - 2026-12-10

**Build `#8`** — Pull-to-refresh on the Files tab.

### Changed
- **Files Tab Pull-to-Refresh:** Removed the top-bar refresh icon button from the **Files** tab and added Material 3 swipe-down pull-to-refresh (`PullToRefreshBox`) across both the file list and empty directory states.

---

## [1.0.6] - 2026-12-10

**Build `#7`** — Notification icon & description polish.

### Changed
- **Notification Icon & Description:** Standardized `ic_stat_servy` to a crisp `24dp` Android status-bar vector of Servy's S-ribbon logo with a matching steel accent tint, and simplified the ongoing notification description to `"Local file sharing active"` instead of displaying the server URL.

---

## [1.0.5] - 2026-12-10

**Build `#6`** — Streamlined Home Shared Items list.

### Changed
- **Home Shared Items Section:** Removed the redundant `+ Add Folder` button from **Home → Shared Items** (use the **Files** tab to share folders and files), keeping **Quick Share** at the top by default followed by up to 5 most recently added items in newest-first order.

---

## [1.0.4] - 2026-12-10

**Build `#5`** — Removed duplicate Files tab share buttons.

### Changed
- **Files Tab Empty State:** Removed the duplicate **Share Folder** and **Share Files** buttons from the empty state since **Folder** and **File** actions are already pinned in the top toolbar.

---

## [1.0.3] - 2026-12-10

**Build `#4`** — Pure list UI cleanup on Home & Files.

### Changed
- **Flat List Style for Shared Items & Files Tab:** Removed the outer rounded box containers on both the **Home → Shared Items** list and the **Files** tab so folders and files render directly as clean, divider-separated list rows with their details.
- **Removed Redundant Manage Files Button:** Removed the **Manage Files on Phone** button beneath **Shared Items** on the **Home** tab (tapping any shared folder or using the bottom **Files** tab still opens the file browser).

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
