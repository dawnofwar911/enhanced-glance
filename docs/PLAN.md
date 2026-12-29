# Enhanced Glance: plan

Enhanced Glance is Origami's At a Glance as a normal home-screen widget, so it runs in any launcher,
Samsung One UI included. Package `dev.dawnofwar911.enhancedglance`, minSdk 31 (Android 12, needed for
responsive widget layouts), target 37.

## Architecture

The engine keeps Origami's folders and names, so the two can be diffed file by file.

```
app/
  smartspace/model/      SmartspaceTarget, SmartspaceAction, SmartspaceScores        (copied)
  smartspace/glance/     pure logic: GlanceRanker, GlanceTiming, GlanceAlarm, GlanceRain, GlanceF1,
                         GlanceFootball(+Teams), GlanceBold, GlanceNet/GlanceBackoff, GlanceCardCache,
                         GlanceImages, GlanceApi/GlanceCardStore, GlancePostReceiver   (copied)
                         GlanceWeather, GlanceLocation                                 (new)
  smartspace/provider/   SmartspaceDataSource + one provider per source; SmartspaceProvider merges,
                         caches and ranks (Origami's providers, Flow loop -> one snapshot per render)
  prefs/GlancePrefs      DataStore with Origami's PreferenceManager2 keys and defaults
  widget/                GlanceRenderer (RemoteViews), GlanceUpdater, GlanceScheduler (alarms + jobs),
                         GlanceRefreshJob (JobService), GlanceWidgetProvider
  SettingsActivity       Compose settings, mirroring Origami's At a Glance settings
```

Each render asks every enabled source for a snapshot: its cards, when they next change by
themselves (`redrawAt`) and when it next wants the network (`fetchAt`). A redraw (broadcast,
alarm) only reads caches; network fetches run in jobs and land in GlanceNet's disk cache.

### Rendering (RemoteViews)
Widgets can't run Origami's live views, so each card is rebuilt as RemoteViews:

- **Size**: responsive RemoteViews (`RemoteViews(Map<SizeF, RemoteViews>)`). The launcher picks the
  1-row layout or the bold 2-row layout (GlanceBold) itself as the widget is resized; that replaces the
  launcher's "Glance height" setting. Works in One UI and Pixel Launcher.
- **Date**: `TextClock`, so it ticks without any updates from the app.
- **Countdowns** (timers, leave-by, boarding): `Chronometer` in countdown mode, so the system ticks it.
- **Swiping between cards**: widgets can't page sideways (RemoteViews has no horizontal pager), so
  the cards swipe **vertically**, inside the widget. All ranked cards (up to 8; Origami's pager has no
  limit) are items of a `ListView` fed by `setRemoteAdapter(RemoteCollectionItems)` (API 31, no
  RemoteViewsService), front card first, then by score, as in Origami's pager. Each item is exactly
  as tall as the widget (`setViewLayoutHeight` with the heights from `OPTION_APPWIDGET_SIZES`, one
  responsive entry per size the launcher reports, e.g. a Fold's cover and inner screens), so one
  card fills the widget and a swipe up/down brings the next. Items are transparent; no scrollbar,
  divider or selector.
  - **Why not StackView**: StackView snaps card by card, but it draws each card at 90% of the widget
    and keeps up to 3 more cards peeking behind it, offset by up to 10% (`PERSPECTIVE_SHIFT_FACTOR_X/Y`,
    `NUM_ACTIVE_VIEWS = 5` in AOSP StackView), plus a glow outline while dragging. None of that can be
    turned off through RemoteViews, and with transparent At a Glance cards the text of the cards
    behind shows through the front one. The ListView keeps the flat look.
  - **Limit**: a ListView doesn't snap. A slow drag or a long fling can stop between two cards; a
    pip or edge tap lines it up again. Taps also jump exactly.
- **Pips**: each card carries the row of dots with its own dot lit, so the dots always match the card
  in view (they scroll with it). Tapping a dot jumps to that card; tapping the left or right edge
  strip (20 dp) goes to the previous / next card. A jump is a widget update for that widget only with
  `setScrollPosition` / `setRelativeScrollPosition` (a list can only be moved by an update).
- **Taps**: list items can't hold their own PendingIntents, only fill-ins for one template per
  widget, so card, date and dot taps go to `GlanceClickActivity` (no UI), which runs the card's
  action, opens the calendar, or asks the widget to jump. An activity rather than a broadcast, so
  the card's action may still open an app (background activity start rules).
- **Auto-rotate** (setting, **off** by default, as in Origami where the front card shows and you swipe):
  when on, a `ViewFlipper` (`autoStart`, `flipInterval`, 3 to 30 s, 8 s by default) takes the cards
  in turn instead, with dots but no swiping.
- **Progress** (timers, parcels, battery): `ProgressBar`.
- **Background plate**: optional rounded plate drawable with adjustable alpha; text colour follows the
  wallpaper's light/dark hint by default.

### Update strategy (no foreground service)
- `TextClock` and `Chronometer` handle second-by-second changes on their own.
- `updatePeriodMillis` (30 min) as a floor.
- Exact boundaries (an event starts, a card expires, leave-by time) use `AlarmManager.setWindow`
  (inexact, no SCHEDULE_EXACT_ALARM permission) to re-render at the moment the ranking changes.
- Network sources (weather, rain nowcast, F1, football) refresh in a periodic JobScheduler job (15 min,
  network constraint) and cache to disk (GlanceNet). A one-off job runs sooner when a source asks
  (rain within the hour: 5 min; a live match: 60 s, as Origami polls). JobScheduler is used directly
  because WorkManager isn't in Origami's version catalogue; it's the same platform scheduler underneath.
- Calendar changes: a JobScheduler content-trigger job on the calendar provider.
- Broadcasts: next-alarm changed, time/zone/locale, boot (manifest); plug/unplug and battery low
  (registered while the process lives, plus a requires-charging job for plugging in).
- NotificationListenerService (system-bound, no FGS): Google Clock / Samsung Clock timers, Sleep as
  Android, now playing via MediaSession, parcels, boarding passes. Each change re-renders the widget.
- `GLANCE_POST` / `GLANCE_REMOVE` broadcast API kept, under the app's own action names
  (`dev.dawnofwar911.enhancedglance.action.GLANCE_POST`) and Origami's
  (`dev.dawnofwar911.foldlauncher.action.GLANCE_POST`), same extras.

## Two modes: widget and launcher

The engine (sources, cache, ranker) is the same in both; only what draws the cards differs.

| | Widget mode | Launcher mode |
| --- | --- | --- |
| Where | any launcher, One UI and Pixel included | launchers that take a third-party At a Glance |
| Drawn by | RemoteViews (`widget/`) | the launcher's own At a Glance view |
| Paging | vertical list (no horizontal pager in RemoteViews) | sideways pager, as in Origami |
| Live bits | TextClock, Chronometer | the launcher's view (countdowns, progress) |

Both can run at once. Every render (`GlanceUpdater`) draws the widgets and publishes the same
ranked list to `launcher/LauncherFeed`; when the cards changed, launchers are told. With no widget
placed, renders and jobs carry on while a launcher has asked for the cards in the last two days.

Launcher mode has two ways in:

- **Smartspacer** (`launcher/GlanceSmartspacer*`, plugin SDK `com.kieronquinn.smartspacer:sdk-plugin:1.1.2`,
  same `sdk-core` 1.1.2 as Origami's `sdk-client` 1.3): a Smartspacer target with the ranked cards
  (front card first, date card left to Smartspacer's own date; Basic template, Head-to-Head for a
  live/finished match with crests) and a weather complication beside the date. Works in Origami's
  and Lawnchair's "Smartspacer" At a Glance mode and any other launcher with Smartspacer support.
  Shows title, subtitle, icon: no bold 2-row layout. Needs the Smartspacer app.
  Setup: Settings → "Use in other launchers".
- **Native API** (`launcher/GlanceProviderService`, AIDL in `app/src/main/aidl/.../api/`): a bound
  service found by the action `dev.dawnofwar911.enhancedglance.action.GLANCE_PROVIDER`, guarded by
  the runtime permission `dev.dawnofwar911.enhancedglance.permission.READ_GLANCE`. It hands out the
  full cards (bold info, crests, progress, countdowns, buttons) as Bundles shaped like Origami's
  `SmartspaceTarget`, with a change listener, so Origami can draw them with its own
  `BcSmartspaceView` pager and no Smartspacer. Spec: [LAUNCHER_API.md](LAUNCHER_API.md). Origami
  still needs its side (a fifth At a Glance mode that binds the service).

## What is shared with Origami
For now, code is **copied** from fold-launcher `16-dev` (f70b574), keeping each file's Apache 2.0
header and the attribution in NOTICE. Launcher-only dependencies are replaced:

| Origami dependency | Replacement here |
| --- | --- |
| `PreferenceManager2` / `PreferenceManager` | a small DataStore-backed `GlancePrefs` with the same keys |
| `SmartspaceTarget` / `SmartspaceAction` | copied as-is (model/), then mapped to RemoteViews |
| `BcSmartspaceView`, `GlanceBoldView` (live views) | RemoteViews layouts (widget/) |
| `LauncherVisibility` | not available to a widget; refreshes are time/event based |
| `BlankActivity`, `PermissionRequestActivity` | the app's own settings/permission activity |
| `NotificationManager` (launcher's listener) | the app's own NotificationListenerService |

A shared `glance-core` library used by both Origami and this app is possible later (see questions).

## Milestones
- [x] **M0 Scaffold**: widget with date + next alarm, responsive 1-row/2-row, settings activity with
  "Add to home screen", signed CI build, rolling `glance-nightly` release.
- [x] **M1 Engine**: port model/, GlanceRanker, GlanceCardCache, GlancePrefs; sources that need no
  listener: alarm (incl. Sleep as Android), calendar countdown, weather + rain nowcast (Open-Meteo),
  battery, F1, football teams (Spurs), GLANCE_POST.
  - [x] model/, GlanceRanker (hysteresis kept across renders), GlanceCardCache, GlanceNet + GlanceBackoff, GlancePrefs
  - [x] next alarm with "Alarm app" (Sleep as Android, Google Clock, Samsung Clock)
  - [x] calendar countdown (permission screen in settings)
  - [x] weather on the date card (Open-Meteo) and rain nowcast (location permission)
  - [x] battery, F1 (Jolpica schedule; live lap data still "Lap data soon", as in Origami)
  - [x] football teams (ESPN, Spurs by default, team picker with search)
  - [x] GLANCE_POST / GLANCE_REMOVE (both action names, permission receiver + open receiver with key)
- [ ] **M2 Look**: GlanceBold 2-row style with icons, swipeable cards + pips, background plate,
  wallpaper-aware colours, tap actions.
  - [x] 1-row and bold 2-row RemoteViews (eyebrow, headline, progress track, support line, crests/flag)
  - [x] ViewFlipper rotation of the top 4 cards with pips; tap actions; date opens the calendar
  - [x] swipe between cards (vertical ListView, all cards up to 8), tap a dot or an edge to page,
    auto-rotate now an opt-in setting
  - [x] background plate (2-row, with opacity) and text colour from the wallpaper's dark-text hint
  - [x] posted cards' buttons and house players' play/pause/next (tonal pills; confirm dialog activity)
  - [x] "Preview cards" and date/time format settings
- [x] **M3 Listener**: own NotificationListenerService for timers (Google Clock, Samsung Clock), now playing,
  parcels, Wallet passes; flights from the calendar; Chronometer countdowns; earbuds battery; torch.
- [x] **M4 House**: Google Home/Nest speaker timers (googlehome/) and house-wide now playing over Cast;
  optional Home Assistant now playing. Polled inside the poll window (below), not WorkManager.
- [x] **M5 Extras**: leave-by, Octopus, weather warnings, birthdays, onboarding.
- [ ] **M6 Launcher mode**
  - [x] Smartspacer target (ranked cards) + weather complication, settings section
  - [x] native launcher API v1 (bound service, AIDL, Bundle schema, listener) and docs/LAUNCHER_API.md
  - [ ] Origami: an "Enhanced Glance" At a Glance mode that binds the native API

## Parity with Origami

Ported from fold-launcher `16-dev` a8d8a44 (Wallet classifier from `fold/glance-wallet-promo`
3044c1b), keeping Origami's behaviour, wording, setting keys and defaults. Branch `glance-parity`.

### Ported (same as Origami)
- [x] Every source, in Origami's order and with its scores: date + weather, battery, torch, now playing
  (phone + house), calendar, phone timers, Google Home speaker timers, flights, Wallet passes, parcels,
  next alarm, earbuds, cards from other apps, F1, football, Octopus Energy, birthdays, Met Office
  warnings, rain soon, leave-by, onboarding
- [x] Ranking (GlanceRanker, front card hysteresis), cold-start card cache, timer de-duplication
  (phone vs speaker), calendar leaving flight and leave-by events to their own cards
- [x] Wallet: only real passes; offers/promos skipped (category, channel, wording); header names the
  Wallet the pass came from; never a bare "Pass"
- [x] The 2-row bold layout (eyebrow, headline, support, progress track, crests/album art/tonal icon,
  pills), 1-row layout, pips, plate
- [x] Card buttons (posted cards' action1/action2, house players' play/pause/next) with the confirm
  dialog when asked; also in the launcher API (`docs/LAUNCHER_API.md`)
- [x] Settings: every Origami At a Glance setting that applies to a widget (sources, alarm app,
  football teams, house now playing + ignored devices, Google Home sign-in, Home Assistant, Preview
  cards, Octopus, Met Office region, leave-by buffer/mode, date and time, one card at a time, plate,
  open cards API)

### Adapted (a widget can't do it Origami's way)
- [x] Notification sources read the app's own NotificationListenerService (Origami: the launcher's,
  behind notification dots). It also keeps the process alive for the torch, media session and
  Bluetooth listeners. No foreground service.
- [x] Countdowns tick as `Chronometer`s (1-row title and 2-row headline) instead of redrawing each
  second; progress tracks are redrawn every minute instead of animating.
- [x] "Home screen in front" (`LauncherVisibility`) is a poll window: a minute every 15 min on
  Wi-Fi (job), while the app is open, and while a launcher has the Glance API bound. Speaker timers,
  Cast and Home Assistant only poll inside it; their last answer stays on the widget in between.
- [x] Code taps (torch off, play/pause with no notification to open) go through a broadcast
  receiver; buttons through a dialog activity (Origami runs them in its own view).
- [x] Onboarding is one card ("Welcome to Enhanced Glance · Tap to choose what it shows").
- [x] Preview cards change card every 4 s by redrawing the widget (alarms may batch a little).
- [x] Persian and Lunar dates are formatted by the app and redrawn at each change (TextClock only
  knows the Gregorian calendar).
- [x] Swiping is vertical (ListView); see Rendering above. Smartspacer shows a timer's end time
  ("Timer", "Pasta · until 14:32") since it can't count down, and has no room for buttons or tracks.

### Not possible in a widget
- [ ] Placement (top of first page, every page), overlay and built-in widget mode: launcher features.
- [ ] Wavy progress track: RemoteViews has only the plain `ProgressBar`.
- [ ] Rolling digits: a `Chronometer` changes its text, it can't animate it.
- [ ] Crest contrast (darkening a crest against the wallpaper): needs the launcher's view and wallpaper colours per pixel.

## Install / sideload
1. On the phone, open the repo's **Releases → glance-nightly** and download the APK (or point
   Obtainium at the repo; it's private, so Obtainium needs a GitHub token).
2. Install it (allow installs from the browser/Obtainium once).
3. Long-press the home screen → Widgets → Enhanced Glance, or open the app and tap "Add to home screen".

Every build is signed with the committed CI key (`signing/`), so updates install over each other.
Each PR also attaches its APK to the workflow run.
