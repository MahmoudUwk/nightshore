# Nightshore

[![License: GPL-3.0-or-later](https://img.shields.io/badge/license-GPL--3.0--or--later-a8c7fa?style=flat-square)](LICENSE)
[![Android 12+](https://img.shields.io/badge/Android-12%2B%20(API%2031)-ead9b5?style=flat-square)](widgets/build.gradle.kts)
[![No Telemetry · No Ads · No AI](https://img.shields.io/badge/privacy-no%20telemetry%20%C2%B7%20no%20ads%20%C2%B7%20no%20AI-7ce3c3?style=flat-square)](#privacy)
[![Latest Release](https://img.shields.io/badge/download-latest%20APK-a8c7fa?style=flat-square)](https://github.com/MahmoudUwk/nightshore/releases/latest)

A lightweight, standalone Android home-screen widget suite with dynamic Material You colors and Inter/Outfit typography.

<p align="center">
  <img src="screenshots/showcase.png" alt="Nightshore widget suite showcase" width="100%" />
</p>

> All screenshots use **London** and **synthetic placeholder events** — no private calendar or personal location data.

---

## Install

Requires **Android 12 or newer** (including GrapheneOS). **No computer or ADB needed.**

1. **Download the APK:** Open the **[latest release](https://github.com/MahmoudUwk/nightshore/releases/latest)** on your phone, tap the **`.apk`** file under **Assets**, and tap **Install** *(allow installs from your browser or Files app if prompted)*.
2. **Keep updated (optional):** Add `https://github.com/MahmoudUwk/nightshore` in [Obtainium](https://obtainium.imranr.dev/) for automatic updates from GitHub Releases.

> **F-Droid:** Not listed yet. The repo is licensed `GPL-3.0-or-later` with Fastlane metadata and OFL font licenses; submission and buildserver toolchain review are planned next.

---

## Privacy

- **Lightweight** — ~4.6 MB shrunk release APK, widget animations **off by default**, no bundled media or Play Services.
- **Background work** — periodic WorkManager every 15 min (weather cache 25 min; news every 3 hours **only** when the AI briefing widget is placed), plus calendar-change triggers and local-only 1-minute countdown ticks within 61 minutes of an upcoming event (no network).
- **No telemetry** — no analytics, crash reporters, trackers, or device IDs.
- **No AI** — zero LLMs, ML models, or AI APIs. The **AI briefing** widget is just a reader for the public [HuggingNews](https://huggingnews.com/) Atom feed.
- **Network services queried (three URLs across two services)** — `api.open-meteo.com/v1/forecast`, `geocoding-api.open-meteo.com/v1/search`, and `huggingnews.com/feed.xml` (conditional `If-Modified-Since`, only when AI briefing is placed). If **Follow my location** is enabled, Android's built-in `Geocoder` resolves the city name from the coarse fix.
- **No ads, no accounts, no payments.**
- **Standalone** — no dependency on any other installed app. Tapping events or alarms uses standard Android intents only.

---

## Widgets

Every widget supports **Transparent**, **Outline**, and **Frosted glass** (adjustable opacity), follows your system Material You palette (or classic Nightshore blue), and disables motion by default.

### Weather & Weather strip
Current conditions, feels-like pill (switches to a rain/snow heads-up when precipitation is coming), and a 5-day or hourly row (tap to flip). Full size adds a 12-hour sparkline or daylight/moon arc. Expanding taller adds a live native clock, date, sunrise/sunset line, and day-progress hairline.

| Expanded with live clock & sparkline | Daylight / moon arc |
| :---: | :---: |
| <img src="screenshots/weather.png" alt="Weather widget expanded with live clock and sparkline" width="100%" /> | <img src="screenshots/weather_arc.png" alt="Weather widget with moon arc" width="100%" /> |

<p align="center">
  <img src="screenshots/weather_strip.png" alt="Weather strip widget" width="420" />
</p>

### Clock
Native `TextClock` (zero app wake-ups), date, day-progress hairline with sunrise/sunset ticks, and an optional second time zone.

<p align="center">
  <img src="screenshots/clock.png" alt="Clock widget with day progress hairline and second time zone" width="420" />
</p>

### System Pulse
Battery %, charging power (W), voltage, temperature, RAM, and per-core CPU frequency — read **100% locally** with zero extra permissions (`BatteryManager`, `ActivityManager`, and sandbox-readable `cpufreq` nodes, including GrapheneOS). Expand to 3 rows for an 8-core equalizer, or tap for the live oscilloscope sheet. Updates immediately on charger plug/unplug.

| Standard (2 rows) | Expanded with 8-core equalizer (3 rows) |
| :---: | :---: |
| <img src="screenshots/pulse.png" alt="System Pulse widget" width="100%" /> | <img src="screenshots/pulse_expanded.png" alt="System Pulse expanded with 8-core equalizer" width="100%" /> |

### AI briefing
Headlines from the HuggingNews Atom feed in a native scrolling list, with a Top Story spotlight, category stripes, and read-time tags. Tap any story to read it inside the app.

<p align="center">
  <img src="screenshots/news.png" alt="AI briefing news feed widget" width="380" />
</p>

### Agenda & Dashboard
Next-up countdown, quick-add button, and upcoming events from Android's local calendar store (`CalendarContract`). Dashboard combines weather and upcoming events side by side. *(Shown with synthetic demo events.)*

| Agenda (demo events) | Dashboard (weather + demo events) |
| :---: | :---: |
| <img src="screenshots/agenda.png" alt="Agenda widget with synthetic demo events" width="100%" /> | <img src="screenshots/dashboard.png" alt="Dashboard widget combining weather and demo events" width="100%" /> |

### Custom Wallpaper (image or silent video)
Pick any image (≤25 MB) for **Home**, **Lock**, or **Both**, or any video (≤100 MB, ≤60 s) using Android's built-in Photo Picker — **zero storage permissions** and **no bundled media**.
- **Audio is always stripped** losslessly (`MediaExtractor` + `MediaMuxer`) on import and verified video-only, so no audio decoder or audio track ever runs idly.
- Runs in an isolated `:wallpaper` process (never pins Compose/UI RAM), releases the hardware decoder whenever hidden behind an app or screen-off, hints the panel with the video's native frame rate, and pauses on a still frame in Battery Saver.
- Measured on a Pixel 10a with a 720×1280 @ 24 fps clip: **0% CPU** hidden or in Battery Saver, ~**0.5% total CPU** (~4.5% of 1 core) playing, **0 audio tracks**, **0 wakelocks**, **~56 MB PSS** hidden / **~79 MB PSS** playing (`+8.3 MB` graphics buffer). Static images use **0%** inside Nightshore (handled directly by Android).

---

## Setup

### Weather location
Tap an unset Weather widget — or open **Nightshore** → **Weather** → **Set location** (or **Location, time zone & units**):
- **Search any city/town** (Open-Meteo geocoding, no API key), or enter **manual coordinates** (`lat, lon`, e.g. `51.50, -0.12`), or
- Enable **Follow my location** and tap **Allow approximate location** / **Update current location now** for a one-shot coarse fix (no background GPS). Revoking permission clears the cached fix.

There is no hardcoded default city; new installs prompt you to pick one. Toggle **°C / °F** in the same card.

### Time zone
Open **Nightshore** → **Location, time zone & units** → **Time zone**:
- **Phone** (default) — follows the system time zone.
- **Weather city** — matches your chosen weather location's zone.
- **Custom** — searchable picker for all IANA time zones (with live local times and UTC offsets), applied across every widget.

For a **second time zone** on Clock, select **Clock** at the top of Settings and pick a preset or tap **More…** for the searchable IANA picker.

### Calendar setup (including Outlook)

> [!IMPORTANT]
> Nightshore reads events only from **Android's local calendar store (`CalendarContract`)** — it never logs in to any calendar server.
>
> **If you use Outlook**, open **Outlook** → **Settings** → your account → toggle **Sync calendars** **ON**, then return to **Nightshore** → **Calendars**. Other syncing calendars (DAVx⁵, Nextcloud, Google Calendar, Etar) work the same way.

---

## Permissions

| Permission | Required? | Why |
|---|---|---|
| `INTERNET` / `ACCESS_NETWORK_STATE` | Yes (weather/news) | Open-Meteo forecasts/search, and HuggingNews Atom feed only when AI briefing is placed. |
| `ACCESS_COARSE_LOCATION` | Optional | One-shot fix only if you enable **Follow my location**. Can be denied — search a city instead. |
| `READ_CALENDAR` | Optional | **Agenda** and **Dashboard** widgets reading Android's local `CalendarContract` store. |

System Pulse and Clock require zero extra permissions.

---

## For Developers

<details>
<summary><strong>Build, signing, architecture, F-Droid notes &amp; preview harness</strong></summary>

### Architecture
- `widget/Widgets.kt`, `render/` — Jetpack Glance shells around density-capped `Canvas` bitmaps, invisible tap targets, and native `TextClock` views. AI briefing uses a slim bitmap header plus a Glance `LazyColumn`.
- `data/` — `WeatherRepo` (Open-Meteo), `NewsRepo` (HuggingNews Atom XML), `AgendaRepo` (`CalendarContract`), `PulseRepo` (`BatteryManager`, `ActivityManager`, `cpufreq`).
- `ui/` — Compose settings with live previews, hourly weather sheet, swipeable news reader, System Pulse monitor, and generic `LinkActivity` system intent router.

### Build from source
Requires **JDK 17+** and the **Android SDK** (platform 37.2 / minSdk 31).

```sh
./gradlew :widgets:assembleDebug    # debug APK (default key if unconfigured)
./gradlew :widgets:assembleRelease  # shrunk release APK (unsigned if unconfigured)
```

Optional custom signing: set `NIGHTSHORE_STORE_FILE`, `NIGHTSHORE_STORE_PASSWORD`, `NIGHTSHORE_KEY_ALIAS`, and `NIGHTSHORE_KEY_PASSWORD` as env vars or in a gitignored `keystore.properties` at the repo root (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`).

### F-Droid notes
- `GPL-3.0-or-later` (`LICENSE`), bundled font licenses in `LICENSES/`.
- Zero proprietary SDKs, zero Play Services, `dependenciesInfo` disabled in APKs/bundles, `allowBackup="false"`, and `fastlane/metadata/android/en-US/` included with uniform 1080×1920 screenshots.
- Builds unsigned cleanly when no signing config is present.
- Current toolchain uses AGP `9.5.3`, Gradle `9.9.1`, Kotlin Compose `2.5.0`, and `compileSdk 37.2` (may need checking against F-Droid buildserver support when submitting). GitHub Release APKs and F-Droid-signed builds won't cross-update unless reproducible builds are configured.

### Preview harness (debug builds only)
```sh
adb shell am broadcast --include-stopped-packages \
  -n io.nightshore.widgets/.PreviewReceiver \
  --ef w 290 --ef h1 77 --ef h2 166 --ef h3 255 --ez demo true
adb logcat -d -s Nightshore
adb exec-out run-as io.nightshore.widgets \
  cat files/preview/weather3_spark_glass.png > weather.png
```

</details>

---

## License

**[GNU General Public License v3.0 or later (`GPL-3.0-or-later`)](LICENSE)**.

This strong copyleft license requires that **Nightshore and any distributed forks or modified versions remain open-source under GPLv3**, preventing proprietary lock-in. *(Anyone may still charge to distribute binaries, provided recipients receive the full GPLv3 source and the freedom to redistribute it for free.)*

## Data & Credits

- Weather & geocoding: [Open-Meteo](https://open-meteo.com/) (CC BY 4.0).
- News feed: [HuggingNews](https://huggingnews.com/) public Atom feed.
- Fonts: **Inter** ([`LICENSES/Inter-OFL-1.1.txt`](LICENSES/Inter-OFL-1.1.txt)) and **Outfit** ([`LICENSES/Outfit-OFL-1.1.txt`](LICENSES/Outfit-OFL-1.1.txt)), SIL OFL 1.1.
