# Changelog

## 0.8.0 (2026-12-28)
- **New widget: To-do.** Tap the ring in front of a task to tick it off right on the home screen, and **+** to add one.
- In the list, tap a task to change it, move it to the top or delete it, with **Undo**. Paste several lines and each becomes a task. **Share** gives the list as text, for a copy elsewhere.
- The list is one small file on your phone. It is never sent anywhere, and is not part of phone backups. The widget needs no background work at all.

## 0.7.3 (2026-12-28)
Easier to read, and lighter on the battery.
- **Glass follows your wallpaper**: on a bright one it becomes denser, so the text stays readable. The opacity in **Settings** now goes up to 95%, and **Let the wallpaper decide** gives it back.
- **Much shorter wake-ups**: refreshing a widget kept the phone awake for about 45 seconds. Now it takes a second or two, and a widget that looks the same as before is left alone.
- **Steadier live scores**: they no longer run into Android's hourly limit for background work, or lose the internet when the app has just been closed.
- Less data on match days: between full updates, only the competitions with an unfinished match are asked again.
- The countdown to an event redraws Agenda and Dashboard only, and only while the screen is on. The place name for weather is looked up again only after you have moved. With no widget placed, nothing runs in the background.
- **Weather says so when it is old**: after an hour and a half without a new measurement it shows the forecast for the current hour and the time it is from. Big games no longer shows an old game clock.
- **Taps**: the countdown in Agenda and Dashboard opens its event, and the temperature always opens the hourly forecast.
- **Refresh all** names what it could not reach instead of always saying it worked.

## 0.7.2 (2026-12-28)
- **Matches: news fills the free room.** With few matches on, a match keeps its normal size and football stories take the rest, as many as fit: up to nine in a tall widget. A match is only drawn large when there is no news to show, or **Football news** is off.

## 0.7.1 (2026-12-28)
More for the **Big games** widget:
- **NBA in the regular season**: when two of the five best teams of the moment meet on national TV, about once a week, up to a month ahead. In the playoffs, every game of the conference finals now counts, not only a Game 7.
- **Boxing**: the fights that ESPN's boxing editors mark as key dates, heavyweight title fights, and the main fight of pay-per-view and Netflix cards. The source has days but no starting times or results.
- **Muay Thai**: ONE Championship's monthly Fight Nights and big arena shows, from the calendar it publishes for subscribing. That calendar can be late when a date changes.
- **MMA** is the new name of the UFC switch, and one-off star events such as Rousey against Carano count too.

## 0.7.0 (2026-12-28)
- **New widget: Big games.** The events that everyone talks about, in every sport but football, which has its own widget. It leads with the next one and the days left to wait, turns into a scoreboard while it is on, and lists what follows.
- Fixed rules decide what counts, about 65 events a year:
  - American football: Super Bowl, the two conference championships and the college final. Basketball: NBA Finals, a conference final's Game 7, March Madness, World Cup and Olympic finals.
  - Ice hockey: Stanley Cup Final, a conference final's Game 7, Olympic and World Cup finals. Baseball: World Series, a league championship's Game 7, World Baseball Classic final.
  - UFC: the numbered events. Motor racing: Formula 1's first and last race, Monaco, Silverstone and Monza, the Indy 500 and the Daytona 500.
  - Tennis: Grand Slam singles finals, semi-finals between top-four seeds, and the ATP Finals. Golf: the last day of the majors and the Ryder Cup.
  - Rugby: World Cup knock-outs and the biggest pool matches, and England, France and Ireland against each other. Cricket: World Cup semi-finals and finals, and India against Pakistan.
- Tap an event for the place, the US channel and a button that puts it in your calendar. Switch sports off under **Widgets → Big games**.
- Schedules and scores come from ESPN's public feeds, fetched only while the widget is placed or its list is open.

## 0.6.0 (2026-12-28)
- **Team pages**: tap a team, on the widget, in the list, on a match page or in a table, to open it. Tapping the score or the time still opens the match.
  - **Competitions**: where the team stands in each one, with the table around it or in full, what its place leads to, and its next and last match. Cups show the round. Finished competitions say how they ended.
  - **Matches**: everything still to come and every result this season.
  - **News**: recent stories about the team, if there are any.
- **Football news**: a **News** tab beside the matches, with stories about your favourite teams and the big ones about the rest. On the widget, the biggest fill the room that today's matches leave free. Turn that off with **Football news** under **Widgets → Matches**.
- Stories come from ESPN's public feed and open on its site in your browser. Like the matches, they are fetched only while a Matches widget is placed or the list is open; a team's page only when you open it.

## 0.5.1 (2026-12-26)
- **The Matches widget shows today's matches only**, in kick-off order. On a day without any, it says when the next one is.
- **Finished matches are green**: the same green label and edges for all of them, instead of the two teams' colours. Gold still means it is being played.
- **The full list looks further ahead**, so a winter break no longer leaves your teams out. A new **Later** tab has the next six matches of each favourite team, however far away, and four weeks of the European, African and national cups.

## 0.5.0 (2026-12-24)
- **Match pages**: tap a match, on the widget or in the list, to open it.
  - **Events**: goals with who set them up, cards, substitutions and penalty shoot-outs, minute by minute.
  - **Line-ups**: both teams on a pitch in their formation, with goals, cards and substitutions marked, and the bench below.
  - **Stats**: possession, shots, corners, passes, fouls and more, side by side.
  - **Form**, before kick-off: each team's last five matches and the last times they met.
- **Scorers on the widget**: who scored and when, under the score, wherever there is room.
- For the Egyptian league and the Turkish cups, FIFA's feed has events, line-ups and possession, but no shots or passes, form or past meetings.
- A match page is only asked for when you open it, and once a minute while the match is being played and the page is on screen.

## 0.4.1 (2026-12-24)
- **One button for your own wallpapers**: **Choose image or video** opens both and works out which one you picked. For an image, it then asks whether to use it on the home screen, the lock screen or both.
- **Apply** is switched off and shows the progress while a video is being prepared, and buttons that can't be used at the moment are dimmed.
- Opening **Settings** no longer starts preparing a saved video by itself. If the app was closed halfway through, **Apply** picks it up again.
- Setting a wallpaper no longer sends you back to the **Widgets** tab.

## 0.4.0 (2026-12-24)
- **Live wallpapers play back and forth**: the video runs forward, then backward, so the loop never jumps. The backward half is made once on your phone when you choose or download a video, which takes from a few seconds to a couple of minutes for a long one, and playing it afterwards is ordinary video playback. Switch it off under **Settings → Wallpaper** for videos that already loop well. For a video saved before this version, switch it on there.
- **Wallpaper speed**: 0.5×, 0.8×, 1×, 1.5× or 2×. Where the video's own frames would come too rarely or unevenly, the phone draws the moments in between by following the motion, so slow motion glides. This is also done once, when you pick the speed.
- HDR videos (HLG and HDR10) keep their brightness and colours when they are prepared this way.
- Fixed **Choose image**, which could not set the picture as wallpaper.
- **Check for updates** is now a button under **Settings → About**. Nightshore no longer looks for new versions by itself or asks to. If there is a newer one, it offers to open the download. The button is hidden when an app store such as F-Droid, Neo Store, Droid-ify or Obtainium installed the app, because the store takes care of updates.

## 0.3.0 (2026-12-23)
- **Matches**: every game now sits in its own outlined card, edged in the two teams' colours. Gold marks a game being played, and your favourites stand out from the rest. The full list matches.
- **Living sky** behind the Weather widget: slow rain, snow, twinkling stars, sun rays and drifting cloud that follow the real conditions, and an aurora now and then on dry nights. It rests between scenes, stops in Battery Saver, and can be switched off under **Settings → Appearance**.
- **Weather**: each day shows its chance of rain and a bar placing its temperatures within the week, blue for cold to cream for warm, and today is outlined.
- Fixed the Weather chart and hourly row starting from the forecast temperature instead of the current one shown beside them.

## 0.2.0 (2026-12-23)
- New **Matches** widget: football fixtures and live scores. One row shows the next big match, two rows the big games, and taller sizes add more of today and the coming days. Each team appears once, on its nearest match. Tap it for every match from yesterday to a week ahead, with scorers, kick-off time and ground.
- **Make it yours** under **Widgets → Matches**: pick favourite teams from more than 300 clubs and countries, and choose which of 18 competitions to follow. Favourites always show, whatever the competition.
- **VIP switch** on the widget: ON (the default) keeps only the big international leagues and tournaments; OFF adds your favourites and regional competitions. It turns off by itself when you pick your first favourite team.
- Scores come from ESPN's and FIFA's public feeds, only while the widget is placed or in use. They update every minute or two while a match on the widget is being played and the screen is on.
- **Nightshore live wallpapers**: open **Settings → Wallpaper → Browse**, tap one to download it, and set it. New ones appear without an app update. They come from [nightshore-wallpapers](https://github.com/MahmoudUwk/nightshore-wallpapers), are free to use (CC0) and are made with AI (Google Veo). Each download is checked against its published checksum.
- **Optional update check**: the app asks once whether it may look on GitHub for a new version. If you say yes, it looks at most once a day when you open the app and shows a card with a link. It never downloads or installs anything by itself. Change it any time in **Settings → About**.

## 0.1.8 (2026-12-21)
- Made System Pulse's `LIVE` toggle unmistakably clear: **OFF** shows a dark outlined switch (`[● OFF]`), **ON** fills the switch with bright accent/cream, dark **`ON`** text, and a crisp white knob (`[ON ●]`).
- Removed the redundant manual refresh button from System Pulse (and its dead `PulseRefresh` action/callback).

## 0.1.7 (2026-12-21)
- Replaced System Pulse's `AUTO` / `LIVE` badge with a capsule **toggle switch** (track + sliding knob + `LIVE` label) so users immediately see it is interactive, including a mini switch in compact mode.
- Removed the 1 dp hit-target overlap between the toggle switch and refresh button.

## 0.1.6 (2026-12-21)
- Added a tappable **`LIVE` / `AUTO`** toggle pill directly on the **System Pulse** widget (also mirrored under **Widgets → Pulse**).
- **`LIVE`** starts a lightweight, screen-on-only `PulseLiveService` (`foregroundServiceType="specialUse"`, silent `IMPORTANCE_MIN` notification with **Stop** action) sampling every 5 s, skipping unchanged redraws, pausing completely on `SCREEN_OFF`, and stopping automatically when the widget is removed.
- **`AUTO`** (default) uses zero foreground service and zero notification.

## 0.1.5 (2026-12-21)
- Fixed System Pulse charging shimmer dropping out while plugged in at 100% / charge-hold (`BATTERY_STATUS_NOT_CHARGING`): now stays consistently active whenever `plugged != 0` (labeled `"Plugged"` instead of `"Not charging"`).
- Fixed `fx_shimmer.xml` `ProgressBar` min-size constraints, brightened `avd_charge_shimmer.xml`, widened the refresh button hit target, and registered `MY_PACKAGE_REPLACED` so Pulse refreshes right after an app update.

## 0.1.4 (2026-12-21)
- Decoupled **System Pulse** from the global **Animations** toggle so its pulsing live beacon and charging shimmer are always on (zero extra wake-ups). Weather, Clock, and Agenda animations remain optional and off by default.

## 0.1.3 (2026-12-21)
- **Two-tab redesign (`Widgets` | `Settings`)**: widget chips are now strictly scoped to that widget's preview, options, and pin buttons — no more global cards repeated under every widget.
- **Zero duplicate controls**: Location, Units, and primary Time zone live solely in **Settings → Location & time** (with modal scrollable picker + clear `×` button); Outlook hint shows only when no calendars are synced; Image target (`Home / Lock / Both`) is scoped clearly above **Choose image** only; Video shows `Choose video` / `Replace video`, `Apply`, and subtle `Remove saved video`.
- **Visual hierarchy & polish**: distinct `PrimaryPill`, `SecondaryPill`, and `SubtleAction` styles; theme-derived preview stage sized proportionally to each widget; `≥48 dp` touch targets; off-main-thread IANA zone loading; Glass opacity redraws on release; `Refresh all` reports feedback; minor polish in `HourlyActivity`, `NewsActivity`, and `PulseActivity`.

## 0.1.2 (2026-12-21)
- Tapping **Calendar access needed** on Agenda or Dashboard now opens Android's native `READ_CALENDAR` permission prompt directly (via `CalendarPermissionActivity`, falling back to App Info if permanently denied) and redraws widgets immediately when granted.
- Simplified and shortened text across all Settings cards, widget descriptions, and dialogs.

## 0.1.1 (2026-12-21)
- Tapping a Weather or Dashboard widget before a location is set now opens an auto-focused **Set weather location** dialog immediately (live debounced search + **Use approximate phone location** button).
- Added manual `lat, lon` coordinate entry (e.g., `51.50, -0.12`) alongside city/town search, plus a direct **Set location / Change** button inside the Weather widget card.

## 0.1.0 (2026-12-21)
- Initial public release under **GPL-3.0-or-later**.
- **Widgets**: Weather & Weather strip (with auto-expanding live clock header), Clock (primary + searchable second IANA time zone), System Pulse (local battery, power, temperature, RAM, and per-core CPU frequency), AI briefing (HuggingNews Atom feed reader with in-app reading sheet), Agenda, and Dashboard.
- **Custom image & video wallpaper**: Pick any image (<=25 MB) for Home/Lock/Both or any video (<=100 MB, <=60 s) using Android's system Photo Picker (zero storage permissions). All audio tracks are losslessly stripped on import so zero audio CPU/memory runs idly; playback runs in an isolated `:wallpaper` process, stops when hidden, and pauses on a still frame in Battery Saver.
- **Privacy & footprint**: ~4.6 MB release APK, no bundled media, no telemetry, no AI, no ads, no accounts, no payments, no third-party app dependencies, and widget animations off by default.
