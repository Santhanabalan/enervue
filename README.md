# EnerVue

EnerVue is a fluid Android app for monitoring GeoCon IoT solar inverters. You paste the public dashboard link for your
site once, and EnerVue turns the raw logger telemetry into live status, analytics, outage tracking and background
alerts.

Nothing about a site is hardcoded. The logger serial, name, capacity, coordinates and API host all come from the
link the user provides during setup. The link is verified against the API and stored on the device.

## Features

- **Setup:** paste a link, share it to EnerVue from any app, or open a `*.geocon-iot.com/public/…` deep link. EnerVue
  previews the parsed site, lets you fill in missing capacity or location, and verifies that the logger answers. It
  follows redirects and stores the API origin that actually responded.
- **Overview:** an animated live power gauge, energy-flow animation, status (generating, sleeping, offline, grid
  outage, fault), today vs the clear-sky expectation, yield, savings and CO₂. It also has an intraday PV/AC chart with
  day stepping and press-and-drag scrubbing, plus every live reading. The screen refreshes every minute while visible
  and supports pull-to-refresh.
- **Analytics:** 7D/30D/90D/1Y/All or a custom range. Daily energy loads first from a single request; detailed
  telemetry then streams in with a progress bar. The tab covers range KPIs, daily bars vs clear-sky with a trend line,
  monthly totals, a power heatmap, the hourly profile, inverter efficiency and thermal scatter, the grid voltage band,
  PV voltage and a daily breakdown. CSV export goes through the share sheet.
- **Events:** grid outages vs fault trips vs dawn/dusk shutdowns, with duration and estimated lost energy, plus logger
  uptime per day.
- **Settings:** multiple sites (switch, edit, open the original dashboard, remove), tariff, currency, CO₂ intensity,
  the clear-sky performance ratio, notifications and the offline cache.
- **Background monitoring:** WorkManager checks every site about every 15 minutes. It notifies when a site enters a
  grid outage, a fault or daylight silence, and again when it recovers. It also sends a summary after sunset.

## Build

Requirements: JDK 17+ (Gradle runs fine on JDK 25) and the Android SDK with platform `android-37.2` and build-tools
37.0.0.

```bash
./gradlew :app:assembleDebug            # debug APK
./gradlew :app:testDebugUnitTest        # JVM unit tests
./gradlew :app:assembleRelease          # R8-minified release APK (debug-signed for local installs)
```

| Toolchain | Version |
| --- | --- |
| Gradle | 9.9.4 |
| Android Gradle Plugin | 9.5.3 (built-in Kotlin) |
| Kotlin | 2.5.0 |
| Compose BOM | 2026.12.00 |
| compileSdk / targetSdk / minSdk | 37.2 / 37 / 26 |

### Baseline profile

The `:baselineprofile` module walks onboarding and, if you give it a link, every main screen, so the release build
ships ahead-of-time-compiled hot paths. The link is passed base64-encoded because `&` would break the device shell:

```bash
LINK='https://…/public/dashWebkitEx?sno=…'
./gradlew :app:generateBaselineProfile \
  -Pandroid.testInstrumentationRunnerArguments.geoconLink=$(printf '%s' "$LINK" | base64)
```

## Releases

Commits follow [Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/), and the version is
derived from them by [`.github/workflows/release.yml`](.github/workflows/release.yml):

- **Every push to `main`** checks the head commit. If it is `fix`/`perf`/`revert` the patch version is bumped, `feat`
  bumps the minor version, and a `!` or a `BREAKING CHANGE:` footer bumps the major version. The workflow then tags the
  commit and builds it. The first release is `v0.0.1`. Any other type (`docs`, `chore`, `ci`, …) skips the release.
- **Pushing a `vX.Y.Z` tag** yourself builds that exact version. Use it for manual releases.

Either way, CI runs the unit tests, builds the APK and AAB with `versionName` set from the tag and
`versionCode = major·1000000 + minor·1000 + patch`, and publishes a GitHub release with notes grouped by commit type.

Signing secrets: set `ENERVUE_KEYSTORE_BASE64` (`base64 -i release.jks`), `ENERVUE_KEYSTORE_PASSWORD`,
`ENERVUE_KEY_ALIAS` and `ENERVUE_KEY_PASSWORD`. Without them the build falls back to a throwaway debug key and
logs a warning.

## Architecture

```
app/src/main/java/app/enervue
├── domain/      pure Kotlin: link parser, telemetry model, analytics engine, site health and alert policy
├── data/        OkHttp telemetry client, per-day disk cache repository, DataStore site store
├── monitor/     WorkManager worker and notifications
└── ui/          Compose screens (setup, overview, history = analytics + events, settings), Canvas charts, theme
```

- **Single activity.** Navigation Compose with type-safe routes, plus a nested graph for the bottom tabs.
- **Fluid rendering.** Charts are hand-written Canvas code with geometry cached in `drawWithCache`. Reveal and
  scrubbing animate in the draw phase only. Analytics run on `Dispatchers.Default`, and immutable UI state is
  collected with `collectAsStateWithLifecycle`.
- **Caching.** Finished days are immutable and kept on disk. The current day is cached in memory for a minute, so
  revisiting a range costs no network traffic.

## The GeoCon API

EnerVue uses the same endpoint as the vendor's public dashboard: `GET {origin}/api/telemetry?sno=…&op=…`. The ops are
`live`, `gen`, `cr` (raw range), `tod` (one reading per day), `yg` (monthly) and `7d`/`mg`/`tg`. Each sample carries
PV, AC and grid readings, inverter temperature, the lifetime energy counter, 13 fault flags and relay states. Unknown
numeric channels (3-phase and hybrid loggers) are kept and shown generically.

Expected generation uses NOAA solar position and the Haurwitz clear-sky model × array kWp × performance ratio, capped
at the inverter rating. It ignores cloud, tilt and shading, so treat it as an upper bound.
