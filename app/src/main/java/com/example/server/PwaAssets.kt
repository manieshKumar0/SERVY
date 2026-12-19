package com.example.server

/**
 * Self-contained Progressive Web App (PWA) manifest, Service Worker, and vector icon assets
 * served by [LocalHttpServer] so browsers on laptops, tablets, and phones can install Servy
 * as a standalone app with offline shell fallback and zero external dependencies.
 */
object PwaAssets {

    const val MANIFEST_PATH = "/manifest.webmanifest"
    const val SERVICE_WORKER_PATH = "/sw.js"
    const val ICON_SVG_PATH = "/pwa-icon.svg"
    const val ICON_192_PATH = "/pwa-icon-192.png"
    const val ICON_512_PATH = "/pwa-icon-512.png"

    val MANIFEST_JSON: String = """
        {
          "name": "Servy — Local File & Media Hub",
          "short_name": "Servy",
          "description": "Fast local Wi-Fi file server, multi-device media hub, and encrypted peer transfers.",
          "start_url": "/",
          "scope": "/",
          "display": "standalone",
          "display_override": ["standalone", "minimal-ui"],
          "orientation": "any",
          "background_color": "#111418",
          "theme_color": "#212529",
          "categories": ["utilities", "productivity", "multimedia"],
          "icons": [
            {
              "src": "/pwa-icon.svg",
              "sizes": "any",
              "type": "image/svg+xml",
              "purpose": "any"
            },
            {
              "src": "/pwa-icon-192.png",
              "sizes": "192x192",
              "type": "image/png",
              "purpose": "any maskable"
            },
            {
              "src": "/pwa-icon-512.png",
              "sizes": "512x512",
              "type": "image/png",
              "purpose": "any maskable"
            }
          ]
        }
    """.trimIndent()

    val ICON_SVG: String = """
        <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 512 512">
          <g transform="scale(0.59122) translate(-76.5 -48)">
            <defs>
              <linearGradient id="b" gradientUnits="userSpaceOnUse" x1="150" y1="60" x2="700" y2="900">
                <stop offset="0" stop-color="#495057"/>
                <stop offset="0.4" stop-color="#343A40"/>
                <stop offset="1" stop-color="#212529"/>
              </linearGradient>
              <linearGradient id="t" gradientUnits="userSpaceOnUse" x1="273" y1="420" x2="651" y2="260">
                <stop offset="0" stop-color="#FFFFFF"/>
                <stop offset="1" stop-color="#A9B3DA"/>
              </linearGradient>
              <linearGradient id="m" gradientUnits="userSpaceOnUse" x1="330" y1="420" x2="690" y2="540">
                <stop offset="0" stop-color="#C3CCEC"/>
                <stop offset="1" stop-color="#656F99"/>
              </linearGradient>
              <linearGradient id="d" gradientUnits="userSpaceOnUse" x1="695" y1="215" x2="745" y2="300">
                <stop offset="0" stop-color="#FFD21A"/>
                <stop offset="1" stop-color="#FA9000"/>
              </linearGradient>
            </defs>
            <path d="M277 50H742C858 50 942 134 942 250V712C942 828 858 912 742 912H277C161 912 77 828 77 712V250C77 134 161 50 277 50Z" fill="url(#b)"/>
            <path d="M408 387C470 408 540 420 600 435C650 449 691 467 691 497C691 535 650 560 588 572C560 553 500 543 420 525C370 513 338 499 321 480Q315 474 315 463C316 430 355 403 408 387Z" fill="url(#m)"/>
            <path d="M643 210Q651 210 651 219V288C651 318 633 337 605 343C540 357 470 370 408 387C355 403 316 430 315 463Q315 474 321 480C292 459 273 430 273 397C273 325 360 262 470 238C530 225 590 216 643 210Z" fill="url(#t)"/>
            <path d="M683 476C710 500 729 530 729 562C729 640 660 700 565 720C480 737 380 754 286 772Q272 774 272 760V695C272 655 300 628 345 620C420 604 510 588 588 572C650 560 691 535 691 497Q691 485 683 476Z" fill="url(#t)"/>
            <circle cx="719.5" cy="256" r="48.5" fill="url(#d)"/>
          </g>
        </svg>
    """.trimIndent()

    /**
     * Minimal, LAN-safe Service Worker:
     * - Caches ONLY static public app-shell assets (never /api/, media streams, downloads, or uploads).
     * - Uses network-first for document navigations so updated dashboards apply immediately,
     *   falling back to a friendly offline reconnect card when the host phone is asleep or off Wi-Fi.
     */
    val SERVICE_WORKER_JS: String = """
        const CACHE_NAME = 'servy-shell-v1';
        const SHELL_ASSETS = [
          '/manifest.webmanifest',
          '/pwa-icon.svg',
          '/pwa-icon-192.png',
          '/pwa-icon-512.png'
        ];

        const OFFLINE_HTML = '<!DOCTYPE html><html lang="en"><head><meta charset="UTF-8">' +
          '<meta name="viewport" content="width=device-width,initial-scale=1">' +
          '<title>Servy — Offline</title>' +
          '<style>body{margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;' +
          'font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif;background:#111418;color:#E2E6EC;padding:24px;}' +
          '.card{max-width:420px;width:100%;background:#181B20;border:1px solid #282E37;border-radius:14px;padding:28px;text-align:center;}' +
          'h1{margin:0 0 8px;font-size:20px;color:#F8F9FA;}p{margin:0 0 20px;font-size:14px;line-height:1.5;color:#9AA2AE;}' +
          'button{background:#FCA311;color:#111418;border:none;border-radius:9px;padding:11px 20px;font-size:14px;font-weight:700;cursor:pointer;}' +
          '</style></head><body><div class="card">' +
          '<h1>Servy Hub Unreachable</h1>' +
          '<p>Make sure Servy is running on your phone and this device is on the same Wi-Fi or Hotspot network.</p>' +
          '<button onclick="location.reload()">Retry Connection</button>' +
          '</div></body></html>';

        self.addEventListener('install', (event) => {
          event.waitUntil(
            caches.open(CACHE_NAME).then((cache) =>
              Promise.all(SHELL_ASSETS.map((url) =>
                cache.add(url).catch(() => {})
              ))
            ).then(() => self.skipWaiting())
          );
        });

        self.addEventListener('activate', (event) => {
          event.waitUntil(
            caches.keys().then((keys) =>
              Promise.all(keys.filter((k) => k !== CACHE_NAME).map((k) => caches.delete(k)))
            ).then(() => self.clients.claim())
          );
        });

        self.addEventListener('fetch', (event) => {
          const req = event.request;
          if (!req || req.method !== 'GET') return;
          let url;
          try { url = new URL(req.url); } catch (_) { return; }
          if (url.origin !== self.location.origin) return;

          // Never cache API, WebSocket, media, upload, download, or thumbnail responses.
          if (url.pathname.startsWith('/api/') || url.pathname.startsWith('/ws/')) {
            return;
          }

          if (SHELL_ASSETS.includes(url.pathname)) {
            event.respondWith(
              caches.match(req).then((cached) => {
                const netFetch = fetch(req).then((res) => {
                  if (res && res.ok) {
                    const copy = res.clone();
                    caches.open(CACHE_NAME).then((cache) => cache.put(req, copy)).catch(() => {});
                  }
                  return res;
                }).catch(() => cached);
                return cached || netFetch;
              })
            );
            return;
          }

          if (req.mode === 'navigate' && url.pathname === '/') {
            event.respondWith(
              fetch(req).catch(() =>
                new Response(OFFLINE_HTML, {
                  status: 503,
                  headers: { 'Content-Type': 'text/html; charset=utf-8', 'Cache-Control': 'no-store' }
                })
              )
            );
          }
        });
    """.trimIndent()
}
