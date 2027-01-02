# Settings

The settings app (`SettingsActivity`) after the redesign of 29 Dec 2026 (`eg-settings`) and the
reorganisation of 30 Dec 2026 (`settings-reorg`: a page per category and per card with options,
search; see "Structure" and "Reorganisation"). It uses
Origami's design language, copied from Origami's Compose preference components
(`lawnchair/ui/preferences/components`) and theme (`lawnchair/ui/theme`):

- **Theme**: `MaterialExpressiveTheme` with the expressive motion scheme, Origami's colours,
  Origami's corner radii and Google Sans Flex at each role's optical size (`SettingsTheme.kt`).
- **Colours** (`SystemColorScheme.kt`, also used by the F1 standings): the same scheme as
  Origami's default accent ("System", Tonal spot style). The system's Monet tonal palettes
  (`android:color/system_accent1..3_*`, `system_neutral1..2_*`) are read from the window's context
  and mapped onto Material roles exactly as Origami's `toComposeColorScheme` does (surfaces from
  neutral tone 40 re-lit to their L*). They are read again on every configuration change
  (fold/unfold, wallpaper or theme change), so the colours follow the screen in use. androidx's
  `dynamicDark/LightColorScheme` is only the fallback when the palettes can't be read: on API 34+
  it reads the newer role resources (`system_primary_dark`, ...), which One UI can fill from
  another source (grey on a Fold whose cover and inner wallpapers differ, while Origami is orange).
- **Layout** (`SettingsComponents.kt`): every page is a `Scaffold` with Origami's large collapsing
  title (a pinned small one on a large screen) and a round tonal back button; rows are Material 3
  segmented list items on `surfaceContainer`, grouped into rounded cards (16 dp corners, 2 dp gaps)
  under a primary-coloured semibold heading, with an optional note under the card.
- **Rows**: an icon in a 32 dp box at the start of every row; summaries show the current value;
  switches carry Origami's check / cross thumb; a card that has options shows on its category page
  as a two-target row (the name opens the card's page, the switch behind a divider toggles the card:
  Leave by, Morning commute, Countdowns, Weather warnings, UV index, Pollen, Google Home timers, Next alarm,
  Formula 1, Football, Earbuds & watch battery, Cards from other apps); cards with no options stay
  plain switch rows. Short choices are Origami's connected segmented buttons (Paging: Taps / Swipe; filled
  accent with a tick on the chosen one); their labels are never cut short: when any label wouldn't
  fit its button at the current width and font size (`segmentsFit`), the row is a list choice
  instead, and the grey line under it never repeats the selected label. A row that depends on a
  setting on its page that is off is hidden, not greyed out (`ShownWhen`: slides away, keeps its
  value, left out of search; origami-core DESIGN.md 4.7); a blocker outside the page (a
  permission, an account) keeps a visible row that says why with a tap to fix. Choices with
  explanations or three or more options are radio groups on the page (Colours, Alarm app, Pollen
  level) or open a bottom sheet of radio buttons (the rest); multiple choices are a checklist on the
  page (F1's Live card shows) or a sheet of checkboxes; sliders show the value beside the name.
- **Detail pages**: a page that is one card has Origami's pill-shaped main switch at the top
  ("Use Leave by", like Android's settings), then that card's options, which stay on the page (and
  usable) while it is off, so they can be set up first; options that only apply to another choice
  are shown disabled (MeteoAlarm country and area while the source is the Met Office, the Met
  Office region while it is MeteoAlarm, Find them with while speakers at home are off, the nudge
  level while the nudge is off, price levels without a supplier, the calendar or time format while
  the date or time is off).
- **Groups**: at most about seven rows per group and three or four groups per page; the biggest
  page is the Cards hub (nine rows) and Formula 1 (ten, scrolls slightly).
- **Navigation** (`SettingsActivity`, `SettingsStack`): the same as Enhanced Feed's settings, so the
  two apps feel identical (`ui/settings/SettingsApp.kt` there). An own back stack shown through
  `AnimatedContent`, no Navigation Compose:
  - *Between pages*: Material's shared axis X with its fade-through timing: the page being left
    fades out over the first 105 ms (35%) while its content slides 30 dp away, then the arriving
    page fades in over the remaining 195 ms while its content slides in from 30 dp; both slides take
    300 ms. Two pages' text is never on screen together. Every page and the floor are the same
    colour, and backgrounds never slide. (Build 140 still faded the new page in over the old one, so
    for about 90 ms both pages' text showed on top of each other; build 138 also slid the
    backgrounds, leaving a strip of the old page; until build 133 there were near-empty frames.)
  - *Predictive back* (`PredictiveBackHandler`, `enableOnBackInvokedCallback`): while you drag, the
    open page follows the gesture: it shrinks to 90%, its corners round to 28 dp, and it moves 24 dp
    toward the edge the swipe started from. The page back returns to is composed behind from the
    first event but not drawn yet, so only the page colour shows around the shrinking page. Letting
    go carries the shrink on to 90% while the page fades out (105 ms), then the page back returns
    to fades in, its content sliding in from 30 dp as in a shared-axis back (300 ms in all), and the
    stack pops with no change on screen. Cancelling springs back.
    *Progress*: the first event never moves the page; the system's progress is followed once two
    later events carry it, else the finger's travel past an 8 dp slop over 240 dp (at most half
    the window); the shown value moves at most 0.1 per event (`SettingsBackProgress`). On a Fold8
    Ultra (build 140) the first event carried about 0.07 and every later one 0: the page jumped for
    one frame, the finger was never followed (that one value counted as "the system sends
    progress"), and the release took the "already shrunk" path from 0, so it never shrank. When
    nothing moves at all, or no events arrive (the back key), the release plays the whole shrink
    from the still page as part of the same commit.
    The header's back button uses the shared-axis slide. On the home (and from a category in two panes) back is the system's own
    back-to-home animation, since the settings close. See "Motion spec".
  - *Opaque*: every page is drawn on its own opaque, full-size background over an opaque floor of
    the same colour, so nothing shows through a page mid-transition and a sliding page never
    uncovers another.
  - Each page keeps its scroll position and collapsed title while a page is open on top of it, and
    starts at the top when opened again after leaving it.
  - Edge-to-edge.
- **Motion spec** (`SettingsFrames.kt`, pure and frame-tested in `SettingsFramesTest`;
  `SettingsMotion.kt` turns it into Compose units. The same file in Enhanced Feed's settings, so
  both apps move alike):

  | Motion | Spec |
  |---|---|
  | Between pages | Material shared axis X, fade-through timing: the old page's content fades out 0–105 ms (linear) while sliding 30 dp against the direction of travel; the new page's content fades in 105–300 ms (linear) while sliding in from +30 dp (from the left going back or in RTL); both slides 300 ms, fast-out-slow-in. The old page stops being drawn when its alpha reaches 0. Pages' backgrounds and the floor are one colour and never slide. A change in the middle of a switch fades the arriving page out from the alpha it had reached |
  | Predictive back, during the gesture | open page scale 1 → 90%, corners 0 → 28 dp, translation 0 → 24 dp toward the swipe edge, linear in the progress; the page back returns to is composed behind but not drawn (alpha 0). Progress: `SettingsBackProgress` (first event ignored, system progress after two events carrying it, else finger travel past 8 dp over 240 dp, at most 0.1 per event) |
  | Predictive back, commit | one 300 ms timeline from where the gesture left the page (`SettingsFrames.committing` / `behind`): the progress carries on to 1 over 105 ms (fast-out-slow-in) while the page fades out (linear) and slides on 30 dp in the same direction (300 ms); then the page back returns to fades in 105–300 ms, its content sliding in from 30 dp on the other side; it ends still and the pop shows it with no change on screen |
  | Predictive back, cancel | spring back to 1 (default spring) |
  | Back with no progress (the back key, or a gesture whose progress never moves) | the same commit from progress 0: the shrink to 90% is played while the page fades out, one motion |
  | Header back button | the shared-axis slide back |
  | Setup ↔ settings | the arriving screen, opaque, fades in over the other in 90 ms (linear, `SCREEN_FADE_MS`); the other stays opaque under it |
  | Clock | each timeline is driven by one value, the ms since its first frame on the frame clock (`playSettingsTimeline`, `SettingsFrames.elapsedMs`), so slide, fade and shrink can't drift apart and a dropped frame skips ahead; the system's animator duration scale applies (0 = no animation) |
  | Motion log | About › Developer options › Motion log: a frame counter and the motion's state (phase, pages, ms, progress) drawn at the top of the settings, and every frame and back event in logcat (tag `SettingsMotion`, in the shared debug logs) with its uptime, to match a screen recording to the code |
  | Two panes | the pages are clipped to the right pane, so nothing slides or shrinks over the home |
  | Opening the settings | the window's background (`Theme.App.Settings`) is the page colour, so the first frame matches |

  The gesture's progress reaches the app only if the window's attributes are applied after the
  window attaches: `enableEdgeToEdge()` changes them before, so the settings activity re-applies
  them in `onAttachedToWindow()`. Without that, some Android 17 builds send only the start and end
  of the gesture and the page fades on release without ever shrinking. That alone wasn't enough on
  a Fold8 Ultra (build 133): progress still stayed at 0, hence the finger-travel progress and the
  played shrink above. The settings themselves are
  read once for all pages, so a page composed mid-gesture draws in its first frame.
- **Transition audit** (after build 138; every navigation transition in the settings, checked against
  five faults: (a) part of another page showing outside the moving page, (b) see-through
  surfaces, (c) empty or dark frames, (d) surfaces drawing late, (e) position jumps at the start
  or end. Where the motion is ours it is checked frame by frame in `SettingsFramesTest`, which
  steps every millisecond, composites the layers on a model screen and asserts that two pages'
  content never shows at once, no page shows for at most two frames, no layer is removed while
  its alpha is above 0.01, no value moves faster per ms than its curve allows, the first frame of
  each motion is the frame before it, and the background stays the page colour; updated after the
  build 140 recording):

  | Transition | Before | Now |
  |---|---|---|
  | Forward into any page (home > Cards & sources, a category > its sub-page, every route) | build 138: a 30 dp strip of the page being left beside the arriving page. Build 140: the new page faded in over the old one, so both pages' text overlapped for ~90 ms (old title still visible at the left edge on the Fold8 recording) | fixed: fade-through timing, the old content is gone (alpha 0) before the new content starts; frame-tested: never two pages' content, gap at most two frames at 120 Hz |
  | Back with the header arrow (shared axis, reversed) | as above, mirrored | fixed, same as forward |
  | System back gesture with progress | build 140: the previous page showed around the shrinking page, then the open page faded out over it (both visible); the commit's emphasized-accelerate curve dropped the last ~45% of its alpha in two frames (a pop) | fixed: page colour around the shrinking page, then fade out, then the previous page arrives; frame-tested for overlap, removal at alpha > 0.01 and per-ms speed |
  | System back gesture without progress (Fold8 Ultra) and the back key | build 140: a stray first value jumped the page for one frame, disabled the finger fallback and skipped the shrink | fixed: first event ignored, finger followed, release plays the shrink inside the commit |
  | Cancelled gesture | pass: springs back to the still page | pass |
  | Two panes (unfolded): page changes and predictive back in the right pane | (a) the leaving page's content (and the committed page, up to 72 dp) drew over the home pane on the left | fixed: the pages are clipped to their pane |
  | Opening the settings (launcher icon, a launcher's settings link, deep link into a page) | (c) the window's background was Theme.Material's fixed grey, so a grey frame (in light mode a dark one) showed before the first frame | fixed: `Theme.App.Settings`, the page colour in light and dark (Material You neutral) |
  | Deep link into a page (`startRoute`) | pass: opens straight on the page, no in-app transition; back from it closes the settings | pass |
  | First-run setup > settings, and About > run setup again | (b), (c) a crossfade of both screens: each showed through the other and both dimmed halfway | fixed: the arriving screen, opaque, fades in over the one it replaces in 90 ms |
  | Setup step swipes (pager) | pass: adjacent steps move together, nothing between them | pass |
  | Setup > football teams page and back | pass: an instant swap to an opaque page, no in-between frame | pass |
  | What's new sheet, option sheets | pass: Material bottom sheet over a scrim, opaque sheet | pass |
  | Leaving the settings (back from the home) | pass: the system's own back-to-home animation | pass |
- **Accessibility**: page titles, step titles and group headings are headings for TalkBack;
  decorative row icons have no description, icon-only buttons do; buttons keep the 48 dp touch
  target (the football team buttons were 36 dp); toggles give Android's toggle on / off haptic and
  each setup step change a light tick; the setup's page dots read "Step n of m". On the widget the
  three tap zones read "Previous card", "Open card" and "Next card", the dots are read once as
  "Card n of m", and decorative icons are hidden from TalkBack.
- **One header everywhere**: every page uses the same `SettingsPage` header, Origami's large
  collapsing title with the round tonal back button. Scrolled down, it collapses to the small
  title; that is the same header, not a second style. The bar (and the status bar area behind it)
  stays the page's background when content scrolls under it, on one screen and in both panes of
  the unfolded Fold, so the two halves of the top never differ (`SettingsTopBar`, as Enhanced Feed;
  Origami still turns a scrolled bar `surfaceContainerHighest`).
- **Large screens**: at 840 dp wide and up (the unfolded Fold, landscape tablets) the home stays on
  the left (420 dp) and the chosen page opens on the right, with the open category highlighted, as
  Origami does. Top-level pages have no back arrow there. Pages change with the same shared-axis
  slide inside the right pane, and predictive back from a sub-page (Cards › Sport › Football)
  shrinks only the right pane; back from a category closes the settings.
- **Search** (the round search button on the home; `SettingsSearchScreen.kt`, the index in
  `SettingsTree.kt`): with 40 pages the settings need it (Enhanced Feed's approach). Every option
  of every page is in `SettingsSearch.OPTIONS` with a stable id, its page, the stored keys it
  changes and keywords; its name is the row's own string. Every word of the query has to match the
  name, the page names above it or the keywords; names that start with the query come first. A
  result shows its breadcrumb ("Cards › Calendar & travel › Leave by") and opens that page on top of
  search, with the row scrolled into view and flashed once (`LocalSearchHighlight`); back returns to
  the results. `SettingsSearchTest` fails when a stored setting (any `GlancePrefs` key but the
  app's own bookkeeping) isn't indexed, when an option has no name or an unknown page, and when a
  page with options can't be reached. While Developer options is hidden, search lists none of its
  rows (`SettingsSearch.searchable`), and a row hidden on its page because a setting there is off
  isn't listed either (`SettingsSearch.applies`, read from the stored settings). Layout › Size and
  backdrop (`size_backdrop`) is listed only while Origami hosts and speaks glance-settings v1; a
  search for Wide layout flashes the first layout row (the name is the group's heading). The rows
  moved to Layout (wide layout, tiles, pinned, Date & time) show "Layout ›" in their breadcrumb.
- **Developer options** (About › Troubleshooting; `SettingsDeveloper.kt`, `VersionTaps.kt`), as in
  Enhanced Feed: hidden by default, existing installs included. Tap **Version** seven times, each
  within 1.5 s; the last three taps show "You are N taps away from developer options" (one Toast,
  cancelled before the next, so the count keeps up), the seventh "Developer options enabled", and
  later taps "already enabled" once (not while a message is still showing). The page opens with
  the **Show developer options** switch at the top; turning it off hides the page again, turns the
  motion log off, goes back to About & troubleshooting and resets the unlock (seven fresh taps, no
  message left on screen). Below it are the developer-only tools: Motion log, then F1 live status
  and replay speeds. Troubleshooting itself keeps only what anyone may need: **Share debug log**.
  Stored on the phone only (`developer_options` SharedPreferences, not in backups). While hidden,
  the page isn't in search and a deep link to it opens the home.
- No Lawnchair name or logo anywhere in the UI.

## First-run setup (`SettingsSetup.kt`, `FirstRun.kt`)

Swipeable steps (`HorizontalPager`) in the settings' own style: the same theme, colours
(`SystemColorScheme`), Google Sans Flex titles (display small, marked as headings) and the same
segmented rows and groups. A bottom bar has **Skip** (every step but the last), page dots (read out
as "Step n of m") and **Next** / **Done**; back goes to the previous step, and from the first step
skips. Each swipe that lands on a step gives a light haptic tick.

1. **Welcome**: the launcher icon, what the app does, that it is free.
2. **Permissions**, each with why it is needed, **Allow** and its live state (re-read on resume and
   every 2 s, so it flips to "Allowed" as soon as Android grants it): notification access, calendar,
   approximate location, then location all the time (only once approximate is allowed), alarms and
   reminders (exact alarms), notifications, unrestricted battery (Android's own "ignore battery
   optimisations" dialog; needs `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`).
3. **Choose your cards**: the card switches grouped as in Cards, on the same prefs. A
   source this list doesn't know yet (a new provider) still gets a switch under "More".
4. **Your teams** (only while Football or Formula 1 is on): football teams (opens the full Football
   page over the setup, and its Add a team page over that) and the F1 follow group (drivers and teams).
5. **Add the widget**: `requestPinAppWidget` where the home app supports it, how many are placed
   (live), and the manual steps (One UI's wording on Samsung). When the default home app asks for
   `READ_GLANCE` (the launcher API, e.g. Origami), a "Your home app" group says it can show the cards
   itself and whether it is connected (holds the permission); Connect opens its settings
   (`ACTION_APPLICATION_PREFERENCES`, else its launch intent).

**Who sees it** (`FirstRun.shouldShowSetup`, tested): only a fresh install, on the first launch
of the settings. An install that was in use before (`pref_hasOpenedSettings` set, or any card
switch stored) never gets it by itself and is marked done. A placed widget doesn't count as in use,
since a new user may add the widget before opening the app. Done, Skip and back all mark it done
(`first_run` shared prefs, apart from the Glance settings). **Run setup again** is in Settings ›
About & troubleshooting.

## Health check (status card, `SettingsHealth.kt`, `SettingsStatus.kt`)

The card at the top of the settings home lists every problem with a one-tap fix, most important
first (`SettingsStatus.issues`, tested), then the widget line ("All set · n widgets · bold
two-row"). Re-read on resume and every 5 s.

| Problem | When | Fix |
|---|---|---|
| Notification access missing | a notification source is on | Allow (access settings) |
| Notification listener disconnected | access granted, listener not connected (after the first 15 s of the process) | Reconnect (`requestRebind`) |
| Calendar / location / contacts / nearby missing | a source that needs it is on | Allow |
| Notifications not allowed | F1 alerts are on | Allow |
| Exact alarms not allowed (Android 12) | Football, or F1 live card / alerts, is on | Allow |
| Battery restricted (`isBackgroundRestricted`) | always | Fix (app info) |
| Football with no team picked | Football on, no stored team list or team | Open Cards › Sport › Football (the widget also shows a **Pick a team** card that opens Add a team) |
| Google Home timers while signed out | timers on | Open Connections › Google Home |
| Octopus Energy without an API key | Octopus on | Open Connections › Octopus Energy |
| No widget | none placed, the home app doesn't show the cards through the launcher API and Origami doesn't host them (glance-wide `getHost`) | Add (pin) |

When no widget is placed but the home app holds `READ_GLANCE`, the line says "Shown by your home app".
A fix that opens a page (`SettingsStatus.fixRoute`, tested) opens it with the pages above it in
between, so back walks up the tree.

## Update channel (`update/`)

About › Updates › **Update channel** (segmented buttons; in search as "Update channel", keywords stable,
nightly, release, beta, channel) picks where the in-app updater looks:

| Channel | Source | Asset |
| --- | --- | --- |
| **Stable** (default) | GitHub's latest release that is not a pre-release or draft, tag `v*` (`/releases/latest`) | `EnhancedGlance-<version>.apk`; its build number (versionCode) and commit are in a hidden `<!-- build: N sha: abc1234 -->` line in the release notes |
| **Nightly** | the rolling `glance-nightly` pre-release (every merge to main) | `EnhancedGlance-main-<build>-<sha>.apk` |

Stored as `update_channel` (`stable` / `nightly`) in the `app_updates` preferences; no stored value
(a fresh install, or an install from before channels) means Stable. Switching drops what the old
channel found (and a downloaded but uninstalled APK) and checks again at once. Builds are compared
by build number (versionCode), never offering a downgrade: on Stable, a later build is offered, the
same build is up to date, and an installed build later than the stable release (a newer nightly)
shows "You're ahead of the latest stable release" and offers nothing until a stable release with a
higher build number is out. Nightly keeps the nightly rule (a later build of a different commit).
The installer also refuses a downloaded APK whose versionCode isn't above the installed one. A stable
release without the build line is never offered. Logic in `UpdateVersion` (`Channel`, `verdict`,
`parseStable`, `installAllowed`), JVM-tested in `UpdateVersionTest`.

## About and Updates (`SettingsPages.kt` AboutPage, `SettingsUpdates.kt`)

The same layout, labels and strings as Enhanced Feed's (its `AboutSettings`, `UpdateSettings`).
About: Enhanced Glance › **Version** ("1.1.0" on a stable release; "1.1.0-abc1234 (151)", versionName `<appVersion>-<sha>`
and build, on any other build; `UpdateVersion.versionText`), **Source code**; then **Updates ▸**,
whose summary is the update state and whether it checks daily ("Installed: 1.0.0 · checks daily",
"Version 1.0.1 is available · checks daily"). About › Updates: Update channel; Check for updates
(the installed build: "1.0.0" on a stable release, "build 151 · abc1234" on a nightly,
`BuildId.display`), Download and install with progress then Android's install prompt; What's new
(the installed build's notes in a sheet); **Latest release** (Stable: GitHub's `/releases/latest`)
or **Latest nightly build** (Nightly: the `glance-nightly` release), following the channel. Automatic:
**Show what's new after updates** (`whats_new_enabled` in the `first_run` preferences, on by default),
**Check for updates daily** with a notification, and **Allow notifications** when the daily check is
on without the permission. The update notification opens About › Updates. **Download and install**
first opens the **Updates** sheet: a stable release offered shows the release notes of each stable
release between the installed build and it (headings, bullets, bold; `UpdateReleaseNotes`), a nightly
one card per merged pull request ("#54 • sha • age"; branch commits and "Release x.y.z" pull
requests left out, commits straight on main by their first line; `UpdateChanges.parseCompare`). In search: Version,
Source code, Update channel, Check for updates, What's new, Latest release, Show what's new after
updates, Check for updates daily.

## What's new (`WhatsNew.kt`)

Once after an update (`FirstRun.afterUpdate`, JVM-tested in `FirstRunTest`), exactly one sheet or
none. A **nightly**, main or pull request build gets the **Updates** sheet (`UpdatedSheet` in
`SettingsUpdatesSheet.kt`, Origami's design, Done instead of Download): one card per pull request
merged into main from the build last seen (its sha from the stored versionName) to the installed
one, with this build's bundled notes when GitHub can't list them or the previous build isn't known.
A **stable release** gets the same sheet with the GitHub release notes of each stable release since
the build last seen, only when its bundled notes differ from the stable notes last shown
(`last_seen_notes`, a hash). The launch that decides marks the build seen (`last_seen_build`,
`last_seen_version` and, on a stable release, `last_seen_notes` in the `first_run` preferences), so
neither sheet opens again for that build. A fresh install stores its build without a sheet, an
install from before the sheet existed gets one once, a local build never does, and About › Updates ›
Show what's new after updates turns both off. Settings › About › Updates › What's new still opens the
installed build's notes by hand. The notes are
bundled by CI: build.yml's "Release notes" step lists the titles of the pull requests merged into
main since the previous `glance-nightly` (a pull request build lists its own first), writes them to
`assets/release_notes.txt` and uses them as the nightly release's notes. A local build keeps the
placeholder and never shows the sheet. A stable release (release.yml) bundles the pull requests
merged since the previous `v*` tag the same way.

## Structure

Routes are paths (`SettingsRoutes` in `SettingsTree.kt`): a page's route is its parent's route, a
slash and its own name (`cards/sport/f1/live`), so the parent and the category come from the route
itself (`SettingsTreeTest`). A deep link (`SettingsActivity.EXTRA_ROUTE`) can open any page but the
home and search, with the pages above it to go back through; the update notification opens About ›
Updates. In two panes the home marks the open page's category.

```
Enhanced Glance (home)                 [search]
  Health check           every problem with a one-tap fix (permissions, listener, battery,
                         cards not set up, no widget); then "All set · n widgets · bold two-row",
                         or with no widget "Shown by Origami" ("Shown by your home app" for another
                         home app that shows the cards)
  Cards                  "n of m on"
    Try it               Preview cards (every source's sample for two minutes)
    Categories
      Calendar & travel  Calendar: Calendar events, Birthdays, Countdowns ▸, Tasks & reminders ▸ · Getting there: Leave by ▸,
                         Morning commute ▸ · Trips & deliveries: Flights, Wallet passes, Parcels, Travel mode ▸
        Leave by         main switch; Timing: Extra time before leaving (buffer)
        Morning commute  main switch; Where: Work address; When: Days, Arrive by
        Travel mode      main switch; Home: Home country, Home time zone, Detect home again
                         (note: home / abroad now); On the card: Time at home, Exchange rate,
                         Local weather
        Tasks & reminders main switch (off); Task apps: Tasks.org, OpenTasks (not installed / tap to
                         allow / reading); On the widget: Include overdue tasks
        Countdowns       main switch; Your countdowns (each: tap to edit / delete; name, date,
                         every year, emoji), Add a countdown; On the widget: Show from (days before)
      Weather & sky      Forecast: Weather, Rain soon · Warnings: Weather warnings ▸ ·
                         Sky & air: UV index ▸, Pollen ▸, Golden hour ·
                         Location: Location all the time (only while missing)
        Weather warnings main switch; Source: Warnings from (Automatic / Met Office / MeteoAlarm),
                         Met Office region; MeteoAlarm: Country, Area
        UV index         main switch; Show from UV
        Pollen           main switch; Show from (Moderate / High / Very high, radio group)
      Timers & alarms    Phone timers, Google Home timers ▸, Next alarm ▸
        Google Home timers  main switch; Account (→ Connections › Google Home); Nearby devices
                         (Android 17)
        Next alarm       main switch; Alarm app (radio group)
      Sport              Formula 1 ▸, Football ▸
        Formula 1        main switch; Preview a race; Follow: (Load the grid, while F1 is off and
                         nothing is cached) Drivers, Teams; On the widget:
                         Sessions ▸, Countdown, Live card ▸ (two targets), Results card, Tap opens;
                         Notifications: Alerts ▸
          Sessions       the five session switches
          Live card      main switch; Live card shows (nine checkboxes)
          Alerts         the five alerts; Permissions: notifications, alarms & reminders
        Football         main switch; Your teams (order, short name, remove), Add a team ▸
          Add a team     search; browse leagues; results
      Media → Now playing  main switch; Speakers at home: include; Find them with: Cast, Home
                         Assistant, Nearby devices (Android 17); Leave out: Devices to ignore,
                         Hide paused TVs and speakers after (2-60 min, default 10)
                         (hides a speaker from every source: Cast, Home Assistant and the
                         phone's shared controls; lists speakers seen through shared controls)
      Energy             main switch; Supplier & tariff: Supplier, Tariff, Account (→ Connections);
                         Where you are: Postcode area, Grid carbon (GB); On the card: Prices &
                         window ▸, Electricity used
        Prices & window  Cheapest / greenest window; Price levels: Cheap power below, Peak price from
      Phone & devices    Battery status, Earbuds & watch battery ▸, Flashlight status
        Earbuds & watch battery  main switch; Devices: Watches too; Low battery: nudge, level
    From other apps      Cards from other apps (two targets → Cards API)
  Layout                 "Card + tiles · In order" (the wide layout, then what its tiles show)
    Size and backdrop ↗  (while Origami hosts, glance-settings v1) "Set in Origami", opens
                         Origami's Size and position page; an older Origami: "Set the Glance size
                         in Origami"
    Wide layout          heading with a grey "Inner screen" at its end while Origami hosts; radio
                         rows Wide card / Card + tiles / Dashboard (hosted: grey fit line, Make
                         bigger); with tiles: Tiles show (segmented: In order / Pinned), Pinned
                         cards (Pinned only)
    Header               Date & time ▸
      Date & time        Date: Date, Calendar; Time: Time, Time format (→ Units & formats)
  Size and backdrop ↗    (home row, only while Origami hosts and speaks glance-settings v1)
                         "Height, width, background · Origami", opens Origami's Size and position
  Look and units         "System colours · °C · 24-hour" (colours only while Origami is home; not
                         hosted also the widget's paging and plate: "Taps · no plate · °C · 24-hour")
    Colours              System / Use launcher's colours (radio group; only while Origami is home)
    Formats              Units & formats ▸, Language (opens the phone's per-app language screen)
      Units & formats    Temperature, Distance, Time format: each a radio group, Follow phone
                         (default) / the two units
    Widget               (not hosted) Height (how the placed widgets are drawn, Add when none),
                         Plate (+ opacity), Tile plates (while the plate is off), Text colour
    Moving between cards (not hosted) Paging (segmented: Taps / Swipe), Rotate automatically
                         (+ interval, Taps only)
    Enhanced Glance widget  (hosted, a widget placed too) the Widget and Moving between cards rows
                         in one group with a note; hidden while hosted with no widget placed
  Connections            Home Assistant ▸, Google Home ▸, the Energy supplier's account ▸ (only when
                         the chosen supplier reads one)
    Home Assistant       Server: URL, token, connection; Forget
    Google Home          Account: signed in, or Sign in; Sign out
    Octopus Energy       Account: API key, account number; Forget
  Cards API              main switch "Show cards from other apps" (the Cards row's setting); Setup
                         guide; Posting: open posting, your key (tap to copy), new key, Trusted
                         apps ▸; Examples & testing (copy Home Assistant / Tasker, test card, clear)
    Trusted apps         list (Revoke), Add
  Launcher mode          Smartspacer steps; native API note
  About & troubleshooting  Enhanced Glance: Version, Source code; Updates ▸;
                         Help: Backup & restore ▸, Run setup again; Troubleshooting: Share debug log,
                         Developer options ▸ (only after tapping Version seven times)
    Updates              Update channel (Stable / Nightly), Check for updates (Download and
                         install with progress), What's new, Latest release / Latest nightly build;
                         Automatic: What's new after updates, Check daily, Allow notifications
    Backup & restore     Include keys and sign-ins (off; password), Export settings (save a JSON file),
                         Import settings (preview, password if it has keys, then Restore / Settings only)
    Developer options    Show developer options (first; turn off to hide the page again and go
                         back); Motion: Motion log; Formula 1: F1 live status, F1 replay speeds
                         (Stop while running)
  Search                 every option, with its breadcrumb
```

## Wide layout (Layout page; `SettingsPages.kt` WideLayoutGroup, `widget/wide/`)

From 600 dp wide (`GlanceWide.WIDE_MIN_WIDTH_DP`: an unfolded Fold's inner screen is ~860 dp, its
cover screen ~410 dp) the widget is drawn with one of three layouts; narrower widgets keep the 1-row
and 2-row cards exactly as before. The launcher picks the layout from the update's responsive sizes
itself, so folding and unfolding switch without an update, with the same card in front.

| Setting (key) | Values | Default |
|---|---|---|
| Wide layout (`glance_wide_layout`) | `card` Wide card (A), `tiles` Card + tiles (B), `dashboard` Dashboard (C) | `tiles` |
| Tiles show (`glance_wide_tiles`) | `next` the cards after the one in front, `pinned` the pinned cards first, then the next | `next` |
| Pinned cards (`glance_wide_pinned`) | source class names (Date & weather is `WeatherProvider`) | `WeatherProvider` |
| Tile plates (`glance_wide_plate`) | a soft plate (60% of the plate opacity) behind each tile while the plate is off | on |

- **Wide card**: the 2-row card on the left, the card's detail panel on the right (full size).
- **Card + tiles**: the card with a compact panel (60% of the width), three tiles beside it.
- **Dashboard**: the wide card on top, four tiles under it, from 250 dp tall
  (`GlanceWide.DASHBOARD_MIN_HEIGHT_DP`, about 3 rows; the widget's maxResizeHeight is 400 dp).
  Shorter, it is drawn as Card + tiles.
- Paging moves the card in front; the tiles refill with the cards after it, and the dots count every
  card. A tile opens its card. With **Stack swipe** or **Rotate automatically** the app is never told
  which card is in view, so the tiles show the cards after the front card; the group's note says so.
- With the plate on, the card and every tile get the plate; with it off, only the tiles get their
  soft plate (Tile plates). Tile plates sits under the widget's Plate on Look and units, shown while
  the plate is off (it only draws with Card + tiles or Dashboard).
- The three layouts are radio rows on the Layout page (they were a sheet on Appearance); the
  chosen Dashboard says "Needs the widget about 3 rows tall" when not hosted.
- In search: `wide_layout`, `wide_tiles`, `wide_pinned` (Layout), `wide_plate` (Look and units).
- **Origami hosts** (glance-wide v1): these settings also decide what Origami's wide At a Glance
  shows (layout, tiles, pinned cards). Tile plates is widget-only and follows the rule below.

## While Origami shows the cards (`launcher/OrigamiGlanceHost`, `GlanceHostRule`)

Hosted = Origami is the default home app and its `getHost` (content://dev.dawnofwar911.foldlauncher.glancehost)
answers version 1 with `hosting` on. Re-read on every resume and on Origami's `GLANCE_HOST_CHANGED`.
Stored values never change; only what is shown (Origami's contract, section 3.3).

| Hosted? | Widget placed? | Widget-only options |
|---|---|---|
| no | any | shown as ever (Widget, Moving between cards, Tile plates) |
| yes | none | hidden from Look and units and search (Origami's size and background: the Size and backdrop row) |
| yes | one or more | kept on Look and units, in one group **Enhanced Glance widget** with the note "Only for the Enhanced Glance widget; Origami's At a Glance uses Origami's settings"; search adds "› Enhanced Glance widget" to their breadcrumb |

Widget-only options (search ids): Widget › Height (`widget_height`), Plate (`bold_plate`), Plate
opacity (`plate_opacity`), Text colour (`text_colour`); Moving between cards › Paging (`paging`),
Rotate automatically (`rotate`), Rotate interval (`rotate_interval`); Widget › Tile plates
(`wide_plate`, under Plate). Kept always: Wide layout, Tiles show, Pinned cards, every card setting, Date & time,
units, colours. The health check's "No widget" problem is not raised while hosted.

### Glance settings across both apps (glance-settings v1, `SettingsGlanceHosted.kt`, `launcher/GlanceSettingsRules`)

While Origami hosts and speaks glance-settings v1 (its `getHost` has `hostSettings`), Origami's
Glance & Feed page is the one place to set the Glance: it draws Wide layout and Tiles show from this
app's schema (`GlanceSettingsProvider`) next to its own size and look. This app then shows
Origami's part as one link row and nothing mirrored (settings map, 2 Jan 2027, mocks `eg-home`
and `eg-layout`):

- **Size and backdrop ↗** (named for what it covers; it opens Origami's **Size and position**
  page, Origami 1.0.0: live preview, Height, Width, Placement, Background). On the settings home,
  under Layout, grey line "Height, width, background · Origami"; at the top of Layout, "Set in
  Origami". No values, no screen tags, no paragraph. An older Origami: "Set the Glance size in
  Origami" (its settings) at the top of Layout instead.
- **Layout › Wide layout**: the group heading carries a grey "Inner screen" at its end (no pill).
  While Origami's wide layouts are off (its Width isn't Full width) it is one row, the chosen
  layout with "Needs Full width in Origami", that opens Origami's Size and position page; the
  chosen layout is kept. Otherwise three radio rows (still editable) with Origami's fit marks in
  grey: "Needs N rows on the inner screen", "Needs Full width in Origami", "Needs Full width and N
  rows in Origami", "Resize the Glance on the home screen" (Move anywhere), "Too big for the Glance
  on this screen"; the chosen one also "Showing Card + tiles until then". A layout that would fit a
  bigger Glance has **Make bigger** (a tonal button in the row, origami-core DESIGN.md 4.4):
  Origami (stage E, PR #74) opens its Size and position page with the size it suggests and nothing
  changes until the user applies it there; meanwhile the row's button reads **Finish in Origami**
  (it reopens that page), and once Origami's new size arrives (GLANCE_HOST_CHANGED) and the layout
  fits, it is selected here. If the size changes to one that still doesn't fit, the wait ends and
  nothing is selected. An older Origami confirms in its own dialog and the layout is selected on its
  OK; a plain cancel is a decline and shows nothing. Tiles show and Pinned cards are unchanged.
- Origami's **OPEN_GLANCE_SETTINGS** with section `layout` (its "Content and layout" link), or a
  layout key, opens the Layout page; `header` opens Layout › Date & time; `cards`/`content` Cards;
  `units` Look and units › Units & formats (`GlanceSettingsRules.routeFor`).
- The widget-only options stay hidden (or grouped when a widget is placed), as above.

| Origami | What Enhanced Glance shows while hosted |
|---|---|
| speaks glance-settings v1 | Size and backdrop ↗ (home and Layout) + Wide layout with fit marks and Make bigger |
| glance-wide v1 only (older) | "Set the Glance size in Origami" at the top of Layout; no fit marks, no Make bigger |
| not home / not hosting | standalone: no Size and backdrop row; the widget's size, plate and paging on Look and units; "Origami can draw this Glance on its home screen" under Wide layout when Origami is installed |

Changes made in Origami (setSetting) write the same prefs, so Layout shows them on resume.
- **Charts** (no setting): energy prices and grid carbon show as bars coloured by price band
  (green at or under "Cheap power below", red from "Peak price from", the energy card's settings; carbon: green to
  120 g, red from 200 g) with a dot over now and the cheapest / greenest window underlined; rain as
  bars for the next two hours; UV on the WHO scale; golden hour on a sunrise-to-sunset line; the
  battery level as a ring (red at 15% or under). The full panel shows a day of half hours (48 bars)
  and two figures over them; the compact panel (Card + tiles) shows 12 hours and no figures. Over a
  light wallpaper (dark text) the bands use deeper colours.

## Colours

Default: **System**. The system's Material You tonal palettes (`android:color/system_{accent1,accent2,accent3,neutral1,neutral2}_*`), read through the Context the screen is drawn in and re-read on every configuration change, mapped to Material roles exactly like Origami's `toComposeColorScheme` (`SystemColorScheme.kt`). Origami's accent option "System" does the same, so on System all three apps show identical colours.

Opt-in: **Use launcher's colours** (`glance_colour_source` = `launcher`). The Colours choice appears only while Origami is the default home app (checked on every resume and when Origami broadcasts `COLORS_CHANGED`); otherwise it is hidden and System is used. The stored choice is kept, so it comes back by itself when Origami is home again. Origami publishes its scheme through origami-core `LauncherColors` (provider `dev.dawnofwar911.foldlauncher.colors`, `getScheme`); an Origami that doesn't publish one silently leaves the app on System (no note). Code: `LauncherColorsPayload.kt` (pure decision + payload decoding, JVM tests), `LauncherColorScheme.kt` (reader, Compose scheme).

Where: Look and units › Colours (first group), a radio group: System ("Your wallpaper colours (default)") and Use launcher's colours (the label only, no summary or note). It colours the settings and the F1 standings screen; the widget itself always follows the system colours (its RemoteViews use the system colour resources).

## Reorganisation (30 Dec 2026)

Every option kept its pref key; nothing was removed and nothing needs a migration. Where each one
went (the page tree above has the rest):

| Option (key) | Before | Now |
|---|---|---|
| Preview cards (`glance_preview_until`) | Cards & sources › Try it | Cards › Try it |
| Calendar events, Birthdays | Cards & sources › Calendar & travel | Cards › Calendar & travel › Calendar |
| Leave by (`enable_smartspace_leave_by`) + buffer | switch, buffer inline | Calendar & travel › Getting there (two targets) → Leave by page |
| Morning commute (`enable_smartspace_commute`, `commute_*`) | switch, rows inline | Calendar & travel › Getting there (two targets) → Morning commute page |
| Flights, Wallet passes, Parcels | Calendar & travel | Calendar & travel › Trips & deliveries |
| Weather, Rain soon | Cards & sources › Weather | Cards › Weather & sky › Forecast |
| Weather warnings + source, region, country, area | switch, rows inline | Weather & sky › Warnings (two targets) → Weather warnings page |
| UV index + Show from UV (`uv_threshold`) | switch, slider inline | Weather & sky › Sky & air → UV index page |
| Pollen + Show from (`pollen_level`) | switch, sheet inline | Weather & sky › Sky & air → Pollen page (radio group) |
| Golden hour | Weather | Weather & sky › Sky & air |
| Location all the time | last row of Weather | Weather & sky › Location (own group, while missing) |
| Phone timers | Timers & alarms | Cards › Timers & alarms |
| Google Home timers + Nearby devices | switch, permission inline | Timers & alarms (two targets) → Google Home timers page |
| Next alarm + Alarm app (`smartspace_alarm_app`) | switch, sheet inline | Timers & alarms (two targets) → Next alarm page (radio group) |
| Formula 1 (`enable_smartspace_f1`) and its page | home category, and Cards & sources › Sport | Cards › Sport (two targets) → Formula 1; removed from the home |
| F1 sessions | Formula 1 › Sessions group | Formula 1 › Sessions page |
| F1 live card + Live card shows (`f1_live_card`, `f1_live_fields`) | switch + 9-option sheet | Formula 1 › On the widget (two targets) → Live card page (main switch, checklist) |
| F1 countdown, results card, tap opens | Formula 1 › Cards / When you tap the card | Formula 1 › On the widget |
| F1 alerts + permissions | Formula 1 › Alerts group | Formula 1 › Alerts page |
| Football (`enable_smartspace_football`) and teams | home category, and Cards & sources › Sport | Cards › Sport (two targets) → Football (your teams) → Add a team page; removed from the home |
| Now playing + speakers at home, Cast, Home Assistant, ignored devices | Media, rows inline | Cards › Media opens the Now playing page. Devices to ignore (`smartspace_house_ignored` ids, `smartspace_house_ignored_names` names) applies to every source, by id else by name (case and punctuation ignored), including the phone's shared-controls session for that speaker; one card per playback across sources (NowPlayingDedupe): the card with the most control stands for it (Play/Pause weighted above all other controls together, then Next, Previous, seek, volume, Stop, output, open app; ties by artwork/artist/album/device, then a TV's own report > Cast > Home Assistant > phone) and takes the artwork, album and device it lacks from the others. Hide paused TVs and speakers after (`smartspace_house_idle_minutes`, 2–60, default 10): how long a paused Cast receiver, Home Assistant player or posted TV report (`kind:media`) keeps its card |
| Energy card and its settings | Energy group, rows inline | Cards › Energy opens the Energy page; window and price levels on Prices & window |
| Energy API key, account number, forget | in Energy and in Connections | Connections › Octopus Energy only; Energy has an Account row linking there |
| Battery status, Flashlight status | Phone & apps | Cards › Phone & devices |
| Earbuds & watch battery + watches, nudge, level | switch, rows inline | Phone & devices (two targets) → Earbuds & watch battery page |
| Cards from other apps (`enable_smartspace_app_cards`) | Phone & apps | Cards › From other apps (two targets → Cards API) and the Cards API main switch (same pref) |
| Paging (`glance_widget_paging`) | sheet | Appearance › Moving between cards, segmented Taps / Swipe |
| Colours (`glance_colour_source`) | Appearance, sheet | Appearance › Colours, radio group |
| Date, calendar, time, time format | Appearance › Date & time group | Appearance › Header › Date & time page |
| Home Assistant, Google Home | Connections, groups | Connections › a page each |
| Updates | About › Updates group | About › Updates page |
| Developer options | About, collapsed | About › Developer options page, hidden until Version is tapped seven times |

Renamed: Cards & sources → Cards, Weather → Weather & sky, Phone & apps → Phone & devices, F1's
Cards + When you tap the card → On the widget, the main switches "Show Formula 1" / "Show
football" → "Use Formula 1" / "Use Football".

## Travel mode (`SettingsTravel.kt`, `travel/TravelMode.kt`, `TravelProvider`)

On by default (`enable_smartspace_travel`) because the card shows only away from home. Abroad
means the mobile network's country (`TelephonyManager.networkCountryIso`, no permission) differs
from the home country; with no network country (Wi-Fi only) the time zone's offset differs from
home's. Home (`travel_home_country`, `travel_home_zone`) is detected the first time the card runs:
the SIM's country, else the phone's region; the time zone in use (or the home country's first
zone when already abroad). Editable on the page (country list, that country's zones, Detect home
again). The card: "Spain · £1 = €1.20" with "Home is 1 h behind · 22°C Sunny" (2-row: eyebrow
"Travel · Spain", the rate as headline). Each part has a switch (`travel_show_time`,
`travel_show_rate`, `travel_show_weather`). The time at home is shown as the offset, which never
goes stale, rather than a clock that would need a redraw every minute. Rates: Frankfurter
(`api.frankfurter.app/latest?from=GBP&to=EUR`, ECB reference rates, free, no key), cached a day,
only for the 30 currencies the ECB publishes and when home and local currencies differ. Weather:
the weather card's own Open-Meteo request and cache, in the chosen unit. The debug log hides home.
Logic JVM-tested in `TravelModeTest`.

## Tasks & reminders (`SettingsTasks.kt`, `tasks/GlanceTasks.kt`, `TasksProvider`)

Off by default (`enable_smartspace_tasks`). Reads open tasks due by the end of today (and, with
**Include overdue tasks** (`tasks_overdue`, on), earlier ones not done) through the OpenTasks
contract (`content://<authority>/tasks`, columns `_id`, `title`, `due`, `is_allday`, `status`;
status 2+ is done / cancelled) from Tasks.org (`org.tasks`, authority `org.tasks.opentasks`,
permission `org.tasks.permission.READ_TASKS`) and OpenTasks (`org.dmfs.tasks`, authority
`org.dmfs.tasks`, `org.dmfs.permission.READ_TASKS`). Both permissions are declared, and asked for
from the page's app rows (through `PermissionRequestActivity`) only when the user taps one; the
manifest's `<queries>` names both packages and providers. Google Tasks has no on-device provider
(its API needs a Google Cloud project), so it isn't read; Tasks.org can sync Google Tasks. The card
says "2 overdue · Pay rent" or "3 tasks today · Buy milk" (first task by due time), with the other
count as support, and opens the task app. All-day tasks count on their date in the phone's zone.
Redraws every 15 minutes and at midnight. Logic JVM-tested in `GlanceTasksTest`.

## Language (`SettingsLanguage.kt`, `res/xml/locales_config.xml`)

English plus machine-made German, French, Spanish, Italian, Brazilian Portuguese, Dutch and Polish
(`res/values-{de,fr,es,it,pt-rBR,nl,pl}/strings.xml`, one file per language generated from every
`values/` file; an item whose placeholders didn't survive translation is left out and falls back to
English). Brand and product names, sample names and placeholder-only strings are
`translatable="false"`. `android:localeConfig` lists the languages so Android 13+ offers them in
Settings › System › Languages › App languages. Look and units › Formats › **Language** shows the
language picked there (`LocaleManager.applicationLocales`, "Phone's language" when none) and opens
that screen (`ACTION_APP_LOCALE_SETTINGS`), or the phone's language settings when it isn't there.
Lint treats `MissingTranslation` as a warning, since new strings land in English first.

## Backup & restore (`SettingsBackup.kt`, `backup/`)

Export writes one JSON file through the Storage Access Framework (`CreateDocument`, suggested name
`enhanced-glance-backup-<date>.json`): `{"format":"enhanced-glance-backup","schema":2,
"exportedAt":…,"app":"<version> (<build>)","settings":{"<key>":{"t":"b|i|l|f|s|ss","v":…}},
"secrets":{…}?}`, every stored setting with its type. Left out of `settings`: the app's own
bookkeeping (last location, front card, preview end, onboarding, the F1 migration marker) and any
key that looks like a secret.

**Keys and sign-ins** (energy supplier API key and account, Home Assistant URL and token, Google
Home sign-in, the Cards API key) live in their own Keystore-encrypted stores, never in the settings.
They go in a backup only when **Include keys and sign-ins** (off every time the page opens, not a
saved setting) is on: Export then asks for a password twice (8+ characters) and `backup/SecretBox`
seals them into `"secrets"`: `{"v":1,"kdf":"PBKDF2WithHmacSHA256","iterations":600000,"salt":<16
bytes b64>,"cipher":"AES-256-GCM","nonce":<12 bytes b64>,"data":<ciphertext+tag b64>}`. Salt and
nonce are fresh per export; the KDF parameters and salt are GCM associated data, so changing any
byte fails the tag. Nothing secret is ever written in plain text; password arrays and derived keys
are wiped after use. The Android Keystore keys themselves can't leave the phone, so the backup
carries the values, encrypted under the password, and restore re-encrypts them with the new
phone's Keystore keys.

Import (`OpenDocument`) reads the file, refuses one that isn't a backup or is from a newer schema
(schema 1 files still import), keeps only keys this version has with the same type (others are
listed as skipped), and shows a preview (when exported, how many settings, cards on, football teams,
F1 follows, countdowns, energy supplier, skipped). When the file has a `"secrets"` section the
preview asks for its password: **Restore** opens it (PBKDF2 off the main thread) and, on success,
replaces the settings in one DataStore edit and writes each key or sign-in the file has back into
its store (`OctopusCredentials`, `HomeAssistantCredentials`, `GoogleHomeCredentials`,
`GlanceCardStore.restoreKey`); a wrong password or a changed file says so and leaves the dialog
open, and **Settings only** restores everything else without them. `GlancePrefs.ALL` lists every
setting (`GlanceBackupTest` fails when a new one is missing); logic JVM-tested in
`GlanceBackupTest` and `BackupSecretsTest` (round trip, wrong password, tampered file, schema 1).

## Units & formats (`SettingsUnits.kt`, `units/UnitChoices.kt`, `units/GlanceUnits.kt`)

| Setting | Key | Values | Follow phone means |
|---|---|---|---|
| Temperature | `units_temperature` | `system` (default), `c`, `f` | the phone's regional temperature preference (Android 14+, the locale's `mu` extension) when set, else °F in the US and a few other countries |
| Distance | `units_distance` | `system` (default), `km`, `mi` | miles in the UK, US and the other mile countries, else km |
| Time format | `smartspace_time_format` (Origami's key, was the header's only) | `system` (default), `12_hour_format`, `24_hour_format` | the phone's 12 / 24-hour setting |

Applied everywhere through `GlanceUnits` (updated from the stored settings on every render, by the
app process while it lives, and on the Units page): the weather card asks Open-Meteo for the chosen
unit; every time a card shows (calendar, leave by, commute, flights, F1, football, energy, alarm,
warnings, UV / pollen / golden hour, timers' "until") uses `GlanceUnits.timeFormat`; the header
clock uses the same key. No card shows a distance yet; `GlanceUnits.distance` is ready for one.
The Date & time page's Time format row now opens this page. JVM-tested in `UnitChoicesTest`.

## Countdowns (`SettingsCountdowns.kt`, `countdown/Countdowns.kt`, `CountdownProvider`)

Your own named dates, stored as one JSON list in `user_countdowns` (id, name, ISO date, yearly,
emoji), the card's switch `enable_smartspace_countdowns` (off by default; adding the first
countdown turns it on, so it is only off while the list is empty unless you turn it off) and
`countdown_lead_days` (Show from: 7, 14, 30 (default), 60, 90 or 365 days before). The card shows
the soonest three within the lead time: "12 days to 🏖️ Holiday", "Tomorrow: …", "… is today";
a yearly date rolls to next year (29 February falls on the 28th in other years) and a one-off
date disappears after its day (listed as "passed" in settings). Tap opens the Countdowns page.
In search (countdown, days until, holiday, anniversary…). Shared debug logs hide the list.
Logic JVM-tested in `CountdownsTest`.

## Audit

Every setting before the redesign, and what happened to it. Pref keys of settings that stay are
unchanged.

| Setting (key) | Decision | Why |
|---|---|---|
| Permissions section (notifications, calendar, location, contacts, nearby) | **Move** to the status card | Asked for only when a source that is on needs it, with one-tap Allow; "Allowed" rows were noise |
| Location all the time | **Move** to Cards & sources > Weather | Optional, only matters for weather and rain; offered there while missing |
| Add to home screen button, intro text | **Merge** into the status card | "Add the widget" shows only while no widget is placed |
| Widgets on your home screen (per-id list) | **Merge** into the status card and Appearance > Height | One line ("2 widgets · bold two-row") says the same; ids meant nothing to a user |
| Every source switch (`enable_smartspace_*`) | **Keep**, grouped | Calendar & travel, Timers & alarms, Sport, Media, Home, Weather, Phone & apps |
| Onboarding card switch (`enable_smartspace_onboarding`) | **Remove** (UI) | The card already goes once the settings are opened, so the switch could never matter there; the key stays as the source's enabled pref |
| Most important first (`smartspace_single_line`) | **Remove**, default applied | The ranker picking the front card is the product; off only sorted by raw score. Always on now; the stored value is dropped once (`SettingsCleanupMigration`) |
| Leave-by travel mode (`smartspace_leave_by_mode`) | **Remove** | Driving was the only option and nothing read the value; dropped once by the migration |
| Leave-by buffer | **Move** under the Leave by switch | Shown only while leave-by is on |
| Alarm app | **Keep** under Next alarm | |
| House now playing (include, Cast, Home Assistant, ignored devices, Nearby devices permission) | **Keep** under Now playing | Hint points to Connections when Home Assistant isn't set up |
| Google Home sign-in | **Move** to Connections | An account, not a card; the timers switch says to sign in there when signed out |
| Home Assistant URL, token, status, forget | **Move** to Connections | |
| Octopus API key, account, forget | **Move** to Connections; always shown | Was only visible while the Octopus card was on |
| Octopus cheap / peak thresholds | **Keep** under the Energy switch | Card behaviour, not the account |
| Octopus switch (`enable_smartspace_octopus`) | **Became** the Energy card switch (30 Dec 2026, `cards-energy`) | Same key, so it stays on; supplier and tariff pickers added (`energy_supplier`, `energy_tariff`, `energy_postcode`, `energy_carbon`, `energy_window_hours`, `energy_usage`) |
| Met Office region | **Keep** under the warnings switch | |
| Met Office warnings switch (`enable_smartspace_weather_warnings`) | **Became** "Weather warnings" (30 Dec 2026, `cards-warnings-air`) | Same key; source picker (`weather_warning_source`), MeteoAlarm country / area (`weather_warning_country`, `weather_warning_area`) |
| UV index, Pollen, Golden hour (`enable_smartspace_uv` + `uv_threshold`, `enable_smartspace_pollen` + `pollen_level`, `enable_smartspace_golden_hour`) | **New**, off by default | Location-based cards that show only when relevant |
| Morning commute (`enable_smartspace_commute`, `commute_work_address`, `commute_days`, `commute_arrive_minutes`) | **New** (30 Dec 2026, `cards-commute-battery`), off, no address by default | Under Leave by; reuses its buffer |
| Earbud battery (`enable_smartspace_headphone_battery`) | **Became** "Earbuds & watch battery" | Same key; `device_battery_watch`, `device_battery_low_nudge`, `device_battery_low` added |
| Old single football team (`smartspace_football_team_id`) | **Default removed** | No team until the user picks one; a stored id still carries over |
| Preview cards (`glance_preview_until`) | **Keep**, top of Cards & sources | |
| Plate (`pref_foldGlanceBoldPlate`), plate opacity | **Keep** in Appearance > Widget | |
| Text colour | **Keep** in Appearance > Widget | |
| Widget paging (`glance_widget_paging`) | **Keep** in Appearance > Moving between cards | Stack swipe note is the group's note |
| Rotate cards automatically, interval | **Keep**; shown only with Taps paging | Stack swipe ignores it; the stored value is kept |
| Date, calendar system, time, time format | **Keep** in Appearance > Date & time | At least one of date / time stays on, as before |
| Formula 1 switch + F1 settings page | **Merge** | The page's main switch is Origami's F1 switch (`enable_smartspace_f1`); Cards & sources has the same switch with a link |
| F1 follow, sessions, countdown, live card, live fields, results, alerts, tap | **Keep** on the Formula 1 page | Unchanged keys |
| Preview a race | **Keep**, top of the Formula 1 page | Shown while F1 is on |
| Football switch + teams picker | **Merge** into the Football page | Main switch plus the picker |
| Cards API (guide, open posting, key, new key, copy examples, trusted apps, test card, clear) | **Keep** on its own page, grouped | Posting, then examples & testing |
| Use Origami's key, launcher host key, "Launchers allowed to share their key" | **Removed** (PR #12, before this) | Launcher keys are no longer accepted |
| Use in other launchers (Smartspacer steps) | **Move** to Launcher mode | |
| Troubleshooting: Share debug report, Developer options (F1 replay speeds, status) | **Move** to About & troubleshooting | Developer options stay collapsed |
| Swipe test widget, `import_settings` | Already gone (`eg-tidy`, PR #11) | Nothing left in settings |
