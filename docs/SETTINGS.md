# Settings

The settings app (`SettingsActivity`) after the redesign of 29 Dec 2026 (`eg-settings`). It uses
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
  switches carry Origami's check / cross thumb; a switch row that also opens a page is two targets
  behind a divider (Formula 1, Football); choices open a bottom sheet of radio buttons; multiple
  choices a sheet of checkboxes; sliders show the value beside the name; a page that is one feature
  has Origami's pill-shaped main switch at the top (Formula 1, Football).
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
  title on `surfaceContainerHighest`, where the round button blends into the bar (as in Origami and
  Enhanced Feed); that is the same header, not a second style.
- **Large screens**: at 840 dp wide and up (the unfolded Fold, landscape tablets) the home stays on
  the left (420 dp) and the chosen page opens on the right, with the open category highlighted, as
  Origami does. Top-level pages have no back arrow there. Pages change with the same shared-axis
  slide inside the right pane, and predictive back from a sub-page (Cards & sources > Football)
  shrinks only the right pane; back from a category closes the settings.
- **No search**: Origami's settings have none, and Enhanced Glance's are now short enough to scan.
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
3. **Choose your cards**: the card switches grouped as in Cards & sources, on the same prefs. A
   source this list doesn't know yet (a new provider) still gets a switch under "More".
4. **Your teams** (only while Football or Formula 1 is on): football teams (opens the full Football
   page over the setup) and the F1 follow group (drivers and teams).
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
| Football with no team picked | Football on, no stored team list or team | Open the Football page |
| Google Home timers while signed out | timers on | Open Connections |
| Octopus Energy without an API key | Octopus on | Open Connections |
| No widget | none placed and the home app doesn't show the cards through the launcher API | Add (pin) |

When no widget is placed but the home app holds `READ_GLANCE`, the line says "Shown by your home app".

## What's new (`WhatsNew.kt`)

After an update (versionCode above the last one seen), a bottom sheet shows that build's release
notes once; a fresh install stores its build without a sheet, and an install from before the sheet
existed gets it once. Also in Settings › About › Updates › What's new in this build. The notes are
bundled by CI: build.yml's "Release notes" step lists the titles of the pull requests merged into
main since the previous `glance-nightly` (a pull request build lists its own first), writes them to
`assets/release_notes.txt` and uses them as the nightly release's notes. A local build keeps the
placeholder and never shows the sheet.

## Structure

```
Enhanced Glance (home)
  Health check           every problem with a one-tap fix (permissions, listener, battery,
                         cards not set up, no widget); then "All set · n widgets · bold two-row"
  Cards & sources        "n of m on"
    Try it               Preview cards (every source's sample for two minutes)
    Calendar & travel    Calendar events, Leave by (+ buffer), Morning commute (+ work address, days,
                         arrive by), Flights, Wallet passes, Parcels, Birthdays
    Timers & alarms      Phone timers, Google Home timers (+ Nearby devices on Android 17),
                         Next alarm (+ alarm app)
    Sport                Formula 1 ▸, Football ▸ (switch + page)
    Media                Now playing (+ speakers at home: include, Cast, Home Assistant, ignored devices)
    Energy               Energy card; Supplier (None / other supplier = grid carbon only, Octopus
                         Energy); Tariff (Detect from my account, Agile, Tracker, Go, Intelligent Go,
                         Cosy, Flexible); the supplier's API key, account number, forget (only for a
                         supplier that reads an account); Postcode area (GB); Grid carbon (Automatic /
                         Always / Off, GB only); Cheapest / greenest window; Cheap below, Peak from;
                         Electricity used
    Weather              Weather, Rain soon, Weather warnings (+ Warnings from: Automatic / Met
                         Office / MeteoAlarm; Met Office region; MeteoAlarm country and area),
                         UV index (+ show from UV), Pollen (+ show from level), Golden hour,
                         Location all the time (offered when missing)
    Phone & apps         Battery, Earbuds & watch battery (+ watches too, low battery nudge and its
                         level), Torch, Cards from other apps
  Appearance             "Taps · plate"
    Widget               Height (how the placed widgets are drawn, Add when none), Plate (+ opacity),
                         Text colour
    Moving between cards Widget paging (Taps / Stack swipe), Rotate automatically (+ interval,
                         Taps only)
    Date & time          Date (+ calendar), Time (+ format)
  Formula 1              main switch; Preview a race; Follow; Sessions; Cards; Alerts (+ permissions);
                         When you tap the card
  Football               main switch; your teams (order, short name, remove); search and browse
  Connections            Home Assistant (URL, token, status, forget), Google Home (sign in / out),
                         the Energy supplier's account (API key, account,
                         forget; only when the chosen supplier reads one)
  Cards API              Setup guide; Open posting, your key (tap to copy), new key, Trusted apps ▸;
                         Examples & testing (copy Home Assistant / Tasker, send a test card, clear)
  Launcher mode          Smartspacer steps; native API note
  About & troubleshooting  Version, Run setup again, source code, latest build; Updates (installed
                         build, Check for updates, Download and install with progress, What's new
                         in this build, daily check); Share debug report,
                         Developer options (collapsed: F1 replay speeds, raw status)
```

## Colours

Default: **System**. The system's Material You tonal palettes (`android:color/system_{accent1,accent2,accent3,neutral1,neutral2}_*`), read through the Context the screen is drawn in and re-read on every configuration change, mapped to Material roles exactly like Origami's `toComposeColorScheme` (`SystemColorScheme.kt`). Origami's accent option "System" does the same, so on System all three apps show identical colours.

Opt-in: **Use launcher's colours** (`glance_colour_source` = `launcher`). The Colours choice appears only while Origami is the default home app (checked on every resume and when Origami broadcasts `COLORS_CHANGED`); otherwise it is hidden and System is used. The stored choice is kept, so it comes back by itself when Origami is home again. Origami publishes its scheme through origami-core `LauncherColors` (provider `dev.dawnofwar911.foldlauncher.colors`, `getScheme`); an Origami that doesn't publish one leaves the app on System and the setting says so. Code: `LauncherColorsPayload.kt` (pure decision + payload decoding, JVM tests), `LauncherColorScheme.kt` (reader, Compose scheme).

Where: Appearance › Colours (first group). It colours the settings and the F1 standings screen; the widget itself always follows the system colours (its RemoteViews use the system colour resources).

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
