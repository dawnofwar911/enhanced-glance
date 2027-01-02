# Enhanced Glance: plan

Enhanced Glance is a Pixel-style At a Glance as a normal home-screen widget, so it runs in any
launcher, Samsung One UI included, and the At a Glance provider for Origami. It began as a port of
Origami's built-in At a Glance; that has been removed from Origami (December 2026), so **Enhanced
Glance is the single source of truth for Glance behaviour**. Only the wire values in origami-core and
the launcher contract are shared ([CONTRACT.md](CONTRACT.md)). Package `dev.dawnofwar911.enhancedglance`, minSdk 31 (Android 12, needed for
responsive widget layouts), target 37.

Design language: shared with Origami and Enhanced Feed in origami-core's DESIGN.md; read
[DESIGN.md](DESIGN.md) before any UI work.

Tests: shared with Origami and Enhanced Feed in origami-core's
[TESTING.md](https://github.com/dawnofwar911/origami-core/blob/main/TESTING.md). **Tests: edit
before you add**: extend the test file named after the class, a bug fix is a new table row, one place
per rule, and each PR says tests added / changed / removed. Audit: [TESTS_AUDIT.md](TESTS_AUDIT.md).

## Architecture

The engine kept the folder and class names it was ported with.

```
app/
  smartspace/model/      SmartspaceTarget, SmartspaceAction, SmartspaceScores        (copied)
  smartspace/glance/     pure logic: GlanceRanker, GlanceTiming, GlanceAlarm, GlanceRain,
                         GlanceFootball(+Teams), GlanceBold, GlanceNet/GlanceBackoff, GlanceCardCache,
                         GlanceImages, GlanceApi/GlanceCardStore, GlancePostReceiver   (copied)
                         GlanceWeather, GlanceLocation                                 (new)
  smartspace/provider/   SmartspaceDataSource + one provider per source; SmartspaceProvider merges,
                         caches and ranks (Origami's providers, Flow loop -> one snapshot per render)
  f1/core/               F1 live tracker, pure Kotlin (no Android; to move to origami-core): SignalR
                         protocol, state merge, TrackStatus, derived fields, alerts, Jolpica, OpenF1,
                         card planning, replay                                          (new, M5)
  f1/                    F1 on Android: SignalR client (OkHttp), OpenF1 poller, live hub, live
                         foreground service, alarm, notifications, standings screen     (new, M5)
  prefs/GlancePrefs      DataStore with Origami's PreferenceManager2 keys and defaults
  widget/                GlanceRenderer (RemoteViews), GlanceUpdater, GlanceScheduler (alarms + jobs),
                         GlanceRefreshJob (JobService), GlanceWidgetProvider
  SettingsActivity       Compose settings in Origami's design language: home with a health check,
                         search and six categories; a page per category and per card with options
                         (SettingsTree: routes and the search index; docs/SETTINGS.md)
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
  - **Stack swipe** (Settings → Appearance → Widget paging → *Stack swipe*; global for every Enhanced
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
    - So the stack is oversized and clipped (`GlanceStackGeometry`, checked by
      `GlanceStackGeometryTest`): `stack_bleed` reaches 4dp past each edge (the frame padding);
      every item is given the widget's width **and height** (`setViewLayoutWidth` /
      `setViewLayoutHeight`, dp, from OPTION_APPWIDGET_SIZES; one sized layout per reported size,
      up to 4, the launcher picks the closest); the stack is that width / 0.9 wide (weightSum 0.9,
      start aligned) and **5 x** that height tall (weightSum 0.2, bottom aligned). The items are
      then far shorter than 90% of the stack, so the vertical shift is the stack's height less
      the item's: the front card is exactly the widget at the bottom, and the cards behind sit
      1.4 to 4 widget heights above it (and a little to the right), out of view. `stack_clip`
      (the widget's bounds) clips them whatever the host does. With no sizes known: the screen
      width less 32dp at 40dp / 100dp.
    - Swipe down: the front card follows the finger down 1:1 (StackSlider). StackView's own
      threshold is 20% of its slide (70% of the stack's height), here 0.7 of the widget's height,
      so when it lets go the card is mostly below the widget, and it is out of view after a few
      percent of its slide-out; then the next card drops in from above in 100 ms
      (`STACK_RELAYOUT_DURATION`). Swipe up: the previous card waits 3.5 widget heights below and
      follows the finger, so it stays out of view during the drag; past the threshold the front
      card goes up and out in 100 ms and the previous card rises into place. One card's text at
      a time, though the cards are see-through.
    - **Overlap fixed 2026-12-29 (19:39 recording, main-31 fff6163, Origami):** with the stack
      only 1/0.9 of the widget's height the threshold was 16% of the widget's height, so
      StackView let go of the outgoing card at 71% opacity (`viewAlphaInterpolator`), still almost
      in place, and it took up to 400 ms (`DEFAULT_ANIMATION_DURATION`) to slide 0.78 of a widget
      height and fade, while the next card was at the front after 100 ms: "Tue 29 Dec" over
      "Spurs 0-0 Brighton", then "Choose Hello Fresh" over it. The second card in the recording
      is that outgoing card (half transparent: its crest's white only reads where the wallpaper
      behind is light), not the empty view: AdapterView.updateEmptyStatus shows the empty view
      only with the stack GONE and hides it as soon as the stack has items. Opaque cards were not
      an option (the plate setting may be off and RemoteViews can't sample the wallpaper), nor
      were StackView's in/out animations (StackView drives its own transitions in
      `transformViewForTransition`; `inAnimation` / `outAnimation` are not used by it), so the
      fix makes StackView's own distances bigger than the widget.
      In the same recording, the "ghost" at the top of Origami's resize frame is one card, the
      2-row (bold) layout (eyebrow line, headline, large crests) drawn while the frame was dragged
      shorter than 2 rows: the host re-picks a sized layout as the frame moves. Existing widgets
      need no re-adding after an update: MY_PACKAGE_REPLACED forgets every Stack key and redraws
      every widget id (GlanceWidgetProvider.onReceive).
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
      right edge (and, since the overlap fix, its vertical centre) is off by the same amount.
  - **Swipe test widget**: removed 29 Dec 2026 once the main widget's Stack swipe worked; see
    "Swipe test: Remote Compose (removed)" below.
- **Pages** (2026-12-31, matching Origami build 349's hosted Glance): every mode draws *pages*, not
  bare cards (`glance_page.xml`, `glance_page_tiles.xml`, `glance_page_dash.xml`, built by
  `GlanceRenderer.pageViews`). A page is everything that changes with the card in front: the card
  with its detail panel, the tiles of layouts B and C (the cards after it), the page dots with its
  own dot lit, and with Taps paging the tap zones under the card. So the panel, the tiles and the
  dots always move with the card: Taps fades the whole page out and the next in; Auto-rotate flips
  whole pages; Stack swipe swipes whole pages (its items are the widget's full size). The plate is
  the root's and stays put behind every page. This is the only way both halves of a wide widget
  can follow a swipe: a RemoteViews collection never tells the app which item is showing, so a
  tile column outside the swiped view could only ever show the first card's neighbours.
- **Pips**: on the 2-row and wide layouts the dots are the page's (`page_dots`): inside the plate
  at its bottom-left, in line with the card's text (20dp plate padding less the dot's 4dp padding)
  and 8dp above the plate's bottom, as Origami's (BcSmartspaceView, dots inside the plate). In
  Dashboard (C) they sit at the bottom-left of the card, not under the tiles (Origami puts them at
  the plate's very bottom, which in a widget would sit on the first tile). The 1-row card keeps its
  own dots beside its text. Tapping a dot jumps to that card (Taps paging only).
- **Taps**: everything in the paged widget is a direct PendingIntent (no collection, so no fill-in
  template or trampoline activity): the zones and dots are broadcasts to `GlanceWidgetProvider`
  (`ACTION_SCROLL`), the middle zone is the card's own action, buttons go to `GlanceButtonActivity`.
- **Auto-rotate** (setting, **off** by default, as in Origami where the front card shows and you page):
  when on, a `ViewFlipper` (`autoStart`, `flipInterval`, 3 to 30 s, 8 s by default) takes the cards
  in turn instead, with dots and the same fade out, then in; a tap opens the card in view.
- **Progress** (timers, parcels, battery): `ProgressBar`.
- **Background plate**: one optional rounded plate behind the whole widget (every page; in layouts B
  and C behind the card and the tiles alike, as Origami's one wide plate), tinted the system neutral
  that backs the text (`system_neutral1_900` under light text, `system_neutral1_50` under dark), at
  the Plate opacity setting. Origami's plate is frosted glass; a widget can't blur what is behind
  it (RemoteViews has no render effects or backdrop access), so `glance_frost` lays a top sheen
  and a hairline light edge over the tinted plate (`glance_plate_frost.xml`) as the nearest
  approximation. On the plate the tiles and the panel's boxes are a light tint only (tiles 0x4D of
  the plate tone, boxes 0x33), never a second plate; with the plate off, tiles get their own soft
  plate ("Tile plates"). Text colour follows the wallpaper's light/dark hint by default.

### Rendering: wide layouts (`widget/wide/`)

- **Breakpoints** (`GlanceWide.breakpoints`): the map always carries the 1-row (180×40) and 2-row
  (180×100) layouts; when a size the launcher reports is at least 600 dp wide (or none is known yet)
  it adds 600×100 (the chosen wide layout, Dashboard falling back to Card + tiles) and, with
  Dashboard chosen, 600×250. Every layout in the map is sent with every update, so the wide ones are
  left out for widgets that are never wide. Stack swipe draws one layout per reported size and picks
  the kind with `GlanceWide.kindFor`.
- **Layouts**: every mode uses the same roots (`glance_widget_{pager,flip,static,stack}.xml`: the
  plate, its frost and the page slots / flipper / stack) and the same pages (see Pages above). Wide
  card = `glance_wide_card.xml` (the bold card on the left, the panel on the right, half and half)
  on `glance_page.xml`. Card + tiles = `glance_page_tiles.xml` (card side 60% with its compact
  panel at 45% of it, three tiles beside), Dashboard = `glance_page_dash.xml` (card 62.5% of the
  height, four tiles under it): Origami's shares (`GlanceWideModel.DEFAULT_TILES_SHARE`,
  `DEFAULT_DASHBOARD_SHARE`, `cardShare`) and its 12dp gap. Tiles (`glance_wide_tile.xml`) are drawn
  as Origami's in both B and C (`GlanceWideTilesView`): the card's icon (20dp), its title (15sp
  bold) and its subtitle (13sp), or the live date and the weather. Each sized layout comes from the
  breakpoints above, so the launcher picks the layout for each reported size bucket by itself.
- **Panels** (`GlanceWide.Detail`): Rows, Stats, Hourly, Steps, Note and Chart, plain data on
  `SmartspaceTarget.wide`, set by each source (timers and Now Playing are merged across cards in
  `SmartspaceProvider.mergeWideRows`). `GlanceWideViews` draws them with nested RemoteViews (rows,
  figures, hours, steps), cut to what fits (`ROOM_FULL` / `ROOM_COMPACT`). Timers tick in rows with a
  `Chronometer`. Tiles reuse the cards' 1-row text (B) or the 2-row eyebrow, headline and support (C).
- **Charts** (`GlanceWideCharts`, sums in `GlanceWideChartModel`, tested): framework views, not
  bitmaps. Bars (Agile / Tracker half-hourly prices, grid carbon, rain) are vertical `ProgressBar`s
  (`glance_wide_bar.xml`, a bottom-gravity clip drawable) tinted by band (green at or under the
  cheap price, red from the peak, blue below zero; rain blue when wet), grouped evenly under their
  time labels, with a dot over now and a mark under the cheapest / greenest window; 48 bars in the
  full panel, 24 in the compact one. The UV scale is a row of tinted segments (WHO bands) with a
  pointer at today's peak. Golden hour is the day from sunrise to sunset as two stacked horizontal
  `ProgressBar`s (golden hour coloured at the end, the part of the day gone over it). Only the
  battery's ring is a bitmap: ALPHA_8, at most 192 px a side (under 40 KB), tinted by its
  ImageView and cached by size and percent, so every sized layout shares one Bitmap (RemoteViews
  parcels a shared bitmap once); its track is a ring shape.
- **Cost**: a wide widget's update carries three or four layouts of up to eight pages; panels are a
  few small text views each and tiles are one small layout each (each page of B or C repeats its
  three or four tiles, so up to 32 small tiles per wide layout; tile icons are the cards' own
  header icons, resource icons in practice). A 48-bar chart adds about 50 small
  child views (a few actions each, a few KB), far under the 1 MB an update may carry.

### Rendering: subtitles fitted whole (`GlanceSubtitle`, `GlanceTextRoom`)

- A card's subtitle (and a 2-row support line) can be a list of parts (`SmartspaceAction.subtitleParts`,
  `GlanceBold.Info.supportParts`; `withSubtitle` / `withSupport` build them): text, an optional short
  form and a priority (`LOW` details, `MEDIUM`, `HIGH` the point, `LEAD` never dropped). The plain
  `subtitle` stays their full join, and the parts are used only while that still holds, so a source
  that rewrites the subtitle afterwards (Now Playing, previews) just gets its text drawn as before.
- `GlanceSubtitle.fit` (pure, JVM-tested with a fake measurer): the lowest-priority part is shortened,
  else dropped whole; then dropped parts and full forms come back where they fit. Never "…" inside a
  part; the last part is never dropped (the view's ellipsis is the last resort for one part too wide).
- Widget: RemoteViews can't measure when drawn, so each responsive layout is fitted to the narrowest
  OPTION_APPWIDGET_SIZES entry drawn as that kind (`GlanceTextRoom.widgetWidthDp`, the screen less
  margins when unknown), less the layout's paddings, icon, buttons (1-row) or visuals (2-row), Layout
  B's hero share and the wide card's panel weight; text measured with `Paint.measureText` at the
  layout's size (14 sp subtitle, `glance_bold_support_size`) with 3% slack. Tiles too (since
  2026-12-31): a tile's subtitle is fitted to the tile's own width (`GlanceTextRoom.tileWidthDp`:
  B's 40% column, C's quarter row; less 28dp padding and the 30dp icon) at 13 sp, and a tile with no
  title fits its subtitle as the title line at 15 sp bold, so tiles no longer end in "…" mid-word.
- Launchers: `subtitleParts` / `supportParts` in the bundle (LAUNCHER_API section 4), and the plain
  `subtitle` / `support` pre-fitted for a narrow Glance (`GlanceBundles.Fitter`); the Smartspacer
  path sends the same pre-fitted subtitle. The wide panel's dedupe counts only the parts above `LOW`
  as shown, so a detail dropped from the card stays in the panel (the warning's region is now a chip).
- Times on cards use `GlanceUnits.shortTime` ("3 am", "8:05 am"; the 24-hour clock keeps "03:00").

### Swipe test: Remote Compose (removed)

A second widget, "Enhanced Glance (swipe test)" (`GlanceSwipeWidgetProvider`, `GlanceSwipeRenderer`,
`db71ec5` / `ee107a4`), drew the cards as a Remote Compose document
(`RemoteViews(RemoteViews.DrawInstructions)`, API 35+, `androidx.compose.remote:remote-creation-android`
alpha) with host-side swipe paging, up-down or sideways (Settings → Look → Swipe direction).
**Removed on 29 Dec 2026** at the owner's request once the main widget's Stack swipe worked: the
provider, renderer, appwidget-provider XML, manifest receiver, strings, the Swipe direction and
"Add the swipe test widget" rows, its lines in "Widgets on your home screen", the
`glance_swipe_direction` pref and the Remote Compose dependency and keep rules are all gone. The
main widget's Taps / Stack modes are unchanged. What it taught, for any later try:

- Sideways drags on a widget are taken by the home screen: Launcher3's
  `Workspace.determineScrollingStart` (Origami's too) cancels any drag within 60 degrees of
  horizontal, and the system player never calls `requestDisallowInterceptTouchEvent`.
- One UI Home (Samsung foldable, recording 2026-12-29 16:22) also takes downward drags that start on
  a DrawInstructions widget (they opened the notification shade), so up-down paging never changed
  card there either. Stack swipe paged in the same recording.
- The android17 player's scroll-modifier TouchExpression doesn't settle on whole pages or on
  cancel; a TouchExpression on the component itself with `STOP_NOTCHES_EVEN` did.
- The full write-up is in git history (docs/PLAN.md before the removal commit).

### Stack swipe: blank after returning home (29 Dec 2026 recording)

Seen on the Samsung foldable (Android 17) in Origami (dev.dawnofwar911.foldlauncher, the host
in the log; not One UI Home): widget 118 (Enhanced Glance, Stack swipe) went blank every time the owner
came back to the home screen (from Enhanced Glance settings at 16:56:45, recents at 16:57:05,
the pin dialog at 16:57:14) and stayed blank until he swiped on it; the swipe test widget (119,
Remote Compose, since removed) and the launcher's own Glance never did. The app process stayed alive (pid 28020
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

The settings home's status card says how many widgets are placed and whether they are drawn one
row or bold two-row (Appearance > Height says the same). It used to list each widget id with its
mode, which also told the swipe test widget apart until that was removed.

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

### Update strategy (no foreground service, except F1 while a session is live; see M5)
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
  Phone timers are read in order: Android 17 MetricStyle (Google Clock), a standard counting-down
  chronometer (`when` = end), a chronometer in the notification's views by inflating them
  (Google Clock's custom view, Samsung Clock's Now Bar chip `android.ongoingActivityNoti.chronometerRemoteView`
  and every other RemoteViews in the extras or the public version),
  the same chronometer read from the RemoteViews' parcel (`TimerViewsScan`: setBase / setCountDown /
  setStarted reflection actions) when inflating fails, then One UI Live Notification / Android 16
  extras (`LiveTimerExtras`: `android.ongoingActivityChronometerBase` + Countdown / Start, a chip
  RemoteViews nested in any bundle, an end-time or time-left key, `android.shortCriticalText` or
  the chip text when it is a time, a worded duration in the info texts), a clock timer's `when` in
  the next day, an m:ss in the standard texts, One UI's "15 m / 7:58 am" end time, and last a
  worded duration ("10 min") in a running timer's, its group's or its public version's texts,
  counted from when it was first seen. One UI's keys all start with `android.` (builds up to 213
  missed them by looking them up without it). Only when none of those holds a time does a Samsung
  Clock timer show as "Running". A timer whose buttons say it's paused is never "Running"
  (`PausedTimers`): its time left is the end remembered while it ran less when the pause was first
  seen (kept in private storage, forgotten on resume), else the chip view's setText time ("12:49",
  `TimerViewsScan.texts`), a stopped chip chronometer, a worded duration in One UI's info texts,
  else "Paused" with no time; it stands still with "Paused" in place of "until …". AOSP Clock's
  paused "4:32" text and Google Clock's MetricStyle paused duration are read first, as before. The debug report's "== Phone timers ==" section shows each step
  per notification and, for clock apps, every extras key with its value's type (never a text).
  Time left is shown the way `android.widget.Chronometer` counts down: whole seconds rounded down
  (`GlanceTimers.formatRemaining` / `shownSeconds`), so a card reads exactly what Samsung Clock's
  Now Bar and heads-up show (12:38.4 left reads 12:38; the last second reads 0:00). Builds up to
  217 rounded up and ran a second behind. A chronometer base becomes an end time (and an end time a
  widget Chronometer's base) only with `GlanceTimers.Clocks`, the wall and elapsed-realtime clocks
  read together right where the conversion happens, never a wall time read before inflating a
  clock app's views. The payload carries the exact end (`countdownEndsAt`, epoch ms).
- `GLANCE_POST` / `GLANCE_REMOVE` broadcast API kept, under the app's own action names
  (`dev.dawnofwar911.enhancedglance.action.GLANCE_POST`) and Origami's
  (`dev.dawnofwar911.foldlauncher.action.GLANCE_POST`), same extras. The open receiver takes this
  app's own key (or a trusted package); the permission receiver takes `POST_GLANCE`. No launcher
  key: `set_host_key` and Origami's relay are removed (docs/LAUNCHER_API.md, section 11), and Home
  Assistant posts here directly with this app's own key.

## Two modes: widget and launcher

The engine (sources, cache, ranker) is the same in both; only what draws the cards differs.

| | Widget mode | Launcher mode |
| --- | --- | --- |
| Where | any launcher, One UI and Pixel included | launchers that take a third-party At a Glance |
| Drawn by | RemoteViews (`widget/`) | the launcher's own At a Glance view |
| Paging | one card per tap (default); Stack swipe | sideways pager, as in Origami |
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
  Setup: Settings → Launcher mode.
- **Native API** (`launcher/GlanceProviderService`, AIDL from origami-core's `:core-protocol`,
  `core/core-protocol/src/main/aidl/.../api/`): a bound
  service found by the action `dev.dawnofwar911.enhancedglance.action.GLANCE_PROVIDER`, guarded by
  the runtime permission `dev.dawnofwar911.enhancedglance.permission.READ_GLANCE`. It hands out the
  full cards (bold info, crests, progress, countdowns, buttons) as Bundles shaped like Origami's
  `SmartspaceTarget`, with a change listener, so Origami can draw them with its own
  `BcSmartspaceView` pager and no Smartspacer. Spec: [LAUNCHER_API.md](LAUNCHER_API.md). Origami's
  side shipped in Origami PR #31 and is now its only At a Glance source.

## Origins
The engine was **copied** from fold-launcher `16-dev` (f70b574), keeping each file's Apache 2.0
header and the attribution in NOTICE; it has been Enhanced Glance's own code since, with no parity
target. Launcher-only dependencies were replaced:

| Origami dependency | Replacement here |
| --- | --- |
| `PreferenceManager2` / `PreferenceManager` | a small DataStore-backed `GlancePrefs` with the same keys |
| `SmartspaceTarget` / `SmartspaceAction` | copied as-is (model/), then mapped to RemoteViews |
| `BcSmartspaceView`, `GlanceBoldView` (live views) | RemoteViews layouts (widget/) |
| `LauncherVisibility` | not available to a widget; refreshes are time/event based |
| `BlankActivity`, `PermissionRequestActivity` | the app's own settings/permission activity |
| `NotificationManager` (launcher's listener) | the app's own NotificationListenerService |

What is still shared (wire values and the launcher contract, not logic) is in [CONTRACT.md](CONTRACT.md).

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
  - [x] battery, F1 (Jolpica schedule; live lap data was "Lap data soon", as in Origami, until the
    M5 F1 live tracker replaced it)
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
  - **Card** (since the PR after #31, Enhanced Glance's own rule): the phone's card, the matched
    players and any other cards for the same device or track are one playback
    (`NowPlayingDedupe.groups`); the card that gives the **most control** stands for it. Score:
    Play/Pause 8 (more than all the rest together), then 1 each for Next, Previous, seek, volume,
    Stop, choosing the output and opening an app, read from each source's own bits (Cast
    `supportedMediaCommands`, HA `supported_features`, the session's `PlaybackState` actions and
    volume control). Ties: more to show (title, artist, artwork, album, device, progress), then Cast
    > Home Assistant > phone. The winner takes the artwork, album and progress it lacks from the
    others, best first, and the device ("on <device>") only from a card matched to the phone's
    session. A house card standing for the phone's playback **leads with "on <device>"**, takes the
    phone card's place (score) and its tap is the **session's notification tap**; a phone card
    standing for it gets "· on <device>". No source reports progress yet, so nothing fills it.
  - Comparisons and groups are logged under `FoldGlance` (`nowplaying: compare …`,
    `nowplaying: one playback from …`), so the rule can be tuned from a debug log.
  Done in `NowPlayingProvider`, so the widget, the native API and Smartspacer all get the same cards.
- [x] **Now Playing buttons** (2026-12-29): the phone's own card now has **Pause** (or Play) and
  **Next** pills too, on the session's transport controls (`button.media.pause|play|next`), like the
  Cast (`button.cast.*`) and Home Assistant (`button.ha.*`) cards. Since Origami PR #33 (2858ab5 +
  ce9b20e on `fold/review-fixes`) these follow Origami's rule exactly (`PhoneMediaRules`):
  Play/Pause, labelled by the state, when the session declares play/pause or declares no actions;
  Next only while playing and when it can skip. A session the user pauses keeps its card with
  **Play** for 60 s (`PAUSED_KEEP_MS`), then the card clears (the widget schedules a redraw for the
  expiry through `Snapshot.redrawAt`, so it clears even if the process is gone). Where they work:
  - widget (tap zones): a broadcast to `GlanceActionReceiver` (`CODE_BUTTON`, by card
    id and the button's stable id), so no activity opens; a button that asks to confirm still goes
    through `GlanceButtonActivity`'s dialog, and the Stack swipe mode still uses its fill-in template.
  - native API: the button Bundles carry the ids above with `house = true`; `performAction(target,
    id)` presses them (Origami's app mode does exactly that).
  - Smartspacer: a Now Playing card with a button is Smartspacer's **Button** card (track as title,
    Play/Pause/Next glyph and label); the button's tap (`subCardAction`) presses it, the rest of the
    card opens what the card opens. Android 12 has no template data, so there the button opens the
    card. One button only (Smartspacer's template has one).
- [x] **M5 Extras**: leave-by, Octopus, weather warnings, birthdays, onboarding.
- [x] **M5 F1 live tracker** (spec approved 2026-12-29; branch `glance-f1`, PR #7). F1 is now
  Enhanced Glance's own (Origami's F1Provider / GlanceF1 is being removed), one F1 path:
  - [x] `f1/core` (pure Kotlin, unit-tested on the captured 2026 Abu Dhabi race): SignalR Core JSON
    protocol (negotiate token + AWSALB cookies, handshake with the 0x1E separator, Subscribe, type 3
    full state, type 1 `feed` = `[topic, patch, utc]`, ping `{"type":6}` every 15 s); merge (objects
    key by key, index-keyed patches onto arrays, `_deleted`, `_kf`); TrackStatus 1 clear, 2 yellow,
    4 SC, 5 red, 6 VSC, 7 VSC ending; derived fields (leader and gap, followed drivers' positions and
    gaps, places gained from the grid, fastest lap, pit stops, latest race control message, session
    start from local time + offset, chequered flag time); alerts diff with stable ids; Jolpica
    season schedule, standings and results; the OpenF1 fallback converter (rows → the same patches);
    `F1Plan` (which cards, scores, live window, next change); replay engine (`eg-f1-replay/1`)
  - [x] Live data: `F1LiveService`, a `specialUse` foreground service that runs only from 5 min
    before a shown session until live timing says it's over (cap 4 h); one WebSocket, no wake lock;
    with the screen off and no alerts on the socket closes until the screen is back; widget redraws
    at most every 10 s, none with the screen off; reconnect backoff 2/5/15/30/60 s, then 5 min of
    OpenF1 polling (20 s) before trying the socket again. Started by an exact alarm at the live
    window (USE_EXACT_ALARM, shared with live football), by opening the app, or by a refresh job when
    Android allows it; otherwise job mode: each refresh job (about every minute while live) takes
    a one-shot Subscribe snapshot, falling back to OpenF1
  - [x] Cards in the ranking (`F1Provider`): countdown (off / 1 h / 1 day / 1 week; score 3 rising to
    9 in the last hour), live card with the chosen fields (9.4), results card for 1 / 3 / 12 h
    (6 for the first hour, then 3.5; live timing's classification, else Jolpica's). Hard cap
    (2027-01-01): a results card, and the wide panel that goes with it, shows for at most 7 days
    after its session (`F1Plan.RESULTS_MAX_MS`), for every race, whatever the stored hours say;
    after that nothing results-related shows until the next countdown or session applies. A 404
    from `current/last/results` (or sprint / qualifying), as between seasons, is no data
    (`Jolpica.isNoData`): the repository returns null instead of throwing or serving last season's
    copy, so the schedule, countdown and standings carry on
  - [x] Settings (own page under the Formula 1 switch): drivers and teams to follow (any number, or
    none), sessions (race, sprint, qualifying, sprint qualifying, practice), countdown, live card,
    live fields (leader + gap, followed positions + gaps, lap count, SC/VSC/red flags, fastest lap,
    places gained/lost, followed pit stops, latest race control message), results hours, alerts
    (session start, red flag / SC, followed driver overtakes or is overtaken, followed driver
    retires, final result), tap target (F1 app, live timing on the web, in-app standings)
  - [x] Alerts as notifications ("F1 alerts" channel), each event once across processes
  - [x] Standings screen (session order, drivers, teams)
  - [x] Top 3 live field (`top3`, 2026-12-29): `f1/core/F1Top.kt` (pure, `F1TopTest` on the
    replay). 2-row: "VER · NOR +1.2 · PIA +3.4" as the supporting line (short gap to the leader,
    "+1L" lapped, none when unknown), the other fields beside the eyebrow; 1-row: codes only
    ("VER NOR PIA") after flag and lap. Followed drivers in it are bold (StyleSpan) and sent as
    header `emphasis` in the launcher API; outside it they keep their own field. Replaces the
    leader field when both are on. Default on; a one-time DataStore migration swaps a stored
    `leader` for `top3`. The results card always leads with the podium "1 VER 2 PIA 3 ANT".
  - [x] Replay of the 2026 Abu Dhabi race from the bundled
    `assets/f1/replay_abu_dhabi_2026_race.jsonl` (355 KB as text, 44 KB deflated in the APK; never `.gz`, which AGP renames; built from OpenF1 with `tools/f1replay`),
    through the same state, card and alerts. In main assets, not debug-only: CI ships the release APK.
    - **Preview a race** (F1 settings, `eg-tidy`): one tap plays it at 60x through the real card
      with normal styling, labelled **Replay** (eyebrow "Abu Dhabi GP · Replay", "Replay" where live
      says "Live", 1-row title "Race replay · Abu Dhabi GP", results "Replay · Race result · Abu Dhabi
      GP"); the ongoing notification reads "Previewing Abu Dhabi GP" with a Replay label and Stop,
      and alerts it fires carry the Replay label too. It ends by itself 45 s after the results
      card appears; Stop on the row or the notification ends it at once.
    - **Developer options** (Settings > About & troubleshooting, hidden until Version is tapped seven times): the replay at
      10x / 30x / 60x, Stop, why it failed, and the live tracker's raw status. Nothing
      debug-looking is left on the F1 settings page.
  - [x] Settings keys: Origami's `enable_smartspace_f1` kept (the old provider's only key); new
    `f1_follow_drivers`, `f1_follow_teams`, `f1_sessions`, `f1_countdown` (default `1d`, the old
    fixed 24 h lead), `f1_live_card`, `f1_results_hours`, `f1_live_fields`, `f1_alerts`, `f1_tap`
    (default `app`, the old tap)
- [x] **M6 Launcher mode**
  - [x] Smartspacer target (ranked cards) + weather complication, settings section
  - [x] native launcher API v1 (bound service, AIDL, Bundle schema, listener) and docs/LAUNCHER_API.md
  - [x] Origami: an "Enhanced Glance" At a Glance mode that binds the native API (Origami PR #31,
    `1514705`, on `main`)
- [x] **Shared constants from origami-core**: `core/` is the origami-core submodule pinned to
  `v0.1.2` (`1d5930d`; was `v0.1.0` `dc3b866` until 2026-12-30), built as `:core-protocol`. EG's own `IGlanceProvider` / `IGlanceListener` AIDL
  is deleted (byte-identical to core's, same package). `GlanceProviderService`'s ACTION / PERMISSION /
  alias `LauncherApi`, `GlanceApi.ACTION_POST` / `ACTION_REMOVE` alias `GlancePost` (values checked
  byte-identical). `HostKey` and `Packages` were used for `set_host_key` and are no longer referenced
  since its removal; core v0.1.1 deleted `HostKey`. v0.1.2 (`core-v0.1.2`, 2026-12-30): the launcher
  header keys `KEY_TITLE_FORMAT` / `KEY_COUNTDOWN_ENDS_AT` / `KEY_EMPHASIS` alias core's `GlanceBundles`
  (identical values), and `SigningPins.ORIGAMI_CERT_SHA256` is Origami's rotated `origami-release-2`
  (`56:D4:D1:B3:…:B4:97`, lineage fold-ci → origami-release `71:16:…` → origami-release-2). Enhanced
  Glance pins no Origami certificate, so the rotation needs nothing here.
  Bump the pin in a normal PR: `git -C core fetch --tags && git -C core checkout vX.Y.Z && git add core`,
  together with Origami's and Enhanced Feed's bumps. CI checks out with `submodules: true`.
- [x] **Built-in Glance hand-over: done** (December 2026). Origami removed its built-in At a Glance
  and feed (Origami #38, merged `5da017d`; #39, `12c2fbe`, which also deleted Origami's Glance logic,
  parity fixtures and PARITY.md in favour of its `docs/ENHANCED_APPS.md`). The hand-over ran and
  was verified on the test phone. What Enhanced Glance added for it stays (1-row timer countdown keys,
  trusted apps screen, copy-example rows, the football picker, Share debug logs (now in About & troubleshooting),
  the launcher-key relay, since removed). Tidied up afterwards (`eg-tidy`):
  - `import_settings` removed (`SettingsImporter`, `SettingsImportPlan` and their test, the
    `GlancePrefs.importable` list, the debug report's last-import section); LAUNCHER_API.md
    section 12 is a short "removed" note.
  - Origami's retired public `fold-ci` certificate is no longer trusted for `set_host_key`; only
    `origami-release` (v3 lineage) is (`HostKeyPolicy`, `HostKeyPolicyTest`).
  - docs/PARITY.md retired for [CONTRACT.md](CONTRACT.md); the shared golden fixtures became
    Enhanced Glance's own regression cases (`app/src/test/resources/cases/`, run by `GlanceNoticesTest` and `NowPlayingMatchTest` since the 2 Jan 2027 test audit).
  - Weather stays Open-Meteo (decided 2026-12-29). Followed football teams are Enhanced Glance's
    own list (`glance_prefs`), separate from Enhanced Feed's.
- [x] **Launcher host key removed** (2026-12-29, `eg-hostkey-removal`; Origami PR #40, `d2d370f`,
  removed its GLANCE_POST relay and the `set_host_key` handover). Home Assistant's Glance card script
  posts to Enhanced Glance directly with its own key ("Allow apps to post" on), confirmed working.
  Gone: the `__host__` `set_host_key` handler, `HostKeyPolicy`, `GlanceHostTrust` (request dialog,
  approvals, "Launchers allowed to share their key"), the "Use Origami's key" setting, the
  `launcher` source in `GlancePostPolicy`, and the debug report's host-key lines.
  `GlanceHostKeyMigration` clears any stored launcher key, its name and switch, and the trust file
  once (cards store `prefs_version` 2). Posting: own key, trusted packages, `POST_GLANCE`; both
  action names stay. Binding (`READ_GLANCE`) is unchanged.
- [x] **Settings entry point for launchers** (2026-12-30, `eg-settings-entry`): `SettingsActivity`
  answers `ACTION_APPLICATION_PREFERENCES` (category `DEFAULT`), which Origami #42 (`cfcb107`) launches
  package-scoped to open Enhanced Glance's settings. LAUNCHER_API.md section 6, CONTRACT.md.

- [x] **First-run setup, health check, What's new** (2026-12-30, `setup-health-whatsnew`): swipeable
  setup (welcome, permissions with live state, cards, follow-ups, widget / launcher connection) for
  fresh installs, "Run setup again" in About; the status card became a health check with one-tap
  fixes; release notes bundled by CI and shown once after an update. docs/SETTINGS.md.

- [x] **Predictive back with the previous page, accessibility** (2026-12-30, `settings-back-a11y`):
  the previous page is drawn behind the shrinking page and a commit finishes from the shrunk state
  (motion spec shared with Enhanced Feed in docs/SETTINGS.md); headings, 48 dp targets, toggle
  haptics, widget dot descriptions. New launcher icon in Origami's style (folded paper on Origami's
  deep indigo, matching Enhanced Feed's).
- [x] **Launcher icon and label** (30 Dec 2026, `launcher-icon-label`): the icon is now an origami
  owl (cream folded planes, marigold eyes, coral beak) on Origami's deep indigo `#1D2B53`, with a
  matching monochrome layer for themed icons; setup's welcome page shows it via
  `ic_launcher_foreground`. The home-screen label is the short "Glance" (`launcher_label`, set on
  the launcher activity `SettingsActivity` only); the app stays "Enhanced Glance" (`app_name`, the
  application label) in App info, settings, notifications, the widget picker's widget name and the
  README. Pairs with Enhanced Feed's newspaper boat and "Feed" label.
- [x] **Energy card** (30 Dec 2026, `cards-energy`; was Origami's Octopus card, same switch key):
  - `energy/EnergyProvider` is the supplier interface (id, name, tariffs offered, whether it can
    detect the tariff, its account store, what it calls its events, `load()`), registered in
    `EnergySuppliers.all`; adding a supplier is one implementation plus one registry entry, and
    the settings (supplier and tariff pickers, account rows) and cards follow from it. Octopus
    Energy (`OctopusEnergy`) is the first; "None / other supplier" uses grid carbon only.
  - Accounts: `EnergyCredentials`, AES-GCM with a Keystore key, one file and alias per supplier
    (Octopus keeps Origami's `octopus/credentials.bin` and alias, so entered details stay).
  - Tariff (`TariffKind`): detected from the account's agreement, or picked. A picked tariff
    without an account reads public prices: the newest product of that kind from Octopus'
    public product list, in the region of the postcode area (`industry/grid-supply-points`).
  - What the card shows: Agile: today's cheapest window of the chosen length (after 18:00 up to
    tomorrow evening), cheap power now, peak; Tracker: today's and tomorrow's price; Go,
    Intelligent Go, Cosy: the off-peak window from 2 h before it opens and while it lasts;
    Flexible: Saving Sessions only (Saving Sessions show on every Octopus tariff); other
    time-of-use tariffs: Origami's cheap / peak thresholds; optional electricity used today
    (or yesterday; smart meter data is usually a day behind). Intelligent Go's extra smart-charge
    slots are not read.
  - Grid carbon (Great Britain only): the free Carbon Intensity API, regional by postcode outward
    code (typed, or from the location through Android's Geocoder, cached per ~1 km), national
    otherwise; the greenest window today and a warning while the grid is in its "high" / "very
    high" band. "Automatic" shows it when there is no supplier or the tariff has no price cards;
    hidden (and not offered in settings) outside GB.
  - Pure logic in `energy/` (`EnergyRates`, `OctopusParse`, `GridCarbon`, `TariffKind`) with JVM
    tests (`EnergyRatesTest`, `OctopusParseTest`, `GridCarbonTest`).
- [x] **Weather warnings beyond the UK** (30 Dec 2026, `cards-warnings-air`): `GlanceWarnings.Source`
  (Met Office, MeteoAlarm) and `chooseSource`: a chosen Met Office region means the Met Office;
  otherwise the geocoder's country (GB: Met Office; elsewhere MeteoAlarm), else the UK's rough
  outline. `GlanceMeteoAlarm` reads MeteoAlarm's free per-country Atom feeds (38 countries),
  keeps the entries whose area matches the place's district / county / region / town from
  Android's Geocoder (or the area typed in settings; whole-word, accent-insensitive), maps
  yellow / orange / red onto the existing levels and drops green. Still only shown while a warning
  is in force or coming up. Another country's service is one more `Source` and a parser.
  JVM tests: `GlanceWarningsTest` (Met Office feed, source choice), `GlanceMeteoAlarmTest`.
- [x] **Air & sky cards** (30 Dec 2026, `cards-warnings-air`; each off by default): UV index
  (Open-Meteo air quality; shown from 06:00 on days it reaches the chosen index, WHO "high" = 6 by
  default, until it drops below it), Pollen (Open-Meteo's CAMS forecast, Europe only; levels on the
  US National Allergy Bureau scale per plant group; 06:00 to 21:00 on days a pollen reaches the
  chosen level) and Golden hour (Open-Meteo sunset; from 30 min before the last hour before sunset
  until sunset). The weather card itself shows no sunrise / sunset. `GlanceAirSky` (pure, tested
  in `GlanceAirSkyTest`), sources in `AirSkyProviders.kt`.

- [x] **Morning commute** (30 Dec 2026, `cards-commute-battery`; off, no default address):
  `CommuteProvider` gives "Leave by 08:20 for work · 35 min drive to …" on the chosen weekdays to
  reach the work address from settings by the chosen time, timed exactly like leave-by (the
  lookups and OSRM routes are `LeaveByProvider`'s, now `internal` and shared; its buffer applies).
  Not while a calendar leave-by card shows, nor when the phone is already near work; from 90 min
  before the leave time until the arrival time; "dark until 08:05" when leaving before sunrise
  (Open-Meteo sunrise from the air & sky cache). `GlanceCommute` (pure, `GlanceCommuteTest`).
- [x] **Earbuds & watch battery** (30 Dec 2026, `cards-commute-battery`; was the earbuds card,
  same key): `GlanceDevices` (pure, `GlanceDevicesTest`) tracks every connected earbud and watch
  (audio profiles, ACL connections classified by Bluetooth class, and bonded devices already
  connected when the process starts), keeps the "just connected" minute card and adds a
  low-battery nudge (default at or below 20%, score 6) for as long as it lasts. Levels come from
  Android's Bluetooth stack (`BATTERY_LEVEL_CHANGED`, hidden `getBatteryLevel()`), which knows HFP /
  LE Audio / GATT Battery Service devices; many Wear OS watches report only to their companion
  app, so they show no level (no root or companion app is used).
- [x] **No personal defaults**: the old single football team setting no longer defaults to a club;
  with no team chosen the football card shows nothing.

## Ported from Origami (history)

Ported from fold-launcher `16-dev` a8d8a44 (Wallet classifier from `fold/glance-wallet-promo`
3044c1b), branch `glance-parity`. A record of what came from Origami and how the widget adapts it;
not a parity target any more: Origami's built-in At a Glance is removed, and Enhanced Glance decides
Glance behaviour on its own.

### Ported
- [x] Every source, in Origami's order and with its scores: date + weather, battery, torch, now playing
  (phone + house), calendar, phone timers, Google Home speaker timers, flights, Wallet passes, parcels,
  next alarm, earbuds, cards from other apps, F1, football, Octopus Energy (now the Energy card), birthdays, Met Office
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

### Settings
- [x] Settings: every Origami At a Glance setting that applies to a widget (sources, alarm app,
  football teams, house now playing + ignored devices, Google Home sign-in, Home Assistant, Preview
  cards, Octopus, Met Office region, leave-by buffer, date and time, plate, open cards API)
- [x] **Settings redesign** (29 Dec 2026, `eg-settings`; docs/SETTINGS.md): Origami's design
  language (Material 3 Expressive, segmented rows in rounded groups, large collapsing titles, Google
  Sans Flex, icons and current values on every row, bottom-sheet choices, main switches), a home
  with a status card (missing permissions with Allow, Add the widget / how the widgets are drawn)
  and categories (Cards & sources, Appearance, Formula 1, Football, Connections, Cards API,
  Launcher mode, About & troubleshooting), predictive back between pages, edge-to-edge, two panes
  on the unfolded Fold. Removed: the onboarding switch (moot once settings open), "Most important
  first" (always on now), the leave-by travel mode (driving only, unread) and the per-widget id
  list; `SettingsCleanupMigration` drops the two removed keys once. Accounts (Home Assistant, Google
  Home, Octopus) moved to Connections.
- [x] **Settings motion** (30 Dec 2026, `eg-settings-motion`): navigation rebuilt like Enhanced
  Feed's settings so both apps feel the same: own back stack (`SettingsStack`, unit tested) through
  `AnimatedContent`, Material shared axis X with fade-through (300 ms, no overlapping text),
  predictive back that shrinks the open page to 90% with rounded corners toward the swipe edge,
  opaque page surfaces, scroll kept per page; two panes move only the right pane. Replaces the
  Navigation Compose graph (dependency removed), whose transitions ghosted mid-fade and whose
  predictive back floated a 70% see-through page over the list.
- [x] **Settings reorganisation** (30 Dec 2026, `settings-reorg`; docs/SETTINGS.md "Structure"):
  the approved page tree and mockups. Cards & sources (up to ~57 rows on one
  page) became the **Cards** hub with a page per category (Calendar & travel, Weather & sky, Timers
  & alarms, Sport, Now playing, Energy, Phone & devices) and a page per card with options, each
  with Origami's main switch at the top (Leave by, Morning commute, Weather warnings, UV index,
  Pollen, Google Home timers, Next alarm, Formula 1 with Sessions / Live card / Alerts, Football
  with Add a team, Energy with Prices & window, Earbuds & watch battery); cards with options show
  as two-target rows (name opens the page, switch toggles it). Formula 1 and Football left the home
  (Cards › Sport). Appearance › Date & time, Connections › Home Assistant / Google Home / the
  supplier's account, About › Updates and Developer options (no longer collapsed) are pages of
  their own; the Energy account is only in Connections (Energy links to it); Cards API gained the
  "Show cards from other apps" main switch (same setting as the Cards row). Paging is a segmented
  control, Colours, Alarm app and Pollen level radio groups on the page. **Search** on the home
  covers every option (`SettingsSearch.OPTIONS`, a breadcrumb per result, the row highlighted).
  Routes are paths (`cards/sport/f1`), so the tree is the routes; health check fixes and deep links
  (`EXTRA_ROUTE`, any page; the update notification opens About › Updates) open the new places with
  the pages above them to go back through. No pref key changed, no migration; motion code
  unchanged. Tests: `SettingsTreeTest`, `SettingsSearchTest` (every stored setting is indexed),
  `SettingsStackTest`.

### Adapted (a widget can't do it a launcher's way)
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
- [x] **1.0.0** (30 Dec 2026, `release-1.0.0`): versionName `1.0.0-<sha>` (versionCode stays the CI
  run number plus `BUILD_NUMBER_OFFSET`), CHANGELOG.md, an **Update channel** in About › Updates
  (Stable, the default, reads the latest `v*` release; Nightly the rolling `glance-nightly`;
  compared by versionCode, never a downgrade, "ahead of the latest stable release" on a newer
  nightly; docs/SETTINGS.md "Update channel"). The v1.0.0 tag and release carry the signed APK
  built by main's CI for the merge commit (`EnhancedGlance-1.0.0.apk`, the same build as that
  nightly); `.github/workflows/release.yml`
  (a v* tag push, or Run workflow with a tag) waits for main's build of the tagged commit, checks
  the APK's v3 release signer, versionCode and versionName, uploads it to the tag's release
  (creating a draft when there is none) and adds the hidden build line to the notes when missing;
  it needs no secrets and leaves build.yml and `glance-nightly` (still a pre-release) as they were.
- [x] **Stable versionName and identical About / Updates** (30 Dec 2026, `stable-version-about-updates`):
  a stable release's APK is built and signed on its tag by `.github/workflows/release.yml` (the same
  signing steps and secrets as build.yml's main builds, copied so build.yml and `glance-nightly` are
  untouched) with versionName exactly the tag without "v" (`RELEASE_VERSION`, e.g. "1.0.1") and
  versionCode one above every build so far (`BUILD_NUMBER`: build.yml's latest run + offset + 1,
  and above the nightly); nightly, pull request and local builds stay `1.0.0-<sha>`. It checks the
  v3 release signer, versionCode and versionName with apksigner / aapt2, uploads
  `EnhancedGlance-<version>.apk` (replacing an earlier one) and writes the hidden build line.
  `UpdateVersion.installed` reads a plain "1.0.1" versionName as a stable build (build number from
  versionCode), so the updater doesn't loop on it; the app shows "Version 1.0.1" / "Installed: 1.0.1"
  with no build number or commit on a stable build, and the build and commit on a nightly. About and
  About › Updates are laid out the same as Enhanced Feed's (Version, Source code, Updates ▸; the Updates
  page: Update channel, Check for updates, What's new, Latest release / Latest nightly build following
  the channel; Automatic: What's new after updates, daily check, Allow notifications). These app
  changes ship in nightlies and reach Stable with the next tested release: v1.0.0's code reads the
  build number from the sha in versionName, so its APK can't be rebuilt as plain "1.0.0" (it would
  offer itself as an update forever) and keeps `1.0.0-<sha>`.

- [ ] Rolling digits: a `Chronometer` changes its text, it can't animate it.
- [ ] Crest contrast (darkening a crest against the wallpaper): needs the launcher's view and wallpaper colours per pixel.

## 1.1.0 (1 January 2027, tag `v1.1.0`): after 1.0.0

### What's on the TV (`tv-now-playing`, 31 Dec 2026)

- [x] Cards API `kind:media` (`GlanceApi.mediaFrom`, `PostedMedia`, stored with the card): a TV's
  own report (state, app / package, title, artist, input, volume, mute, since, app to open).
  `GlanceApiProvider` leaves media cards out; `NowPlayingProvider.withTvReports` turns the shown
  ones into `NowPlayingDedupe.Source.POSTED` entries (rank 3: on a tie the TV's own report wins)
  and first drops other sources' cards for the same TV (`TvMedia.sameDevice`) that the report rules
  out (`TvMedia.rulesOut`: off drops all, idle drops non-playing, an app drops non-playing other
  apps). Tap: `tap_uri`, else `media_open`, else Google TV, else Google Home.
- [x] `TvMedia.show`: playing / on / buffering with something to name shows; the home screen,
  screensaver and remote service don't; paused shows for the idle time from `media_since_s`, not
  at volume 0 or muted; idle / off / standby / unavailable don't. Known TV packages get names.
  "No state change for N minutes" applies to pauses only: live TV on an input doesn't change state
  for hours while being watched.
- [x] Stale sessions (`IdleSessions`): Cast media first seen already paused counts as paused long
  ago (`castPausedSince`), so it no longer shows for 10 minutes after each reconnect; paused Cast /
  Home Assistant players at volume 0 or muted are dropped (`keepPaused`, Cast RECEIVER_STATUS
  volume, HA `volume_level` / `is_volume_muted` added to the template); phone remote sessions paused
  at volume 0, or playing with no position update for the idle time and speed 0 or volume 0, are
  never tracked (`MediaListener.isLeftBehind`). Not done: a Cast receiver that says PLAYING with a
  frozen position (it only pushes status on changes, so a frozen position can't be told from a film).
- [x] Setting `smartspace_house_idle_minutes` (Now playing › Leave out › Hide paused TVs and speakers
  after, 2–60, default 10) feeds `TvMedia.idleMs`, used by Cast, Home Assistant and posted reports.
- Tests: `TvMediaTest`. Home Assistant example automation in docs/GLANCE_API.md.

Agreed roadmap (30 Dec 2026): 1.0.1 fixes, then 1.1 features. Every item merges to main and ships
on `glance-nightly`; a stable `v*` release is tagged only after Alex has tested it on device.

- [x] **1.0.1 fixes** (`fixes-1.0.1`):
  - Formula 1 page: the follow pickers fetch this season's standings only while Formula 1 is on,
    or when **Load the grid** is tapped; otherwise they show what is cached
    (`F1Settings.followNetwork`, tested). Nothing in the background fetches F1 while it is off
    (the provider and the live alarm were already gated on the switch).
  - Football with no team: a **Pick a team** card ("Tap to choose who Football follows") opens
    Cards › Sport › Football › Add a team (deep link with the pages above it), instead of no card.
  - **Baseline profile**: hand-written `app/src/main/baseline-prof.txt` (widget render path,
    providers, prefs, notification listener, settings start) installed by
    `androidx.profileinstaller` on sideloaded builds. Not generated: the Macrobenchmark generator
    needs an emulator or device CI doesn't have; no workflow change.
  - **Share debug log** (About › Troubleshooting): app version, device and Android version, status,
    settings and this process's logcat in one file through the FileProvider share sheet; settings
    whose names mark secrets, keys, tokens, accounts, addresses, places or countdowns are hidden and
    every log line is scrubbed (emails, bearer tokens, `key=` / `token=` values, long keys,
    coordinates, UK postcodes) by `debug/DebugRedaction` (tested).
  - **Phone timers from any clock app**: beyond Samsung / Google / AOSP Clock, any app named like a
    clock (clock / timer / alarm in its package name) and any app's ongoing alarm, stopwatch or
    timer-like notification with a counting-down chronometer (`TimerSources`, tested); Samsung's and
    Google's parsing unchanged. A stopwatch counting up is never shown as a timer.

- [x] **Countdowns card** (`countdowns`): add / edit / delete named dates (optional yearly repeat
  and emoji) on Cards › Calendar & travel › Countdowns (main switch, list, Add a countdown, Show
  from); "N days to X" from the lead time, today / tomorrow wording, soonest three; off until the
  first countdown is added; in search; first-run setup lists it. BirthdayProvider unchanged.
  See docs/SETTINGS.md "Countdowns".

- [x] **Units & formats** (`units-formats`): Appearance › Units & formats, temperature °C / °F,
  distance km / mi, 12 / 24-hour, each Follow phone by default; applied to the weather fetch, every
  card's times and the header clock (`units/GlanceUnits`, logic in `UnitChoices`, tested). No card
  shows a distance yet (the formatter is ready). See docs/SETTINGS.md "Units & formats".

- [x] **Backup & restore** (`backup-restore`): About & troubleshooting › Backup & restore, export
  to JSON via SAF, import with preview + confirm, versioned schema (1), secrets never included,
  unknown / mistyped keys skipped (`backup/GlanceBackup`, tested; `GlancePrefs.ALL` coverage test).
  See docs/SETTINGS.md "Backup & restore".
- [x] **Backup: keys and sign-ins** (`backup-secrets`): optional "Include keys and sign-ins" on
  export (off by default) with a password entered twice; energy key, Home Assistant token, Google
  Home sign-in and Cards API key sealed with AES-256-GCM, key from PBKDF2-HMAC-SHA256 (600k
  iterations), random salt + nonce in the file; import asks for the password, wrong password or
  tampering is a clear error and "Settings only" still restores; schema 2, schema 1 still imports
  (`backup/SecretBox`, `backup/BackupSecrets`, tested).

- [x] **Travel mode** (`travel-mode`): card only while abroad (network country, else time-zone
  offset, vs a home detected on first use and editable), time at home as an offset, home → local
  exchange rate (Frankfurter / ECB, free, cached daily), local weather from the weather card's
  source; on by default; settings page with home and per-part switches; in search
  (`travel/TravelMode`, tested). See docs/SETTINGS.md "Travel mode".
- [x] **Tasks & reminders** (`tasks-reminders`): card with tasks due today and overdue from
  Tasks.org and OpenTasks (OpenTasks content provider contract, read permission asked per app from
  the settings page); off by default; overdue toggle; Google Tasks unsupported (no on-device
  provider; Tasks.org syncs it) (`tasks/GlanceTasks`, tested). See docs/SETTINGS.md "Tasks & reminders".
- [x] **Translations** (`translations`): machine-made de, fr, es, it, pt-BR, nl, pl for every
  string (placeholders checked, brand names untranslatable), `locales_config.xml` for Android 13+
  per-app language, Appearance › Language row opening that screen, README note asking for
  corrections. See docs/SETTINGS.md "Language".

- [x] **Wide layouts** (`eg-wide-layouts`): Appearance › Wide screens, three layouts from 600 dp
  wide (Wide card, Card + tiles (default), Dashboard from 250 dp tall; maxResizeHeight 400 dp),
  tiles of the next or pinned cards, soft tile plates while the plate is off; responsive
  breakpoints only when a reported size is wide (`widget/wide/GlanceWide`, tested); text detail
  panels for every card type (`SmartspaceTarget.wide`, drawn by `GlanceWideViews`; data such as
  the hourly forecast, the rest of today's agenda, every timer, the F1 standings and the price
  series comes from what the sources already fetch). See "Rendering: wide layouts" and
  docs/SETTINGS.md "Wide screens".
- [x] **Wide chart panels** (`eg-wide-charts`): energy prices and grid carbon as coloured bars with
  now and the cheapest / greenest window, rain as bars, the UV scale, golden hour's timeline (all
  framework views) and the battery's ring (one small cached bitmap) (`widget/wide/GlanceWideCharts`,
  `GlanceWideChartModel`, tested). See "Rendering: wide layouts".
- [x] **Origami's wide At a Glance** (`glance-wide-host`, glance-wide v1 / launcher API 2,
  origami-core v0.3.0): `setHostSpace` (code 9) stored per caller, layouts per surface from the
  widget's Wide screens settings (`launcher/GlanceWideWire`, pure, tested against origami-core's
  shared fixtures), the `wide` payload in `getTargets` (`GlanceWideBundles`), "hosted by Origami"
  from Origami's `getHost` (`OrigamiGlanceHost`, `GlanceHostRule`) hiding the widget-only settings.
  See docs/LAUNCHER_API.md section 13. Origami draws; nothing changes for the widget itself.
- [x] **Wide panels without repeats** (`eg-wide-dedupe`): `GlanceWide.dedupe(detail, shown)` drops
  every panel caption, row, figure, chip and note line whose normalised text (accents, case and
  punctuation ignored, whole words) is inside what the card itself shows (`GlanceRenderer.shownTexts`:
  header title and subtitle, bold headline and support); a figure under 3 characters goes only with
  its label; hours, steps and chart bars are kept; nothing new left = no panel. Applied in the
  widget's wide card (`GlanceRenderer.wideCard`) and Origami's payload (`GlanceWideWire.targetWide`,
  `Card.shown`), JVM-tested (`GlanceWideDedupeTest`, `GlanceWideWireTest`). Weather warnings' panel:
  from (dropped when the title has it) / until, the local areas (`GlanceWarnings.areasOf`, Met Office
  description; MeteoAlarm `cap:areaDesc`) as caption, the issuer as a chip. No contract change
  (glance-wide v1 has no hide-support flag; not needed).
- [x] **Glance settings across both apps** (`glance-settings-v1`, glance-settings v1, Origami PR #68):
  `GlanceSettingsProvider` (`<applicationId>.glancesettings`, Origami-only by signature) publishes
  Wide layout / Tiles show / Pinned cards / Cards / Date & time as a typed schema and takes
  setSetting; `GlanceSettingsSync` keeps the revision and sends `GLANCE_SETTINGS_CHANGED`;
  `OPEN_GLANCE_SETTINGS` deep link; hosted Appearance shows Origami's size and look read-only with
  Change in Origami, fit marks and Make Glance bigger (`REQUEST_GLANCE_SIZE`, always confirmed by
  Origami) (`launcher/GlanceSettingsRules`, pure, tested against origami-core's fixtures). Older
  Origami: glance-wide v1 behaviour. See docs/LAUNCHER_API.md section 14.
- [x] **glance-settings robustness and double frost** (`glance-settings-fast`, Origami's follow-up
  of 31 Dec 2026, Origami build 328 / PR #69): every `GlanceSettingsProvider.call` answers in well
  under 1 s (Origami waits at most 2.5 s). `GlanceSettingsStore` (pure, `GlanceSettingsStoreTest`
  with a fake worker and a 1 s timing guard) answers from memory (kept current by
  `GlanceSettingsSync`'s DataStore collector; a first read before that is bounded to 600 ms),
  setSetting updates memory and the revision (SharedPreferences `apply()`, no `commit()`), and
  posts the DataStore write and `GlanceWidgetProvider.requestRefresh` (debounced 500 ms) to one
  background thread. Double frost: `GlanceHostRule.backing` (`HOST_PLATE` / `NONE` while hosted,
  `WIDGET` otherwise); the hosted payload never carries a backing of this app's
  (`GlanceHostedBackingTest` walks the real wide payload and the card Bundle keys); Origami draws
  its plate as a tint and the small cards' glass. Debug report: `GlanceSettingsLog` (tag
  `GlanceSettings`): provider calls (method, caller uid / package, ms, result, revision),
  refusals with the reason (`not_origami_package` / `origami_signing_pin_mismatch`), deferred work,
  change broadcasts, hosted / plate changes; last 80 lines, kept in a private file across process
  restarts, in a "Glance settings (Origami)" section. No contract change.
- [x] **origami-core v0.4.0** (`core` submodule pinned to tag v0.4.0, de3c8cc): the copied
  glance-settings v1 constants (`launcher/GlanceSettingsContract`) and fixtures
  (`app/src/test/resources/glance-settings-v1/`) are gone; the app uses core's `GlanceSettings` and
  `GlanceSettingsRulesTest` reads `core/fixtures/glance-settings-v1`. No behaviour change.
- [x] **Origami settings stage E: Size and position** (`eg-origami-size-page`, Origami PR #74):
  Make Glance bigger now opens Origami's Size and position page (`RESULT_CANCELED` +
  `origami_opened_size_page`): treated as pending, not declined; the button reads **Finish in
  Origami** and the layout is selected once Origami's new size (GLANCE_HOST_CHANGED) fits it
  (`launcher/GlanceSizeRequest`, pure, `GlanceSizeRequestTest`). All OPEN_GLANCE_SETTINGS sections open
  that page; the link row is "Size and position · Set in Origami · Open" (replaces "Change in
  Origami"). Origami's wide switch is gone (`glance_wide_inner` follows Width), so the wide-off hint
  says "Set Width to Full width in Origami" in all 8 languages (7 machine-translated). No
  origami-core change. See docs/LAUNCHER_API.md section 14. Untested on device.

- [x] **Subtitles fitted whole** (`subtitle-fit`): no mid-word "…" on a card's second line. Parts
  with priorities and short forms (`GlanceSubtitle`), fitted to the widget's real width per layout
  (`GlanceTextRoom`), sent to launchers as `subtitleParts` / `supportParts` with a pre-fitted
  `subtitle`; compact times; commute "1 h 6 min to work · dark till 8:05" with the address in the
  panel; warning region dropped first (and shown as a panel chip); calendar, leave-by, flight, alarm,
  energy, parcels, tasks and travel converted. See "Rendering: subtitles fitted whole". Origami's
  side (fitting the parts itself) is a separate change in Origami.

### Timer countdown in step with Samsung (`timer-countdown-sync`, 31 Dec 2026)

- [x] Bug (nightly 217, hosted in Origami): the Samsung Clock timer card showed 12:39 rolling in from
  12:40 while Samsung's heads-up and Now Bar showed 12:38. Root cause: `GlanceTimers.formatRemaining`
  rounded the time left **up** (so it never read 0:00 while running), while a Chronometer counting
  down, and so Samsung's chip, rounds **down**: one second more at every moment. Origami's
  `GlanceBold.formatRemaining` / `GlanceCountdown.formatRemaining` are copies of it, and its rolling
  digits only start rolling at the tick (240 ms), so the old digit is still half visible just after
  each change: together 1 to 1.25 s behind. The end time itself was right (Samsung's
  `android.ongoingActivityChronometerBase` + wall clock minus elapsed realtime, read at parse time).
- [x] Fix (Enhanced Glance): `formatRemaining` rounds down (`shownSeconds`), matching the widget's own
  Chronometers (title, bold headline, wide rows), which were already right. Every chronometer-base
  conversion (inflated views, parcel scan, live extras, MetricStyle `zeroElapsedRealtime`, widget
  Chronometer bases) now reads both clocks together at the conversion (`GlanceTimers.Clocks`,
  `endFromChronometerBase`, `chronometerBaseFor`): the inflate and parcel-scan paths used a wall time
  read before inflating views with an elapsed time read after, putting the end early by the inflate
  time. `GlanceTimersTest` checks the text against a Chronometer's own formula every 50 ms.
- [ ] Origami (separate change, not here): round down in `GlanceBold.formatRemaining` and
  `GlanceCountdown.formatRemaining` (`remainingMs.coerceAtLeast(0) / 1000`), update its parity tests
  that expect 0:01 for 1 ms, and land the roll on the second rather than after it (see the report /
  docs/LAUNCHER_API.md "Ticking a 1-row title").

### Weather on the move (`weather-on-the-move`, 31 Dec 2026)

- [x] Bug (nightly 209, driving on mobile data, hosted in Origami): the date card showed the date
  only. Root cause: `WeatherProvider` keyed the forecast to the phone's ~1 km cell (`GlanceWeather.url`
  rounds to 0.01°) and `GlanceNet` caches per URL; redraws use `network = false`, so every new cell
  threw `OfflineException` (not logged) and the card got `subtitle = null`. The next periodic refresh
  only fixed the cell it ran in. The hosted payload and renderers were fine (they hide an empty temp).
- [x] Fix: `GlanceWeatherPlan` (pure, `GlanceWeatherPlanTest`): the last good reading is kept with its
  place (`weather_last_good.json`, private); the query stays on that place within `MOVE_KM` (3 km);
  `choose` shows this place's reading, else the last good one up to `KEEP_MS` (3 h), else date only;
  `nextFetch` asks for a fetch at once after moving or with nothing to show, never before a failed
  fetch's `GlanceBackoff`. `GlanceLocation.fix` asks for a current location (fused, else network;
  6 s) in network refreshes when the last known is over 10 min old.
- [x] Debug report: `GlanceWeatherLog` ring (60 lines, repeats collapse by key, kept in
  `weather_log.txt`, tag GlanceWeather) under "== Weather and location ==": location source, fix age,
  distance moved (rounded km), fetched / cached / failed, what the card showed, next fetch. No
  coordinates, places or URLs. Untested on device.
- [x] **Updates sheet** (`updates-sheet`, ported from Origami @ 619582e1: ChangesDialog.kt,
  GithubService.kt `compareCommits`, NightlyBuildsRepository `getCommitsSinceCurrentVersion`):
  About › Updates › Download and install opens `SettingsUpdatesSheet.kt`'s `UpdatesSheet` before downloading.
  `update/UpdateChanges.kt` (pure, `UpdateChangesTest`): range = installed sha (versionName) ...
  offered sha (asset `EnhancedGlance-main-<n>-<sha>.apk`); Stable: `v<installed>`...`v<offered>` (an installed
  nightly: its sha...tag); none for a local build. GitHub compare API unauthenticated, newest first,
  merge commits kept, at most 30 (Origami's cap) plus "N earlier changes on GitHub". Card: title,
  "by author • sha7 • age" (Origami's 8m/3h/2d units), first body line. `AppUpdater.changesFor`
  caches the latest range in memory and `cache/update_changes/<range>.json` (a range between two
  commits never changes), remembers a 403/429 until `x-ratelimit-reset` / `retry-after`, and falls
  back to the release notes (`UpdateChanges.releaseNotes`, the nightly's bullets without the build
  line and marker) with the reason: rate limit, offline, unknown commit, local build. Only fetched
  when the sheet opens (the daily check makes no compare call). Download, SHA-256 and signing checks
  unchanged. Strings `strings_update_changes.xml` (7 locales machine-translated).

## After 1.1.0 (nightly only until tested and tagged)

### One sheet after an update (`after-update-sheet`, 1 Jan 2027)

Reported in Enhanced Feed (a nightly update showed the old release notes sheet before the Updates
sheet); Enhanced Glance checked: it had half of it. After a nightly update it opened the old
`WhatsNewSheet` (the bundled notes) and never the Origami-style commit list, which only opened from
About › Updates › Download and install.

- [x] `FirstRun.afterUpdate` (pure, `FirstRunTest`) returns NONE, UPDATES or RELEASE_NOTES, never
  both: a nightly / main / PR build (sha in versionName, build > 0) gets UPDATES; a stable release
  gets RELEASE_NOTES only when `FirstRun.notesKey` of its bundled notes differs from
  `last_seen_notes`; a fresh install NONE, a pre-sheet install once, a local build never, the switch
  off NONE. "Updated" = stored versionName differs and versionCode not lower (code only when no
  versionName was stored).
- [x] `FirstRunPrefs.markSeen` stores `last_seen_build`, `last_seen_version` (new) and, on a stable
  release, `last_seen_notes` (new) at the launch that decides, so neither sheet reappears;
  `SettingsActivity` keeps the chosen sheet and the previous build across recreation.
- [x] `UpdatedSheet` (`SettingsUpdatesSheet.kt`) shares `ChangesSheet` with `UpdatesSheet`: header
  "Build #221 → #222" (`UpdateChanges.header(lastSeen, installed)`, "Installed: …" when the previous
  build is unknown), commits via `AppUpdater.changesSinceLastSeen` (`changesBetween`, same cache,
  rate-limit memory and fallbacks), bundled notes as the fallback, `Why.NO_PREVIOUS` with its own
  line (`update_changes_no_previous`, 7 locales machine-translated) when the stored build has no
  versionName (the first update after this change). Done closes it.
- [x] Nightly versionName from `appVersion` in gradle.properties (1.1.0): `<appVersion>-<sha>`, as
  in Enhanced Feed; `UpdateVersion.installed` reads only the sha after the last '-'
  (`UpdateVersionTest.nightlyNamedFromAppVersion_updaterReadsOnlyTheSha`). Bump `appVersion` when
  a stable release is tagged. The comments in release.yml still say "1.0.0-<sha>" (workflows left
  untouched).
- [x] R8 / ML Kit `ComponentRegistrar` keep rules: not needed, Enhanced Glance has no ML Kit or Firebase.
- [x] CHANGELOG: the Unreleased section that shipped in v1.1.0 is now "1.1.0 (1 January 2027)".

### Developer options hidden until unlocked (`developer-options-hidden`, 1 Jan 2027)

Matches Enhanced Feed (EF #45 hidden Developer options page, #46 toast that keeps up).

- [x] About & troubleshooting › Troubleshooting › **Developer options** is listed only after
  **Version** is tapped seven times, each within 1.5 s (`VersionTaps`, pure, `VersionTapsTest`; a
  slower tap starts the count again). Stored in its own `developer_options` SharedPreferences on
  the phone (off by default, not in backups), read through `DeveloperOptions.shown` (a StateFlow).
- [x] Messages: one Toast reference, cancelled before each new one, so the count never lags fast
  taps; "You are N taps away from developer options" for the last three, then "Developer options
  enabled" once; later taps say "already enabled" once, and taps while a message is still on
  screen are ignored (`VersionTaps.sayAlready`).
- [x] Developer options page gains **Show developer options** (on); turning it off hides the page
  again, turns the motion log off and goes back to About & troubleshooting.
- [x] Hidden: search lists none of the page's rows (`SettingsSearch.searchable`, tested in
  `SettingsSearchTest`; the switch itself is indexed as `developer_options`), and a deep link to
  `about/developer` opens the home instead.
- [x] Existing installs start hidden too (the page was always listed before). Checked: nothing
  there is needed in normal use. It holds only the motion log (settings animation debugging) and
  the F1 developer replay speeds and live status; **Preview a race** stays on the F1 settings page
  and the debug report stays in Troubleshooting. A motion log left on while the page is hidden is
  switched off when the settings open, so its overlay can't be stranded.
- [x] New strings in all 8 languages (the 7 translations machine-translated).

### Shared design doc (`docs/design-pointer`, 2 Jan 2027)

Origami merged one design document for all three apps (origami-core PR #13, `DESIGN.md`). Enhanced
Glance points to it from `docs/DESIGN.md` and fixes its drift items (section 7) only where the
document gives a canonical answer.

- [x] `docs/DESIGN.md` pointer (link + "read before any UI work"); README and this plan link it.
- [x] D5 buttons (4.4): a button inside a row is tonal, so **Make Glance bigger** and **Finish in
  Origami** (Set in Origami layout rows, `SettingsGlanceHosted`) are `FilledTonalButton`s, not
  outlined. A confirm pair is `TextButton` Cancel + filled button, so the Updates sheet's Cancel and
  the multi-choice sheet's Cancel (`MultiChoicePreference`) are
  `TextButton`s, not outlined.
- [x] D2 ticks: kept. The selected segment keeps its check (Alex, 2 Jan 2027); `SegmentedPreference`
  unchanged.
- [x] D1 segmented style: Origami's look everywhere (Alex, 2 Jan 2027). `SegmentedPreference` is
  now the Material 3 expressive connected `ToggleButton` row copied from Origami's
  `OrigamiSegmentedRow`: selected `primary` / `onPrimary` with the 18 dp check (D2), unselected
  `surfaceContainerHighest`, 40 dp, full width, connected leading / middle / trailing shapes
  (`segmentPosition`, tested). Accessibility kept: selectable group, each segment a radio button
  with its label and selected state, 48 dp touch target. Covers Paging, Wide › Tiles show and
  Update channel (the only segmented uses).
- [ ] D9 settings motion: nothing to change in EG (it already uses the frame-tested
  `SettingsFrames`); the follow-up is on Origami's side (port `SettingsFrames` if its text overlaps).
- [ ] D10 font: the document says leave for now (EG keeps the system font); undecided whether EG
  should follow Origami Sans when using the launcher's colours.
- [x] D13 greyed instead of hidden (2 Jan 2027). Every greyed row that depended on a setting on its
  own page is now hidden with `ShownWhen` (`AnimatedVisibility`, expand + fade, value kept) and left
  out of search (`SettingsSearch.applies`, tested): Now playing › Find them with and Devices to
  ignore (Include other devices), Date & time › Calendar (Date), Weather warnings › Met Office
  region (not MeteoAlarm) and MeteoAlarm country / area (not Met Office), Energy › Prices & window ›
  Price levels (a supplier; the supplier is chosen one page up, on Energy, whose Supplier row
  already says "Grid carbon only" for None), Earbuds & watch battery › Low battery level (nudge).
  The rows that were already hidden with a plain `if` (Plate opacity, Rotate automatically and its
  interval, Wide › Tiles show / Pinned cards) now animate and are left out of search too; Tile
  plates and Energy's tariff / account / usage rows stay plain `if`s (their content needs the value
  that hides them) but are left out of search. Outside blockers stay visible and explain themselves
  with a tap to fix (DESIGN.md's allowed cases; Alex's rule): Nearby devices and the F1 permission
  rows already did; Home Assistant not set up now opens Connections › Home Assistant. Still disabled
  on purpose (allowed): Updates' busy rows, Backup while busy, Save buttons not valid yet, the
  football team limit, and Date & time's last-one-on guard.
- [x] Segmented labels never truncate (Alex, 2 Jan 2027): shorter labels in every language, and
  `SegmentedPreference` measures its labels (`segmentsFit`, tested) and falls back to a list-choice
  row when any would ellipsise at the current width and font size.
- [ ] Countdown dialog's date field is a full-width `OutlinedButton` acting as a field, not a
  confirm or row button; the document doesn't cover it, left as is.

### Tests: edit before you add (`tests/edit-before-you-add`, 2 Jan 2027)

Origami added shared testing rules for all three apps (origami-core `TESTING.md`). Enhanced Glance
points to them (README, this plan, `app/src/test/README.md`) and was audited against them
([TESTS_AUDIT.md](TESTS_AUDIT.md)).

- [x] 636 tests in 87 files → 613 in 85, no rule left unasserted: the JSON regression cases are
  `GlanceNoticesTest` / `NowPlayingMatchTest` (hand-written copies removed, `RegressionCasesTest`
  gone), `TimerSources` / `TimerViewsScan` tests back in their own files with one `endsAt` table,
  single asserts moved to their class's file, `BackupCoverageTest` folded into `GlanceBackupTest`,
  `GlanceFootballParseTest` renamed `GlanceFootballTest`.
- [ ] Migration tests (`SettingsCleanupMigrationTest`, `GlanceHostKeyMigrationTest`, F1 top-3
  migration) go in the PR that removes their migration.

### Appearance while Origami hosts: one row (`settings/appearance-origami-row`, 2 Jan 2027)

Alex found Appearance unclear with Origami hosting: five read-only "Set in Origami" rows that looked
like settings, tonal screen tags that looked like buttons, "Set in Origami" three times, the wide
layout twice, and the settings home saying "no plate" under Origami's plate. Now it matches
Origami 1.0.0's one **Size and position** page (origami-core DESIGN.md 2, 4.1, 4.7):

- [x] One row, **Size and position**, grey line "Set in Origami · 2 rows · full width on the inner
  screen · plate" (`SettingsStatus.hostLook`), opening Origami's Size and position page. No screen
  tags (`ScreenTag` gone), no explanatory paragraph, no read-only rows.
- [x] Wide layout once, under Wide screens: while Origami's wide layouts are off (Width isn't Full
  width) one row "Needs Full width in Origami" that opens that page (off-screen blocker, 4.7);
  otherwise the radio rows, no "Inner screen only" tag, fit marks grey (not `tertiary`).
- [x] Settings home line (`SettingsStatus.appearanceLine`): root cause of "no plate" was
  `appearanceSummary` reading this app's widget Plate (`bold_plate`, off by default) even while
  Origami draws the Glance, where only Origami's plate applies (`GlanceHostRule.Backing`). Hosted
  it now says colours · Origami's rows · Origami's plate, and no paging (Origami's pager); an older
  Origami (no hostSettings) says only the colours. Not hosted: unchanged.
- [x] Standalone (not hosted) Appearance unchanged. 18 unused strings removed in all 8 languages;
  "frosted plate" and "full width on the inner screen" added (7 machine-translated); wrong "plate"
  translations (number plate, dish) fixed. No origami-core or contract change. Untested on device.

### Layout page and Look and units (`settings/layout-page`, 2 Jan 2027)

The settings map of the three apps (v1 mocks `eg-home`, `eg-layout`; v2 rejected as too extreme):
Origami owns where, how big and what sits behind the Glance; Enhanced Glance owns what it shows and
how it's laid out, and shows Origami's part only as one link row.

- [x] New **Layout** page (`SettingsRoutes.LAYOUT`, `LayoutPage`): Size and backdrop ↗ at the top
  while hosted; **Wide layout** group (heading with grey "Inner screen" while hosted, no pill;
  `PreferenceGroup(headingHint)`) of radio rows Wide card / Card + tiles / Dashboard (standalone
  too, in place of the sheet), Tiles show (In order / Pinned) and Pinned cards; **Header** › Date &
  time (route now `layout/date_time`).
- [x] Home: Cards, Layout ("Card + tiles · In order", `SettingsStatus.layoutLine`), **Size and
  backdrop ↗** ("Height, width, background · Origami", only while Origami hosts and speaks
  glance-settings v1; opens Origami's Size and position page, whose Background covers the backdrop
  since Origami 1.0.0), then Look and units, Connections, Cards API, Launcher mode; About.
- [x] **Appearance → Look and units** (route id `appearance` kept): Colours, Formats (Units &
  formats, Language), and the widget-only groups (shown standalone; grouped as "Enhanced Glance
  widget" while hosted with a widget placed; hidden otherwise). Line "System colours · °C ·
  24-hour" (`SettingsStatus.lookLine`: the widget's paging and plate only when not hosted).
- [x] Standalone keeps the widget's own size and backdrop (Height, Plate, opacity) on Look and
  units; Tile plates moved under Plate (hidden while the plate is on, same page; it draws only with
  tiles, on the Layout page).
- [x] Fit line grey "Needs N rows on the inner screen"; button **Make bigger** (kept tonal: a button
  inside a row is `FilledTonalButton`, origami-core DESIGN.md 4.4; the mock drew a text button).
- [x] `OPEN_GLANCE_SETTINGS` section `layout` (Origami's "Content and layout") → Layout page;
  `header` → Layout › Date & time (`GlanceSettingsRules.routeFor`). No contract change.
- [x] Health card with no widget while hosted: "Shown by Origami · Cards show in Origami's At a
  Glance".
- [x] Search: wide rows and Date & time under Layout; `size_backdrop` (hosted + v1 only);
  `wide_plate` under Look and units, shown while the plate is off.
- [x] Strings: 6 new and 3 changed in all 8 languages (7 machine-translated); 5 unused removed
  (`glance_settings_full_width_inner`, `glance_settings_size_and_position`, `glance_host_hosted_note`,
  `settings_group_wide`, plurals `glance_settings_rows`). `SettingsStatus.hostLook` removed.
- [ ] On device: check the Layout heading hint and the home link row on the Fold (untested).

## CI: what builds (`ci/skip-non-app-builds`, 2 Jan 2027)
`.github/workflows/build.yml` runs on every pull request and push to main (no `paths-ignore`, so
every pull request gets a green check), but a change that can't reach the app builds nothing. Its
first step, **What changed**, lists the changed files and picks a mode (shown in the run summary):

| Mode | When | Runs | Skips |
|---|---|---|---|
| full | any path not on the two allow-lists below: `src/main` of any module (even its `*.md`, which ship), the `core` submodule, `*.gradle*`, `gradle/`, `gradle.properties`, settings, `signing/`, proguard rules, the workflows, `tools/`, `licenses/`, anything new | unit tests, lint, signed APK, artifacts; on main the `glance-nightly` release | nothing |
| tests | only `*/src/test/**` and `*/src/androidTest/**`, maybe with docs | unit tests and their reports | lint (the app is unchanged), APK, signing, artifacts, nightly |
| docs | only `docs/**`, `*.md` outside `src/main`, `LICENSE`, `NOTICE`, `.github/ISSUE_TEMPLATE/**` | the check itself (seconds) | everything else |

- The non-build paths are an allow-list: a path not matched by it counts as app-affecting and builds in full. Widen the list in build.yml (What changed) and here together.
- A pull request compares its merge result with the base branch. A push to main compares with the
  commit the current `glance-nightly` APK was built from (the sha in its asset name), not with the
  previous push: a docs push that cancels a running app build (the workflow's concurrency group)
  still builds and publishes that app change, and a failed app build is retried by the next push.
  When that commit isn't found or isn't an ancestor, and for a manual run, it builds in full.
- A skipped run publishes nothing, so `glance-nightly`, its notes and the in-app updater (which reads that
  release) stay exactly as they were. Build numbers are still the run number + 100: a skipped run
  uses up its number, so nightly numbers can jump but only ever go up. The next full build's notes
  still list every pull request merged since the previous nightly, docs ones included.
- `release.yml` is unaffected: it builds and signs the stable APK on the tagged commit itself (it
  doesn't reuse a nightly APK), with a build number above build.yml's latest run and `glance-nightly`, so a
  tag on a commit that never got a nightly works the same.

## Install / sideload
1. On the phone, open the repo's **Releases → v1.0.0** (or the latest release) and download
   `EnhancedGlance-1.0.0.apk`; for every build as it lands, use **glance-nightly** instead (or point
   Obtainium at the repo; it's public, no token needed).
2. Install it (allow installs from the browser/Obtainium once).
3. Long-press the home screen → Widgets → Enhanced Glance, or open the app and tap "Add to home screen".
4. Later builds: Settings › About › Updates (in-app updater: an Update channel, Stable by default
   (the latest non-pre-release `v*` release, compared by the versionCode in its notes' build line,
   never a downgrade) or Nightly (GitHub's public releases API for `glance-nightly`); Nightly compares the run number in versionCode and the sha in versionName with the asset name
   `EnhancedGlance-main-<run>-<sha>.apk`, downloads, verifies the SHA-256 digest and the signing
   certificate (`hasSigningCertificate`, or the pinned release cert), installs with a PackageInstaller
   session; daily JobScheduler check with a notification, switchable). Allow "Install unknown apps"
   for Enhanced Glance once. Code: `update/` (`UpdateVersion` is JVM-tested).

Every build is signed by CI (keys decoded from Actions secrets, none in git; `signing/README.md`: APK Signature Scheme v3 only, by the private `glance-release-2` key, certificate SHA-256 `1D:3E:E5:87:84:24:F6:C7:D0:FD:72:92:B7:DA:20:A0:54:E0:F9:4E:9B:7E:28:EF:9C:71:80:5F:CE:38:DA:40`, with a rotation lineage from the retired `ci` and `glance-release` keys), so updates install over each other.
Each PR also attaches its APK to the workflow run.

### Readable Updates sheet (`readable-updates`, 1 Jan 2027)

The Updates sheet listed raw commits (on Stable 1.1.0 → 1.1.1: "Merge pull request #54 from
dawnofwar911/release-1.1.1", "Release 1.1.1", "Merge pull request #53 …" and each branch commit
again). App-side only, no workflow change; Enhanced Feed gets the same change with the same rules.

- [x] Stable (a stable release offered, or installed in the after-update sheet): the GitHub release
  notes of each stable release between the two builds, newest first (`update/UpdateReleaseNotes.kt`,
  pure, `UpdateReleaseNotesTest`). One unauthenticated `releases?per_page=20` call, cached in memory
  and `cache/update_releases/releases.json`. `between`: no newer than the target; newer than the
  installed build's stable version (a stable version, or the prefix of a nightly's
  `<appVersion>-<sha>` name); for a nightly with a build number also built after it (the marker's
  build), so an old "1.0.0-<sha>" nightly doesn't pull in releases it already had; just the target
  when nothing else is left. `clean` drops the leading "Enhanced Glance X." line and the
  `<!-- build: … -->` comment; `parse` gives headings, bullets (wrapped lines joined, nested at 2+
  spaces, numbered lists too) and paragraphs; `inline` gives **bold** / `code` runs and link text.
  CI's "Build N from sha" line, "No notes" bullets and headings left empty are dropped too.
  `ReleaseCard`: "Version 1.1.1" (`update_changes_release`), blocks (bold drawn; code and links as
  plain text, as in Enhanced Feed); a tap opens the release.
- [x] Nightly: `UpdateChanges.parseCompare` keeps only main's first-parent line from the newest
  commit (branch commits of merged pull requests are hidden), one card per "Merge pull request #N
  from …" merge titled with the message's line after the blank line (the pull request's title;
  the branch name when missing), subtitle "#N • sha7 • age" (`update_changes_pr_info`), tap opens
  the pull request (`cardUrl`). Version bumps ("Release x.y.z", `isReleaseBump`, as a pull request
  or a commit) are dropped; a range of only a bump is `versionOnly` and the sheet says "Nothing to
  list: this build only changes the version number." (`update_changes_version_only`). A commit straight on main shows its first line, "by author •
  sha7 • age" and its first body line (a squash-merged "Title (#12)" gets its number). `total` counts
  cards. Old on-disk compare caches still parse (raw JSON is cached).
- [x] After an update: a stable release with new notes (`AfterUpdate.RELEASE_NOTES`) now opens the
  same `UpdatedSheet` in release-notes mode (`AppUpdater.changesSinceLastSeen(from, fromVersion, …)`)
  instead of the bundled-notes `WhatsNewSheet`; About › Updates › What's new is unchanged.
- [x] Fallback kept: rate limit, offline, unknown range → the release notes with the reason line.
  `UpdateChanges.releaseNotes` now joins wrapped bullets and drops the title line; the note cards
  and What's new draw bold (`markdown`).
- [x] Strings `update_changes_pr_info`, `update_changes_release`, `update_changes_version_only` in
  all 8 languages (7 machine-translated, the same wording as Enhanced Feed's).

### Developer options tidy (`readable-updates`, 1 Jan 2027)

- [x] Audit of About & troubleshooting: Troubleshooting already held only **Share debug log** (user
  facing) and the hidden Developer options row; Help keeps Backup & restore and Run setup again. The
  developer-only tools (motion log, F1 replay speeds, F1 live status) were already on the Developer
  options page; nothing else in the settings is developer-only (Cards API's test card and examples
  are for users wiring up their own cards; **Preview a race** stays on the F1 page).
- [x] **Show developer options** moved to the top of the page (its own group, before Motion and
  Formula 1); turning it off still hides the page, turns the motion log off and goes back. It now
  also resets the unlock: About's `VersionTaps` is keyed on the shown state (a fresh count of seven)
  and `DeveloperOptions.set(false)` cancels any tap message.
- [x] Search lists the switch first among the page's rows (still only while shown); summary
  "Testing tools: motion log, F1 replays, live status" in all 8 languages.

### Stop a finished timer from the card (`timer-actions`, 1 Jan 2027)

A phone timer that has finished (ringing) in Samsung Clock, Google Clock, AOSP DeskClock or another
clock app can be stopped from the Glance timer card; a running or paused one gets Pause / Resume /
Cancel where its clock app offers them. The card fires the clock app's **own** notification action
PendingIntent (Notification.actions, from the notification listener), as a tap in the shade would.

- [x] What the clock apps offer (`smartspace/glance/TimerActions.kt` header): AOSP DeskClock
  (`TimerNotificationBuilder`, read from source) running Pause + "+1:00", paused Resume + Reset,
  ringing (full-screen heads-up) Stop + "+1:00", several ringing "Stop all", missed Reset; service
  PendingIntents, no semantic actions. Google Clock: same code base (inferred, unverified on a
  device). Samsung Clock: running Pause + Cancel, paused Resume + Cancel, ringing Dismiss (Restart on
  some builds), per Samsung's support pages; rings for 5 minutes (Samsung community moderator).
- [x] `TimerActions` (pure, `TimerActionsTest`): `classify` by `Notification.Action.getSemanticAction()`
  only when the title says nothing (MUTE → stop, DELETE → cancel; few apps set one) and otherwise by
  title in the 8 app languages plus common others, lower-cased, accents off, words matched at a word
  start ("restart" isn't "start", "nonstop" isn't "stop"); roles stop / pause / resume / cancel /
  reset / add_time / restart / snooze / other. `looksRinging`: a stop and no pause / resume / snooze.
  `pick`: ringing Stop (primary; else Cancel / Reset, else the app's only action) + "+1:00" or
  Restart; running Pause + Cancel (else Reset, Stop, "+1:00"); paused Resume + Cancel (else Reset,
  Stop); never an action with RemoteInput; none found → no buttons, the tap opens the clock app as
  before. `resolve`: at press time the same index and title, else the first action with the role.
- [x] Finished state (`TimerProvider.ringingTimer`, step 0a, before every other path): a clock app's
  (or any app's `alarm`-category) notification with ringing-style actions **and** timer evidence:
  posted from 5 s before to 2 min after a timer this app was seen running to (`recentEnds`, by
  package, with its label), "Time's up" in its texts or content views (8 languages), timer words, or
  a timer channel (AOSP `TimerModelNotification`). An alarm (Snooze) or an upcoming-alarm "Dismiss
  now" without such evidence is left alone. `GlanceTimers.Timer.ringing` keeps it "Time's up" for up
  to an hour (`RINGING_HOLD_MS`) while the notification stays, instead of the 10 min grace a
  chronometer-only end gets. Card: "Time's up", support "Ended 14:02" (`glance_bold_timer_ended`),
  the label from the notification or from the running timer. A past chronometer / metric end (the
  old path) is Ringing as before and gets the same buttons.
- [x] Buttons: `GlanceButton.timer` (`TimerCall`: notification key, role, action index and title,
  opens-activity) + `primary`; ids `button.timer.<role>`; labels from the app's strings
  (`timer_action_*`, 8 languages) except +1:00 / unknown roles, which keep the clock app's title.
  Pressed by `PhoneTimerActions.press`: looks the notification up again, re-resolves, sends with the
  Android 14+ background-activity-start opt-in, debounced; gone → toast `timer_action_gone`, redraw.
  Widget: the existing pill buttons (1-row and 2-row, stack fill-ins too) via GlanceActionReceiver;
  an action that opens an activity goes through GlanceButtonActivity. Primary label in bold.
- [x] Origami hosting: the launcher contract already carries buttons (id, label, house, pendingIntent;
  Origami presses `performAction(targetId, id)`), so the timer buttons show and work hosted with no
  contract change. Additive keys `primary` and `role` documented in LAUNCHER_API.md; a request for
  Origami to draw `primary` filled is in the PR description. No origami-core change needed.
- [x] Debug report, Phone timers: each candidate's `actions:` (index, title for clock apps only,
  semantic action, role, input / activity flags, ringing-style, fullScreen, timer channel), the
  `path=ringing (evidence)` trace and `buttons:` picked (`*` = primary).
- [x] Device test, nightly 235 (Samsung Clock, Z Fold8 Ultra, Android 17): Pause, Resume and Cancel
  from the card work. Stop on a finished timer did **not**: the card said "Time's up" with no
  buttons, and nothing was sent (follow-up below).

### Samsung ringing timer: broader detection, Stop fallbacks, event history (`samsung-ringing-timer`, 1 Jan 2027)

Device test of nightly 235: when a Samsung Clock timer finished, the card showed "Time's up" with no
buttons and no Stop was ever sent, so the finished notification either wasn't recognised as ringing
or had no `Notification.actions` that stop it (a later debug report only said "may hold a timer: 0").
Likely: Samsung updates the running timer's notification (same id) or posts an alert whose Dismiss /
Restart are drawn inside its custom view, not as actions; the card fell to the chronometer-only
"Time's up" (past end) with nothing to pick.

- [x] `TimerRinging` (pure, `TimerRingingTest`): ringing = no Pause / Resume (actions or view
  buttons), no Snooze, not an alarm (alarm channel or alarm wording unless something strong says
  timer) **and** a ring sign (Stop / Dismiss / Close action or view button, full-screen intent,
  `FLAG_INSISTENT`, an alert-style channel, "Time's up" text, or for a notification that was a timer a
  moment ago: alarm category or only end-a-timer buttons left) **and** a timer sign (posted at a
  timer's end, same key read as a running / paused timer before, "Time's up", timer words in 8
  languages, timer channel). No longer needs EG to have seen the timer running first. Replaces the
  narrower check in `TimerProvider.ringingTimer`; "Close" is a Stop word; a "Restart" no longer makes
  a notification look paused.
- [x] Stop fallbacks (`TimerActions.Fallback`, a ringing card only, when the actions have nothing that
  stops it): a Stop / Dismiss button drawn in the notification's own views (`PhoneTimerEvents.viewButtons`:
  the heads-up / big / content RemoteViews inflated, clickable views with a known word; pressed by
  inflating again and `performClick()`, which sends the clock app's own PendingIntent), else the
  notification's delete intent (what a swipe sends), else its content intent, labelled **Open**
  (`timer_action_open`, 8 languages; role `open` added to LAUNCHER_API.md). Pseudo action indexes
  -1 (delete), -2 (content), -10 and down (view buttons).
- [x] Diagnostics: `TimerEventLog` (pure, `TimerEventLogTest`) keeps the last 20 clock-app / timer-like
  notification events (posted / updated / removed) from the listener: time, package, id, channel,
  category, flags (ongoing / insistent / no-clear / fgs), full-screen, delete / content intent, `when`,
  chronometer, action titles + semantic + role, view buttons, texts described generically
  (times-up / timer / alarm / time / text), the `TimerRinging` verdict and what the card made of it.
  Printed at the end of the debug report's Phone timers section, with "last card buttons". Each
  candidate also lists insistent, channel (clock apps), delete / content intent and its `fallback:`.
  Logcat `PhoneTimerActions: card shows …` whenever a timer card's buttons change, and which
  fallback a press used.
- [ ] Device retest (Samsung Clock): 10 s timer, let it ring, Stop on the card, debug report within a
  minute. If Stop still fails, the event history shows what Samsung posted.

### Updates sheet rises once (`fix/updates-sheet-rise`, 1 Jan 2027)

The Updates sheet opened with a spinner row ("Loading the changes…") and grew when the list arrived
about 0.3 s later, so the `ModalBottomSheet` (already `skipPartiallyExpanded`) re-anchored mid-rise:
a jerky double swipe-up with an overshoot (seen in Enhanced Feed, same sheet here). App-side only;
Enhanced Feed gets the same fix.

- [x] Content fetched before the sheet opens and never changed after: `AppUpdater.changesForSheet` /
  `changesSinceLastSeenForSheet` run `changesFor` / `changesSinceLastSeen` in the updater's own scope
  (`withinSheetWait`: `async` + `withTimeoutOrNull`, since a blocking request isn't cancelled by a
  timeout) for at most `UpdateChanges.SHEET_WAIT_MS` (3 s), else the release notes with `Why.SLOW`
  (`update_changes_slow`). The late answer still lands in the memory and disk cache, so the next open
  is instant.
- [x] Download and install says "Checking what's new…" (`update_changes_loading`, reworded) with a
  small spinner and is disabled while it fetches; `UpdatesSheet` takes the result, `UpdatedSheet`
  (after an update) composes nothing until its list is loaded; `ChangesSheet` has no loading state.
  What's new reads bundled notes synchronously, so it needed no change.
- [x] Strings in all 8 languages (7 machine-translated, the same wording as Enhanced Feed's).

### Wide Glance uses its space (`wide-space`, 2 Jan 2027)

A screen recording of Preview cards in Origami's full-width Glance on an unfolded Fold (a 1-row
strip, ~830 x 88 dp) showed most of the width and height unused: the card's title block on the
left, a small panel mid-right, gaps elsewhere, and an empty frame between samples. Enhanced Glance
decides WHAT each card shows; Origami lays it out and draws it (glance-wide v1), so this is the
Enhanced Glance half. Audit (panel as sent before this change, at that size):

| Card | Panel before | Unused | Now |
| --- | --- | --- | --- |
| Date / weather | hourly, Now + 6 hours | width (Card: 9 fit), no range | Now + up to 11 hours (room by width), caption "conditions · H / L" when ≥ 120 dp tall |
| Calendar | rows: rest of today (up to 24) | height capped at 4 / 5 rows | rows by height (up to 8) |
| Tasks | rows with checkbox and due time; sample two identical rows | height; sample | rows by height; sample: 1 overdue + 3 today, all different |
| F1 countdown | rows: next 3 sessions + leader | standings | sessions + top 3 standings |
| F1 live | rows: top 5 cars; **none before timing has cars** | whole panel empty ("Lap data soon") | top 8 cars; before cars: sessions + top 3 standings; sample has a panel |
| F1 results | standings or results, 4 rows | height | up to 8 rows |
| Travel | stats money / time offset / weather; time and weather dropped as repeats of the subtitle | 2 of 3 figures (sample showed only money) | home clock ("21:26", offset under it) + weather with H / L; sample has weather |
| Timers | rows, all timers merged | (host's countdown size) | unchanged; Origami request 3 |
| Now playing | none with one player; rows "what plays where" with several | width | unchanged; Origami request 4 |
| Football | stats home / score or kick-off / away | pills | + competition chip |
| Countdowns | boxed stats, soonest 3 | 4th figure on wide | soonest 4 (room by width) |
| Energy, carbon, rain, UV, golden hour, battery | charts | figures above bars off in B | chart figures whenever the panel is ≥ 120 dp tall |
| Birthdays, parcel, leave by, flight, warnings, posted, devices | rows / steps / stats / note | height / width | room by size |

- [x] `GlanceWideWire.roomFor(kind, width, height, fontScale)` / `panelSize` / `tileCountFor`: room
  and B's tile count from the surface (section 13 of LAUNCHER_API.md has the numbers); the v1
  fixed rooms stay for unknown sizes and the widget.
- [x] `GlanceWide.Detail.Hourly.caption`, left out by `GlanceWideWire.fitHeight` when any layout's
  panel is under 120 dp; encoded as the panel's optional `caption`.
- [x] Sources fill their panels (`GlanceWide.MAX_PANEL_ROWS`), F1 `weekendRows`, Travel `homeClock`,
  football competition chip, countdowns 4, weather 11 hours; fuller samples (3 new sample strings in
  8 languages, machine-translated).
- [x] Preview: `GlancePreview.forLauncher` (fixed order) published to launchers through
  `SmartspaceProvider.Result.launcherTargets`; the widget keeps `frame`.
- [x] Tests: `GlanceWideWireTest.roomAtFixtureSpace`, `sizeClasses` (1-row 830 x 88 B → 2 tiles, no
  chart figures; A → 9 hours, 4 figures; 2-row B → 3 tiles; 3-row C → 4 tiles, more rows; large
  font → fewer), `hourlyCaptionFitsHeight`; `GlancePreviewLauncherTest`.
- [ ] Origami (not changed here; requests in the PR): bigger panel text scaled to the Glance's
  height, the card's own block using the height, a big ticking countdown for a single timer row,
  Now playing art and controls across the panel, and its preview hand-off (fade) between cards.

### Wide Glance reads as one widget (`wide-one-widget`, 2 Jan 2027)

Two recordings of Origami's full-width Glance on the unfolded Fold (Card + tiles, 2 rows): the card
and its panel slid at different offsets, the tiles on the right reshuffled on every swipe, and the
match card was cut ("Man C…", "Ma… 4:3… Sp…", "Sun 4:30 …"). Root causes:

| What | Cause | Whose |
| --- | --- | --- |
| Card and panel slide apart | Origami pages the columns separately: the card is its ViewPager page, the panel and tiles are windows that translate by their own width + gap and clip to their own box (`GlancePagerMotion`). Enhanced Glance already sends the panel on the card's own target, one unit per card | Origami |
| Tiles reshuffle | `tileMode` `next` is "the cards after the one in front, wrapping round", so the list rotated with every card; and Origami slides the tiles to a peer set | Enhanced Glance (order), Origami (slide) |
| Match card cut | Its panel (home / kick-off / away) repeated the teams beside a card with two 64 dp crests in 55 % of the hero; neither fits (card room ~77 dp for the headline, figures ~64 dp columns) | Enhanced Glance |

- [x] `GlanceWide.tileOrder` / `tiles`: one order (page order; pinned sources first with Pinned)
  whichever card is in front, for the widget's tiles and the wire; Tiles show's first choice is now
  "In order" (8 languages).
- [x] `GlanceWideWire.tileIds`: the same list on every card (`tileIds`, section 4.2), so Origami's
  fill never rotates.
- [x] `GlanceWideWire.fitWidth` (`Face`, `cardFits`, `statsFit`, `TextWidth`): a panel is left out
  when the card fits the hero alone but not beside it, or when its figures don't fit whole; charts
  drop only their figures. Measured on device with the system font (`GlanceWideBundles.measure`).
- [x] Tests: `GlanceWideTest` tiles rows edited; `GlanceWideWireTest.tilesStayInOneOrder`,
  `panelMakesRoomForTheCard` (table); `GlanceWideFixturesTest` no longer checks the fixtures'
  host-side tile fill (never reached now that every card sends `tileIds`).
- [ ] Origami: card + panel as one page, tiles still (request in the PR).

### Settings top bar keeps the page colour (`top-bar-scroll-colour`, 2 Jan 2027)

Screenshot from the unfolded Fold: with Cards open in the right pane and scrolled, the right pane's
top bar (title and status bar area) turned lighter while the left pane's top stayed the page colour,
so the two halves of the top differed. Root cause: the settings scaffold's top bar set Material's
`scrolledContainerColor` (`surfaceContainerHigh` on the pinned two-pane bar, `surfaceContainerHighest`
on the collapsing one, copied from Origami's `TopBar`), which the bar switches to as soon as content
scrolls under it. Only the pane that scrolled changed; the left home list is short and never does.
origami-core DESIGN.md has no scrolled-header rule (4.1 only says "Large collapsing title").

- [x] `SettingsTopBar`: container and scrolled container are both the page's `background`, single
  pane and both panes, status bar area included. Used by every settings page's bar (`SettingsPage`, search included).
- [x] Tests: `SettingsTopBarTest.scrolledBarKeepsThePageColour` (table: dark, light, a System-like
  scheme whose containers differ from the background). Added 1, changed 0, removed 0.
- [ ] Origami's settings do the same (its `TopBar` uses `surfaceContainerHighest` when scrolled);
  not changed here. DESIGN.md 4.1 could gain the rule so all three match.
