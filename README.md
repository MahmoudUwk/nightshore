# Nightshore

[![License: GPL-3.0-or-later](https://img.shields.io/badge/license-GPL--3.0--or--later-a8c7fa?style=flat-square)](LICENSE)
[![Android 12+](https://img.shields.io/badge/Android-12%2B-ead9b5?style=flat-square)](widgets/build.gradle.kts)
[![Download](https://img.shields.io/badge/download-latest%20APK-a8c7fa?style=flat-square)](https://github.com/MahmoudUwk/nightshore/releases/latest)

Lightweight, standalone Android home-screen widgets with dynamic Material You colors. ~5 MB, no computer or ADB needed.

<p align="center">
  <img src="screenshots/showcase.png" alt="Nightshore widgets" width="100%" />
</p>

*Screenshots use London and synthetic placeholder events.*

## Install

1. Open the **[latest release](https://github.com/MahmoudUwk/nightshore/releases/latest)** on your phone, tap the **`.apk`**, and install *(allow unknown apps if prompted)*.
2. To update, tap **Check for updates** under **Settings → About**. The app never checks by itself. Or, for automatic updates, add `https://github.com/MahmoudUwk/nightshore` in [Obtainium](https://obtainium.imranr.dev/).

## Privacy & Permissions

- **No telemetry, no AI, no ads, no accounts, no payments.**
- **Standalone:** no other app required. The **Briefing** widget is just a reader for HuggingNews' Atom feed (fetched only when placed).
- **Network:** Open-Meteo (weather & city search), HuggingNews (Briefing only), ESPN & FIFA (Matches only, for fixtures, scores, tables, football news and team badges), ESPN & ONE Championship's public calendar (Big games only, for schedules, scores and badges), GitHub (only when you open the wallpaper gallery or tap **Check for updates**), and Android's `Geocoder` (only if auto-location is enabled).
- **Optional permissions:** **Location** (auto-location for Weather) and **Calendar** (Agenda & Dashboard). Custom wallpapers use Android's Photo Picker with zero storage permissions.

## Widgets

Every widget supports **Clear**, **Glass** (follows how bright your wallpaper is, or the opacity you choose), and **Outline** styles; small icon animations are **off by default** (except Pulse's live dot & charging shimmer). Weather has a slow **living sky** behind it, which rests between scenes and in Battery Saver, and can be turned off.

| Weather & live clock | Daylight / moon arc |
| :---: | :---: |
| <img src="screenshots/weather.png" alt="Weather" width="100%" /> | <img src="screenshots/weather_arc.png" alt="Weather arc" width="100%" /> |

<p align="center">
  <img src="screenshots/weather_aurora.png" alt="Weather widget with an aurora on a clear night" width="420" />
</p>

*The sky behind the weather moves slowly with the real conditions: rain, snow, stars, sun, cloud, and an aurora now and then on dry nights (for looks, not a forecast).*

<p align="center">
  <img src="screenshots/weather_strip.png" alt="Weather strip" width="420" />
</p>

<p align="center">
  <img src="screenshots/clock.png" alt="Clock with second time zone" width="420" />
</p>

| System Pulse (2 rows) | Expanded 8-core view (3 rows) |
| :---: | :---: |
| <img src="screenshots/pulse.png" alt="System Pulse" width="100%" /> | <img src="screenshots/pulse_expanded.png" alt="System Pulse expanded" width="100%" /> |

*Flip the **`LIVE` switch** on System Pulse (or under **Widgets → Pulse**) for optional 5 s screen-on updates; pauses on screen off and stops if removed.*

<p align="center">
  <img src="screenshots/news.png" alt="Briefing news widget" width="360" />
</p>

<p align="center">
  <img src="screenshots/matches.png" alt="Matches football widget" width="420" />
</p>

<p align="center">
  <img src="screenshots/match_page.png" alt="A match page: events, line-ups on a pitch, and stats" width="100%" />
</p>

<p align="center">
  <img src="screenshots/team_page.png" alt="A team page: its place in each competition, the tables, and its matches" width="100%" />
</p>

<p align="center">
  <img src="screenshots/big_games.png" alt="Big games widget" width="420" />
</p>

*Big games shows only the events that everyone talks about, in every sport but football: finals, title fights in MMA, boxing and Muay Thai, majors, the NBA's top teams against each other and a few classics. It counts the days to the next one and keeps score while it is on.*

<p align="center">
  <img src="screenshots/todo.png" alt="To-do widget" width="420" />
</p>

*To-do keeps a simple list on your phone and nowhere else. Tick things off right on the home screen.*

*Pick your favourite teams and competitions under **Widgets → Matches**. The widget shows today's matches in kick-off order, with who scored and when: gold while they are played, green once they are over. Big football stories fill any room that is left. Tap a score for the match's events, line-ups and stats, or a team for its place in every competition, its matches and its news. The full list goes from yesterday to weeks ahead. The **`VIP` switch** is on to begin with and keeps only the big international competitions; turn it off to add your favourites and regional ones. Scores update every minute or two while a match is on and the screen is awake. Demo teams shown.*

| Agenda (demo events) | Dashboard (weather + demo events) |
| :---: | :---: |
| <img src="screenshots/agenda.png" alt="Agenda" width="100%" /> | <img src="screenshots/dashboard.png" alt="Dashboard" width="100%" /> |

- **Live wallpapers** (**Settings → Wallpaper → Browse**): free looping wallpapers from [nightshore-wallpapers](https://github.com/MahmoudUwk/nightshore-wallpapers), downloaded only when you tap one.
- **Custom Wallpaper** (in Settings): tap **Choose image or video** and pick any image (≤25 MB, for the home screen, lock screen or both) or video (≤100 MB, ≤60 s). Audio is stripped losslessly on import; playback stops when hidden and pauses in Battery Saver. Videos play forward, then backward, so the loop never jumps, at 0.5× to 2× speed with in-between frames for smooth slow motion. *(Measured on Pixel 10a at 720p/24 fps: 0% CPU hidden/Battery Saver, ~0.5% total CPU playing, 0 audio tracks.)*

## Setup

- **Location & units:** Tap an unset Weather widget — or **Settings → Location & time** — to search a city, enter `lat, lon`, or use phone location. Switch °C/°F in the same card.
- **Time zone:** Set **Phone**, **City**, or **Custom** (searchable IANA list) under **Settings → Location & time**. Clock's second zone is under **Widgets → Clock**.
- **Outlook calendars:** Nightshore reads Android's local calendar store only. In Outlook, enable **Settings → your account → Sync calendars**.

<details>
<summary><strong>For developers</strong></summary>

- Requires JDK 17+ and Android SDK (platform 37.2 / minSdk 31).
- `./gradlew :widgets:assembleDebug` / `./gradlew :widgets:assembleRelease` (builds unsigned without signing config).
- Optional signing: `NIGHTSHORE_STORE_FILE`, `NIGHTSHORE_STORE_PASSWORD`, `NIGHTSHORE_KEY_ALIAS`, `NIGHTSHORE_KEY_PASSWORD` env vars or gitignored `keystore.properties`.
- Releases are reproducible: `./gradlew :widgets:assembleRelease` from a tag gives the published APK, apart from its signature.
- **Check for updates** is hidden when an app store installed the app; `-Pnightshore.updateCheck=false` leaves it out altogether.
- F-Droid-friendly: `GPL-3.0-or-later`, Fastlane metadata in `fastlane/metadata/android/en-US/`, `dependenciesInfo` disabled, OFL licenses in `LICENSES/`.

</details>

## License & Credits

**[GPL-3.0-or-later](LICENSE)** — forks must stay open-source under GPLv3 *(distributors may still charge for binaries if recipients get source and free redistribution rights)*.

Data & fonts: [Open-Meteo](https://open-meteo.com/) (CC BY 4.0) · [HuggingNews](https://huggingnews.com/) · ESPN and FIFA public match feeds (unofficial, not affiliated) · Inter & Outfit (SIL OFL 1.1, see `LICENSES/`).
