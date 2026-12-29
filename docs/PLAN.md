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
- **Paging between cards (one card per tap)**: all ranked cards (up to 8; Origami's pager has no
  limit), front card first, then by score, as in Origami's pager. One card is in view at a time;
  **tap the left third** of the widget for the previous card, **the right third** for the next
  (both wrap around), **a dot** for that card; **the middle third** opens the card (the date card:
  the calendar; a card with nothing to open goes to the next). Each tap moves exactly one card and
  the dots always match, because each card carries its own row of dots.
  - **How**: `glance_widget_pager.xml` is a `ViewFlipper` (never flips by itself) with 8 fixed slots,
    one card per slot, over three tap zones. Cards take no taps themselves (only their dots and
    buttons), so a tap falls through to the zone beneath. The app keeps which card each widget
    shows (`GlancePager`, by card id, so a re-rank doesn't move you; a hand-picked card holds for
    5 minutes, then the next render goes back to the front card). A normal render sets the slots'
    visibility, so refreshes never animate or blink; a page tap is a full update of that widget
    only with `setDisplayedChild`, which fades the old card out (110 ms) and only then the new one in
    (170 ms), so two cards' text never overlap. Fixed slots matter: re-adding cards under the
    flipper itself would reset it to the first card on every refresh. Partial updates
    (`partiallyUpdateAppWidget` + `showNext`) are not used: with responsive (sized) RemoteViews the
    system merges them into the outer RemoteViews, which the launcher never applies.
  - **Why not swipe**: RemoteViews has no pager. Of the collection views it offers, only
    `StackView` snaps one item per gesture, and it can't be made clean (below). A `ListView` of
    widget-tall items (what this used before) scrolls freely: one swipe flings through several
    cards and can stop between two (seen on the Samsung foldable, One UI). `GridView` is the same.
    RemoteViews can't set a list's friction, fling velocity or snapping, and the app is never told
    where a list stopped, so it can't snap it back.
  - **StackView**: AOSP's stack draws its cards at 90% with the next ones peeking out behind,
    see-through with transparent cards; the Stack swipe experiment below oversizes and clips it so
    it looks like one card. It stays opt-in until it is checked on more launchers.
- **Paging experiments** (2026-12-29, for testing on the Samsung foldable; tap zones stay the default
  and are unchanged):
  - **Stack swipe** (Settings → Look → Widget paging → *Stack swipe*; global for every Enhanced
    Glance widget, because a per-widget choice needs a configuration activity per widget): a
    `StackView` (`glance_widget_stack.xml`) of full cards, one card per vertical swipe, filled with
    `RemoteCollectionItems` (no `RemoteViewsService`). Same card renderer and per-card dots
    (display only: a collection item can't jump the stack). Since 2026-12-29 (evening) it looks
    like **one normal card** at rest: text on the wallpaper, or on the plate setting's plate (the
    widget's own plate, behind the whole stack, as in Taps mode); only the swipe shows it's a stack.
    How, against AOSP `StackView.java` (android17-release):
    - `measureChildren` measures items *at most* 90% of the stack, and when the widest item is
      narrower than that it sets the perspective shift to the stack's width **less the item's
      width** ("spread the items out"); the front card (relative index 1) sits at shift x 0 and
      y `+shiftY`, the three behind it at 1/3, 2/3 and 1 of the shift to the right and up
      (`transformViewAtIndex`); each item sits in a `StackFrame` padded 4dp (`FRAME_PADDING`).
      The card that slides in on a swipe up (relative index 0) is hidden at rest
      (`transformViewForTransition`, `toIndex == 0`).
    - So the stack is oversized and clipped: `stack_bleed` reaches 4dp past each edge (the frame
      padding); the stack is that height / 0.9 tall, bottom aligned (weightSum 0.9), so the front
      card fills the height exactly; it's 5 x that width wide (weightSum 0.2) and every item is
      given the widget's width (`setViewLayoutWidth`, dp, from OPTION_APPWIDGET_SIZES; one sized
      layout per reported size, up to 4, the launcher picks the closest), so the shift is about 4
      widths and the cards behind start a widget or more to the right. `stack_clip` (the widget's
      bounds) clips them whatever the host does. Items take the full height offered (huge
      `minHeight`). With no sizes known: the screen width less 32dp.
    - Swipe down: the front card follows the finger down and fades (StackSlider, 1:1), the next
      card drops in from above-right in 100 ms (`STACK_RELAYOUT_DURATION`). Swipe up: the
      previous card slides up from below. The threshold is StackView's own (20% of 70% of the
      stack's height, about 16% of the widget's height).
    - No glow: StackView's drag highlight and tap outline take `resOutColor` / `clickColor`
      (private attrs, `?colorPrimary` in `Widget.Material.StackView`) from `?android:stackViewStyle`
      (public). The StackView's `android:theme` (`GlanceStackTheme`) points that at an empty style,
      so both are 0 (transparent).
    - **Empty view** (`stack_empty`, `setEmptyView`): the front card drawn directly (normal
      PendingIntents). `AdapterView` shows it whenever the stack has no adapter or no items.
      `RemoteViews.SetRemoteCollectionItemListAdapterAction` sets **no adapter** when the views are
      applied outside an `AppWidgetHostView` ("setRemoteAdapter can only be used for AppWidgets"),
      which is the likely cause of the blank widget in the 2026-12-29 16:24 screenshot (a Stack
      widget, long-pressed in One UI Home, an empty frame; inferred: that One UI redraws a
      long-pressed widget outside its host view, which can't be checked from here). A refresh
      reuses the adapter (`setData`) with at least 2 cards, so it never empties the stack.
    - The first version (opaque wallpaper-coloured plates, content in the lower-left 7/8) looked
      wrong on the Samsung foldable (recording 2026-12-29 16:22): items are measured *at most*, so
      each plate shrank to a pill around its text, and the spread rule then pushed the cards
      behind sideways by the leftover width, so two or three pills showed side by side.
    - Taps: a collection item can only send a fill-in intent, so the stack's template is
      `GlanceButtonActivity` (mutable, explicit, unexported); the card's fill-in opens what the
      card opens in Taps mode (its action, the calendar for the date), a button's fill-in presses
      that button. Caveat: a refresh that changes the number of cards can move the stack to another
      card (`checkForAndHandleDataChanged`).
    - Left as is: the card is sized from the size the launcher reports; if that is off, the card's
      right edge is off by the same amount. During a swipe the outgoing and incoming cards overlap
      for about 0.1 s.
  - **Swipe test widget** ("Enhanced Glance (swipe test)", `GlanceSwipeWidgetProvider`): see
    "Swipe test: Remote Compose" below.
- **Pips**: each card carries the row of dots with its own dot lit, so the dots always match the card
  in view. Tapping a dot jumps to that card.
- **Taps**: everything in the paged widget is a direct PendingIntent (no collection, so no fill-in
  template or trampoline activity): the zones and dots are broadcasts to `GlanceWidgetProvider`
  (`ACTION_SCROLL`), the middle zone is the card's own action, buttons go to `GlanceButtonActivity`.
- **Auto-rotate** (setting, **off** by default, as in Origami where the front card shows and you page):
  when on, a `ViewFlipper` (`autoStart`, `flipInterval`, 3 to 30 s, 8 s by default) takes the cards
  in turn instead, with dots and the same fade out, then in; a tap opens the card in view.
- **Progress** (timers, parcels, battery): `ProgressBar`.
- **Background plate**: optional rounded plate drawable with adjustable alpha; text colour follows the
  wallpaper's light/dark hint by default.

### Swipe test: Remote Compose (RemoteViews.DrawInstructions)

Checked 2026-12-29 against the platform docs, AOSP source and maven.google.com. **Feasible with
public API and published libraries**, so it ships as a second widget for testing.

- **Platform API (public, API 35)**: `RemoteViews(RemoteViews.DrawInstructions)`,
  `DrawInstructions.Builder(List<byte[]>).build()`, `DrawInstructions.getSupportedVersion()`
  ([RemoteViews](https://developer.android.com/reference/android/widget/RemoteViews),
  [DrawInstructions](https://developer.android.com/reference/android/widget/RemoteViews.DrawInstructions),
  [Builder](https://developer.android.com/reference/android/widget/RemoteViews.DrawInstructions.Builder)).
  There is **no `RemoteViews(DrawInstructions, fallback)`** constructor, and a sized/landscape
  RemoteViews must not mix XML and DrawInstructions (IllegalArgumentException), so the fallback is
  chosen by the app at runtime.
- **Host side**: no launcher opt-in. `RemoteViews.apply` in the **launcher's own process**
  inflates the framework's `com.android.internal.widget.remotecompose.player.RemoteComposePlayer`
  when the RemoteViews has draw instructions, and maps document host actions to
  `setOnClickPendingIntent(id, …)` via `addIdActionListener`
  ([RemoteViews.java](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/widget/RemoteViews.java)).
  It is gated by the read-only aconfig flag `android.appwidget.flags.draw_data_parcel`
  ([flags.aconfig](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/appwidget/flags/flags.aconfig)),
  ENABLED in the AOSP release configs ap3a and bp1a
  ([build/release](https://android.googlesource.com/platform/build/release/+/refs/heads/main/aconfig/bp1a/android.appwidget.flags/draw_data_parcel_flag_values.textproto)).
  With it off, the instructions are silently dropped when parcelled. Any launcher that hosts
  widgets through `AppWidgetHostView` (One UI Home included, presumably) gets it from the
  framework; a launcher that inflates RemoteViews some other way would not.
- **System player versions** (`CoreDocument.DOCUMENT_API_LEVEL` / protocol): android16-release
  6 / 1.0, android16-qpr2-release 8 / 1.2, android17-release 9 / 1.3
  ([android17 CoreDocument](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android17-release/core/java/com/android/internal/widget/remotecompose/core/CoreDocument.java)).
  The player refuses a document with a newer protocol (`RemoteComposePlayer.setDocument` →
  `canBeDisplayed`).
- **Libraries** (maven.google.com, group `androidx.compose.remote`, latest **1.0.0-alpha26**:
  remote-core, remote-creation(-core/-android/-compose), remote-player-core/-view/-compose,
  remote-tooling-preview; [group index](https://dl.google.com/android/maven2/androidx/compose/remote/group-index.xml)).
  This app uses only `remote-creation-android:1.0.0-alpha26` (writes documents; the player is the
  system's). The creation API is `@RestrictTo(LIBRARY_GROUP)` in alpha (lint warning only).
  AOSP's own widget demos (`compose/remote/integration-tests/player-view-demos`, `RcTicker`,
  `TickerWidgetProvider`) do the same: write at document API level 7 with the widgets profile,
  then `RemoteViews(DrawInstructions)`.
- **Paging**: a `row` of `fillParentMaxWidth()` pages (or, up-down, a `column` of
  `fillParentMaxHeight()` pages under a vertical scroll modifier, driven the same way by touch Y) (each exactly the row's viewport width:
  `LayoutManager` resolves fillParentMaxWidth to `mViewportWidth`) under a horizontal scroll
  modifier, driven by the app's own pager (`GlanceSwipeRenderer.Pager` / `PagerScroll`):
  - A TouchExpression **on the row itself** drags the scroll position with the finger. Its window
    is the page nearest the position, one page either side (`lo`/`hi`, float expressions at the
    top of the document), and it stops with `STOP_NOTCHES_EVEN` over 2 notches of one page
    (`notchMax = lo + 2 pages`), so every stop is a whole page and a fling moves at most one.
    One page = the scroll modifier's max (`(pages - 1) x page width`, loaded at each layout) /
    (pages - 1), so the stops are exactly the pages' x positions on any widget width.
  - Easing `{0, 2.4, 40 x width, 4 x width}` px: a whole page settles in about 0.3 s.
  - The scroll modifier only draws the row at that position (its own TouchExpression is a
    placeholder on a scratch variable; the modifier applies its position only when it has one).
  - Why not the first version (`addModifierScroll`'s TouchExpression inside the scroll modifier,
    `STOP_NOTCHES_SINGLE_EVEN` on 17): seen on the Samsung foldable (2026-12-29), cards stopped
    part-way with the neighbours cut off at the edges. In the android17 player
    ([TouchExpression](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android17-release/core/java/com/android/internal/widget/remotecompose/core/operations/TouchExpression.java),
    [ScrollModifierOperation](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android17-release/core/java/com/android/internal/widget/remotecompose/core/operations/layout/modifiers/ScrollModifierOperation.java)):
    (1) SINGLE_EVEN bounds a stop to the position at touch-down plus or minus one page, not to a
    page, so a swipe started while the last one is settling ends off-page and keeps the offset;
    (2) the default easing (max velocity 7, acceleration 5; time = distance / 14 capped at 2 s)
    crawls for up to 2 s, which looks stopped; (3) `ScrollModifierOperation.onTouchCancel` never
    ends its TouchExpression, so a gesture the launcher takes over (ACTION_CANCEL) leaves the row
    where the finger was. A TouchExpression on the component itself is ended with `touchUp` on
    cancel too (`Component.onTouchCancel`), so it settles.
  - Snapping and dragging run in the launcher; the app hears nothing until a tap. Taps open the
    card in view: each page has its own click (host action), and clicks are hit-tested with the
    scroll offset, so only the page in view gets them; a drag never clicks (the player clicks only
    without movement).
- **Swipe direction** (Settings → Look → Swipe direction: **Up-down**, the default, or Sideways).
  Seen on the Samsung foldable in Origami (screen recording 2026-12-29 15:50, after the own-pager
  build 48ce059): sideways drags started on the widget, moved it 5 to 20 percent, then snapped back
  (0:04.4, 0:11.6, 0:12.4, 0:13.1, 0:15.2); dragging back from the last card never moved the widget,
  and the home screen's previous page slid in instead (0:17.3, 0:18.9, 0:20.3, 0:23.0, 0:25.5; a
  full home page change at 0:17.4 and 0:28). Only a steep, mostly-downward drag paged it (0:14.0 to
  0:16.0). Why:
  - The system player never calls `requestDisallowInterceptTouchEvent`
    ([android17 RemoteComposeView.onTouchEvent](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android17-release/core/java/com/android/internal/widget/remotecompose/player/platform/RemoteComposeView.java));
    the androidx player's `Header.FEATURE_DISALLOW_INTERCEPT_TOUCH` (alpha26) isn't in the
    android17 player, so a document can't ask for it.
  - Launcher3's `Workspace.determineScrollingStart` (Origami's too) takes any drag within 60 degrees
    of horizontal once it passes the touch slop (up to 5 times the slop between 30 and 60 degrees)
    and cancels the widget's gesture; the pager then settles on the nearest page, i.e. back.
    Steeper drags are never taken by the workspace, and `LauncherAppWidgetHostView` already stops
    the drag layer (swipe up for apps, down for notifications) from taking a gesture that starts on
    a DrawInstructions widget (`isTaggedAsScrollable`: layout id 0). So up-down paging gets the
    whole gesture; sideways stays as an option for launchers that don't page sideways.
  - Release rule (android17 `TouchExpression.getStopPosition`, not settable from a document): the
    page nearest `position + velocity / 2`. A drag held still at release needs half a page; a moving
    one changes page past a quarter of a page at half a page per second, and a flick from a few
    pixels. The drag follows the finger 1:1 from the first move (no slop on TouchExpression), on the
    whole widget (the strip fills it).
  - One UI Home (Samsung foldable, recording 2026-12-29 16:22, up-down build ee107a4): the swipe test
    widget never changed card; two downward drags on it opened the notification shade instead
    (0:01.8 and 0:07.6), so One UI's home screen, unlike Launcher3, takes downward drags that start
    on a DrawInstructions widget. Stack swipe paged in the same recording.
  - Left as is: a very slow drag that stays inside the widget for the launcher's long-press time
    (0.75 x the system long-press timeout) can still pick the widget up, as the player doesn't tell
    the workspace a scrollable child took the touch.
- **Fallback** (`GlanceSwipeRenderer.support()`): API < 35, `getSupportedVersion() < 7`, or the
  flag off (checked by parcelling a RemoteViews(DrawInstructions) and seeing whether the payload
  survives), or a render that throws → the normal widget (tap-zone pager) for that widget.
  Settings → Look shows "Swipe engine: remote compose / fallback" with the reason.
- **Limits of the test document**: text only (no icons or album art yet), the date is static text
  redrawn at midnight (each minute with the time shown), countdowns don't tick, and the plate
  follows the 2-row plate setting.

### Stack swipe: blank after returning home (29 Dec 2026 recording)

Seen on the Samsung foldable (Android 17) in Origami (dev.dawnofwar911.foldlauncher, the host
in the log; not One UI Home): widget 118 (Enhanced Glance, Stack swipe) went blank every time the owner
came back to the home screen (from Enhanced Glance settings at 16:56:45, recents at 16:57:05,
the pin dialog at 16:57:14) and stayed blank until he swiped on it; the swipe test widget (119,
Remote Compose) and the launcher's own Glance never did. The app process stayed alive (pid 28020
throughout), nothing failed to inflate and nothing was too large. Each time, Origami's
AppWidgetHost.startListening (LAUNCHER_ONRESUME) re-applied the stored render, sometimes followed
by the app's own update. RemoteViews recycles the old layout (same layout id), so the
RemoteCollectionItems action becomes RemoteCollectionItemsAdapter.setData -> notifyDataSetChanged
-> AdapterViewAnimator.refreshChildren, which swaps every card's view inside StackView's existing
frames; the front card then stayed undrawn until a swipe ran a new transition. Re-applies while the
home screen was in view (resizing) didn't do it. There is no RemoteViewsService to fix: the stack
uses RemoteCollectionItems, and from Android 15 an intent adapter is converted to the same items
action anyway.

Fix: the stack is a nested RemoteViews (glance_stack_body.xml) removed and added into stack_host
on every render. A nested view added without a stable id is never recycled, so every apply,
the launcher's re-apply included, builds a new StackView from setAdapter -> showOnly(0), the path
a newly added widget takes, which always drew. The empty view (the front card drawn directly)
stays as the fallback. A re-apply now shows the first card again rather than the one swiped to.

Telling the widgets apart: the picker names them "Enhanced Glance" and "Enhanced Glance (swipe
test)", and Settings > Look > "Widgets on your home screen" lists each widget id with its mode
(Taps / rotate / Stack swipe; swipe test sideways or up-down, or its fallback) and 1-row / 2-row.

### Stack swipe: no swipe at all after 84f6d10 (29 Dec 2026, 18:31)

After 84f6d10 the Stack widget came back fine on returning home but never swiped, at any size.
Cause: the StackView's setRemoteAdapter was an action of the nested body RemoteViews. Launcher3
(and so Origami) gives every widget host view an executor (BaseLauncherAppWidgetHostView:
setExecutor(THREAD_POOL_EXECUTOR)), so views are applied asynchronously, and in the async path
a nested RemoteViews' actions run with the view it is added into (stack_host) as root parent
(RemoteViews.ViewGroupActionAdd.insertNewView -> AsyncApplyTask.onPostExecute). The collection
action refuses any root parent that isn't an AppWidgetHostView ("setRemoteAdapter can only be
used for AppWidgets"), so the StackView had no adapter and its empty view (the front card, drawn
directly) was all there was: it looked right, tapped right, and could not swipe.

Fix: setRemoteAdapter, setPendingIntentTemplate and setEmptyView go on the root RemoteViews,
after the addView of the new body. They then run with the host as root parent, once the new
body is in place; on a reapply the new body is inserted before the old one (removed at the end
of the apply), so findViewById reaches the new StackView. The body is still never recycled, so
the blank-on-return fix stands.

Each Stack render builds a new StackView, which ends a swipe in progress and goes back to the
first card, and the widget is redrawn on many triggers that change nothing on it (notifications,
media events, scheduled redraws). So GlanceUpdater now sends a Stack render only when
GlanceRenderer.stackKey changes (the cards as LauncherFeed.signature sees them, a running
progress bar to the nearest 5%, the settings, sizes, text colours, date formats, configuration);
any system broadcast (update, resize, boot, locale, time) forgets the last key and sends a fresh
render. A launcher re-apply on returning home still shows the first card.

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
  (`dev.dawnofwar911.foldlauncher.action.GLANCE_POST`), same extras. The open receiver takes this
  app's own key and, while set and in use, the launcher's key handed over with `set_host_key`
  (docs/LAUNCHER_API.md, section 11), so one key in a Home Assistant automation posts to both.

## Two modes: widget and launcher

The engine (sources, cache, ranker) is the same in both; only what draws the cards differs.

| | Widget mode | Launcher mode |
| --- | --- | --- |
| Where | any launcher, One UI and Pixel included | launchers that take a third-party At a Glance |
| Drawn by | RemoteViews (`widget/`) | the launcher's own At a Glance view |
| Paging | one card per tap (default); Stack swipe; swipe test widget (Remote Compose, up-down by default, sideways as a setting) | sideways pager, as in Origami |
| Live bits | TextClock, Chronometer | the launcher's view (countdowns, progress) |

Both can run at once. Every render (`GlanceUpdater`) draws the widgets and publishes the same
ranked list to `launcher/LauncherFeed`; when the cards changed, launchers are told. With no widget
placed, renders and jobs carry on while a launcher has asked for the cards in the last two days.

Launcher mode has two ways in:

- **Smartspacer** (`launcher/GlanceSmartspacer*`, plugin SDK `com.kieronquinn.smartspacer:sdk-plugin:1.1.2`,
  same `sdk-core` 1.1.2 as Origami's `sdk-client` 1.3): a Smartspacer target with the ranked cards
  (front card first, date card left to Smartspacer's own date; Basic template, Head-to-Head for a
  live/finished match with crests, Button for a Now Playing card with Play/Pause/Next) and a weather complication beside the date. Works in Origami's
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
  - [x] page between cards, all up to 8: one card per tap (left / right third, or a dot). The
    swipeable ListView was replaced: it flung past several cards per swipe. Auto-rotate is opt-in
  - [x] background plate (2-row, with opacity) and text colour from the wallpaper's dark-text hint
  - [x] posted cards' buttons and Now Playing play/pause/next (phone, Cast, Home Assistant; tonal
    pills; broadcast, or the confirm dialog activity when a button asks first)
  - [x] "Preview cards" and date/time format settings
- [x] **M3 Listener**: own NotificationListenerService for timers (Google Clock, Samsung Clock), now playing,
  parcels, Wallet passes; flights from the calendar; Chronometer countdowns; earbuds battery; torch.
- [x] **M4 House**: Google Home/Nest speaker timers (googlehome/) and house-wide now playing over Cast;
  optional Home Assistant now playing. Polled inside the poll window (below), not WorkManager.
  One card per playback (Origami PR #31 at 248fe1a, the PR head on 2026-12-29; ported word for
  word in `NowPlayingProvider.targets` / `phoneMatch`, replacing the wrong rule of 121ce20, which
  folded any same-app or remote match into the phone's card and dropped the house card's buttons):
  - **Match**: a house player (Cast receiver, or a Home Assistant player not already covered by a
    Cast one) is the phone's playback when it shows the **same track** (title equal ignoring case and
    punctuation, artists equal or one containing the other), or, only when the phone's session is
    remote (`PLAYBACK_TYPE_REMOTE`, e.g. Google Play services' "Shared controls" after asking the
    Assistant to play on a speaker: title = Cast app "Relaxing Sounds", artist = "Kids' Speaker"):
    the session's names (title, artist, notification/app labels, album, display title/subtitle/
    description, album artist) include the **Cast app** or contain the **device name**; or the
    session's package contains the Cast app; or the player is the **only house device playing**.
    A local (non-remote) session never matches on app or package alone, so a speaker playing
    something else keeps its own card.
  - **Card**: of the matched players, the first with Play/Pause stands for them. When it has
    Play/Pause the **house card** stays, its subtitle **leads with "on <device>"** ("on Jo's
    Speaker · Artist"), it takes the phone card's place (score) and its tap is the **session's
    notification tap**; the phone's card goes. When none has Play/Pause the **phone's card** stays
    with "· on <device>" added (just "on <device>" when its subtitle was the device name) and the
    house card goes. Other matched players (a group and its speaker) are dropped either way.
  - Merges and every comparison are logged under `FoldGlance` (`nowplaying: compare …`,
    `nowplaying: merged …`), as in Origami, so the rule can be tuned from a debug log.
  Done in `NowPlayingProvider`, so the widget, the native API and Smartspacer all get the same cards.
- [x] **Now Playing buttons** (2026-12-29): the phone's own card now has **Pause** (or Play) and
  **Next** pills too, on the session's transport controls (`button.media.pause|play|next`), like the
  Cast (`button.cast.*`) and Home Assistant (`button.ha.*`) cards. Since Origami PR #33 (2858ab5 +
  ce9b20e on `fold/review-fixes`) these follow Origami's rule exactly (`PhoneMediaRules`):
  Play/Pause, labelled by the state, when the session declares play/pause or declares no actions;
  Next only while playing and when it can skip. A session the user pauses keeps its card with
  **Play** for 60 s (`PAUSED_KEEP_MS`), then the card clears (the widget schedules a redraw for the
  expiry through `Snapshot.redrawAt`, so it clears even if the process is gone). Where they work:
  - widget (tap zones and swipe test): a broadcast to `GlanceActionReceiver` (`CODE_BUTTON`, by card
    id and the button's stable id), so no activity opens; a button that asks to confirm still goes
    through `GlanceButtonActivity`'s dialog, and the Stack swipe mode still uses its fill-in template.
  - native API: the button Bundles carry the ids above with `house = true`; `performAction(target,
    id)` presses them (Origami's app mode does exactly that).
  - Smartspacer: a Now Playing card with a button is Smartspacer's **Button** card (track as title,
    Play/Pause/Next glyph and label); the button's tap (`subCardAction`) presses it, the rest of the
    card opens what the card opens. Android 12 has no template data, so there the button opens the
    card. One button only (Smartspacer's template has one).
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
- [x] Now Playing one card per playback: Origami PR #31 (248fe1a) matching, card choice, "on
  <device>" wording (device first on a kept house card, "· on <device>" after the artist on a kept
  phone card), and the session's tap on a kept house card. See M4 above.
- [x] Phone Now Playing card (Origami PR #33, 2858ab5 + ce9b20e on `fold/review-fixes`, the PR head
  on 2026-12-29): `MediaListener` (first playing session wins; a paused session keeps its card for
  `PAUSED_KEEP_MS` = 60 s, then clears; `playPause()` through the transport controls, falling back to
  the play/pause key), `NowPlayingProvider` (tap opens notification contentIntent → session activity
  → launch intent, else play/pause; Play/Pause + Next buttons as `phoneButtons`), `PhoneMedia`
  (transport-control presses: Enhanced Glance's `NowPlayingProvider.press`). Pure rules in
  `PhoneMediaRules` (tested in `PhoneMediaRulesTest`). Cast/HA merge rule unchanged (`NowPlayingMatch`).
  Intentional differences: the buttons carry the session's package, not its `MediaSession.Token`
  (a widget broadcast routes them; the tracked session of that package is pressed), and a failed
  transport-control press falls back to the media key; the no-intent tap is a broadcast to
  `GlanceActionReceiver` (a widget can't run Origami's `onClick`); controllers are kept between
  notification changes (Origami rebuilds them every update), so track info is reloaded each update;
  the paused expiry is also scheduled as a widget redraw (Origami only posts a Handler callback).

### Differs from Origami (Enhanced Glance's side is ahead; Origami to follow)
- [x] ~~Phone Now Playing card buttons~~ and ~~phone card tap with no notification intent~~:
  both resolved by Origami PR #33 and ported back (see Ported above).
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
- [x] Code taps (torch off, play/pause with no notification to open) and buttons that need no
  confirmation (Now Playing Play/Pause/Next, plain posted buttons) go through a broadcast receiver;
  buttons that ask first go through a dialog activity (Origami runs them in its own view).
- [x] Onboarding is one card ("Welcome to Enhanced Glance · Tap to choose what it shows").
- [x] Preview cards change card every 4 s by redrawing the widget (alarms may batch a little).
- [x] Persian and Lunar dates are formatted by the app and redrawn at each change (TextClock only
  knows the Gregorian calendar).
- [x] Paging is by tap (left / right third, dots), one card per tap; no swipe. See Rendering above.
  Smartspacer shows a timer's end time
  ("Timer", "Pasta · until 14:32") since it can't count down, and has no room for tracks; of the
  buttons only a Now Playing card's first one (Button card) shows there.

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

Every build is signed by CI (`signing/`: v2 with the retired CI key, v3 with the private `glance-release` key through APK Signature Scheme v3 rotation, certificate SHA-256 `08:48:D5:3C:24:2E:5F:F2:39:A2:8B:88:1A:CD:24:51:C3:90:67:E4:CA:69:4B:B8:7C:FA:41:A2:82:C0:16:D7`), so updates install over each other.
Each PR also attaches its APK to the workflow run.
