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
- **Rotation and pips**: `ViewFlipper` (`autoStart`, `flipInterval`) holding the top 2 to 4 ranked cards,
  plus a row of pip dots. If a launcher misbehaves with flippers, fall back to rotating via updates.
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
- [ ] **M2 Look**: GlanceBold 2-row style with icons, ViewFlipper rotation + pips, background plate,
  wallpaper-aware colours, tap actions.
  - [x] 1-row and bold 2-row RemoteViews (eyebrow, headline, progress track, support line, crests/flag)
  - [x] ViewFlipper rotation of the top 4 cards with pips; tap actions; date opens the calendar
  - [x] background plate (2-row, with opacity) and text colour from the wallpaper's dark-text hint
  - [ ] posted cards' buttons (stored, not drawn yet)
  - [ ] "Preview cards" and date/time format settings
- [ ] **M3 Listener**: NotificationListenerService for timers (Google Clock, Samsung Clock), now playing,
  parcels, boarding passes/flights; Chronometer countdowns; earbuds battery.
- [ ] **M4 House**: Google Home/Nest speaker timers (googlehome/) and house-wide now playing over Cast;
  optional Home Assistant now playing and cards. Polled via WorkManager, since a widget has no
  always-on process.
- [ ] **M5 Extras**: leave-by, Octopus, weather warnings; optional Smartspacer target (thin wrapper
  over the engine) if the plugin SDK stays small.

## Install / sideload
1. On the phone, open the repo's **Releases → glance-nightly** and download the APK (or point
   Obtainium at the repo; it's private, so Obtainium needs a GitHub token).
2. Install it (allow installs from the browser/Obtainium once).
3. Long-press the home screen → Widgets → Enhanced Glance, or open the app and tap "Add to home screen".

Every build is signed with the committed CI key (`signing/`), so updates install over each other.
Each PR also attaches its APK to the workflow run.
