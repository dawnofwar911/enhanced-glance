# Enhanced Glance: plan

Enhanced Glance is Origami's At a Glance as a normal home-screen widget, so it runs in any launcher,
Samsung One UI included. Package `dev.dawnofwar911.enhancedglance`, minSdk 31 (Android 12, needed for
responsive widget layouts), target 37.

## Architecture

```
app/
  engine/            card model, sources, ranker            (ported from Origami smartspace/)
    GlanceCard       one candidate card (title, subtitle, icon, priority, expiry, tap action)
    GlanceSource     a provider: calendar, alarm, rain, timers, now playing, F1, football...
    GlanceEngine     collects every enabled source and ranks (Origami's GlanceRanker)
    sources/         one file per provider
  widget/            RemoteViews rendering + update scheduling
    GlanceWidgetProvider   AppWidgetProvider, responsive 1-row / bold 2-row layouts
  listener/          NotificationListenerService (timers, now playing, parcels, boarding passes)
  settings/          Compose settings, ported from Origami's Glance settings
```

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
- Network sources (weather, rain nowcast, F1, football, Home Assistant) refresh through WorkManager with
  backoff (Origami's GlanceBackoff), 15 min at the fastest, and cache to disk (GlanceCardCache).
- Broadcasts: next-alarm changed (manifest), battery/headset/locale (registered while the process lives).
- NotificationListenerService (system-bound, no FGS): Google Clock / Samsung Clock timers, Sleep as
  Android, now playing via MediaSession, parcels, boarding passes. Each change re-renders the widget.
- `GLANCE_POST` / `GLANCE_REMOVE` broadcast API kept, under the app's own action names
  (`dev.dawnofwar911.enhancedglance.action.GLANCE_POST`), same extras as Origami.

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
- [ ] **M1 Engine**: port model/, GlanceRanker, GlanceCardCache, GlancePrefs; sources that need no
  listener: alarm (incl. Sleep as Android), calendar countdown, weather + rain nowcast (Open-Meteo),
  battery, F1, football teams (Spurs), GLANCE_POST.
- [ ] **M2 Look**: GlanceBold 2-row style with icons, ViewFlipper rotation + pips, background plate,
  wallpaper-aware colours, tap actions.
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
