<div align="center">

<img src=".github/assets/logo.svg" alt="EnerVue" width="112" />

# EnerVue

**Fluid Android monitoring and analytics for GeoCon IoT solar inverters.**

Paste your public dashboard link once. EnerVue turns the raw logger telemetry into live status, analytics, outage
tracking and background alerts.

[![Release](https://github.com/Santhanabalan/enervue/actions/workflows/release.yml/badge.svg)](https://github.com/Santhanabalan/enervue/actions/workflows/release.yml)
[![Latest release](https://img.shields.io/github/v/release/Santhanabalan/enervue?sort=semver&display_name=tag)](https://github.com/Santhanabalan/enervue/releases/latest)
[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)](#-build-from-source)
[![Kotlin 2.5](https://img.shields.io/badge/Kotlin-2.5-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)](https://developer.android.com/compose)
[![Conventional Commits](https://img.shields.io/badge/Conventional%20Commits-1.0.0-FE5196?logo=conventionalcommits&logoColor=white)](https://www.conventionalcommits.org/en/v1.0.0/)

[Download](https://github.com/Santhanabalan/enervue/releases/latest) ·
[Features](#-features) ·
[Build](#-build-from-source) ·
[Releases](#-releases) ·
[Architecture](#-architecture)

</div>

---

## ✨ Features

Nothing about a site is hardcoded. The logger serial, name, capacity, coordinates and API host all come from the
link you provide during setup. EnerVue verifies the link against the API and stores it on the device.

| | |
| --- | --- |
| 🔗 **One-link setup** | Paste a link, share it to EnerVue from any app, or open a `*.geocon-iot.com/public/…` deep link. EnerVue previews the parsed site, lets you fill in missing capacity or location, and checks that the logger answers. |
| ☀️ **Live overview** | Animated power gauge and energy flow; status (generating, sleeping, offline, grid outage, fault); today's energy vs the clear-sky expectation; yield, savings and CO₂. Includes an intraday PV/AC chart with day stepping and press-and-drag scrubbing. Refreshes every minute and supports pull-to-refresh. |
| 📊 **Analytics** | 7D / 30D / 90D / 1Y / All or a custom range. Covers daily bars vs clear-sky with a trend line, monthly totals, a power heatmap, the hourly profile, efficiency and thermal scatter, the grid voltage band and a daily breakdown. CSV export goes through the share sheet. |
| ⚡ **Events** | Tells grid outages, fault trips and dawn/dusk shutdowns apart, with duration and estimated lost energy, plus logger uptime per day. |
| 🔔 **Background alerts** | Checks every site about every 15 minutes. Notifies on outages, faults and loggers that go silent in daylight, again on recovery, and sends a summary after sunset. |
| ⚙️ **Multi-site & settings** | Switch, edit or remove sites; set tariff, currency and CO₂ intensity; tune the clear-sky performance ratio; manage the offline cache. |

## 📦 Install

Download the latest APK from [**Releases**](https://github.com/Santhanabalan/enervue/releases/latest) and open it on
your phone. It needs Android 8.0 or newer. Then paste or share your GeoCon dashboard link.

## 🛠 Build from source

Requires JDK 17+ and the Android SDK with platform `android-37.2` and build-tools `37.0.0`.

```bash
git clone https://github.com/Santhanabalan/enervue.git && cd enervue
./gradlew :app:assembleDebug            # debug APK
./gradlew :app:testDebugUnitTest        # JVM unit tests
./gradlew :app:assembleRelease          # R8-minified release APK (debug-signed for local installs)
```

<details>
<summary><b>Toolchain</b></summary>

| Tool | Version |
| --- | --- |
| Gradle | 9.9.4 |
| Android Gradle Plugin | 9.5.3 (built-in Kotlin) |
| Kotlin | 2.5.0 |
| Compose BOM | 2026.12.00 |
| compileSdk / targetSdk / minSdk | 37.2 / 37 / 26 |

</details>

<details>
<summary><b>Baseline profile</b></summary>

The `:baselineprofile` module walks onboarding and, if you give it a link, every main screen, so the release build
ships ahead-of-time-compiled hot paths. Pass the link base64-encoded, because `&` would break the device shell:

```bash
LINK='https://…/public/dashWebkitEx?sno=…'
./gradlew :app:generateBaselineProfile \
  -Pandroid.testInstrumentationRunnerArguments.geoconLink=$(printf '%s' "$LINK" | base64)
```

</details>

## 🚀 Releases

Commits follow [Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/).
[`release.yml`](.github/workflows/release.yml) derives each version from them:

| Head commit pushed to `main` | Result |
| --- | --- |
| `fix:` · `perf:` · `revert:` | patch release, e.g. `v0.1.0 → v0.1.1` |
| `feat:` | minor release, e.g. `v0.1.1 → v0.2.0` |
| `feat!:` or a `BREAKING CHANGE:` footer | major release, e.g. `v0.2.0 → v1.0.0` |
| `docs:` · `chore:` · `ci:` · … | no release |

The first release is `v0.0.1`. Pushing a `vX.Y.Z` tag yourself builds that exact version, which is how manual
releases work. Each release runs the unit tests and builds a signed APK and AAB, with `versionCode =
major·1000000 + minor·1000 + patch`. It is then published with notes grouped by commit type.

<details>
<summary><b>Signing secrets</b></summary>

Set `ENERVUE_KEYSTORE_BASE64` (`base64 -i release.jks`), `ENERVUE_KEYSTORE_PASSWORD`, `ENERVUE_KEY_ALIAS` and
`ENERVUE_KEY_PASSWORD`. Without them the build falls back to a throwaway debug key and logs a warning.

</details>

## 🏗 Architecture

```
app/src/main/java/app/enervue
├── domain/   pure Kotlin: link parser, telemetry model, analytics engine, site health, alert policy
├── data/     OkHttp telemetry client, per-day disk cache, DataStore site store
├── monitor/  WorkManager worker and notifications
└── ui/       Compose screens (setup, overview, analytics, events, settings), Canvas charts, theme
```

- **Single activity:** Navigation Compose with type-safe routes and a nested graph for the bottom tabs.
- **Fluid rendering:** Charts are hand-written Canvas code with geometry cached in `drawWithCache`. Reveal and
  scrubbing animate in the draw phase only. Analytics run on `Dispatchers.Default`.
- **Offline-friendly:** Finished days are immutable and kept on disk. The current day is cached in memory for a
  minute, so revisiting a range costs no network traffic.

<details>
<summary><b>The GeoCon API</b></summary>

EnerVue uses the same endpoint as the vendor's public dashboard: `GET {origin}/api/telemetry?sno=…&op=…`. The ops are
`live`, `gen`, `cr` (raw range), `tod` (one reading per day), `yg` (monthly) and `7d` / `mg` / `tg`. Each sample
carries PV, AC and grid readings, inverter temperature, the lifetime energy counter, 13 fault flags and relay states.
Unknown numeric channels from 3-phase and hybrid loggers are kept and shown generically.

Expected generation uses NOAA solar position and the Haurwitz clear-sky model × array kWp × performance ratio, capped
at the inverter rating. It ignores cloud, tilt and shading, so treat it as an upper bound.

</details>

## 🤝 Contributing

Issues and pull requests are welcome. Please use [Conventional Commit](https://www.conventionalcommits.org/en/v1.0.0/)
messages, because they drive the version number and release notes.

<div align="center">
<sub>EnerVue is an independent project and is not affiliated with GeoCon IoT.</sub>
</div>
