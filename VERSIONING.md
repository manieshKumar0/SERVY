# Servy Versioning Policy & Release Checklist

Servy follows **[Semantic Versioning (SemVer)](https://semver.org/)** (`MAJOR.MINOR.PATCH`) paired with a strictly increasing Android `versionCode`.

---

## 1. When to Bump Each Segment

| Bump | Format Example | When to Use |
| :--- | :--- | :--- |
| **PATCH** | `1.0.0` → `1.0.1` | Bug fixes, crash fixes, performance/seek tuning, security patches, UI layout/copy polish, lint or build fixes. |
| **MINOR** | `1.0.1` → `1.1.0` | New user-facing features, new UI controls/tabs, new media or network capabilities that remain backward compatible. Reset `PATCH` to `0`. |
| **MAJOR** | `1.x.y` → `2.0.0` | Breaking preference/protocol changes, incompatible upgrades, or major architectural/UX overhauls. Reset `MINOR` and `PATCH` to `0`. |

> **Android `versionCode` Rule:** Always increment `versionCode` by **`+1`** (`1` → `2` → `3` …) for every release build, regardless of whether the release is a PATCH, MINOR, or MAJOR bump. Google Play rejects uploads whose `versionCode` does not exceed the previous release.

---

## 2. Files to Keep in Sync

Whenever bumping the version, update all of these files together:

1. **`app/build.gradle.kts`** — Update `versionCode` (`+1`) and `versionName` (`"X.Y.Z"`).
2. **`README.md`** — Update the version badge (`Version-vX.Y.Z`), the GitHub Releases download filename (`Servy-vX.Y.Z.apk`), and release tag example (`vX.Y.Z`).
3. **`CHANGELOG.md`** — Record all changes under `[X.Y.Z]` with the release date (`Added`, `Changed`, `Fixed`, `Security`, `Removed`), and keep an `[Unreleased]` section at the top for upcoming work.

*(Note: The **Settings → About** card reads `BuildConfig.VERSION_NAME` and `BuildConfig.VERSION_CODE` automatically at build time—never hardcode version numbers in Kotlin or `strings.xml`.)*

---

## 3. Workflow & Notification Rule

For every completed feature set, fix batch, or release preparation:

1. Inspect `[Unreleased]` and recent changes to determine **PATCH**, **MINOR**, or **MAJOR** (or accumulate changes under `[Unreleased]` until ready to bump).
2. Sync `app/build.gradle.kts`, `README.md`, and `CHANGELOG.md`.
3. Tag GitHub releases to match `vX.Y.Z` (`git tag vX.Y.Z && git push origin vX.Y.Z`) so `.github/workflows/release.yml` builds and publishes `Servy-vX.Y.Z.apk` cleanly.
4. Always notify the user of the current or updated version and build number (`vX.Y.Z`, Build `#N`).
