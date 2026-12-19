package com.example.server

object WebDashboardHtml {
    val HTML: String = """
<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0">
<title>Servy</title>
<meta name="theme-color" content="#212529">
<meta name="mobile-web-app-capable" content="yes">
<meta name="apple-mobile-web-app-capable" content="yes">
<meta name="apple-mobile-web-app-status-bar-style" content="black-translucent">
<meta name="apple-mobile-web-app-title" content="Servy">
<link rel="manifest" href="/manifest.webmanifest">
<link rel="apple-touch-icon" href="/pwa-icon-192.png">
<link rel="icon" type="image/svg+xml" href="data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 512 512'%3E%3Cg transform='scale(0.59122) translate(-76.5 -48)'%3E%3Cdefs%3E%3ClinearGradient id='b' gradientUnits='userSpaceOnUse' x1='150' y1='60' x2='700' y2='900'%3E%3Cstop offset='0' stop-color='%23495057'/%3E%3Cstop offset='0.4' stop-color='%23343A40'/%3E%3Cstop offset='1' stop-color='%23212529'/%3E%3C/linearGradient%3E%3ClinearGradient id='t' gradientUnits='userSpaceOnUse' x1='273' y1='420' x2='651' y2='260'%3E%3Cstop offset='0' stop-color='%23FFFFFF'/%3E%3Cstop offset='1' stop-color='%23A9B3DA'/%3E%3C/linearGradient%3E%3ClinearGradient id='m' gradientUnits='userSpaceOnUse' x1='330' y1='420' x2='690' y2='540'%3E%3Cstop offset='0' stop-color='%23C3CCEC'/%3E%3Cstop offset='1' stop-color='%23656F99'/%3E%3C/linearGradient%3E%3ClinearGradient id='d' gradientUnits='userSpaceOnUse' x1='695' y1='215' x2='745' y2='300'%3E%3Cstop offset='0' stop-color='%23FFD21A'/%3E%3Cstop offset='1' stop-color='%23FA9000'/%3E%3C/linearGradient%3E%3C/defs%3E%3Cpath d='M277 50H742C858 50 942 134 942 250V712C942 828 858 912 742 912H277C161 912 77 828 77 712V250C77 134 161 50 277 50Z' fill='url(%23b)'/%3E%3Cpath d='M408 387C470 408 540 420 600 435C650 449 691 467 691 497C691 535 650 560 588 572C560 553 500 543 420 525C370 513 338 499 321 480Q315 474 315 463C316 430 355 403 408 387Z' fill='url(%23m)'/%3E%3Cpath d='M643 210Q651 210 651 219V288C651 318 633 337 605 343C540 357 470 370 408 387C355 403 316 430 315 463Q315 474 321 480C292 459 273 430 273 397C273 325 360 262 470 238C530 225 590 216 643 210Z' fill='url(%23t)'/%3E%3Cpath d='M683 476C710 500 729 530 729 562C729 640 660 700 565 720C480 737 380 754 286 772Q272 774 272 760V695C272 655 300 628 345 620C420 604 510 588 588 572C650 560 691 535 691 497Q691 485 683 476Z' fill='url(%23t)'/%3E%3Ccircle cx='719.5' cy='256' r='48.5' fill='url(%23d)'/%3E%3C/g%3E%3C/svg%3E">
<script>
(function(){
  try {
    var saved = localStorage.getItem('servy_theme');
    var t = (saved === 'dark' || saved === 'light')
      ? saved
      : (window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light');
    document.documentElement.setAttribute('data-theme', t);
  } catch (_) {}
})();
</script>
<style>
:root {
  --s50: #F8F9FA;
  --s100: #E9ECEF;
  --s200: #DEE2E6;
  --s300: #CED4DA;
  --s400: #ADB5BD;
  --s500: #6C757D;
  --s600: #495057;
  --s700: #343A40;
  --s800: #212529;
  --white: #FFFFFF;
  --topbar-bg: rgba(248, 249, 250, 0.92);
  --live: #2F855A;
  --danger: #B42318;
  --vlc: #FCA311;
  --radius: 12px;
}
html[data-theme="dark"] {
  --s50: #111418;
  --s100: #1A1E24;
  --s200: #282E37;
  --s300: #343C47;
  --s400: #6C7582;
  --s500: #9AA2AE;
  --s600: #C2C8D1;
  --s700: #E2E6EC;
  --s800: #F8F9FA;
  --white: #181B20;
  --topbar-bg: rgba(17, 20, 24, 0.92);
  --live: #3FB978;
  --danger: #F87171;
  color-scheme: dark;
}
* { box-sizing: border-box; margin: 0; padding: 0; }
body {
  font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Inter, sans-serif;
  background: var(--s50);
  color: var(--s800);
  min-height: 100vh;
  transition: background-color 0.18s ease, color 0.18s ease;
  -webkit-font-smoothing: antialiased;
}
button {
  font-family: inherit;
  cursor: pointer;
  border: none;
  background: none;
  color: inherit;
}
.hidden { display: none !important; }

.topbar {
  position: sticky;
  top: 0;
  z-index: 20;
  background: var(--topbar-bg);
  backdrop-filter: blur(10px);
  border-bottom: 1px solid var(--s200);
}
.topbar-inner {
  max-width: 1280px;
  margin: 0 auto;
  padding: 10px 20px;
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.brand {
  display: flex;
  align-items: center;
  gap: 10px;
  font-weight: 700;
  font-size: 17px;
  letter-spacing: -0.02em;
}
.brand-wordmark {
  height: 30px;
  width: auto;
  display: block;
}
.brand-wordmark-text { fill: var(--s800); }
.badge {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 4px 9px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 600;
  background: var(--s100);
  color: var(--live);
  border: 1px solid var(--s200);
}
.spacer { flex: 1; }

.search-wrap {
  position: relative;
  width: 210px;
  max-width: 100%;
}
.search-wrap svg {
  position: absolute;
  left: 11px;
  top: 50%;
  transform: translateY(-50%);
  color: var(--s500);
  pointer-events: none;
}
.search-input {
  width: 100%;
  height: 36px;
  padding: 0 12px 0 34px;
  border-radius: 9px;
  border: 1px solid var(--s200);
  background: var(--white);
  color: var(--s800);
  font-size: 13px;
  outline: none;
  transition: border-color 0.15s;
}
.search-input:focus { border-color: var(--s600); }

.btn {
  height: 36px;
  padding: 0 13px;
  border-radius: 9px;
  font-size: 13px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  gap: 7px;
  text-decoration: none;
  transition: background 0.15s, transform 0.1s;
}
.btn:active { transform: scale(0.98); }
.btn:disabled { opacity: 0.45; cursor: not-allowed; }
.btn-primary { background: var(--s800); color: var(--s50); }
.btn-primary:hover:not(:disabled) { background: var(--s700); }
.btn-soft { background: var(--s100); color: var(--s700); border: 1px solid var(--s200); }
.btn-soft:hover:not(:disabled) { background: var(--s200); }
.btn-icon {
  width: 36px;
  height: 36px;
  padding: 0;
  justify-content: center;
  border-radius: 9px;
  background: var(--white);
  border: 1px solid var(--s200);
  color: var(--s600);
  display: inline-flex;
  align-items: center;
}
.btn-icon:hover { background: var(--s100); color: var(--s800); }

.main {
  max-width: 1280px;
  margin: 0 auto;
  padding: 18px 20px 100px;
}

.subbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 16px;
}
.breadcrumbs {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px;
  font-size: 14px;
  font-weight: 600;
}
.crumb {
  padding: 5px 9px;
  border-radius: 7px;
  color: var(--s500);
  transition: background 0.15s, color 0.15s;
}
.crumb:hover { background: var(--s100); color: var(--s800); }
.crumb.current { color: var(--s800); background: var(--s100); }
.crumb-sep { color: var(--s400); font-size: 12px; }

.pills {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}
.pill {
  padding: 6px 12px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 600;
  color: var(--s500);
  background: var(--s100);
}
.pill:hover { color: var(--s800); background: var(--s200); }
.pill.active { background: var(--s800); color: var(--s50); }

.drop-strip {
  border: 1.5px dashed var(--s300);
  background: var(--white);
  border-radius: var(--radius);
  padding: 13px 18px;
  margin-bottom: 16px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  color: var(--s500);
  font-size: 13px;
}
.drop-strip-left { display: flex; align-items: center; gap: 10px; }

.grid-view {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 16px;
}
.card {
  position: relative;
  background: var(--white);
  border: 1px solid var(--s200);
  border-radius: 14px;
  padding: 0;
  display: flex;
  flex-direction: column;
  overflow: visible;
  transition: border-color 0.16s, transform 0.16s, box-shadow 0.16s;
  user-select: none;
  cursor: pointer;
}
.card:hover {
  border-color: var(--s400);
  box-shadow: 0 10px 28px rgba(0, 0, 0, 0.18);
  transform: translateY(-2px);
}
.card.menu-open { z-index: 30; }
.card.selected { border-color: var(--vlc); box-shadow: inset 0 0 0 1px var(--vlc); }
.card-media {
  position: relative;
  width: 100%;
  aspect-ratio: 3 / 4;
  border-radius: 13px 13px 0 0;
  overflow: hidden;
  background: linear-gradient(155deg, var(--s100) 0%, var(--s200) 100%);
  display: grid;
  place-items: center;
}
.card-media.folder-media {
  background: linear-gradient(155deg, #27303f 0%, #161b24 100%);
  color: #f8f9fa;
}
.card-media.video-media {
  background: linear-gradient(155deg, #1b2230 0%, #0f131a 100%);
  color: #c2c8d1;
}
.card-poster {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
  z-index: 1;
}
.card-poster.is-hidden { display: none; }
.card-media-fallback {
  display: grid;
  place-items: center;
  width: 64px;
  height: 64px;
  border-radius: 16px;
  background: rgba(255, 255, 255, 0.08);
  color: inherit;
  border: 1px solid rgba(255, 255, 255, 0.12);
}
.card-media:not(.folder-media):not(.video-media) .card-media-fallback {
  background: var(--white);
  color: var(--s700);
  border: 1px solid var(--s200);
}
.card-media-fallback svg { width: 30px; height: 30px; }
.card-media-play {
  position: absolute;
  inset: 0;
  z-index: 2;
  display: grid;
  place-items: center;
  background: linear-gradient(to top, rgba(10, 12, 16, 0.48) 0%, rgba(10, 12, 16, 0) 45%);
  opacity: 0;
  transition: opacity 0.16s ease;
  pointer-events: none;
}
.card:hover .card-media-play { opacity: 1; }
.card-media-play-badge {
  width: 52px;
  height: 52px;
  border-radius: 999px;
  background: rgba(17, 20, 24, 0.72);
  border: 1px solid rgba(255, 255, 255, 0.24);
  color: #ffffff;
  display: grid;
  place-items: center;
  backdrop-filter: blur(8px);
}
.card-media-dl {
  position: absolute;
  top: 10px;
  right: 10px;
  z-index: 4;
}
.card-media .dl-btn {
  width: 36px;
  height: 36px;
  border-radius: 10px;
  background: rgba(17, 20, 24, 0.72);
  border: 1px solid rgba(255, 255, 255, 0.18);
  color: #f8f9fa;
  backdrop-filter: blur(8px);
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.28);
}
.card-media .dl-btn:hover {
  background: var(--vlc);
  border-color: var(--vlc);
  color: #111418;
}
.card-media .card-prog {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  height: 4px;
  border-radius: 0;
  margin-top: 0;
  z-index: 3;
  background: rgba(0, 0, 0, 0.45);
}
.card-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 11px 10px 11px 13px;
  background: var(--white);
  border-radius: 0 0 13px 13px;
  border-top: 1px solid var(--s100);
}
.card-foot-info {
  min-width: 0;
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.card-menu-wrap {
  position: relative;
  flex-shrink: 0;
}
.card-menu-btn {
  width: 32px;
  height: 32px;
  border-radius: 8px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: var(--s500);
  transition: background 0.14s, color 0.14s;
}
.card-menu-btn:hover,
.card.menu-open .card-menu-btn {
  background: var(--s100);
  color: var(--s800);
}
.card-menu-pop {
  position: absolute;
  right: 0;
  bottom: calc(100% + 6px);
  min-width: 176px;
  background: var(--white);
  border: 1px solid var(--s200);
  border-radius: 11px;
  padding: 5px;
  box-shadow: 0 14px 36px rgba(0, 0, 0, 0.28);
  z-index: 50;
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.card-menu-item {
  width: 100%;
  text-align: left;
  padding: 8px 10px;
  border-radius: 7px;
  font-size: 12.5px;
  font-weight: 600;
  color: var(--s700);
  display: flex;
  align-items: center;
  gap: 8px;
  transition: background 0.12s, color 0.12s;
}
.card-menu-item:hover {
  background: var(--s100);
  color: var(--s800);
}
.card-actions {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  flex-shrink: 0;
}
.sel-check {
  width: 24px;
  height: 24px;
  border-radius: 7px;
  border: 1.5px solid var(--s300);
  background: var(--white);
  color: transparent;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  cursor: pointer;
  transition: background 0.14s, border-color 0.14s, color 0.14s;
}
.sel-check:hover { border-color: var(--s600); background: var(--s50); }
.sel-check[aria-checked="true"],
.card.selected .sel-check,
.list-row.selected .sel-check {
  background: var(--s800);
  border-color: var(--s800);
  color: var(--s50);
}
.dl-btn {
  width: 32px;
  height: 32px;
  border-radius: 8px;
  border: 1px solid var(--s200);
  background: var(--s50);
  color: var(--s700);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  text-decoration: none;
  flex-shrink: 0;
  transition: background 0.14s, color 0.14s, border-color 0.14s;
}
.dl-btn:hover { background: var(--s800); color: var(--s50); border-color: var(--s800); }
.icon-box {
  width: 44px;
  height: 44px;
  border-radius: 10px;
  background: var(--s100);
  color: var(--s700);
  display: grid;
  place-items: center;
  overflow: hidden;
  flex-shrink: 0;
}
.icon-box.folder { background: var(--s800); color: var(--s50); }
.icon-box img.thumb { width: 100%; height: 100%; object-fit: cover; }

.item-name {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--s800);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.item-meta {
  font-size: 11.5px;
  color: var(--s500);
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
@media (max-width: 980px) {
  .grid-view { grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 14px; }
}
@media (max-width: 640px) {
  .grid-view { grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 11px; }
  .card-foot { padding: 9px 7px 9px 10px; }
  .card-media .dl-btn { width: 32px; height: 32px; }
}
@media (max-width: 360px) {
  .grid-view { grid-template-columns: minmax(0, 1fr); }
}

.list-view {
  background: var(--white);
  border: 1px solid var(--s200);
  border-radius: var(--radius);
  overflow: hidden;
}
.list-row {
  display: grid;
  grid-template-columns: 32px 40px 1fr 90px 38px;
  align-items: center;
  gap: 10px;
  padding: 10px 14px;
  border-bottom: 1px solid var(--s100);
  transition: background 0.12s;
  cursor: pointer;
}
.list-row:last-child { border-bottom: none; }
.list-row:hover { background: var(--s100); }
.list-row.selected { background: var(--s100); }
.list-row .icon-box { width: 34px; height: 34px; border-radius: 8px; }
.list-size { font-size: 12px; color: var(--s500); text-align: right; font-variant-numeric: tabular-nums; }
.batch-bar {
  margin-bottom: 12px;
  padding: 10px 14px;
  border-radius: var(--radius);
  border: 1px solid var(--s300);
  background: var(--white);
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
  box-shadow: 0 4px 14px rgba(0, 0, 0, 0.06);
}
.batch-bar-left, .batch-bar-right {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
.batch-count {
  font-size: 13px;
  font-weight: 700;
  color: var(--s800);
  margin-right: 4px;
  font-variant-numeric: tabular-nums;
}

.cw-strip {
  margin-bottom: 14px;
  padding: 12px 14px 14px;
  border-radius: var(--radius);
  border: 1px solid var(--s200);
  background: var(--white);
}
.cw-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 10px;
}
.cw-title {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  font-size: 13px;
  font-weight: 700;
  color: var(--s800);
}
.cw-title-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--vlc);
  flex-shrink: 0;
}
.cw-sub {
  font-size: 11.5px;
  color: var(--s500);
  font-variant-numeric: tabular-nums;
}
.cw-row {
  display: flex;
  gap: 10px;
  overflow-x: auto;
  padding-bottom: 2px;
  scroll-snap-type: x proximity;
}
.cw-card {
  position: relative;
  flex: 0 0 236px;
  max-width: 260px;
  background: var(--s50);
  border: 1px solid var(--s200);
  border-radius: 12px;
  padding: 11px 12px 13px;
  display: flex;
  flex-direction: column;
  gap: 7px;
  cursor: pointer;
  overflow: hidden;
  scroll-snap-align: start;
  transition: border-color 0.14s, background 0.14s;
}
.cw-card:hover {
  border-color: var(--vlc);
  background: var(--s100);
}
.cw-card-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.cw-play-pill {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 3px 8px;
  border-radius: 999px;
  background: rgba(252, 163, 17, 0.16);
  color: #c77700;
  font-size: 11px;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}
html[data-theme="dark"] .cw-play-pill { color: #ffc266; }
.cw-remove {
  width: 24px;
  height: 24px;
  border-radius: 6px;
  color: var(--s500);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 15px;
  line-height: 1;
}
.cw-remove:hover { background: var(--s200); color: var(--s800); }
.cw-name {
  font-size: 13px;
  font-weight: 600;
  color: var(--s800);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.cw-meta {
  font-size: 11px;
  color: var(--s500);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  font-variant-numeric: tabular-nums;
}
.cw-track {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  height: 4px;
  background: var(--s200);
}
.cw-fill {
  height: 100%;
  background: var(--vlc);
  transition: width 0.2s;
}
.card-prog {
  height: 3px;
  border-radius: 99px;
  background: var(--s200);
  overflow: hidden;
  margin-top: 2px;
}
.card-prog-fill {
  height: 100%;
  background: var(--vlc);
}

@media (max-width: 640px) {
  .list-row { grid-template-columns: 28px 36px 1fr 72px 36px; gap: 8px; padding: 10px 10px; }
  .search-wrap { width: 100%; order: 5; }
}

.empty {
  text-align: center;
  padding: 56px 20px;
  color: var(--s500);
}
.empty svg { color: var(--s400); margin-bottom: 10px; }
.empty p { font-size: 14px; font-weight: 500; }

.pagination-bar {
  margin-top: 14px;
  padding: 12px 16px;
  border-radius: var(--radius);
  border: 1px solid var(--s200);
  background: var(--white);
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
}
.pagination-info {
  font-size: 12.5px;
  color: var(--s500);
  font-variant-numeric: tabular-nums;
}
.pagination-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.drop-overlay {
  position: fixed;
  inset: 0;
  z-index: 60;
  background: rgba(17, 20, 24, 0.72);
  backdrop-filter: blur(4px);
  display: grid;
  place-items: center;
}
.drop-box {
  background: var(--white);
  color: var(--s800);
  padding: 36px 48px;
  border-radius: 20px;
  border: 2px dashed var(--s600);
  text-align: center;
}
.drop-box h3 { font-size: 18px; margin-top: 10px; }

.upload-panel {
  position: fixed;
  right: 20px;
  bottom: 20px;
  z-index: 45;
  width: 320px;
  max-width: calc(100vw - 40px);
  background: var(--white);
  border: 1px solid var(--s200);
  border-radius: 14px;
  box-shadow: 0 12px 30px rgba(0,0,0,0.18);
  padding: 12px 14px;
}
.upload-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 13px;
  font-weight: 600;
  margin-bottom: 8px;
}
.upload-item { font-size: 12px; margin-top: 8px; }
.upload-row { display: flex; justify-content: space-between; align-items: center; gap: 8px; color: var(--s700); }
.upload-name { white-space: nowrap; overflow: hidden; text-overflow: ellipsis; flex: 1; }
.bar-track {
  height: 5px;
  border-radius: 99px;
  background: var(--s100);
  overflow: hidden;
  margin-top: 4px;
}
.bar-fill { height: 100%; background: var(--s800); width: 0%; transition: width 0.1s; }

/* Cinematic Modal Stage (always dark theater UI) */
.modal-backdrop {
  position: fixed;
  inset: 0;
  z-index: 50;
  background: rgba(12, 14, 17, 0.92);
  backdrop-filter: blur(8px);
  display: flex;
  flex-direction: column;
  align-items: stretch;
  justify-content: center;
  padding: 12px;
}
.modal-backdrop.modal-center {
  z-index: 70;
  background: rgba(17, 20, 24, 0.54);
  align-items: center;
  justify-content: center;
  padding: 20px;
}
.modal-bar {
  width: 100%;
  max-width: none;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  color: #F8F9FA;
  margin-bottom: 8px;
  flex-shrink: 0;
}
.modal-title {
  font-size: 14px;
  font-weight: 600;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.modal-btns { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.modal-btn {
  height: 34px;
  padding: 0 12px;
  border-radius: 8px;
  background: rgba(248, 249, 250, 0.14);
  color: #F8F9FA;
  font-size: 12px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  text-decoration: none;
}
.modal-btn:hover { background: rgba(248, 249, 250, 0.25); }
.modal-btn:disabled { opacity: 0.35; cursor: not-allowed; }
.modal-stage {
  position: relative;
  width: 100%;
  max-width: none;
  flex: 1;
  min-height: 0;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  background: #0d0f12;
  border-radius: 14px;
  overflow: hidden;
}
.modal-stage img {
  max-width: 100%;
  max-height: 100%;
  object-fit: contain;
  outline: none;
}
.modal-stage pre {
  width: 100%;
  height: 100%;
  max-height: 100%;
  overflow: auto;
  padding: 20px;
  background: var(--s50);
  color: var(--s800);
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 13px;
  line-height: 1.5;
  white-space: pre-wrap;
}
.modal-stage iframe {
  width: 100%;
  height: 100%;
  border: none;
  background: #FFFFFF;
}
.stage-fallback {
  padding: 40px 24px;
  text-align: center;
  color: #DEE2E6;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 14px;
  max-width: 480px;
}
.stage-fallback p { font-size: 14px; color: #ADB5BD; }
.audio-stage {
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
  background: radial-gradient(circle at top, #1f242b 0%, #0d0f12 72%);
}
.audio-card {
  width: min(520px, 100%);
  background: rgba(24, 27, 32, 0.92);
  border: 1px solid rgba(255, 255, 255, 0.12);
  border-radius: 18px;
  padding: 28px 24px;
  color: #F8F9FA;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 16px;
  box-shadow: 0 24px 48px rgba(0,0,0,0.45);
}
.audio-art {
  width: 96px;
  height: 96px;
  border-radius: 22px;
  background: rgba(252, 163, 17, 0.16);
  color: var(--vlc);
  display: grid;
  place-items: center;
}
.audio-card audio {
  width: 100%;
  height: 42px;
}

/* VLC-Style Video Player */
.vlc-player {
  position: relative;
  width: 100%;
  height: 100%;
  background: #08090b;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
  user-select: none;
}
.vlc-player:fullscreen {
  width: 100vw;
  height: 100vh;
}
.vlc-player.idle { cursor: none; }
.vlc-video-wrap {
  position: relative;
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
  transition: transform 0.2s ease;
}
.vlc-video-wrap video {
  position: absolute;
  inset: 0;
  margin: auto;
  width: 100%;
  height: 100%;
  object-fit: contain;
  outline: none;
}
.vlc-gesture {
  position: absolute;
  inset: 0;
  z-index: 2;
}
.vlc-sub {
  position: absolute;
  left: 50%;
  bottom: 84px;
  transform: translateX(-50%);
  z-index: 3;
  max-width: 84%;
  text-align: center;
  color: #FFFFFF;
  font-weight: 600;
  line-height: 1.38;
  text-shadow: 0 2px 6px rgba(0,0,0,0.95), 0 0 2px #000;
  background: rgba(12, 14, 17, 0.56);
  padding: 4px 12px;
  border-radius: 7px;
  pointer-events: none;
  white-space: pre-line;
  transition: bottom 0.2s;
}
.vlc-player.idle .vlc-sub { bottom: 28px; }
.vlc-sub.sm { font-size: 14px; }
.vlc-sub.md { font-size: 19px; }
.vlc-sub.lg { font-size: 25px; }

.vlc-osd {
  position: absolute;
  top: 64px;
  right: 20px;
  z-index: 5;
  padding: 7px 13px;
  border-radius: 8px;
  background: rgba(20, 23, 27, 0.86);
  border: 1px solid rgba(255,255,255,0.14);
  color: #F8F9FA;
  font-size: 13px;
  font-weight: 600;
  pointer-events: none;
}

.vlc-alert {
  position: absolute;
  top: 56px;
  left: 50%;
  transform: translateX(-50%);
  z-index: 6;
  background: rgba(24, 27, 32, 0.94);
  border: 1px solid rgba(252, 163, 17, 0.5);
  color: #F8F9FA;
  padding: 8px 14px;
  border-radius: 10px;
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 12px;
  max-width: calc(100% - 32px);
}
.vlc-alert-btn {
  padding: 4px 10px;
  border-radius: 6px;
  background: var(--vlc);
  color: #111;
  font-weight: 700;
  font-size: 11px;
  white-space: nowrap;
}

.vlc-restart-pill {
  padding: 4px 10px;
  border-radius: 999px;
  background: rgba(252, 163, 17, 0.22);
  border: 1px solid rgba(252, 163, 17, 0.45);
  color: #ffc266;
  font-size: 11.5px;
  font-weight: 600;
  white-space: nowrap;
  cursor: pointer;
}
.vlc-restart-pill:hover { background: rgba(252, 163, 17, 0.34); }
.vlc-next-up {
  position: absolute;
  right: 18px;
  bottom: 92px;
  z-index: 6;
  width: min(320px, calc(100% - 36px));
  background: rgba(16, 19, 24, 0.94);
  border: 1px solid rgba(252, 163, 17, 0.55);
  border-radius: 14px;
  padding: 12px 14px;
  color: #F8F9FA;
  box-shadow: 0 14px 36px rgba(0,0,0,0.55);
  backdrop-filter: blur(10px);
  transition: bottom 0.2s ease;
}
.vlc-player.idle .vlc-next-up { bottom: 26px; }
.vlc-next-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 4px;
}
.vlc-next-kicker {
  font-size: 11px;
  font-weight: 700;
  text-transform: uppercase;
  letter-spacing: 0.05em;
  color: #ffc266;
  font-variant-numeric: tabular-nums;
}
.vlc-next-close {
  width: 24px;
  height: 24px;
  border-radius: 6px;
  color: #ADB5BD;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 15px;
}
.vlc-next-close:hover { background: rgba(255,255,255,0.12); color: #fff; }
.vlc-next-title {
  font-size: 13.5px;
  font-weight: 600;
  color: #F8F9FA;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  margin-bottom: 10px;
}
.vlc-next-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}
.vlc-next-play {
  flex: 1;
  height: 32px;
  border-radius: 8px;
  background: var(--vlc);
  color: #14171a;
  font-size: 12px;
  font-weight: 700;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
}
.vlc-next-play:hover { filter: brightness(1.06); }
.vlc-next-skip {
  height: 32px;
  padding: 0 11px;
  border-radius: 8px;
  background: rgba(255,255,255,0.12);
  color: #DEE2E6;
  font-size: 12px;
  font-weight: 600;
}
.vlc-next-skip:hover { background: rgba(255,255,255,0.2); }

.vlc-center-btn {
  position: absolute;
  z-index: 6;
  padding: 13px 22px;
  border-radius: 999px;
  background: var(--vlc);
  color: #14171a;
  font-size: 13.5px;
  font-weight: 700;
  display: inline-flex;
  align-items: center;
  gap: 8px;
  box-shadow: 0 10px 28px rgba(0,0,0,0.45);
}
.vlc-loading {
  position: absolute;
  z-index: 5;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
  padding: 14px 20px;
  border-radius: 14px;
  background: rgba(14, 17, 22, 0.78);
  border: 1px solid rgba(255,255,255,0.12);
  color: #F8F9FA;
  font-size: 12.5px;
  font-weight: 600;
  pointer-events: none;
  backdrop-filter: blur(8px);
}
.vlc-spin {
  width: 28px;
  height: 28px;
  border-radius: 50%;
  border: 3px solid rgba(255,255,255,0.2);
  border-top-color: var(--vlc);
  animation: vlcSpin 0.8s linear infinite;
}
@keyframes vlcSpin { to { transform: rotate(360deg); } }

.vlc-top, .vlc-bottom {
  position: absolute;
  left: 0;
  right: 0;
  z-index: 4;
  transition: opacity 0.22s ease, transform 0.22s ease;
}
.vlc-top {
  top: 0;
  padding: 12px 16px 26px;
  background: linear-gradient(to bottom, rgba(10,12,15,0.88), rgba(10,12,15,0));
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  color: #F8F9FA;
}
.vlc-bottom {
  bottom: 0;
  padding: 28px 14px 12px;
  background: linear-gradient(to top, rgba(10,12,15,0.95) 20%, rgba(10,12,15,0.72) 70%, rgba(10,12,15,0));
  color: #F8F9FA;
}
.vlc-player.idle .vlc-top { opacity: 0; transform: translateY(-8px); pointer-events: none; }
.vlc-player.idle .vlc-bottom { opacity: 0; transform: translateY(8px); pointer-events: none; }

.vlc-title-wrap { display: flex; align-items: center; gap: 8px; min-width: 0; flex: 1; }
.vlc-badge {
  padding: 2px 7px;
  border-radius: 5px;
  background: rgba(248,249,250,0.14);
  color: #E9ECEF;
  font-size: 11px;
  font-weight: 600;
  white-space: nowrap;
}
.vlc-badge.vlc-accent {
  background: rgba(252,163,17,0.22);
  color: #ffc266;
}
.vlc-top-actions { display: flex; align-items: center; gap: 6px; }

.vlc-seek-wrap {
  position: relative;
  height: 22px;
  display: flex;
  align-items: center;
  cursor: pointer;
  margin-bottom: 4px;
}
.vlc-seek-track {
  position: relative;
  width: 100%;
  height: 5px;
  border-radius: 99px;
  background: rgba(255,255,255,0.22);
  transition: height 0.12s;
}
.vlc-seek-wrap:hover .vlc-seek-track { height: 7px; }
.vlc-seek-buf {
  position: absolute;
  left: 0;
  top: 0;
  bottom: 0;
  border-radius: 99px;
  background: rgba(255,255,255,0.34);
  width: 0%;
}
.vlc-seek-fill {
  position: absolute;
  left: 0;
  top: 0;
  bottom: 0;
  border-radius: 99px;
  background: var(--vlc);
  width: 0%;
}
.vlc-seek-thumb {
  position: absolute;
  top: 50%;
  width: 13px;
  height: 13px;
  border-radius: 50%;
  background: #fff;
  transform: translate(-50%, -50%) scale(0.85);
  box-shadow: 0 1px 4px rgba(0,0,0,0.5);
  transition: transform 0.12s;
}
.vlc-seek-wrap:hover .vlc-seek-thumb { transform: translate(-50%, -50%) scale(1.1); }
.vlc-chap-tick {
  position: absolute;
  top: -1px;
  bottom: -1px;
  width: 2px;
  background: rgba(255,255,255,0.75);
  pointer-events: none;
}
.vlc-seek-tip {
  position: absolute;
  bottom: 24px;
  transform: translateX(-50%);
  padding: 3px 7px;
  border-radius: 5px;
  background: rgba(16,18,21,0.94);
  color: #fff;
  font-size: 11px;
  font-variant-numeric: tabular-nums;
  pointer-events: none;
  white-space: nowrap;
}

.vlc-controls {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
}
.vlc-group { display: flex; align-items: center; gap: 4px; }
.vlc-ibtn {
  min-width: 34px;
  height: 34px;
  padding: 0 8px;
  border-radius: 8px;
  color: #F8F9FA;
  font-size: 12px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 5px;
  text-decoration: none;
  transition: background 0.12s;
}
.vlc-ibtn:hover { background: rgba(255,255,255,0.14); }
.vlc-ibtn.active { background: rgba(252,163,17,0.24); color: #ffc266; }
.vlc-time {
  font-size: 12px;
  color: #E9ECEF;
  font-variant-numeric: tabular-nums;
  padding: 0 6px;
}
.vlc-vol {
  width: 68px;
  accent-color: var(--vlc);
  cursor: pointer;
}

/* VLC Popover Panels */
.vlc-menu {
  position: absolute;
  right: 14px;
  bottom: 68px;
  z-index: 8;
  width: 300px;
  max-width: calc(100% - 28px);
  max-height: 62%;
  overflow-y: auto;
  background: rgba(24, 27, 32, 0.96);
  backdrop-filter: blur(12px);
  border: 1px solid rgba(255,255,255,0.14);
  border-radius: 12px;
  padding: 12px;
  color: #F8F9FA;
  box-shadow: 0 16px 38px rgba(0,0,0,0.5);
}
.vlc-menu h4 {
  font-size: 11px;
  text-transform: uppercase;
  letter-spacing: 0.06em;
  color: #ADB5BD;
  margin-bottom: 8px;
}
.vlc-menu-list { display: flex; flex-direction: column; gap: 4px; margin-bottom: 10px; }
.vlc-opt {
  width: 100%;
  text-align: left;
  padding: 8px 10px;
  border-radius: 8px;
  font-size: 12.5px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  color: #F1F3F5;
}
.vlc-opt:hover { background: rgba(255,255,255,0.09); }
.vlc-opt.selected { background: rgba(252,163,17,0.22); color: #ffc266; font-weight: 600; }
.vlc-opt-tag {
  font-size: 10.5px;
  padding: 2px 6px;
  border-radius: 5px;
  background: rgba(255,255,255,0.12);
  color: #CED4DA;
  flex-shrink: 0;
}
.vlc-opt-tag.warn { background: rgba(180,35,24,0.35); color: #fca5a5; }
.vlc-row-ctrl {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 6px 0;
  border-top: 1px solid rgba(255,255,255,0.08);
  font-size: 12px;
}
.vlc-chips { display: flex; flex-wrap: wrap; gap: 5px; }
.vlc-chip {
  padding: 5px 9px;
  border-radius: 7px;
  background: rgba(255,255,255,0.1);
  font-size: 11.5px;
  font-weight: 600;
  color: #F1F3F5;
}
.vlc-chip:hover { background: rgba(255,255,255,0.2); }
.vlc-chip.active { background: var(--vlc); color: #14171a; }
.vlc-slider { width: 130px; accent-color: var(--vlc); }
.vlc-select-native {
  width: 100%;
  height: 32px;
  border-radius: 7px;
  border: 1px solid rgba(255,255,255,0.18);
  background: rgba(14,16,19,0.95);
  color: #F8F9FA;
  padding: 0 8px;
  font-size: 12px;
  margin-bottom: 8px;
}

@media (max-width: 640px) {
  .vlc-vol { display: none; }
}

.audio-bar {
  position: fixed;
  left: 50%;
  bottom: 16px;
  transform: translateX(-50%);
  z-index: 40;
  width: min(640px, calc(100vw - 32px));
  background: #212529;
  color: #F8F9FA;
  border: 1px solid rgba(255,255,255,0.1);
  border-radius: 14px;
  padding: 10px 14px;
  display: flex;
  align-items: center;
  gap: 10px;
  box-shadow: 0 12px 28px rgba(0,0,0,0.35);
}
.audio-bar audio { flex: 1; height: 34px; min-width: 170px; }
.audio-title {
  max-width: 150px;
  font-size: 12.5px;
  font-weight: 600;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.lock-screen {
  min-height: 100vh;
  display: grid;
  place-items: center;
  padding: 20px;
  position: relative;
}
.lock-theme-corner {
  position: absolute;
  top: 20px;
  right: 20px;
}
.lock-card {
  width: 100%;
  max-width: 340px;
  background: var(--white);
  border: 1px solid var(--s200);
  border-radius: 18px;
  padding: 28px 24px;
  text-align: center;
}
.lock-logo-svg { display: inline-block; width: 52px; height: 58px; }
.lock-logo-dark { display: none; }
html[data-theme="dark"] .lock-logo-light { display: none; }
html[data-theme="dark"] .lock-logo-dark { display: inline-block; }
.lock-card h2 { font-size: 20px; margin: 12px 0 6px; letter-spacing: -0.02em; }
.lock-card p { font-size: 13px; color: var(--s500); margin-bottom: 18px; }
.pin-input {
  width: 100%;
  height: 44px;
  text-align: center;
  font-size: 18px;
  letter-spacing: 0.2em;
  border-radius: 10px;
  border: 1px solid var(--s300);
  background: var(--s50);
  color: var(--s800);
  margin-bottom: 12px;
  outline: none;
}
.pin-input:focus { border-color: var(--s800); }
.err-text { color: var(--danger); font-size: 12px; margin-bottom: 10px; }

.dialog-card {
  width: min(100%, 420px);
  max-height: calc(100dvh - 40px);
  overflow-y: auto;
  margin: auto;
  background: var(--white);
  border: 1px solid var(--s200);
  border-radius: 16px;
  padding: 22px;
  color: var(--s800);
  box-shadow: 0 24px 60px rgba(0,0,0,0.34);
  animation: dialogPopIn 0.16s cubic-bezier(0.16, 1, 0.3, 1);
}
@keyframes dialogPopIn {
  from { opacity: 0; transform: scale(0.96) translateY(6px); }
  to { opacity: 1; transform: scale(1) translateY(0); }
}
.dialog-card h3 { font-size: 16px; margin-bottom: 10px; }
.dialog-body {
  font-size: 13.5px;
  line-height: 1.5;
  color: var(--s600);
  margin-bottom: 18px;
}
.dialog-input {
  width: 100%;
  height: 40px;
  padding: 0 12px;
  border: 1px solid var(--s300);
  background: var(--s50);
  color: var(--s800);
  border-radius: 9px;
  font-size: 14px;
  margin-bottom: 14px;
  outline: none;
}
.dialog-actions { display: flex; justify-content: flex-end; gap: 8px; }

.settings-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 14px;
}
.settings-group {
  padding: 12px 0;
  border-top: 1px solid var(--s200);
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.settings-group-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.settings-label { font-size: 13.5px; font-weight: 600; color: var(--s800); }
.settings-hint { font-size: 11.5px; color: var(--s500); }
.seg-group {
  display: inline-flex;
  background: var(--s100);
  border: 1px solid var(--s200);
  border-radius: 9px;
  padding: 3px;
  gap: 3px;
}
.seg-btn {
  padding: 5px 11px;
  border-radius: 7px;
  font-size: 12px;
  font-weight: 600;
  color: var(--s600);
}
.seg-btn.active {
  background: var(--s800);
  color: var(--s50);
}
.switch-btn {
  width: 44px;
  height: 24px;
  border-radius: 999px;
  background: var(--s300);
  position: relative;
  transition: background 0.15s;
  flex-shrink: 0;
}
.switch-btn::after {
  content: '';
  position: absolute;
  width: 18px;
  height: 18px;
  border-radius: 50%;
  background: #FFFFFF;
  top: 3px;
  left: 3px;
  transition: transform 0.15s;
  box-shadow: 0 1px 3px rgba(0,0,0,0.25);
}
.switch-btn.on { background: var(--vlc); }
.switch-btn.on::after { transform: translateX(20px); }

/* Primary Navigation Tabs */
.nav-tabs {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 3px;
  border-radius: 10px;
  background: var(--s100);
  border: 1px solid var(--s200);
  margin-left: 6px;
}
.nav-tab {
  height: 30px;
  padding: 0 12px;
  border-radius: 7px;
  font-size: 12.5px;
  font-weight: 600;
  color: var(--s600);
  display: inline-flex;
  align-items: center;
  gap: 6px;
  transition: background 0.15s, color 0.15s;
}
.nav-tab:hover { color: var(--s800); }
.nav-tab.active {
  background: var(--s800);
  color: var(--s50);
}
.nav-badge {
  min-width: 18px;
  height: 18px;
  padding: 0 5px;
  border-radius: 999px;
  background: var(--vlc);
  color: #14171a;
  font-size: 11px;
  font-weight: 700;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-variant-numeric: tabular-nums;
}

/* Transfers Page */
.tx-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 16px;
}
.tx-title-block h1 {
  font-size: 22px;
  font-weight: 700;
  letter-spacing: -0.02em;
  color: var(--s800);
}
.tx-title-block p {
  font-size: 13px;
  color: var(--s500);
  margin-top: 2px;
}
.tx-header-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.tx-stats {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
  margin-bottom: 20px;
}
.tx-stat-card {
  background: var(--white);
  border: 1px solid var(--s200);
  border-radius: var(--radius);
  padding: 14px 16px;
}
.tx-stat-label {
  font-size: 11.5px;
  font-weight: 600;
  color: var(--s500);
  text-transform: uppercase;
  letter-spacing: 0.04em;
  display: flex;
  align-items: center;
  gap: 6px;
}
.tx-stat-val {
  font-size: 20px;
  font-weight: 700;
  color: var(--s800);
  margin-top: 6px;
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.tx-live-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--s400);
  display: inline-block;
}
.tx-live-dot.active {
  background: var(--live);
  box-shadow: 0 0 0 4px rgba(47, 133, 90, 0.18);
}
.tx-section {
  margin-bottom: 22px;
}
.tx-section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 10px;
}
.tx-section-head h2 {
  font-size: 15px;
  font-weight: 700;
  color: var(--s800);
  display: flex;
  align-items: center;
  gap: 8px;
}
.tx-count-pill {
  font-size: 11.5px;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--s100);
  color: var(--s600);
  border: 1px solid var(--s200);
}
.tx-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.tx-card {
  background: var(--white);
  border: 1px solid var(--s200);
  border-radius: var(--radius);
  padding: 14px 16px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.tx-card-top {
  display: flex;
  align-items: center;
  gap: 12px;
}
.tx-dir-icon {
  width: 38px;
  height: 38px;
  border-radius: 10px;
  background: var(--s100);
  color: var(--s800);
  display: grid;
  place-items: center;
  flex-shrink: 0;
}
.tx-dir-icon.dl { color: var(--live); }
.tx-dir-icon.up { color: var(--vlc); }
.tx-card-info {
  min-width: 0;
  flex: 1;
}
.tx-card-name {
  font-size: 14px;
  font-weight: 600;
  color: var(--s800);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.tx-card-sub {
  font-size: 12px;
  color: var(--s500);
  margin-top: 2px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.tx-card-actions {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-shrink: 0;
}
.tx-tag {
  font-size: 11px;
  font-weight: 700;
  padding: 3px 8px;
  border-radius: 999px;
  background: var(--s100);
  color: var(--s700);
  border: 1px solid var(--s200);
  white-space: nowrap;
}
.tx-tag.turbo {
  background: rgba(252, 163, 17, 0.16);
  color: #b46900;
  border-color: rgba(252, 163, 17, 0.4);
}
html[data-theme="dark"] .tx-tag.turbo { color: #ffc266; }
.tx-tag.ok {
  background: rgba(47, 133, 90, 0.14);
  color: var(--live);
  border-color: rgba(47, 133, 90, 0.35);
}
.tx-tag.err {
  background: rgba(180, 35, 24, 0.12);
  color: var(--danger);
  border-color: rgba(180, 35, 24, 0.35);
}
.tx-progress-track {
  height: 8px;
  border-radius: 999px;
  background: var(--s100);
  overflow: hidden;
}
.tx-progress-fill {
  height: 100%;
  width: 0%;
  border-radius: 999px;
  background: var(--vlc);
  transition: width 0.14s ease;
}
.tx-progress-fill.done { background: var(--live); }
.tx-progress-fill.err { background: var(--danger); }
.tx-meta-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  font-size: 12px;
  color: var(--s600);
  font-variant-numeric: tabular-nums;
}
.tx-speed-strong {
  font-weight: 700;
  color: var(--s800);
}
.tx-empty-card {
  background: var(--white);
  border: 1px dashed var(--s300);
  border-radius: var(--radius);
  padding: 28px 20px;
  text-align: center;
  color: var(--s500);
  font-size: 13.5px;
}

.tx-history-box {
  background: var(--white);
  border: 1px solid var(--s200);
  border-radius: var(--radius);
  overflow: hidden;
}
.tx-hist-row {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 16px;
  border-bottom: 1px solid var(--s100);
}
.tx-hist-row:last-child { border-bottom: none; }
.tx-hist-main { min-width: 0; flex: 1; }
.tx-hist-name {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--s800);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.tx-hist-meta {
  font-size: 11.5px;
  color: var(--s500);
  margin-top: 2px;
  font-variant-numeric: tabular-nums;
}
.tx-hist-right {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
}

/* Download Confirmation & Location Dialog */
.dl-confirm-card { max-width: 460px; }
.dl-file-summary {
  background: var(--s50);
  border: 1px solid var(--s200);
  border-radius: 10px;
  padding: 11px 13px;
  margin-bottom: 12px;
}
.dl-file-name {
  font-size: 14px;
  font-weight: 700;
  color: var(--s800);
  word-break: break-word;
}
.dl-file-meta {
  font-size: 12px;
  color: var(--s500);
  margin-top: 3px;
  font-variant-numeric: tabular-nums;
}
.dl-field-label {
  display: block;
  font-size: 12px;
  font-weight: 600;
  color: var(--s600);
  margin-bottom: 6px;
}
.dl-loc-box {
  background: var(--s50);
  border: 1px solid var(--s200);
  border-radius: 10px;
  padding: 10px 12px;
  margin-bottom: 12px;
}
.dl-loc-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.dl-loc-path {
  font-size: 13px;
  font-weight: 600;
  color: var(--s800);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.dl-loc-note {
  font-size: 11.5px;
  color: var(--s500);
  margin-top: 6px;
  line-height: 1.4;
}
.dl-mode-cards {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
  margin-bottom: 14px;
}
.dl-mode-card {
  text-align: left;
  padding: 10px 11px;
  border-radius: 10px;
  border: 1.5px solid var(--s200);
  background: var(--s50);
  transition: border-color 0.15s, background 0.15s;
}
.dl-mode-card.selected {
  border-color: var(--vlc);
  background: rgba(252, 163, 17, 0.1);
}
.dl-mode-title {
  font-size: 12.5px;
  font-weight: 700;
  color: var(--s800);
}
.dl-mode-desc {
  font-size: 11px;
  color: var(--s500);
  margin-top: 2px;
  line-height: 1.35;
}

.tx-diag {
  background: var(--white);
  border: 1px solid var(--s200);
  border-radius: var(--radius);
  padding: 12px 16px;
  margin-bottom: 18px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}
.tx-diag.warn {
  border-color: rgba(252, 163, 17, 0.55);
  background: rgba(252, 163, 17, 0.08);
}
.tx-diag.ok {
  border-color: rgba(47, 133, 90, 0.45);
  background: rgba(47, 133, 90, 0.08);
}
.tx-diag-main { flex: 1; min-width: 240px; }
.tx-diag-title { font-size: 13.5px; font-weight: 700; color: var(--s800); }
.tx-diag-body { font-size: 12px; color: var(--s600); margin-top: 3px; line-height: 1.45; }

.tx-controls-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
  margin-bottom: 18px;
}
.tx-speed-card {
  background: var(--white);
  border: 1px solid var(--s200);
  border-radius: var(--radius);
  padding: 14px 16px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.tx-speed-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
}
.tx-speed-title {
  font-size: 13.5px;
  font-weight: 700;
  color: var(--s800);
}
.tx-speed-sub {
  font-size: 12px;
  color: var(--s500);
  margin-top: 2px;
  line-height: 1.4;
}
.tx-cap-pill {
  font-size: 12px;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
  padding: 3px 9px;
  border-radius: 999px;
  border: 1px solid var(--s200);
  background: var(--s100);
  color: var(--s700);
  white-space: nowrap;
}
.tx-cap-pill.limited {
  background: rgba(252, 163, 17, 0.14);
  border-color: rgba(252, 163, 17, 0.5);
  color: var(--s800);
}
.tx-speed-slider {
  width: 100%;
  accent-color: var(--s800);
  cursor: pointer;
}
.tx-speed-presets {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}
.tx-preset-btn {
  height: 30px;
  padding: 0 11px;
  border-radius: 999px;
  border: 1px solid var(--s200);
  background: var(--white);
  color: var(--s700);
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
  transition: background 120ms ease, border-color 120ms ease, color 120ms ease;
}
.tx-preset-btn:hover {
  background: var(--s100);
  border-color: var(--s300);
}
.tx-preset-btn.active {
  background: var(--s800);
  border-color: var(--s800);
  color: var(--white);
}
.tx-hotspot-card {
  border-radius: var(--radius);
  padding: 14px 16px;
  border: 1px solid var(--s200);
  background: var(--white);
  display: flex;
  flex-direction: column;
  justify-content: center;
  gap: 6px;
}
.tx-hotspot-card.hotspot {
  border-color: rgba(252, 163, 17, 0.55);
  background: rgba(252, 163, 17, 0.08);
}
.tx-hotspot-card.zerocopy {
  border-color: rgba(47, 133, 90, 0.45);
  background: rgba(47, 133, 90, 0.08);
}
.tx-hotspot-badge {
  display: inline-flex;
  align-items: center;
  width: fit-content;
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.04em;
  text-transform: uppercase;
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--s100);
  color: var(--s600);
  border: 1px solid var(--s200);
}
.tx-hotspot-card.zerocopy .tx-hotspot-badge {
  background: rgba(47, 133, 90, 0.14);
  border-color: rgba(47, 133, 90, 0.4);
  color: var(--live);
}
.tx-hotspot-card.hotspot .tx-hotspot-badge {
  background: rgba(252, 163, 17, 0.18);
  border-color: rgba(252, 163, 17, 0.5);
  color: var(--s800);
}

@media (max-width: 720px) {
  .tx-stats { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .tx-controls-grid { grid-template-columns: 1fr; }
}
@media (max-width: 640px) {
  .dl-mode-cards { grid-template-columns: 1fr; }
  .tx-hist-row { flex-wrap: wrap; }
}

/* Multi-Device Tabs & Centered Offline Stage */
.dev-tabs-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 14px;
  padding-bottom: 10px;
  border-bottom: 1px solid var(--s200);
}
.dev-tab {
  height: 36px;
  padding: 0 13px;
  border-radius: 10px;
  border: 1px solid var(--s200);
  background: var(--white);
  color: var(--s700);
  font-size: 13px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  gap: 8px;
  transition: background 0.14s, border-color 0.14s, color 0.14s;
}
.dev-tab:hover { background: var(--s100); border-color: var(--s300); color: var(--s800); }
.dev-tab.active {
  background: var(--s800);
  color: var(--s50);
  border-color: var(--s800);
}
.dev-tab-dot {
  width: 8px;
  height: 8px;
  border-radius: 999px;
  background: var(--s400);
  flex-shrink: 0;
}
.dev-tab-dot.online {
  background: var(--live);
  box-shadow: 0 0 0 3px rgba(47, 133, 90, 0.22);
}
.dev-tab-status {
  font-size: 11px;
  font-weight: 600;
  opacity: 0.72;
}
.dev-add-btn {
  height: 36px;
  padding: 0 12px;
  border-radius: 10px;
  border: 1px dashed var(--s300);
  background: transparent;
  color: var(--s600);
  font-size: 12.5px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.dev-add-btn:hover { background: var(--s100); color: var(--s800); border-color: var(--s400); }

.offline-stage {
  min-height: 54vh;
  background: var(--white);
  border: 1px solid var(--s200);
  border-radius: 16px;
  padding: 36px 20px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  text-align: center;
  gap: 16px;
}
.offline-big-title {
  font-size: clamp(44px, 9vw, 80px);
  font-weight: 900;
  letter-spacing: 0.14em;
  line-height: 1;
  color: var(--s400);
  user-select: none;
}
.offline-sub {
  font-size: 14px;
  color: var(--s500);
  max-width: 460px;
  line-height: 1.45;
}
.host-panel-card {
  width: 100%;
  max-width: 520px;
  margin-top: 6px;
  background: var(--s50);
  border: 1px solid var(--s200);
  border-radius: 14px;
  padding: 16px;
  text-align: left;
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.host-panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}
.host-panel-title {
  font-size: 13.5px;
  font-weight: 700;
  color: var(--s800);
}
.host-panel-hint {
  font-size: 12px;
  color: var(--s500);
  line-height: 1.4;
}
.host-folder-list {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.host-folder-chip {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 5px 10px;
  border-radius: 9px;
  background: var(--white);
  border: 1px solid var(--s200);
  font-size: 12.5px;
  font-weight: 600;
  color: var(--s800);
}
.host-folder-chip button {
  color: var(--s500);
  font-size: 15px;
  line-height: 1;
  padding: 0 2px;
}
.host-folder-chip button:hover { color: var(--danger); }
.host-actions-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.host-manage-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding-top: 8px;
  border-top: 1px solid var(--s200);
  flex-wrap: wrap;
}
.host-live-banner {
  background: var(--white);
  border: 1px solid rgba(47, 133, 90, 0.4);
  border-radius: var(--radius);
  padding: 11px 14px;
  margin-bottom: 14px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}
.host-live-left {
  display: flex;
  align-items: center;
  gap: 9px;
  flex-wrap: wrap;
  font-size: 13px;
  font-weight: 600;
  color: var(--s800);
}
.btn-danger-soft {
  background: rgba(180, 35, 24, 0.1);
  color: var(--danger);
  border: 1px solid rgba(180, 35, 24, 0.25);
}
.btn-danger-soft:hover:not(:disabled) {
  background: rgba(180, 35, 24, 0.18);
}
</style>
</head>
<body>

<div id="lockScreen" class="lock-screen hidden">
  <button id="lockThemeToggleBtn" class="btn-icon lock-theme-corner" title="Toggle Dark / Light Mode"></button>
  <div class="lock-card">
    <svg class="lock-logo-svg lock-logo-light" viewBox="256 191 528 598" role="img" aria-label="Servy">
      <defs>
        <linearGradient id="sl-top-l" gradientUnits="userSpaceOnUse" x1="273" y1="420" x2="651" y2="260"><stop offset="0" stop-color="#212529"/><stop offset="0.6" stop-color="#495057"/><stop offset="1" stop-color="#6C757D"/></linearGradient>
        <linearGradient id="sl-mid-l" gradientUnits="userSpaceOnUse" x1="330" y1="420" x2="690" y2="540"><stop offset="0" stop-color="#6C757D"/><stop offset="0.5" stop-color="#ADB5BD"/><stop offset="1" stop-color="#868E96"/></linearGradient>
        <linearGradient id="sl-bot-l" gradientUnits="userSpaceOnUse" x1="272" y1="720" x2="729" y2="550"><stop offset="0" stop-color="#6C757D"/><stop offset="0.5" stop-color="#343A40"/><stop offset="1" stop-color="#212529"/></linearGradient>
        <linearGradient id="sl-dot-l" gradientUnits="userSpaceOnUse" x1="695" y1="215" x2="745" y2="300"><stop offset="0" stop-color="#FFD21A"/><stop offset="1" stop-color="#FA9000"/></linearGradient>
      </defs>
      <path d="M408 387C470 408 540 420 600 435C650 449 691 467 691 497C691 535 650 560 588 572C560 553 500 543 420 525C370 513 338 499 321 480Q315 474 315 463C316 430 355 403 408 387Z" fill="url(#sl-mid-l)"/>
      <path d="M643 210Q651 210 651 219V288C651 318 633 337 605 343C540 357 470 370 408 387C355 403 316 430 315 463Q315 474 321 480C292 459 273 430 273 397C273 325 360 262 470 238C530 225 590 216 643 210Z" fill="url(#sl-top-l)"/>
      <path d="M683 476C710 500 729 530 729 562C729 640 660 700 565 720C480 737 380 754 286 772Q272 774 272 760V695C272 655 300 628 345 620C420 604 510 588 588 572C650 560 691 535 691 497Q691 485 683 476Z" fill="url(#sl-bot-l)"/>
      <circle cx="719.5" cy="256" r="48.5" fill="url(#sl-dot-l)"/>
    </svg>
    <svg class="lock-logo-svg lock-logo-dark" viewBox="256 191 528 598" role="img" aria-label="Servy">
      <defs>
        <linearGradient id="sl-top-d" gradientUnits="userSpaceOnUse" x1="273" y1="420" x2="651" y2="260"><stop offset="0" stop-color="#FFFFFF"/><stop offset="0.6" stop-color="#D5DCF5"/><stop offset="1" stop-color="#A9B3DA"/></linearGradient>
        <linearGradient id="sl-mid-d" gradientUnits="userSpaceOnUse" x1="330" y1="420" x2="690" y2="540"><stop offset="0" stop-color="#C3CCEC"/><stop offset="0.5" stop-color="#656F99"/><stop offset="1" stop-color="#B4BDE0"/></linearGradient>
        <linearGradient id="sl-bot-d" gradientUnits="userSpaceOnUse" x1="272" y1="720" x2="729" y2="550"><stop offset="0" stop-color="#9FACD2"/><stop offset="0.5" stop-color="#FAFBFF"/><stop offset="1" stop-color="#FFFFFF"/></linearGradient>
        <linearGradient id="sl-dot-d" gradientUnits="userSpaceOnUse" x1="695" y1="215" x2="745" y2="300"><stop offset="0" stop-color="#FFD21A"/><stop offset="1" stop-color="#FA9000"/></linearGradient>
      </defs>
      <path d="M408 387C470 408 540 420 600 435C650 449 691 467 691 497C691 535 650 560 588 572C560 553 500 543 420 525C370 513 338 499 321 480Q315 474 315 463C316 430 355 403 408 387Z" fill="url(#sl-mid-d)"/>
      <path d="M643 210Q651 210 651 219V288C651 318 633 337 605 343C540 357 470 370 408 387C355 403 316 430 315 463Q315 474 321 480C292 459 273 430 273 397C273 325 360 262 470 238C530 225 590 216 643 210Z" fill="url(#sl-top-d)"/>
      <path d="M683 476C710 500 729 530 729 562C729 640 660 700 565 720C480 737 380 754 286 772Q272 774 272 760V695C272 655 300 628 345 620C420 604 510 588 588 572C650 560 691 535 691 497Q691 485 683 476Z" fill="url(#sl-bot-d)"/>
      <circle cx="719.5" cy="256" r="48.5" fill="url(#sl-dot-d)"/>
    </svg>
    <h2>Servy</h2>
    <p>Enter PIN to access shared files</p>
    <input id="pinInput" class="pin-input" type="password" inputmode="numeric" placeholder="••••" autocomplete="off">
    <div id="pinErr" class="err-text hidden">Incorrect PIN</div>
    <button id="pinSubmit" class="btn btn-primary" style="width:100%;justify-content:center;">Unlock</button>
  </div>
</div>

<div id="appShell" class="hidden">
  <header class="topbar">
    <div class="topbar-inner">
      <div class="brand" aria-label="Servy">
        <svg class="brand-wordmark" viewBox="0 0 988 256" role="img" aria-label="Servy">
          <defs>
            <linearGradient id="tb-bg" gradientUnits="userSpaceOnUse" x1="150" y1="60" x2="700" y2="900"><stop offset="0" stop-color="#495057"/><stop offset="0.4" stop-color="#343A40"/><stop offset="1" stop-color="#212529"/></linearGradient>
            <linearGradient id="tb-top" gradientUnits="userSpaceOnUse" x1="273" y1="420" x2="651" y2="260"><stop offset="0" stop-color="#FFFFFF"/><stop offset="0.28" stop-color="#FAFBFE"/><stop offset="0.62" stop-color="#D5DCF5"/><stop offset="1" stop-color="#A9B3DA"/></linearGradient>
            <linearGradient id="tb-mid" gradientUnits="userSpaceOnUse" x1="330" y1="420" x2="690" y2="540"><stop offset="0" stop-color="#C3CCEC"/><stop offset="0.3" stop-color="#8E99C0"/><stop offset="0.7" stop-color="#656F99"/><stop offset="1" stop-color="#B4BDE0"/></linearGradient>
            <linearGradient id="tb-bot" gradientUnits="userSpaceOnUse" x1="272" y1="720" x2="729" y2="550"><stop offset="0" stop-color="#9FACD2"/><stop offset="0.35" stop-color="#CDD6F1"/><stop offset="0.75" stop-color="#FAFBFF"/><stop offset="1" stop-color="#FFFFFF"/></linearGradient>
            <linearGradient id="tb-dot" gradientUnits="userSpaceOnUse" x1="695" y1="215" x2="745" y2="300"><stop offset="0" stop-color="#FFD21A"/><stop offset="1" stop-color="#FA9000"/></linearGradient>
          </defs>
          <g transform="scale(0.5)"><g transform="scale(0.59122) translate(-76.5 -48)">
            <path d="M277 50H742C858 50 942 134 942 250V712C942 828 858 912 742 912H277C161 912 77 828 77 712V250C77 134 161 50 277 50Z" fill="url(#tb-bg)"/>
            <path d="M277 50H742C858 50 942 134 942 250V712C942 828 858 912 742 912H277C161 912 77 828 77 712V250C77 134 161 50 277 50Z" fill="none" stroke="#ADB5BD" stroke-opacity="0.3" stroke-width="7"/>
            <path d="M408 387C470 408 540 420 600 435C650 449 691 467 691 497C691 535 650 560 588 572C560 553 500 543 420 525C370 513 338 499 321 480Q315 474 315 463C316 430 355 403 408 387Z" fill="url(#tb-mid)"/>
            <path d="M643 210Q651 210 651 219V288C651 318 633 337 605 343C540 357 470 370 408 387C355 403 316 430 315 463Q315 474 321 480C292 459 273 430 273 397C273 325 360 262 470 238C530 225 590 216 643 210Z" fill="url(#tb-top)"/>
            <path d="M683 476C710 500 729 530 729 562C729 640 660 700 565 720C480 737 380 754 286 772Q272 774 272 760V695C272 655 300 628 345 620C420 604 510 588 588 572C650 560 691 535 691 497Q691 485 683 476Z" fill="url(#tb-bot)"/>
            <circle cx="719.5" cy="256" r="48.5" fill="url(#tb-dot)"/>
          </g></g>
          <path class="brand-wordmark-text" d="M438.784 154.426Q438.784 173.591 423.098 184.516Q407.412 195.441 379.702 195.441Q352.48 195.441 338.015 186.835Q323.55 178.229 318.789 160.041L348.94 155.524Q351.504 164.924 357.791 168.83Q364.077 172.736 379.702 172.736Q394.106 172.736 400.698 169.074Q407.29 165.412 407.29 157.6Q407.29 151.252 401.98 147.529Q396.67 143.806 383.975 141.242Q354.922 135.505 344.79 130.561Q334.658 125.617 329.348 117.744Q324.038 109.87 324.038 98.396Q324.038 79.475 338.625 68.916Q353.213 58.356 379.946 58.356Q403.506 58.356 417.849 67.512Q432.192 76.667 435.732 94.001L405.337 97.175Q403.872 89.118 398.135 85.151Q392.397 81.184 379.946 81.184Q367.739 81.184 361.636 84.296Q355.532 87.409 355.532 94.733Q355.532 100.471 360.232 103.828Q364.932 107.185 376.04 109.382Q391.543 112.556 403.567 115.913Q415.591 119.27 422.854 123.908Q430.117 128.547 434.451 135.81Q438.784 143.073 438.784 154.426ZM512.571 195.441Q482.786 195.441 466.795 177.802Q450.804 160.163 450.804 126.35Q450.804 93.635 467.039 76.057Q483.274 58.479 513.06 58.479Q541.502 58.479 556.517 77.338Q571.531 96.198 571.531 132.575V133.552H486.814Q486.814 152.839 493.956 162.666Q501.097 172.492 514.28 172.492Q532.469 172.492 537.229 156.745L569.578 159.553Q555.54 195.441 512.571 195.441ZM512.571 80.085Q500.486 80.085 493.956 88.508Q487.425 96.931 487.059 112.067H538.328Q537.352 96.076 530.638 88.081Q523.924 80.085 512.571 80.085ZM589.532 193V91.926Q589.532 81.062 589.227 73.798Q588.922 66.535 588.556 60.92H621.271Q621.637 63.117 622.247 74.287Q622.857 85.456 622.857 89.118H623.346Q628.351 75.202 632.257 69.526Q636.163 63.85 641.534 61.103Q646.905 58.356 654.962 58.356Q661.554 58.356 665.582 60.188V88.874Q657.281 87.043 650.934 87.043Q638.116 87.043 630.975 97.419Q623.834 107.795 623.834 128.181V193ZM750.6 193H709.584L662.343 60.92H698.598L721.669 134.772Q723.5 140.876 730.336 165.29Q731.557 160.285 735.341 147.712Q739.125 135.139 763.417 60.92H799.306ZM826.95 244.88Q814.621 244.88 805.344 243.293V218.879Q811.813 219.855 817.185 219.855Q824.509 219.855 829.331 217.536Q834.152 215.217 837.998 209.846Q841.843 204.475 846.604 191.657L794.357 60.92H830.612L851.364 122.81Q856.247 136.115 863.693 163.581L866.745 151.984L874.68 123.298L894.211 60.92H930.1L877.854 199.958Q867.355 225.349 856.064 235.114Q844.772 244.88 826.95 244.88Z"/>
          <circle cx="970" cy="175" r="18" fill="#FCA311"/>
        </svg>
      </div>
      <span id="tlsBadge" class="badge hidden">
        <svg width="11" height="11" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5"><rect x="3" y="11" width="18" height="11" rx="2"/><path d="M7 11V7a5 5 0 0 1 10 0v4"/></svg>
        Encrypted
      </span>
      <span id="readOnlyBadge" class="badge hidden">Read-Only</span>
      <nav class="nav-tabs" aria-label="Primary navigation">
        <button id="navFilesTab" class="nav-tab active" type="button">Files</button>
        <button id="navTransfersTab" class="nav-tab" type="button">
          Transfers
          <span id="transfersBadge" class="nav-badge hidden">0</span>
        </button>
      </nav>
      <div class="spacer"></div>
      <div class="search-wrap files-only">
        <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><circle cx="11" cy="11" r="8"/><path d="m21 21-4.3-4.3"/></svg>
        <input id="searchInput" class="search-input" type="search" placeholder="Filter...">
      </div>
      <button id="refreshBtn" class="btn-icon files-only" title="Refresh">
        <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><polyline points="23 4 23 10 17 10"/><path d="M20.49 15a9 9 0 1 1-2.12-9.36L23 10"/></svg>
      </button>
      <button id="viewToggleBtn" class="btn-icon files-only" title="Switch view">
        <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><line x1="8" y1="6" x2="21" y2="6"/><line x1="8" y1="12" x2="21" y2="12"/><line x1="8" y1="18" x2="21" y2="18"/><line x1="3" y1="6" x2="3.01" y2="6"/><line x1="3" y1="12" x2="3.01" y2="12"/><line x1="3" y1="18" x2="3.01" y2="18"/></svg>
      </button>
      <button id="pwaInstallBtn" class="btn-icon hidden" title="Install Servy App" aria-label="Install Servy App">
        <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M12 3v12"/><polyline points="7 10 12 15 17 10"/><path d="M5 20h14"/></svg>
      </button>
      <button id="themeToggleBtn" class="btn-icon" title="Toggle Dark / Light Mode"></button>
      <button id="webSettingsBtn" class="btn-icon" title="Web Settings">
        <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 1 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 1 1-4 0v-.09A1.65 1.65 0 0 0 9 19.4a1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 1 1-2.83-2.83l.06-.06a1.65 1.65 0 0 0 .33-1.82 1.65 1.65 0 0 0-1.51-1H3a2 2 0 1 1 0-4h.09A1.65 1.65 0 0 0 4.6 9a1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 1 1 2.83-2.83l.06.06a1.65 1.65 0 0 0 1.82.33H9a1.65 1.65 0 0 0 1-1.51V3a2 2 0 1 1 4 0v.09a1.65 1.65 0 0 0 1 1.51 1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 1 1 2.83 2.83l-.06.06a1.65 1.65 0 0 0-.33 1.82V9a1.65 1.65 0 0 0 1.51 1H21a2 2 0 1 1 0 4h-.09a1.65 1.65 0 0 0-1.51 1z"/></svg>
      </button>
      <button id="lockSessionBtn" class="btn-icon hidden" title="Lock &amp; Sign Out">
        <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4"/><polyline points="16 17 21 12 16 7"/><line x1="21" y1="12" x2="9" y2="12"/></svg>
      </button>
      <a id="downloadZipBtn" class="btn btn-soft files-only hidden" download title="Download current folder as ZIP">
        <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2"><path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><polyline points="7 10 12 15 17 10"/><line x1="12" y1="15" x2="12" y2="3"/></svg>
        Download Zip
      </a>
      <button id="newFolderBtn" class="btn btn-soft files-only" title="New Folder">
        <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M22 19a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h5l2 3h9a2 2 0 0 1 2 2z"/><line x1="12" y1="11" x2="12" y2="17"/><line x1="9" y1="14" x2="15" y2="14"/></svg>
        Folder
      </button>
      <button id="uploadBtn" class="btn btn-primary">
        <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2"><path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><polyline points="17 8 12 3 7 8"/><line x1="12" y1="3" x2="12" y2="15"/></svg>
        Upload
      </button>
      <input id="fileInput" type="file" multiple class="hidden">
    </div>
  </header>

  <main class="main">
    <div id="filesView">
      <div id="deviceTabsBar" class="dev-tabs-bar"></div>
      <div id="hostLiveBanner" class="host-live-banner hidden"></div>
      <div id="remoteOfflineStage" class="offline-stage hidden"></div>
      <div id="filesBody">
        <div class="subbar">
          <nav id="breadcrumbs" class="breadcrumbs"></nav>
          <div style="display:flex;align-items:center;gap:8px;flex-wrap:wrap;">
            <div class="pills" id="filterPills">
              <button class="pill active" data-kind="ALL">All</button>
              <button class="pill" data-kind="VIDEO">Video</button>
              <button class="pill" data-kind="AUDIO">Audio</button>
              <button class="pill" data-kind="IMAGE">Images</button>
              <button class="pill" data-kind="DOCUMENT">Docs</button>
            </div>
            <button id="quickSelectAllBtn" class="pill hidden" type="button" title="Select all shown items (Ctrl/Cmd+A)">Select All</button>
          </div>
        </div>

        <div id="dropStrip" class="drop-strip">
          <div class="drop-strip-left">
            <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><polyline points="17 8 12 3 7 8"/><line x1="12" y1="3" x2="12" y2="15"/></svg>
            <span>Drag &amp; drop files or folders anywhere to upload</span>
          </div>
          <span id="itemCount" style="font-variant-numeric:tabular-nums;"></span>
        </div>

        <div id="batchActionBar" class="batch-bar hidden" role="region" aria-label="Selected items actions">
          <div class="batch-bar-left">
            <span id="batchCountLabel" class="batch-count">0 selected</span>
            <button id="batchSelectAllBtn" class="btn btn-soft" type="button" style="height:30px;padding:0 10px;font-size:12px;">Select All</button>
            <button id="batchInvertBtn" class="btn btn-soft" type="button" style="height:30px;padding:0 10px;font-size:12px;">Invert</button>
            <button id="batchClearBtn" class="btn btn-soft" type="button" style="height:30px;padding:0 10px;font-size:12px;">Clear</button>
          </div>
          <div class="batch-bar-right">
            <button id="batchFilesBtn" class="btn btn-soft" type="button" style="height:32px;padding:0 12px;font-size:12.5px;">Download Individual Files</button>
            <button id="batchZipBtn" class="btn btn-primary" type="button" style="height:32px;padding:0 12px;font-size:12.5px;">Download Selected (ZIP)</button>
          </div>
        </div>

        <section id="continueWatchingSection" class="cw-strip hidden" aria-label="Continue Watching">
          <div class="cw-head">
            <span class="cw-title"><span class="cw-title-dot"></span>Continue Watching</span>
            <span id="cwCountLabel" class="cw-sub"></span>
          </div>
          <div id="continueWatchingRow" class="cw-row"></div>
        </section>

        <div id="fileContainer"></div>
        <div id="filePaginationBar" class="pagination-bar hidden">
          <span id="filePaginationInfo" class="pagination-info"></span>
          <div class="pagination-actions">
            <button id="loadMoreFilesBtn" class="btn btn-soft" type="button">Load more</button>
            <button id="loadAllFilesBtn" class="btn btn-soft" type="button">Load all</button>
          </div>
        </div>
      </div>
      <input id="hostDirFallbackInput" type="file" webkitdirectory multiple class="hidden">
    </div>

    <section id="transfersView" class="hidden" aria-label="Transfers">
      <div class="tx-header">
        <div class="tx-title-block">
          <h1>Transfers</h1>
          <p id="txSubtitle">High-speed 5 GHz LAN multi-stream transfer monitor &amp; history</p>
        </div>
        <div class="tx-header-actions">
          <button id="txSpeedTestBtn" class="btn btn-primary" type="button">Test LAN Speed</button>
          <button id="txBackToFilesBtn" class="btn btn-soft" type="button">Back to Files</button>
          <button id="txClearDoneBtn" class="btn btn-soft" type="button">Clear Finished</button>
        </div>
      </div>

      <div class="tx-stats">
        <div class="tx-stat-card">
          <div class="tx-stat-label"><span id="txLiveDot" class="tx-live-dot"></span> Live Speed</div>
          <div id="txLiveSpeed" class="tx-stat-val">0.0 MB/s</div>
        </div>
        <div class="tx-stat-card">
          <div class="tx-stat-label">Active Transfers</div>
          <div id="txActiveCount" class="tx-stat-val">Idle</div>
        </div>
        <div class="tx-stat-card">
          <div class="tx-stat-label">Session Moved</div>
          <div id="txSessionBytes" class="tx-stat-val">0 B</div>
        </div>
        <div class="tx-stat-card">
          <div class="tx-stat-label">Transfer Engine</div>
          <div id="txEngineMode" class="tx-stat-val">HTTP &middot; 4 Streams</div>
        </div>
      </div>

      <div class="tx-controls-grid">
        <div id="txBandwidthCard" class="tx-speed-card">
          <div class="tx-speed-head">
            <div>
              <div class="tx-speed-title">Bulk Transfer Speed Limit</div>
              <div class="tx-speed-sub">Caps downloads, ZIPs &amp; uploads only &mdash; live video streaming is never throttled.</div>
            </div>
            <span id="txBandwidthPill" class="tx-cap-pill">Unlimited</span>
          </div>
          <input id="txBandwidthSlider" class="tx-speed-slider" type="range" min="0" max="200" step="5" value="0" aria-label="Bulk transfer speed limit in megabytes per second">
          <div class="tx-speed-presets" role="group" aria-label="Speed limit presets">
            <button type="button" class="tx-preset-btn" data-cap="20">20 MB/s</button>
            <button type="button" class="tx-preset-btn" data-cap="50">50 MB/s</button>
            <button type="button" class="tx-preset-btn" data-cap="100">100 MB/s</button>
            <button type="button" class="tx-preset-btn active" data-cap="0">Unlimited</button>
          </div>
        </div>

        <div id="txHotspotHttpBanner" class="tx-hotspot-card">
          <span id="txHotspotBadge" class="tx-hotspot-badge">HTTPS Encrypted</span>
          <div id="txHotspotTitle" class="tx-speed-title">Trusted Hotspot Wire-Speed (HTTP)</div>
          <div id="txHotspotBody" class="tx-speed-sub">For 20 GB+ transfers on an isolated 1-on-1 private phone hotspot, switch to plain HTTP on the host phone&apos;s Home screen for kernel zero-copy sendfile speed.</div>
        </div>
      </div>

      <div id="txDiagBanner" class="tx-diag hidden">
        <div class="tx-diag-main">
          <div id="txDiagTitle" class="tx-diag-title">LAN Speed Diagnostic</div>
          <div id="txDiagBody" class="tx-diag-body"></div>
        </div>
        <div id="txDiagActions" class="tx-header-actions"></div>
      </div>

      <div class="tx-section">
        <div class="tx-section-head">
          <h2>Active Queue <span id="txQueueCountPill" class="tx-count-pill">0</span></h2>
        </div>
        <div id="activeTransfersList" class="tx-list"></div>
      </div>

      <div class="tx-section">
        <div class="tx-section-head">
          <h2>Transfer History <span id="txHistoryCountPill" class="tx-count-pill">0</span></h2>
          <button id="txClearHistoryBtn" class="btn btn-soft" type="button" style="height:30px;padding:0 10px;font-size:12px;">Clear History</button>
        </div>
        <div id="transferHistoryList" class="tx-history-box"></div>
      </div>
    </section>
  </main>
</div>

<div id="dropOverlay" class="drop-overlay hidden">
  <div class="drop-box">
    <svg width="36" height="36" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><polyline points="17 8 12 3 7 8"/><line x1="12" y1="3" x2="12" y2="15"/></svg>
    <h3>Drop to Upload</h3>
  </div>
</div>

<div id="uploadPanel" class="upload-panel hidden">
  <div class="upload-head">
    <span>Transfers</span>
    <div style="display:flex;align-items:center;gap:10px;">
      <button id="openTransfersFromMini" style="color:var(--vlc);font-size:12px;font-weight:700;">Open Page</button>
      <button id="closeUploads" style="color:var(--s500);font-size:12px;">Hide</button>
    </div>
  </div>
  <div id="uploadList"></div>
</div>

<div id="mediaModal" class="modal-backdrop hidden">
  <div id="modalTopBar" class="modal-bar">
    <span id="modalTitle" class="modal-title"></span>
    <div class="modal-btns">
      <a id="modalDownloadBtn" class="modal-btn" download>Download</a>
      <button id="modalPrev" class="modal-btn">Prev</button>
      <button id="modalNext" class="modal-btn">Next</button>
      <button id="modalClose" class="modal-btn">Close</button>
    </div>
  </div>
  <div id="modalStage" class="modal-stage"></div>
  <audio id="videoAudioEl" preload="none"></audio>
</div>

<div id="audioBar" class="audio-bar hidden">
  <span id="audioTitle" class="audio-title"></span>
  <button id="audioPrev" class="modal-btn" style="padding:0 8px;">&lsaquo;</button>
  <audio id="audioEl" controls preload="metadata"></audio>
  <button id="audioNext" class="modal-btn" style="padding:0 8px;">&rsaquo;</button>
  <a id="audioDownloadBtn" class="modal-btn" style="padding:0 10px;" download title="Download">&darr;</a>
  <button id="audioClose" class="modal-btn" style="padding:0 8px;">&times;</button>
</div>

<div id="webSettingsModal" class="modal-backdrop modal-center hidden" role="dialog" aria-modal="true" aria-label="Servy Web Settings">
  <div class="dialog-card">
    <div class="settings-head">
      <h3 style="margin:0;">Servy Web Settings</h3>
      <button id="wsCloseBtn" class="btn-icon" title="Close" style="width:30px;height:30px;">&times;</button>
    </div>
    <div class="settings-group" style="border-top:none;padding-top:4px;">
      <div class="settings-group-row">
        <div>
          <div class="settings-label">Appearance</div>
          <div class="settings-hint">Switch between light and dark theme</div>
        </div>
        <div class="seg-group" id="wsThemeSeg">
          <button class="seg-btn" data-theme-opt="light">Light</button>
          <button class="seg-btn" data-theme-opt="dark">Dark</button>
          <button class="seg-btn" data-theme-opt="auto">Auto</button>
        </div>
      </div>
    </div>
    <div class="settings-group">
      <div class="settings-group-row">
        <div>
          <div class="settings-label">Layout View</div>
          <div class="settings-hint">Default file browser layout</div>
        </div>
        <div class="seg-group" id="wsViewSeg">
          <button class="seg-btn" data-view-opt="grid">Grid</button>
          <button class="seg-btn" data-view-opt="list">List</button>
        </div>
      </div>
    </div>
    <div class="settings-group">
      <div class="settings-group-row">
        <div>
          <div class="settings-label">Auto-Play Next Video</div>
          <div class="settings-hint">Continue to next media automatically</div>
        </div>
        <button id="wsAutoNextSwitch" class="switch-btn on" role="switch" aria-checked="true"></button>
      </div>
    </div>
    <div class="settings-group">
      <div class="settings-group-row">
        <div>
          <div class="settings-label">Subtitle Size</div>
          <div class="settings-hint">Default caption size in video player</div>
        </div>
        <div class="seg-group" id="wsSubSizeSeg">
          <button class="seg-btn" data-sub-opt="sm">Small</button>
          <button class="seg-btn" data-sub-opt="md">Normal</button>
          <button class="seg-btn" data-sub-opt="lg">Large</button>
        </div>
      </div>
    </div>
    <div class="settings-group">
      <div class="settings-group-row">
        <div>
          <div class="settings-label">Private Mode</div>
          <div class="settings-hint">Do not save transfer history or watch progress on this browser</div>
        </div>
        <button id="wsPrivateModeSwitch" class="switch-btn" role="switch" aria-checked="false"></button>
      </div>
    </div>
    <div class="settings-group">
      <div class="settings-group-row">
        <div>
          <div class="settings-label">Transfer Engine</div>
          <div id="wsTransferHint" class="settings-hint">Zero-copy socket streaming active</div>
        </div>
        <span id="wsTransferBadge" class="pill" style="cursor:default;">HTTP</span>
      </div>
    </div>
    <div class="settings-group" id="wsInstallAppRow">
      <div class="settings-group-row">
        <div>
          <div class="settings-label">Install Web App (PWA)</div>
          <div id="wsInstallHint" class="settings-hint">Launch Servy as a standalone window on this device</div>
        </div>
        <button id="wsInstallBtn" class="btn btn-soft" type="button" style="height:32px;padding:0 12px;font-size:12px;">Install</button>
      </div>
    </div>
  </div>
</div>

<div id="pwaInstallModal" class="modal-backdrop modal-center hidden" role="dialog" aria-modal="true" aria-label="Install Servy Web App">
  <div class="dialog-card">
    <div class="settings-head" style="margin-bottom:10px;">
      <h3 style="margin:0;">Install Servy App</h3>
      <button id="pwaModalClose" class="btn-icon" type="button" title="Close" style="width:30px;height:30px;">&times;</button>
    </div>
    <p id="pwaModalBody" style="font-size:13.5px;line-height:1.5;color:var(--s600);margin-bottom:16px;"></p>
    <div class="dialog-actions">
      <button id="pwaModalOk" class="btn btn-primary" type="button">Got it</button>
    </div>
  </div>
</div>

<div id="promptModal" class="modal-backdrop modal-center hidden" role="dialog" aria-modal="true" aria-labelledby="promptTitle">
  <div class="dialog-card">
    <div class="settings-head" style="margin-bottom:10px;">
      <h3 id="promptTitle" style="margin:0;"></h3>
      <button id="promptClose" class="btn-icon" type="button" title="Close" style="width:30px;height:30px;">&times;</button>
    </div>
    <input id="promptInput" class="dialog-input" type="text">
    <div class="dialog-actions">
      <button id="promptCancel" class="btn btn-soft" type="button">Cancel</button>
      <button id="promptOk" class="btn btn-primary" type="button">Confirm</button>
    </div>
  </div>
</div>

<div id="noticeModal" class="modal-backdrop modal-center hidden" role="dialog" aria-modal="true" aria-labelledby="noticeTitle">
  <div class="dialog-card">
    <div class="settings-head" style="margin-bottom:10px;">
      <h3 id="noticeTitle" style="margin:0;">Notice</h3>
      <button id="noticeClose" class="btn-icon" type="button" title="Close" style="width:30px;height:30px;">&times;</button>
    </div>
    <p id="noticeBody" class="dialog-body"></p>
    <div class="dialog-actions">
      <button id="noticeCancel" class="btn btn-soft hidden" type="button">Cancel</button>
      <button id="noticeOk" class="btn btn-primary" type="button">OK</button>
    </div>
  </div>
</div>

<div id="dlConfirmModal" class="modal-backdrop modal-center hidden" role="dialog" aria-modal="true" aria-label="Choose Save Location and Confirm">
  <div class="dialog-card dl-confirm-card">
    <div class="settings-head" style="margin-bottom:10px;">
      <h3 style="margin:0;">Choose Save Location &amp; Confirm</h3>
      <button id="dlConfirmClose" class="btn-icon" title="Cancel" style="width:30px;height:30px;">&times;</button>
    </div>

    <div class="dl-file-summary">
      <div id="dlConfirmName" class="dl-file-name"></div>
      <div id="dlConfirmMeta" class="dl-file-meta"></div>
    </div>

    <label class="dl-field-label" for="dlSaveNameInput">Save As Filename</label>
    <input id="dlSaveNameInput" class="dialog-input" type="text" style="margin-bottom:12px;">

    <span class="dl-field-label">Destination Location</span>
    <div class="dl-loc-box">
      <div class="dl-loc-row">
        <div id="dlLocDisplay" class="dl-loc-path">Default Downloads Folder</div>
        <button id="dlPickFolderBtn" class="btn btn-soft" type="button" style="height:30px;padding:0 10px;font-size:12px;">Choose Folder</button>
      </div>
      <div id="dlLocNote" class="dl-loc-note"></div>
    </div>

    <div class="dialog-actions" style="flex-wrap:wrap;gap:8px;">
      <button id="dlConfirmCancel" class="btn btn-soft" type="button">Cancel</button>
      <button id="dlConfirmDirectBtn" class="btn btn-soft" type="button">Direct Stream</button>
      <button id="dlConfirmStart" class="btn btn-primary" type="button">Confirm &amp; Download</button>
    </div>
  </div>
</div>

<script>
const SVG_SUN = '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><circle cx="12" cy="12" r="5"/><line x1="12" y1="1" x2="12" y2="3"/><line x1="12" y1="21" x2="12" y2="23"/><line x1="4.22" y1="4.22" x2="5.64" y2="5.64"/><line x1="18.36" y1="18.36" x2="19.78" y2="19.78"/><line x1="1" y1="12" x2="3" y2="12"/><line x1="21" y1="12" x2="23" y2="12"/><line x1="4.22" y1="19.78" x2="5.64" y2="18.36"/><line x1="18.36" y1="5.64" x2="19.78" y2="4.22"/></svg>';
const SVG_MOON = '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M21 12.79A9 9 0 1 1 11.21 3 7 7 0 0 0 21 12.79z"/></svg>';

const DIR_PAGE_SIZE = 200;
const DOM_RENDER_BATCH = 80;

const state = {
  path: '/',
  entries: [],
  entriesSig: '',
  totalCount: 0,
  hasMore: false,
  loadingMore: false,
  loadedServerFilter: 'ALL',
  loadedServerQuery: '',
  renderedList: [],
  renderSeq: 0,
  searchTimer: null,
  filter: 'ALL',
  search: '',
  view: localStorage.getItem('sd_view') || 'grid',
  themePref: localStorage.getItem('servy_theme') || 'auto',
  phoneTheme: 'system',
  canWrite: true,
  readOnly: false,
  privateMode: localStorage.getItem('servy_private_mode') === 'true',
  isEncrypted: false,
  activeTab: 'files',
  previewIdx: -1,
  previewList: [],
  audioIdx: -1,
  audioList: [],
  activeUploads: 0,
  transfers: [],
  transferSeq: 1,
  sessionMovedBytes: 0,
  history: loadTransferHistory(),
  savedDirHandle: null,
  pendingDl: null,
  interfaces: [],
  clientIp: '',
  hotspotMode: false,
  zeroCopyActive: false,
  bandwidthCapMbps: 0,
  speedTestRunning: false,
  speedTestLiveMbps: 0,
  lastQueueSig: '',
  lastHistorySig: '',
  devices: [],
  devicesRev: 0,
  activeDeviceId: 'phone',
  pathByDevice: {},
  dirLoadSeq: 0,
  activeDirAbort: null,
  devicePollAbort: null,
  devicePollRunning: false,
  selectedPaths: new Set(),
  lastSelectedIdx: -1,
  progressMap: new Map(),
};

const PROGRESS_STORAGE_KEY = 'servy_playback_progress_v1';

function progressKey(devId, path, size) {
  return (devId || 'phone') + '|' + String(path || '/') + '|' + String(Number(size || 0));
}

function isProgressCompleted(posSec, durSec) {
  const pos = Number(posSec || 0);
  const dur = Number(durSec || 0);
  return dur > 0 && ((pos / dur) >= 0.95 || (dur - pos) <= 15);
}

function loadLocalProgressCache() {
  if (state.privateMode) return;
  try {
    const raw = localStorage.getItem(PROGRESS_STORAGE_KEY);
    if (!raw) return;
    const arr = JSON.parse(raw);
    if (!Array.isArray(arr)) return;
    for (const r of arr) {
      if (!r || !r.path || Number(r.positionSec || 0) < 5) continue;
      if (isProgressCompleted(r.positionSec, r.durationSec)) continue;
      const devId = r.deviceId || 'phone';
      const size = Number(r.size || 0);
      state.progressMap.set(progressKey(devId, r.path, size), {
        deviceId: devId,
        path: r.path,
        size,
        fileName: r.fileName || r.path.split('/').pop() || 'Video',
        positionSec: Number(r.positionSec || 0),
        durationSec: Number(r.durationSec || 0),
        updatedAtMs: Number(r.updatedAtMs || 0),
      });
    }
  } catch (_) {}
}

function persistLocalProgressCache() {
  if (state.privateMode) return;
  try {
    const arr = Array.from(state.progressMap.values())
      .sort((a, b) => (b.updatedAtMs || 0) - (a.updatedAtMs || 0))
      .slice(0, 120);
    localStorage.setItem(PROGRESS_STORAGE_KEY, JSON.stringify(arr));
  } catch (_) {}
}

function getSavedProgressEntry(devId, item) {
  if (!item || item.isDirectory || !item.path) return null;
  return state.progressMap.get(progressKey(devId || state.activeDeviceId || 'phone', item.path, item.size)) || null;
}

function setLocalProgressRecord(record) {
  if (state.privateMode || !record || !record.path) return;
  const devId = record.deviceId || 'phone';
  const size = Number(record.size || 0);
  const pos = Number(record.positionSec || 0);
  const dur = Number(record.durationSec || 0);
  for (const [k, v] of state.progressMap.entries()) {
    if (v.deviceId === devId && v.path === record.path && (v.size !== size || pos < 5 || isProgressCompleted(pos, dur))) {
      state.progressMap.delete(k);
    }
  }
  if (pos >= 5 && !isProgressCompleted(pos, dur)) {
    state.progressMap.set(progressKey(devId, record.path, size), {
      deviceId: devId,
      path: record.path,
      size,
      fileName: record.fileName || record.path.split('/').pop() || 'Video',
      positionSec: Math.round(pos * 10) / 10,
      durationSec: Math.round(dur * 10) / 10,
      updatedAtMs: Number(record.updatedAtMs || Date.now()),
    });
  }
  persistLocalProgressCache();
}

function deleteLocalProgressRecord(devId, path, size) {
  const id = devId || 'phone';
  for (const [k, v] of state.progressMap.entries()) {
    if (v.deviceId === id && v.path === path && (size == null || v.size === Number(size))) {
      state.progressMap.delete(k);
    }
  }
  persistLocalProgressCache();
}

async function refreshPlaybackProgress(devId) {
  const targetDev = devId || state.activeDeviceId || 'phone';
  try {
    const res = await fetch('/api/playback-progress?deviceId=' + encodeURIComponent(targetDev) + '&limit=40');
    if (!res.ok) return;
    const data = await res.json().catch(() => null);
    if (!data || !Array.isArray(data.items)) return;
    for (const [k, v] of state.progressMap.entries()) {
      if (v.deviceId === targetDev) state.progressMap.delete(k);
    }
    for (const r of data.items) {
      if (!r || !r.path) continue;
      setLocalProgressRecord(Object.assign({}, r, { deviceId: r.deviceId || targetDev }));
    }
    persistLocalProgressCache();
    renderContinueWatching();
    if (state.activeTab === 'files' && state.renderedList && state.renderedList.length) {
      renderFiles();
    }
  } catch (_) {}
}

function fmtRelativeAgo(tsMs) {
  const diffSec = Math.max(0, Math.floor((Date.now() - Number(tsMs || 0)) / 1000));
  if (diffSec < 60) return 'just now';
  const mins = Math.floor(diffSec / 60);
  if (mins < 60) return mins + 'm ago';
  const hrs = Math.floor(mins / 60);
  if (hrs < 24) return hrs + 'h ago';
  return Math.floor(hrs / 24) + 'd ago';
}

function renderContinueWatching() {
  const sec = el('continueWatchingSection');
  const row = el('continueWatchingRow');
  const cnt = el('cwCountLabel');
  if (!sec || !row) return;
  const devId = state.activeDeviceId || 'phone';
  const items = Array.from(state.progressMap.values())
    .filter(it => it.deviceId === devId && it.positionSec >= 5 && !isProgressCompleted(it.positionSec, it.durationSec))
    .sort((a, b) => (b.updatedAtMs || 0) - (a.updatedAtMs || 0))
    .slice(0, 12);
  const showStrip = state.activeTab === 'files' && state.filter === 'VIDEO' && items.length > 0 && !state.privateMode;
  if (!showStrip) {
    sec.classList.add('hidden');
    row.innerHTML = '';
    return;
  }
  if (cnt) cnt.textContent = items.length + (items.length === 1 ? ' video' : ' videos');
  row.innerHTML = items.map((it, idx) => {
    const pct = it.durationSec > 0 ? Math.min(98, Math.max(4, Math.round((it.positionSec / it.durationSec) * 100))) : 16;
    const timeLabel = it.durationSec > 0
      ? (fmtTime(it.positionSec) + ' / ' + fmtTime(it.durationSec))
      : ('At ' + fmtTime(it.positionSec));
    const slashIdx = it.path.lastIndexOf('/');
    const parentLabel = slashIdx > 0 ? it.path.slice(0, slashIdx) : '';
    const metaLine = timeLabel + ' · ' + fmtRelativeAgo(it.updatedAtMs) + (parentLabel ? (' · ' + parentLabel) : '');
    return '<div class="cw-card" data-cw-idx="' + idx + '" title="' + escHtml(it.path) + '">' +
      '<div class="cw-card-top">' +
        '<span class="cw-play-pill"><svg width="10" height="10" viewBox="0 0 24 24" fill="currentColor"><polygon points="6 4 20 12 6 20 6 4"/></svg>Resume ' + fmtTime(it.positionSec) + '</span>' +
        '<button type="button" class="cw-remove" data-cw-rm="' + idx + '" title="Remove from Continue Watching" aria-label="Remove from Continue Watching">&times;</button>' +
      '</div>' +
      '<div class="cw-name">' + escHtml(it.fileName) + '</div>' +
      '<div class="cw-meta">' + escHtml(metaLine) + '</div>' +
      '<div class="cw-track"><div class="cw-fill" style="width:' + pct + '%;"></div></div>' +
    '</div>';
  }).join('');
  sec.classList.remove('hidden');

  row.querySelectorAll('[data-cw-rm]').forEach(btn => {
    btn.onclick = ev => {
      ev.stopPropagation();
      const target = items[Number(btn.dataset.cwRm)];
      if (!target) return;
      deleteLocalProgressRecord(target.deviceId, target.path, target.size);
      renderContinueWatching();
      renderFiles();
      fetch('/api/playback-progress?deviceId=' + encodeURIComponent(target.deviceId) + '&path=' + encodeURIComponent(target.path) + '&size=' + target.size, {
        method: 'DELETE'
      }).catch(() => {});
    };
  });
  row.querySelectorAll('[data-cw-idx]').forEach(card => {
    card.onclick = () => {
      const target = items[Number(card.dataset.cwIdx)];
      if (target) openVideoFromContinueWatching(target);
    };
  });
}

loadLocalProgressCache();

function apiUrl(endpoint, devId) {
  const id = devId || state.activeDeviceId || 'phone';
  return (id === 'phone' ? '/api' : ('/api/d/' + encodeURIComponent(id))) + endpoint;
}

function getDeviceById(id) {
  return (state.devices || []).find(d => d.id === id) || null;
}

function writeHashRoute(devId, path) {
  const d = devId || 'phone';
  const p = path || '/';
  const nextHash = d === 'phone'
    ? ('#' + encodeURIComponent(p))
    : ('#d=' + encodeURIComponent(d) + '&p=' + encodeURIComponent(p));
  if (location.hash !== nextHash) {
    try { history.replaceState(null, '', nextHash); } catch (_) { location.hash = nextHash; }
  }
}

function parseHashRoute() {
  const raw = (location.hash || '').replace(/^#/, '');
  if (!raw || raw.startsWith('s=')) return { devId: 'phone', path: '/' };
  if (raw.startsWith('d=')) {
    const params = new URLSearchParams(raw);
    const devId = params.get('d') || 'phone';
    const path = params.get('p') || '/';
    return { devId, path };
  }
  try {
    return { devId: 'phone', path: decodeURIComponent(raw) || '/' };
  } catch (_) {
    return { devId: 'phone', path: '/' };
  }
}

function loadTransferHistory() {
  try {
    if (localStorage.getItem('servy_private_mode') === 'true') return [];
    const raw = localStorage.getItem('servy_transfer_history');
    const arr = raw ? JSON.parse(raw) : [];
    return Array.isArray(arr) ? arr : [];
  } catch (_) {
    return [];
  }
}

function saveTransferHistory() {
  try {
    if (state.privateMode) {
      localStorage.removeItem('servy_transfer_history');
      return;
    }
    localStorage.setItem('servy_transfer_history', JSON.stringify(state.history.slice(0, 50)));
  } catch (_) {}
}

const el = id => document.getElementById(id);

function resolveEffectiveTheme(pref) {
  if (pref === 'dark' || pref === 'light') return pref;
  if (state.phoneTheme === 'dark' || state.phoneTheme === 'light') return state.phoneTheme;
  return (window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches) ? 'dark' : 'light';
}

function applyWebTheme(pref, persist) {
  state.themePref = pref || 'auto';
  if (persist) {
    if (state.themePref === 'dark' || state.themePref === 'light') {
      localStorage.setItem('servy_theme', state.themePref);
    } else {
      localStorage.removeItem('servy_theme');
    }
  }
  const effective = resolveEffectiveTheme(state.themePref);
  document.documentElement.setAttribute('data-theme', effective);
  const iconHtml = effective === 'dark' ? SVG_SUN : SVG_MOON;
  const label = effective === 'dark' ? 'Switch to Light Mode' : 'Switch to Dark Mode';
  if (el('themeToggleBtn')) {
    el('themeToggleBtn').innerHTML = iconHtml;
    el('themeToggleBtn').title = label;
  }
  if (el('lockThemeToggleBtn')) {
    el('lockThemeToggleBtn').innerHTML = iconHtml;
    el('lockThemeToggleBtn').title = label;
  }
  syncWebSettingsUi();
}

function toggleThemeQuick() {
  const cur = document.documentElement.getAttribute('data-theme') || 'light';
  applyWebTheme(cur === 'dark' ? 'light' : 'dark', true);
}

function syncWebSettingsUi() {
  el('wsThemeSeg')?.querySelectorAll('[data-theme-opt]').forEach(b => {
    b.classList.toggle('active', b.dataset.themeOpt === state.themePref);
  });
  el('wsViewSeg')?.querySelectorAll('[data-view-opt]').forEach(b => {
    b.classList.toggle('active', b.dataset.viewOpt === state.view);
  });
  const autoNext = localStorage.getItem('servy_autonext') !== 'false';
  const sw = el('wsAutoNextSwitch');
  if (sw) {
    sw.classList.toggle('on', autoNext);
    sw.setAttribute('aria-checked', String(autoNext));
  }
  const subSz = localStorage.getItem('servy_subsize') || 'md';
  el('wsSubSizeSeg')?.querySelectorAll('[data-sub-opt]').forEach(b => {
    b.classList.toggle('active', b.dataset.subOpt === subSz);
  });
  const privSw = el('wsPrivateModeSwitch');
  if (privSw) {
    privSw.classList.toggle('on', !!state.privateMode);
    privSw.setAttribute('aria-checked', String(!!state.privateMode));
  }
}

el('themeToggleBtn').onclick = toggleThemeQuick;
el('lockThemeToggleBtn').onclick = toggleThemeQuick;
el('lockSessionBtn').onclick = async () => {
  stopHostServer();
  stopDevicePollLoop();
  await fetch('/api/logout', { method: 'POST' }).catch(() => {});
  el('appShell').classList.add('hidden');
  el('pinInput').value = '';
  init();
};
el('webSettingsBtn').onclick = () => {
  syncWebSettingsUi();
  if (typeof syncPwaInstallUi === 'function') syncPwaInstallUi();
  el('webSettingsModal').classList.remove('hidden');
};
el('wsCloseBtn').onclick = () => el('webSettingsModal').classList.add('hidden');
el('webSettingsModal').onclick = e => {
  if (e.target === el('webSettingsModal')) el('webSettingsModal').classList.add('hidden');
};
el('wsThemeSeg').onclick = e => {
  const b = e.target.closest('[data-theme-opt]');
  if (b) applyWebTheme(b.dataset.themeOpt, true);
};
el('wsViewSeg').onclick = e => {
  const b = e.target.closest('[data-view-opt]');
  if (!b) return;
  state.view = b.dataset.viewOpt;
  localStorage.setItem('sd_view', state.view);
  syncWebSettingsUi();
  renderFiles();
};
el('wsAutoNextSwitch').onclick = () => {
  const next = localStorage.getItem('servy_autonext') === 'false';
  localStorage.setItem('servy_autonext', String(next));
  vlc.autoNext = next;
  if (el('vlcAutoNextBtn')) {
    el('vlcAutoNextBtn').textContent = next ? 'On' : 'Off';
    el('vlcAutoNextBtn').classList.toggle('active', next);
  }
  syncWebSettingsUi();
};
el('wsSubSizeSeg').onclick = e => {
  const b = e.target.closest('[data-sub-opt]');
  if (!b) return;
  const sz = b.dataset.subOpt;
  localStorage.setItem('servy_subsize', sz);
  vlc.subSize = sz;
  if (el('vlcSubOverlay')) {
    el('vlcSubOverlay').className = 'vlc-sub ' + sz + (vlc.activeSubId === 'off' ? ' hidden' : '');
  }
  syncWebSettingsUi();
};
el('wsPrivateModeSwitch').onclick = () => {
  state.privateMode = !state.privateMode;
  if (state.privateMode) {
    localStorage.setItem('servy_private_mode', 'true');
    localStorage.removeItem('servy_transfer_history');
    localStorage.removeItem(PROGRESS_STORAGE_KEY);
    state.history = [];
    state.progressMap.clear();
    renderContinueWatching();
    renderFiles();
    if (typeof renderTransfersPage === 'function') renderTransfersPage(true);
  } else {
    localStorage.removeItem('servy_private_mode');
    refreshPlaybackProgress(state.activeDeviceId || 'phone');
  }
  syncWebSettingsUi();
};

const ICONS = {
  FOLDER: '<svg width="20" height="20" viewBox="0 0 24 24" fill="currentColor"><path d="M10 4H4a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2V8a2 2 0 0 0-2-2h-8l-2-2z"/></svg>',
  VIDEO: '<svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><polygon points="5 3 19 12 5 21 5 3"/></svg>',
  AUDIO: '<svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M9 18V5l12-2v13"/><circle cx="6" cy="18" r="3"/><circle cx="18" cy="16" r="3"/></svg>',
  IMAGE: '<svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><rect x="3" y="3" width="18" height="18" rx="2"/><circle cx="8.5" cy="8.5" r="1.5"/><path d="m21 15-5-5L5 21"/></svg>',
  DOCUMENT: '<svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z"/><polyline points="14 2 14 8 20 8"/></svg>',
  ARCHIVE: '<svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M21 8v13H3V8"/><path d="M1 3h22v5H1z"/><path d="M10 12h4"/></svg>',
  OTHER: '<svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M13 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V9z"/><polyline points="13 2 13 9 20 9"/></svg>',
};
const SVG_DL = '<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2"><path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><polyline points="7 10 12 15 17 10"/><line x1="12" y1="15" x2="12" y2="3"/></svg>';

function fmtBytes(b) {
  if (!b) return '0 B';
  const u = ['B', 'KB', 'MB', 'GB', 'TB'];
  const i = Math.min(u.length - 1, Math.floor(Math.log(b) / Math.log(1024)));
  return (b / Math.pow(1024, i)).toFixed(i === 0 ? 0 : 1) + ' ' + u[i];
}

function fmtTime(sec) {
  if (!isFinite(sec) || sec < 0) return '0:00';
  const s = Math.floor(sec);
  const h = Math.floor(s / 3600);
  const m = Math.floor((s % 3600) / 60);
  const r = s % 60;
  return h > 0
    ? h + ':' + String(m).padStart(2, '0') + ':' + String(r).padStart(2, '0')
    : m + ':' + String(r).padStart(2, '0');
}

function escHtml(s) {
  return String(s).replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
}

async function init() {
  const hashRaw = location.hash || '';
  const bootToken = hashRaw.startsWith('#s=') ? decodeURIComponent(hashRaw.slice(3)) : '';
  if (bootToken) {
    try { history.replaceState(null, '', '/'); } catch (_) {}
    await fetch('/api/auth', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ token: bootToken })
    }).catch(() => {});
  }
  const res = await fetch('/api/info');
  const info = await res.json();
  if (info.theme) state.phoneTheme = info.theme;
  state.isEncrypted = !!info.encrypted;
  state.readOnly = !!info.readOnly;
  state.hotspotMode = !!info.hotspotMode;
  state.zeroCopyActive = !!info.zeroCopyActive || !info.encrypted;
  if (typeof info.bandwidthCapMbps === 'number' && isFinite(info.bandwidthCapMbps)) {
    state.bandwidthCapMbps = Math.max(0, Math.min(500, Math.round(info.bandwidthCapMbps)));
  }
  if (Array.isArray(info.interfaces)) state.interfaces = info.interfaces;
  if (info.clientIp) state.clientIp = info.clientIp;
  applyWebTheme(localStorage.getItem('servy_theme') || 'auto', false);
  el('tlsBadge').classList.toggle('hidden', !info.encrypted);
  el('readOnlyBadge').classList.toggle('hidden', !state.readOnly);
  el('lockSessionBtn').classList.toggle('hidden', !(info.authRequired && info.authenticated));
  if (el('txEngineMode')) {
    el('txEngineMode').textContent = info.encrypted ? 'HTTPS · 4 Streams' : 'HTTP Zero-Copy · 4 Streams';
  }
  if (el('wsTransferBadge') && el('wsTransferHint')) {
    if (info.encrypted) {
      el('wsTransferBadge').textContent = 'HTTPS';
      el('wsTransferHint').textContent = 'Switch to Wire-Speed HTTP on the host phone for zero-copy 5 GHz max speed';
    } else {
      el('wsTransferBadge').textContent = 'Direct HTTP';
      el('wsTransferHint').textContent = 'Zero-copy sendfile mode active for max 5 GHz LAN speed';
    }
  }
  syncTransferSpeedUi();
  if (info.authRequired && !info.authenticated) {
    el('appShell').classList.add('hidden');
    el('lockScreen').classList.remove('hidden');
    el('pinInput').focus();
  } else {
    el('lockScreen').classList.add('hidden');
    el('appShell').classList.remove('hidden');
    const route = parseHashRoute();
    state.activeDeviceId = route.devId || 'phone';
    await refreshDevices(false);
    if (!getDeviceById(state.activeDeviceId)) {
      state.activeDeviceId = 'phone';
    }
    if (isDeviceOwner(state.activeDeviceId)) {
      await restoreSavedHostRoots(state.activeDeviceId);
    }
    renderDeviceTabsBar();
    loadDir(route.path || '/');
    refreshPlaybackProgress(state.activeDeviceId || 'phone');
    startDevicePollLoop();
    renderTransfersPage(true);
    maybeShowDirectRouteHint();
  }
}

el('pinSubmit').onclick = submitPin;
el('pinInput').onkeydown = e => { if (e.key === 'Enter') submitPin(); };
async function submitPin() {
  const res = await fetch('/api/auth', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ pin: el('pinInput').value })
  });
  if (res.ok) {
    el('pinErr').classList.add('hidden');
    init();
  } else {
    el('pinErr').classList.remove('hidden');
  }
}

function syncHeaderActionButtons() {
  const onFiles = state.activeTab === 'files';
  const isRemoteDev = (state.activeDeviceId || 'phone') !== 'phone';
  const activeDev = getDeviceById(state.activeDeviceId);
  const isRemoteOffline = isRemoteDev && (!activeDev || !activeDev.online);
  const allowDeviceWrite = onFiles && !isRemoteOffline && (!isRemoteDev ? !state.readOnly : true);
  const allowFolderDrop = allowDeviceWrite && state.canWrite;

  if (el('uploadBtn')) {
    el('uploadBtn').disabled = !allowFolderDrop;
    el('uploadBtn').classList.toggle('hidden', !allowDeviceWrite);
  }
  if (el('newFolderBtn')) {
    el('newFolderBtn').disabled = !allowFolderDrop;
    el('newFolderBtn').classList.toggle('hidden', !allowDeviceWrite);
  }
  if (el('dropStrip')) {
    el('dropStrip').classList.toggle('hidden', !allowFolderDrop);
  }
  if (el('readOnlyBadge')) {
    const showRo = isRemoteDev
      ? (!isRemoteOffline && !state.canWrite && (state.path || '/') !== '/')
      : state.readOnly;
    el('readOnlyBadge').classList.toggle('hidden', !showRo);
  }
  if (el('viewToggleBtn')) el('viewToggleBtn').classList.toggle('hidden', !onFiles);
  if (el('refreshBtn')) el('refreshBtn').classList.toggle('hidden', !onFiles);
  if (el('searchWrap')) el('searchWrap').classList.toggle('hidden', !onFiles);
  updateZipBtnVisibility();
  if (!onFiles || isRemoteOffline) {
    if (el('downloadZipBtn')) el('downloadZipBtn').classList.add('hidden');
  }
}

function buildDirFilesQuery(path, offset, limit, forceRefresh) {
  let q = '/files?path=' + encodeURIComponent(path) +
    '&offset=' + offset +
    '&limit=' + limit;
  if (state.filter && state.filter !== 'ALL') {
    q += '&kind=' + encodeURIComponent(state.filter);
  }
  if (state.search) {
    q += '&q=' + encodeURIComponent(state.search);
  }
  if (forceRefresh) {
    q += '&refresh=1';
  }
  return q;
}

function updatePaginationBar() {
  const bar = el('filePaginationBar');
  const info = el('filePaginationInfo');
  const moreBtn = el('loadMoreFilesBtn');
  const allBtn = el('loadAllFilesBtn');
  if (!bar) return;
  const loaded = (state.renderedList || []).length;
  const total = Math.max(loaded, state.totalCount || 0);
  if (!state.hasMore || total <= loaded) {
    bar.classList.add('hidden');
    return;
  }
  const remaining = total - loaded;
  if (info) {
    info.textContent = 'Showing ' + loaded.toLocaleString() + ' of ' + total.toLocaleString() + ' items (' + remaining.toLocaleString() + ' more)';
  }
  if (moreBtn) {
    moreBtn.disabled = state.loadingMore;
    moreBtn.textContent = state.loadingMore ? 'Loading...' : ('Load next ' + Math.min(DIR_PAGE_SIZE, remaining));
  }
  if (allBtn) {
    allBtn.disabled = state.loadingMore;
    allBtn.classList.toggle('hidden', remaining <= DIR_PAGE_SIZE);
  }
  bar.classList.remove('hidden');
}

async function loadDir(path, silent = false, forceRefresh = false) {
  const target = path || '/';
  const devId = state.activeDeviceId || 'phone';
  const changedDir = target !== state.path;
  const mySeq = ++state.dirLoadSeq;

  if (!silent) {
    if (state.activeDirAbort) {
      try { state.activeDirAbort.abort(); } catch (_) {}
      state.activeDirAbort = null;
    }
    state.entries = [];
    state.entriesSig = '';
    state.totalCount = 0;
    state.hasMore = false;
    state.loadingMore = false;
    updatePaginationBar();
  }
  if (!silent || changedDir) {
    state.path = target;
    state.pathByDevice[devId] = target;
    writeHashRoute(devId, target);
    if (changedDir) {
      state.selectedPaths.clear();
      state.lastSelectedIdx = -1;
      syncBatchToolbar();
    }
  }

  const isRemoteDev = devId !== 'phone';
  const activeDev = getDeviceById(devId);
  if (isRemoteDev && (!activeDev || !activeDev.online)) {
    state.entries = [];
    state.entriesSig = '';
    state.totalCount = 0;
    state.hasMore = false;
    state.canWrite = false;
    state.selectedPaths.clear();
    state.lastSelectedIdx = -1;
    syncBatchToolbar();
    updatePaginationBar();
    el('filesBody').classList.add('hidden');
    el('hostLiveBanner').classList.add('hidden');
    el('remoteOfflineStage').classList.remove('hidden');
    renderOfflineStage(activeDev);
    syncHeaderActionButtons();
    return;
  }

  el('remoteOfflineStage').classList.add('hidden');
  el('filesBody').classList.remove('hidden');
  renderHostLiveBanner();
  if (!silent) {
    renderBreadcrumbs();
    el('itemCount').textContent = 'Loading...';
    el('fileContainer').className = '';
    el('fileContainer').innerHTML = '<div class="empty"><p>Loading files...</p></div>';
    syncHeaderActionButtons();
  }

  const reqLimit = silent ? Math.max(DIR_PAGE_SIZE, (state.entries || []).length || DIR_PAGE_SIZE) : DIR_PAGE_SIZE;
  const reqFilter = state.filter || 'ALL';
  const reqSearch = state.search || '';
  const ctrl = new AbortController();
  if (!silent) state.activeDirAbort = ctrl;
  let res;
  try {
    res = await fetch(apiUrl(buildDirFilesQuery(state.path, 0, reqLimit, forceRefresh), devId), { signal: ctrl.signal });
  } catch (err) {
    if (err && err.name === 'AbortError') return;
    if (mySeq === state.dirLoadSeq && !silent) {
      el('itemCount').textContent = '0 items';
      el('fileContainer').innerHTML = '<div class="empty"><p>Unable to reach device</p></div>';
      updatePaginationBar();
    }
    return;
  }
  if (mySeq !== state.dirLoadSeq || state.activeDeviceId !== devId || state.path !== target) return;

  if (res.status === 401) { init(); return; }
  if (res.status === 503 && isRemoteDev) {
    if (activeDev) activeDev.online = false;
    state.entries = [];
    state.entriesSig = '';
    state.totalCount = 0;
    state.hasMore = false;
    updatePaginationBar();
    renderDeviceTabsBar();
    el('filesBody').classList.add('hidden');
    el('hostLiveBanner').classList.add('hidden');
    el('remoteOfflineStage').classList.remove('hidden');
    renderOfflineStage(activeDev);
    syncHeaderActionButtons();
    refreshDevices(false);
    return;
  }
  if (!res.ok) {
    if (target !== '/') {
      loadDir('/', false);
    } else if (!silent) {
      el('itemCount').textContent = '0 items';
      el('fileContainer').innerHTML = '<div class="empty"><p>No shared folders available</p></div>';
      updatePaginationBar();
    }
    return;
  }

  const data = await res.json().catch(() => null);
  if (!data || mySeq !== state.dirLoadSeq || state.activeDeviceId !== devId || state.path !== target) return;

  const nextEntries = data.entries || [];
  const nextTotal = typeof data.totalCount === 'number' ? data.totalCount : nextEntries.length;
  const nextHasMore = Boolean(data.hasMore && nextEntries.length < nextTotal);
  const nextSig = devId + '|' + target + '|' + reqFilter + '|' + reqSearch + '|' + nextTotal + '|' + nextHasMore + '|' + JSON.stringify(nextEntries) + '|' + data.canWrite;
  if (silent && !changedDir && nextSig === state.entriesSig) return;

  state.entries = nextEntries;
  state.entriesSig = nextSig;
  state.totalCount = nextTotal;
  state.hasMore = nextHasMore;
  state.loadedServerFilter = reqFilter;
  state.loadedServerQuery = reqSearch;
  state.canWrite = isRemoteDev ? Boolean(data.canWrite) : (!state.readOnly && data.canWrite !== false);
  syncHeaderActionButtons();
  renderBreadcrumbs();
  renderFiles();
}

async function loadMoreDirEntries(pageLimit = DIR_PAGE_SIZE) {
  if (state.loadingMore || !state.hasMore) return false;
  const devId = state.activeDeviceId || 'phone';
  const target = state.path || '/';
  const mySeq = state.dirLoadSeq;
  const offset = state.entries.length;
  state.loadingMore = true;
  updatePaginationBar();
  try {
    const res = await fetch(apiUrl(buildDirFilesQuery(target, offset, pageLimit, false), devId));
    if (!res.ok || mySeq !== state.dirLoadSeq || state.activeDeviceId !== devId || state.path !== target) return false;
    const data = await res.json().catch(() => null);
    if (!data || mySeq !== state.dirLoadSeq || state.activeDeviceId !== devId || state.path !== target) return false;
    const batch = Array.isArray(data.entries) ? data.entries : [];
    const nextTotal = typeof data.totalCount === 'number' ? data.totalCount : (offset + batch.length);
    if (batch.length) {
      state.entries = state.entries.concat(batch);
    }
    state.totalCount = Math.max(state.entries.length, nextTotal);
    state.hasMore = Boolean(data.hasMore && batch.length > 0 && state.entries.length < state.totalCount);
    state.entriesSig = '';
    appendRenderedEntries(batch);
    return true;
  } catch (_) {
    return false;
  } finally {
    if (mySeq === state.dirLoadSeq) {
      state.loadingMore = false;
      updatePaginationBar();
    }
  }
}

async function loadAllRemainingEntries() {
  while (state.hasMore && !state.loadingMore) {
    const ok = await loadMoreDirEntries(1000);
    if (!ok) break;
  }
}

function renderBreadcrumbs() {
  const parts = state.path.split('/').filter(Boolean);
  const dev = getDeviceById(state.activeDeviceId);
  const rootLabel = (dev && dev.id !== 'phone') ? dev.name : 'Home';
  let html = '<button class="crumb ' + (parts.length === 0 ? 'current' : '') + '" data-p="/">' + escHtml(rootLabel) + '</button>';
  let acc = '';
  parts.forEach((p, i) => {
    acc += '/' + p;
    const cls = i === parts.length - 1 ? 'crumb current' : 'crumb';
    html += '<span class="crumb-sep">/</span><button class="' + cls + '" data-p="' + escHtml(acc) + '">' + escHtml(p) + '</button>';
  });
  el('breadcrumbs').innerHTML = html;
  el('breadcrumbs').querySelectorAll('button').forEach(b => {
    b.onclick = () => loadDir(b.dataset.p);
  });
}

function filteredEntries() {
  return state.entries.filter(item => {
    if (state.filter !== 'ALL' && !item.isDirectory && item.mediaKind !== state.filter) return false;
    if (state.search && !item.name.toLowerCase().includes(state.search)) return false;
    return true;
  });
}

function updateZipBtnVisibility() {
  const zipBtn = el('downloadZipBtn');
  if (!zipBtn) return;
  const isRemoteOffline = state.activeDeviceId !== 'phone' && !el('remoteOfflineStage').classList.contains('hidden');
  if (state.activeTab === 'files' && !isRemoteOffline && state.entries.length > 0) {
    const zipTargets = state.path === '/' ? state.entries.map(e => e.path).join('|') : state.path;
    zipBtn.href = apiUrl('/zip?paths=' + encodeURIComponent(zipTargets));
    zipBtn.classList.remove('hidden');
  } else {
    zipBtn.classList.add('hidden');
  }
}

const SVG_CHECK = '<svg width="13" height="13" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="3"><polyline points="20 6 9 17 4 12"/></svg>';

function clearSelection(syncDom = true) {
  state.selectedPaths.clear();
  state.lastSelectedIdx = -1;
  if (syncDom) applySelectionToDom();
  syncBatchToolbar();
}

function applySelectionToDom() {
  const box = el('fileContainer');
  if (!box) return;
  box.querySelectorAll('[data-idx]').forEach(node => {
    const item = state.renderedList[Number(node.dataset.idx)];
    const on = !!(item && state.selectedPaths.has(item.path));
    node.classList.toggle('selected', on);
    const cb = node.querySelector('.sel-check');
    if (cb) cb.setAttribute('aria-checked', on ? 'true' : 'false');
  });
}

function getSelectedItems() {
  if (!state.selectedPaths.size) return [];
  const byPath = new Map();
  for (const item of (state.renderedList || [])) {
    if (state.selectedPaths.has(item.path)) byPath.set(item.path, item);
  }
  for (const item of (state.entries || [])) {
    if (state.selectedPaths.has(item.path) && !byPath.has(item.path)) byPath.set(item.path, item);
  }
  return Array.from(byPath.values());
}

function syncBatchToolbar() {
  const onFiles = state.activeTab === 'files';
  const isRemoteDev = (state.activeDeviceId || 'phone') !== 'phone';
  const activeDev = getDeviceById(state.activeDeviceId);
  const isRemoteOffline = isRemoteDev && (!activeDev || !activeDev.online);
  const list = state.renderedList || [];

  const quickBtn = el('quickSelectAllBtn');
  if (quickBtn) {
    const showQuick = onFiles && !isRemoteOffline && list.length > 0;
    quickBtn.classList.toggle('hidden', !showQuick);
    const allShownSelected = showQuick && list.every(it => state.selectedPaths.has(it.path));
    quickBtn.classList.toggle('active', allShownSelected);
    quickBtn.textContent = allShownSelected ? 'Deselect All' : 'Select All';
  }

  const bar = el('batchActionBar');
  if (!bar) return;
  const selItems = getSelectedItems();
  const count = selItems.length;
  if (!onFiles || isRemoteOffline || count === 0) {
    bar.classList.add('hidden');
    return;
  }
  let fileBytes = 0;
  let folderCount = 0;
  for (const it of selItems) {
    if (it.isDirectory) folderCount++;
    else fileBytes += (it.size || 0);
  }
  const sizeNote = fileBytes > 0 ? (' · ' + fmtBytes(fileBytes)) : '';
  const folderNote = folderCount > 0 ? (' (' + folderCount + (folderCount === 1 ? ' folder' : ' folders') + ')') : '';
  el('batchCountLabel').textContent = count + ' selected' + folderNote + sizeNote;
  bar.classList.remove('hidden');
}

function handleSelectionClick(idx, shiftKey, forceChecked) {
  const list = state.renderedList || [];
  if (idx < 0 || idx >= list.length) return;
  const item = list[idx];
  const wantSelect = (typeof forceChecked === 'boolean') ? forceChecked : !state.selectedPaths.has(item.path);
  if (shiftKey && state.lastSelectedIdx >= 0 && state.lastSelectedIdx < list.length) {
    const lo = Math.min(state.lastSelectedIdx, idx);
    const hi = Math.max(state.lastSelectedIdx, idx);
    for (let k = lo; k <= hi; k++) {
      if (wantSelect) state.selectedPaths.add(list[k].path);
      else state.selectedPaths.delete(list[k].path);
    }
  } else {
    if (wantSelect) state.selectedPaths.add(item.path);
    else state.selectedPaths.delete(item.path);
  }
  state.lastSelectedIdx = idx;
  applySelectionToDom();
  syncBatchToolbar();
}

function selectAllRendered() {
  const list = state.renderedList || [];
  for (const item of list) state.selectedPaths.add(item.path);
  state.lastSelectedIdx = list.length ? 0 : -1;
  applySelectionToDom();
  syncBatchToolbar();
}

function invertRenderedSelection() {
  const list = state.renderedList || [];
  for (const item of list) {
    if (state.selectedPaths.has(item.path)) state.selectedPaths.delete(item.path);
    else state.selectedPaths.add(item.path);
  }
  state.lastSelectedIdx = -1;
  applySelectionToDom();
  syncBatchToolbar();
}

const SVG_MORE_VERT = '<svg width="17" height="17" viewBox="0 0 24 24" fill="currentColor"><circle cx="12" cy="5" r="2"/><circle cx="12" cy="12" r="2"/><circle cx="12" cy="19" r="2"/></svg>';
const SVG_PLAY_SOLID = '<svg width="20" height="20" viewBox="0 0 24 24" fill="currentColor"><polygon points="6 4 20 12 6 20 6 4"/></svg>';

function closeCardMenus() {
  document.querySelectorAll('.card-menu-pop').forEach(m => m.remove());
  document.querySelectorAll('.card.menu-open').forEach(c => c.classList.remove('menu-open'));
}

function showInlineNotice(msg) {
  let elToast = document.getElementById('servyMiniToast');
  if (!elToast) {
    elToast = document.createElement('div');
    elToast.id = 'servyMiniToast';
    elToast.style.cssText = 'position:fixed;left:50%;bottom:26px;transform:translateX(-50%);z-index:120;padding:9px 16px;border-radius:999px;background:rgba(17,20,24,0.92);color:#f8f9fa;font-size:12.5px;font-weight:600;border:1px solid rgba(255,255,255,0.14);box-shadow:0 10px 28px rgba(0,0,0,0.3);pointer-events:none;transition:opacity 0.18s;';
    document.body.appendChild(elToast);
  }
  elToast.textContent = msg;
  elToast.style.opacity = '1';
  if (elToast._t) clearTimeout(elToast._t);
  elToast._t = setTimeout(() => { elToast.style.opacity = '0'; }, 1800);
}

function openCardMenu(btn, item, idx) {
  const card = btn.closest('.card');
  const alreadyOpen = card && card.classList.contains('menu-open');
  closeCardMenus();
  if (!card || alreadyOpen) return;

  const isSelected = state.selectedPaths.has(item.path);
  const dlHref = item.isDirectory
    ? apiUrl('/zip?paths=' + encodeURIComponent(item.path))
    : apiUrl('/download?path=' + encodeURIComponent(item.path));
  const openLabel = item.isDirectory ? 'Open folder' : (item.mediaKind === 'VIDEO' ? 'Play video' : 'Preview');
  const dlLabel = item.isDirectory ? 'Download ZIP' : 'Download';

  const pop = document.createElement('div');
  pop.className = 'card-menu-pop';
  pop.setAttribute('role', 'menu');
  const actions = [
    { id: 'open', label: openLabel },
    { id: 'download', label: dlLabel },
    { id: 'select', label: isSelected ? 'Deselect' : 'Select' },
  ];
  if (!item.isDirectory && item.mediaKind === 'VIDEO') {
    actions.push({ id: 'refetch_poster', label: 'Refetch poster' });
  }
  if (!item.isDirectory) {
    actions.push({ id: 'copy_link', label: 'Copy link' });
  }
  for (const act of actions) {
    const b = document.createElement('button');
    b.type = 'button';
    b.className = 'card-menu-item';
    b.setAttribute('role', 'menuitem');
    b.textContent = act.label;
    b.addEventListener('click', ev => {
      ev.preventDefault();
      ev.stopPropagation();
      closeCardMenus();
      if (act.id === 'open') {
        openItem(item);
      } else if (act.id === 'download') {
        requestDownloadConfirm(item, dlHref, ev);
      } else if (act.id === 'select') {
        handleSelectionClick(idx, false);
      } else if (act.id === 'refetch_poster') {
        const img = card.querySelector('img.card-poster');
        const nextUrl = apiUrl('/poster?path=' + encodeURIComponent(item.path) + '&name=' + encodeURIComponent(item.name) + '&force=1&t=' + Date.now());
        if (img) {
          img.classList.remove('is-hidden');
          img.dataset.fallbackSrc = apiUrl('/thumb?path=' + encodeURIComponent(item.path) + '&v=' + encodeURIComponent((item.size || 0) + '_' + (item.lastModified || 0)));
          img.src = nextUrl;
          showInlineNotice('Refreshing poster…');
        }
      } else if (act.id === 'copy_link') {
        const absUrl = new URL(dlHref, location.href).href;
        if (navigator.clipboard && typeof navigator.clipboard.writeText === 'function') {
          navigator.clipboard.writeText(absUrl).then(() => showInlineNotice('Link copied')).catch(() => showInlineNotice('Unable to copy link'));
        } else {
          showInlineNotice('Clipboard unavailable');
        }
      }
    });
    pop.appendChild(b);
  }
  const wrap = btn.closest('.card-menu-wrap');
  if (wrap) wrap.appendChild(pop);
  card.classList.add('menu-open');
}

function buildFileItemHtml(item, idx, isGrid) {
  const isSelected = state.selectedPaths.has(item.path);
  const thumbVer = '&v=' + encodeURIComponent((item.size || 0) + '_' + (item.lastModified || 0));
  const thumbSrc = apiUrl('/thumb?path=' + encodeURIComponent(item.path) + thumbVer);
  const posterSrc = apiUrl('/poster?path=' + encodeURIComponent(item.path) + '&name=' + encodeURIComponent(item.name));
  const fallbackIcon = ICONS[item.mediaKind] || ICONS.OTHER;
  const thumb = item.mediaKind === 'IMAGE'
    ? '<img class="thumb" loading="lazy" decoding="async" src="' + thumbSrc + '" alt="">'
    : (item.mediaKind === 'VIDEO'
        ? '<img class="thumb" loading="lazy" decoding="async" src="' + posterSrc + '" data-fallback-src="' + thumbSrc + '" alt="">'
        : fallbackIcon);
  const iconCls = item.isDirectory ? 'icon-box folder' : 'icon-box';
  const dlHref = item.isDirectory
    ? apiUrl('/zip?paths=' + encodeURIComponent(item.path))
    : apiUrl('/download?path=' + encodeURIComponent(item.path));
  const dlName = item.isDirectory ? (item.name + '.zip') : item.name;
  const dlBtn = '<a class="dl-btn" href="' + dlHref + '" download="' + escHtml(dlName) + '" title="' + (item.isDirectory ? 'Download ZIP' : 'Download') + '" aria-label="' + (item.isDirectory ? 'Download ZIP' : 'Download') + '">' + SVG_DL + '</a>';
  const checkBtn = '<button type="button" class="sel-check" role="checkbox" aria-checked="' + (isSelected ? 'true' : 'false') + '" data-sel-idx="' + idx + '" title="Select (Shift+click for range)">' + SVG_CHECK + '</button>';
  const selCls = isSelected ? ' selected' : '';
  const vidProg = (!item.isDirectory && item.mediaKind === 'VIDEO' && !state.privateMode)
    ? getSavedProgressEntry(state.activeDeviceId, item)
    : null;
  const progPct = (vidProg && vidProg.positionSec >= 5)
    ? (vidProg.durationSec > 0 ? Math.min(98, Math.max(4, Math.round((vidProg.positionSec / vidProg.durationSec) * 100))) : 16)
    : 0;
  const progBarHtml = progPct > 0
    ? '<div class="card-prog" title="Saved position ' + fmtTime(vidProg.positionSec) + '"><div class="card-prog-fill" style="width:' + progPct + '%;"></div></div>'
    : '';
  const metaText = item.isDirectory
    ? 'Folder'
    : (fmtBytes(item.size) + (progPct > 0 ? (' · Resume ' + fmtTime(vidProg.positionSec)) : ''));

  if (isGrid) {
    const mediaKindCls = item.isDirectory ? ' folder-media' : (item.mediaKind === 'VIDEO' ? ' video-media' : '');
    let mediaInner = '<div class="card-media-fallback">' + fallbackIcon + '</div>';
    if (item.mediaKind === 'IMAGE') {
      mediaInner += '<img class="card-poster" loading="lazy" decoding="async" src="' + thumbSrc + '" alt="">';
    } else if (item.mediaKind === 'VIDEO') {
      mediaInner += '<img class="card-poster" loading="lazy" decoding="async" src="' + posterSrc + '" data-fallback-src="' + thumbSrc + '" alt="">';
      mediaInner += '<div class="card-media-play"><div class="card-media-play-badge">' + SVG_PLAY_SOLID + '</div></div>';
    }
    return '<div class="card' + selCls + '" data-idx="' + idx + '">' +
      '<div class="card-media' + mediaKindCls + '">' +
        mediaInner +
        '<div class="card-media-dl">' + dlBtn + '</div>' +
        progBarHtml +
      '</div>' +
      '<div class="card-foot">' +
        '<div class="card-foot-info">' +
          '<div class="item-name" title="' + escHtml(item.name) + '">' + escHtml(item.name) + '</div>' +
          '<div class="item-meta">' + metaText + '</div>' +
        '</div>' +
        '<div class="card-menu-wrap">' +
          '<button type="button" class="card-menu-btn" data-menu-idx="' + idx + '" aria-label="More options" aria-haspopup="menu">' + SVG_MORE_VERT + '</button>' +
        '</div>' +
      '</div>' +
    '</div>';
  }
  return '<div class="list-row' + selCls + '" data-idx="' + idx + '">' +
    checkBtn +
    '<div class="' + iconCls + '">' + thumb + '</div>' +
    '<div style="min-width:0;">' +
      '<div class="item-name" title="' + escHtml(item.name) + '">' + escHtml(item.name) + '</div>' +
      progBarHtml +
    '</div>' +
    '<div class="list-size">' + (item.isDirectory ? '—' : fmtBytes(item.size)) + '</div>' +
    dlBtn +
    '</div>';
}

function updateItemCountLabel() {
  const shown = (state.renderedList || []).length;
  const total = state.hasMore ? Math.max(shown, state.totalCount || shown) : shown;
  if (state.hasMore && total > shown) {
    el('itemCount').textContent = total.toLocaleString() + ' items (showing ' + shown.toLocaleString() + ')';
  } else {
    el('itemCount').textContent = total.toLocaleString() + (total === 1 ? ' item' : ' items');
  }
}

function ensureFileContainerDelegation() {
  const box = el('fileContainer');
  if (!box || box._servyDelegated) return;
  box._servyDelegated = true;
  document.addEventListener('click', e => {
    if (!e.target.closest('.card-menu-wrap')) closeCardMenus();
  });
  document.addEventListener('keydown', e => {
    if (e.key === 'Escape') closeCardMenus();
  });
  box.addEventListener('error', e => {
    const img = e.target;
    if (!img || img.tagName !== 'IMG') return;
    if (!img.classList.contains('card-poster') && !img.classList.contains('thumb')) return;
    const fb = img.dataset.fallbackSrc;
    if (fb) {
      delete img.dataset.fallbackSrc;
      img.src = fb;
      return;
    }
    img.classList.add('is-hidden');
  }, true);
  box.addEventListener('click', e => {
    const menuBtn = e.target.closest('.card-menu-btn');
    if (menuBtn) {
      e.preventDefault();
      e.stopPropagation();
      const idx = Number(menuBtn.dataset.menuIdx);
      const item = state.renderedList[idx];
      if (item) openCardMenu(menuBtn, item, idx);
      return;
    }
    if (e.target.closest('.card-menu-pop')) {
      e.stopPropagation();
      return;
    }
    const chk = e.target.closest('.sel-check');
    if (chk) {
      e.preventDefault();
      e.stopPropagation();
      const idx = Number(chk.dataset.selIdx);
      handleSelectionClick(idx, e.shiftKey);
      return;
    }
    const dl = e.target.closest('.dl-btn');
    if (dl) {
      e.stopPropagation();
      const card = dl.closest('[data-idx]');
      if (card) {
        const item = state.renderedList[Number(card.dataset.idx)];
        if (item) requestDownloadConfirm(item, dl.href, e);
      }
      return;
    }
    const card = e.target.closest('[data-idx]');
    if (card) {
      const idx = Number(card.dataset.idx);
      if (e.shiftKey || e.ctrlKey || e.metaKey) {
        e.preventDefault();
        e.stopPropagation();
        handleSelectionClick(idx, e.shiftKey);
        return;
      }
      const item = state.renderedList[idx];
      if (item) openItem(item);
    }
  });
}

function appendRenderedEntries(extraEntries) {
  const box = el('fileContainer');
  if (!box || !extraEntries || !extraEntries.length) return;
  const filteredExtra = extraEntries.filter(item => {
    if (state.filter !== 'ALL' && !item.isDirectory && item.mediaKind !== state.filter) return false;
    if (state.search && !item.name.toLowerCase().includes(state.search)) return false;
    return true;
  });
  if (!filteredExtra.length) {
    updateItemCountLabel();
    updatePaginationBar();
    syncBatchToolbar();
    return;
  }
  const startIdx = state.renderedList.length;
  state.renderedList = state.renderedList.concat(filteredExtra);
  const isGrid = state.view === 'grid';
  if (startIdx === 0) {
    renderFiles();
    return;
  }
  const myRenderSeq = state.renderSeq;
  let pos = 0;
  function pump() {
    if (myRenderSeq !== state.renderSeq) return;
    const end = Math.min(filteredExtra.length, pos + DOM_RENDER_BATCH);
    let html = '';
    for (let i = pos; i < end; i++) {
      html += buildFileItemHtml(filteredExtra[i], startIdx + i, isGrid);
    }
    box.insertAdjacentHTML('beforeend', html);
    pos = end;
    if (pos < filteredExtra.length) {
      requestAnimationFrame(pump);
    }
  }
  pump();
  updateItemCountLabel();
  updateZipBtnVisibility();
  updatePaginationBar();
  syncBatchToolbar();
}

function renderFiles() {
  ensureFileContainerDelegation();
  const list = filteredEntries();
  state.renderedList = list;
  const myRenderSeq = ++state.renderSeq;
  updateItemCountLabel();
  updateZipBtnVisibility();
  updatePaginationBar();
  syncBatchToolbar();
  renderContinueWatching();

  const box = el('fileContainer');
  if (!list.length) {
    box.className = '';
    box.innerHTML = '<div class="empty"><svg width="36" height="36" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6"><path d="M22 19a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h5l2 3h9a2 2 0 0 1 2 2z"/></svg><p>No files here yet</p></div>';
    return;
  }

  const isGrid = state.view === 'grid';
  box.className = isGrid ? 'grid-view' : 'list-view';
  const firstEnd = Math.min(list.length, DOM_RENDER_BATCH);
  let firstHtml = '';
  for (let i = 0; i < firstEnd; i++) {
    firstHtml += buildFileItemHtml(list[i], i, isGrid);
  }
  box.innerHTML = firstHtml;

  if (firstEnd < list.length) {
    let cursor = firstEnd;
    function pumpRemaining() {
      if (myRenderSeq !== state.renderSeq) return;
      const nextEnd = Math.min(list.length, cursor + DOM_RENDER_BATCH);
      let chunkHtml = '';
      for (let i = cursor; i < nextEnd; i++) {
        chunkHtml += buildFileItemHtml(list[i], i, isGrid);
      }
      box.insertAdjacentHTML('beforeend', chunkHtml);
      cursor = nextEnd;
      if (cursor < list.length) {
        requestAnimationFrame(pumpRemaining);
      }
    }
    requestAnimationFrame(pumpRemaining);
  }
}

function triggerNativeDownload(url, fileName) {
  const a = document.createElement('a');
  a.href = url;
  a.download = fileName || '';
  document.body.appendChild(a);
  a.click();
  a.remove();
}

function submitPostZipDownload(paths, chosenZipName, devId) {
  const cleanName = (chosenZipName || 'Servy_Selected.zip').trim();
  const form = document.createElement('form');
  form.method = 'POST';
  form.action = apiUrl('/zip', devId || state.activeDeviceId || 'phone');
  form.style.display = 'none';
  const inp = document.createElement('input');
  inp.type = 'hidden';
  inp.name = 'payload';
  inp.value = JSON.stringify({ paths: paths, name: cleanName });
  form.appendChild(inp);
  document.body.appendChild(form);
  form.submit();
  form.remove();
}

function switchMainTab(tab) {
  state.activeTab = tab === 'transfers' ? 'transfers' : 'files';
  const onTx = state.activeTab === 'transfers';
  el('navFilesTab').classList.toggle('active', !onTx);
  el('navTransfersTab').classList.toggle('active', onTx);
  el('filesView').classList.toggle('hidden', onTx);
  el('transfersView').classList.toggle('hidden', !onTx);
  syncHeaderActionButtons();
  syncBatchToolbar();
  if (onTx) {
    renderTransfersPage(true);
    maybeShowDirectRouteHint();
    if (window.scrollTo) window.scrollTo({ top: 0, behavior: 'smooth' });
  }
}

el('navFilesTab').onclick = () => switchMainTab('files');
el('navTransfersTab').onclick = () => switchMainTab('transfers');
el('txBackToFilesBtn').onclick = () => switchMainTab('files');
el('openTransfersFromMini').onclick = () => {
  el('uploadPanel').classList.add('hidden');
  switchMainTab('transfers');
};

el('txClearDoneBtn').onclick = () => {
  state.transfers = state.transfers.filter(t => t.status === 'active' || t.status === 'saving');
  renderTransfersPage(true);
};

el('txClearHistoryBtn').onclick = () => {
  state.history = [];
  saveTransferHistory();
  renderTransfersPage(true);
};

function findBetterDirectInterface() {
  const host = location.hostname || '';
  const list = Array.isArray(state.interfaces) ? state.interfaces : [];
  return list.find(i => (i.kind === 'USB' || i.kind === 'HOTSPOT') && i.ip && i.ip !== host) || null;
}

function buildSwitchUrlAction(iface) {
  if (!iface || !iface.ip) return '';
  const portPart = location.port ? (':' + location.port) : '';
  const targetUrl = location.protocol + '//' + iface.ip + portPart + '/' + (location.hash || '');
  const label = iface.kind === 'USB' ? ('Switch to USB Tether (' + iface.ip + ')') : ('Switch to Hotspot (' + iface.ip + ')');
  return '<a class="btn btn-primary" href="' + escHtml(targetUrl) + '">' + escHtml(label) + '</a>';
}

function maybeShowDirectRouteHint() {
  if (state.speedTestRunning) return;
  const banner = el('txDiagBanner');
  const titleEl = el('txDiagTitle');
  const bodyEl = el('txDiagBody');
  const actionsEl = el('txDiagActions');
  if (!banner || !titleEl || !bodyEl || !actionsEl) return;
  const better = findBetterDirectInterface();
  if (better) {
    banner.className = 'tx-diag warn';
    titleEl.textContent = 'Connected via ' + (location.hostname || 'Wi-Fi') + ' — Direct ' + (better.label || better.kind) + ' is available on this phone';
    bodyEl.textContent = 'Your phone also has a direct ' + (better.label || better.kind) + ' address (' + better.ip + '). Switching avoids router hops and delivers full 5 GHz / wired LAN speed.';
    actionsEl.innerHTML = buildSwitchUrlAction(better);
  }
}

async function runLanSpeedTest() {
  const btn = el('txSpeedTestBtn');
  const banner = el('txDiagBanner');
  const titleEl = el('txDiagTitle');
  const bodyEl = el('txDiagBody');
  const actionsEl = el('txDiagActions');
  if (!btn || state.speedTestRunning) return;

  state.speedTestRunning = true;
  state.speedTestLiveMbps = 0;
  btn.disabled = true;
  btn.textContent = 'Testing...';
  banner.className = 'tx-diag';
  if (actionsEl) actionsEl.innerHTML = '';
  titleEl.textContent = 'Running pure RAM-to-Wi-Fi LAN speed test (4 streams · 32 MB)...';
  bodyEl.textContent = 'Measuring raw network throughput from phone memory to laptop without reading phone storage.';

  try {
    try {
      const infoResp = await fetch('/api/info');
      if (infoResp.ok) {
        const infoData = await infoResp.json();
        if (Array.isArray(infoData.interfaces)) state.interfaces = infoData.interfaces;
        if (infoData.clientIp) state.clientIp = infoData.clientIp;
      }
    } catch (_) {}

    const startTs = performance.now();
    let loadedBytes = 0;
    let lastUiTs = startTs;

    const updateLiveBanner = () => {
      const now = performance.now();
      const elapsed = Math.max(0.1, (now - startTs) / 1000);
      const mbps = (loadedBytes / (1024 * 1024)) / elapsed;
      state.speedTestLiveMbps = mbps;
      if (el('txLiveSpeed')) el('txLiveSpeed').textContent = mbps.toFixed(1) + ' MB/s';
      if (el('txLiveDot')) el('txLiveDot').classList.add('active');
      titleEl.textContent = 'Testing 4-Stream LAN Speed: ' + mbps.toFixed(1) + ' MB/s (' + (mbps * 8).toFixed(0) + ' Mbps)...';
    };

    const workers = [0, 1, 2, 3].map(async i => {
      const resp = await fetch('/api/speedtest?mb=8&t=' + Date.now() + '_' + i);
      if (!resp.ok) throw new Error('HTTP ' + resp.status);
      if (!resp.body || typeof resp.body.getReader !== 'function') {
        const ab = await resp.arrayBuffer();
        loadedBytes += ab.byteLength;
        updateLiveBanner();
        return ab.byteLength;
      }
      const reader = resp.body.getReader();
      let streamTotal = 0;
      while (true) {
        const step = await reader.read();
        if (step.done) break;
        const n = step.value ? step.value.byteLength : 0;
        if (n > 0) {
          streamTotal += n;
          loadedBytes += n;
          const now = performance.now();
          if (now - lastUiTs >= 150) {
            lastUiTs = now;
            updateLiveBanner();
          }
        }
      }
      return streamTotal;
    });

    const sizes = await Promise.all(workers);
    const totalBytes = sizes.reduce((a, b) => a + b, 0);
    const elapsed = Math.max(0.05, (performance.now() - startTs) / 1000);
    const mbpsBytes = (totalBytes / (1024 * 1024)) / elapsed;
    const mbits = mbpsBytes * 8;
    const host = location.hostname || '';
    const better = findBetterDirectInterface();
    const ifaceSummary = (state.interfaces || []).map(x => (x.label || x.kind) + ' ' + x.ip).join(', ');

    if (mbpsBytes < 12) {
      banner.className = 'tx-diag warn';
      titleEl.textContent = 'Link Speed: ' + mbpsBytes.toFixed(1) + ' MB/s (' + mbits.toFixed(0) + ' Mbps) — Network Link Cap';
      if (better) {
        bodyEl.textContent = 'You are currently downloading through ' + host + ', while your phone also has ' + (better.label || better.kind) + ' (' + better.ip + '). Switch to the direct address for max speed.';
        if (actionsEl) actionsEl.innerHTML = buildSwitchUrlAction(better);
      } else {
        bodyEl.textContent = 'Pure memory-to-laptop speed on ' + host + ' is capped at ' + mbits.toFixed(0) + ' Mbps (so phone storage is NOT the bottleneck). ' +
          'Check laptop Wi-Fi Properties -> Link speed (if 72-144 Mbps, it is on 2.4 GHz or 20 MHz). ' +
          (ifaceSummary ? ('Active phone interfaces: ' + ifaceSummary + '. ') : '') +
          'For instant 35-100+ MB/s (<30s per GB), connect a USB cable and turn on USB Tethering on your phone.';
      }
    } else {
      banner.className = 'tx-diag ok';
      titleEl.textContent = 'Link Speed: ' + mbpsBytes.toFixed(1) + ' MB/s (' + mbits.toFixed(0) + ' Mbps) — High-Speed LAN Ready';
      bodyEl.textContent = 'Your link can transfer 1 GB in ~' + Math.max(1, Math.round(1024 / mbpsBytes)) + 's. If a specific file is slower than this, move it to Quick Share (internal storage) for fastest disk reads.';
    }
  } catch (err) {
    banner.className = 'tx-diag warn';
    titleEl.textContent = 'Speed Test Failed';
    bodyEl.textContent = err && err.message ? err.message : 'Unable to reach /api/speedtest';
  } finally {
    state.speedTestRunning = false;
    state.speedTestLiveMbps = 0;
    btn.disabled = false;
    btn.textContent = 'Test LAN Speed';
    renderTransfersPage(false);
  }
}

if (el('txSpeedTestBtn')) {
  el('txSpeedTestBtn').onclick = runLanSpeedTest;
}

if (el('downloadZipBtn')) {
  el('downloadZipBtn').onclick = e => {
    const zipName = (state.path === '/' ? 'Servy_Files' : (state.path.split('/').filter(Boolean).pop() || 'Servy_Files')) + '.zip';
    requestDownloadConfirm({
      name: zipName,
      path: state.path,
      size: 0,
      isDirectory: true,
      mimeType: 'application/zip'
    }, el('downloadZipBtn').href, e);
  };
}

function fmtTimestamp(ts) {
  if (!ts) return '';
  try {
    const d = new Date(ts);
    const now = new Date();
    const sameDay = d.toDateString() === now.toDateString();
    const hm = d.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
    return sameDay ? ('Today ' + hm) : (d.toLocaleDateString([], { month: 'short', day: 'numeric' }) + ', ' + hm);
  } catch (_) {
    return '';
  }
}

function createTransferJob(opts) {
  const tx = {
    id: 'tx_' + (state.transferSeq++),
    name: opts.name,
    path: opts.path || '',
    isDirectory: !!opts.isDirectory,
    mimeType: opts.mimeType || 'application/octet-stream',
    fallbackUrl: opts.fallbackUrl || '',
    direction: opts.direction || 'download',
    modeLabel: opts.modeLabel || '4-Stream Turbo',
    destLabel: opts.destLabel || 'Downloads Folder',
    totalBytes: opts.totalBytes || 0,
    resumedBytes: opts.resumedBytes || 0,
    loadedBytes: opts.resumedBytes || 0,
    speedBps: 0,
    emaSpeedBps: 0,
    etaSec: Infinity,
    displayEtaSec: Infinity,
    status: 'active',
    statusText: 'Starting...',
    startTs: performance.now(),
    lastSampleTs: 0,
    lastTextRenderTs: 0,
    samples: [],
    ctrl: opts.ctrl || null,
    _canceled: false,
    _finished: false,
  };
  state.transfers.unshift(tx);
  renderTransfersPage(true);
  return tx;
}

function recordTransferSample(tx, deltaBytes) {
  if (!tx || tx._canceled || tx._finished || deltaBytes <= 0) return;
  tx.loadedBytes += deltaBytes;
  state.sessionMovedBytes += deltaBytes;
  const now = performance.now();
  tx.samples.push({ t: now, b: deltaBytes });
  const cutoff = now - 6000;
  while (tx.samples.length > 1 && tx.samples[0].t < cutoff) {
    tx.samples.shift();
  }
  let winBytes = 0;
  for (let i = 0; i < tx.samples.length; i++) winBytes += tx.samples[i].b;
  const winSpanSec = Math.max(0.5, (now - tx.samples[0].t) / 1000);
  const winBps = winBytes / winSpanSec;
  const cumSpanSec = Math.max(0.5, (now - tx.startTs) / 1000);
  const sessionMoved = Math.max(0, tx.loadedBytes - (tx.resumedBytes || 0));
  const cumBps = sessionMoved / cumSpanSec;
  const instantBps = (now - tx.startTs) < 2000 ? winBps : (winBps * 0.65 + cumBps * 0.35);

  const dtSec = tx.lastSampleTs > 0 ? Math.max(0.02, Math.min(2.0, (now - tx.lastSampleTs) / 1000)) : 0;
  tx.lastSampleTs = now;
  if (tx.emaSpeedBps <= 0) {
    tx.emaSpeedBps = instantBps;
  } else {
    const alphaSpeed = 1 - Math.exp(-dtSec / 2.0);
    tx.emaSpeedBps += alphaSpeed * (instantBps - tx.emaSpeedBps);
  }
  tx.speedBps = tx.emaSpeedBps;

  if (tx.totalBytes > 0 && tx.speedBps > 1024) {
    const remaining = Math.max(0, tx.totalBytes - tx.loadedBytes);
    const rawEta = remaining / tx.speedBps;
    if (!isFinite(tx.displayEtaSec)) {
      tx.displayEtaSec = rawEta;
    } else {
      const expected = Math.max(0, tx.displayEtaSec - dtSec);
      const tauEta = rawEta > expected ? 5.0 : 2.5;
      const alphaEta = 1 - Math.exp(-dtSec / tauEta);
      let nextEta = expected + alphaEta * (rawEta - expected);
      if (nextEta > expected && (nextEta - expected) < 1.2) {
        nextEta = expected;
      }
      tx.displayEtaSec = Math.max(0, nextEta);
    }
    tx.etaSec = tx.displayEtaSec;
  } else {
    tx.etaSec = Infinity;
  }
  renderTransfersThrottled();
}

function finishTransferJob(tx, status, statusText, movedOverride) {
  if (!tx || tx._finished) return;
  tx._finished = true;
  tx.status = status;
  tx.statusText = statusText;
  tx.speedBps = 0;
  tx.etaSec = 0;
  const finalBytes = movedOverride != null ? movedOverride : (status === 'done' && tx.totalBytes > 0 ? tx.totalBytes : tx.loadedBytes);
  if (status === 'done' && tx.totalBytes > 0) tx.loadedBytes = tx.totalBytes;
  const durSec = Math.max(0.05, (performance.now() - tx.startTs) / 1000);
  const sessionMoved = Math.max(0, finalBytes - (tx.resumedBytes || 0));
  const avgMbps = (sessionMoved / (1024 * 1024)) / durSec;
  tx.avgMbps = avgMbps;

  state.history.unshift({
    id: tx.id,
    name: tx.name,
    path: tx.path,
    isDirectory: tx.isDirectory,
    mimeType: tx.mimeType,
    fallbackUrl: tx.fallbackUrl,
    size: finalBytes || tx.totalBytes,
    direction: tx.direction,
    modeLabel: tx.modeLabel,
    destLabel: tx.destLabel,
    avgMbps: avgMbps,
    durationSec: durSec,
    status: status,
    statusText: statusText,
    finishedAt: Date.now(),
  });
  if (state.history.length > 50) state.history.length = 50;
  saveTransferHistory();
  renderTransfersPage(true);
}

let txRenderScheduled = false;
function renderTransfersThrottled() {
  if (txRenderScheduled) return;
  txRenderScheduled = true;
  requestAnimationFrame(() => {
    txRenderScheduled = false;
    renderTransfersPage(false);
  });
}

const SVG_ARROW_DL = '<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2"><path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><polyline points="7 10 12 15 17 10"/><line x1="12" y1="15" x2="12" y2="3"/></svg>';
const SVG_ARROW_UP = '<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2"><path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><polyline points="17 8 12 3 7 8"/><line x1="12" y1="3" x2="12" y2="15"/></svg>';

function wakeTxWaiters(tx) {
  if (!tx) return;
  if (typeof tx._retryWake === 'function') {
    const fn = tx._retryWake;
    tx._retryWake = null;
    fn();
  }
  if (Array.isArray(tx._pauseWaiters) && tx._pauseWaiters.length > 0) {
    const waiters = tx._pauseWaiters.splice(0, tx._pauseWaiters.length);
    for (let i = 0; i < waiters.length; i++) waiters[i]();
  }
}

function waitWhilePaused(tx) {
  if (!tx || !tx._paused || tx._canceled) return Promise.resolve();
  return new Promise(resolve => {
    if (!Array.isArray(tx._pauseWaiters)) tx._pauseWaiters = [];
    tx._pauseWaiters.push(resolve);
  });
}

function waitForOnlineOrDelay(tx, delayMs, label) {
  if (!tx || tx._canceled) return Promise.resolve();
  tx._retrying = true;
  const offline = typeof navigator !== 'undefined' && navigator.onLine === false;
  tx.statusText = offline ? 'Waiting for Wi-Fi…' : label;
  renderTransfersPage(true);
  return new Promise(resolve => {
    let settled = false;
    let timer = null;
    const onOnline = () => done();
    const done = () => {
      if (settled) return;
      settled = true;
      if (timer) clearTimeout(timer);
      try { window.removeEventListener('online', onOnline); } catch (_) {}
      if (tx._retryWake === done) tx._retryWake = null;
      resolve();
    };
    tx._retryWake = done;
    try { window.addEventListener('online', onOnline, { once: true }); } catch (_) {}
    timer = setTimeout(done, Math.max(100, delayMs));
  }).finally(() => {
    tx._retrying = false;
  });
}

function computeTxMetrics(tx) {
  const pct = tx.totalBytes > 0
    ? Math.min(100, (tx.loadedBytes / tx.totalBytes) * 100)
    : (tx.status === 'done' ? 100 : 0);
  const isPaused = tx.status === 'paused';
  const isLive = tx.status === 'active' || tx.status === 'saving' || isPaused;
  const speedText = isPaused
    ? 'Paused'
    : (tx._retrying
      ? 'Retrying…'
      : (isLive
        ? ((tx.speedBps / (1024 * 1024)).toFixed(1) + ' MB/s')
        : (tx.avgMbps > 0 ? ('Avg ' + tx.avgMbps.toFixed(1) + ' MB/s') : tx.statusText)));
  const sizeText = tx.totalBytes > 0
    ? (fmtBytes(tx.loadedBytes) + ' / ' + fmtBytes(tx.totalBytes))
    : fmtBytes(tx.loadedBytes);
  const etaText = isPaused
    ? (tx.statusText || 'Paused · ready to resume')
    : (tx._retrying && tx.statusText
      ? tx.statusText
      : (tx.status === 'saving'
        ? (tx.statusText || 'Completing disk write...')
        : (isLive
          ? (isFinite(tx.etaSec) && tx.etaSec >= 1 ? (fmtTime(tx.etaSec) + ' left') : (tx.loadedBytes > 0 ? '< 1s left' : 'Starting...'))
          : tx.statusText)));
  const pctLabel = tx.status === 'done'
    ? '100%'
    : (tx.totalBytes > 0 ? (Math.min(99.9, pct).toFixed(1) + '%') : 'Streaming');
  return { pct, isLive, isPaused, speedText, sizeText, etaText, pctLabel };
}

function updateTxCardInPlace(cardEl, tx) {
  const m = computeTxMetrics(tx);
  const fill = cardEl.querySelector('.tx-progress-fill');
  if (fill) fill.style.width = m.pct.toFixed(1) + '%';
  const pctEl = cardEl.querySelector('.tx-pct-val');
  if (pctEl) pctEl.textContent = m.pctLabel;
  const sizeEl = cardEl.querySelector('.tx-size-val');
  if (sizeEl) sizeEl.textContent = m.sizeText;
  const now = performance.now();
  if (!tx.lastTextRenderTs || (now - tx.lastTextRenderTs) >= 500 || tx.status === 'saving' || tx.status === 'done') {
    tx.lastTextRenderTs = now;
    const speedEl = cardEl.querySelector('.tx-speed-val');
    if (speedEl) speedEl.textContent = m.speedText;
    const etaEl = cardEl.querySelector('.tx-eta-val');
    if (etaEl) etaEl.textContent = m.etaText;
  }
}

function syncTransferSpeedUi() {
  const cap = Math.max(0, Math.min(500, Math.round(state.bandwidthCapMbps || 0)));
  const pill = el('txBandwidthPill');
  if (pill) {
    pill.textContent = cap > 0 ? (cap + ' MB/s') : 'Unlimited';
    pill.classList.toggle('limited', cap > 0);
  }
  const slider = el('txBandwidthSlider');
  if (slider) {
    slider.value = String(Math.min(200, cap));
  }
  document.querySelectorAll('.tx-preset-btn').forEach(btn => {
    const preset = Number(btn.getAttribute('data-cap'));
    btn.classList.toggle('active', preset === cap);
  });
  const banner = el('txHotspotHttpBanner');
  const badge = el('txHotspotBadge');
  const title = el('txHotspotTitle');
  const body = el('txHotspotBody');
  if (banner && badge && title && body) {
    banner.classList.remove('hotspot', 'zerocopy');
    if (state.zeroCopyActive || !state.isEncrypted) {
      banner.classList.add('zerocopy');
      badge.textContent = 'Wire-Speed Zero-Copy Active';
      title.textContent = 'Plain HTTP Sendfile Mode';
      body.textContent = 'Files transfer directly from kernel page cache via FileChannel.transferTo. Switch back to HTTPS on the host phone when leaving your trusted hotspot.';
    } else if (state.hotspotMode) {
      banner.classList.add('hotspot');
      badge.textContent = 'Hotspot Detected';
      title.textContent = 'Trusted Hotspot Wire-Speed (HTTP)';
      body.textContent = 'On an isolated 1-on-1 phone hotspot, tap HTTP on the host phone\'s Home card for zero-copy sendfile speed on 20 GB+ files. Browsers cannot disable HTTPS remotely.';
    } else {
      badge.textContent = 'HTTPS Encrypted';
      title.textContent = 'Trusted Hotspot Wire-Speed (HTTP)';
      body.textContent = 'Keep HTTPS enabled on shared Wi-Fi. When using a private 1-on-1 phone hotspot for 20 GB+ files, confirm plain HTTP on the host phone\'s Home screen for zero-copy speed.';
    }
  }
}

async function applyBandwidthCapFromWeb(nextCapMbps) {
  const clamped = Math.max(0, Math.min(500, Math.round(nextCapMbps)));
  const prev = state.bandwidthCapMbps;
  state.bandwidthCapMbps = clamped;
  syncTransferSpeedUi();
  try {
    const res = await fetch('/api/transfer-settings', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ bandwidthCapMbps: clamped }),
    });
    const data = await res.json().catch(() => ({}));
    if (!res.ok) {
      throw new Error(data.error || ('Failed to update speed limit (' + res.status + ')'));
    }
    state.bandwidthCapMbps = typeof data.bandwidthCapMbps === 'number' ? data.bandwidthCapMbps : clamped;
    if (typeof data.zeroCopyActive === 'boolean') state.zeroCopyActive = data.zeroCopyActive;
    syncTransferSpeedUi();
    toast(state.bandwidthCapMbps > 0 ? ('Transfer cap set to ' + state.bandwidthCapMbps + ' MB/s') : 'Transfer cap removed (Unlimited)');
  } catch (err) {
    state.bandwidthCapMbps = prev;
    syncTransferSpeedUi();
    toast((err && err.message) ? err.message : 'Unable to update transfer speed limit');
  }
}

if (el('txBandwidthSlider')) {
  el('txBandwidthSlider').addEventListener('input', e => {
    const v = Math.max(0, Math.min(200, Number(e.target.value) || 0));
    state.bandwidthCapMbps = v;
    const pill = el('txBandwidthPill');
    if (pill) {
      pill.textContent = v > 0 ? (v + ' MB/s') : 'Unlimited';
      pill.classList.toggle('limited', v > 0);
    }
    document.querySelectorAll('.tx-preset-btn').forEach(btn => {
      btn.classList.toggle('active', Number(btn.getAttribute('data-cap')) === v);
    });
  });
  el('txBandwidthSlider').addEventListener('change', e => {
    applyBandwidthCapFromWeb(Number(e.target.value) || 0);
  });
}

document.querySelectorAll('.tx-preset-btn').forEach(btn => {
  btn.addEventListener('click', () => {
    const cap = Number(btn.getAttribute('data-cap'));
    applyBandwidthCapFromWeb(isFinite(cap) ? cap : 0);
  });
});

if (el('activeTransfersList')) {
  el('activeTransfersList').addEventListener('click', e => {
    const pauseBtn = e.target.closest('.tx-pause-btn');
    if (pauseBtn) {
      e.preventDefault();
      e.stopPropagation();
      const id = pauseBtn.closest('[data-tx-id]')?.dataset.txId;
      const tx = state.transfers.find(t => t.id === id);
      if (tx && !tx._finished && !tx._canceled) {
        if (tx._paused) {
          tx._paused = false;
          tx.status = 'active';
          tx.statusText = '';
          wakeTxWaiters(tx);
        } else {
          tx._paused = true;
          tx.status = 'paused';
          tx.speedBps = 0;
          tx.statusText = 'Paused · ready to resume';
          wakeTxWaiters(tx);
        }
        renderTransfersPage(true);
      }
      return;
    }
    const cancelBtn = e.target.closest('.tx-cancel-btn');
    if (cancelBtn) {
      e.preventDefault();
      e.stopPropagation();
      const id = cancelBtn.closest('[data-tx-id]')?.dataset.txId;
      const tx = state.transfers.find(t => t.id === id);
      if (tx && !tx._finished) {
        tx._canceled = true;
        tx._paused = false;
        wakeTxWaiters(tx);
        try { if (tx.ctrl) tx.ctrl.abort(); } catch (_) {}
        finishTransferJob(tx, 'canceled', 'Canceled', tx.loadedBytes);
      }
      return;
    }
    const dismissBtn = e.target.closest('.tx-dismiss-btn');
    if (dismissBtn) {
      e.preventDefault();
      e.stopPropagation();
      const id = dismissBtn.closest('[data-tx-id]')?.dataset.txId;
      state.transfers = state.transfers.filter(t => t.id !== id);
      renderTransfersPage(true);
    }
  });
}

if (el('transferHistoryList')) {
  el('transferHistoryList').addEventListener('click', e => {
    const againBtn = e.target.closest('.tx-again-btn');
    if (againBtn) {
      e.preventDefault();
      e.stopPropagation();
      const idx = Number(againBtn.closest('[data-hist-idx]')?.dataset.histIdx);
      const h = state.history[idx];
      if (!h) return;
      requestDownloadConfirm({
        name: h.name,
        path: h.path,
        size: h.size,
        isDirectory: !!h.isDirectory,
        mimeType: h.mimeType || 'application/octet-stream'
      }, h.fallbackUrl);
      return;
    }
    const delBtn = e.target.closest('.tx-hist-del');
    if (delBtn) {
      e.preventDefault();
      e.stopPropagation();
      const idx = Number(delBtn.closest('[data-hist-idx]')?.dataset.histIdx);
      if (idx >= 0 && idx < state.history.length) {
        state.history.splice(idx, 1);
        saveTransferHistory();
        renderTransfersPage(true);
      }
    }
  });
}

function renderTransfersPage(forceRebuild = false) {
  const activeJobs = state.transfers.filter(t => t.status === 'active' || t.status === 'saving' || t.status === 'paused');
  const badge = el('transfersBadge');
  if (badge) {
    badge.textContent = String(activeJobs.length);
    badge.classList.toggle('hidden', activeJobs.length === 0);
  }

  let totalBps = 0;
  for (let i = 0; i < activeJobs.length; i++) totalBps += (activeJobs[i].speedBps || 0);
  const totalMbps = state.speedTestRunning ? state.speedTestLiveMbps : (totalBps / (1024 * 1024));

  if (el('txLiveSpeed')) el('txLiveSpeed').textContent = totalMbps.toFixed(1) + ' MB/s';
  if (el('txLiveDot')) el('txLiveDot').classList.toggle('active', activeJobs.length > 0 || state.speedTestRunning);
  if (el('txActiveCount')) el('txActiveCount').textContent = activeJobs.length ? (activeJobs.length + ' running') : (state.speedTestRunning ? 'Testing' : 'Idle');
  if (el('txSessionBytes')) el('txSessionBytes').textContent = fmtBytes(state.sessionMovedBytes);
  if (el('txQueueCountPill')) el('txQueueCountPill').textContent = String(state.transfers.length);
  if (el('txHistoryCountPill')) el('txHistoryCountPill').textContent = String(state.history.length);

  if (state.activeTab !== 'transfers') return;

  const activeBox = el('activeTransfersList');
  const queueSig = state.transfers.map(t => t.id + '|' + t.status + '|' + (t._paused ? 'p' : 'r') + '|' + (t._retrying ? 'y' : 'n') + '|' + (t.statusText || '') + '|' + (t.fallbackUrl ? '1' : '0') + '|' + t.modeLabel).join(';;');

  if (forceRebuild || queueSig !== state.lastQueueSig) {
    state.lastQueueSig = queueSig;
    if (!state.transfers.length) {
      activeBox.innerHTML = '<div class="tx-empty-card">No active transfers. Open any file in <strong>Files</strong> and click <strong>Download</strong> to choose a save location and launch max-speed transfer.</div>';
    } else {
      activeBox.innerHTML = state.transfers.map(tx => {
        const m = computeTxMetrics(tx);
        const fillCls = tx.status === 'done' ? 'tx-progress-fill done' : ((tx.status === 'error' || tx.status === 'canceled') ? 'tx-progress-fill err' : 'tx-progress-fill');
        const tagCls = tx.status === 'done' ? 'tx-tag ok' : ((tx.status === 'error' || tx.status === 'canceled') ? 'tx-tag err' : 'tx-tag turbo');
        const pauseLabel = tx._paused ? 'Resume' : 'Pause';
        const showPause = (tx.status === 'active' || tx.status === 'paused');
        return '<div class="tx-card" data-tx-id="' + escHtml(tx.id) + '">' +
          '<div class="tx-card-top">' +
            '<div class="tx-dir-icon ' + (tx.direction === 'upload' ? 'up' : 'dl') + '">' + (tx.direction === 'upload' ? SVG_ARROW_UP : SVG_ARROW_DL) + '</div>' +
            '<div class="tx-card-info">' +
              '<div class="tx-card-name" title="' + escHtml(tx.name) + '">' + escHtml(tx.name) + '</div>' +
              '<div class="tx-card-sub">' + (tx.direction === 'upload' ? 'Upload &rarr; ' : 'Save &rarr; ') + escHtml(tx.destLabel) + '</div>' +
            '</div>' +
            '<div class="tx-card-actions">' +
              '<span class="' + tagCls + '">' + escHtml(tx.modeLabel) + '</span>' +
              (showPause
                ? '<button class="btn btn-soft tx-pause-btn" type="button" style="height:28px;padding:0 9px;font-size:11.5px;">' + pauseLabel + '</button>'
                : '') +
              (m.isLive
                ? '<button class="btn btn-soft tx-cancel-btn" type="button" style="height:28px;padding:0 9px;font-size:11.5px;">Cancel</button>'
                : '<button class="btn btn-soft tx-dismiss-btn" type="button" style="height:28px;padding:0 9px;font-size:11.5px;">Remove</button>') +
            '</div>' +
          '</div>' +
          '<div class="tx-progress-track"><div class="' + fillCls + '" style="width:' + m.pct.toFixed(1) + '%;"></div></div>' +
          '<div class="tx-meta-row">' +
            '<span><span class="tx-speed-strong tx-pct-val">' + escHtml(m.pctLabel) + '</span> &middot; <span class="tx-size-val">' + escHtml(m.sizeText) + '</span></span>' +
            '<span><span class="tx-speed-strong tx-speed-val">' + escHtml(m.speedText) + '</span> &middot; <span class="tx-eta-val">' + escHtml(m.etaText) + '</span></span>' +
          '</div>' +
        '</div>';
      }).join('');
    }
  } else if (state.transfers.length) {
    state.transfers.forEach(tx => {
      const cardEl = activeBox.querySelector('[data-tx-id="' + tx.id + '"]');
      if (cardEl) updateTxCardInPlace(cardEl, tx);
    });
  }

  const histBox = el('transferHistoryList');
  const histSig = state.history.map(h => h.id + '|' + h.status + '|' + h.finishedAt).join(';;');
  if (forceRebuild || histSig !== state.lastHistorySig) {
    state.lastHistorySig = histSig;
    if (!state.history.length) {
      histBox.innerHTML = '<div class="tx-empty-card" style="border:none;">No previous transfers recorded yet.</div>';
    } else {
      histBox.innerHTML = state.history.map((h, idx) => {
        const badgeCls = h.status === 'done' ? 'tx-tag ok' : 'tx-tag err';
        const dirLabel = h.direction === 'upload' ? 'Uploaded' : 'Downloaded';
        const spd = h.avgMbps > 0 ? (' · ' + h.avgMbps.toFixed(1) + ' MB/s') : '';
        return '<div class="tx-hist-row" data-hist-idx="' + idx + '">' +
          '<div class="tx-dir-icon ' + (h.direction === 'upload' ? 'up' : 'dl') + '" style="width:34px;height:34px;">' + (h.direction === 'upload' ? SVG_ARROW_UP : SVG_ARROW_DL) + '</div>' +
          '<div class="tx-hist-main">' +
            '<div class="tx-hist-name" title="' + escHtml(h.name) + '">' + escHtml(h.name) + '</div>' +
            '<div class="tx-hist-meta">' + escHtml(dirLabel) + ' &middot; ' + escHtml(fmtBytes(h.size)) + escHtml(spd) + ' &middot; ' + escHtml(h.destLabel || '') + ' &middot; ' + escHtml(fmtTimestamp(h.finishedAt)) + '</div>' +
          '</div>' +
          '<div class="tx-hist-right">' +
            '<span class="' + badgeCls + '">' + escHtml(h.statusText || 'Completed') + '</span>' +
            (h.direction === 'download' && h.path
              ? '<button class="btn btn-soft tx-again-btn" type="button" style="height:28px;padding:0 9px;font-size:11.5px;">Download Again</button>'
              : '') +
            '<button class="btn-icon tx-hist-del" type="button" title="Remove from history" style="width:28px;height:28px;">&times;</button>' +
          '</div>' +
        '</div>';
      }).join('');
    }
  }
}

function updateDlConfirmUi() {
  const p = state.pendingDl;
  if (!p) return;
  const hasFilePicker = typeof window.showSaveFilePicker === 'function';
  const hasDirPicker = typeof window.showDirectoryPicker === 'function';

  const pickBtn = el('dlPickFolderBtn');
  const isLargeFile = !p.item.isDirectory && (p.item.size || 0) >= 128 * 1024 * 1024;
  if (p.pickedFileHandle) {
    el('dlLocDisplay').textContent = 'Selected file: ' + p.pickedFileHandle.name;
    el('dlLocNote').textContent = isLargeFile
      ? 'Streams in real time directly to this file. Use Direct Stream to skip Windows/Chromium temp-file commit pauses.'
      : 'Servy will stream chunks straight into this file on disk.';
    pickBtn.textContent = 'Change Location';
  } else if (!hasFilePicker && state.savedDirHandle && !p.item.isDirectory) {
    el('dlLocDisplay').textContent = 'Folder: ' + state.savedDirHandle.name;
    el('dlLocNote').textContent = 'Confirmed transfers stream straight into this folder on disk (zero RAM buffer).';
    pickBtn.textContent = 'Change Folder';
  } else if (hasFilePicker) {
    el('dlLocDisplay').textContent = 'Choose save path on Confirm';
    el('dlLocNote').textContent = isLargeFile
      ? 'Pick Location writes directly during download; Direct Stream avoids OS .crswap scan pauses at 100%.'
      : 'Click "Choose Location" now or click Confirm & Download to pick where to save.';
    pickBtn.textContent = 'Choose Location';
  } else if (hasDirPicker) {
    el('dlLocDisplay').textContent = 'Choose save folder on Confirm';
    el('dlLocNote').textContent = 'Click "Choose Folder" to pick a destination folder.';
    pickBtn.textContent = 'Choose Folder';
  } else {
    el('dlLocDisplay').textContent = 'Default Downloads Folder';
    el('dlLocNote').textContent = !window.isSecureContext
      ? 'Location picker requires HTTPS. Direct download runs cleanly without buffering.'
      : 'Custom location picker is disabled in this browser. Direct download saves cleanly to Downloads.';
    pickBtn.textContent = 'About Location';
  }
}

function closeDlConfirmModal() {
  el('dlConfirmModal').classList.add('hidden');
  state.pendingDl = null;
}

el('dlConfirmClose').onclick = closeDlConfirmModal;
el('dlConfirmCancel').onclick = closeDlConfirmModal;
el('dlConfirmModal').onclick = e => {
  if (e.target === el('dlConfirmModal')) closeDlConfirmModal();
};

el('dlPickFolderBtn').onclick = async () => {
  const p = state.pendingDl;
  if (!p) return;
  const chosenName = el('dlSaveNameInput').value.trim() || p.defaultName;
  if (typeof window.showSaveFilePicker === 'function') {
    try {
      p.pickedFileHandle = await window.showSaveFilePicker({ suggestedName: chosenName });
      state.savedDirHandle = null;
      updateDlConfirmUi();
    } catch (err) {
      if (err && err.name !== 'AbortError') {
        el('dlLocNote').textContent = 'Save location picker could not be opened: ' + err.message;
      }
    }
  } else if (typeof window.showDirectoryPicker === 'function') {
    try {
      const dirHandle = await window.showDirectoryPicker({ mode: 'readwrite' });
      state.savedDirHandle = dirHandle;
      p.pickedFileHandle = null;
      updateDlConfirmUi();
    } catch (err) {
      if (err && err.name !== 'AbortError') {
        el('dlLocNote').textContent = 'Folder access could not be opened: ' + err.message;
      }
    }
  } else {
    el('dlLocNote').textContent = !window.isSecureContext
      ? 'Browsers require HTTPS (or Chrome/Edge with File System Access enabled) to pick arbitrary OS folders. On HTTP or Brave default, files save directly to Downloads.'
      : 'Brave disables showSaveFilePicker by default (brave://flags/#file-system-access-api). Downloads automatically stream to your Downloads folder.';
  }
};

function hasDiskPickerSupport() {
  return (typeof window.showDirectoryPicker === 'function') || (typeof window.showSaveFilePicker === 'function');
}

function buildDirectDownloadUrl(item, chosenName, fallbackUrl) {
  const base = fallbackUrl || (item.isDirectory
    ? apiUrl('/zip?paths=' + encodeURIComponent(item.path))
    : apiUrl('/download?path=' + encodeURIComponent(item.path)));
  const wanted = (chosenName || '').trim();
  const baseDefault = item.isDirectory && !String(item.name || '').toLowerCase().endsWith('.zip')
    ? (item.name + '.zip')
    : item.name;
  if (wanted && wanted !== baseDefault) {
    return base + (base.indexOf('?') >= 0 ? '&' : '?') + 'name=' + encodeURIComponent(wanted);
  }
  return base;
}

function startDirectBrowserDownload(item, chosenName, fallbackUrl) {
  if (item && Array.isArray(item.customZipPaths) && item.customZipPaths.length) {
    submitPostZipDownload(item.customZipPaths, chosenName || item.name, state.activeDeviceId || 'phone');
    return;
  }
  const directUrl = buildDirectDownloadUrl(item, chosenName, fallbackUrl);
  triggerNativeDownload(directUrl, chosenName || item.name);
}

el('dlConfirmDirectBtn').onclick = () => {
  const p = state.pendingDl;
  if (!p) return;
  const item = p.item;
  const chosenName = el('dlSaveNameInput').value.trim() || p.defaultName;
  const fallbackUrl = p.fallbackUrl;
  closeDlConfirmModal();
  if (!el('mediaModal').classList.contains('hidden')) {
    el('modalClose').click();
  }
  startDirectBrowserDownload(item, chosenName, fallbackUrl);
};

el('dlConfirmStart').onclick = async () => {
  const p = state.pendingDl;
  if (!p) return;
  const item = p.item;
  const chosenName = el('dlSaveNameInput').value.trim() || p.defaultName;
  let fileHandle = p.pickedFileHandle || null;

  if (!fileHandle) {
    if (typeof window.showSaveFilePicker === 'function') {
      try {
        fileHandle = await window.showSaveFilePicker({ suggestedName: chosenName });
      } catch (err) {
        if (err && err.name === 'AbortError') return;
      }
    } else if (state.savedDirHandle && !item.isDirectory) {
      try {
        fileHandle = await state.savedDirHandle.getFileHandle(chosenName, { create: true });
      } catch (_) {
        state.savedDirHandle = null;
      }
    }
  }

  const fallbackUrl = p.fallbackUrl;
  closeDlConfirmModal();
  if (!el('mediaModal').classList.contains('hidden')) {
    el('modalClose').click();
  }

  if (!fileHandle) {
    startDirectBrowserDownload(item, chosenName, fallbackUrl);
    return;
  }

  switchMainTab('transfers');
  if (!item.isDirectory && item.size > 0) {
    runTurboFileDownload(item, chosenName, fileHandle, fallbackUrl);
  } else {
    runTurboZipDownload(item, chosenName, fileHandle, fallbackUrl);
  }
};

function requestDownloadConfirm(item, fallbackUrl, event) {
  if (event) event.preventDefault();
  if (!item) return;
  const defaultName = item.isDirectory && !String(item.name || '').toLowerCase().endsWith('.zip')
    ? (item.name + '.zip')
    : item.name;
  const resolvedFallback = fallbackUrl || (item.isDirectory
    ? apiUrl('/zip?paths=' + encodeURIComponent(item.path))
    : apiUrl('/download?path=' + encodeURIComponent(item.path)));

  // Browsers without File System Access (e.g. Brave default on Linux, Firefox, Safari, HTTP)
  // stream directly via the browser download manager so it asks path up front (at 0%) and
  // writes straight to disk without buffering gigabytes into RAM first.
  if (!hasDiskPickerSupport()) {
    startDirectBrowserDownload(item, defaultName, resolvedFallback);
    return;
  }

  state.pendingDl = {
    item: item,
    defaultName: defaultName,
    fallbackUrl: resolvedFallback,
    mode: 'turbo',
    pickedFileHandle: null,
  };
  el('dlConfirmName').textContent = item.name;
  el('dlConfirmMeta').textContent = (item.isDirectory ? (item.size > 0 ? ('ZIP Archive · ' + fmtBytes(item.size)) : 'Folder ZIP Archive') : fmtBytes(item.size)) + (state.isEncrypted ? ' · HTTPS' : ' · Direct HTTP');
  el('dlSaveNameInput').value = defaultName;
  updateDlConfirmUi();
  el('dlConfirmModal').classList.remove('hidden');
}

async function runTurboZipDownload(item, chosenName, fileHandle, fallbackUrl) {
  if (!fileHandle) {
    startDirectBrowserDownload(item, chosenName, fallbackUrl);
    return;
  }
  const hasCustomPaths = item && Array.isArray(item.customZipPaths) && item.customZipPaths.length > 0;
  const zipUrl = hasCustomPaths
    ? apiUrl('/zip')
    : (fallbackUrl || (item.isDirectory
      ? apiUrl('/zip?paths=' + encodeURIComponent(item.path))
      : apiUrl('/download?path=' + encodeURIComponent(item.path))));
  const destLabel = 'Disk: ' + chosenName;
  const ctrl = new AbortController();
  let writable = null;
  let writer = null;
  try {
    writable = await fileHandle.createWritable({ keepExistingData: false });
    writer = writable.getWriter();
  } catch (_) {
    if (writable) await writable.abort().catch(() => {});
    startDirectBrowserDownload(item, chosenName, fallbackUrl);
    return;
  }
  const tx = createTransferJob({
    name: chosenName || item.name,
    path: item.path,
    isDirectory: !!item.isDirectory,
    mimeType: item.mimeType || 'application/zip',
    fallbackUrl: zipUrl,
    direction: 'download',
    modeLabel: item.isDirectory ? 'ZIP Stream' : '4-Stream Turbo',
    destLabel: destLabel,
    totalBytes: item.size || 0,
    ctrl: ctrl,
  });
  const MAX_IN_FLIGHT_WRITES = 1;
  const WRITE_SLICE_BYTES = 4 * 1024 * 1024;
  try {
    const fetchOpts = hasCustomPaths
      ? {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ paths: item.customZipPaths, name: chosenName || item.name }),
          cache: 'no-store',
          signal: ctrl.signal,
        }
      : { cache: 'no-store', signal: ctrl.signal };
    const resp = await fetch(zipUrl, fetchOpts);
    if (resp.status === 401) {
      init();
      throw new Error('Authentication required');
    }
    if (!resp.ok || !resp.body) throw new Error('HTTP ' + resp.status);
    const reader = resp.body.getReader();
    while (!tx._canceled) {
      const step = await reader.read();
      if (step.done) break;
      const chunk = step.value;
      if (chunk && chunk.byteLength > 0) {
        for (let off = 0; off < chunk.byteLength && !tx._canceled; off += WRITE_SLICE_BYTES) {
          const slice = (off === 0 && chunk.byteLength <= WRITE_SLICE_BYTES)
            ? chunk
            : chunk.subarray(off, Math.min(chunk.byteLength, off + WRITE_SLICE_BYTES));
          await writer.ready;
          if (tx._canceled) break;
          await writer.write(slice);
          if (!tx._canceled) recordTransferSample(tx, slice.byteLength);
        }
      }
    }
    if (tx._canceled) {
      await writer.abort().catch(() => {});
      if (!tx._finished) finishTransferJob(tx, 'canceled', 'Canceled', tx.loadedBytes);
      return;
    }
    const closeNoticeTimer = setTimeout(() => {
      if (!tx._finished && !tx._canceled) {
        tx.status = 'saving';
        tx.statusText = 'Completing disk write...';
        tx.speedBps = 0;
        renderTransfersPage(true);
      }
    }, 400);
    try {
      await writer.close();
    } finally {
      clearTimeout(closeNoticeTimer);
    }
    finishTransferJob(tx, 'done', 'Completed', tx.loadedBytes);
  } catch (err) {
    await writer.abort().catch(() => {});
    if (tx._canceled) {
      if (tx.status === 'active' || tx.status === 'saving') {
        finishTransferJob(tx, 'canceled', 'Canceled', tx.loadedBytes);
      }
    } else {
      finishTransferJob(tx, 'error', 'Failed (' + (err && err.message ? err.message : 'Network error') + ')', tx.loadedBytes);
    }
  }
}

async function fetchRangeChunkBytes(dlUrl, start, end, signal, onProgress) {
  const attemptCtrl = new AbortController();
  let timedOut = false;
  let stallTimer = null;
  const resetStallTimer = (timeoutMs) => {
    if (stallTimer) clearTimeout(stallTimer);
    stallTimer = setTimeout(() => {
      timedOut = true;
      attemptCtrl.abort();
    }, timeoutMs);
  };
  const onParentAbort = () => attemptCtrl.abort();
  if (signal) {
    if (signal.aborted) {
      const abortErr = new Error('Aborted');
      abortErr.name = 'AbortError';
      throw abortErr;
    }
    signal.addEventListener('abort', onParentAbort, { once: true });
  }
  resetStallTimer(3500);
  try {
    const resp = await fetch(dlUrl, {
      headers: { Range: 'bytes=' + start + '-' + end },
      cache: 'no-store',
      signal: attemptCtrl.signal,
    });
    resetStallTimer(4000);
    if (resp.status === 401) {
      init();
      throw new Error('Authentication required');
    }
    if (!resp.ok) throw new Error('HTTP ' + resp.status);
    const expectedLen = end - start + 1;
    if (!resp.body || typeof resp.body.getReader !== 'function') {
      const ab = await resp.arrayBuffer();
      if (ab.byteLength < expectedLen) throw new Error('Truncated chunk');
      onProgress(ab.byteLength);
      return new Uint8Array(ab);
    }
    const reader = resp.body.getReader();
    const out = new Uint8Array(expectedLen);
    let filled = 0;
    while (true) {
      const step = await reader.read();
      if (step.done) break;
      const chunk = step.value;
      if (chunk && chunk.byteLength > 0) {
        resetStallTimer(4000);
        if (filled + chunk.byteLength <= out.length) {
          out.set(chunk, filled);
          filled += chunk.byteLength;
          onProgress(chunk.byteLength);
        } else {
          const take = out.length - filled;
          if (take > 0) {
            out.set(chunk.subarray(0, take), filled);
            filled += take;
            onProgress(take);
          }
          await reader.cancel().catch(() => {});
          break;
        }
      }
    }
    if (filled < expectedLen) {
      throw new Error('Truncated chunk (' + filled + '/' + expectedLen + ')');
    }
    return out;
  } catch (err) {
    if (timedOut && (!signal || !signal.aborted)) {
      throw new Error('Stream stalled, retrying');
    }
    throw err;
  } finally {
    if (stallTimer) clearTimeout(stallTimer);
    if (signal) signal.removeEventListener('abort', onParentAbort);
  }
}

const p2pViewerState = {
  peer: null,
  cooldownByDevice: new Map(),
};

function gatherIceWithTimeout(pc) {
  return new Promise(resolve => {
    if (pc.iceGatheringState === 'complete') { resolve(); return; }
    let done = false;
    let firstCandTimer = null;
    const hardTimer = setTimeout(finish, 1200);
    function finish() {
      if (done) return;
      done = true;
      clearTimeout(hardTimer);
      if (firstCandTimer) clearTimeout(firstCandTimer);
      pc.removeEventListener('icegatheringstatechange', onState);
      pc.removeEventListener('icecandidate', onCand);
      resolve();
    }
    function onState() {
      if (pc.iceGatheringState === 'complete') finish();
    }
    function onCand(ev) {
      if (!ev.candidate) {
        finish();
      } else if (!firstCandTimer) {
        firstCandTimer = setTimeout(finish, 500);
      }
    }
    pc.addEventListener('icegatheringstatechange', onState);
    pc.addEventListener('icecandidate', onCand);
  });
}

function closeViewerP2pPeer(peer) {
  if (!peer) return;
  if (p2pViewerState.peer === peer) p2pViewerState.peer = null;
  for (const [, rec] of peer.pending) {
    if (rec.timer) clearTimeout(rec.timer);
    rec.reject(new Error('P2P channel closed'));
  }
  peer.pending.clear();
  try { peer.dc.close(); } catch (_) {}
  try { peer.pc.close(); } catch (_) {}
}

async function acquireP2pDataChannel(deviceId) {
  if (!deviceId || deviceId === 'phone') return null;
  if (typeof RTCPeerConnection !== 'function' || !window.isSecureContext) return null;
  const existing = p2pViewerState.peer;
  if (existing && existing.deviceId === deviceId && existing.dc && existing.dc.readyState === 'open') {
    return existing;
  }
  const cooldownUntil = p2pViewerState.cooldownByDevice.get(deviceId) || 0;
  if (Date.now() < cooldownUntil) return null;
  if (existing) closeViewerP2pPeer(existing);

  let pc = null;
  let dc = null;
  try {
    pc = new RTCPeerConnection({ iceServers: [] });
    dc = pc.createDataChannel('servy-p2p', { ordered: true });
    dc.binaryType = 'arraybuffer';
    const peer = {
      deviceId: deviceId,
      pc: pc,
      dc: dc,
      nextReqId: 1,
      pending: new Map(),
    };
    dc.onmessage = ev => {
      if (!(ev.data instanceof ArrayBuffer) || ev.data.byteLength < 8) return;
      const dv = new DataView(ev.data);
      const reqId = dv.getInt32(0, false);
      const flags = dv.getInt32(4, false);
      const rec = peer.pending.get(reqId);
      if (!rec) return;
      if (flags === 2) {
        if (rec.timer) clearTimeout(rec.timer);
        peer.pending.delete(reqId);
        rec.reject(new Error('P2P read failed'));
        return;
      }
      if (ev.data.byteLength > 8) {
        const sub = new Uint8Array(ev.data, 8);
        if (rec.filled + sub.byteLength <= rec.out.byteLength) {
          rec.out.set(sub, rec.filled);
          rec.filled += sub.byteLength;
        }
        if (rec.resetTimer) rec.resetTimer();
      }
      if (flags === 1) {
        if (rec.timer) clearTimeout(rec.timer);
        peer.pending.delete(reqId);
        rec.resolve(rec.filled === rec.out.byteLength ? rec.out : rec.out.subarray(0, rec.filled));
      }
    };
    const openPromise = new Promise((resolve, reject) => {
      const t = setTimeout(() => reject(new Error('P2P open timeout')), 2000);
      dc.onopen = () => { clearTimeout(t); resolve(); };
      dc.onerror = () => { clearTimeout(t); reject(new Error('P2P datachannel error')); };
      dc.onclose = () => { clearTimeout(t); closeViewerP2pPeer(peer); };
      pc.onconnectionstatechange = () => {
        if (pc.connectionState === 'failed' || pc.connectionState === 'closed' || pc.connectionState === 'disconnected') {
          closeViewerP2pPeer(peer);
        }
      };
    });

    const offer = await pc.createOffer();
    await pc.setLocalDescription(offer);
    await gatherIceWithTimeout(pc);
    const localSdp = pc.localDescription && pc.localDescription.sdp ? pc.localDescription.sdp : '';
    if (!localSdp) throw new Error('Empty P2P offer');

    const sigCtrl = new AbortController();
    const sigTimer = setTimeout(() => sigCtrl.abort(), 3500);
    let sigRes;
    try {
      sigRes = await fetch('/api/devices/p2p-connect', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ deviceId: deviceId, sdp: localSdp }),
        signal: sigCtrl.signal,
      });
    } finally {
      clearTimeout(sigTimer);
    }
    if (!sigRes.ok) throw new Error('Signaling rejected');
    const sigData = await sigRes.json().catch(() => ({}));
    if (!sigData.sdp) throw new Error('Missing answer SDP');
    await pc.setRemoteDescription({ type: 'answer', sdp: sigData.sdp });
    await openPromise;
    p2pViewerState.peer = peer;
    return peer;
  } catch (_) {
    p2pViewerState.cooldownByDevice.set(deviceId, Date.now() + 60000);
    try { if (dc) dc.close(); } catch (_) {}
    try { if (pc) pc.close(); } catch (_) {}
    return null;
  }
}

function fetchP2pRangeBytes(peer, filePath, start, end, signal) {
  return new Promise((resolve, reject) => {
    if (!peer || !peer.dc || peer.dc.readyState !== 'open') {
      reject(new Error('P2P channel unavailable'));
      return;
    }
    if (signal && signal.aborted) {
      const ae = new Error('Aborted');
      ae.name = 'AbortError';
      reject(ae);
      return;
    }
    const expectedLen = Math.max(0, end - start + 1);
    const reqId = peer.nextReqId++;
    const rec = {
      out: new Uint8Array(expectedLen),
      filled: 0,
      resolve: data => { cleanup(); resolve(data); },
      reject: err => { cleanup(); reject(err); },
      timer: null,
      resetTimer: null,
    };
    function resetTimer() {
      if (rec.timer) clearTimeout(rec.timer);
      rec.timer = setTimeout(() => {
        peer.pending.delete(reqId);
        try { peer.dc.send(JSON.stringify({ op: 'cancel', ids: [reqId] })); } catch (_) {}
        rec.reject(new Error('P2P stream stalled'));
      }, 6000);
    }
    function onAbort() {
      peer.pending.delete(reqId);
      try { peer.dc.send(JSON.stringify({ op: 'cancel', ids: [reqId] })); } catch (_) {}
      const ae = new Error('Aborted');
      ae.name = 'AbortError';
      rec.reject(ae);
    }
    function cleanup() {
      if (rec.timer) clearTimeout(rec.timer);
      if (signal) signal.removeEventListener('abort', onAbort);
    }
    rec.resetTimer = resetTimer;
    if (signal) signal.addEventListener('abort', onAbort, { once: true });
    peer.pending.set(reqId, rec);
    resetTimer();
    try {
      peer.dc.send(JSON.stringify({ op: 'read', reqId: reqId, path: filePath, start: start, end: end }));
    } catch (err) {
      peer.pending.delete(reqId);
      rec.reject(err);
    }
  });
}

function getOptimalChunkSize(total) {
  if (total >= 2 * 1024 * 1024 * 1024) return 16 * 1024 * 1024;
  if (total >= 256 * 1024 * 1024) return 8 * 1024 * 1024;
  if (total >= 16 * 1024 * 1024) return 4 * 1024 * 1024;
  return 1024 * 1024;
}

async function runTurboFileDownload(item, chosenName, fileHandle, fallbackUrl) {
  if (!fileHandle) {
    startDirectBrowserDownload(item, chosenName, fallbackUrl);
    return;
  }
  const srcDeviceId = state.activeDeviceId || 'phone';
  const dlUrl = apiUrl('/download?path=' + encodeURIComponent(item.path));
  const resolvedFallback = fallbackUrl || dlUrl;
  const total = item.size;
  const chunkSize = getOptimalChunkSize(total);
  const parts = [];
  for (let off = 0; off < total; off += chunkSize) {
    parts.push({ start: off, end: Math.min(total - 1, off + chunkSize - 1) });
  }
  const streamCount = Math.min(4, Math.max(1, parts.length));
  const destLabel = 'Disk: ' + (state.savedDirHandle ? (state.savedDirHandle.name + '/' + chosenName) : chosenName);

  let writable = null;
  let writer = null;
  try {
    writable = await fileHandle.createWritable({ keepExistingData: false });
    writer = writable.getWriter();
  } catch (_) {
    if (writable) await writable.abort().catch(() => {});
    startDirectBrowserDownload(item, chosenName, fallbackUrl);
    return;
  }

  let p2pPeer = null;
  if (srcDeviceId !== 'phone' && total >= 512 * 1024) {
    p2pPeer = await acquireP2pDataChannel(srcDeviceId);
  }
  let p2pBytesServed = 0;
  let httpFallbackUsed = !p2pPeer;

  const ctrl = new AbortController();
  const tx = createTransferJob({
    name: chosenName || item.name,
    path: item.path,
    isDirectory: false,
    mimeType: item.mimeType || 'application/octet-stream',
    fallbackUrl: resolvedFallback,
    direction: 'download',
    modeLabel: p2pPeer ? 'P2P Direct · LAN' : (streamCount + '-Stream Turbo'),
    destLabel: destLabel,
    totalBytes: total,
    ctrl: ctrl,
  });

  let nextPart = 0;
  const readyChunks = new Map();
  let readyBytes = 0;
  let nextWriteIdx = 0;
  let flushPromise = null;
  let writeError = null;
  let diskCommittedBytes = 0;
  const windowWaiters = [];
  const MAX_COALESCE_BYTES = 8 * 1024 * 1024;
  const MAX_READY_BYTES = 128 * 1024 * 1024;
  const MAX_READY_PARTS = 24;
  const MAX_IN_FLIGHT_WRITES = 1;
  const WRITE_SLICE_BYTES = 4 * 1024 * 1024;

  function notifyWaiters() {
    while (windowWaiters.length) {
      const fn = windowWaiters.shift();
      fn();
    }
  }
  ctrl.signal.addEventListener('abort', notifyWaiters, { once: true });
  function waitWindowOpen(idx) {
    if (idx <= nextWriteIdx + 2 || tx._canceled || writeError) return Promise.resolve();
    if (readyBytes < MAX_READY_BYTES && (idx - nextWriteIdx) < MAX_READY_PARTS) return Promise.resolve();
    return new Promise(resolve => windowWaiters.push(resolve));
  }
  async function drainSequentialWrites() {
    while (!tx._canceled && !writeError) {
      const first = readyChunks.get(nextWriteIdx);
      if (!first) break;
      readyChunks.delete(nextWriteIdx);
      readyBytes = Math.max(0, readyBytes - first.byteLength);
      nextWriteIdx++;

      let payload;
      if (first.byteLength >= 2 * 1024 * 1024) {
        payload = first;
      } else {
        const batch = [first];
        let batchBytes = first.byteLength;
        while (batchBytes < MAX_COALESCE_BYTES && readyChunks.has(nextWriteIdx)) {
          const nxt = readyChunks.get(nextWriteIdx);
          readyChunks.delete(nextWriteIdx);
          readyBytes = Math.max(0, readyBytes - nxt.byteLength);
          nextWriteIdx++;
          batch.push(nxt);
          batchBytes += nxt.byteLength;
        }
        if (batch.length === 1) {
          payload = batch[0];
        } else {
          payload = new Uint8Array(batchBytes);
          let offset = 0;
          for (let i = 0; i < batch.length; i++) {
            payload.set(batch[i], offset);
            offset += batch[i].byteLength;
          }
        }
      }
      notifyWaiters();

      for (let off = 0; off < payload.byteLength && !tx._canceled && !writeError; off += WRITE_SLICE_BYTES) {
        const slice = (off === 0 && payload.byteLength <= WRITE_SLICE_BYTES)
          ? payload
          : payload.subarray(off, Math.min(payload.byteLength, off + WRITE_SLICE_BYTES));
        await writer.ready;
        if (tx._canceled || writeError) break;
        await writer.write(slice);
        const writeLen = slice.byteLength;
        if (!tx._canceled && !writeError) {
          diskCommittedBytes += writeLen;
          const nextShown = total > 1 ? Math.min(diskCommittedBytes, total - 1) : diskCommittedBytes;
          const delta = nextShown - tx.loadedBytes;
          if (delta > 0) recordTransferSample(tx, delta);
        }
      }
    }
  }
  function kickWriter() {
    if (!flushPromise) {
      flushPromise = drainSequentialWrites().catch(err => {
        if (!writeError) {
          writeError = err;
          ctrl.abort();
        }
      }).finally(() => {
        flushPromise = null;
        notifyWaiters();
        if (!tx._canceled && !writeError && readyChunks.has(nextWriteIdx)) {
          kickWriter();
        }
      });
    }
    return flushPromise;
  }

  try {
    const retryBackoffMs = [250, 750, 1500, 3000, 5000, 8000];
    const maxAttempts = retryBackoffMs.length + 1;
    const workers = Array.from({ length: streamCount }, async () => {
      while (!tx._canceled && !writeError) {
        await waitWhilePaused(tx);
        if (tx._canceled || writeError) break;
        const idx = nextPart++;
        if (idx >= parts.length) break;
        await waitWindowOpen(idx);
        if (tx._canceled || writeError) break;
        const part = parts[idx];
        let bytes = null;
        let lastErr = null;
        for (let attempt = 0; attempt < maxAttempts && !tx._canceled && !writeError; attempt++) {
          await waitWhilePaused(tx);
          if (tx._canceled || writeError) break;
          try {
            if (p2pPeer && p2pPeer.dc && p2pPeer.dc.readyState === 'open') {
              try {
                bytes = await fetchP2pRangeBytes(p2pPeer, item.path, part.start, part.end, ctrl.signal);
                p2pBytesServed += bytes.byteLength;
                lastErr = null;
                break;
              } catch (p2pErr) {
                if (tx._canceled || writeError || (p2pErr && p2pErr.name === 'AbortError')) throw p2pErr;
                closeViewerP2pPeer(p2pPeer);
                p2pPeer = null;
                httpFallbackUsed = true;
                tx.modeLabel = streamCount + '-Stream Hub';
                renderTransfersPage(true);
              }
            }
            httpFallbackUsed = true;
            bytes = await fetchRangeChunkBytes(dlUrl, part.start, part.end, ctrl.signal, () => {});
            lastErr = null;
            if (tx._retrying || tx.statusText) {
              tx._retrying = false;
              if (!tx._paused) tx.statusText = '';
              renderTransfersPage(true);
            }
            break;
          } catch (err) {
            lastErr = err;
            if (tx._canceled || writeError || (err && err.name === 'AbortError')) throw err;
            if (err && err.message === 'Authentication required') throw err;
            if (attempt < retryBackoffMs.length) {
              await waitForOnlineOrDelay(tx, retryBackoffMs[attempt] || 8000, 'Retrying (' + (attempt + 1) + '/' + retryBackoffMs.length + ')…');
            }
          }
        }
        if (lastErr) throw lastErr;
        if (tx._canceled || writeError) break;

        readyChunks.set(idx, bytes);
        readyBytes += bytes.byteLength;
        bytes = null;
        kickWriter();
      }
    });

    await Promise.all(workers);
    if (flushPromise) await flushPromise;
    await kickWriter();
    if (writeError) throw writeError;

    if (tx._canceled) {
      readyChunks.clear();
      readyBytes = 0;
      notifyWaiters();
      await writer.abort().catch(() => {});
      if (!tx._finished) finishTransferJob(tx, 'canceled', 'Canceled', tx.loadedBytes);
      return;
    }

    const closeNoticeTimer = setTimeout(() => {
      if (!tx._finished && !tx._canceled) {
        tx.status = 'saving';
        tx.statusText = 'Completing disk write...';
        tx.speedBps = 0;
        renderTransfersPage(true);
      }
    }, 400);
    try {
      await writer.close();
    } finally {
      clearTimeout(closeNoticeTimer);
    }
    if (p2pBytesServed > 0 && srcDeviceId !== 'phone') {
      fetch('/api/devices/p2p-report', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          deviceId: srcDeviceId,
          fileName: chosenName || item.name,
          bytes: httpFallbackUsed ? p2pBytesServed : total,
        }),
      }).catch(() => {});
    }
    finishTransferJob(tx, 'done', 'Completed', total);
  } catch (err) {
    readyChunks.clear();
    readyBytes = 0;
    notifyWaiters();
    await writer.abort().catch(() => {});
    if (tx._canceled) {
      if (tx.status === 'active' || tx.status === 'saving') {
        finishTransferJob(tx, 'canceled', 'Canceled', tx.loadedBytes);
      }
    } else {
      finishTransferJob(tx, 'error', 'Failed (' + (err && err.message ? err.message : 'Network error') + ')', tx.loadedBytes);
    }
  }
}

const PREVIEW_ARCHIVE_EXTS = new Set([
  'ppt', 'pptx', 'odp',
  'doc', 'docx', 'odt', 'rtf',
  'xls', 'xlsx', 'ods', 'csv', 'tsv',
  'epub', 'cbz', 'zip', 'apk', 'jar',
]);
const RENDER_IMAGE_EXTS = new Set(['heic', 'heif', 'tif', 'tiff', 'bmp']);
const TEXT_VIEW_EXTS = new Set([
  'txt', 'md', 'markdown', 'log', 'json', 'xml', 'yaml', 'yml',
  'ini', 'cfg', 'conf', 'properties', 'csv', 'tsv',
  'html', 'htm', 'css', 'js', 'mjs', 'ts', 'tsx', 'jsx',
  'kt', 'kts', 'java', 'py', 'c', 'cc', 'cpp', 'h', 'hpp',
  'rs', 'go', 'sh', 'bash', 'sql', 'srt', 'vtt', 'ass', 'ssa', 'sub',
]);
const TRANSCODE_AUDIO_EXTS = new Set([
  'ac3', 'eac3', 'dts', 'wma', 'amr', 'awb', 'mp2', 'mka', 'aiff', 'aif', 'ra', 'mlp', 'thd',
]);

function fileExt(name) {
  const dot = String(name || '').lastIndexOf('.');
  return dot >= 0 ? name.slice(dot + 1).toLowerCase() : '';
}

function findNextVideoIndex(fromIdx) {
  const list = state.previewList || [];
  for (let i = Math.max(0, fromIdx + 1); i < list.length; i++) {
    const it = list[i];
    if (it && !it.isDirectory && it.mediaKind === 'VIDEO') return i;
  }
  return -1;
}

function openItem(item) {
  if (item.isDirectory) { loadDir(item.path); return; }
  const visible = filteredEntries();
  state.previewList = visible.filter(e => !e.isDirectory);
  state.previewIdx = state.previewList.findIndex(e => e.path === item.path);
  if (state.previewIdx < 0) {
    state.previewList = [item];
    state.previewIdx = 0;
  }
  showPreviewAt(state.previewIdx);
}

function openVideoFromContinueWatching(entry) {
  if (!entry || !entry.path) return;
  const devId = entry.deviceId || state.activeDeviceId || 'phone';
  const synth = {
    name: entry.fileName || entry.path.split('/').pop() || 'Video',
    path: entry.path,
    size: Number(entry.size || 0),
    isDirectory: false,
    mediaKind: 'VIDEO',
    mimeType: 'video/*',
  };
  const visibleVideos = filteredEntries().filter(e => !e.isDirectory && e.mediaKind === 'VIDEO');
  const existingIdx = visibleVideos.findIndex(e => e.path === entry.path);
  if (existingIdx >= 0) {
    state.previewList = visibleVideos;
    state.previewIdx = existingIdx;
    showPreviewAt(existingIdx);
    return;
  }
  state.previewList = [synth];
  state.previewIdx = 0;
  showPreviewAt(0);
  const slashIdx = entry.path.lastIndexOf('/');
  const parentDir = slashIdx > 0 ? entry.path.slice(0, slashIdx) : '/';
  const playingPath = entry.path;
  fetch(apiUrl('/files?path=' + encodeURIComponent(parentDir) + '&kind=VIDEO&limit=500', devId))
    .then(r => r.ok ? r.json() : null)
    .then(data => {
      if (!data || !Array.isArray(data.entries)) return;
      if (vlc.itemPath !== playingPath) return;
      const siblings = data.entries.filter(e => !e.isDirectory && e.mediaKind === 'VIDEO');
      const foundIdx = siblings.findIndex(e => e.path === playingPath);
      if (foundIdx >= 0) {
        state.previewList = siblings;
        state.previewIdx = foundIdx;
        if (el('modalPrev')) el('modalPrev').disabled = foundIdx === 0;
        if (el('modalNext')) el('modalNext').disabled = foundIdx === siblings.length - 1;
      }
    })
    .catch(() => {});
}

const vlc = {
  itemPath: '',
  itemSize: 0,
  itemName: '',
  itemDeviceId: 'phone',
  gen: 0,
  backend: 'direct', // 'direct' | 'mse' | 'hls' | 'pcm-legacy'
  playbackMode: 'DirectPlay',
  mode: 'native',
  activeTrack: null,
  selectedAudioOrdinal: -1,
  tracks: [],
  subtitles: [],
  chapters: [],
  activeSubId: 'off',
  cues: [],
  subSize: localStorage.getItem('servy_subsize') || 'md',
  subDelaySec: 0,
  audioDelayMs: 0,
  audioBaseSec: 0,
  videoBaseSec: 0,
  useCompatVideo: false,
  boost: 1,
  aspect: 'fit',
  zoom: 1,
  rotate: 0,
  brightness: 100,
  contrast: 100,
  speed: 1,
  autoNext: localStorage.getItem('servy_autonext') !== 'false',
  loop: false,
  wantPlay: true,
  userMuted: false,
  checkedNativeAudio: false,
  lastSeekRestartAt: 0,
  idleTimer: null,
  osdTimer: null,
  restartTimer: null,
  openMenu: null,
  ctx: null,
  gainNodes: new WeakMap(),
  planAbort: null,
  trackSwitchAbort: null,
  audioDelayTimer: null,
  trackSwitching: false,
  capsQuery: '',
  currentPlan: null,
  seekFn: null,
  onResize: null,
  pendingResumeSec: 0,
  lastProgressSentAt: 0,
  lastSavedPos: -1,
  nextUpDismissed: false,
  nextUpCancelled: false,
  activeNextIdx: -1,
  flushProgressFn: null,
};

const mse = {
  gen: 0,
  ms: null,
  sb: null,
  objectUrl: '',
  mimeCodec: '',
  segStarts: [],
  segEnds: [],
  segBaseUrl: '',
  durationSec: 0,
  loadedSegs: new Set(),
  inFlightSeq: -1,
  fetchingSeqs: new Map(),
  retryTimers: new Map(),
  readySegs: new Map(),
  maxConcurrent: 1,
  isRemote: false,
  fetchAbort: null,
  queue: [],
  appending: false,
  pumpTimer: 0,
  videoEl: null,
  itemPath: '',
  lastSeekTarget: -1,
  seekingAnchorLoaded: false,
  hasRenderedFirstSeg: false,
  stallSince: 0,
  lookaheadSec: 22,
};

const pcm = {
  ctx: null,
  gain: null,
  abort: null,
  gen: 0,
  activeSources: new Set(),
  queue: [],
  queuedFrames: 0,
  sampleRate: 48000,
  channels: 2,
  nextCtxTime: 0,
  audioClockMovieSec: 0,
  lastRafCtx: 0,
  rateFactor: 1.0,
  startedAudio: false,
  holdingVideo: false,
  rafId: 0,
  videoEl: null,
  lastWaitOsdAt: 0,
};

function probeClientPlaybackCaps() {
  const mseSupported = typeof window.MediaSource === 'function' &&
    typeof window.MediaSource.isTypeSupported === 'function';
  const tmpV = document.createElement('video');
  const nativeHlsSupported = !!(tmpV.canPlayType && (
    tmpV.canPlayType('application/vnd.apple.mpegurl') !== '' ||
    tmpV.canPlayType('application/x-mpegurl') !== ''
  ));
  const supportsAvc = mseSupported
    ? (MediaSource.isTypeSupported('video/mp4; codecs="avc1.640028,mp4a.40.2"') ||
       MediaSource.isTypeSupported('video/mp4; codecs="avc1.42E01E,mp4a.40.2"'))
    : (tmpV.canPlayType('video/mp4; codecs="avc1.640028"') !== '');
  const supportsHevc = mseSupported
    ? (MediaSource.isTypeSupported('video/mp4; codecs="hvc1.1.6.L120.90,mp4a.40.2"') ||
       MediaSource.isTypeSupported('video/mp4; codecs="hev1.1.6.L120.90,mp4a.40.2"') ||
       MediaSource.isTypeSupported('video/mp4; codecs="hvc1.1.6.L150.90,mp4a.40.2"') ||
       MediaSource.isTypeSupported('video/mp4; codecs="hev1.1.6.L150.90,mp4a.40.2"'))
    : (tmpV.canPlayType('video/mp4; codecs="hvc1.1.6.L120.90"') !== '');
  const supportsHevc10 = mseSupported
    ? (MediaSource.isTypeSupported('video/mp4; codecs="hvc1.2.4.L120.B0,mp4a.40.2"') ||
       MediaSource.isTypeSupported('video/mp4; codecs="hev1.2.4.L120.B0,mp4a.40.2"') ||
       MediaSource.isTypeSupported('video/mp4; codecs="hvc1.2.4.L150.B0,mp4a.40.2"') ||
       MediaSource.isTypeSupported('video/mp4; codecs="hev1.2.4.L150.B0,mp4a.40.2"'))
    : false;
  const supportsVp9 = mseSupported
    ? MediaSource.isTypeSupported('video/mp4; codecs="vp09.00.41.08,mp4a.40.2"')
    : (tmpV.canPlayType('video/webm; codecs="vp9"') !== '');
  const supportsAv1 = mseSupported
    ? MediaSource.isTypeSupported('video/mp4; codecs="av01.0.08M.08,mp4a.40.2"')
    : false;
  return {
    mseSupported,
    nativeHlsSupported,
    supportsAvc,
    supportsHevc,
    supportsHevc10,
    supportsVp9,
    supportsAv1,
    query:
      'mse=' + (mseSupported ? 1 : 0) +
      '&hls=' + (nativeHlsSupported ? 1 : 0) +
      '&avc=' + (supportsAvc ? 1 : 0) +
      '&hevc=' + (supportsHevc ? 1 : 0) +
      '&hevc10=' + (supportsHevc10 ? 1 : 0) +
      '&vp9=' + (supportsVp9 ? 1 : 0) +
      '&av1=' + (supportsAv1 ? 1 : 0),
  };
}

function stopMseEngine() {
  mse.gen++;
  if (mse.pumpTimer) {
    clearInterval(mse.pumpTimer);
    mse.pumpTimer = 0;
  }
  if (mse.fetchAbort) {
    try { mse.fetchAbort.abort(); } catch (_) {}
    mse.fetchAbort = null;
  }
  for (const ctrl of mse.fetchingSeqs.values()) {
    try { ctrl.abort(); } catch (_) {}
  }
  mse.fetchingSeqs.clear();
  for (const tid of mse.retryTimers.values()) {
    clearTimeout(tid);
  }
  mse.retryTimers.clear();
  mse.readySegs.clear();
  mse.inFlightSeq = -1;
  mse.maxConcurrent = 1;
  mse.isRemote = false;
  mse.queue = [];
  mse.appending = false;
  mse.loadedSegs.clear();
  mse.segStarts = [];
  mse.segEnds = [];
  mse.segBaseUrl = '';
  mse.lastSeekTarget = -1;
  mse.seekingAnchorLoaded = false;
  mse.hasRenderedFirstSeg = false;
  mse.stallSince = 0;
  if (mse.sb && mse.ms && mse.ms.readyState === 'open') {
    try { if (mse.sb.updating) mse.sb.abort(); } catch (_) {}
    try { mse.ms.removeSourceBuffer(mse.sb); } catch (_) {}
  }
  mse.sb = null;
  if (mse.ms && mse.ms.readyState === 'open') {
    try { mse.ms.endOfStream(); } catch (_) {}
  }
  mse.ms = null;
  if (mse.objectUrl) {
    try { URL.revokeObjectURL(mse.objectUrl); } catch (_) {}
    mse.objectUrl = '';
  }
  mse.videoEl = null;
  mse.itemPath = '';
}

function supportsWebAudioPcm() {
  return !!(window.AudioContext || window.webkitAudioContext) &&
    typeof window.ReadableStream === 'function' &&
    typeof window.AbortController === 'function';
}

function ensurePcmContext() {
  const AudioCtx = window.AudioContext || window.webkitAudioContext;
  if (!AudioCtx) return null;
  if (!pcm.ctx) {
    pcm.ctx = new AudioCtx({ latencyHint: 'interactive' });
  }
  if (!pcm.gain) {
    pcm.gain = pcm.ctx.createGain();
    pcm.gain.connect(pcm.ctx.destination);
  }
  syncPcmGain();
  return pcm.ctx;
}

function syncPcmGain() {
  if (!pcm.gain || !pcm.videoEl) return;
  const vol = (vlc.userMuted || pcm.videoEl.volume === 0) ? 0 : (pcm.videoEl.volume != null ? pcm.videoEl.volume : 1);
  pcm.gain.gain.value = vol * (vlc.boost || 1);
}

function clearPcmNodesAndQueue(keepContextAlive) {
  if (pcm.abort) {
    try { pcm.abort.abort(); } catch (_) {}
    pcm.abort = null;
  }
  pcm.activeSources.forEach(s => {
    try { s.onended = null; s.stop(); s.disconnect(); } catch (_) {}
  });
  pcm.activeSources.clear();
  pcm.queue = [];
  pcm.queuedFrames = 0;
  pcm.nextCtxTime = 0;
  pcm.rateFactor = 1.0;
  pcm.startedAudio = false;
  pcm.holdingVideo = false;
  if (!keepContextAlive && pcm.rafId) {
    cancelAnimationFrame(pcm.rafId);
    pcm.rafId = 0;
  }
}

function stopCompanionAudio() {
  pcm.gen++;
  clearPcmNodesAndQueue(false);
  const ca = el('videoAudioEl');
  if (ca) {
    ca.oncanplay = null;
    ca.pause();
    ca.removeAttribute('src');
    ca.load();
  }
}

function resetVideoPlayer() {
  if (vlc.itemPath && typeof vlc.flushProgressFn === 'function') {
    try { vlc.flushProgressFn(true, false, true); } catch (_) {}
  }
  vlc.gen++;
  if (vlc.planAbort) {
    try { vlc.planAbort.abort(); } catch (_) {}
    vlc.planAbort = null;
  }
  if (vlc.trackSwitchAbort) {
    try { vlc.trackSwitchAbort.abort(); } catch (_) {}
    vlc.trackSwitchAbort = null;
  }
  if (vlc.standbyCleanup) {
    try { vlc.standbyCleanup(); } catch (_) {}
    vlc.standbyCleanup = null;
  }
  clearTimeout(vlc.audioDelayTimer);
  vlc.audioDelayTimer = null;
  clearTimeout(vlc.restartTimer);
  vlc.restartTimer = null;
  vlc.trackSwitching = false;
  if (vlc.onResize) {
    window.removeEventListener('resize', vlc.onResize);
    vlc.onResize = null;
  }
  stopMseEngine();
  stopCompanionAudio();
  clearTimeout(vlc.idleTimer);
  clearTimeout(vlc.osdTimer);
  vlc.itemPath = '';
  vlc.itemSize = 0;
  vlc.itemName = '';
  vlc.itemDeviceId = 'phone';
  vlc.backend = 'direct';
  vlc.playbackMode = 'DirectPlay';
  vlc.mode = 'native';
  vlc.activeTrack = null;
  vlc.selectedAudioOrdinal = -1;
  vlc.tracks = [];
  vlc.subtitles = [];
  vlc.chapters = [];
  vlc.activeSubId = 'off';
  vlc.cues = [];
  vlc.subSize = localStorage.getItem('servy_subsize') || 'md';
  vlc.subDelaySec = 0;
  vlc.audioDelayMs = 0;
  vlc.audioBaseSec = 0;
  vlc.videoBaseSec = 0;
  vlc.useCompatVideo = false;
  vlc.boost = 1;
  vlc.aspect = 'fit';
  vlc.zoom = 1;
  vlc.rotate = 0;
  vlc.brightness = 100;
  vlc.contrast = 100;
  vlc.speed = 1;
  vlc.autoNext = localStorage.getItem('servy_autonext') !== 'false';
  vlc.wantPlay = true;
  vlc.userMuted = false;
  vlc.checkedNativeAudio = false;
  vlc.openMenu = null;
  vlc.currentPlan = null;
  vlc.seekFn = null;
  vlc.pendingResumeSec = 0;
  vlc.lastProgressSentAt = 0;
  vlc.lastSavedPos = -1;
  vlc.nextUpDismissed = false;
  vlc.nextUpCancelled = false;
  vlc.activeNextIdx = -1;
  vlc.flushProgressFn = null;
  pcm.videoEl = null;
}

function applyAudioGain(mediaEl, gainVal) {
  if (!mediaEl) return;
  if (gainVal <= 1 && !vlc.gainNodes.has(mediaEl)) return;
  try {
    const AudioCtx = window.AudioContext || window.webkitAudioContext;
    if (!AudioCtx) return;
    if (!vlc.ctx) vlc.ctx = new AudioCtx();
    if (vlc.ctx.state === 'suspended') vlc.ctx.resume();
    let gainNode = vlc.gainNodes.get(mediaEl);
    if (!gainNode) {
      const src = vlc.ctx.createMediaElementSource(mediaEl);
      gainNode = vlc.ctx.createGain();
      src.connect(gainNode);
      gainNode.connect(vlc.ctx.destination);
      vlc.gainNodes.set(mediaEl, gainNode);
    }
    gainNode.gain.value = gainVal;
  } catch (_) {}
}

function parseVttTime(str) {
  const m = str.trim().match(/(?:(\d+):)?(\d{2}):(\d{2})[.,](\d{3})/);
  if (!m) return 0;
  const h = Number(m[1] || 0);
  const min = Number(m[2]);
  const s = Number(m[3]);
  const ms = Number(m[4]);
  return h * 3600 + min * 60 + s + ms / 1000;
}

function parseWebVtt(vttText) {
  const lines = String(vttText).replace(/\r\n/g, '\n').replace(/\r/g, '\n').split('\n');
  const cues = [];
  let i = 0;
  while (i < lines.length) {
    const line = lines[i].trim();
    if (line.includes('-->')) {
      const parts = line.split('-->');
      const start = parseVttTime(parts[0]);
      const end = parseVttTime(parts[1].split(/\s+/)[0]);
      i++;
      const textLines = [];
      while (i < lines.length && lines[i].trim() !== '') {
        textLines.push(lines[i].replace(/<[^>]+>/g, ''));
        i++;
      }
      if (textLines.length) cues.push({ start, end, text: textLines.join('\n') });
    } else {
      i++;
    }
  }
  return cues;
}

function showOsd(msg) {
  const osd = el('vlcOsd');
  if (!osd) return;
  osd.textContent = msg;
  osd.classList.remove('hidden');
  clearTimeout(vlc.osdTimer);
  vlc.osdTimer = setTimeout(() => osd.classList.add('hidden'), 1400);
}

function concatBytes(a, b) {
  if (!a.length) return b;
  if (!b.length) return a;
  const out = new Uint8Array(a.length + b.length);
  out.set(a, 0);
  out.set(b, a.length);
  return out;
}

function findWavDataStart(buf) {
  const limit = Math.min(buf.length - 8, 256);
  for (let i = 12; i <= limit; i++) {
    if (buf[i] === 100 && buf[i + 1] === 97 && buf[i + 2] === 116 && buf[i + 3] === 97) {
      return i + 8;
    }
  }
  return 44;
}

function scheduleQueuedPcm() {
  if (!pcm.ctx || !pcm.gain || !pcm.startedAudio || pcm.holdingVideo) return;
  if (!vlc.wantPlay || (pcm.videoEl && pcm.videoEl.paused)) return;
  if (pcm.ctx.state !== 'running') return;

  const rate = (vlc.speed || 1) * pcm.rateFactor;
  while (pcm.queue.length > 0 && (pcm.nextCtxTime - pcm.ctx.currentTime) < 0.18) {
    const chunk = pcm.queue.shift();
    pcm.queuedFrames -= chunk.frames;

    const audioBuf = pcm.ctx.createBuffer(2, chunk.frames, pcm.sampleRate);
    audioBuf.copyToChannel(chunk.left, 0);
    audioBuf.copyToChannel(chunk.right, 1);

    const src = pcm.ctx.createBufferSource();
    src.buffer = audioBuf;
    src.playbackRate.value = rate;
    src.connect(pcm.gain);

    const now = pcm.ctx.currentTime;
    const startAt = Math.max(now + 0.004, pcm.nextCtxTime);
    pcm.activeSources.add(src);
    src.onended = () => {
      pcm.activeSources.delete(src);
    };
    src.start(startAt);
    pcm.nextCtxTime = startAt + (chunk.frames / pcm.sampleRate) / rate;
  }
}

function ensurePcmSyncLoop(itemPath) {
  if (pcm.rafId) return;
  const step = () => {
    pcm.rafId = 0;
    const v = pcm.videoEl;
    if (!v || vlc.itemPath !== itemPath || vlc.mode === 'native') return;

    if (pcm.startedAudio && !pcm.holdingVideo && pcm.ctx) {
      if (v.paused || !vlc.wantPlay) {
        if (pcm.ctx.state === 'running') pcm.ctx.suspend().catch(() => {});
        pcm.lastRafCtx = pcm.ctx.currentTime;
      } else if (v.readyState < 3) {
        if (pcm.ctx.state === 'running') pcm.ctx.suspend().catch(() => {});
        pcm.lastRafCtx = pcm.ctx.currentTime;
      } else {
        if (pcm.ctx.state === 'suspended') {
          pcm.ctx.resume().catch(() => {});
          pcm.lastRafCtx = pcm.ctx.currentTime;
        }
        const nowCtx = pcm.ctx.currentTime;
        const dt = Math.max(0, Math.min(0.1, nowCtx - pcm.lastRafCtx));
        pcm.lastRafCtx = nowCtx;
        if (pcm.activeSources.size > 0 || pcm.nextCtxTime > nowCtx) {
          pcm.audioClockMovieSec += dt * (vlc.speed || 1) * pcm.rateFactor;
        }

        const movieCur = vlc.videoBaseSec + (v.currentTime || 0);
        const expectedAudioMovie = pcm.audioClockMovieSec + (vlc.audioDelayMs / 1000.0);
        const signedDrift = movieCur - expectedAudioMovie;
        const absDrift = Math.abs(signedDrift);

        if (absDrift > 0.32 && Date.now() - vlc.lastSeekRestartAt > 1500) {
          const tr = vlc.activeTrack || vlc.tracks.find(t => t.index === Number(vlc.mode.split(':')[1]));
          startCompanionStream(tr || Number(vlc.mode.split(':')[1]), v, itemPath, '');
          return;
        } else if (absDrift > 0.025) {
          pcm.rateFactor = Math.max(0.94, Math.min(1.06, 1.0 + signedDrift * 0.45));
        } else {
          pcm.rateFactor = 1.0;
        }

        const targetRate = (vlc.speed || 1) * pcm.rateFactor;
        pcm.activeSources.forEach(s => {
          if (Math.abs(s.playbackRate.value - targetRate) > 0.004) {
            s.playbackRate.value = targetRate;
          }
        });
        scheduleQueuedPcm();
      }
    }
    pcm.rafId = requestAnimationFrame(step);
  };
  pcm.rafId = requestAnimationFrame(step);
}

function startCompanionStream(trackOrIdx, videoEl, itemPath, badgeLabel) {
  const tr = (typeof trackOrIdx === 'object' && trackOrIdx !== null)
    ? trackOrIdx
    : (vlc.tracks.find(t => t.index === Number(trackOrIdx)) || vlc.activeTrack);
  const trackIdx = tr ? tr.index : Number(trackOrIdx);
  vlc.activeTrack = tr || null;
  vlc.mode = 'track:' + trackIdx;
  videoEl.muted = true;
  pcm.videoEl = videoEl;

  if (badgeLabel && el('vlcAudioBadge')) {
    el('vlcAudioBadge').textContent = badgeLabel;
    el('vlcAudioBadge').classList.add('vlc-accent');
    el('vlcAudioBadge').classList.remove('hidden');
  }

  const movieCur = vlc.videoBaseSec + (videoEl.currentTime || 0);
  const delaySec = vlc.audioDelayMs / 1000.0;
  const targetStart = Math.max(0, movieCur - delaySec);
  vlc.audioBaseSec = targetStart;
  vlc.lastSeekRestartAt = Date.now();

  let streamUrl = apiUrl('/audio-stream?path=' + encodeURIComponent(itemPath) +
    '&track=' + trackIdx +
    '&t=' + targetStart.toFixed(3));
  if (tr && tr.trackNumber > 0) streamUrl += '&trackNum=' + tr.trackNumber;
  if (tr && typeof tr.ordinal === 'number') streamUrl += '&ordinal=' + tr.ordinal;

  if (!supportsWebAudioPcm()) {
    startFallbackAudioElement(streamUrl, videoEl);
    return;
  }

  pcm.gen++;
  const myGen = pcm.gen;
  clearPcmNodesAndQueue(true);

  const ctx = ensurePcmContext();
  if (!ctx) {
    startFallbackAudioElement(streamUrl, videoEl);
    return;
  }
  if (ctx.state === 'suspended' && vlc.wantPlay) {
    ctx.resume().catch(() => {});
  }

  const abortCtrl = new AbortController();
  pcm.abort = abortCtrl;
  pcm.audioClockMovieSec = targetStart;
  pcm.holdingVideo = vlc.wantPlay;
  if (vlc.wantPlay && !videoEl.paused) {
    videoEl.pause();
  }

  ensurePcmSyncLoop(itemPath);

  (async () => {
    try {
      const resp = await fetch(streamUrl, { signal: abortCtrl.signal });
      if (!resp.ok || !resp.body) {
        if (pcm.gen === myGen && pcm.holdingVideo && vlc.wantPlay) {
          pcm.holdingVideo = false;
          videoEl.play().catch(() => {});
        }
        return;
      }
      const reader = resp.body.getReader();
      let buf = new Uint8Array(0);
      let headerParsed = false;

      const waitForVideoFrameReady = () => new Promise(resolve => {
        if (videoEl.readyState >= 3 || pcm.gen !== myGen) { resolve(); return; }
        let settled = false;
        const finish = () => {
          if (settled) return;
          settled = true;
          videoEl.removeEventListener('canplay', finish);
          videoEl.removeEventListener('loadeddata', finish);
          resolve();
        };
        videoEl.addEventListener('canplay', finish, { once: true });
        videoEl.addEventListener('loadeddata', finish, { once: true });
        setTimeout(finish, 280);
      });

      while (pcm.gen === myGen && !abortCtrl.signal.aborted) {
        const totalBufSec = (pcm.queuedFrames / pcm.sampleRate) + Math.max(0, pcm.nextCtxTime - ctx.currentTime);
        if (pcm.startedAudio && totalBufSec > 3.2) {
          await new Promise(r => setTimeout(r, 140));
          continue;
        }

        const { value, done } = await reader.read();
        if (pcm.gen !== myGen || abortCtrl.signal.aborted) break;
        if (value && value.length) {
          buf = concatBytes(buf, value);
        }

        if (!headerParsed && buf.length >= 44) {
          const dv = new DataView(buf.buffer, buf.byteOffset, buf.byteLength);
          pcm.channels = dv.getUint16(22, true) || 2;
          pcm.sampleRate = dv.getUint32(24, true) || 48000;
          const dataOff = findWavDataStart(buf);
          buf = buf.subarray(dataOff);
          headerParsed = true;
        }

        if (headerParsed) {
          const frameBytes = Math.max(2, pcm.channels * 2);
          const availFrames = Math.floor(buf.length / frameBytes);
          const minBatch = pcm.startedAudio ? (done ? 1 : 1024) : (done ? 1 : 512);
          if (availFrames >= minBatch && availFrames > 0) {
            const takeBytes = availFrames * frameBytes;
            const dv = new DataView(buf.buffer, buf.byteOffset, takeBytes);
            const left = new Float32Array(availFrames);
            const right = new Float32Array(availFrames);
            const inv = 1 / 32768.0;
            if (pcm.channels >= 2) {
              for (let i = 0; i < availFrames; i++) {
                const off = i * frameBytes;
                left[i] = dv.getInt16(off, true) * inv;
                right[i] = dv.getInt16(off + 2, true) * inv;
              }
            } else {
              for (let i = 0; i < availFrames; i++) {
                const s = dv.getInt16(i * 2, true) * inv;
                left[i] = s;
                right[i] = s;
              }
            }
            buf = buf.subarray(takeBytes);
            pcm.queue.push({ left, right, frames: availFrames });
            pcm.queuedFrames += availFrames;

            if (!pcm.startedAudio) {
              await waitForVideoFrameReady();
              if (pcm.gen !== myGen || abortCtrl.signal.aborted) break;
              if (ctx.state === 'suspended' && vlc.wantPlay) {
                await ctx.resume().catch(() => {});
              }
              const startAt = ctx.currentTime + 0.025;
              pcm.audioClockMovieSec = targetStart;
              pcm.lastRafCtx = startAt;
              pcm.nextCtxTime = startAt;
              pcm.startedAudio = true;
              const waitMs = Math.max(0, (startAt - ctx.currentTime) * 1000);
              setTimeout(() => {
                if (pcm.gen !== myGen) return;
                pcm.holdingVideo = false;
                if (vlc.wantPlay) {
                  videoEl.playbackRate = vlc.speed || 1;
                  videoEl.play().catch(() => {});
                }
                scheduleQueuedPcm();
              }, waitMs);
            } else {
              scheduleQueuedPcm();
            }
          }
        }
        if (done) break;
      }
    } catch (_) {
      if (pcm.gen === myGen && pcm.holdingVideo && vlc.wantPlay) {
        pcm.holdingVideo = false;
        videoEl.play().catch(() => {});
      }
    }
  })();
}

function startFallbackAudioElement(streamUrl, videoEl) {
  const ca = el('videoAudioEl');
  ca.oncanplay = null;
  ca.pause();
  ca.src = streamUrl;
  ca.playbackRate = vlc.speed || videoEl.playbackRate || 1;
  ca.volume = videoEl.volume != null ? videoEl.volume : 1;
  ca.muted = vlc.userMuted;
  applyAudioGain(ca, vlc.boost);
  if (vlc.wantPlay && !videoEl.paused) {
    ca.play().catch(() => {});
  }
}

function mountAudioStage(stage, item, streamUrl) {
  el('audioEl').pause();
  el('audioEl').src = '';
  el('audioBar').classList.add('hidden');
  const ext = fileExt(item.name);
  const useTranscodeInitially = TRANSCODE_AUDIO_EXTS.has(ext);
  const audioUrl = useTranscodeInitially
    ? apiUrl('/audio-stream?path=' + encodeURIComponent(item.path) + '&track=0&t=0')
    : streamUrl;
  let boostVal = 1;
  let speedVal = 1;

  stage.innerHTML =
    '<div class="audio-stage">' +
      '<div class="audio-card">' +
        '<div class="audio-art">' + ICONS.AUDIO + '</div>' +
        '<div style="text-align:center;width:100%;">' +
          '<div class="item-name" style="color:#F8F9FA;font-size:16px;white-space:normal;word-break:break-word;">' + escHtml(item.name) + '</div>' +
          '<div id="modalAudioMeta" style="font-size:12px;color:#ADB5BD;margin-top:4px;">' + escHtml(fmtBytes(item.size)) + ' &middot; ' + escHtml((ext || 'AUDIO').toUpperCase()) + (useTranscodeInitially ? ' &middot; Stereo PCM' : '') + '</div>' +
        '</div>' +
        '<audio id="modalAudioEl" controls autoplay preload="auto"></audio>' +
        '<div class="vlc-chips" style="justify-content:center;width:100%;">' +
          '<button id="maBoostBtn" class="vlc-chip">Boost: 100%</button>' +
          '<button id="maSpeedBtn" class="vlc-chip">1.0x</button>' +
          '<button id="maLoopBtn" class="vlc-chip">Loop: Off</button>' +
          '<button id="maMiniBtn" class="vlc-chip">Minimize to Bar</button>' +
        '</div>' +
      '</div>' +
    '</div>';

  const a = el('modalAudioEl');
  let triedBridge = useTranscodeInitially;
  a.src = audioUrl;
  a.onerror = () => {
    if (!triedBridge) {
      triedBridge = true;
      el('modalAudioMeta').textContent = fmtBytes(item.size) + ' · ' + (ext || 'AUDIO').toUpperCase() + ' · Stereo PCM';
      a.src = apiUrl('/audio-stream?path=' + encodeURIComponent(item.path) + '&track=0&t=0');
      a.play().catch(() => {});
    } else {
      el('modalAudioMeta').textContent = 'Unable to decode audio format in browser — use Download';
    }
  };
  a.onended = () => {
    if (!a.loop && state.previewIdx + 1 < state.previewList.length) {
      const nextAudioIdx = state.previewList.findIndex((e, i) => i > state.previewIdx && e.mediaKind === 'AUDIO');
      if (nextAudioIdx >= 0) showPreviewAt(nextAudioIdx);
    }
  };
  el('maBoostBtn').onclick = () => {
    boostVal = boostVal === 1 ? 1.5 : (boostVal === 1.5 ? 2 : (boostVal === 2 ? 3 : 1));
    el('maBoostBtn').textContent = 'Boost: ' + Math.round(boostVal * 100) + '%';
    el('maBoostBtn').classList.toggle('active', boostVal > 1);
    applyAudioGain(a, boostVal);
  };
  el('maSpeedBtn').onclick = () => {
    const speeds = [0.75, 1, 1.25, 1.5, 2];
    speedVal = speeds[(speeds.indexOf(speedVal) + 1) % speeds.length];
    a.playbackRate = speedVal;
    el('maSpeedBtn').textContent = speedVal + 'x';
    el('maSpeedBtn').classList.toggle('active', speedVal !== 1);
  };
  el('maLoopBtn').onclick = () => {
    a.loop = !a.loop;
    el('maLoopBtn').textContent = 'Loop: ' + (a.loop ? 'On' : 'Off');
    el('maLoopBtn').classList.toggle('active', a.loop);
  };
  el('maMiniBtn').onclick = () => {
    const curTime = a.currentTime || 0;
    const srcNow = a.currentSrc || audioUrl;
    a.pause();
    el('modalClose').click();
    state.audioList = filteredEntries().filter(e => e.mediaKind === 'AUDIO');
    state.audioIdx = state.audioList.findIndex(e => e.path === item.path);
    el('audioTitle').textContent = item.name;
    const audioDlPath = apiUrl('/download?path=' + encodeURIComponent(item.path));
    el('audioDownloadBtn').href = audioDlPath;
    el('audioDownloadBtn').download = item.name;
    el('audioDownloadBtn').onclick = e => requestDownloadConfirm(item, audioDlPath, e);
    const barAudio = el('audioEl');
    barAudio.src = srcNow;
    barAudio.onloadedmetadata = () => { if (curTime > 0 && isFinite(barAudio.duration)) barAudio.currentTime = curTime; };
    barAudio.play().catch(() => {});
    el('audioBar').classList.remove('hidden');
  };
}

function showPreviewAt(idx) {
  if (idx < 0 || idx >= state.previewList.length) return;
  resetVideoPlayer();
  state.previewIdx = idx;
  const item = state.previewList[idx];
  const ext = fileExt(item.name);
  const url = apiUrl('/stream?path=' + encodeURIComponent(item.path));
  const dlUrl = apiUrl('/download?path=' + encodeURIComponent(item.path));
  const stage = el('modalStage');
  stage.innerHTML = '';

  el('modalTitle').textContent = item.name;
  el('modalDownloadBtn').href = dlUrl;
  el('modalDownloadBtn').download = item.name;
  el('modalDownloadBtn').onclick = e => requestDownloadConfirm(item, dlUrl, e);
  el('modalPrev').disabled = idx === 0;
  el('modalNext').disabled = idx === state.previewList.length - 1;
  el('modalTopBar').classList.toggle('hidden', item.mediaKind === 'VIDEO');

  if (item.mediaKind === 'VIDEO') {
    el('audioEl').pause();
    el('audioBar').classList.add('hidden');
    vlc.itemPath = item.path;
    stage.innerHTML = buildVlcPlayerHtml(item);
    mountVlcPlayer(item, url);
  } else if (item.mediaKind === 'AUDIO') {
    mountAudioStage(stage, item, url);
  } else if (item.mediaKind === 'IMAGE') {
    const img = document.createElement('img');
    img.alt = item.name;
    let triedRender = RENDER_IMAGE_EXTS.has(ext);
    img.src = triedRender ? apiUrl('/render-image?path=' + encodeURIComponent(item.path)) : url;
    img.onerror = () => {
      if (!triedRender) {
        triedRender = true;
        img.src = apiUrl('/render-image?path=' + encodeURIComponent(item.path));
      } else {
        stage.innerHTML = '<div class="stage-fallback"><p>Cannot display this image format directly.</p>' +
          '<a id="stageFallbackDl" class="modal-btn" href="' + dlUrl + '" download="' + escHtml(item.name) + '">Download ' + escHtml(item.name) + '</a></div>';
        if (el('stageFallbackDl')) el('stageFallbackDl').onclick = e => requestDownloadConfirm(item, dlUrl, e);
      }
    };
    stage.appendChild(img);
  } else if (ext === 'pdf' || item.mimeType.includes('pdf')) {
    const ifr = document.createElement('iframe');
    ifr.src = url;
    stage.appendChild(ifr);
  } else if (PREVIEW_ARCHIVE_EXTS.has(ext)) {
    const ifr = document.createElement('iframe');
    ifr.src = apiUrl('/preview?path=' + encodeURIComponent(item.path));
    stage.appendChild(ifr);
  } else if (TEXT_VIEW_EXTS.has(ext) || item.mimeType.startsWith('text/') || item.mimeType.includes('json') || item.mimeType.includes('xml')) {
    const pre = document.createElement('pre');
    pre.textContent = 'Loading...';
    stage.appendChild(pre);
    fetch(url).then(r => r.text()).then(t => { pre.textContent = t.slice(0, 300000); })
      .catch(() => { pre.textContent = 'Failed to load file contents.'; });
  } else {
    stage.innerHTML =
      '<div class="stage-fallback">' +
        '<div class="audio-art" style="background:rgba(248,249,250,0.08);color:#DEE2E6;">' + (ICONS[item.mediaKind] || ICONS.OTHER) + '</div>' +
        '<div style="font-size:16px;font-weight:600;color:#F8F9FA;word-break:break-word;">' + escHtml(item.name) + '</div>' +
        '<p>' + escHtml(fmtBytes(item.size)) + ' &middot; ' + escHtml(item.mimeType || 'File') + '</p>' +
        '<div style="display:flex;gap:10px;flex-wrap:wrap;justify-content:center;">' +
          '<a id="stageFallbackDl" class="modal-btn" style="background:var(--vlc);color:#14171a;" href="' + dlUrl + '" download="' + escHtml(item.name) + '">Download File</a>' +
          '<button id="rawTextBtn" class="modal-btn">View as Text</button>' +
        '</div>' +
      '</div>';
    if (el('stageFallbackDl')) el('stageFallbackDl').onclick = e => requestDownloadConfirm(item, dlUrl, e);
    el('rawTextBtn').onclick = () => {
      const pre = document.createElement('pre');
      pre.textContent = 'Loading...';
      stage.innerHTML = '';
      stage.appendChild(pre);
      fetch(url).then(r => r.text()).then(t => { pre.textContent = t.slice(0, 200000); });
    };
  }
  el('mediaModal').classList.remove('hidden');
}

function buildVlcPlayerHtml(item) {
  const curSubSz = vlc.subSize || 'md';
  return '<div id="vlcPlayer" class="vlc-player">' +
    '<div id="vlcVideoWrap" class="vlc-video-wrap">' +
      '<video id="vlcVideo" playsinline preload="auto"></video>' +
    '</div>' +
    '<div id="vlcSubOverlay" class="vlc-sub ' + curSubSz + ' hidden"></div>' +
    '<div id="vlcOsd" class="vlc-osd hidden"></div>' +
    '<div id="vlcAlert" class="vlc-alert hidden"></div>' +
    '<div id="vlcLoading" class="vlc-loading"><div class="vlc-spin"></div><span id="vlcLoadingText">Loading...</span></div>' +
    '<div id="vlcGesture" class="vlc-gesture"></div>' +
    '<div class="vlc-top">' +
      '<div class="vlc-title-wrap">' +
        '<span class="item-name" style="color:#fff;">' + escHtml(item.name) + '</span>' +
        '<span id="vlcResBadge" class="vlc-badge hidden"></span>' +
        '<span id="vlcAudioBadge" class="vlc-badge hidden"></span>' +
      '</div>' +
      '<div class="vlc-top-actions">' +
        '<button id="vlcRestartBtn" class="vlc-restart-pill hidden" type="button" title="Start from beginning">From 0:00</button>' +
        '<button id="vlcCloseBtn" class="vlc-ibtn" title="Close">Close</button>' +
      '</div>' +
    '</div>' +
    '<div id="vlcNextUp" class="vlc-next-up hidden" role="dialog" aria-label="Next Episode">' +
      '<div class="vlc-next-head">' +
        '<span id="vlcNextUpCountdown" class="vlc-next-kicker">Up Next in 30s</span>' +
        '<button id="vlcNextDismissBtn" class="vlc-next-close" type="button" title="Dismiss" aria-label="Dismiss next episode">&times;</button>' +
      '</div>' +
      '<div id="vlcNextUpTitle" class="vlc-next-title"></div>' +
      '<div class="vlc-next-actions">' +
        '<button id="vlcNextNowBtn" class="vlc-next-play" type="button">' +
          '<svg width="13" height="13" viewBox="0 0 24 24" fill="currentColor"><polygon points="6 4 20 12 6 20 6 4"/></svg>' +
          'Play Now' +
        '</button>' +
        '<button id="vlcNextSkipBtn" class="vlc-next-skip" type="button">Cancel</button>' +
      '</div>' +
    '</div>' +
    '<div class="vlc-bottom">' +
      '<div id="vlcSeekWrap" class="vlc-seek-wrap">' +
        '<div id="vlcSeekTip" class="vlc-seek-tip hidden">0:00</div>' +
        '<div id="vlcSeekTrack" class="vlc-seek-track">' +
          '<div id="vlcSeekBuf" class="vlc-seek-buf"></div>' +
          '<div id="vlcSeekFill" class="vlc-seek-fill"></div>' +
          '<div id="vlcChapTicks"></div>' +
          '<div id="vlcSeekThumb" class="vlc-seek-thumb" style="left:0%;"></div>' +
        '</div>' +
      '</div>' +
      '<div class="vlc-controls">' +
        '<div class="vlc-group">' +
          '<button id="vlcPlayBtn" class="vlc-ibtn" title="Play / Pause (Space)"></button>' +
          '<button id="vlcBack10Btn" class="vlc-ibtn" title="Back 10s">-10s</button>' +
          '<button id="vlcFwd10Btn" class="vlc-ibtn" title="Forward 10s">+10s</button>' +
          '<button id="vlcMuteBtn" class="vlc-ibtn" title="Mute (M)"></button>' +
          '<input id="vlcVolRange" class="vlc-vol" type="range" min="0" max="1" step="0.02" value="1" title="Volume">' +
          '<span id="vlcTimeText" class="vlc-time">0:00 / 0:00</span>' +
        '</div>' +
        '<div class="vlc-group">' +
          '<button id="vlcAudioMenuBtn" class="vlc-ibtn" title="Audio Tracks & Boost">Audio</button>' +
          '<button id="vlcSubMenuBtn" class="vlc-ibtn" title="Subtitles (C)">CC</button>' +
          '<button id="vlcVideoMenuBtn" class="vlc-ibtn" title="Aspect Ratio & Video">Aspect</button>' +
          '<button id="vlcChapMenuBtn" class="vlc-ibtn hidden" title="Chapters">Chapters</button>' +
          '<button id="vlcSpeedMenuBtn" class="vlc-ibtn" title="Playback Speed">1.0x</button>' +
          '<button id="vlcFsBtn" class="vlc-ibtn" title="Fullscreen (F)">Fullscreen</button>' +
        '</div>' +
      '</div>' +
    '</div>' +
    '<div id="vlcAudioMenu" class="vlc-menu hidden">' +
      '<h4>Audio Tracks</h4>' +
      '<div id="vlcAudioTrackList" class="vlc-menu-list"></div>' +
      '<div class="vlc-row-ctrl"><span>Volume Boost</span><button id="audioBoostBtn" class="vlc-chip">1x Vol</button></div>' +
      '<div class="vlc-chips" id="vlcBoostChips" style="margin-bottom:8px;">' +
        '<button class="vlc-chip active" data-boost="1">100%</button>' +
        '<button class="vlc-chip" data-boost="1.5">150%</button>' +
        '<button class="vlc-chip" data-boost="2">200%</button>' +
        '<button class="vlc-chip" data-boost="3">300%</button>' +
      '</div>' +
      '<div class="vlc-row-ctrl">' +
        '<span>Audio Delay</span>' +
        '<div class="vlc-chips">' +
          '<button id="vlcAudioDelayMinus" class="vlc-chip">-100ms</button>' +
          '<span id="vlcAudioDelayVal" style="padding:4px 6px;font-variant-numeric:tabular-nums;">0ms</span>' +
          '<button id="vlcAudioDelayPlus" class="vlc-chip">+100ms</button>' +
        '</div>' +
      '</div>' +
      '<div class="vlc-row-ctrl" style="padding-top:8px;">' +
        '<span style="color:#ADB5BD;">Open in Desktop VLC</span>' +
        '<button id="vlcCopyUrlBtn" class="vlc-chip">Copy URL</button>' +
      '</div>' +
    '</div>' +
    '<div id="vlcSubMenu" class="vlc-menu hidden">' +
      '<h4>Subtitles</h4>' +
      '<div id="vlcSubList" class="vlc-menu-list"></div>' +
      '<div class="vlc-row-ctrl">' +
        '<span>Size</span>' +
        '<div class="vlc-chips" id="vlcSubSizeChips">' +
          '<button class="vlc-chip' + (curSubSz === 'sm' ? ' active' : '') + '" data-sz="sm">Small</button>' +
          '<button class="vlc-chip' + (curSubSz === 'md' ? ' active' : '') + '" data-sz="md">Normal</button>' +
          '<button class="vlc-chip' + (curSubSz === 'lg' ? ' active' : '') + '" data-sz="lg">Large</button>' +
        '</div>' +
      '</div>' +
      '<div class="vlc-row-ctrl">' +
        '<span>Subtitle Delay</span>' +
        '<div class="vlc-chips">' +
          '<button id="vlcSubDelayMinus" class="vlc-chip">-0.5s</button>' +
          '<span id="vlcSubDelayVal" style="padding:4px 6px;font-variant-numeric:tabular-nums;">0.0s</span>' +
          '<button id="vlcSubDelayPlus" class="vlc-chip">+0.5s</button>' +
        '</div>' +
      '</div>' +
    '</div>' +
    '<div id="vlcVideoMenu" class="vlc-menu hidden">' +
      '<h4>Aspect Ratio</h4>' +
      '<div class="vlc-chips" id="vlcAspectChips" style="margin-bottom:10px;">' +
        '<button class="vlc-chip active" data-ar="fit">Fit</button>' +
        '<button class="vlc-chip" data-ar="fill">Fill Crop</button>' +
        '<button class="vlc-chip" data-ar="16:9">16:9</button>' +
        '<button class="vlc-chip" data-ar="4:3">4:3</button>' +
        '<button class="vlc-chip" data-ar="21:9">21:9</button>' +
        '<button class="vlc-chip" data-ar="stretch">Stretch</button>' +
      '</div>' +
      '<div class="vlc-row-ctrl">' +
        '<span>Zoom</span>' +
        '<div class="vlc-chips" id="vlcZoomChips">' +
          '<button class="vlc-chip active" data-z="1">1.0x</button>' +
          '<button class="vlc-chip" data-z="1.15">1.15x</button>' +
          '<button class="vlc-chip" data-z="1.3">1.3x</button>' +
          '<button class="vlc-chip" data-z="1.5">1.5x</button>' +
        '</div>' +
      '</div>' +
      '<div class="vlc-row-ctrl">' +
        '<span>Rotate</span>' +
        '<button id="vlcRotateBtn" class="vlc-chip">0°</button>' +
      '</div>' +
      '<div class="vlc-row-ctrl">' +
        '<span>Brightness</span>' +
        '<input id="vlcBrightRange" class="vlc-slider" type="range" min="60" max="150" value="100">' +
      '</div>' +
      '<div class="vlc-row-ctrl">' +
        '<span>Contrast</span>' +
        '<input id="vlcContrastRange" class="vlc-slider" type="range" min="60" max="150" value="100">' +
      '</div>' +
    '</div>' +
    '<div id="vlcChapMenu" class="vlc-menu hidden">' +
      '<h4>Chapters</h4>' +
      '<div id="vlcChapList" class="vlc-menu-list"></div>' +
    '</div>' +
    '<div id="vlcSpeedMenu" class="vlc-menu hidden">' +
      '<h4>Playback</h4>' +
      '<div class="vlc-chips" id="vlcSpeedChips" style="margin-bottom:10px;">' +
        '<button class="vlc-chip" data-sp="0.5">0.5x</button>' +
        '<button class="vlc-chip" data-sp="0.75">0.75x</button>' +
        '<button class="vlc-chip active" data-sp="1">1.0x</button>' +
        '<button class="vlc-chip" data-sp="1.25">1.25x</button>' +
        '<button class="vlc-chip" data-sp="1.5">1.5x</button>' +
        '<button class="vlc-chip" data-sp="2">2.0x</button>' +
      '</div>' +
      '<div class="vlc-row-ctrl"><span>Loop Video</span><button id="vlcLoopBtn" class="vlc-chip">Off</button></div>' +
      '<div class="vlc-row-ctrl"><span>Auto-Play Next</span><button id="vlcAutoNextBtn" class="vlc-chip ' + (vlc.autoNext ? 'active' : '') + '">' + (vlc.autoNext ? 'On' : 'Off') + '</button></div>' +
    '</div>' +
  '</div>';
}

function mountVlcPlayer(item, url) {
  const player = el('vlcPlayer');
  const wrap = el('vlcVideoWrap');
  let v = el('vlcVideo');
  v.style.zIndex = '2';
  v.style.opacity = '1';
  const ca = el('videoAudioEl');
  const subEl = el('vlcSubOverlay');
  const myVlcGen = vlc.gen;
  const caps = probeClientPlaybackCaps();
  vlc.capsQuery = caps.query;
  v.autoplay = false;
  v.muted = false;
  v.volume = 1.0;
  vlc.wantPlay = true;
  pcm.videoEl = v;

  function setPlayerLoading(visible, label) {
    const box = el('vlcLoading');
    const txt = el('vlcLoadingText');
    if (!box) return;
    if (visible) {
      if (txt) {
        if (label) {
          txt.textContent = label;
          txt.classList.remove('hidden');
        } else {
          txt.textContent = '';
          txt.classList.add('hidden');
        }
      }
      box.classList.remove('hidden');
    } else {
      box.classList.add('hidden');
    }
  }
  setPlayerLoading(true, 'Loading...');

  const SVG_PLAY = '<svg width="17" height="17" viewBox="0 0 24 24" fill="currentColor"><polygon points="6 4 20 12 6 20 6 4"/></svg>';
  const SVG_PAUSE = '<svg width="17" height="17" viewBox="0 0 24 24" fill="currentColor"><rect x="6" y="4" width="4" height="16"/><rect x="14" y="4" width="4" height="16"/></svg>';
  const SVG_VOL = '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5"/><path d="M15.54 8.46a5 5 0 0 1 0 7.07"/><path d="M19.07 4.93a10 10 0 0 1 0 14.14"/></svg>';
  const SVG_MUTE = '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5"/><line x1="23" y1="9" x2="17" y2="15"/><line x1="17" y1="9" x2="23" y2="15"/></svg>';

  el('vlcPlayBtn').innerHTML = SVG_PAUSE;
  el('vlcMuteBtn').innerHTML = SVG_VOL;

  function effectiveDuration() {
    if (isFinite(v.duration) && v.duration > 0) return v.duration;
    if (vlc.currentPlan && vlc.currentPlan.durationMs > 0) return vlc.currentPlan.durationMs / 1000.0;
    return 0;
  }

  const playbackDevId = state.activeDeviceId || 'phone';
  vlc.itemSize = Number(item.size || 0);
  vlc.itemName = item.name || '';
  vlc.itemDeviceId = playbackDevId;
  const savedProg = !state.privateMode ? getSavedProgressEntry(playbackDevId, item) : null;
  const initialResumeSec = (savedProg && savedProg.positionSec >= 5 && !isProgressCompleted(savedProg.positionSec, savedProg.durationSec))
    ? savedProg.positionSec
    : 0;
  vlc.pendingResumeSec = initialResumeSec;
  vlc.lastProgressSentAt = 0;
  vlc.lastSavedPos = initialResumeSec > 0 ? initialResumeSec : -1;
  vlc.nextUpDismissed = false;
  vlc.nextUpCancelled = false;
  vlc.activeNextIdx = findNextVideoIndex(state.previewIdx);

  function persistCurrentPlaybackProgress(force, clearIfCompleted, keepAlive) {
    if (state.privateMode || !vlc.itemPath || vlc.gen !== myVlcGen) return;
    const dur = effectiveDuration();
    const cur = vlc.videoBaseSec + (v.currentTime || 0);
    if (!isFinite(cur) || cur < 0) return;
    if (!clearIfCompleted && vlc.pendingResumeSec >= 5 && cur < 5) {
      return;
    }
    if (cur >= 5) vlc.pendingResumeSec = 0;
    const now = Date.now();
    if (!force && (now - vlc.lastProgressSentAt) < 5000 && Math.abs(cur - vlc.lastSavedPos) < 1.5) {
      return;
    }
    vlc.lastProgressSentAt = now;
    vlc.lastSavedPos = cur;
    const shouldClear = !!clearIfCompleted || cur < 5 || isProgressCompleted(cur, dur);
    if (shouldClear) {
      deleteLocalProgressRecord(playbackDevId, item.path, item.size || 0);
    } else {
      setLocalProgressRecord({
        deviceId: playbackDevId,
        path: item.path,
        size: Number(item.size || 0),
        fileName: item.name || '',
        positionSec: cur,
        durationSec: dur,
        updatedAtMs: now,
      });
    }
    renderContinueWatching();
    const payload = JSON.stringify({
      deviceId: playbackDevId,
      path: item.path,
      size: Number(item.size || 0),
      fileName: item.name || '',
      positionSec: Math.round(cur * 10) / 10,
      durationSec: Math.round(dur * 10) / 10,
      action: shouldClear ? 'clear' : 'save',
    });
    fetch('/api/playback-progress', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: payload,
      keepalive: !!keepAlive,
    }).catch(() => {});
  }
  vlc.flushProgressFn = persistCurrentPlaybackProgress;

  function syncNextUpOverlay(cur, dur) {
    const box = el('vlcNextUp');
    if (!box) return;
    const nextIdx = findNextVideoIndex(state.previewIdx);
    vlc.activeNextIdx = nextIdx;
    const remaining = dur > 0 ? Math.max(0, dur - cur) : -1;
    const shouldShow = nextIdx >= 0 &&
      vlc.autoNext &&
      !vlc.loop &&
      !vlc.nextUpDismissed &&
      !vlc.nextUpCancelled &&
      dur > 35 &&
      cur >= 5 &&
      remaining > 0.2 &&
      remaining <= 30.0;
    if (!shouldShow) {
      box.classList.add('hidden');
      return;
    }
    const nextEp = state.previewList[nextIdx];
    const titleEl = el('vlcNextUpTitle');
    const cdEl = el('vlcNextUpCountdown');
    if (titleEl) titleEl.textContent = nextEp ? nextEp.name : 'Next Video';
    if (cdEl) cdEl.textContent = 'Up Next in ' + Math.max(1, Math.ceil(remaining)) + 's';
    box.classList.remove('hidden');
  }

  if (el('vlcNextDismissBtn')) {
    el('vlcNextDismissBtn').onclick = () => {
      vlc.nextUpDismissed = true;
      el('vlcNextUp')?.classList.add('hidden');
    };
  }
  if (el('vlcNextSkipBtn')) {
    el('vlcNextSkipBtn').onclick = () => {
      vlc.nextUpDismissed = true;
      vlc.nextUpCancelled = true;
      el('vlcNextUp')?.classList.add('hidden');
      showOsd('Auto-next skipped for this video');
    };
  }
  if (el('vlcNextNowBtn')) {
    el('vlcNextNowBtn').onclick = () => {
      const targetIdx = findNextVideoIndex(state.previewIdx);
      if (targetIdx < 0) return;
      persistCurrentPlaybackProgress(true, true, false);
      vlc.flushProgressFn = null;
      showPreviewAt(targetIdx);
    };
  }
  if (el('vlcRestartBtn')) {
    if (initialResumeSec >= 5) {
      el('vlcRestartBtn').classList.remove('hidden');
      vlc.restartTimer = setTimeout(() => {
        el('vlcRestartBtn')?.classList.add('hidden');
      }, 12000);
    }
    el('vlcRestartBtn').onclick = () => {
      vlc.pendingResumeSec = 0;
      clearTimeout(vlc.restartTimer);
      el('vlcRestartBtn')?.classList.add('hidden');
      deleteLocalProgressRecord(playbackDevId, item.path, item.size || 0);
      if (typeof vlc.seekFn === 'function') vlc.seekFn(0);
      else { try { v.currentTime = 0; } catch (_) {} }
      showOsd('Restarted from 0:00');
    };
  }

  function wakeHud() {
    player.classList.remove('idle');
    clearTimeout(vlc.idleTimer);
    if (vlc.wantPlay && !vlc.openMenu) {
      vlc.idleTimer = setTimeout(() => player.classList.add('idle'), 2800);
    }
  }
  player.onmousemove = wakeHud;
  player.ontouchstart = wakeHud;

  function closeMenus() {
    ['vlcAudioMenu', 'vlcSubMenu', 'vlcVideoMenu', 'vlcChapMenu', 'vlcSpeedMenu'].forEach(id => {
      el(id)?.classList.add('hidden');
    });
    ['vlcAudioMenuBtn', 'vlcSubMenuBtn', 'vlcVideoMenuBtn', 'vlcChapMenuBtn', 'vlcSpeedMenuBtn'].forEach(id => {
      el(id)?.classList.remove('active');
    });
    vlc.openMenu = null;
  }

  function toggleMenu(menuId, btnId) {
    const wasOpen = vlc.openMenu === menuId;
    closeMenus();
    if (!wasOpen) {
      el(menuId)?.classList.remove('hidden');
      el(btnId)?.classList.add('active');
      vlc.openMenu = menuId;
      clearTimeout(vlc.idleTimer);
    } else {
      wakeHud();
    }
  }

  el('vlcAudioMenuBtn').onclick = () => toggleMenu('vlcAudioMenu', 'vlcAudioMenuBtn');
  el('vlcSubMenuBtn').onclick = () => toggleMenu('vlcSubMenu', 'vlcSubMenuBtn');
  el('vlcVideoMenuBtn').onclick = () => toggleMenu('vlcVideoMenu', 'vlcVideoMenuBtn');
  el('vlcChapMenuBtn').onclick = () => toggleMenu('vlcChapMenu', 'vlcChapMenuBtn');
  el('vlcSpeedMenuBtn').onclick = () => toggleMenu('vlcSpeedMenu', 'vlcSpeedMenuBtn');

  function findSegIndexAtTime(starts, ends, sec) {
    if (!starts || !starts.length) return 0;
    let lo = 0;
    let hi = starts.length - 1;
    while (lo <= hi) {
      const mid = (lo + hi) >> 1;
      const s = starts[mid];
      const e = (ends && ends[mid] != null) ? ends[mid] : (s + 4);
      if (sec < s) {
        hi = mid - 1;
      } else if (sec >= e && mid + 1 < starts.length) {
        lo = mid + 1;
      } else {
        return mid;
      }
    }
    return Math.max(0, Math.min(starts.length - 1, hi));
  }

  function isTimeBuffered(targetSec) {
    try {
      for (let i = 0; i < v.buffered.length; i++) {
        if (targetSec >= v.buffered.start(i) && targetSec <= v.buffered.end(i) - 0.15) {
          return true;
        }
      }
    } catch (_) {}
    return false;
  }

  function isRangeBuffered(startSec, endSec) {
    try {
      for (let i = 0; i < v.buffered.length; i++) {
        if (v.buffered.start(i) <= startSec + 0.15 && v.buffered.end(i) >= endSec - 0.15) {
          return true;
        }
      }
    } catch (_) {}
    return false;
  }

  function drainMseQueue(myMseGen) {
    if (mse.gen !== myMseGen || !mse.sb || mse.appending || mse.sb.updating || !mse.queue.length) return;
    if (!mse.ms || mse.ms.readyState === 'closed') return;
    const op = mse.queue[0];
    mse.appending = true;
    try {
      if (op.type === 'remove') {
        mse.sb.remove(op.start, op.end);
      } else {
        mse.sb.appendBuffer(op.buf);
      }
    } catch (err) {
      mse.appending = false;
      if (err && err.name === 'QuotaExceededError' && mse.sb && !mse.sb.updating && v.buffered.length > 0) {
        const cur = v.currentTime || 0;
        const cutEnd = Math.max(v.buffered.start(0) + 4, cur - 12);
        if (cutEnd > v.buffered.start(0)) {
          for (let i = 0; i < mse.segStarts.length; i++) {
            const se = mse.segEnds[i] || (mse.segStarts[i] + 4);
            if (se < cutEnd) mse.loadedSegs.delete(i);
          }
          mse.queue.unshift({ type: 'remove', start: 0, end: cutEnd });
          drainMseQueue(myMseGen);
          return;
        }
      }
      mse.queue.shift();
    }
  }

  function enqueueMseOp(op, myMseGen) {
    if (mse.gen !== myMseGen) return;
    mse.queue.push(op);
    drainMseQueue(myMseGen);
  }

  function snapToNearestBufferedWindow(targetSec, maxGapSec, forceEdgeJump) {
    try {
      let curIdx = -1;
      for (let i = 0; i < v.buffered.length; i++) {
        const s = v.buffered.start(i);
        const e = v.buffered.end(i);
        if (targetSec >= s && targetSec <= e - 0.05) {
          curIdx = i;
          if (!forceEdgeJump || (e - targetSec) > 0.35) return false;
          break;
        }
      }
      let bestStart = -1;
      for (let i = 0; i < v.buffered.length; i++) {
        if (i === curIdx) continue;
        const s = v.buffered.start(i);
        if (s >= targetSec - 0.05 && (s - targetSec) <= maxGapSec && (bestStart < 0 || s < bestStart)) {
          bestStart = s;
        }
      }
      if (bestStart >= 0) {
        try { v.currentTime = Math.max(targetSec, bestStart) + 0.02; } catch (_) {}
        return true;
      }
    } catch (_) {}
    return false;
  }

  function flushReadyMseSegs(myMseGen, startIdx, horizon) {
    if (mse.gen !== myMseGen) return;
    let seq = startIdx;
    while (seq < mse.segStarts.length) {
      if (seq > startIdx && mse.segStarts[seq] >= horizon) break;
      if (mse.loadedSegs.has(seq)) {
        seq++;
        continue;
      }
      const ready = mse.readySegs.get(seq);
      if (!ready) break;
      mse.readySegs.delete(seq);
      mse.loadedSegs.add(seq);
      const targetSeq = seq;
      const wasSeekAnchor = ready.wasSeekAnchor;
      enqueueMseOp({
        type: 'buf',
        buf: ready.buf,
        seq: targetSeq,
        onDone: () => {
          if (mse.gen !== myMseGen) return;
          mse.hasRenderedFirstSeg = true;
          mse.stallSince = 0;
          setPlayerLoading(false);
          if (wasSeekAnchor) {
            const tgt = mse.lastSeekTarget;
            mse.lastSeekTarget = -1;
            if (tgt >= 0) {
              if (!snapToNearestBufferedWindow(tgt, 4.5, false) && Math.abs((v.currentTime || 0) - tgt) > 0.4) {
                try { v.currentTime = tgt; } catch (_) {}
              }
            }
          }
          if (vlc.wantPlay && v.paused && v.readyState >= 2) {
            v.play().catch(err => {
              if (err && err.name === 'NotAllowedError') showTapToPlay();
            });
          }
        },
      }, myMseGen);
      seq++;
    }
  }

  function pumpMse(myMseGen) {
    if (mse.gen !== myMseGen || !mse.sb || !mse.ms || mse.ms.readyState === 'closed') return;
    if (!mse.segStarts.length) return;

    const anchorT = mse.lastSeekTarget >= 0 ? mse.lastSeekTarget : (v.currentTime || 0);
    if (!mse.sb.updating && mse.queue.length === 0 && v.buffered.length > 0 && anchorT - v.buffered.start(0) > 45) {
      const cutUntil = anchorT - 30;
      for (let i = 0; i < mse.segStarts.length; i++) {
        const se = mse.segEnds[i] || (mse.segStarts[i] + 4);
        if (se < cutUntil) {
          mse.loadedSegs.delete(i);
          mse.readySegs.delete(i);
        }
      }
      enqueueMseOp({ type: 'remove', start: 0, end: cutUntil }, myMseGen);
      return;
    }

    const startIdx = findSegIndexAtTime(mse.segStarts, mse.segEnds, anchorT);
    const horizon = anchorT + mse.lookaheadSec;
    flushReadyMseSegs(myMseGen, startIdx, horizon);

    // Focus 100% bandwidth on a mid-stream seek anchor first; keep remote concurrent fetches bounded so WS stays responsive
    const effMaxConcurrent = (mse.lastSeekTarget > 0 && !mse.seekingAnchorLoaded)
      ? 1
      : (mse.lastSeekTarget === 0
        ? (mse.isRemote ? 2 : 1)
        : ((mse.isRemote && vlc.playbackMode !== 'Transcode') ? 2 : mse.maxConcurrent));
    if (mse.fetchingSeqs.size >= effMaxConcurrent || mse.queue.length >= 3 || mse.readySegs.size >= 6) return;

    const toFetch = [];
    for (let i = startIdx; i < mse.segStarts.length; i++) {
      if (i > startIdx && mse.segStarts[i] >= horizon) break;
      const segS = mse.segStarts[i];
      const segE = mse.segEnds[i] || (segS + 4);
      if (i > startIdx && isRangeBuffered(segS, segE)) {
        mse.loadedSegs.add(i);
        continue;
      }
      if (!mse.loadedSegs.has(i) && !mse.fetchingSeqs.has(i) && !mse.readySegs.has(i)) {
        toFetch.push(i);
        if (mse.fetchingSeqs.size + toFetch.length >= effMaxConcurrent) break;
      }
    }

    if (!toFetch.length) {
      if (mse.fetchingSeqs.size === 0 &&
          mse.readySegs.size === 0 &&
          startIdx >= mse.segStarts.length - 1 &&
          mse.loadedSegs.has(mse.segStarts.length - 1) &&
          !mse.sb.updating &&
          mse.queue.length === 0 &&
          mse.ms.readyState === 'open' &&
          anchorT >= Math.max(0, mse.durationSec - 15)) {
        try { mse.ms.endOfStream(); } catch (_) {}
      }
      return;
    }

    const retryDelaysMs = [200, 500, 1000, 1600];
    function fetchSegmentWithRetry(nextSeq, ctrl, attempt) {
      const segUrl = mse.segBaseUrl + '&delayMs=' + vlc.audioDelayMs + '&seq=' + nextSeq;
      fetch(segUrl, { signal: ctrl.signal })
        .then(r => {
          if (!r.ok) {
            const e = new Error('HTTP ' + r.status);
            e.status = r.status;
            throw e;
          }
          return r.arrayBuffer();
        })
        .then(ab => {
          if (mse.gen !== myMseGen || ctrl.signal.aborted) return;
          const pendingTid = mse.retryTimers.get(nextSeq);
          if (pendingTid) { clearTimeout(pendingTid); mse.retryTimers.delete(nextSeq); }
          mse.fetchingSeqs.delete(nextSeq);
          if (mse.fetchingSeqs.size === 0) mse.inFlightSeq = -1;
          const wasSeekAnchor = mse.lastSeekTarget >= 0 && findSegIndexAtTime(mse.segStarts, mse.segEnds, mse.lastSeekTarget) === nextSeq;
          if (wasSeekAnchor && mse.lastSeekTarget > 0) mse.seekingAnchorLoaded = true;
          mse.readySegs.set(nextSeq, { buf: new Uint8Array(ab), wasSeekAnchor });
          const curAnchor = mse.lastSeekTarget >= 0 ? mse.lastSeekTarget : (v.currentTime || 0);
          const curStartIdx = findSegIndexAtTime(mse.segStarts, mse.segEnds, curAnchor);
          flushReadyMseSegs(myMseGen, curStartIdx, curAnchor + mse.lookaheadSec);
          pumpMse(myMseGen);
        })
        .catch(err => {
          if (mse.gen !== myMseGen) return;
          const pendingTid = mse.retryTimers.get(nextSeq);
          if (pendingTid) { clearTimeout(pendingTid); mse.retryTimers.delete(nextSeq); }
          if (err && err.name === 'AbortError') {
            mse.fetchingSeqs.delete(nextSeq);
            if (mse.fetchingSeqs.size === 0) mse.inFlightSeq = -1;
            return;
          }
          const errStatus = err && typeof err.status === 'number' ? err.status : 0;
          const isFatalCodecErr = errStatus === 415 || errStatus === 422;
          if (!isFatalCodecErr && attempt < 4 && !ctrl.signal.aborted) {
            const waitMs = retryDelaysMs[attempt] || 1600;
            const tid = setTimeout(() => {
              mse.retryTimers.delete(nextSeq);
              if (mse.gen === myMseGen && !ctrl.signal.aborted && mse.fetchingSeqs.get(nextSeq) === ctrl) {
                fetchSegmentWithRetry(nextSeq, ctrl, attempt + 1);
              }
            }, waitMs);
            mse.retryTimers.set(nextSeq, tid);
            return;
          }
          mse.fetchingSeqs.delete(nextSeq);
          if (mse.fetchingSeqs.size === 0) mse.inFlightSeq = -1;
          if (vlc.playbackMode === 'Remux' && !vlc.useCompatVideo && (isFatalCodecErr || !mse.hasRenderedFirstSeg)) {
            requestPlanAndStart(v.currentTime || 0, true, true);
          }
        });
    }

    for (const nextSeq of toFetch) {
      mse.inFlightSeq = nextSeq;
      const ctrl = new AbortController();
      mse.fetchingSeqs.set(nextSeq, ctrl);
      mse.fetchAbort = ctrl;
      fetchSegmentWithRetry(nextSeq, ctrl, 0);
    }
  }

  function pickSupportedMimeCodec(preferred, hasAudio) {
    if (typeof window.MediaSource !== 'function' || typeof window.MediaSource.isTypeSupported !== 'function') {
      return preferred;
    }
    if (preferred && MediaSource.isTypeSupported(preferred)) return preferred;
    const audioSuffix = hasAudio ? ',mp4a.40.2' : '';
    const isHevc = preferred && (preferred.indexOf('hvc1.') !== -1 || preferred.indexOf('hev1.') !== -1);
    const isVp9 = preferred && preferred.indexOf('vp09.') !== -1;
    const isAv1 = preferred && preferred.indexOf('av01.') !== -1;
    let candidates;
    if (isHevc) {
      const swapped = preferred.indexOf('hvc1.') !== -1
        ? preferred.replace('hvc1.', 'hev1.')
        : preferred.replace('hev1.', 'hvc1.');
      candidates = [
        swapped,
        'video/mp4; codecs="hvc1.2.4.L150.B0' + audioSuffix + '"',
        'video/mp4; codecs="hev1.2.4.L150.B0' + audioSuffix + '"',
        'video/mp4; codecs="hvc1.2.4.L120.B0' + audioSuffix + '"',
        'video/mp4; codecs="hev1.2.4.L120.B0' + audioSuffix + '"',
        'video/mp4; codecs="hvc1.1.6.L150.90' + audioSuffix + '"',
        'video/mp4; codecs="hvc1.1.6.L120.90' + audioSuffix + '"',
        'video/mp4; codecs="hev1.1.6.L120.90' + audioSuffix + '"',
      ];
    } else if (isVp9) {
      candidates = [
        'video/mp4; codecs="vp09.00.41.08' + audioSuffix + '"',
        'video/mp4; codecs="vp09.02.41.10' + audioSuffix + '"',
      ];
    } else if (isAv1) {
      candidates = [
        'video/mp4; codecs="av01.0.08M.08' + audioSuffix + '"',
        'video/mp4; codecs="av01.0.08M.10' + audioSuffix + '"',
      ];
    } else {
      candidates = [
        'video/mp4; codecs="avc1.640028' + audioSuffix + '"',
        'video/mp4; codecs="avc1.42E01E' + audioSuffix + '"',
      ];
    }
    return candidates.find(c => MediaSource.isTypeSupported(c)) || preferred || candidates[0];
  }

  function installMsePumpTimer(myMseGen) {
    mse.pumpTimer = setInterval(() => {
      if (mse.gen !== myMseGen || vlc.gen !== myVlcGen) {
        clearInterval(mse.pumpTimer);
        return;
      }
      if (vlc.backend === 'mse' && vlc.wantPlay && !v.paused && v.readyState <= 2) {
        if (!snapToNearestBufferedWindow(v.currentTime || 0, 2.5, true)) {
          if (!vlc.trackSwitching && !isTimeBuffered(v.currentTime || 0)) {
            if (!mse.stallSince) mse.stallSince = Date.now();
            else if (Date.now() - mse.stallSince > 450) setPlayerLoading(true, '');
          } else {
            mse.stallSince = 0;
            setPlayerLoading(false);
          }
        } else {
          mse.stallSince = 0;
          setPlayerLoading(false);
        }
      } else {
        mse.stallSince = 0;
        if (mse.hasRenderedFirstSeg || v.readyState >= 3) setPlayerLoading(false);
      }
      pumpMse(myMseGen);
    }, 220);
  }

  function startMsePlayback(plan, resumeSec, prewarm) {
    stopMseEngine();
    stopCompanionAudio();
    mse.gen++;
    const myMseGen = mse.gen;
    vlc.backend = 'mse';
    vlc.playbackMode = plan.mode;
    vlc.mode = 'native';
    vlc.videoBaseSec = 0;
    vlc.currentPlan = plan;
    v.muted = vlc.userMuted;
    v.playbackRate = vlc.speed || 1;
    applyAudioGain(v, vlc.boost);

    const hasAudio = (plan.selectedAudioOrdinal != null && plan.selectedAudioOrdinal >= 0);
    const isRemoteDevice = state.activeDeviceId !== 'phone';
    const clampedResume = Math.max(0, resumeSec || 0);
    mse.mimeCodec = pickSupportedMimeCodec(plan.mimeCodec, hasAudio);
    mse.segStarts = Array.isArray(plan.segStartsSec) ? plan.segStartsSec : [];
    mse.segEnds = Array.isArray(plan.segEndsSec) ? plan.segEndsSec : [];
    mse.durationSec = (plan.durationMs || 0) / 1000.0;
    mse.segBaseUrl = plan.segBaseUrl;
    mse.isRemote = isRemoteDevice;
    mse.lookaheadSec = plan.mode === 'Transcode'
      ? (isRemoteDevice ? 18 : 14)
      : (isRemoteDevice ? 32 : 24);
    mse.maxConcurrent = plan.mode === 'Transcode' ? 1 : 2;
    mse.videoEl = v;
    mse.itemPath = item.path;
    mse.lastSeekTarget = clampedResume;
    const startSeq = findSegIndexAtTime(mse.segStarts, mse.segEnds, clampedResume);
    mse.seekingAnchorLoaded = false;
    if (prewarm && prewarm.prewarmedSegs && prewarm.prewarmedSegs.size > 0) {
      for (const [pSeq, pBuf] of prewarm.prewarmedSegs.entries()) {
        const isAnchor = pSeq === startSeq;
        if (isAnchor && clampedResume > 0) mse.seekingAnchorLoaded = true;
        mse.readySegs.set(pSeq, { buf: pBuf, wasSeekAnchor: isAnchor });
      }
    }

    const ms = new MediaSource();
    mse.ms = ms;
    mse.objectUrl = URL.createObjectURL(ms);

    ms.addEventListener('sourceopen', () => {
      if (mse.gen !== myMseGen || vlc.gen !== myVlcGen) return;
      if (mse.durationSec > 0 && isFinite(mse.durationSec)) {
        try { ms.duration = mse.durationSec; } catch (_) {}
      }
      let sb;
      try {
        sb = ms.addSourceBuffer(mse.mimeCodec);
        sb.mode = 'segments';
      } catch (_) {
        if (plan.mode === 'Remux') {
          requestPlanAndStart(clampedResume, true, true);
        } else {
          startLegacyDirectOrCompat(clampedResume);
        }
        return;
      }
      mse.sb = sb;
      sb.addEventListener('updateend', () => {
        if (mse.gen !== myMseGen) return;
        const finished = mse.queue.shift();
        mse.appending = false;
        if (finished && finished.onDone) finished.onDone();
        drainMseQueue(myMseGen);
        pumpMse(myMseGen);
      });

      const handleInitBytes = initBuf => {
        enqueueMseOp({
          type: 'buf',
          buf: initBuf,
          onDone: () => {
            if (mse.gen !== myMseGen) return;
            if (clampedResume > 0.05) {
              try { v.currentTime = clampedResume; } catch (_) {}
            }
            pumpMse(myMseGen);
            installMsePumpTimer(myMseGen);
          },
        }, myMseGen);
      };

      if (prewarm && prewarm.initBuf) {
        handleInitBytes(prewarm.initBuf);
        return;
      }

      const initAbort = new AbortController();
      mse.fetchAbort = initAbort;
      const initReqUrl = plan.initUrl + (startSeq > 0 ? ('&startSeq=' + startSeq) : '');
      fetch(initReqUrl, { signal: initAbort.signal })
        .then(r => {
          if (!r.ok) throw new Error('Init HTTP ' + r.status);
          return r.arrayBuffer();
        })
        .then(ab => {
          if (mse.gen !== myMseGen || vlc.gen !== myVlcGen || initAbort.signal.aborted) return;
          mse.fetchAbort = null;
          handleInitBytes(new Uint8Array(ab));
        })
        .catch(err => {
          if (mse.gen !== myMseGen || (err && err.name === 'AbortError')) return;
          if (plan.mode === 'Remux') {
            requestPlanAndStart(clampedResume, true, true);
          } else {
            startLegacyDirectOrCompat(clampedResume);
          }
        });
    }, { once: true });

    v.src = mse.objectUrl;
    if (vlc.wantPlay) {
      v.play().catch(err => {
        if (err && err.name === 'NotAllowedError') showTapToPlay();
      });
    }
  }

  function startNativeHlsPlayback(plan, resumeSec) {
    stopMseEngine();
    stopCompanionAudio();
    vlc.backend = 'hls';
    vlc.playbackMode = plan.mode;
    vlc.mode = 'native';
    vlc.videoBaseSec = 0;
    vlc.currentPlan = plan;
    v.muted = vlc.userMuted;
    v.playbackRate = vlc.speed || 1;
    applyAudioGain(v, vlc.boost);
    v.src = plan.hlsUrl + (vlc.audioDelayMs ? ('&delayMs=' + vlc.audioDelayMs) : '');
    if (resumeSec > 0.05) {
      const onMeta = () => {
        v.removeEventListener('loadedmetadata', onMeta);
        try { v.currentTime = resumeSec; } catch (_) {}
      };
      v.addEventListener('loadedmetadata', onMeta);
    }
    if (vlc.wantPlay) {
      v.play().catch(() => {
        showTapToPlay();
      });
    }
  }

  function startDirectPlay(plan, resumeSec) {
    stopMseEngine();
    stopCompanionAudio();
    vlc.backend = 'direct';
    vlc.playbackMode = 'DirectPlay';
    vlc.mode = 'native';
    vlc.videoBaseSec = 0;
    vlc.currentPlan = plan;
    v.muted = vlc.userMuted;
    v.playbackRate = vlc.speed || 1;
    applyAudioGain(v, vlc.boost);
    v.src = plan.streamUrl || url;
    if (resumeSec > 0.05) {
      const onMeta = () => {
        v.removeEventListener('loadedmetadata', onMeta);
        try { v.currentTime = resumeSec; } catch (_) {}
      };
      v.addEventListener('loadedmetadata', onMeta);
    }
    if (vlc.wantPlay) {
      v.play().catch(() => {
        showTapToPlay();
      });
    }
  }

  function startLegacyDirectOrCompat(resumeSec) {
    stopMseEngine();
    vlc.backend = 'direct';
    vlc.mode = 'native';
    vlc.videoBaseSec = 0;
    v.src = url;
    if (resumeSec > 0.05) {
      const onMeta = () => {
        v.removeEventListener('loadedmetadata', onMeta);
        try { v.currentTime = resumeSec; } catch (_) {}
      };
      v.addEventListener('loadedmetadata', onMeta);
    }
    if (vlc.wantPlay) v.play().catch(() => showTapToPlay());
  }

  function showTapToPlay() {
    setPlayerLoading(false);
    if (player.querySelector('.vlc-center-btn')) return;
    const btn = document.createElement('button');
    btn.className = 'vlc-center-btn';
    btn.textContent = 'Tap to Play with Sound';
    btn.onclick = () => {
      btn.remove();
      vlc.wantPlay = true;
      v.play().catch(() => {});
    };
    player.appendChild(btn);
  }

  function vlcSeekTo(targetSec) {
    const dur = effectiveDuration();
    const clamped = Math.max(0, dur > 0 ? Math.min(dur - 0.1, targetSec) : targetSec);
    if (vlc.backend === 'mse' && mse.ms) {
      mse.lastSeekTarget = clamped;
      mse.seekingAnchorLoaded = false;
      try { v.currentTime = clamped; } catch (_) {}
      if (isTimeBuffered(clamped)) {
        mse.lastSeekTarget = -1;
        return;
      }
      if (mse.fetchAbort) {
        try { mse.fetchAbort.abort(); } catch (_) {}
        mse.fetchAbort = null;
      }
      const newStartIdx = findSegIndexAtTime(mse.segStarts, mse.segEnds, clamped);
      for (const [seq, ctrl] of mse.fetchingSeqs.entries()) {
        if (seq < newStartIdx || seq > newStartIdx + 3) {
          try { ctrl.abort(); } catch (_) {}
          mse.fetchingSeqs.delete(seq);
          const pendingTid = mse.retryTimers.get(seq);
          if (pendingTid) { clearTimeout(pendingTid); mse.retryTimers.delete(seq); }
        }
      }
      for (const seq of mse.readySegs.keys()) {
        if (seq < newStartIdx || seq > newStartIdx + 5) {
          mse.readySegs.delete(seq);
        }
      }
      mse.inFlightSeq = mse.fetchingSeqs.size > 0 ? newStartIdx : -1;
      mse.queue = mse.queue.filter(op => op.type === 'remove');
      const curMseGen = mse.gen;
      pumpMse(curMseGen);
    } else {
      try { v.currentTime = clamped; } catch (_) {}
    }
  }
  vlc.seekFn = vlcSeekTo;

  function togglePlay() {
    if (!vlc.wantPlay || (v.paused && !pcm.holdingVideo)) {
      vlc.wantPlay = true;
      el('vlcPlayBtn').innerHTML = SVG_PAUSE;
      if (vlc.backend === 'pcm-legacy' && vlc.mode !== 'native' && supportsWebAudioPcm()) {
        if (!pcm.startedAudio) {
          const tr = vlc.activeTrack || vlc.tracks.find(t => t.index === Number(vlc.mode.split(':')[1]));
          startCompanionStream(tr || Number(vlc.mode.split(':')[1]), v, item.path, '');
        } else {
          if (pcm.ctx && pcm.ctx.state === 'suspended') pcm.ctx.resume().catch(() => {});
          pcm.lastRafCtx = pcm.ctx ? pcm.ctx.currentTime : 0;
          pcm.holdingVideo = false;
          v.play().catch(() => {});
          scheduleQueuedPcm();
        }
      } else {
        v.play().catch(() => {});
      }
      showOsd('Play');
    } else {
      vlc.wantPlay = false;
      pcm.holdingVideo = false;
      el('vlcPlayBtn').innerHTML = SVG_PLAY;
      v.pause();
      if (pcm.ctx && pcm.ctx.state === 'running') pcm.ctx.suspend().catch(() => {});
      showOsd('Paused');
    }
    wakeHud();
  }
  el('vlcPlayBtn').onclick = togglePlay;
  el('vlcBack10Btn').onclick = () => { vlcSeekTo((v.currentTime || 0) - 10); showOsd('-10s'); wakeHud(); };
  el('vlcFwd10Btn').onclick = () => { vlcSeekTo((v.currentTime || 0) + 10); showOsd('+10s'); wakeHud(); };
  el('vlcCloseBtn').onclick = () => el('modalClose').click();

  el('vlcFsBtn').onclick = () => {
    if (document.fullscreenElement) document.exitFullscreen().catch(() => {});
    else if (player.requestFullscreen) player.requestFullscreen().catch(() => {});
  };

  let clickTimer = null;
  el('vlcGesture').onclick = e => {
    if (vlc.openMenu) { closeMenus(); return; }
    if (clickTimer) {
      clearTimeout(clickTimer);
      clickTimer = null;
      const rect = player.getBoundingClientRect();
      const relX = (e.clientX - rect.left) / rect.width;
      if (relX < 0.3) {
        vlcSeekTo((v.currentTime || 0) - 10);
        showOsd('-10s');
      } else if (relX > 0.7) {
        vlcSeekTo((v.currentTime || 0) + 10);
        showOsd('+10s');
      } else {
        el('vlcFsBtn').click();
      }
      wakeHud();
      return;
    }
    clickTimer = setTimeout(() => {
      clickTimer = null;
      togglePlay();
    }, 210);
  };

  let lastVol = 1.0;
  function syncVolumeUi() {
    const vol = v.volume;
    const isMuted = vlc.userMuted || vol === 0;
    el('vlcMuteBtn').innerHTML = isMuted ? SVG_MUTE : SVG_VOL;
    el('vlcVolRange').value = isMuted ? 0 : vol;
    if (vlc.backend === 'pcm-legacy' && vlc.mode !== 'native') {
      syncPcmGain();
      ca.muted = isMuted;
      ca.volume = vol;
    } else {
      v.muted = isMuted;
    }
  }
  el('vlcMuteBtn').onclick = () => {
    vlc.userMuted = !vlc.userMuted;
    if (!vlc.userMuted && v.volume === 0) v.volume = lastVol || 1.0;
    syncVolumeUi();
    showOsd(vlc.userMuted ? 'Muted' : 'Unmuted');
  };
  el('vlcVolRange').oninput = e => {
    const val = Number(e.target.value);
    if (val > 0) lastVol = val;
    vlc.userMuted = val === 0;
    v.volume = val;
    syncVolumeUi();
  };

  function setBoost(g) {
    vlc.boost = g;
    el('audioBoostBtn').textContent = g + 'x Vol';
    el('vlcBoostChips').querySelectorAll('.vlc-chip').forEach(c => {
      c.classList.toggle('active', Number(c.dataset.boost) === g);
    });
    if (vlc.backend === 'pcm-legacy' && vlc.mode !== 'native') {
      syncPcmGain();
      if (!supportsWebAudioPcm()) applyAudioGain(ca, g);
    } else {
      applyAudioGain(v, g);
    }
    showOsd('Volume: ' + Math.round(g * 100) + '%');
  }
  el('audioBoostBtn').onclick = () => setBoost(vlc.boost === 1 ? 2 : (vlc.boost === 2 ? 3 : 1));
  el('vlcBoostChips').onclick = e => {
    const b = e.target.closest('.vlc-chip');
    if (b) setBoost(Number(b.dataset.boost));
  };

  function adjustAudioDelay(delta) {
    vlc.audioDelayMs = Math.max(-2000, Math.min(2000, vlc.audioDelayMs + delta));
    el('vlcAudioDelayVal').textContent = (vlc.audioDelayMs > 0 ? '+' : '') + vlc.audioDelayMs + 'ms';
    if (vlc.backend === 'mse' && vlc.currentPlan) {
      clearTimeout(vlc.audioDelayTimer);
      vlc.audioDelayTimer = setTimeout(() => {
        vlc.audioDelayTimer = null;
        if (vlc.gen !== myVlcGen || vlc.itemPath !== item.path) return;
        performWarmMseSwap(vlc.currentPlan, null);
      }, 240);
    } else if (vlc.backend === 'hls' && vlc.currentPlan) {
      startNativeHlsPlayback(vlc.currentPlan, v.currentTime || 0);
    } else if (vlc.backend === 'pcm-legacy' && vlc.mode !== 'native') {
      const tr = vlc.activeTrack || vlc.tracks.find(t => t.index === Number(vlc.mode.split(':')[1]));
      startCompanionStream(tr || Number(vlc.mode.split(':')[1]), v, item.path, el('vlcAudioBadge').textContent);
    } else if (vlc.backend === 'direct' && vlc.audioDelayMs !== 0 && caps.mseSupported) {
      requestPlanAndStart(v.currentTime || 0, false, true);
    }
    showOsd('Audio Delay: ' + vlc.audioDelayMs + 'ms');
  }
  el('vlcAudioDelayMinus').onclick = () => adjustAudioDelay(-100);
  el('vlcAudioDelayPlus').onclick = () => adjustAudioDelay(100);

  el('vlcCopyUrlBtn').onclick = () => {
    const absUrl = location.origin + url;
    if (navigator.clipboard) navigator.clipboard.writeText(absUrl).catch(() => {});
    showOsd('Stream URL Copied');
  };

  function applyVideoTransform(targetEl) {
    const vid = targetEl || v;
    if (!vid) return;
    const ar = vlc.aspect;
    const ratios = { '16:9': 16 / 9, '4:3': 4 / 3, '21:9': 21 / 9 };
    if (ratios[ar]) {
      const cw = wrap.clientWidth || 960;
      const ch = wrap.clientHeight || 540;
      const r = ratios[ar];
      if (cw / ch > r) {
        vid.style.height = ch + 'px';
        vid.style.width = Math.round(ch * r) + 'px';
      } else {
        vid.style.width = cw + 'px';
        vid.style.height = Math.round(cw / r) + 'px';
      }
      vid.style.objectFit = 'fill';
    } else {
      vid.style.width = '100%';
      vid.style.height = '100%';
      vid.style.objectFit = ar === 'fill' ? 'cover' : (ar === 'stretch' ? 'fill' : 'contain');
    }
    wrap.style.transform = 'scale(' + vlc.zoom + ') rotate(' + vlc.rotate + 'deg)';
    vid.style.filter = 'brightness(' + vlc.brightness + '%) contrast(' + vlc.contrast + '%)';
  }
  const onWindowResize = () => applyVideoTransform(v);
  vlc.onResize = onWindowResize;
  window.addEventListener('resize', onWindowResize);

  el('vlcAspectChips').onclick = e => {
    const b = e.target.closest('.vlc-chip');
    if (!b) return;
    vlc.aspect = b.dataset.ar;
    el('vlcAspectChips').querySelectorAll('.vlc-chip').forEach(c => c.classList.toggle('active', c === b));
    applyVideoTransform();
    showOsd('Aspect: ' + b.textContent);
  };
  el('vlcZoomChips').onclick = e => {
    const b = e.target.closest('.vlc-chip');
    if (!b) return;
    vlc.zoom = Number(b.dataset.z);
    el('vlcZoomChips').querySelectorAll('.vlc-chip').forEach(c => c.classList.toggle('active', c === b));
    applyVideoTransform();
    showOsd('Zoom: ' + vlc.zoom + 'x');
  };
  el('vlcRotateBtn').onclick = () => {
    vlc.rotate = (vlc.rotate + 90) % 360;
    el('vlcRotateBtn').textContent = vlc.rotate + '°';
    applyVideoTransform();
    showOsd('Rotate: ' + vlc.rotate + '°');
  };
  el('vlcBrightRange').oninput = e => { vlc.brightness = Number(e.target.value); applyVideoTransform(); };
  el('vlcContrastRange').oninput = e => { vlc.contrast = Number(e.target.value); applyVideoTransform(); };

  el('vlcSpeedChips').onclick = e => {
    const b = e.target.closest('.vlc-chip');
    if (!b) return;
    vlc.speed = Number(b.dataset.sp);
    v.playbackRate = vlc.speed;
    if (vlc.backend === 'pcm-legacy' && vlc.mode !== 'native') {
      ca.playbackRate = vlc.speed;
      if (pcm.startedAudio) {
        const rate = vlc.speed * pcm.rateFactor;
        pcm.activeSources.forEach(s => { s.playbackRate.value = rate; });
      }
    }
    el('vlcSpeedMenuBtn').textContent = vlc.speed + 'x';
    el('vlcSpeedChips').querySelectorAll('.vlc-chip').forEach(c => c.classList.toggle('active', c === b));
    showOsd('Speed: ' + vlc.speed + 'x');
  };
  el('vlcLoopBtn').onclick = () => {
    vlc.loop = !vlc.loop;
    v.loop = vlc.loop;
    el('vlcLoopBtn').textContent = vlc.loop ? 'On' : 'Off';
    el('vlcLoopBtn').classList.toggle('active', vlc.loop);
  };
  el('vlcAutoNextBtn').onclick = () => {
    vlc.autoNext = !vlc.autoNext;
    localStorage.setItem('servy_autonext', String(vlc.autoNext));
    el('vlcAutoNextBtn').textContent = vlc.autoNext ? 'On' : 'Off';
    el('vlcAutoNextBtn').classList.toggle('active', vlc.autoNext);
  };

  el('vlcSubSizeChips').onclick = e => {
    const b = e.target.closest('.vlc-chip');
    if (!b) return;
    vlc.subSize = b.dataset.sz;
    localStorage.setItem('servy_subsize', vlc.subSize);
    subEl.className = 'vlc-sub ' + vlc.subSize + (vlc.activeSubId === 'off' ? ' hidden' : '');
    el('vlcSubSizeChips').querySelectorAll('.vlc-chip').forEach(c => c.classList.toggle('active', c === b));
  };
  el('vlcSubDelayMinus').onclick = () => {
    vlc.subDelaySec = Math.round((vlc.subDelaySec - 0.5) * 10) / 10;
    el('vlcSubDelayVal').textContent = (vlc.subDelaySec > 0 ? '+' : '') + vlc.subDelaySec.toFixed(1) + 's';
    renderActiveSubtitleCue();
  };
  el('vlcSubDelayPlus').onclick = () => {
    vlc.subDelaySec = Math.round((vlc.subDelaySec + 0.5) * 10) / 10;
    el('vlcSubDelayVal').textContent = (vlc.subDelaySec > 0 ? '+' : '') + vlc.subDelaySec.toFixed(1) + 's';
    renderActiveSubtitleCue();
  };

  function renderActiveSubtitleCue() {
    if (vlc.activeSubId === 'off' || !vlc.cues.length) {
      subEl.classList.add('hidden');
      subEl.textContent = '';
      return;
    }
    const t = (vlc.videoBaseSec + (v.currentTime || 0)) - vlc.subDelaySec;
    const hit = vlc.cues.find(c => t >= c.start && t <= c.end);
    if (hit) {
      subEl.textContent = hit.text;
      subEl.className = 'vlc-sub ' + vlc.subSize;
    } else {
      subEl.classList.add('hidden');
    }
  }

  function selectSubtitle(subId) {
    vlc.activeSubId = subId;
    el('vlcSubList').querySelectorAll('.vlc-opt').forEach(o => {
      o.classList.toggle('selected', o.dataset.subId === subId);
    });
    if (subId === 'off') {
      vlc.cues = [];
      subEl.classList.add('hidden');
      el('vlcSubMenuBtn').classList.remove('active');
      showOsd('Subtitles: Off');
      return;
    }
    const sub = vlc.subtitles.find(s => s.id === subId);
    if (!sub) return;
    const q = sub.isExternal
      ? apiUrl('/subtitles?path=' + encodeURIComponent(item.path) + '&subPath=' + encodeURIComponent(sub.path))
      : apiUrl('/subtitles?path=' + encodeURIComponent(item.path) + '&track=' + sub.trackNumber);
    showOsd('Loading Subtitles...');
    fetch(q)
      .then(r => r.ok ? r.text() : '')
      .then(txt => {
        if (vlc.itemPath !== item.path) return;
        vlc.cues = parseWebVtt(txt);
        el('vlcSubMenuBtn').classList.add('active');
        renderActiveSubtitleCue();
        showOsd(vlc.cues.length ? ('Subtitles: ' + sub.label) : 'No timed cues found');
      })
      .catch(() => {});
  }

  const seekWrap = el('vlcSeekWrap');
  let scrubbing = false;
  let scrubPendingSec = -1;
  let scrubLastCommitSec = -1;
  let scrubSeekTimer = null;
  function commitScrubSeek(sec) {
    if (sec < 0) return;
    scrubLastCommitSec = sec;
    vlcSeekTo(sec);
  }
  function updateSeekFromClientX(clientX, isDragging, commitImmediate) {
    const rect = seekWrap.getBoundingClientRect();
    const frac = Math.max(0, Math.min(1, (clientX - rect.left) / rect.width));
    const dur = effectiveDuration();
    const sec = frac * dur;
    el('vlcSeekTip').textContent = fmtTime(sec);
    el('vlcSeekTip').style.left = (frac * 100) + '%';
    el('vlcSeekTip').classList.remove('hidden');
    if (isDragging && dur > 0) {
      el('vlcSeekFill').style.width = (frac * 100) + '%';
      el('vlcSeekThumb').style.left = (frac * 100) + '%';
      scrubPendingSec = sec;
      if (commitImmediate) {
        if (scrubSeekTimer) { clearTimeout(scrubSeekTimer); scrubSeekTimer = null; }
        commitScrubSeek(sec);
      } else if (!scrubSeekTimer) {
        scrubSeekTimer = setTimeout(() => {
          scrubSeekTimer = null;
          if (scrubbing && scrubPendingSec >= 0) commitScrubSeek(scrubPendingSec);
        }, 120);
      }
    }
  }
  seekWrap.onmousemove = e => updateSeekFromClientX(e.clientX, scrubbing, false);
  seekWrap.onmouseleave = () => { if (!scrubbing) el('vlcSeekTip').classList.add('hidden'); };
  seekWrap.onmousedown = e => {
    scrubbing = true;
    scrubPendingSec = -1;
    scrubLastCommitSec = -1;
    updateSeekFromClientX(e.clientX, true, true);
    const onMove = ev => updateSeekFromClientX(ev.clientX, true, false);
    const onUp = () => {
      scrubbing = false;
      el('vlcSeekTip').classList.add('hidden');
      if (scrubSeekTimer) { clearTimeout(scrubSeekTimer); scrubSeekTimer = null; }
      if (scrubPendingSec >= 0 && Math.abs(scrubPendingSec - scrubLastCommitSec) > 0.05) {
        commitScrubSeek(scrubPendingSec);
      }
      window.removeEventListener('mousemove', onMove);
      window.removeEventListener('mouseup', onUp);
    };
    window.addEventListener('mousemove', onMove);
    window.addEventListener('mouseup', onUp);
  };
  seekWrap.ontouchstart = e => {
    if (!e.touches[0]) return;
    scrubbing = true;
    scrubPendingSec = -1;
    scrubLastCommitSec = -1;
    updateSeekFromClientX(e.touches[0].clientX, true, true);
    const onTouchMove = ev => { if (ev.touches[0]) updateSeekFromClientX(ev.touches[0].clientX, true, false); };
    const onTouchEnd = () => {
      scrubbing = false;
      el('vlcSeekTip').classList.add('hidden');
      if (scrubSeekTimer) { clearTimeout(scrubSeekTimer); scrubSeekTimer = null; }
      if (scrubPendingSec >= 0 && Math.abs(scrubPendingSec - scrubLastCommitSec) > 0.05) {
        commitScrubSeek(scrubPendingSec);
      }
      window.removeEventListener('touchmove', onTouchMove);
      window.removeEventListener('touchend', onTouchEnd);
      window.removeEventListener('touchcancel', onTouchEnd);
    };
    window.addEventListener('touchmove', onTouchMove, { passive: true });
    window.addEventListener('touchend', onTouchEnd);
    window.addEventListener('touchcancel', onTouchEnd);
  };

  function updateBufferedBar() {
    const dur = effectiveDuration();
    if (!dur || !v.buffered || !v.buffered.length) return;
    const cur = v.currentTime || 0;
    let bufEnd = 0;
    for (let i = 0; i < v.buffered.length; i++) {
      const s = v.buffered.start(i);
      const e = v.buffered.end(i);
      if (cur >= s - 1 && cur <= e + 0.5) {
        bufEnd = e;
        break;
      }
      if (e > bufEnd) bufEnd = e;
    }
    el('vlcSeekBuf').style.width = Math.min(100, (bufEnd / dur) * 100) + '%';
  }

  function attachVideoListeners(targetV) {
    targetV.addEventListener('play', () => {
      if (targetV !== v || pcm.holdingVideo) return;
      vlc.wantPlay = true;
      el('vlcPlayBtn').innerHTML = SVG_PAUSE;
      wakeHud();
      if (vlc.backend === 'pcm-legacy' && vlc.mode !== 'native') {
        if (supportsWebAudioPcm()) {
          if (!pcm.startedAudio) {
            const tr = vlc.activeTrack || vlc.tracks.find(t => t.index === Number(vlc.mode.split(':')[1]));
            startCompanionStream(tr || Number(vlc.mode.split(':')[1]), v, item.path, '');
          } else {
            if (pcm.ctx && pcm.ctx.state === 'suspended') pcm.ctx.resume().catch(() => {});
            pcm.lastRafCtx = pcm.ctx ? pcm.ctx.currentTime : 0;
            scheduleQueuedPcm();
          }
        } else {
          if (!ca.src) {
            const tr = vlc.activeTrack || vlc.tracks.find(t => t.index === Number(vlc.mode.split(':')[1]));
            startCompanionStream(tr || Number(vlc.mode.split(':')[1]), v, item.path, '');
          } else {
            ca.play().catch(() => {});
          }
        }
      }
    });
    targetV.addEventListener('pause', () => {
      if (targetV !== v || pcm.holdingVideo) return;
      el('vlcPlayBtn').innerHTML = SVG_PLAY;
      player.classList.remove('idle');
      persistCurrentPlaybackProgress(true, false, false);
      if (vlc.backend === 'pcm-legacy' && vlc.mode !== 'native') {
        if (supportsWebAudioPcm()) {
          if (pcm.ctx && pcm.ctx.state === 'running') pcm.ctx.suspend().catch(() => {});
        } else {
          ca.pause();
        }
      }
    });
    targetV.addEventListener('waiting', () => {
      if (targetV !== v) return;
      if (vlc.backend === 'mse' && mse.sb) {
        const cur = v.currentTime || 0;
        if (snapToNearestBufferedWindow(cur, 2.5, true)) {
          return;
        }
        pumpMse(mse.gen);
      } else if (vlc.backend === 'pcm-legacy' && vlc.mode !== 'native') {
        if (supportsWebAudioPcm()) {
          if (pcm.ctx && pcm.ctx.state === 'running') pcm.ctx.suspend().catch(() => {});
        } else {
          ca.pause();
        }
      }
    });
    targetV.addEventListener('canplay', () => {
      if (targetV !== v) return;
      setPlayerLoading(false);
      if (vlc.backend === 'mse') mse.stallSince = 0;
    });
    targetV.addEventListener('playing', () => {
      if (targetV !== v) return;
      setPlayerLoading(false);
      if (vlc.backend === 'mse') mse.stallSince = 0;
      if (vlc.backend === 'pcm-legacy' && vlc.mode !== 'native') {
        if (supportsWebAudioPcm()) {
          if (pcm.startedAudio && !pcm.holdingVideo && pcm.ctx && pcm.ctx.state === 'suspended') {
            pcm.ctx.resume().catch(() => {});
            pcm.lastRafCtx = pcm.ctx.currentTime;
            scheduleQueuedPcm();
          }
        } else {
          ca.play().catch(() => {});
        }
      }
    });
    targetV.addEventListener('seeking', () => {
      if (targetV !== v) return;
      if (vlc.backend === 'mse') {
        pumpMse(mse.gen);
      } else if (vlc.backend === 'pcm-legacy' && vlc.mode !== 'native' && supportsWebAudioPcm()) {
        clearPcmNodesAndQueue(true);
      }
    });
    targetV.addEventListener('seeked', () => {
      if (targetV !== v) return;
      if ((vlc.videoBaseSec + (v.currentTime || 0)) >= 5) vlc.pendingResumeSec = 0;
      persistCurrentPlaybackProgress(true, false, false);
      syncNextUpOverlay(vlc.videoBaseSec + (v.currentTime || 0), effectiveDuration());
      if (vlc.backend === 'mse') {
        pumpMse(mse.gen);
      } else if (vlc.backend === 'pcm-legacy' && vlc.mode !== 'native') {
        const tr = vlc.activeTrack || vlc.tracks.find(t => t.index === Number(vlc.mode.split(':')[1]));
        startCompanionStream(tr || Number(vlc.mode.split(':')[1]), v, item.path, '');
      }
    });
    targetV.addEventListener('ended', () => {
      if (targetV !== v) return;
      persistCurrentPlaybackProgress(true, true, false);
      vlc.flushProgressFn = null;
      stopMseEngine();
      stopCompanionAudio();
      const nextVidIdx = findNextVideoIndex(state.previewIdx);
      if (vlc.autoNext && !vlc.loop && !vlc.nextUpCancelled && nextVidIdx >= 0) {
        showPreviewAt(nextVidIdx);
      }
    });
    targetV.addEventListener('progress', () => {
      if (targetV === v) updateBufferedBar();
    });

    targetV.addEventListener('timeupdate', () => {
      if (targetV !== v) return;
      const dur = effectiveDuration();
      const cur = vlc.videoBaseSec + (v.currentTime || 0);
      el('vlcTimeText').textContent = fmtTime(cur) + ' / ' + fmtTime(dur);
      if (!scrubbing && dur > 0) {
        const pct = Math.min(100, (cur / dur) * 100);
        el('vlcSeekFill').style.width = pct + '%';
        el('vlcSeekThumb').style.left = pct + '%';
      }
      updateBufferedBar();
      renderActiveSubtitleCue();
      persistCurrentPlaybackProgress(false, false, false);
      syncNextUpOverlay(cur, dur);

      if (vlc.backend === 'mse') {
        pumpMse(mse.gen);
      }

      if (!vlc.checkedNativeAudio && vlc.backend === 'direct' && !v.paused && (v.currentTime || 0) >= 0.45) {
        const hasDecoded = typeof v.webkitAudioDecodedByteCount === 'number'
          ? v.webkitAudioDecodedByteCount > 0
          : (typeof v.mozHasAudio === 'boolean' ? v.mozHasAudio : true);
        vlc.checkedNativeAudio = true;
        if (!hasDecoded && vlc.tracks.length > 0) {
          if (caps.mseSupported || caps.nativeHlsSupported) {
            requestPlanAndStart(v.currentTime || 0, false, true);
          } else {
            const decodable = vlc.tracks.find(t => t.serverDecodable && t.channels <= 2)
              || vlc.tracks.find(t => t.serverDecodable);
            if (decodable) {
              vlc.backend = 'pcm-legacy';
              startCompanionStream(decodable, v, item.path, 'Audio: ' + decodable.codecLabel + ' → Stereo');
            } else {
              showUnsupportedAudioBanner(vlc.tracks[0].codecLabel);
            }
          }
        }
      }

      if (vlc.backend === 'pcm-legacy' && vlc.mode !== 'native' && !supportsWebAudioPcm() && !v.paused && !ca.paused && ca.readyState >= 2) {
        const delaySec = vlc.audioDelayMs / 1000.0;
        const audioMoviePos = vlc.audioBaseSec + (ca.currentTime || 0) + delaySec;
        const signedDrift = cur - audioMoviePos;
        const absDrift = Math.abs(signedDrift);
        if (absDrift > 1.2 && Date.now() - vlc.lastSeekRestartAt > 2500) {
          const tr = vlc.activeTrack || vlc.tracks.find(t => t.index === Number(vlc.mode.split(':')[1]));
          startCompanionStream(tr || Number(vlc.mode.split(':')[1]), v, item.path, '');
        } else if (absDrift > 0.08) {
          const factor = signedDrift > 0 ? 1.04 : 0.96;
          const targetRate = (vlc.speed || 1) * factor;
          if (Math.abs(ca.playbackRate - targetRate) > 0.005) ca.playbackRate = targetRate;
        } else if (Math.abs(ca.playbackRate - (vlc.speed || 1)) > 0.005) {
          ca.playbackRate = vlc.speed || 1;
        }
      }
    });

    targetV.onerror = () => {
      if (targetV !== v || vlc.gen !== myVlcGen || vlc.itemPath !== item.path) return;
      if (vlc.backend === 'direct' && (caps.mseSupported || caps.nativeHlsSupported)) {
        requestPlanAndStart(v.currentTime || 0, false, false);
        return;
      }
      if (vlc.backend === 'mse' && vlc.playbackMode === 'Remux') {
        requestPlanAndStart(v.currentTime || 0, true, true);
        return;
      }
      if (!vlc.useCompatVideo) {
        stopMseEngine();
        vlc.useCompatVideo = true;
        vlc.backend = 'pcm-legacy';
        const startSec = Math.floor(v.currentTime || 0);
        vlc.videoBaseSec = startSec;
        showOsd('Compat Video Stream...');
        if (el('vlcResBadge')) {
          el('vlcResBadge').textContent = 'Compat WebM';
          el('vlcResBadge').classList.remove('hidden');
        }
        v.src = apiUrl('/video-compat?path=' + encodeURIComponent(item.path) + '&t=' + startSec);
        v.play().catch(() => {});
        if (vlc.tracks.length > 0 && vlc.mode === 'native') {
          const tr = vlc.tracks.find(t => t.serverDecodable && t.channels <= 2) || vlc.tracks.find(t => t.serverDecodable);
          if (tr) startCompanionStream(tr, v, item.path, 'Audio: ' + tr.codecLabel + ' → Stereo');
        }
        return;
      }
      resetVideoPlayer();
      const vlcDlFallback = apiUrl('/download?path=' + encodeURIComponent(item.path));
      el('modalStage').innerHTML = '<div class="stage-fallback"><p>Cannot decode this video format directly in browser.</p>' +
        '<a id="stageFallbackDl" class="modal-btn" href="' + vlcDlFallback + '" download="' + escHtml(item.name) + '">Download File</a></div>';
      if (el('stageFallbackDl')) el('stageFallbackDl').onclick = e => requestDownloadConfirm(item, vlcDlFallback, e);
    };
  }
  attachVideoListeners(v);

  function showUnsupportedAudioBanner(codecLabel) {
    const alertEl = el('vlcAlert');
    alertEl.innerHTML = '<span>Device decoder missing for <strong>' + escHtml(codecLabel) + '</strong>. Stream link works in Desktop VLC:</span>' +
      '<button id="vlcAlertCopy" class="vlc-alert-btn">Copy Stream URL</button>' +
      '<button id="vlcAlertDismiss" style="color:#ADB5BD;font-size:14px;">&times;</button>';
    alertEl.classList.remove('hidden');
    el('vlcAlertCopy').onclick = () => {
      if (navigator.clipboard) navigator.clipboard.writeText(location.origin + url).catch(() => {});
      showOsd('Stream URL Copied');
    };
    el('vlcAlertDismiss').onclick = () => alertEl.classList.add('hidden');
  }

  function renderTrackSelectors(tracks, selectedOrd) {
    const listEl = el('vlcAudioTrackList');
    if (!tracks.length) {
      listEl.innerHTML = '<button class="vlc-opt selected" data-ordinal="0"><span>Default Audio</span><span class="vlc-opt-tag">Auto</span></button>';
      return;
    }
    let listHtml = '';
    tracks.forEach((t, i) => {
      const chText = t.channels > 2 ? (t.channels + 'ch→2.0') : (t.channels === 1 ? 'Mono' : 'Stereo');
      const title = (t.name || ('Track ' + (i + 1))) + ' · ' + t.codecLabel + ' ' + t.channels + 'ch' + (t.language ? ' · ' + t.language.toUpperCase() : '');
      const isSelected = i === selectedOrd;
      const canPlay = t.serverDecodable || t.canCopyDirectly || t.browserNative;
      const tag = t.canCopyDirectly ? 'Direct Copy' : (canPlay ? chText + ' → AAC' : 'No Decoder');
      listHtml += '<button class="vlc-opt' + (isSelected ? ' selected' : '') + '" data-ordinal="' + i + '"' + (canPlay ? '' : ' disabled style="opacity:0.5;"') + '>' +
        '<span>' + escHtml(title) + '</span>' +
        '<span class="vlc-opt-tag' + (canPlay ? '' : ' warn') + '">' + escHtml(tag) + '</span></button>';
    });
    listEl.innerHTML = listHtml;
    listEl.onclick = e => {
      const b = e.target.closest('.vlc-opt');
      if (b && !b.disabled) {
        const ord = Number(b.dataset.ordinal);
        if (isFinite(ord)) switchAudioOrdinal(ord);
      }
    };
  }

  function updateBadgesFromPlan(plan) {
    if (plan.width > 0 && plan.height > 0) {
      const vDesc = plan.width + '×' + plan.height +
        (plan.videoCodec ? (' · ' + plan.videoCodec + (plan.videoBitDepth >= 10 ? ' 10-bit' : '')) : '');
      el('vlcResBadge').textContent = vDesc;
      el('vlcResBadge').classList.remove('hidden');
    }
    if (plan.reason && el('vlcAudioBadge')) {
      el('vlcAudioBadge').textContent = plan.reason;
      el('vlcAudioBadge').classList.toggle('vlc-accent', plan.mode !== 'DirectPlay');
      el('vlcAudioBadge').classList.remove('hidden');
    }
  }

  function replacePlanQueryParam(urlStr, key, val) {
    if (!urlStr) return urlStr;
    const re = new RegExp('([?&])' + key + '=[^&]*');
    if (re.test(urlStr)) return urlStr.replace(re, '$1' + key + '=' + val);
    return urlStr + (urlStr.indexOf('?') !== -1 ? '&' : '?') + key + '=' + val;
  }

  async function standbySwapMse(plan, initBuf, prewarmedSegs, liveSeq, ctrl) {
    const starts = Array.isArray(plan.segStartsSec) ? plan.segStartsSec : [];
    const ends = Array.isArray(plan.segEndsSec) ? plan.segEndsSec : [];
    const hasAudio = (plan.selectedAudioOrdinal != null && plan.selectedAudioOrdinal >= 0);
    const nextMime = pickSupportedMimeCodec(plan.mimeCodec, hasAudio);
    const vNext = document.createElement('video');
    vNext.playsInline = true;
    vNext.preload = 'auto';
    vNext.muted = true;
    vNext.loop = vlc.loop;
    vNext.volume = v.volume;
    vNext.playbackRate = vlc.speed || 1;
    vNext.style.zIndex = '1';
    vNext.style.opacity = '0';
    vNext.style.pointerEvents = 'none';
    applyVideoTransform(vNext);

    const nextMs = new MediaSource();
    const nextObjUrl = URL.createObjectURL(nextMs);
    let cleanedUp = false;
    const cleanupStandby = () => {
      if (cleanedUp) return;
      cleanedUp = true;
      if (vlc.standbyCleanup === cleanupStandby) vlc.standbyCleanup = null;
      try { vNext.pause(); } catch (_) {}
      try { vNext.removeAttribute('src'); vNext.load(); } catch (_) {}
      try { vNext.remove(); } catch (_) {}
      try { URL.revokeObjectURL(nextObjUrl); } catch (_) {}
    };
    vlc.standbyCleanup = cleanupStandby;

    try {
      wrap.insertBefore(vNext, v);
      await new Promise((resolve, reject) => {
        if (ctrl.signal.aborted) return reject(new DOMException('Aborted', 'AbortError'));
        const onAbort = () => reject(new DOMException('Aborted', 'AbortError'));
        ctrl.signal.addEventListener('abort', onAbort, { once: true });
        nextMs.addEventListener('sourceopen', () => {
          ctrl.signal.removeEventListener('abort', onAbort);
          resolve();
        }, { once: true });
        vNext.src = nextObjUrl;
      });
      if (ctrl.signal.aborted || vlc.gen !== myVlcGen) {
        cleanupStandby();
        return;
      }

      const durSec = (plan.durationMs || 0) / 1000.0;
      if (durSec > 0 && isFinite(durSec)) {
        try { nextMs.duration = durSec; } catch (_) {}
      }
      const nextSb = nextMs.addSourceBuffer(nextMime);
      nextSb.mode = 'segments';

      const appendNext = buf => new Promise((resolve, reject) => {
        if (!buf) return resolve();
        if (ctrl.signal.aborted) return reject(new DOMException('Aborted', 'AbortError'));
        const onAbort = () => reject(new DOMException('Aborted', 'AbortError'));
        const onEnd = () => {
          ctrl.signal.removeEventListener('abort', onAbort);
          resolve();
        };
        ctrl.signal.addEventListener('abort', onAbort, { once: true });
        nextSb.addEventListener('updateend', onEnd, { once: true });
        nextSb.appendBuffer(buf);
      });

      await appendNext(initBuf);
      const appendedSeqs = new Set();
      if (prewarmedSegs.has(liveSeq)) {
        await appendNext(prewarmedSegs.get(liveSeq));
        appendedSeqs.add(liveSeq);
      }
      if (prewarmedSegs.has(liveSeq + 1)) {
        await appendNext(prewarmedSegs.get(liveSeq + 1));
        appendedSeqs.add(liveSeq + 1);
      }
      if (ctrl.signal.aborted || vlc.gen !== myVlcGen) {
        cleanupStandby();
        return;
      }

      const wasPlaying = vlc.wantPlay && !v.paused;
      const anchorSec = Math.max(0, (v.currentTime || 0) + (wasPlaying ? 0.05 : 0));
      try { vNext.currentTime = anchorSec; } catch (_) {}

      await new Promise(resolve => {
        if (vNext.readyState >= 3 || ctrl.signal.aborted) return resolve();
        let done = false;
        const finish = () => {
          if (done) return;
          done = true;
          vNext.removeEventListener('canplay', finish);
          vNext.removeEventListener('seeked', finish);
          ctrl.signal.removeEventListener('abort', finish);
          resolve();
        };
        vNext.addEventListener('canplay', finish, { once: true });
        vNext.addEventListener('seeked', finish, { once: true });
        ctrl.signal.addEventListener('abort', finish, { once: true });
        setTimeout(finish, 1400);
      });

      if (ctrl.signal.aborted || vlc.gen !== myVlcGen) {
        cleanupStandby();
        return;
      }

      if (wasPlaying) {
        const liveDiff = (v.currentTime || 0) - (vNext.currentTime || 0);
        if (Math.abs(liveDiff) > 0.14) {
          try { vNext.currentTime = Math.max(0, (v.currentTime || 0) + 0.03); } catch (_) {}
        }
        await vNext.play().catch(() => {});
        await new Promise(resolve => requestAnimationFrame(() => resolve()));
      }

      if (ctrl.signal.aborted || vlc.gen !== myVlcGen) {
        cleanupStandby();
        return;
      }

      // Atomic visible + audio handoff (zero black frame, zero audio pause)
      const oldV = v;
      oldV.muted = true;
      vNext.muted = vlc.userMuted;
      vNext.volume = oldV.volume;
      vNext.playbackRate = vlc.speed || 1;
      applyAudioGain(vNext, vlc.boost);

      vNext.style.zIndex = '2';
      vNext.style.opacity = '1';
      vNext.style.pointerEvents = '';
      oldV.style.zIndex = '1';
      oldV.style.opacity = '0';
      oldV.id = 'vlcVideoOld';
      vNext.id = 'vlcVideo';
      vlc.standbyCleanup = null;

      stopMseEngine();
      stopCompanionAudio();
      mse.gen++;
      const myMseGen = mse.gen;
      const isRemoteDevice = state.activeDeviceId !== 'phone';
      mse.ms = nextMs;
      mse.sb = nextSb;
      mse.objectUrl = nextObjUrl;
      mse.mimeCodec = nextMime;
      mse.segStarts = starts;
      mse.segEnds = ends;
      mse.durationSec = durSec;
      mse.segBaseUrl = plan.segBaseUrl;
      mse.isRemote = isRemoteDevice;
      mse.lookaheadSec = plan.mode === 'Transcode'
        ? (isRemoteDevice ? 18 : 14)
        : (isRemoteDevice ? 32 : 24);
      mse.maxConcurrent = plan.mode === 'Transcode' ? 1 : 2;
      mse.videoEl = vNext;
      mse.itemPath = item.path;
      mse.lastSeekTarget = -1;
      mse.seekingAnchorLoaded = false;
      mse.hasRenderedFirstSeg = true;
      mse.stallSince = 0;
      for (const s of appendedSeqs) mse.loadedSegs.add(s);
      for (const [pSeq, pBuf] of prewarmedSegs.entries()) {
        if (!appendedSeqs.has(pSeq)) {
          mse.readySegs.set(pSeq, { buf: pBuf, wasSeekAnchor: false });
        }
      }

      nextSb.addEventListener('updateend', () => {
        if (mse.gen !== myMseGen) return;
        const finished = mse.queue.shift();
        mse.appending = false;
        if (finished && finished.onDone) finished.onDone();
        drainMseQueue(myMseGen);
        pumpMse(myMseGen);
      });

      v = vNext;
      pcm.videoEl = vNext;
      vlc.backend = 'mse';
      vlc.playbackMode = plan.mode;
      vlc.mode = 'native';
      vlc.videoBaseSec = 0;
      vlc.currentPlan = plan;
      vlc.tracks = (plan.audioTracks || []).map((t, i) => Object.assign({}, t, { ordinal: i }));
      vlc.selectedAudioOrdinal = plan.selectedAudioOrdinal;
      renderTrackSelectors(vlc.tracks, plan.selectedAudioOrdinal);
      updateBadgesFromPlan(plan);
      attachVideoListeners(vNext);
      setPlayerLoading(false);

      installMsePumpTimer(myMseGen);
      pumpMse(myMseGen);
      if (wasPlaying && vNext.paused) {
        vNext.play().catch(() => {});
      }

      requestAnimationFrame(() => {
        try {
          oldV.pause();
          oldV.removeAttribute('src');
          oldV.load();
          oldV.remove();
        } catch (_) {}
      });
    } catch (err) {
      cleanupStandby();
      throw err;
    }
  }

  async function performWarmMseSwap(reusePlan, requestedOrdinal, osdAfterSwap) {
    if (vlc.trackSwitchAbort) {
      try { vlc.trackSwitchAbort.abort(); } catch (_) {}
    }
    const ctrl = new AbortController();
    vlc.trackSwitchAbort = ctrl;
    vlc.trackSwitching = true;
    try {
      const prepTime = (v.currentTime || 0) + (v.paused ? 0 : 0.3);
      let plan = reusePlan;
      if (!plan) {
        const curPlan = vlc.currentPlan;
        const targetTr = (requestedOrdinal != null && requestedOrdinal >= 0) ? vlc.tracks[requestedOrdinal] : null;
        if (curPlan &&
            vlc.backend === 'mse' &&
            curPlan.initUrl &&
            curPlan.segBaseUrl &&
            targetTr &&
            (!curPlan.mimeCodec || curPlan.mimeCodec.indexOf('mp4a') !== -1)) {
          const canCopy = !!targetTr.canCopyDirectly;
          const copyInt = canCopy ? '1' : '0';
          const nextInit = replacePlanQueryParam(replacePlanQueryParam(curPlan.initUrl, 'audioTrack', requestedOrdinal), 'copyAudio', copyInt);
          const nextSeg = replacePlanQueryParam(replacePlanQueryParam(curPlan.segBaseUrl, 'audioTrack', requestedOrdinal), 'copyAudio', copyInt);
          const nextHls = curPlan.hlsUrl
            ? replacePlanQueryParam(replacePlanQueryParam(curPlan.hlsUrl, 'audioTrack', requestedOrdinal), 'copyAudio', copyInt)
            : '';
          const vLabel = curPlan.videoCodec || 'Video';
          const aLabel = canCopy
            ? ((targetTr.codecLabel || 'AAC') + ' Direct')
            : ((targetTr.codecLabel || 'Audio') + ' → AAC');
          const nextReason = vlc.playbackMode === 'Transcode'
            ? 'Transcode · H.264 + AAC'
            : ('Direct Stream · ' + vLabel + ' · ' + aLabel);
          plan = Object.assign({}, curPlan, {
            selectedAudioOrdinal: requestedOrdinal,
            copyAudioDirectly: canCopy,
            reason: nextReason,
            initUrl: nextInit,
            segBaseUrl: nextSeg,
            hlsUrl: nextHls,
          });
        } else {
          let q = apiUrl('/playback-info?path=' + encodeURIComponent(item.path) + '&' + vlc.capsQuery + '&t=' + Math.max(0, prepTime).toFixed(1));
          if (vlc.playbackMode === 'Transcode') {
            q = apiUrl('/playback-info?path=' + encodeURIComponent(item.path) + '&mse=1&hls=0&avc=0&hevc=0&hevc10=0&vp9=0&av1=0&t=' + Math.max(0, prepTime).toFixed(1));
          }
          if (requestedOrdinal != null && requestedOrdinal >= 0) {
            q += '&audioTrack=' + requestedOrdinal;
          }
          const planRes = await fetch(q, { signal: ctrl.signal });
          if (!planRes.ok) throw new Error('Plan HTTP ' + planRes.status);
          plan = await planRes.json();
          if (vlc.gen !== myVlcGen || vlc.itemPath !== item.path || ctrl.signal.aborted) return;
          if (plan.mode === 'DirectPlay') {
            plan = Object.assign({}, plan, { mode: 'Remux', reason: 'Direct Stream' });
          }
        }
      }

      if (!caps.mseSupported) {
        vlc.trackSwitching = false;
        applyPlaybackPlan(plan, v.currentTime || 0, true);
        if (osdAfterSwap) showOsd(osdAfterSwap);
        return;
      }

      const starts = Array.isArray(plan.segStartsSec) ? plan.segStartsSec : [];
      const ends = Array.isArray(plan.segEndsSec) ? plan.segEndsSec : [];
      const prepSeq = findSegIndexAtTime(starts, ends, prepTime);
      const prewarmedSegs = new Map();
      const segUrlBase = plan.segBaseUrl + '&delayMs=' + vlc.audioDelayMs + '&seq=';
      const initReqUrl = plan.initUrl + (prepSeq > 0 ? ('&startSeq=' + prepSeq) : '');

      const fetches = [
        fetch(initReqUrl, { signal: ctrl.signal }).then(r => { if (!r.ok) throw new Error('Init HTTP ' + r.status); return r.arrayBuffer(); }),
        fetch(segUrlBase + prepSeq, { signal: ctrl.signal }).then(r => { if (!r.ok) throw new Error('Seg HTTP ' + r.status); return r.arrayBuffer(); }),
      ];
      const prepEnd = ends[prepSeq] != null ? ends[prepSeq] : ((starts[prepSeq] || 0) + 4);
      const nearBoundary = prepSeq + 1 < starts.length && (prepEnd - prepTime) < 1.8;
      if (nearBoundary) {
        fetches.push(
          fetch(segUrlBase + (prepSeq + 1), { signal: ctrl.signal })
            .then(r => r.ok ? r.arrayBuffer() : null)
            .catch(() => null)
        );
      }

      const results = await Promise.all(fetches);
      if (vlc.gen !== myVlcGen || vlc.itemPath !== item.path || ctrl.signal.aborted) return;
      const initBuf = new Uint8Array(results[0]);
      prewarmedSegs.set(prepSeq, new Uint8Array(results[1]));
      if (nearBoundary && results[2]) {
        prewarmedSegs.set(prepSeq + 1, new Uint8Array(results[2]));
      }

      const liveTime = v.currentTime || 0;
      const liveSeq = findSegIndexAtTime(starts, ends, liveTime);
      if (!prewarmedSegs.has(liveSeq) && starts.length > 0) {
        const catchupAb = await fetch(segUrlBase + liveSeq, { signal: ctrl.signal })
          .then(r => r.ok ? r.arrayBuffer() : null)
          .catch(() => null);
        if (vlc.gen !== myVlcGen || vlc.itemPath !== item.path || ctrl.signal.aborted) return;
        if (catchupAb) prewarmedSegs.set(liveSeq, new Uint8Array(catchupAb));
      }

      if (vlc.backend === 'mse' && !v.error) {
        await standbySwapMse(plan, initBuf, prewarmedSegs, liveSeq, ctrl);
      } else {
        applyPlaybackPlan(plan, v.currentTime || liveTime, true, { initBuf, prewarmedSegs });
      }
      vlc.trackSwitching = false;
      vlc.trackSwitchAbort = null;
      if (osdAfterSwap) showOsd(osdAfterSwap);
    } catch (err) {
      vlc.trackSwitching = false;
      if (err && err.name === 'AbortError') return;
      if (vlc.gen === myVlcGen && vlc.itemPath === item.path && !reusePlan) {
        requestPlanAndStart(v.currentTime || 0, vlc.playbackMode === 'Transcode', true);
      }
    }
  }

  function switchAudioOrdinal(ordinal) {
    if (ordinal === vlc.selectedAudioOrdinal && (vlc.backend === 'mse' || vlc.backend === 'hls')) {
      closeMenus();
      return;
    }
    vlc.selectedAudioOrdinal = ordinal;
    const tr = vlc.tracks[ordinal];
    el('vlcAudioTrackList').querySelectorAll('.vlc-opt').forEach(o => {
      o.classList.toggle('selected', Number(o.dataset.ordinal) === ordinal);
    });
    closeMenus();
    const trName = tr ? (tr.name || tr.codecLabel || ('Track ' + (ordinal + 1))) : ('Track ' + (ordinal + 1));

    if (caps.mseSupported) {
      performWarmMseSwap(null, ordinal, 'Audio: ' + trName);
    } else if (caps.nativeHlsSupported) {
      showOsd('Audio: ' + trName);
      requestPlanAndStart(v.currentTime || 0, vlc.playbackMode === 'Transcode', true);
    } else if (tr && tr.serverDecodable) {
      showOsd('Audio: ' + trName);
      vlc.backend = 'pcm-legacy';
      startCompanionStream(tr, v, item.path, 'Audio: ' + tr.codecLabel + ' → Stereo');
    }
  }

  function applyPlaybackPlan(plan, resumeSec, forceNonDirect, prewarm) {
    if (vlc.gen !== myVlcGen || vlc.itemPath !== item.path) return;
    vlc.currentPlan = plan;
    vlc.tracks = (plan.audioTracks || []).map((t, i) => Object.assign({}, t, { ordinal: i }));
    vlc.selectedAudioOrdinal = plan.selectedAudioOrdinal;
    renderTrackSelectors(vlc.tracks, plan.selectedAudioOrdinal);
    updateBadgesFromPlan(plan);

    if (forceNonDirect && plan.mode === 'DirectPlay') {
      plan = Object.assign({}, plan, { mode: 'Remux', reason: 'Direct Stream' });
    }

    if (plan.mode === 'DirectPlay') {
      startDirectPlay(plan, resumeSec);
    } else if (caps.mseSupported) {
      startMsePlayback(plan, resumeSec, prewarm);
    } else if (caps.nativeHlsSupported) {
      startNativeHlsPlayback(plan, resumeSec);
    } else {
      startLegacyDirectOrCompat(resumeSec);
    }

    if (!vlc.subtitles.length && plan.subtitles && plan.subtitles.length) {
      vlc.subtitles = plan.subtitles;
      let subHtml = '<button class="vlc-opt selected" data-sub-id="off"><span>Disable Subtitles</span><span class="vlc-opt-tag">Off</span></button>';
      vlc.subtitles.forEach(s => {
        subHtml += '<button class="vlc-opt" data-sub-id="' + escHtml(s.id) + '">' +
          '<span style="overflow:hidden;text-overflow:ellipsis;white-space:nowrap;">' + escHtml(s.label) + '</span>' +
          '<span class="vlc-opt-tag">' + escHtml(s.isExternal ? 'EXT · ' + s.format : s.format) + '</span></button>';
      });
      el('vlcSubList').innerHTML = subHtml;
      el('vlcSubList').onclick = e => {
        const b = e.target.closest('.vlc-opt');
        if (b) selectSubtitle(b.dataset.subId);
      };
    }

    if (!vlc.chapters.length && plan.chapters && plan.chapters.length && plan.durationMs > 0) {
      vlc.chapters = plan.chapters;
      const durSec = plan.durationMs / 1000.0;
      el('vlcChapMenuBtn').classList.remove('hidden');
      el('vlcChapTicks').innerHTML = vlc.chapters.map(c => {
        const pct = Math.min(99, Math.max(1, (c.startSeconds / durSec) * 100));
        return '<div class="vlc-chap-tick" style="left:' + pct.toFixed(2) + '%;"></div>';
      }).join('');
      el('vlcChapList').innerHTML = vlc.chapters.map((c, ci) =>
        '<button class="vlc-opt" data-sec="' + c.startSeconds + '"><span>' + (ci + 1) + '. ' + escHtml(c.title) + '</span><span class="vlc-opt-tag">' + fmtTime(c.startSeconds) + '</span></button>'
      ).join('');
      el('vlcChapList').onclick = e => {
        const b = e.target.closest('.vlc-opt');
        if (!b) return;
        vlcSeekTo(Number(b.dataset.sec));
        closeMenus();
        showOsd(b.querySelector('span').textContent);
      };
    }
  }

  function requestPlanAndStart(resumeSec, forceTranscode, keepSelectedTrack) {
    if (vlc.planAbort) {
      try { vlc.planAbort.abort(); } catch (_) {}
    }
    const ctrl = new AbortController();
    vlc.planAbort = ctrl;
    const tParam = '&t=' + Math.max(0, resumeSec || 0).toFixed(1);
    let q = apiUrl('/playback-info?path=' + encodeURIComponent(item.path) + '&' + vlc.capsQuery + tParam);
    if (forceTranscode) {
      q = apiUrl('/playback-info?path=' + encodeURIComponent(item.path) + '&mse=1&hls=0&avc=0&hevc=0&hevc10=0&vp9=0&av1=0' + tParam);
    }
    if (keepSelectedTrack && vlc.selectedAudioOrdinal >= 0) {
      q += '&audioTrack=' + vlc.selectedAudioOrdinal;
    }
    fetch(q, { signal: ctrl.signal })
      .then(r => r.ok ? r.json() : null)
      .then(plan => {
        if (vlc.gen !== myVlcGen || vlc.itemPath !== item.path || ctrl.signal.aborted) return;
        if (!plan) {
          startLegacyDirectOrCompat(resumeSec);
          return;
        }
        applyPlaybackPlan(plan, resumeSec, forceTranscode);
      })
      .catch(err => {
        if (err && err.name === 'AbortError') return;
        if (vlc.gen !== myVlcGen) return;
        startLegacyDirectOrCompat(resumeSec);
      });
  }

  if (initialResumeSec >= 5) {
    showOsd('Resumed at ' + fmtTime(initialResumeSec));
  }
  requestPlanAndStart(initialResumeSec, false, false);
}

el('modalClose').onclick = () => {
  if (document.fullscreenElement) document.exitFullscreen().catch(() => {});
  const ma = el('modalAudioEl');
  if (ma) { ma.pause(); ma.removeAttribute('src'); ma.load(); }
  resetVideoPlayer();
  el('modalStage').innerHTML = '';
  el('mediaModal').classList.add('hidden');
  renderContinueWatching();
  if (state.activeTab === 'files' && state.renderedList && state.renderedList.length) {
    renderFiles();
  }
};
el('modalPrev').onclick = () => showPreviewAt(state.previewIdx - 1);
el('modalNext').onclick = () => showPreviewAt(state.previewIdx + 1);

function playAudioAt(idx) {
  if (idx < 0 || idx >= state.audioList.length) return;
  state.audioIdx = idx;
  const item = state.audioList[idx];
  el('audioTitle').textContent = item.name;
  const barDlUrl = apiUrl('/download?path=' + encodeURIComponent(item.path));
  el('audioDownloadBtn').href = barDlUrl;
  el('audioDownloadBtn').download = item.name;
  el('audioDownloadBtn').onclick = e => requestDownloadConfirm(item, barDlUrl, e);
  const audio = el('audioEl');
  const ext = fileExt(item.name);
  let triedBridge = TRANSCODE_AUDIO_EXTS.has(ext);
  audio.onerror = () => {
    if (!triedBridge) {
      triedBridge = true;
      audio.src = apiUrl('/audio-stream?path=' + encodeURIComponent(item.path) + '&track=0&t=0');
      audio.play().catch(() => {});
    }
  };
  audio.src = TRANSCODE_AUDIO_EXTS.has(ext)
    ? apiUrl('/audio-stream?path=' + encodeURIComponent(item.path) + '&track=0&t=0')
    : apiUrl('/stream?path=' + encodeURIComponent(item.path));
  audio.play().catch(() => {});
  el('audioBar').classList.remove('hidden');
}
el('audioEl').onended = () => { if (state.audioIdx + 1 < state.audioList.length) playAudioAt(state.audioIdx + 1); };
el('audioPrev').onclick = () => playAudioAt(state.audioIdx - 1);
el('audioNext').onclick = () => playAudioAt(state.audioIdx + 1);
el('audioClose').onclick = () => { el('audioEl').pause(); el('audioEl').src = ''; el('audioBar').classList.add('hidden'); };

document.addEventListener('keydown', e => {
  if (e.key === 'Escape') {
    if (!el('dlConfirmModal').classList.contains('hidden')) {
      closeDlConfirmModal();
      return;
    }
    if (!el('webSettingsModal').classList.contains('hidden')) {
      el('webSettingsModal').classList.add('hidden');
      return;
    }
  }
  if (el('mediaModal').classList.contains('hidden')) {
    const modalsClosed = el('dlConfirmModal').classList.contains('hidden') &&
      el('webSettingsModal').classList.contains('hidden') &&
      el('promptModal').classList.contains('hidden') &&
      el('noticeModal').classList.contains('hidden');
    const inInput = !!(e.target && e.target.closest && e.target.closest('input,textarea,select,[contenteditable]'));
    if (modalsClosed && !inInput && state.activeTab === 'files') {
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'a') {
        if ((state.renderedList || []).length > 0) {
          e.preventDefault();
          selectAllRendered();
        }
        return;
      }
      if (e.key === 'Escape' && state.selectedPaths.size > 0) {
        clearSelection(true);
        return;
      }
    }
    return;
  }
  const v = el('vlcVideo');
  if (e.key === 'Escape') { el('modalClose').click(); return; }
  if (!v) {
    if (e.key === 'ArrowLeft') el('modalPrev').click();
    if (e.key === 'ArrowRight') el('modalNext').click();
    return;
  }
  const k = e.key.toLowerCase();
  if (e.key === ' ' || k === 'k') {
    e.preventDefault();
    el('vlcPlayBtn')?.click();
  } else if (e.key === 'ArrowLeft' || k === 'j') {
    e.preventDefault();
    if (vlc.seekFn) vlc.seekFn((v.currentTime || 0) - 10); else v.currentTime = Math.max(0, v.currentTime - 10);
    showOsd('-10s');
  } else if (e.key === 'ArrowRight' || k === 'l') {
    e.preventDefault();
    if (vlc.seekFn) vlc.seekFn((v.currentTime || 0) + 10); else v.currentTime = Math.min(v.duration || 1e9, v.currentTime + 10);
    showOsd('+10s');
  } else if (e.key === 'ArrowUp') {
    e.preventDefault();
    v.volume = Math.min(1, v.volume + 0.1);
    el('vlcVolRange').value = v.volume;
    syncPcmGain();
    showOsd('Volume: ' + Math.round(v.volume * 100) + '%');
  } else if (e.key === 'ArrowDown') {
    e.preventDefault();
    v.volume = Math.max(0, v.volume - 0.1);
    el('vlcVolRange').value = v.volume;
    syncPcmGain();
    showOsd('Volume: ' + Math.round(v.volume * 100) + '%');
  } else if (k === 'm') {
    el('vlcMuteBtn')?.click();
  } else if (k === 'f') {
    el('vlcFsBtn')?.click();
  } else if (k === 'c') {
    el('vlcSubMenuBtn')?.click();
  }
});

function openPrompt(title, defaultValue) {
  return new Promise(resolve => {
    el('promptTitle').textContent = title;
    el('promptInput').value = defaultValue || '';
    el('promptModal').classList.remove('hidden');
    el('promptInput').focus();
    el('promptInput').select();
    let settled = false;
    const done = val => {
      if (settled) return;
      settled = true;
      el('promptModal').classList.add('hidden');
      window.removeEventListener('keydown', onKey);
      resolve(val);
    };
    const onKey = e => {
      if (e.key === 'Escape') {
        e.preventDefault();
        done(null);
      }
    };
    window.addEventListener('keydown', onKey);
    el('promptCancel').onclick = () => done(null);
    el('promptClose').onclick = () => done(null);
    el('promptModal').onclick = e => {
      if (e.target === el('promptModal')) done(null);
    };
    el('promptOk').onclick = () => done(el('promptInput').value.trim());
    el('promptInput').onkeydown = e => {
      if (e.key === 'Enter') {
        e.preventDefault();
        done(el('promptInput').value.trim());
      }
    };
  });
}

function openNotice(title, message, okLabel) {
  return new Promise(resolve => {
    el('noticeTitle').textContent = title || 'Notice';
    el('noticeBody').textContent = message || '';
    el('noticeOk').textContent = okLabel || 'OK';
    el('noticeCancel').classList.add('hidden');
    el('noticeModal').classList.remove('hidden');
    el('noticeOk').focus();
    let settled = false;
    const done = () => {
      if (settled) return;
      settled = true;
      el('noticeModal').classList.add('hidden');
      window.removeEventListener('keydown', onKey);
      resolve();
    };
    const onKey = e => {
      if (e.key === 'Escape' || e.key === 'Enter') {
        e.preventDefault();
        done();
      }
    };
    window.addEventListener('keydown', onKey);
    el('noticeOk').onclick = done;
    el('noticeClose').onclick = done;
    el('noticeModal').onclick = e => {
      if (e.target === el('noticeModal')) done();
    };
  });
}

function openConfirm(title, message, okLabel) {
  return new Promise(resolve => {
    el('noticeTitle').textContent = title || 'Confirm';
    el('noticeBody').textContent = message || '';
    el('noticeOk').textContent = okLabel || 'Continue';
    el('noticeCancel').classList.remove('hidden');
    el('noticeModal').classList.remove('hidden');
    el('noticeOk').focus();
    let settled = false;
    const done = accepted => {
      if (settled) return;
      settled = true;
      el('noticeCancel').classList.add('hidden');
      el('noticeModal').classList.add('hidden');
      window.removeEventListener('keydown', onKey);
      resolve(!!accepted);
    };
    const onKey = e => {
      if (e.key === 'Escape') {
        e.preventDefault();
        done(false);
      } else if (e.key === 'Enter') {
        e.preventDefault();
        done(true);
      }
    };
    window.addEventListener('keydown', onKey);
    el('noticeOk').onclick = () => done(true);
    el('noticeCancel').onclick = () => done(false);
    el('noticeClose').onclick = () => done(false);
    el('noticeModal').onclick = e => {
      if (e.target === el('noticeModal')) done(false);
    };
  });
}

async function fetchFolderTreeEntries(folderPath, devId, relPrefix, outList, seenDirs) {
  if (outList.length >= 2000) return;
  const dirKey = folderPath;
  if (seenDirs.has(dirKey)) return;
  seenDirs.add(dirKey);
  let offset = 0;
  let hasMore = true;
  while (hasMore && outList.length < 2000) {
    const res = await fetch(apiUrl('/files?path=' + encodeURIComponent(folderPath) + '&offset=' + offset + '&limit=500', devId));
    if (!res.ok) break;
    const data = await res.json().catch(() => null);
    if (!data || !Array.isArray(data.entries)) break;
    for (const child of data.entries) {
      if (outList.length >= 2000) break;
      if (child.isDirectory) {
        const subRel = relPrefix ? (relPrefix + '/' + child.name) : child.name;
        await fetchFolderTreeEntries(child.path, devId, subRel, outList, seenDirs);
      } else {
        outList.push({ entry: child, relDir: relPrefix || '' });
      }
    }
    offset += data.entries.length;
    hasMore = Boolean(data.hasMore && data.entries.length > 0);
  }
}

async function expandSelectedFilesForBatch(selectedItems, devId) {
  const expanded = [];
  const seenDirs = new Set();
  for (const item of selectedItems) {
    if (expanded.length >= 2000) break;
    if (item.isDirectory) {
      await fetchFolderTreeEntries(item.path, devId, item.name, expanded, seenDirs);
    } else {
      expanded.push({ entry: item, relDir: '' });
    }
  }
  const usedFlatNames = new Set();
  for (const job of expanded) {
    const rawName = String(job.entry.name || 'file');
    let candidate = rawName;
    if (usedFlatNames.has(candidate.toLowerCase())) {
      const dot = rawName.lastIndexOf('.');
      const stem = dot > 0 ? rawName.slice(0, dot) : rawName;
      const ext = dot > 0 ? rawName.slice(dot) : '';
      let n = 2;
      while (usedFlatNames.has((stem + ' (' + n + ')' + ext).toLowerCase())) n++;
      candidate = stem + ' (' + n + ')' + ext;
    }
    usedFlatNames.add(candidate.toLowerCase());
    job.flatName = candidate;
  }
  return expanded;
}

if (el('quickSelectAllBtn')) {
  el('quickSelectAllBtn').onclick = () => {
    const list = state.renderedList || [];
    const allSel = list.length > 0 && list.every(it => state.selectedPaths.has(it.path));
    if (allSel) clearSelection(true);
    else selectAllRendered();
  };
}
if (el('batchSelectAllBtn')) el('batchSelectAllBtn').onclick = selectAllRendered;
if (el('batchInvertBtn')) el('batchInvertBtn').onclick = invertRenderedSelection;
if (el('batchClearBtn')) el('batchClearBtn').onclick = () => clearSelection(true);

if (el('batchZipBtn')) {
  el('batchZipBtn').onclick = e => {
    const sel = getSelectedItems();
    if (!sel.length) return;
    const paths = sel.map(it => it.path);
    const totalBytes = sel.reduce((acc, it) => acc + (it.isDirectory ? 0 : (it.size || 0)), 0);
    const zipLabel = sel.length === 1 ? sel[0].name : ('Selected_' + sel.length + '_Items');
    const batchItem = {
      name: zipLabel,
      path: state.path || '/',
      isDirectory: true,
      customZipPaths: paths,
      size: totalBytes,
      mimeType: 'application/zip',
    };
    const chosenZipName = zipLabel.toLowerCase().endsWith('.zip') ? zipLabel : (zipLabel + '.zip');
    if (!hasDiskPickerSupport()) {
      submitPostZipDownload(paths, chosenZipName, state.activeDeviceId || 'phone');
      return;
    }
    requestDownloadConfirm(batchItem, apiUrl('/zip'), e);
  };
}

if (el('batchFilesBtn')) {
  el('batchFilesBtn').onclick = async () => {
    const sel = getSelectedItems();
    if (!sel.length) return;
    const devId = state.activeDeviceId || 'phone';
    el('batchFilesBtn').disabled = true;
    const prevLabel = el('batchFilesBtn').textContent;
    el('batchFilesBtn').textContent = 'Preparing...';
    let fileJobs = [];
    try {
      fileJobs = await expandSelectedFilesForBatch(sel, devId);
    } finally {
      el('batchFilesBtn').disabled = false;
      el('batchFilesBtn').textContent = prevLabel;
    }
    if (!fileJobs.length) {
      await openNotice('No Files Found', 'The selected folders did not contain any downloadable files.');
      return;
    }
    if (typeof window.showDirectoryPicker === 'function') {
      let rootDir = null;
      try {
        rootDir = await window.showDirectoryPicker({ mode: 'readwrite' });
      } catch (err) {
        if (err && err.name === 'AbortError') return;
        rootDir = null;
      }
      if (rootDir) {
        switchMainTab('transfers');
        let idx = 0;
        const dirCache = new Map();
        const resolveTargetDir = async relDir => {
          if (!relDir) return rootDir;
          if (dirCache.has(relDir)) return dirCache.get(relDir);
          let cur = rootDir;
          for (const seg of relDir.split('/').filter(Boolean)) {
            cur = await cur.getDirectoryHandle(seg, { create: true });
          }
          dirCache.set(relDir, cur);
          return cur;
        };
        const workerCount = Math.min(2, fileJobs.length);
        await Promise.all(Array.from({ length: workerCount }, async () => {
          while (idx < fileJobs.length) {
            const job = fileJobs[idx++];
            try {
              const targetDirHandle = await resolveTargetDir(job.relDir);
              const fh = await targetDirHandle.getFileHandle(job.entry.name, { create: true });
              const dlUrl = apiUrl('/download?path=' + encodeURIComponent(job.entry.path), devId);
              if (job.entry.size > 0) {
                await runTurboFileDownload(job.entry, job.entry.name, fh, dlUrl);
              } else {
                await runTurboZipDownload(job.entry, job.entry.name, fh, dlUrl);
              }
            } catch (_) {}
          }
        }));
        return;
      }
    }
    if (fileJobs.length > 10) {
      const ok = await openConfirm(
        'Download ' + fileJobs.length + ' Files?',
        'Your browser will start ' + fileJobs.length + ' individual file downloads. Allow multiple downloads if prompted by your browser.',
        'Download All'
      );
      if (!ok) return;
    }
    for (let i = 0; i < fileJobs.length; i++) {
      const job = fileJobs[i];
      const dlUrl = apiUrl('/download?path=' + encodeURIComponent(job.entry.path) + '&name=' + encodeURIComponent(job.flatName), devId);
      triggerNativeDownload(dlUrl, job.flatName);
      if (i + 1 < fileJobs.length) {
        await new Promise(r => setTimeout(r, 350));
      }
    }
  };
}

el('newFolderBtn').onclick = async () => {
  const targetDevId = state.activeDeviceId || 'phone';
  const targetPath = state.path || '/';
  const name = await openPrompt('New folder name', '');
  if (!name) return;
  const res = await fetch(apiUrl('/mkdir', targetDevId), {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ parent: targetPath, name })
  });
  if (!res.ok) {
    const err = await res.json().catch(() => ({}));
    await openNotice('Unable to Create Folder', err.error || ('HTTP ' + res.status));
    return;
  }
  if ((state.activeDeviceId || 'phone') === targetDevId && (state.path || '/') === targetPath) {
    loadDir(targetPath, false, true);
  }
};

el('refreshBtn').onclick = () => loadDir(state.path, false, true);
el('searchInput').oninput = e => {
  state.search = e.target.value.trim().toLowerCase();
  if (state.searchTimer) clearTimeout(state.searchTimer);
  const allLoadedForAll = !state.hasMore && state.loadedServerFilter === 'ALL' && !state.loadedServerQuery;
  if (allLoadedForAll) {
    renderFiles();
    return;
  }
  state.searchTimer = setTimeout(() => loadDir(state.path, false), 180);
};
el('filterPills').onclick = e => {
  const btn = e.target.closest('.pill');
  if (!btn) return;
  state.filter = btn.dataset.kind;
  el('filterPills').querySelectorAll('.pill').forEach(p => p.classList.toggle('active', p === btn));
  if (state.filter === 'VIDEO') {
    refreshPlaybackProgress(state.activeDeviceId || 'phone');
  } else {
    renderContinueWatching();
  }
  const allLoadedForAll = !state.hasMore && state.loadedServerFilter === 'ALL' && !state.loadedServerQuery;
  if (allLoadedForAll) {
    renderFiles();
  } else {
    loadDir(state.path, false);
  }
};
el('viewToggleBtn').onclick = () => {
  state.view = state.view === 'grid' ? 'list' : 'grid';
  localStorage.setItem('sd_view', state.view);
  renderFiles();
};
if (el('loadMoreFilesBtn')) {
  el('loadMoreFilesBtn').onclick = () => loadMoreDirEntries(DIR_PAGE_SIZE);
}
if (el('loadAllFilesBtn')) {
  el('loadAllFilesBtn').onclick = () => loadAllRemainingEntries();
}
if (typeof IntersectionObserver !== 'undefined' && el('filePaginationBar')) {
  const pagerObserver = new IntersectionObserver(obsEntries => {
    if (obsEntries.some(entry => entry.isIntersecting) && state.hasMore && !state.loadingMore && state.activeTab === 'files') {
      loadMoreDirEntries(DIR_PAGE_SIZE);
    }
  }, { rootMargin: '400px' });
  pagerObserver.observe(el('filePaginationBar'));
}

el('uploadBtn').onclick = () => el('fileInput').click();
el('fileInput').onchange = e => {
  uploadEntries(Array.from(e.target.files).map(f => ({ file: f, relDir: '' })));
  e.target.value = '';
};

let dragDepth = 0;
window.addEventListener('dragenter', e => {
  if (!state.canWrite) return;
  e.preventDefault();
  dragDepth++;
  el('dropOverlay').classList.remove('hidden');
});
window.addEventListener('dragover', e => { if (state.canWrite) e.preventDefault(); });
window.addEventListener('dragleave', () => {
  dragDepth = Math.max(0, dragDepth - 1);
  if (dragDepth === 0) el('dropOverlay').classList.add('hidden');
});
window.addEventListener('drop', async e => {
  e.preventDefault();
  dragDepth = 0;
  el('dropOverlay').classList.add('hidden');
  if (!state.canWrite) return;
  const targetDevId = state.activeDeviceId || 'phone';
  const targetBasePath = state.path || '/';

  const queue = [];
  const items = e.dataTransfer?.items;
  if (items && items.length && items[0].webkitGetAsEntry) {
    const entries = Array.from(items).map(i => i.webkitGetAsEntry()).filter(Boolean);
    for (const entry of entries) {
      await walkEntry(entry, '', queue, targetDevId, targetBasePath);
    }
  } else if (e.dataTransfer?.files?.length) {
    for (const f of e.dataTransfer.files) queue.push({ file: f, relDir: '' });
  }
  if (queue.length) uploadEntries(queue, targetDevId, targetBasePath);
});

async function walkEntry(entry, prefix, out, targetDevId, basePath) {
  const devId = targetDevId || state.activeDeviceId || 'phone';
  const rootBase = basePath || state.path || '/';
  if (entry.isFile) {
    const file = await new Promise(res => entry.file(res));
    out.push({ file, relDir: prefix });
  } else if (entry.isDirectory) {
    const targetParent = joinPath(rootBase, prefix);
    await fetch(apiUrl('/mkdir', devId), {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ parent: targetParent, name: entry.name })
    }).catch(() => {});
    const reader = entry.createReader();
    const readBatch = () => new Promise(res => reader.readEntries(res));
    let batch = await readBatch();
    while (batch.length) {
      const nextPrefix = prefix ? prefix + '/' + entry.name : entry.name;
      for (const child of batch) await walkEntry(child, nextPrefix, out, devId, rootBase);
      batch = await readBatch();
    }
  }
}

function joinPath(base, rel) {
  if (!rel) return base;
  return (base === '/' ? '' : base) + '/' + rel;
}

el('closeUploads').onclick = () => el('uploadPanel').classList.add('hidden');

function getOptimalUploadChunkSize(total) {
  if (total >= 2 * 1024 * 1024 * 1024) return 16 * 1024 * 1024;
  if (total >= 128 * 1024 * 1024) return 8 * 1024 * 1024;
  if (total >= 8 * 1024 * 1024) return 4 * 1024 * 1024;
  return total;
}

function createUploadPanelRow(listEl, fileName) {
  const row = document.createElement('div');
  row.className = 'upload-item';
  row.innerHTML = '<div class="upload-row"><span class="upload-name">' + escHtml(fileName) + '</span><span class="pct">0%</span><button class="cancel-up" style="font-size:11px;color:var(--s500);">&times;</button></div><div class="bar-track"><div class="bar-fill"></div></div>';
  listEl.prepend(row);
  return {
    pctEl: row.querySelector('.pct'),
    barEl: row.querySelector('.bar-fill'),
    cancelBtn: row.querySelector('.cancel-up'),
  };
}

function getDeviceDestPrefix(devId) {
  const id = devId || 'phone';
  if (id === 'phone') return 'Phone';
  const dev = getDeviceById(id);
  return (dev && dev.name) ? dev.name : 'Device';
}

function runSingleXhrUpload(job, targetDir, ui, targetDevId) {
  const devId = targetDevId || state.activeDeviceId || 'phone';
  const destPrefix = getDeviceDestPrefix(devId);
  const upStart = performance.now();
  let prevLoaded = 0;
  return new Promise(resolve => {
    const xhr = new XMLHttpRequest();
    let settled = false;
    const finishOnce = () => {
      if (settled) return;
      settled = true;
      resolve();
    };
    let cancelAction = () => {};
    const tx = createTransferJob({
      name: job.file.name,
      path: joinPath(targetDir, job.file.name),
      isDirectory: false,
      mimeType: job.file.type || 'application/octet-stream',
      direction: 'upload',
      modeLabel: 'Upload',
      destLabel: destPrefix + ': ' + (targetDir || '/'),
      totalBytes: job.file.size || 0,
      ctrl: { abort: () => cancelAction() },
    });
    cancelAction = () => {
      if (tx._finished) {
        finishOnce();
        return;
      }
      tx._canceled = true;
      try { xhr.abort(); } catch (_) {}
      ui.cancelBtn.remove();
      ui.pctEl.textContent = 'Canceled';
      finishTransferJob(tx, 'canceled', 'Canceled', prevLoaded);
      finishOnce();
    };
    ui.cancelBtn.onclick = cancelAction;
    xhr.open('POST', apiUrl('/upload?path=' + encodeURIComponent(targetDir) + '&name=' + encodeURIComponent(job.file.name), devId));
    xhr.upload.onprogress = ev => {
      if (ev.lengthComputable && !tx._canceled) {
        const delta = Math.max(0, ev.loaded - prevLoaded);
        prevLoaded = ev.loaded;
        if (delta > 0) recordTransferSample(tx, delta);
        const rawPct = ev.total > 0 ? (ev.loaded / ev.total) * 100 : 0;
        const mbps = tx.speedBps > 0 ? (tx.speedBps / (1024 * 1024)) : ((ev.loaded / (1024 * 1024)) / Math.max(0.05, (performance.now() - upStart) / 1000));
        if (ev.total > 0 && ev.loaded >= ev.total) {
          ui.pctEl.textContent = '99.9% · Completing...';
          ui.barEl.style.width = '99.9%';
        } else {
          const pct = Math.min(99, Math.round(rawPct));
          ui.pctEl.textContent = pct + '% · ' + mbps.toFixed(1) + ' MB/s';
          ui.barEl.style.width = pct + '%';
        }
      }
    };
    xhr.onabort = () => cancelAction();
    xhr.onload = () => {
      if (tx._canceled) { finishOnce(); return; }
      ui.cancelBtn.remove();
      const elapsed = Math.max(0.05, (performance.now() - upStart) / 1000);
      const mbps = (job.file.size / (1024 * 1024)) / elapsed;
      const ok = xhr.status < 300;
      let errMsg = 'HTTP ' + xhr.status;
      if (!ok) {
        try {
          const b = JSON.parse(xhr.responseText || '{}');
          if (b && b.error) errMsg = b.error;
        } catch (_) {}
      }
      ui.pctEl.textContent = ok ? ('Done · ' + mbps.toFixed(1) + ' MB/s') : 'Error';
      ui.barEl.style.width = '100%';
      finishTransferJob(tx, ok ? 'done' : 'error', ok ? 'Completed' : errMsg, ok ? job.file.size : prevLoaded);
      finishOnce();
    };
    xhr.onerror = () => {
      if (tx._canceled) { finishOnce(); return; }
      ui.cancelBtn.remove();
      ui.pctEl.textContent = 'Failed';
      finishTransferJob(tx, 'error', 'Failed', prevLoaded);
      finishOnce();
    };
    xhr.send(job.file);
  });
}

function sendChunkXhrWithStallRetry(uploadId, idx, offset, blob, tx, activeXhrs, onChunkBytes, targetDevId) {
  const devId = targetDevId || state.activeDeviceId || 'phone';
  return new Promise((resolve, reject) => {
    if (tx._canceled) {
      reject(new Error('Canceled'));
      return;
    }
    const xhr = new XMLHttpRequest();
    activeXhrs.add(xhr);
    let stallTimer = null;
    let stalled = false;
    const armStallTimer = () => {
      if (stallTimer) clearTimeout(stallTimer);
      stallTimer = setTimeout(() => {
        stalled = true;
        try { xhr.abort(); } catch (_) {}
      }, 15000);
    };
    const cleanup = () => {
      if (stallTimer) clearTimeout(stallTimer);
      activeXhrs.delete(xhr);
    };
    const chunkEp = (!devId || devId === 'phone') ? '/api/upload/chunk' : apiUrl('/upload/chunk', devId);
    xhr.open('POST', chunkEp + '?uploadId=' + encodeURIComponent(uploadId) + '&index=' + idx + '&offset=' + offset);
    xhr.setRequestHeader('Content-Type', 'application/octet-stream');
    armStallTimer();
    xhr.upload.onprogress = ev => {
      if (tx._canceled) return;
      armStallTimer();
      if (ev.lengthComputable && ev.loaded > 0) {
        onChunkBytes(Math.min(blob.size, ev.loaded));
      }
    };
    xhr.onload = () => {
      cleanup();
      if (tx._canceled) {
        reject(new Error('Canceled'));
        return;
      }
      if (xhr.status >= 200 && xhr.status < 300) {
        onChunkBytes(blob.size);
        resolve();
        return;
      }
      let msg = 'HTTP ' + xhr.status;
      try {
        const body = JSON.parse(xhr.responseText || '{}');
        if (body.error) msg = body.error;
      } catch (_) {}
      const err = new Error(msg);
      err.httpStatus = xhr.status;
      reject(err);
    };
    xhr.onerror = () => {
      cleanup();
      reject(new Error(tx._canceled ? 'Canceled' : 'Network error'));
    };
    xhr.onabort = () => {
      cleanup();
      reject(new Error(stalled && !tx._canceled ? 'Chunk stalled' : 'Canceled'));
    };
    xhr.send(blob);
  });
}

async function runChunkedFileUpload(job, targetDir, ui, targetDevId) {
  const devId = targetDevId || state.activeDeviceId || 'phone';
  const destPrefix = getDeviceDestPrefix(devId);
  const totalSize = job.file.size || 0;
  const reqChunkSize = devId === 'phone' ? getOptimalUploadChunkSize(totalSize) : Math.min(4 * 1024 * 1024, getOptimalUploadChunkSize(totalSize));
  let initData = null;
  try {
    const initEp = (!devId || devId === 'phone') ? '/api/upload/init' : apiUrl('/upload/init', devId);
    const initResp = await fetch(initEp, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        path: targetDir,
        name: job.file.name,
        size: totalSize,
        lastModified: job.file.lastModified || 0,
        chunkSize: reqChunkSize,
      }),
    });
    if (initResp.status === 401) {
      init();
      throw new Error('Authentication required');
    }
    if (!initResp.ok) {
      if (initResp.status === 404 || initResp.status === 405) {
        await runSingleXhrUpload(job, targetDir, ui, devId);
        return;
      }
      const errBody = await initResp.json().catch(() => ({}));
      throw new Error(errBody.error || ('HTTP ' + initResp.status));
    }
    initData = await initResp.json();
  } catch (err) {
    ui.cancelBtn.remove();
    ui.pctEl.textContent = 'Failed';
    const failTx = createTransferJob({
      name: job.file.name,
      path: joinPath(targetDir, job.file.name),
      isDirectory: false,
      mimeType: job.file.type || 'application/octet-stream',
      direction: 'upload',
      modeLabel: 'Chunked Upload',
      destLabel: destPrefix + ': ' + (targetDir || '/'),
      totalBytes: totalSize,
    });
    finishTransferJob(failTx, 'error', 'Failed (' + (err && err.message ? err.message : 'Init failed') + ')', 0);
    return;
  }

  const uploadId = initData.uploadId;
  const chunkSize = initData.chunkSize || reqChunkSize;
  const totalChunks = initData.totalChunks || 0;
  if (!uploadId || totalChunks <= 1) {
    if (uploadId) {
      const abortEp = (!devId || devId === 'phone') ? '/api/upload/abort' : apiUrl('/upload/abort', devId);
      fetch(abortEp, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ uploadId: uploadId }),
      }).catch(() => {});
    }
    await runSingleXhrUpload(job, targetDir, ui, devId);
    return;
  }

  const uploadedSet = new Set(Array.isArray(initData.uploadedChunks) ? initData.uploadedChunks : []);
  let resumedBytes = 0;
  const missingIndices = [];
  for (let i = 0; i < totalChunks; i++) {
    const start = i * chunkSize;
    const len = Math.min(chunkSize, totalSize - start);
    if (uploadedSet.has(i)) {
      resumedBytes += len;
    } else {
      missingIndices.push(i);
    }
  }

  const streamCount = Math.max(1, Math.min(3, missingIndices.length));
  const modeLabel = streamCount + '-Stream Upload' + (initData.resumed && resumedBytes > 0 ? ' · Resumed' : '');
  const activeXhrs = new Set();
  let abortedFlag = false;
  let tx = null;
  const cancelAction = () => {
    if (!tx || tx._finished || abortedFlag) return;
    abortedFlag = true;
    tx._canceled = true;
    tx._paused = false;
    wakeTxWaiters(tx);
    activeXhrs.forEach(x => { try { x.abort(); } catch (_) {} });
    activeXhrs.clear();
    ui.cancelBtn.remove();
    ui.pctEl.textContent = 'Canceled';
    finishTransferJob(tx, 'canceled', 'Canceled', tx.loadedBytes);
    const abortEp = (!devId || devId === 'phone') ? '/api/upload/abort' : apiUrl('/upload/abort', devId);
    fetch(abortEp, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ uploadId: uploadId }),
    }).catch(() => {});
  };

  tx = createTransferJob({
    name: job.file.name,
    path: joinPath(targetDir, job.file.name),
    isDirectory: false,
    mimeType: job.file.type || 'application/octet-stream',
    direction: 'upload',
    modeLabel: modeLabel,
    destLabel: destPrefix + ': ' + (targetDir || '/'),
    totalBytes: totalSize,
    resumedBytes: resumedBytes,
    ctrl: { abort: cancelAction },
  });
  ui.cancelBtn.onclick = cancelAction;

  const updateRowProgress = () => {
    const pct = totalSize > 0 ? Math.min(99.9, (tx.loadedBytes / totalSize) * 100) : 0;
    const mbps = tx.speedBps > 0 ? (tx.speedBps / (1024 * 1024)) : 0;
    ui.pctEl.textContent = (pct >= 99.9 ? '99.9%' : Math.round(pct) + '%') + (mbps > 0 ? (' · ' + mbps.toFixed(1) + ' MB/s') : '');
    ui.barEl.style.width = pct.toFixed(1) + '%';
  };
  if (resumedBytes > 0) updateRowProgress();

  const chunkHighWater = new Map();
  let nextPos = 0;
  const retryBackoffMs = [250, 750, 1500, 3000, 5000, 8000];
  const maxAttempts = retryBackoffMs.length + 1;
  try {
    const workers = Array.from({ length: streamCount }, async () => {
      while (!tx._canceled) {
        await waitWhilePaused(tx);
        if (tx._canceled) break;
        const qIdx = nextPos++;
        if (qIdx >= missingIndices.length) break;
        const idx = missingIndices[qIdx];
        const start = idx * chunkSize;
        const end = Math.min(totalSize, start + chunkSize);
        const blob = job.file.slice(start, end);
        let lastErr = null;
        for (let attempt = 0; attempt < maxAttempts && !tx._canceled; attempt++) {
          await waitWhilePaused(tx);
          if (tx._canceled) break;
          try {
            await sendChunkXhrWithStallRetry(uploadId, idx, start, blob, tx, activeXhrs, loadedInChunk => {
              const prevHigh = chunkHighWater.get(idx) || 0;
              if (loadedInChunk > prevHigh) {
                const delta = loadedInChunk - prevHigh;
                chunkHighWater.set(idx, loadedInChunk);
                recordTransferSample(tx, delta);
                updateRowProgress();
              }
            }, devId);
            lastErr = null;
            if (tx._retrying || tx.statusText) {
              tx._retrying = false;
              if (!tx._paused) tx.statusText = '';
              renderTransfersPage(true);
            }
            break;
          } catch (err) {
            lastErr = err;
            if (tx._canceled) throw err;
            if (err && (err.httpStatus === 401 || err.httpStatus === 403 || err.httpStatus === 404)) throw err;
            if (attempt < retryBackoffMs.length) {
              await waitForOnlineOrDelay(tx, retryBackoffMs[attempt] || 8000, 'Retrying (' + (attempt + 1) + '/' + retryBackoffMs.length + ')…');
            }
          }
        }
        if (lastErr) throw lastErr;
      }
    });

    await Promise.all(workers);
    if (tx._canceled) return;

    const finishTimer = setTimeout(() => {
      if (!tx._finished && !tx._canceled) {
        ui.pctEl.textContent = '99.9% · Completing...';
        tx.status = 'saving';
        tx.statusText = 'Completing disk write...';
        tx.speedBps = 0;
        renderTransfersPage(true);
      }
    }, 400);
    let finResp;
    try {
      const finishEp = (!devId || devId === 'phone') ? '/api/upload/finish' : apiUrl('/upload/finish', devId);
      finResp = await fetch(finishEp, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ uploadId: uploadId }),
      });
    } finally {
      clearTimeout(finishTimer);
    }
    if (!finResp.ok) {
      const finErr = await finResp.json().catch(() => ({}));
      throw new Error(finErr.error || ('HTTP ' + finResp.status));
    }
    ui.cancelBtn.remove();
    const durSec = Math.max(0.05, (performance.now() - tx.startTs) / 1000);
    const sessionMoved = Math.max(0, totalSize - resumedBytes);
    const avgMbps = (sessionMoved / (1024 * 1024)) / durSec;
    ui.pctEl.textContent = 'Done · ' + avgMbps.toFixed(1) + ' MB/s';
    ui.barEl.style.width = '100%';
    finishTransferJob(tx, 'done', 'Completed', totalSize);
  } catch (err) {
    if (tx._canceled) return;
    ui.cancelBtn.remove();
    ui.pctEl.textContent = 'Failed';
    finishTransferJob(tx, 'error', 'Failed (' + (err && err.message ? err.message : 'Network error') + ')', tx.loadedBytes);
  }
}

async function uploadEntries(queue, explicitDevId, explicitBasePath) {
  const devId = explicitDevId || state.activeDeviceId || 'phone';
  const basePath = explicitBasePath || state.path || '/';
  el('uploadPanel').classList.remove('hidden');
  const listEl = el('uploadList');
  state.activeUploads++;
  try {
    const LARGE_UPLOAD_THRESHOLD = devId === 'phone' ? (8 * 1024 * 1024) : (2 * 1024 * 1024);
    const smallJobs = [];
    const largeJobs = [];
    for (const job of queue) {
      if ((job.file.size || 0) >= LARGE_UPLOAD_THRESHOLD) {
        largeJobs.push(job);
      } else {
        smallJobs.push(job);
      }
    }

    if (smallJobs.length > 0) {
      let smallIdx = 0;
      const smallWorkers = Array.from({ length: Math.min(3, smallJobs.length) }, async () => {
        while (smallIdx < smallJobs.length) {
          const job = smallJobs[smallIdx++];
          const targetDir = joinPath(basePath, job.relDir);
          const ui = createUploadPanelRow(listEl, job.file.name);
          await runSingleXhrUpload(job, targetDir, ui, devId);
        }
      });
      await Promise.all(smallWorkers);
    }

    for (const job of largeJobs) {
      const targetDir = joinPath(basePath, job.relDir);
      const ui = createUploadPanelRow(listEl, job.file.name);
      await runChunkedFileUpload(job, targetDir, ui, devId);
    }
  } finally {
    state.activeUploads = Math.max(0, state.activeUploads - 1);
  }
  if ((state.activeDeviceId || 'phone') === devId) {
    loadDir(state.path, false, true);
  }
}

setInterval(() => {
  if (document.hidden || state.activeUploads > 0) return;
  if (el('appShell').classList.contains('hidden')) return;
  if (state.activeTab !== 'files') return;
  if (state.activeDeviceId !== 'phone') return;
  loadDir(state.path, true);
}, 5000);

/* ================= Multi-Device Hub & Browser WebSocket Host ================= */
const hostState = {
  activeDeviceId: null,
  ws: null,
  sessionNonce: '',
  dataSockets: [],
  p2pPeers: new Set(),
  connected: false,
  connecting: false,
  heartbeatTimer: null,
  wakeLock: null,
  allowIncomingWrites: localStorage.getItem('servy_host_allow_writes') !== 'false',
  writeStreams: new Map(),
  writeSeq: 1,
  rootsByDevice: {},
  fsaDirCache: new Map(),
  fsaFileCache: new Map(),
  ownedDeviceIds: new Set(),
  lastError: '',
};

function getHostWritableRootNames(devId) {
  if (!hostState.allowIncomingWrites) return [];
  return getHostRoots(devId)
    .filter(r => r.kind === 'fsa' && r.writable)
    .map(r => r.name);
}

function broadcastHostRoots(devId) {
  if (hostState.ws && hostState.connected && hostState.activeDeviceId === devId) {
    try {
      hostState.ws.send(JSON.stringify({
        type: 'roots',
        roots: getHostRoots(devId).map(r => r.name),
        writableRoots: getHostWritableRootNames(devId),
      }));
    } catch (_) {}
  }
}

async function toggleHostWrites(devId) {
  hostState.allowIncomingWrites = !hostState.allowIncomingWrites;
  localStorage.setItem('servy_host_allow_writes', String(hostState.allowIncomingWrites));
  if (hostState.allowIncomingWrites) {
    for (const r of getHostRoots(devId)) {
      if (r.kind === 'fsa' && r.handle && typeof r.handle.queryPermission === 'function') {
        try {
          let rw = await r.handle.queryPermission({ mode: 'readwrite' });
          if (rw === 'prompt' && typeof r.handle.requestPermission === 'function') {
            rw = await r.handle.requestPermission({ mode: 'readwrite' });
          }
          r.writable = (rw === 'granted');
        } catch (_) {
          r.writable = false;
        }
      } else {
        r.writable = false;
      }
    }
  }
  broadcastHostRoots(devId);
  renderHostLiveBanner();
  if (!hostState.connected) {
    renderOfflineStage(getDeviceById(devId));
  } else if (state.activeDeviceId === devId) {
    loadDir(state.path || '/', false, true);
  }
}

const EXT_MIME_MAP = {
  mp4:'video/mp4', m4v:'video/mp4', mkv:'video/x-matroska', webm:'video/webm', mov:'video/quicktime', avi:'video/x-msvideo', ts:'video/mp2t',
  mp3:'audio/mpeg', flac:'audio/flac', wav:'audio/wav', m4a:'audio/mp4', aac:'audio/aac', ogg:'audio/ogg', opus:'audio/opus',
  jpg:'image/jpeg', jpeg:'image/jpeg', png:'image/png', webp:'image/webp', gif:'image/gif', bmp:'image/bmp', svg:'image/svg+xml', avif:'image/avif',
  pdf:'application/pdf', txt:'text/plain', md:'text/markdown', log:'text/plain', json:'application/json', csv:'text/csv', tsv:'text/tab-separated-values',
  xml:'application/xml', html:'text/html', htm:'text/html', js:'application/javascript', css:'text/css',
  doc:'application/msword', docx:'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
  ppt:'application/vnd.ms-powerpoint', pptx:'application/vnd.openxmlformats-officedocument.presentationml.presentation',
  xls:'application/vnd.ms-excel', xlsx:'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
  odt:'application/vnd.oasis.opendocument.text', odp:'application/vnd.oasis.opendocument.presentation', ods:'application/vnd.oasis.opendocument.spreadsheet',
  epub:'application/epub+zip', cbz:'application/vnd.comicbook+zip',
  zip:'application/zip', rar:'application/vnd.rar', '7z':'application/x-7z-compressed', tar:'application/x-tar', gz:'application/gzip', apk:'application/vnd.android.package-archive', jar:'application/java-archive'
};

function guessHostMime(name, nativeType) {
  if (nativeType) return nativeType;
  const ext = fileExt(name);
  return EXT_MIME_MAP[ext] || 'application/octet-stream';
}

function classifyHostMediaKind(mime, name) {
  const m = String(mime || '').toLowerCase();
  const ext = fileExt(name);
  if (m.startsWith('video/') || ext === 'mkv' || ext === 'mp4' || ext === 'webm' || ext === 'mov' || ext === 'avi') return 'VIDEO';
  if (m.startsWith('audio/') || ext === 'mp3' || ext === 'flac' || ext === 'wav' || ext === 'm4a' || ext === 'ogg' || ext === 'opus') return 'AUDIO';
  if (m.startsWith('image/') || ext === 'jpg' || ext === 'jpeg' || ext === 'png' || ext === 'webp' || ext === 'gif' || ext === 'bmp' || ext === 'svg') return 'IMAGE';
  if (m === 'application/pdf' || m.startsWith('text/') || PREVIEW_ARCHIVE_EXTS.has(ext) || TEXT_VIEW_EXTS.has(ext) || ext === 'doc' || ext === 'ppt' || ext === 'xls') return 'DOCUMENT';
  if (ext === 'zip' || ext === 'rar' || ext === '7z' || ext === 'tar' || ext === 'gz' || ext === 'apk' || ext === 'jar') return 'ARCHIVE';
  return 'OTHER';
}

function openHostIdb() {
  return new Promise((resolve, reject) => {
    if (!('indexedDB' in window)) { resolve(null); return; }
    const req = indexedDB.open('servy_host_db', 1);
    req.onupgradeneeded = () => {
      const db = req.result;
      if (!db.objectStoreNames.contains('roots')) db.createObjectStore('roots', { keyPath: 'id' });
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => resolve(null);
  });
}

async function saveHostRootsToIdb(devId) {
  try {
    const db = await openHostIdb();
    if (!db) return;
    const list = (hostState.rootsByDevice[devId] || [])
      .filter(r => r.kind === 'fsa' && r.handle)
      .map(r => ({ name: r.name, handle: r.handle }));
    const tx = db.transaction('roots', 'readwrite');
    tx.objectStore('roots').put({ id: devId, roots: list });
  } catch (_) {}
}

async function restoreSavedHostRoots(devId) {
  if (!devId || devId === 'phone') return;
  if (hostState.rootsByDevice[devId] && hostState.rootsByDevice[devId].length > 0) return;
  try {
    const db = await openHostIdb();
    if (!db) return;
    const rec = await new Promise(resolve => {
      const tx = db.transaction('roots', 'readonly');
      const req = tx.objectStore('roots').get(devId);
      req.onsuccess = () => resolve(req.result || null);
      req.onerror = () => resolve(null);
    });
    if (rec && Array.isArray(rec.roots) && rec.roots.length > 0) {
      hostState.rootsByDevice[devId] = rec.roots.map(r => ({ name: r.name, kind: 'fsa', handle: r.handle }));
    }
  } catch (_) {}
}

function getHostRoots(devId) {
  return hostState.rootsByDevice[devId] || [];
}

function makeUniqueRootName(devId, baseName) {
  const clean = String(baseName || 'Folder').replace(/[\/\\]/g, '').trim() || 'Folder';
  const existing = new Set(getHostRoots(devId).map(r => r.name.toLowerCase()));
  if (!existing.has(clean.toLowerCase())) return clean;
  let n = 2;
  while (existing.has((clean + ' (' + n + ')').toLowerCase())) n++;
  return clean + ' (' + n + ')';
}

function addHostRootObject(devId, rootObj) {
  if (!hostState.rootsByDevice[devId]) hostState.rootsByDevice[devId] = [];
  hostState.rootsByDevice[devId].push(rootObj);
  hostState.fsaDirCache.clear();
  hostState.fsaFileCache.clear();
  hostState.lastError = '';
  saveHostRootsToIdb(devId);
  if (hostState.ws && hostState.connected && hostState.activeDeviceId === devId) {
    broadcastHostRoots(devId);
    renderHostLiveBanner();
    if (state.activeDeviceId === devId && state.path === '/') {
      loadDir('/', false);
    }
  } else if (state.activeDeviceId === devId) {
    renderOfflineStage(getDeviceById(devId));
  }
}

function removeHostRootAt(devId, idx) {
  const list = hostState.rootsByDevice[devId];
  if (!list || idx < 0 || idx >= list.length) return;
  list.splice(idx, 1);
  hostState.fsaDirCache.clear();
  hostState.fsaFileCache.clear();
  saveHostRootsToIdb(devId);
  if (hostState.ws && hostState.connected && hostState.activeDeviceId === devId) {
    broadcastHostRoots(devId);
    renderHostLiveBanner();
    loadDir('/', false);
  } else if (state.activeDeviceId === devId) {
    renderOfflineStage(getDeviceById(devId));
  }
}

async function pickHostFolders(devId) {
  if (typeof window.showDirectoryPicker === 'function') {
    try {
      let dirHandle = null;
      let isWritable = false;
      try {
        dirHandle = await window.showDirectoryPicker({ mode: hostState.allowIncomingWrites ? 'readwrite' : 'read' });
        if (hostState.allowIncomingWrites && typeof dirHandle.queryPermission === 'function') {
          isWritable = (await dirHandle.queryPermission({ mode: 'readwrite' })) === 'granted';
        }
      } catch (rwErr) {
        if (rwErr && rwErr.name === 'AbortError') return;
        dirHandle = await window.showDirectoryPicker({ mode: 'read' });
        isWritable = false;
      }
      const uniqueName = makeUniqueRootName(devId, dirHandle.name);
      addHostRootObject(devId, { name: uniqueName, kind: 'fsa', handle: dirHandle, writable: isWritable });
      return;
    } catch (err) {
      if (err && err.name === 'AbortError') return;
    }
  }
  const inp = el('hostDirFallbackInput');
  inp.onchange = () => {
    const fileList = Array.from(inp.files || []);
    inp.value = '';
    if (!fileList.length) return;
    const firstRel = fileList[0].webkitRelativePath || fileList[0].name;
    const rawRoot = firstRel.split('/')[0] || 'Shared Folder';
    const uniqueName = makeUniqueRootName(devId, rawRoot);
    const dirMap = new Map();
    const dirMetaMap = new Map();
    const filesMap = new Map();
    dirMap.set('', new Map());

    for (const file of fileList) {
      const relParts = (file.webkitRelativePath || (rawRoot + '/' + file.name)).split('/').filter(Boolean);
      const subParts = relParts.length > 1 ? relParts.slice(1) : [file.name];
      if (!subParts.length) continue;

      let dirAcc = '';
      for (let i = 0; i < subParts.length - 1; i++) {
        const seg = subParts[i];
        const parentKey = dirAcc;
        dirAcc = dirAcc ? (dirAcc + '/' + seg) : seg;
        if (!dirMap.has(parentKey)) dirMap.set(parentKey, new Map());
        const parentChildren = dirMap.get(parentKey);
        if (!parentChildren.has(seg)) {
          const dirMeta = {
            name: seg,
            path: '/' + uniqueName + '/' + dirAcc,
            isDirectory: true,
            size: 0,
            lastModified: file.lastModified || 0,
            mimeType: 'inode/directory',
            mediaKind: 'OTHER',
            isMountRoot: false,
          };
          parentChildren.set(seg, dirMeta);
          dirMetaMap.set(dirAcc, dirMeta);
        }
        if (!dirMap.has(dirAcc)) dirMap.set(dirAcc, new Map());
      }

      const fileName = subParts[subParts.length - 1];
      const fullSub = subParts.join('/');
      const parentKey = subParts.length > 1 ? subParts.slice(0, -1).join('/') : '';
      if (!dirMap.has(parentKey)) dirMap.set(parentKey, new Map());
      const mime = guessHostMime(fileName, file.type);
      const fMeta = {
        name: fileName,
        path: '/' + uniqueName + '/' + fullSub,
        isDirectory: false,
        size: file.size || 0,
        lastModified: file.lastModified || 0,
        mimeType: mime,
        mediaKind: classifyHostMediaKind(mime, fileName),
        isMountRoot: false,
      };
      dirMap.get(parentKey).set(fileName, fMeta);
      filesMap.set(fullSub, file);
    }

    addHostRootObject(devId, {
      name: uniqueName,
      kind: 'webkit',
      tree: dirMap,
      dirMeta: dirMetaMap,
      files: filesMap,
    });
  };
  inp.click();
}

function parseHostVirtualPath(vp) {
  const raw = String(vp || '/');
  if (raw.includes('\u0000') || raw.includes('\\')) return null;
  const segs = raw.split('/').filter(Boolean);
  for (const s of segs) {
    if (s === '.' || s === '..') return null;
  }
  return segs;
}

function sortHostEntries(arr) {
  arr.sort((a, b) => {
    if (a.isDirectory !== b.isDirectory) return a.isDirectory ? -1 : 1;
    return String(a.name).localeCompare(String(b.name), undefined, { sensitivity: 'base' });
  });
  return arr;
}

async function resolveFsaDir(devId, root, subSegs) {
  const rootKey = devId + '|/' + root.name;
  let cur = root.handle;
  let acc = rootKey;
  for (const seg of subSegs) {
    acc += '/' + seg;
    const cached = hostState.fsaDirCache.get(acc);
    if (cached) {
      cur = cached;
    } else {
      cur = await cur.getDirectoryHandle(seg);
      if (hostState.fsaDirCache.size > 512) hostState.fsaDirCache.clear();
      hostState.fsaDirCache.set(acc, cur);
    }
  }
  return cur;
}

async function hostListDirectory(devId, vp) {
  const segs = parseHostVirtualPath(vp);
  if (!segs) return { ok: false, error: 'Invalid path' };
  const roots = getHostRoots(devId);
  if (segs.length === 0) {
    return {
      ok: true,
      path: '/',
      entries: roots.map(r => ({
        name: r.name,
        path: '/' + r.name,
        isDirectory: true,
        size: 0,
        lastModified: 0,
        mimeType: 'inode/directory',
        mediaKind: 'OTHER',
        isMountRoot: true,
      })),
    };
  }
  const rootName = segs[0];
  const root = roots.find(r => r.name === rootName);
  if (!root) return { ok: false, error: 'Folder not found' };
  const subSegs = segs.slice(1);
  const cleanPath = '/' + segs.join('/');

  if (root.kind === 'fsa') {
    try {
      const dirHandle = await resolveFsaDir(devId, root, subSegs);
      const out = [];
      const fileHandles = [];
      for await (const [name, handle] of dirHandle.entries()) {
        if (handle.kind === 'directory') {
          const childKey = devId + '|' + cleanPath + '/' + name;
          hostState.fsaDirCache.set(childKey, handle);
          out.push({
            name: name,
            path: cleanPath + '/' + name,
            isDirectory: true,
            size: 0,
            lastModified: 0,
            mimeType: 'inode/directory',
            mediaKind: 'OTHER',
            isMountRoot: false,
          });
        } else {
          fileHandles.push({ name: name, handle: handle });
        }
      }
      const BATCH = 24;
      for (let i = 0; i < fileHandles.length; i += BATCH) {
        const slice = fileHandles.slice(i, i + BATCH);
        const metas = await Promise.all(slice.map(async item => {
          try {
            const f = await item.handle.getFile();
            const mime = guessHostMime(item.name, f.type);
            return {
              name: item.name,
              path: cleanPath + '/' + item.name,
              isDirectory: false,
              size: f.size || 0,
              lastModified: f.lastModified || 0,
              mimeType: mime,
              mediaKind: classifyHostMediaKind(mime, item.name),
              isMountRoot: false,
            };
          } catch (_) {
            return null;
          }
        }));
        for (const m of metas) {
          if (m) out.push(m);
        }
      }
      return { ok: true, path: cleanPath, entries: sortHostEntries(out) };
    } catch (_) {
      return { ok: false, error: 'Unable to open folder' };
    }
  } else {
    const key = subSegs.join('/');
    const children = root.tree.get(key);
    if (!children) return { ok: false, error: 'Folder not found' };
    return { ok: true, path: cleanPath, entries: sortHostEntries(Array.from(children.values())) };
  }
}

async function hostStat(devId, vp) {
  const segs = parseHostVirtualPath(vp);
  if (!segs || segs.length === 0) return null;
  const roots = getHostRoots(devId);
  const root = roots.find(r => r.name === segs[0]);
  if (!root) return null;
  const subSegs = segs.slice(1);
  const cleanPath = '/' + segs.join('/');
  if (subSegs.length === 0) {
    return {
      name: root.name,
      path: '/' + root.name,
      isDirectory: true,
      size: 0,
      lastModified: 0,
      mimeType: 'inode/directory',
      mediaKind: 'OTHER',
      isMountRoot: true,
    };
  }
  if (root.kind === 'fsa') {
    try {
      const parent = await resolveFsaDir(devId, root, subSegs.slice(0, -1));
      const leaf = subSegs[subSegs.length - 1];
      try {
        const fh = await parent.getFileHandle(leaf);
        const f = await fh.getFile();
        if (hostState.fsaFileCache.size > 64) hostState.fsaFileCache.clear();
        hostState.fsaFileCache.set(devId + '|' + cleanPath, { handle: fh, file: f, ts: Date.now() });
        const mime = guessHostMime(leaf, f.type);
        return {
          name: leaf,
          path: cleanPath,
          isDirectory: false,
          size: f.size || 0,
          lastModified: f.lastModified || 0,
          mimeType: mime,
          mediaKind: classifyHostMediaKind(mime, leaf),
          isMountRoot: false,
        };
      } catch (_) {
        const dh = await parent.getDirectoryHandle(leaf);
        hostState.fsaDirCache.set(devId + '|' + cleanPath, dh);
        return {
          name: leaf,
          path: cleanPath,
          isDirectory: true,
          size: 0,
          lastModified: 0,
          mimeType: 'inode/directory',
          mediaKind: 'OTHER',
          isMountRoot: false,
        };
      }
    } catch (_) {
      return null;
    }
  } else {
    const subKey = subSegs.join('/');
    const file = root.files.get(subKey);
    if (file) {
      const leaf = subSegs[subSegs.length - 1];
      const mime = guessHostMime(leaf, file.type);
      return {
        name: leaf,
        path: cleanPath,
        isDirectory: false,
        size: file.size || 0,
        lastModified: file.lastModified || 0,
        mimeType: mime,
        mediaKind: classifyHostMediaKind(mime, leaf),
        isMountRoot: false,
      };
    }
    return root.dirMeta.get(subKey) || null;
  }
}

async function hostReadRange(devId, vp, start, endInclusive) {
  const segs = parseHostVirtualPath(vp);
  if (!segs || segs.length < 2) return null;
  const roots = getHostRoots(devId);
  const root = roots.find(r => r.name === segs[0]);
  if (!root) return null;
  const subSegs = segs.slice(1);
  const cleanPath = '/' + segs.join('/');
  const cacheKey = devId + '|' + cleanPath;
  let file = null;
  if (root.kind === 'fsa') {
    const now = Date.now();
    let cached = hostState.fsaFileCache.get(cacheKey);
    if (cached && cached.file && (now - cached.ts) < 120000) {
      cached.ts = now;
      file = cached.file;
    } else if (cached && cached.handle) {
      try {
        file = await cached.handle.getFile();
        cached.file = file;
        cached.ts = now;
      } catch (_) {
        hostState.fsaFileCache.delete(cacheKey);
        cached = null;
      }
    }
    if (!file) {
      try {
        const parent = await resolveFsaDir(devId, root, subSegs.slice(0, -1));
        const fh = await parent.getFileHandle(subSegs[subSegs.length - 1]);
        file = await fh.getFile();
        if (hostState.fsaFileCache.size > 64) hostState.fsaFileCache.clear();
        hostState.fsaFileCache.set(cacheKey, { handle: fh, file: file, ts: now });
      } catch (_) {
        return null;
      }
    }
  } else {
    file = root.files.get(subSegs.join('/')) || null;
  }
  if (!file) return null;
  const s = Math.max(0, Number(start) || 0);
  if (s >= file.size) return new ArrayBuffer(0);
  const e = Math.min(file.size - 1, Math.max(s, Number(endInclusive) || s));
  try {
    return await file.slice(s, e + 1).arrayBuffer();
  } catch (_) {
    if (root.kind === 'fsa') {
      const stale = hostState.fsaFileCache.get(cacheKey);
      hostState.fsaFileCache.delete(cacheKey);
      if (stale && stale.handle) {
        try {
          const freshFile = await stale.handle.getFile();
          hostState.fsaFileCache.set(cacheKey, { handle: stale.handle, file: freshFile, ts: Date.now() });
          if (s >= freshFile.size) return new ArrayBuffer(0);
          const e2 = Math.min(freshFile.size - 1, Math.max(s, Number(endInclusive) || s));
          return await freshFile.slice(s, e2 + 1).arrayBuffer();
        } catch (_retryErr) {}
      }
    }
    return null;
  }
}

async function ensureHostPermissions(devId) {
  const roots = getHostRoots(devId);
  for (const r of roots) {
    if (r.kind === 'fsa' && r.handle && typeof r.handle.queryPermission === 'function') {
      let perm = await r.handle.queryPermission({ mode: 'read' });
      if (perm !== 'granted' && typeof r.handle.requestPermission === 'function') {
        perm = await r.handle.requestPermission({ mode: 'read' });
      }
      if (perm !== 'granted') {
        return 'Permission was denied for folder "' + r.name + '"';
      }
      if (hostState.allowIncomingWrites) {
        try {
          let rw = await r.handle.queryPermission({ mode: 'readwrite' });
          if (rw === 'prompt' && typeof r.handle.requestPermission === 'function') {
            rw = await r.handle.requestPermission({ mode: 'readwrite' });
          }
          r.writable = (rw === 'granted');
        } catch (_) {
          r.writable = false;
        }
      } else {
        r.writable = false;
      }
    } else {
      r.writable = false;
    }
  }
  return '';
}

function sanitizeHostUploadName(raw) {
  const clean = String(raw || '').replace(/\u0000/g, '').replace(/[\\/]/g, '_').trim();
  if (!clean || clean === '.' || clean === '..') return '';
  return clean;
}

async function hostResolveWritableParent(devId, vp) {
  const segs = parseHostVirtualPath(vp);
  if (!segs || segs.length === 0) {
    throw new Error('Cannot write at root level; choose a shared folder');
  }
  if (!hostState.allowIncomingWrites) {
    throw new Error('Host incoming uploads are paused');
  }
  const root = getHostRoots(devId).find(r => r.name === segs[0]);
  if (!root) throw new Error('Target folder not found');
  if (root.kind !== 'fsa' || !root.writable) {
    throw new Error('This folder is read-only');
  }
  const cleanParent = '/' + segs.join('/');
  const parentHandle = await resolveFsaDir(devId, root, segs.slice(1));
  return { root, cleanParent, parentHandle };
}

async function hostCreateDirectory(devId, parentVp, rawName) {
  try {
    const { cleanParent, parentHandle } = await hostResolveWritableParent(devId, parentVp);
    const cleanName = sanitizeHostUploadName(rawName);
    if (!cleanName) return { ok: false, error: 'Invalid folder name' };
    const dh = await parentHandle.getDirectoryHandle(cleanName, { create: true });
    const fullPath = cleanParent + '/' + cleanName;
    hostState.fsaDirCache.set(devId + '|' + fullPath, dh);
    return {
      ok: true,
      entry: {
        name: cleanName,
        path: fullPath,
        isDirectory: true,
        size: 0,
        lastModified: Date.now(),
        mimeType: 'inode/directory',
        mediaKind: 'OTHER',
        isMountRoot: false,
      },
    };
  } catch (err) {
    return { ok: false, error: (err && err.message) ? err.message : 'Unable to create folder' };
  }
}

async function hostInitWrite(devId, msg) {
  try {
    const { cleanParent, parentHandle } = await hostResolveWritableParent(devId, msg.path);
    const cleanName = sanitizeHostUploadName(msg.name);
    if (!cleanName) return { ok: false, error: 'Invalid file name' };
    const targetPath = cleanParent + '/' + cleanName;
    const fh = await parentHandle.getFileHandle(cleanName, { create: true });
    const writable = await fh.createWritable({ keepExistingData: false });
    const writeId = 'hw_' + Date.now().toString(36) + '_' + (hostState.writeSeq++);
    hostState.writeStreams.set(writeId, {
      devId: devId,
      parentVp: cleanParent,
      targetPath: targetPath,
      fileName: cleanName,
      fh: fh,
      writable: writable,
      size: Number(msg.size) || 0,
      lastModified: Number(msg.lastModified) || 0,
      writeChain: Promise.resolve(),
      writtenBytes: 0,
    });
    return { ok: true, writeId: writeId, path: targetPath, chunkSize: 4 * 1024 * 1024 };
  } catch (err) {
    return { ok: false, error: (err && err.message) ? err.message : 'Unable to open file for writing' };
  }
}

async function hostHandleBinaryRpc(ws, ab) {
  if (!(ab instanceof ArrayBuffer) || ab.byteLength < 8) return;
  const dv = new DataView(ab);
  const reqId = dv.getInt32(0, false);
  const metaLen = dv.getInt32(4, false);
  if (metaLen <= 0 || 8 + metaLen > ab.byteLength) {
    try { ws.send(JSON.stringify({ reqId: reqId, ok: false, error: 'Malformed binary RPC' })); } catch (_) {}
    return;
  }
  let meta = null;
  try {
    const metaBytes = new Uint8Array(ab, 8, metaLen);
    meta = JSON.parse(new TextDecoder().decode(metaBytes));
  } catch (_) {
    try { ws.send(JSON.stringify({ reqId: reqId, ok: false, error: 'Invalid RPC metadata' })); } catch (_) {}
    return;
  }
  if (!meta || meta.op !== 'write_chunk') {
    try { ws.send(JSON.stringify({ reqId: reqId, ok: false, error: 'Unsupported binary operation' })); } catch (_) {}
    return;
  }
  const st = hostState.writeStreams.get(meta.writeId);
  if (!st) {
    try { ws.send(JSON.stringify({ reqId: reqId, ok: false, error: 'Write session not found' })); } catch (_) {}
    return;
  }
  const chunkView = new Uint8Array(ab, 8 + metaLen);
  const offset = Math.max(0, Number(meta.offset) || 0);
  const jobPromise = st.writeChain.then(async () => {
    await st.writable.write({ type: 'write', position: offset, data: chunkView });
    st.writtenBytes += chunkView.byteLength;
  });
  st.writeChain = jobPromise.catch(() => {});
  try {
    await jobPromise;
    try { ws.send(JSON.stringify({ reqId: reqId, ok: true })); } catch (_) {}
  } catch (err) {
    try { ws.send(JSON.stringify({ reqId: reqId, ok: false, error: (err && err.message) ? err.message : 'Disk write failed' })); } catch (_) {}
  }
}

async function hostFinishWrite(devId, msg) {
  const st = hostState.writeStreams.get(msg.writeId);
  if (!st) return { ok: false, error: 'Write session not found' };
  hostState.writeStreams.delete(msg.writeId);
  try {
    await st.writeChain;
    await st.writable.close();
    hostState.fsaFileCache.delete(devId + '|' + st.targetPath);
    const f = await st.fh.getFile();
    const mime = guessHostMime(st.fileName, f.type);
    const entry = {
      name: st.fileName,
      path: st.targetPath,
      isDirectory: false,
      size: f.size || st.writtenBytes,
      lastModified: f.lastModified || Date.now(),
      mimeType: mime,
      mediaKind: classifyHostMediaKind(mime, st.fileName),
      isMountRoot: false,
    };
    hostState.fsaFileCache.set(devId + '|' + st.targetPath, { handle: st.fh, file: f, ts: Date.now() });
    return { ok: true, entry: entry };
  } catch (err) {
    try { await st.writable.abort(); } catch (_) {}
    return { ok: false, error: (err && err.message) ? err.message : 'Failed to finalize file write' };
  }
}

async function hostAbortWrite(writeId) {
  const st = hostState.writeStreams.get(writeId);
  if (!st) return;
  hostState.writeStreams.delete(writeId);
  try { await st.writeChain; } catch (_) {}
  try { await st.writable.abort(); } catch (_) {}
}

function isDeviceOwner(devId) {
  return !!(devId && devId !== 'phone' && hostState.ownedDeviceIds.has(devId));
}

async function syncDeviceOwnership(devices) {
  const secrets = {};
  let hasAny = false;
  for (const d of (devices || [])) {
    if (!d || d.id === 'phone') continue;
    const sec = localStorage.getItem('servy_host_secret_' + d.id);
    if (sec) {
      secrets[d.id] = sec;
      hasAny = true;
    }
  }
  if (!hasAny) {
    hostState.ownedDeviceIds.clear();
    return;
  }
  try {
    const res = await fetch('/api/devices/check-ownership', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ secrets: secrets }),
    });
    if (!res.ok) return;
    const data = await res.json().catch(() => ({}));
    const valid = new Set(Array.isArray(data.ownedIds) ? data.ownedIds : []);
    hostState.ownedDeviceIds = valid;
    for (const devId of Object.keys(secrets)) {
      if (!valid.has(devId)) {
        localStorage.removeItem('servy_host_secret_' + devId);
      }
    }
  } catch (_) {}
}

async function rotateOwnDeviceSecret(devId) {
  const existing = localStorage.getItem('servy_host_secret_' + devId) || '';
  if (!existing) {
    throw new Error('Only the browser that created this device can start its server.');
  }
  const res = await fetch('/api/devices/claim', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ deviceId: devId, hostSecret: existing }),
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok || !data.hostSecret) {
    throw new Error(data.error || ('Unable to verify device ownership (' + res.status + ')'));
  }
  localStorage.setItem('servy_host_secret_' + devId, data.hostSecret);
  hostState.ownedDeviceIds.add(devId);
  return data.hostSecret;
}

async function startHostServer(devId) {
  if (!isDeviceOwner(devId)) return;
  if (hostState.connecting || hostState.connected) return;
  const roots = getHostRoots(devId);
  if (!roots.length) {
    hostState.lastError = 'Add at least one folder before starting this device server.';
    renderOfflineStage(getDeviceById(devId));
    return;
  }
  hostState.lastError = '';
  hostState.connecting = true;
  renderOfflineStage(getDeviceById(devId));

  try {
    const permErr = await ensureHostPermissions(devId);
    if (permErr) {
      throw new Error(permErr);
    }
    const secret = localStorage.getItem('servy_host_secret_' + devId) || '';
    if (!secret) {
      throw new Error('Device creator secret missing in this browser.');
    }

    const createReadQueueDispatcher = (ws, devId) => {
      const canceledReqs = new Set();
      const urgentQueue = [];
      const bgQueue = [];
      let activeReads = 0;
      let bgThrottleTimer = null;
      let txBuf = new Uint8Array(0);
      let txView = null;
      const errPkt = new Uint8Array(8);
      const errView = new DataView(errPkt.buffer);

      function ensureTxBuf(totalLen) {
        if (txBuf.byteLength < totalLen) {
          txBuf = new Uint8Array(totalLen);
          txView = new DataView(txBuf.buffer);
        }
      }

      function sendReadReply(job, ab) {
        if (canceledReqs.has(job.reqId) || ws.readyState !== 1) return;
        if (ab === null) {
          errView.setInt32(0, job.reqId, false);
          errView.setInt32(4, 2, false);
          try { ws.send(errPkt); } catch (_) {}
          return;
        }
        const payload = new Uint8Array(ab);
        const totalLen = 8 + payload.byteLength;
        ensureTxBuf(totalLen);
        txView.setInt32(0, job.reqId, false);
        txView.setInt32(4, payload.byteLength > 0 ? 0 : 1, false);
        if (payload.byteLength > 0) txBuf.set(payload, 8);
        const frameView = totalLen === txBuf.byteLength ? txBuf : txBuf.subarray(0, totalLen);
        try { ws.send(frameView); } catch (_) {}
      }

      function schedulePump(delayMs) {
        if (!bgThrottleTimer) {
          bgThrottleTimer = setTimeout(() => { bgThrottleTimer = null; pumpHostReads(); }, delayMs);
        }
      }

      function pumpHostReads() {
        if (ws.readyState !== 1) return;
        if (bgThrottleTimer) {
          clearTimeout(bgThrottleTimer);
          bgThrottleTimer = null;
        }
        while (activeReads < 6 && urgentQueue.length > 0) {
          if (ws.bufferedAmount > 16 * 1024 * 1024 && activeReads > 0) {
            schedulePump(4);
            break;
          }
          const job = urgentQueue.shift();
          if (!job || canceledReqs.has(job.reqId)) continue;
          activeReads++;
          (async () => {
            try {
              const ab = await hostReadRange(devId, job.path, job.start, job.end);
              sendReadReply(job, ab);
            } finally {
              activeReads--;
              pumpHostReads();
            }
          })();
        }

        while (urgentQueue.length === 0 && bgQueue.length > 0 && activeReads < 4) {
          if (ws.bufferedAmount > 4 * 1024 * 1024 && activeReads > 0) {
            schedulePump(4);
            break;
          }
          const job = bgQueue.shift();
          if (!job || canceledReqs.has(job.reqId)) continue;
          activeReads++;
          (async () => {
            try {
              const ab = await hostReadRange(devId, job.path, job.start, job.end);
              sendReadReply(job, ab);
            } finally {
              activeReads--;
              pumpHostReads();
            }
          })();
        }
      }

      return {
        handleCancel(ids) {
          for (const id of ids) canceledReqs.add(Number(id));
          if (canceledReqs.size > 512) {
            const keep = Array.from(canceledReqs).slice(-256);
            canceledReqs.clear();
            for (const k of keep) canceledReqs.add(k);
          }
          for (let i = urgentQueue.length - 1; i >= 0; i--) {
            if (canceledReqs.has(urgentQueue[i].reqId)) urgentQueue.splice(i, 1);
          }
          for (let i = bgQueue.length - 1; i >= 0; i--) {
            if (canceledReqs.has(bgQueue[i].reqId)) bgQueue.splice(i, 1);
          }
        },
        enqueueRead(msg) {
          if (canceledReqs.has(msg.reqId)) return;
          const job = { reqId: msg.reqId, path: msg.path, start: msg.start, end: msg.end, urgent: !!msg.urgent };
          if (job.urgent) urgentQueue.push(job); else bgQueue.push(job);
          pumpHostReads();
        },
      };
    };

    async function handleHostP2pOffer(ws, hostDevId, msg) {
      if (typeof RTCPeerConnection !== 'function' || hostState.p2pPeers.size >= 6 || !msg.sdp) {
        try { ws.send(JSON.stringify({ reqId: msg.reqId, ok: false })); } catch (_) {}
        return;
      }
      let pc = null;
      try {
        pc = new RTCPeerConnection({ iceServers: [] });
        hostState.p2pPeers.add(pc);
        const canceledP2pReqs = new Set();
        pc.onconnectionstatechange = () => {
          if (pc.connectionState === 'failed' || pc.connectionState === 'closed' || pc.connectionState === 'disconnected') {
            hostState.p2pPeers.delete(pc);
            try { pc.close(); } catch (_) {}
          }
        };
        pc.ondatachannel = ev => {
          const dc = ev.channel;
          dc.binaryType = 'arraybuffer';
          dc.bufferedAmountLowThreshold = 2 * 1024 * 1024;
          const MAX_P2P_BUFFERED = 12 * 1024 * 1024;
          const waitBufferResolvers = [];
          const flushBufferWaiters = () => {
            while (waitBufferResolvers.length > 0) {
              const fn = waitBufferResolvers.shift();
              fn();
            }
          };
          dc.onbufferedamountlow = flushBufferWaiters;
          dc.onclose = flushBufferWaiters;
          dc.onerror = flushBufferWaiters;
          const waitBufferDrain = () => {
            if (dc.bufferedAmount <= MAX_P2P_BUFFERED || dc.readyState !== 'open') return Promise.resolve();
            return new Promise(r => { waitBufferResolvers.push(r); });
          };
          let p2pTxBuf = new Uint8Array(0);
          let p2pTxView = null;
          const ctrlPkt = new Uint8Array(8);
          const ctrlView = new DataView(ctrlPkt.buffer);
          const sendCtrlPkt = (reqId, flags) => {
            if (dc.readyState !== 'open') return;
            ctrlView.setInt32(0, reqId, false);
            ctrlView.setInt32(4, flags, false);
            dc.send(ctrlPkt);
          };
          dc.onmessage = async mev => {
            if (typeof mev.data !== 'string') return;
            let cmd = null;
            try { cmd = JSON.parse(mev.data); } catch (_) { return; }
            if (!cmd) return;
            if (cmd.op === 'cancel' && Array.isArray(cmd.ids)) {
              for (const id of cmd.ids) canceledP2pReqs.add(Number(id));
              flushBufferWaiters();
              return;
            }
            if (cmd.op !== 'read') return;
            const reqId = Number(cmd.reqId);
            if (canceledP2pReqs.has(reqId)) return;
            try {
              const ab = await hostReadRange(hostDevId, cmd.path, cmd.start, cmd.end);
              if (canceledP2pReqs.has(reqId) || dc.readyState !== 'open') return;
              if (ab === null) {
                sendCtrlPkt(reqId, 2);
                return;
              }
              const payload = new Uint8Array(ab);
              const rawMaxMsg = (pc.sctp && Number(pc.sctp.maxMessageSize) > 0) ? Number(pc.sctp.maxMessageSize) : 65536;
              const maxSlice = Math.min(256 * 1024, Math.max(16384, rawMaxMsg - 16));
              const neededTx = 8 + maxSlice;
              if (p2pTxBuf.byteLength < neededTx) {
                p2pTxBuf = new Uint8Array(neededTx);
                p2pTxView = new DataView(p2pTxBuf.buffer);
              }
              for (let off = 0; off < payload.byteLength; off += maxSlice) {
                if (canceledP2pReqs.has(reqId) || dc.readyState !== 'open') return;
                if (dc.bufferedAmount > MAX_P2P_BUFFERED) await waitBufferDrain();
                if (canceledP2pReqs.has(reqId) || dc.readyState !== 'open') return;
                const endOff = Math.min(payload.byteLength, off + maxSlice);
                const sliceLen = endOff - off;
                p2pTxView.setInt32(0, reqId, false);
                p2pTxView.setInt32(4, 0, false);
                p2pTxBuf.set(payload.subarray(off, endOff), 8);
                const sendLen = 8 + sliceLen;
                dc.send(sendLen === p2pTxBuf.byteLength ? p2pTxBuf : p2pTxBuf.subarray(0, sendLen));
              }
              sendCtrlPkt(reqId, 1);
            } catch (_) {
              try {
                sendCtrlPkt(reqId, 2);
              } catch (_) {}
            }
          };
        };
        await pc.setRemoteDescription({ type: 'offer', sdp: msg.sdp });
        const ans = await pc.createAnswer();
        await pc.setLocalDescription(ans);
        await gatherIceWithTimeout(pc);
        const ansSdp = pc.localDescription && pc.localDescription.sdp ? pc.localDescription.sdp : '';
        try {
          ws.send(JSON.stringify({ reqId: msg.reqId, ok: !!ansSdp, sdp: ansSdp }));
        } catch (_) {}
      } catch (_) {
        if (pc) {
          hostState.p2pPeers.delete(pc);
          try { pc.close(); } catch (_) {}
        }
        try { ws.send(JSON.stringify({ reqId: msg.reqId, ok: false })); } catch (_) {}
      }
    }

    function openDataLane(hostDevId, hostSecret, sessionNonce, laneIdx) {
      if (!hostState.connected || hostState.activeDeviceId !== hostDevId || hostState.sessionNonce !== sessionNonce) return;
      const wsProto = location.protocol === 'https:' ? 'wss://' : 'ws://';
      const laneWs = new WebSocket(
        wsProto + location.host + '/ws/host?deviceId=' + encodeURIComponent(hostDevId) + '&role=data&lane=' + laneIdx
      );
      laneWs.binaryType = 'arraybuffer';
      hostState.dataSockets.push(laneWs);
      const dispatcher = createReadQueueDispatcher(laneWs, hostDevId);

      laneWs.onopen = () => {
        try {
          laneWs.send(JSON.stringify({
            type: 'hello-lane',
            hostSecret: hostSecret,
            sessionNonce: sessionNonce,
            lane: laneIdx,
          }));
        } catch (_) {}
      };
      laneWs.onmessage = ev => {
        if (ev.data instanceof ArrayBuffer) {
          hostHandleBinaryRpc(laneWs, ev.data);
          return;
        }
        if (typeof ev.data !== 'string') return;
        let msg = null;
        try { msg = JSON.parse(ev.data); } catch (_) { return; }
        if (!msg) return;
        if (msg.type === 'welcome-lane') return;
        if (msg.op === 'cancel' && Array.isArray(msg.ids)) {
          dispatcher.handleCancel(msg.ids);
        } else if (msg.op === 'read') {
          dispatcher.enqueueRead(msg);
        }
      };
      laneWs.onclose = () => {
        const idx = hostState.dataSockets.indexOf(laneWs);
        if (idx >= 0) hostState.dataSockets.splice(idx, 1);
        if (hostState.connected && hostState.activeDeviceId === hostDevId && hostState.sessionNonce === sessionNonce) {
          setTimeout(() => {
            if (hostState.connected && hostState.activeDeviceId === hostDevId && hostState.sessionNonce === sessionNonce) {
              openDataLane(hostDevId, hostSecret, sessionNonce, laneIdx);
            }
          }, 1000);
        }
      };
      laneWs.onerror = () => {
        try { laneWs.close(); } catch (_) {}
      };
    }

    const openSocket = hostSecret => new Promise((resolve, reject) => {
      const wsProto = location.protocol === 'https:' ? 'wss://' : 'ws://';
      const ws = new WebSocket(wsProto + location.host + '/ws/host?deviceId=' + encodeURIComponent(devId));
      ws.binaryType = 'arraybuffer';
      let settled = false;
      const dispatcher = createReadQueueDispatcher(ws, devId);

      ws.onopen = () => {
        ws.send(JSON.stringify({
          type: 'hello',
          hostSecret: hostSecret,
          roots: getHostRoots(devId).map(r => r.name),
          writableRoots: getHostWritableRootNames(devId),
        }));
      };

      ws.onmessage = async ev => {
        if (ev.data instanceof ArrayBuffer) {
          hostHandleBinaryRpc(ws, ev.data);
          return;
        }
        if (typeof ev.data !== 'string') return;
        let msg = null;
        try { msg = JSON.parse(ev.data); } catch (_) { return; }
        if (!msg) return;
        if (msg.type === 'welcome') {
          hostState.sessionNonce = msg.sessionNonce || '';
          if (!settled) {
            settled = true;
            resolve({ ws: ws, welcome: msg });
          }
          return;
        }
        if (msg.op === 'cancel' && Array.isArray(msg.ids)) {
          dispatcher.handleCancel(msg.ids);
          return;
        }
        if (msg.op === 'list') {
          const r = await hostListDirectory(devId, msg.path);
          try { ws.send(JSON.stringify(Object.assign({ reqId: msg.reqId }, r))); } catch (_) {}
        } else if (msg.op === 'stat') {
          const st = await hostStat(devId, msg.path);
          try { ws.send(JSON.stringify({ reqId: msg.reqId, ok: !!st, entry: st })); } catch (_) {}
        } else if (msg.op === 'mkdir') {
          const r = await hostCreateDirectory(devId, msg.path, msg.name);
          try { ws.send(JSON.stringify(Object.assign({ reqId: msg.reqId }, r))); } catch (_) {}
        } else if (msg.op === 'write_init') {
          const r = await hostInitWrite(devId, msg);
          try { ws.send(JSON.stringify(Object.assign({ reqId: msg.reqId }, r))); } catch (_) {}
        } else if (msg.op === 'write_finish') {
          const r = await hostFinishWrite(devId, msg);
          try { ws.send(JSON.stringify(Object.assign({ reqId: msg.reqId }, r))); } catch (_) {}
        } else if (msg.op === 'write_abort') {
          await hostAbortWrite(msg.writeId);
        } else if (msg.op === 'p2p-offer') {
          handleHostP2pOffer(ws, devId, msg);
        } else if (msg.op === 'read') {
          dispatcher.enqueueRead(msg);
        }
      };

      ws.onclose = async ev => {
        if (!settled) {
          settled = true;
          reject(new Error(ev.reason || 'Connection closed (' + ev.code + ')'));
          return;
        }
        if (hostState.ws === ws) {
          cleanupHostSocketState();
          await refreshDevices(false);
        }
      };

      ws.onerror = () => {
        if (!settled) {
          settled = true;
          reject(new Error('WebSocket connection failed'));
        }
      };
    });

    const opened = await openSocket(secret);
    const activeWs = opened.ws;
    const welcomeMsg = opened.welcome || {};
    hostState.activeDeviceId = devId;
    hostState.ws = activeWs;
    hostState.sessionNonce = welcomeMsg.sessionNonce || '';
    hostState.connected = true;
    hostState.connecting = false;
    const laneCount = Math.min(4, Math.max(0, Number(welcomeMsg.recommendedLanes) || 0));
    if (hostState.sessionNonce && laneCount > 0) {
      for (let l = 1; l <= laneCount; l++) {
        openDataLane(devId, secret, hostState.sessionNonce, l);
      }
    }
    if (hostState.heartbeatTimer) clearInterval(hostState.heartbeatTimer);
    hostState.heartbeatTimer = setInterval(() => {
      if (hostState.ws && hostState.ws.readyState === 1) {
        try { hostState.ws.send('{"type":"heartbeat"}'); } catch (_) {}
      }
      for (const dws of hostState.dataSockets) {
        if (dws && dws.readyState === 1) {
          try { dws.send('{"type":"heartbeat"}'); } catch (_) {}
        }
      }
    }, 4000);
    if (navigator.wakeLock && typeof navigator.wakeLock.request === 'function') {
      navigator.wakeLock.request('screen').then(wl => { hostState.wakeLock = wl; }).catch(() => {});
    }
    await refreshDevices(false);
    if (state.activeDeviceId === devId && !el('remoteOfflineStage').classList.contains('hidden')) {
      loadDir(state.pathByDevice[devId] || '/', false);
    }
  } catch (err) {
    cleanupHostSocketState();
    hostState.lastError = (err && err.message) ? err.message : 'Unable to start device server';
    renderOfflineStage(getDeviceById(devId));
  }
}

function cleanupHostSocketState() {
  if (hostState.heartbeatTimer) {
    clearInterval(hostState.heartbeatTimer);
    hostState.heartbeatTimer = null;
  }
  if (hostState.wakeLock) {
    try { hostState.wakeLock.release(); } catch (_) {}
    hostState.wakeLock = null;
  }
  hostState.sessionNonce = '';
  const lanes = hostState.dataSockets.splice(0, hostState.dataSockets.length);
  for (const dws of lanes) {
    try { dws.close(1000, 'Host stopped'); } catch (_) {}
  }
  for (const pc of hostState.p2pPeers) {
    try { pc.close(); } catch (_) {}
  }
  hostState.p2pPeers.clear();
  for (const [, st] of hostState.writeStreams) {
    try { st.writable.abort(); } catch (_) {}
  }
  hostState.writeStreams.clear();
  hostState.fsaDirCache.clear();
  hostState.fsaFileCache.clear();
  hostState.ws = null;
  hostState.connected = false;
  hostState.connecting = false;
  hostState.activeDeviceId = null;
}

function stopHostServer() {
  const ws = hostState.ws;
  cleanupHostSocketState();
  if (ws) {
    try { ws.close(1000, 'Stopped by host'); } catch (_) {}
  }
  renderHostLiveBanner();
}

async function addNewDeviceTab() {
  const name = await openPrompt('Device name (e.g., Windows Laptop)', 'Windows Laptop');
  if (!name) return;
  const res = await fetch('/api/devices', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ name: name, kind: 'browser' }),
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok || !data.device) {
    await openNotice('Unable to Add Device', data.error || 'Unable to add device tab.');
    return;
  }
  if (data.hostSecret) {
    localStorage.setItem('servy_host_secret_' + data.device.id, data.hostSecret);
    hostState.ownedDeviceIds.add(data.device.id);
  }
  await refreshDevices(false);
  selectDeviceTab(data.device.id);
}

async function renameCurrentDevice(dev) {
  if (!dev || dev.id === 'phone' || !isDeviceOwner(dev.id)) return;
  const next = await openPrompt('Rename device tab', dev.name);
  if (!next || next === dev.name) return;
  const secret = localStorage.getItem('servy_host_secret_' + dev.id) || '';
  const res = await fetch('/api/devices/rename', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ deviceId: dev.id, name: next, hostSecret: secret }),
  });
  if (!res.ok) {
    const err = await res.json().catch(() => ({}));
    await openNotice('Unable to Rename Device', err.error || 'Unable to rename device.');
    return;
  }
  await refreshDevices(false);
}

async function removeCurrentDevice(dev) {
  if (!dev || dev.id === 'phone' || !isDeviceOwner(dev.id)) return;
  if (hostState.activeDeviceId === dev.id) stopHostServer();
  const secret = localStorage.getItem('servy_host_secret_' + dev.id) || '';
  const res = await fetch('/api/devices/remove', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ deviceId: dev.id, hostSecret: secret }),
  });
  if (!res.ok) {
    const err = await res.json().catch(() => ({}));
    await openNotice('Unable to Remove Device', err.error || 'Unable to remove device.');
    return;
  }
  localStorage.removeItem('servy_host_secret_' + dev.id);
  hostState.ownedDeviceIds.delete(dev.id);
  delete hostState.rootsByDevice[dev.id];
  state.activeDeviceId = 'phone';
  await refreshDevices(false);
  loadDir(state.pathByDevice.phone || '/');
}

async function selectDeviceTab(devId) {
  const targetId = devId || 'phone';
  if (targetId !== state.activeDeviceId) {
    state.pathByDevice[state.activeDeviceId] = state.path;
    state.activeDeviceId = targetId;
    state.entries = [];
    state.entriesSig = '';
    state.totalCount = 0;
    state.hasMore = false;
    state.loadingMore = false;
    state.loadedServerFilter = 'ALL';
    state.loadedServerQuery = '';
    state.search = '';
    state.filter = 'ALL';
    state.selectedPaths.clear();
    state.lastSelectedIdx = -1;
    syncBatchToolbar();
    if (el('searchInput')) el('searchInput').value = '';
    if (el('filterPills')) {
      el('filterPills').querySelectorAll('.pill').forEach(p => p.classList.toggle('active', p.dataset.kind === 'ALL'));
    }
    if (isDeviceOwner(targetId)) {
      await restoreSavedHostRoots(targetId);
    }
  }
  renderDeviceTabsBar();
  const nextPath = state.pathByDevice[targetId] || '/';
  loadDir(nextPath, false);
  refreshPlaybackProgress(targetId);
}

function renderDeviceTabsBar() {
  const bar = el('deviceTabsBar');
  if (!bar) return;
  const devs = state.devices && state.devices.length ? state.devices : [{ id: 'phone', name: 'This Phone', kind: 'phone', online: true }];
  let html = devs.map(d => {
    const active = d.id === state.activeDeviceId ? ' active' : '';
    const dotCls = d.online ? 'dev-tab-dot online' : 'dev-tab-dot';
    const iconSvg = d.id === 'phone'
      ? '<svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><rect x="5" y="2" width="14" height="20" rx="2"/><line x1="12" y1="18" x2="12.01" y2="18"/></svg>'
      : '<svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><rect x="2" y="3" width="20" height="14" rx="2"/><line x1="8" y1="21" x2="16" y2="21"/><line x1="12" y1="17" x2="12" y2="21"/></svg>';
    const statusTxt = d.online ? 'Live' : 'Offline';
    return '<button type="button" class="dev-tab' + active + '" data-dev-id="' + escHtml(d.id) + '">' +
      '<span class="' + dotCls + '"></span>' +
      iconSvg +
      '<span>' + escHtml(d.name) + '</span>' +
      '<span class="dev-tab-status">&middot; ' + statusTxt + '</span>' +
    '</button>';
  }).join('');
  html += '<button type="button" id="addDeviceTabBtn" class="dev-add-btn">+ Add Device</button>';
  bar.innerHTML = html;
  bar.querySelectorAll('[data-dev-id]').forEach(btn => {
    btn.onclick = () => selectDeviceTab(btn.dataset.devId);
  });
  const addBtn = el('addDeviceTabBtn');
  if (addBtn) addBtn.onclick = addNewDeviceTab;
}

function renderOfflineStage(dev) {
  const stage = el('remoteOfflineStage');
  if (!stage) return;
  const devName = dev ? dev.name : 'Device';
  const devId = dev ? dev.id : state.activeDeviceId;
  const owner = isDeviceOwner(devId);

  if (!owner) {
    stage.innerHTML =
      '<div class="offline-big-title">OFFLINE</div>' +
      '<div class="offline-sub"><strong>' + escHtml(devName) + '</strong> is offline. Waiting for <strong>' + escHtml(devName) + '</strong> to start its server.</div>';
    return;
  }

  const roots = getHostRoots(devId);
  const hasFsa = typeof window.showDirectoryPicker === 'function';
  const folderHint = hasFsa
    ? 'Live folders stay synced automatically while this browser stays open.'
    : 'Using HTTP folder selection (enable HTTPS in Servy phone Settings for live File System Access handles).';
  const chipsHtml = roots.length
    ? roots.map((r, idx) =>
        '<span class="host-folder-chip">' +
          escHtml(r.name) +
          '<button type="button" class="host-rm-root" data-idx="' + idx + '" title="Remove folder">&times;</button>' +
        '</span>'
      ).join('')
    : '<span class="host-panel-hint">No folders added yet.</span>';

  const errHtml = hostState.lastError
    ? '<div style="font-size:12px;color:var(--danger);font-weight:600;">' + escHtml(hostState.lastError) + '</div>'
    : '';

  const anotherLiveElsewhere = hostState.connected && hostState.activeDeviceId && hostState.activeDeviceId !== devId;
  const startLabel = hostState.connecting ? 'Starting...' : 'Start Server';
  const startDisabled = hostState.connecting || anotherLiveElsewhere;

  const writeToggleLabel = hostState.allowIncomingWrites ? 'Uploads: On' : 'Uploads: Read-Only';
  const writeToggleCls = hostState.allowIncomingWrites ? 'btn btn-soft' : 'btn btn-danger-soft';

  stage.innerHTML =
    '<div class="offline-big-title">OFFLINE</div>' +
    '<div class="offline-sub"><strong>' + escHtml(devName) + '</strong> is not sharing right now. Select folders and press <strong>Start Server</strong> on this device.</div>' +
    '<div class="host-panel-card">' +
      '<div class="host-panel-head">' +
        '<span class="host-panel-title">Your device controls (' + escHtml(devName) + ')</span>' +
      '</div>' +
      '<div class="host-panel-hint">' + escHtml(folderHint) + '</div>' +
      '<div class="host-folder-list">' + chipsHtml + '</div>' +
      errHtml +
      '<div class="host-actions-row">' +
        '<button type="button" id="hostAddFolderBtn" class="btn btn-soft">+ Select Folder</button>' +
        (hasFsa ? '<button type="button" id="hostWriteToggleBtn" class="' + writeToggleCls + '">' + writeToggleLabel + '</button>' : '') +
        '<button type="button" id="hostStartBtn" class="btn btn-primary"' + (startDisabled ? ' disabled' : '') + '>' + startLabel + '</button>' +
      '</div>' +
      (anotherLiveElsewhere ? '<div class="host-panel-hint" style="color:var(--vlc);">This browser tab is already hosting another device. Stop it first to host here.</div>' : '') +
      '<div class="host-manage-row">' +
        '<span class="host-panel-hint">Only this browser can start, rename, or remove this device</span>' +
        '<div style="display:flex;gap:8px;">' +
          '<button type="button" id="hostRenameTabBtn" class="btn btn-soft" style="height:30px;padding:0 10px;font-size:12px;">Rename</button>' +
          '<button type="button" id="hostRemoveTabBtn" class="btn btn-danger-soft" style="height:30px;padding:0 10px;font-size:12px;">Remove Tab</button>' +
        '</div>' +
      '</div>' +
    '</div>';

  stage.querySelectorAll('.host-rm-root').forEach(b => {
    b.onclick = () => removeHostRootAt(devId, Number(b.dataset.idx));
  });
  el('hostAddFolderBtn').onclick = () => pickHostFolders(devId);
  if (el('hostWriteToggleBtn')) el('hostWriteToggleBtn').onclick = () => toggleHostWrites(devId);
  el('hostStartBtn').onclick = () => startHostServer(devId);
  el('hostRenameTabBtn').onclick = () => renameCurrentDevice(dev);
  el('hostRemoveTabBtn').onclick = () => removeCurrentDevice(dev);
}

function renderHostLiveBanner() {
  const banner = el('hostLiveBanner');
  if (!banner) return;
  const hostedId = hostState.activeDeviceId;
  if (!hostState.connected || !hostedId || !isDeviceOwner(hostedId)) {
    banner.classList.add('hidden');
    return;
  }
  const viewingHosted = state.activeDeviceId === hostedId;
  if (!viewingHosted) {
    const hostedDev = getDeviceById(hostedId);
    const hostedName = hostedDev ? hostedDev.name : 'Your Device';
    banner.innerHTML =
      '<div class="host-live-left">' +
        '<span class="dev-tab-dot online"></span>' +
        '<span>Sharing <strong>' + escHtml(hostedName) + '</strong> live in the background</span>' +
      '</div>' +
      '<div style="display:flex;align-items:center;gap:8px;flex-wrap:wrap;">' +
        '<button type="button" id="hostLiveSwitchBtn" class="btn btn-soft" style="height:32px;font-size:12px;">Open Tab</button>' +
        '<button type="button" id="hostStopBtn" class="btn btn-danger-soft" style="height:32px;font-size:12px;">Stop Server</button>' +
      '</div>';
    banner.classList.remove('hidden');
    el('hostLiveSwitchBtn').onclick = () => selectDeviceTab(hostedId);
    el('hostStopBtn').onclick = () => {
      stopHostServer();
      refreshDevices(false);
    };
    return;
  }

  const roots = getHostRoots(hostedId);
  const writableCount = getHostWritableRootNames(hostedId).length;
  const chipsHtml = roots.map((r, idx) =>
    '<span class="host-folder-chip">' +
      escHtml(r.name) +
      (r.kind === 'fsa' && r.writable && hostState.allowIncomingWrites ? ' <span style="font-size:10px;opacity:0.75;">(R/W)</span>' : '') +
      '<button type="button" class="host-live-rm" data-idx="' + idx + '" title="Unshare folder">&times;</button>' +
    '</span>'
  ).join('');
  const liveWriteLabel = hostState.allowIncomingWrites && writableCount > 0 ? 'Uploads: On' : 'Uploads: Read-Only';
  const liveWriteCls = hostState.allowIncomingWrites && writableCount > 0 ? 'btn btn-soft' : 'btn btn-danger-soft';
  banner.innerHTML =
    '<div class="host-live-left">' +
      '<span class="dev-tab-dot online"></span>' +
      '<span>Sharing Live from this browser</span>' +
      '<div class="host-folder-list">' + chipsHtml + '</div>' +
    '</div>' +
    '<div style="display:flex;align-items:center;gap:8px;flex-wrap:wrap;">' +
      '<button type="button" id="hostLiveAddBtn" class="btn btn-soft" style="height:32px;font-size:12px;">+ Add Folder</button>' +
      (typeof window.showDirectoryPicker === 'function' ? '<button type="button" id="hostLiveWriteToggleBtn" class="' + liveWriteCls + '" style="height:32px;font-size:12px;">' + liveWriteLabel + '</button>' : '') +
      '<button type="button" id="hostStopBtn" class="btn btn-danger-soft" style="height:32px;font-size:12px;">Stop Server</button>' +
    '</div>';
  banner.classList.remove('hidden');
  banner.querySelectorAll('.host-live-rm').forEach(b => {
    b.onclick = () => removeHostRootAt(hostedId, Number(b.dataset.idx));
  });
  el('hostLiveAddBtn').onclick = () => pickHostFolders(hostedId);
  if (el('hostLiveWriteToggleBtn')) el('hostLiveWriteToggleBtn').onclick = () => toggleHostWrites(hostedId);
  el('hostStopBtn').onclick = () => {
    stopHostServer();
    refreshDevices(false);
  };
}

async function refreshDevices(fromLongPoll) {
  try {
    const prevDev = getDeviceById(state.activeDeviceId);
    const wasOnline = prevDev ? !!prevDev.online : true;
    const prevRootsSig = prevDev ? JSON.stringify(prevDev.roots || []) : '';

    let res;
    if (fromLongPoll && state.devicesRev > 0) {
      const ctrl = new AbortController();
      state.devicePollAbort = ctrl;
      res = await fetch('/api/devices?waitRev=' + state.devicesRev + '&timeoutMs=12000', { signal: ctrl.signal });
    } else {
      res = await fetch('/api/devices');
    }
    if (res.status === 401) {
      stopDevicePollLoop();
      init();
      return false;
    }
    if (!res.ok) return true;
    const data = await res.json();
    const nextDevices = Array.isArray(data.devices) ? data.devices : [];
    state.devices = nextDevices;
    state.devicesRev = Number(data.revision || 0);
    await syncDeviceOwnership(nextDevices);

    if (!getDeviceById(state.activeDeviceId)) {
      state.activeDeviceId = 'phone';
      state.path = state.pathByDevice.phone || '/';
      renderDeviceTabsBar();
      loadDir(state.path, false);
      return true;
    }
    renderDeviceTabsBar();
    renderHostLiveBanner();

    const curDev = getDeviceById(state.activeDeviceId);
    const nowOnline = curDev ? !!curDev.online : false;
    const nowRootsSig = curDev ? JSON.stringify(curDev.roots || []) : '';
    if (state.activeDeviceId !== 'phone') {
      if (wasOnline !== nowOnline) {
        if (nowOnline) loadDir(state.pathByDevice[state.activeDeviceId] || '/', false);
        else loadDir('/', false);
      } else if (!nowOnline && !hostState.connecting) {
        renderOfflineStage(curDev);
      } else if (nowOnline && prevRootsSig !== nowRootsSig && state.path === '/') {
        loadDir('/', true);
      }
    }
    return true;
  } catch (err) {
    if (err && err.name === 'AbortError') return false;
    return true;
  }
}

async function startDevicePollLoop() {
  if (state.devicePollRunning) return;
  state.devicePollRunning = true;
  try {
    while (state.devicePollRunning) {
      if (el('appShell').classList.contains('hidden')) break;
      const keepGoing = await refreshDevices(true);
      if (!keepGoing) break;
      await new Promise(r => setTimeout(r, 300));
    }
  } finally {
    state.devicePollRunning = false;
  }
}

function stopDevicePollLoop() {
  state.devicePollRunning = false;
  if (state.devicePollAbort) {
    try { state.devicePollAbort.abort(); } catch (_) {}
    state.devicePollAbort = null;
  }
}

window.addEventListener('beforeunload', () => {
  if (vlc.itemPath && typeof vlc.flushProgressFn === 'function') {
    try { vlc.flushProgressFn(true, false, true); } catch (_) {}
  }
  stopHostServer();
  stopDevicePollLoop();
});

let deferredInstallPrompt = null;

function isStandalonePwa() {
  try {
    return (window.matchMedia && window.matchMedia('(display-mode: standalone)').matches) ||
      window.navigator.standalone === true;
  } catch (_) {
    return false;
  }
}

function syncPwaInstallUi() {
  const topBtn = el('pwaInstallBtn');
  const wsBtn = el('wsInstallBtn');
  const wsHint = el('wsInstallHint');
  const installed = isStandalonePwa();
  if (topBtn) {
    topBtn.classList.toggle('hidden', installed || !deferredInstallPrompt);
  }
  if (wsBtn && wsHint) {
    if (installed) {
      wsBtn.textContent = 'Installed';
      wsBtn.disabled = true;
      wsHint.textContent = 'Running in standalone app window';
    } else if (deferredInstallPrompt) {
      wsBtn.textContent = 'Install';
      wsBtn.disabled = false;
      wsHint.textContent = 'Ready to install as a standalone app';
    } else {
      wsBtn.textContent = 'How to Install';
      wsBtn.disabled = false;
      wsHint.textContent = 'Use your browser menu to Add to Home Screen or Install';
    }
  }
}

function showPwaManualHelp() {
  const modal = el('pwaInstallModal');
  const body = el('pwaModalBody');
  if (!modal || !body) return;
  const ua = (navigator.userAgent || '').toLowerCase();
  const isIos = /iphone|ipad|ipod/.test(ua);
  if (isIos) {
    body.textContent = 'Tap the Share button in Safari, then choose "Add to Home Screen" to launch Servy fullscreen like a native app.';
  } else if (!window.isSecureContext) {
    body.textContent = 'Browsers require HTTPS to install web apps. Switch Servy back to HTTPS on the host phone, trust the address, and click Install again.';
  } else {
    body.textContent = 'Open your browser menu (⋮ or …) and choose "Install Servy" or "Add to Home Screen" to launch Servy in its own window.';
  }
  modal.classList.remove('hidden');
}

async function triggerPwaInstall() {
  if (isStandalonePwa()) return;
  if (deferredInstallPrompt) {
    try {
      const promptFn = deferredInstallPrompt['prompt'];
      if (typeof promptFn === 'function') {
        promptFn.call(deferredInstallPrompt);
      }
      await deferredInstallPrompt.userChoice;
    } catch (_) {}
    deferredInstallPrompt = null;
    syncPwaInstallUi();
    return;
  }
  showPwaManualHelp();
}

if (el('pwaInstallBtn')) el('pwaInstallBtn').onclick = triggerPwaInstall;
if (el('wsInstallBtn')) el('wsInstallBtn').onclick = triggerPwaInstall;
if (el('pwaModalClose')) el('pwaModalClose').onclick = () => el('pwaInstallModal').classList.add('hidden');
if (el('pwaModalOk')) el('pwaModalOk').onclick = () => el('pwaInstallModal').classList.add('hidden');
if (el('pwaInstallModal')) {
  el('pwaInstallModal').onclick = e => {
    if (e.target === el('pwaInstallModal')) el('pwaInstallModal').classList.add('hidden');
  };
}

window.addEventListener('beforeinstallprompt', e => {
  e.preventDefault();
  deferredInstallPrompt = e;
  syncPwaInstallUi();
});

window.addEventListener('appinstalled', () => {
  deferredInstallPrompt = null;
  syncPwaInstallUi();
  toast('Servy installed as an app');
});

if ('serviceWorker' in navigator && (window.isSecureContext || location.hostname === 'localhost' || location.hostname === '127.0.0.1')) {
  window.addEventListener('load', () => {
    navigator.serviceWorker.register('/sw.js', { scope: '/' }).catch(() => {});
  });
}

applyWebTheme(state.themePref, false);
syncPwaInstallUi();
init();
</script>
</body>
</html>
""".trimIndent()
}
