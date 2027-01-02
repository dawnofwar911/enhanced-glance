# Changelog

All notable changes to Enhanced Glance. Versions follow [Semantic Versioning](https://semver.org/);
every build in between is on the rolling `glance-nightly` pre-release.

## Unreleased

On the `glance-nightly` build until tested; not in a stable release yet.

### Changed
- **Settings split into Layout and Look and units.** A new **Layout** page holds what the Glance
  shows and how it's laid out: the wide layout (Wide card, Card + tiles, Dashboard, now radio rows),
  what the tiles show, Pinned cards and the header's Date & time. **Appearance** is now **Look and
  units**: colours, units, language and this app's own widget. The home lists Layout with its
  choice ("Card + tiles · In order") and Look and units with "System colours · °C · 24-hour".
- **One row for Origami's part while it shows your Glance.** **Size and backdrop** ("Height,
  width, background · Origami", on the home under Layout and at the top of Layout) opens Origami's
  Size and position page; no values are repeated here. On Layout, Wide layout's heading says
  "Inner screen" in grey, a layout that doesn't fit says "Needs 3 rows on the inner screen", and
  its button is **Make bigger**. Origami's "Content and layout" link now opens the Layout page.
  With no widget placed, the status row says **Shown by Origami**.

### Fixed
- **Settings header no longer changes colour when you scroll.** On the unfolded Fold, scrolling
  the right pane turned its title bar and the status bar above it a lighter shade while the left
  pane stayed the page colour. The header now keeps the page's colour on every settings page, on
  one screen and in both panes.
- **The settings home said "no plate" while Origami drew a plate.** It read this app's own widget
  plate; while Origami shows the Glance, Look and units' line now leaves the widget's plate and
  paging out. Wrong translations of "plate" (number plate, dish) fixed.
- **Wide Glance tiles stay in one order.** On a wide Glance (Card + tiles or Dashboard, in the widget
  and in Origami) the tiles list the other cards in one order that swiping never reshuffles: page
  order, or your pinned cards first. Wide › Tiles show's first choice is now "In order".
- **Wide cards are never cut beside their panel.** When a card wouldn't fit beside its detail panel
  (a match card with both crests and the teams), or the panel's figures wouldn't fit their columns,
  the panel is left out and the card gets the room. Charts keep their bars and drop only the
  figures that don't fit.

## 1.2.0 (2 January 2027)

### Changed
- **Settings that don't apply are hidden, not greyed out.** They slide away while the setting they
  depend on (on the same page) is off, keep their value, and come back when it applies again:
  Now playing › Find them with (Cast, Home Assistant) and Devices to ignore while Include other
  devices at home is off; Date & time › Calendar while Date is off; Weather warnings › Met Office
  region while the source is MeteoAlarm, and the MeteoAlarm country and area while it is the Met
  Office; Energy › Prices & window › Price levels with no supplier (None); Earbuds & watch battery ›
  Low battery level while the nudge is off. Plate opacity, Rotate automatically and its interval,
  and Wide › Tiles show / Pinned cards now slide in and out the same way. Settings search no longer
  offers a row that is hidden on its page. With Home Assistant not set up, tapping its row under
  Find them with opens Connections › Home Assistant.
- **Short choices never cut their labels short.** Shorter labels for Moving between cards (Taps /
  Swipe), Tiles show and Update channel in every language (with wrong translations fixed, such as
  "Écurie" for Stable), and when a label still wouldn't fit (a narrow screen, a large font, a long
  translation) the row becomes a list choice instead. Update channel's grey line no longer names
  the options the buttons already show.
- **Short choices look like Origami's.** Two- and three-way choices (Appearance › Moving between
  cards, Wide › Tiles show, Updates › Update channel) are a filled, connected button row instead of
  outlined segmented buttons: the chosen one is filled in the accent with its tick, the others
  tonal. TalkBack still reads each as a radio button with its selected state.
- **Buttons follow the shared design language.** Make Glance bigger and Finish in Origami (Set in
  Origami) are tonal buttons instead of outlined ones, and Cancel in the Updates sheet and in
  multi-choice sheets is a text button next to the filled one. Enhanced Glance now links the design
  document it shares with Origami and Enhanced Feed (`docs/DESIGN.md`).
- **Wide Glance uses its space (Origami, unfolded).** Enhanced Glance now tells Origami how much
  each card's detail panel can hold from the Glance's real size instead of fixed amounts: a
  full-width Glance gets as many forecast hours, figures and chart bars as its width holds (9 hours
  rather than 7 in Wide card), and a tall one as many rows as its height holds (up to 8 rather than
  4 or 5). A 1-row Card + tiles Glance gets 2 tiles instead of 3 squeezed ones.
- **Fuller panels**: the forecast shows up to 12 hours (everything fetched) with today's conditions
  and high / low above it where the Glance is tall enough; F1's live card shows the weekend's
  sessions and the top 3 of the standings until live timing has cars (it was empty), and the
  countdown lists the top 3 rather than only the leader; lists (F1 order, standings, results) carry
  up to 8 rows and countdowns up to 4, each layout showing what fits; Travel's home time shows the
  clock at home (the card already says how far behind it is); football shows the competition.
- **Preview cards**: fuller samples for the wide layouts (four different tasks, Travel with the
  weather, F1 live with a panel, the forecast across 12 hours).

### Fixed
- **Preview cards in Origami no longer flash an empty Glance between samples.** The preview used to
  re-order every card every 4 seconds, so Origami rebuilt them all each time; launchers now get the
  samples in one fixed order for the whole preview and page through them with their own swipe (the
  Enhanced Glance widget still cycles them).

### Internal
- **CI builds only what can reach the app.** A pull request or push that changes only docs
  (docs/, Markdown, LICENSE/NOTICE, issue templates; an allow-list, anything else builds) passes in seconds without building, and one
  that changes only tests runs the unit tests without building an APK; neither publishes a new
  `glance-nightly`. Everything else builds as before (docs/PLAN.md "CI: what builds").
- **Tests: edit before you add.** The test suite follows the testing rules shared with Origami and
  Enhanced Feed (origami-core TESTING.md; linked from the README and docs/PLAN.md) and was audited
  against them (docs/TESTS_AUDIT.md): 636 tests in 87 files became 613 in 85 with nothing left
  unchecked. The Wallet, parcel and Now Playing cases run from their JSON tables, timer parsing tests
  sit with the class they test, and single checks moved to their class's file.

## 1.1.3 (1 January 2027)

### Fixed
- **The Updates sheet rises once.** About › Updates › Download and install used to open the sheet
  short with "Loading the changes…", then jump up (and overshoot) when the list arrived. The row now
  says **Checking what's new…** while it fetches (at most 3 seconds), and the sheet opens already
  filled, straight to its final height. If GitHub is slower than that, it opens with the release
  notes and says so; the list is kept when it comes, so opening again is instant. The sheet after an
  update is fetched first the same way.

## 1.1.2 (1 January 2027)

### Added
- **Stop a finished timer from the Glance**: when a phone timer has finished and is ringing in
  Samsung Clock, Google Clock, the AOSP clock or another clock app Enhanced Glance reads, the timer
  card now says **Time's up** with when it ended ("Ended 14:02") and a **Stop** button (in bold) that
  stops it, using the clock app's own notification button, plus **+1:00** or **Restart** when the
  clock app offers one. A running timer gets **Pause** and **Cancel**, a paused one **Resume** and
  **Cancel**, where the clock app has them (Google and AOSP Clock offer Pause and +1:00). A clock
  app with no buttons keeps the old behaviour: tapping the card opens it. Works in the widget and
  when Origami hosts the Glance. The debug report's Phone timers section lists each timer
  notification's buttons. The new words in German, French, Spanish, Italian, Brazilian Portuguese,
  Dutch and Polish are machine translations (corrections welcome).
- **Stop a ringing Samsung timer**: a finished Samsung Clock timer now shows **Stop** on the card
  (it showed "Time's up" with no buttons on nightly 235). A timer is recognised as ringing from more
  signs (a full-screen or insistent alert, an alert channel, Dismiss / Stop / Close buttons, even in
  the notification's own layout, or the same notification turning from running to finished), while
  alarms (Snooze, alarm channel or wording) are still left alone. When the clock app's notification
  has no button that stops it, Stop uses the button drawn in its layout or dismisses it as a swipe
  would; failing both, the card offers **Open** (the clock app's ringing screen). The debug report's
  Phone timers section now keeps the last 20 clock-app notification events and how each was read.

### Changed
- **Readable Updates sheet** (after an update, and About › Updates before **Download update**): it
  no longer lists raw commits ("Merge pull request #54 from …", "Release 1.1.1", each branch commit
  again). Going to or installing a **stable release** now shows the **release notes** of each stable
  release between your build and the new one, newest first, as written for the release: headings,
  bullets and bold, without the "Enhanced Glance 1.1.1." line (tap one to open it on GitHub). On
  **Nightly**, each merged pull request is one card titled with the pull request's title, with "#54 •
  <commit> • <age>" under it (tap to open the pull request); a pull request's own branch commits
  and version bumps ("Release 1.1.1") are left out (a build that only bumps the version says
  "Nothing to list"), and a change made straight on main shows its first line. What's new draws bold
  too. When GitHub can't be reached the sheet still shows the release notes, with a line saying why.
  The new lines in German, French, Spanish, Italian, Brazilian Portuguese,
  Dutch and Polish are machine translations (corrections welcome).
- **Developer options tidied**: **Show developer options** is now the first switch on the Developer
  options page, so it's obvious how to hide it again; turning it off goes back to About &
  troubleshooting and the next unlock needs seven fresh taps on **Version**. Troubleshooting keeps
  only what anyone may need (**Share debug log**); every developer-only tool (motion log, F1 replay
  speeds and live status) is on the Developer options page. The page's summary now mentions the
  motion log (all 8 languages, the 7 translations machine-translated).

## 1.1.1 (1 January 2027)

### Changed
- **Developer options are hidden until you ask for them**, as in Enhanced Feed: tap About &
  troubleshooting › **Version** seven times quickly to show Developer options in Troubleshooting
  (the last few taps say how many are left, and the count keeps up with fast taps). **Show developer
  options** on the page hides it again. It starts hidden on existing installs too; it only holds
  testing tools (motion log, F1 replay speeds and live status), and **Preview a race** stays in the
  F1 settings. While hidden, settings search doesn't list it. The new lines in German, French,
  Spanish, Italian, Brazilian Portuguese, Dutch and Polish are machine translations (corrections welcome).

### Fixed
- **Formula 1 results never linger**: a race, sprint or qualifying results card now shows for at
  most 7 days after the session, for every race, then stays hidden until the next countdown or
  session card applies (the 1 / 3 / 12 h setting is unchanged; a larger stored value, say from an
  old backup, is capped). Between seasons, when Jolpica has no results for the new season yet and
  answers 404, that's treated as no data: no results card, no error, and the other F1 cards carry on.
- **After a nightly update, the Updates sheet instead of the old release notes**: a nightly no longer
  opens the old What's new sheet of release notes. A nightly now opens only the **Updates** sheet, once: the commits from the
  build you last had to the one now installed ("Build #221 → #222"), newest first, with **Done** to
  close it (this build's notes show instead when GitHub can't list the commits, with a line saying
  why). A stable release opens its release notes only when they're new to you. Neither comes back
  for the same build. About › Updates › What's new still shows this build's notes whenever you like.
  The new line and the reworded "Show what's new after updates" in German, French, Spanish, Italian,
  Brazilian Portuguese, Dutch and Polish are machine translations (corrections welcome).
- **Nightly version name**: nightly builds are now named after the latest stable release
  ("1.1.0-abc1234" in About › Version), not "1.0.0-abc1234". Updates are unaffected.

## 1.1.0 (1 January 2027)

### Updates sheet: what changed since your build
- **About › Updates › Download and install** now opens an **Updates** sheet first, like Origami's:
  "Build #390 → #394" (or "1.0.0 → 1.1.0" between stable releases), then a card for every commit
  between your build and the new one, newest first, merges included: the commit title, "by
  <author> • <short commit> • <age>" and its first body line in grey. Tap a card to open the commit
  on GitHub. **Cancel** or **Download update** (download, checks and install are unchanged).
- The list comes from GitHub's public compare API (no account): your build's commit against the
  offered nightly's, or release tags on the Stable channel. It is cached, so opening the sheet again
  costs nothing. When GitHub's limit is reached, you're offline or it's a build of your own, the
  sheet shows the build numbers and the release notes instead, with a line saying why.
- The sheet's new text in German, French, Spanish, Italian, Brazilian Portuguese, Dutch and Polish
  is a machine translation (corrections welcome).

### New
- **What's on the TV**: a TV's own report, posted by Home Assistant with `kind:media` (cards API,
  "A TV's Now Playing card"), shows as a Now Playing card: the app (Netflix, YouTube, Live TV),
  the title when the TV says, the input, "on <TV>". Native TV apps and live TV never reach the
  phone's media controls, so this is the only way they show. It joins the other Now Playing
  sources (the same playback is still one card, the one with the most control), and it decides
  what else may show for that TV: off hides every card for it, the home screen hides anything not
  playing, and an app on screen hides a paused session of another app (a podcast Spotify Connect
  left on the TV's Cast receiver). A tap opens the card's link, else Google TV or Google Home
  (both have a TV remote). The cards API doc has a generic Home Assistant automation.
- **Stale sessions left out**: a Cast receiver's media found already paused when Enhanced Glance
  connects no longer shows as if just paused (it used to come back for 10 minutes after every
  reconnect); paused Cast and Home Assistant players at volume 0 or muted show nothing; a phone
  session for another device that is paused at volume 0, or "playing" with no position update for
  the idle time while not moving or at volume 0, is left out. New setting **Now playing › Hide
  paused TVs and speakers after** (10 minutes by default, 2 to 60) sets how long a paused TV or
  speaker keeps its card. The phone's own Now Playing card is unchanged.
- **The widget looks like Origami's Glance**: on a home screen that isn't Origami (One UI Home,
  Pixel Launcher and others) the widget now matches the Glance Origami draws, as far as a widget
  can. With the plate on there is one plate behind everything, in the system's neutral tone with
  a light frost edge (a widget can't blur the wallpaper behind it, so it isn't real frosted glass);
  in the wide layouts it spans the card and the tiles, and the tiles and the panel's boxes are a
  light tint on it rather than plates of their own. The page dots sit inside the plate at its
  bottom-left, in line with the text. Card + tiles and Dashboard use Origami's proportions and
  gaps, and Dashboard's tiles now look like Card + tiles' (icon, title, line under it). The tiles
  and the detail panel now change with the card in every paging mode: tap paging fades the whole
  page, auto-rotate flips it, and Stack swipe swipes the card and its tiles together. Tile lines
  are fitted to the tile's width like the card's, so they no longer end in "…" mid-word. Launchers
  that draw the cards themselves (Origami) are unchanged.
- **Subtitles that fit without "…"**: a card's second line is now built from whole pieces that
  each say how important they are, and the widget fits it to its real width by dropping the least
  important pieces or using a shorter form, never by cutting a word. Times are shorter too
  ("Fri 3 am" rather than "Fri 3:00 am" in the 12-hour clock), and long details move to the wide
  detail panel. The morning commute reads "1 h 6 min to work · dark till 8:05" (the address is in
  the panel), a weather warning keeps "Snow from Fri 3 am" and drops the region when room is short,
  and calendar, leave-by, flight, alarm, energy, parcel, tasks and travel cards do the same. Launchers
  get the pieces too (`subtitleParts` / `supportParts`, launcher API section 4) so Origami can fit
  them to its own Glance; the plain subtitle they already read comes pre-fitted for a narrow Glance.
- **One place for the Glance's settings while Origami shows it**: with a matching Origami, its
  Glance & Feed page shows Enhanced Glance's Wide layout and Tiles show next to the Glance's size
  and look, and changing them there changes them here. Enhanced Glance's Appearance shows Origami's
  part (height, width, placement, plate, wide layouts, with the screens each applies to) read-only
  with **Change in Origami**. A wide layout that doesn't fit the Glance says what it needs ("Needs 3
  rows in Origami (both screens) · Showing Card + tiles until then") with **Make Glance bigger**,
  which asks Origami; Origami always confirms first. Without Origami, or with an older Origami,
  the settings work as before.
- **Origami's wide At a Glance**: on an unfolded Fold (or any screen at least 600 dp wide) Origami
  can now draw Enhanced Glance's cards across the home screen. Enhanced Glance still decides what
  shows (which cards, their order, the wide layout, pinned or next tiles, each card's detail panel
  and chart); Origami decides where and how big. Needs Origami's **Full width when unfolded**
  (At a Glance › Enhanced Glance). Launcher API 2 (origami-core 0.3.0).
- **Settings while Origami shows your cards**: the widget-only options (height, plate, plate
  opacity, text colour, paging, rotation, tile plates) are hidden from Appearance and search while
  Origami draws the cards and no Enhanced Glance widget is placed, and the health check no longer
  asks you to add a widget. With a widget placed as well they stay, grouped under **Enhanced Glance
  widget**. Your values are kept either way.

- **Wide layouts** (Appearance › Wide screens): from 600 dp wide, such as an unfolded Fold's inner
  screen or a tablet, the widget uses the extra width. **Wide card** shows one card at a time
  with a detail panel beside it; **Card + tiles** (the default) shows the card with a compact panel
  and the next three cards as tiles; **Dashboard** shows the wide card over four tiles once the
  widget is about 3 rows tall (the widget can now be stretched to 400 dp). Tiles show the next
  cards or the cards you pin first; tapping a tile opens that card. Folding and unfolding switch
  layouts at once with the same card in front, and narrow widgets and the cover screen don't change.
  The tiles get a soft plate of their own while the plate is off (**Tile plates**, on by default).
  With Stack swipe or automatic rotation the tiles show the cards after the front card.

- **Detail panels** on the wide card: the next hours of the forecast, the rest of today's agenda,
  every running timer, drive and arrival times, flight times and gate, a pass's gate, seat and
  boarding time, a parcel's progress, battery, earbuds and watch levels, energy prices and grid
  carbon (now, the cheapest or greenest window), weather warning times, the heaviest rain, UV and
  pollen levels, golden hour, the F1 weekend's sessions, live top five and standings, football
  fixtures and scores, upcoming birthdays, your countdowns, travel money, time and weather, your
  tasks, other players at home and when a posted card goes. The golden hour card no longer draws
  as the date card.

- **Charts on the wide card**: energy prices (Agile and other half-hourly tariffs) and grid
  carbon as coloured bars from now on, with now marked and the cheapest or greenest window
  underlined; the next two hours of rain as bars; where today's UV peak sits on the UV scale;
  golden hour on a line from sunrise to sunset; the battery level as a ring beside its figures.

- **Countdowns** (Cards › Calendar & travel › Countdowns): add your own named dates, once or
  every year, with an optional emoji; the card shows "12 days to Holiday" from a lead time you
  choose (30 days by default) and "Holiday is today" on the day. Off until you add the first one.
  Birthdays stay their own card.

- **Units & formats** (Appearance › Units & formats): temperature °C / °F, distance km / mi and
  the 12 / 24-hour clock, each following the phone by default, used on every card (the weather,
  every time shown on a card and the header clock).

- **Backup & restore** (About & troubleshooting › Backup & restore): export every setting, card
  choice, football team, F1 follow, countdown and energy supplier choice to a JSON file anywhere
  the phone can save, and import one with a preview and a confirmation. Keys and sign-ins are left
  out unless you turn on **Include keys and sign-ins**: then the energy API key, Home Assistant
  token, Google Home sign-in and Cards API key go in too, encrypted with a password you choose
  (AES-256-GCM, key from PBKDF2-HMAC-SHA256), never in plain text. Importing such a file asks for
  the password; a wrong one says so and you can still restore only the settings. Older backups
  still import.

- **Travel mode** (Cards › Calendar & travel › Travel mode): a card that appears only while
  you're in another country, with how far ahead or behind home is, the exchange rate from your
  home currency (European Central Bank rates via Frankfurter, free, checked daily) and the local
  weather. Home is detected on first use and can be changed. On by default; nothing shows at home.

- **Tasks & reminders** (Cards › Calendar & travel › Tasks & reminders): tasks due today, and
  overdue ones (can be turned off), from Tasks.org (which can also sync Google Tasks) and
  OpenTasks; tap the card to open the app. Each app asks for permission to read its tasks from the
  settings page. Off by default.

- **Translations**: German, French, Spanish, Italian, Brazilian Portuguese, Dutch and Polish,
  machine-made (corrections welcome, see the README). On Android 13+ pick the app's language on its
  own in the phone's settings, or from Appearance › Language; otherwise it follows the phone.

### Changed
- **Make Glance bigger with Origami's new Size and position page**: with an Origami that has its
  redesigned settings, **Make Glance bigger** opens Origami's **Size and position** page with the
  size the layout needs, instead of a yes / no dialog. Enhanced Glance no longer treats that as
  "no": the button reads **Finish in Origami** (tap it to go back there), and once you apply the new
  size in Origami the layout you picked is chosen by itself. If you apply a size that still doesn't
  fit, nothing is chosen. The link to Origami in Appearance now reads **Size and position · Set in
  Origami · Open**, and every row in **Set in Origami** opens that page. Origami no longer has a
  separate wide layouts switch (Full width turns them on), so a layout that needs it now says
  **Set Width to Full width in Origami**. The new texts in German, French, Spanish, Italian,
  Brazilian Portuguese, Dutch and Polish are machine translations (corrections welcome).

### Under the hood
- origami-core 0.4.0: the Glance settings shared with Origami now come from origami-core itself
  (its glance-settings v1 names and test fixtures) instead of a copy in this app; no behaviour change.
- origami-core 0.3.1 (fixtures only: the glance-wide v1 fixtures use generic place names; no
  protocol or behaviour change).

### Fixes (1.0.1)
- **Timer countdown in step with the phone**: a running timer on the card read a second behind
  Samsung Clock's own countdown (12:39 on the card while the Now Bar and heads-up said 12:38). The
  card rounded the time left up; Android's countdowns round down. It now shows the same second as
  Samsung Clock, Google Clock and the widget's own ticking countdowns at every moment, and the last
  second reads 0:00 as it does on the phone. Reading a timer's end from a clock app's views no
  longer takes the clock before building them, which could put the end a fraction early. In
  Origami, the card's ticking digits are drawn by Origami, which needs the same change on its side.
- **Paused Samsung Clock timers say Paused**: a paused Samsung Clock timer (One UI 9) showed
  "Timer · Running". Its buttons said it was paused, but once paused One UI resets the chip's
  chronometer and no text holds the time, so the card fell through to "Running". A timer whose
  buttons say it's paused now never shows as Running: the card shows the time left, standing
  still, with "Paused" where a running timer says "until 9:29 pm". The time left comes from, in
  order: the timer's end remembered while it was running (end less when the pause was first seen,
  kept in the app's private storage so a restart keeps it), the time shown in the chip's own view
  ("12:49"; there a bare m:ss is the time left, unlike Samsung's notification texts, which hold an
  end clock time), a stopped chip chronometer, a worded duration in One UI's info text. With none
  of those it says "Timer · Paused" with no time. Resuming counts down from the live chronometer
  as before. Google Clock (MetricStyle) and AOSP Clock ("4:32" in the text) paused timers are read
  as before. The debug report's timer lines say which source gave a paused time (never the text).
- **Samsung Clock timers, second try**: the last fix still showed "Timer · Running" on One UI 9
  because One UI's live-notification extras (Now Bar, status bar chip) were looked up without
  their `android.` prefix (`android.ongoingActivityNoti.*`), so none was ever found. They are now
  matched with or without it, and the card also reads, in order: Samsung's chronometer base
  (`android.ongoingActivityChronometerBase` with its countdown and started flags), a chronometer in
  any RemoteViews anywhere in the extras (nested bundles included) or in the public version, a key
  naming an end time or the time left, Android 16's short critical text or the chip text when it
  is a time ("4:32", "5 min"), and a worded duration in One UI's info texts. As a last try, a
  running clock timer (its buttons offer Pause) whose texts, its group's or its public version's
  give its length ("10 min") counts down from when it was first seen. Otherwise it still says
  Running, and a tap still opens the app that posted it. The debug report's "== Phone timers =="
  section now lists, for a clock app's notification, every extras key with its value's type
  (nested bundles too, times as seconds from now, never a text), its views, its Android 16
  promotion fields and its public version, so where the time is can be seen.
- **Samsung Clock timers count down again**: a Samsung Clock timer (One UI 9, including one a
  voice assistant set) showed only "Timer · Running" because its time left lives in the Now Bar
  chip's views, which can't always be built in another app. The phone timers card now also reads
  the chip's chronometer straight from its parcel, accepts a chronometer counting down to a time
  in the future even when it isn't flagged as a countdown, and takes a clock timer's `when` in the
  next day as its end, so the card shows the live countdown ("8:52 left") and its label if set.
  A stopped chronometer reads as paused. Google Clock and AOSP Clock are read as before, and a tap
  still opens the app that posted the timer. One UI's own texts aren't read as a time left (they
  hold the end clock time, "7:58 am", which would read as minutes).
- **Debug report: phone timer lines** ("== Phone timers =="): each notification the timers card
  looks at, with its package, category, chronometer flags, `when` and chronometer bases as times
  from now, which One UI extras it carries, whether a text holds an m:ss time (yes / no, never the
  text), how it was read (inflated chip, parcel scan, `when`, text) and the result.
- **The date card keeps its weather on the move**: driving (or anywhere away from the last place
  the weather was fetched for), the date card could show just the date. The weather was looked up
  for the exact square kilometre the phone was last in, so on the move every redraw landed on a
  place it had no forecast for, a redraw can't use the network, and the temperature quietly went
  blank until the next refresh happened to run in the same spot. Now the last good reading is kept
  with the place it's for and stays on the card (up to 3 hours) until a newer one arrives; the
  weather is only looked up again once you're more than 3 km from that place, and then a refresh
  is asked for at once (retrying with a growing wait if the connection fails) instead of waiting
  for the next periodic one. A refresh also asks Android for a current location when the last
  known one is more than 10 minutes old. The debug report has a new **Weather and location**
  section: where the location came from, how old it was, how far you'd moved (rounded), whether
  the forecast was fetched, cached or failed, and what the card showed (never coordinates or
  places).
- **Changing the Glance's layout from Origami no longer gets stuck**: Origami's Glance & Feed page
  now always gets an answer from Enhanced Glance in well under a second. The change is taken at
  once; saving it and redrawing the widget and Origami's cards happen a moment later in the
  background (once, half a second after the last change), instead of while Origami waits. Before,
  a slow save could make Origami say "Enhanced Glance didn't take the change".
- **No more "frosted on frosted" on Origami's wide Glance**: while Origami shows your cards with
  its plate on (frosted or not), Origami's plate is the only backing behind them and its small cards
  the only frosted glass. Enhanced Glance sends Origami no plate, blur or tint of its own (it never
  did; this is now a checked rule). Enhanced Glance's own widget keeps its Plate and Tile plates
  settings as before.
- **Debug report**: a new "Glance settings (Origami)" section lists whether Origami is hosting the
  cards, Origami's plate and frosted glass, whose backing is drawn, the current layout and its
  revision, and the last 80 GlanceSettings events: each call from Origami (what it asked, how long
  the answer took, the result and revision), any app that was turned away and why, the work done
  in the background, and each "settings changed" message sent to Origami. The events are kept
  across restarts of the app and hold no personal data (app names and setting values only).
- Wide layouts (the widget's **Wide card**, **Card + tiles** and **Dashboard**, and Origami's wide
  At a Glance): a card's detail panel no longer repeats what the card beside it already says. Any
  line, figure, pill or caption whose text is the card's title, subtitle, headline or support line
  (or part of them, ignoring case and punctuation) is left out, for every card type, and a panel
  with nothing new left is not shown, so the card takes the space. Forecast hours, parcel steps and
  chart bars are kept as they are.
- Weather warnings' wide panel shows what the card can't: the start time only when the card
  doesn't say it, the end time, the local areas covered (Met Office: the councils listed in the
  warning, such as "Buckinghamshire, Oxfordshire"; MeteoAlarm: the warning's area) and who issued
  it (Met Office or MeteoAlarm), instead of repeating the region and "Yellow warning · Snow".
- Settings: About › Updates › Update channel's Stable / Nightly buttons now sit below the row's
  summary instead of drawing over it.
- Formula 1: the settings page no longer fetches the standings while Formula 1 is off; tap
  **Load the grid** to pick drivers and teams before turning it on.
- Football with no team picked shows a **Pick a team** card that opens Add a team.
- Faster widget updates and settings start on first use: a baseline profile is now installed
  with the app.
- **Share debug log** (About › Troubleshooting) bundles the app version, device, settings and
  recent log in one file, with keys, tokens, accounts, addresses and places left out.
- Phone timers now come from any clock app (and other apps' alarm, stopwatch or timer
  notifications), not only Samsung, Google and AOSP Clock.
- Now playing: **Devices to ignore** now hides a speaker everywhere, not only its Google Cast
  card. The phone's own "Shared controls" card for a speaker (the remote-control session Android
  and Google Play services post when something plays on it, e.g. "Relaxing Sounds — Kitchen
  speaker" with Pause / Next) is left out too, as is a Home Assistant player with the same name.
  Devices are matched by Cast id or entity id, else by name (ignoring case and punctuation), and
  speakers seen only through shared controls can now be picked in the list.
- Now playing never shows two cards for the same playback: cards for the same device, or the
  same track, from the phone, Cast and Home Assistant become one.
- Now playing: when several sources show the same playback, the card that gives the most control
  now stands for it: Play / Pause counts most, then each of Next, Previous, seeking, volume, Stop,
  choosing the output and opening an app. A tie goes to the card with more to show (artwork,
  artist, album, device), then to Cast, Home Assistant and the phone in that order. The kept card
  also takes the artwork, album and "on <device>" it was missing from the others, keeping its own
  buttons.

## 1.0.0 (30 December 2026)

The first stable release: a Pixel-style At a Glance widget for any launcher, Samsung One UI
included, and the At a Glance provider for the Origami launcher.

### Widget
- Swipeable cards: one row, or the bold two-row style when the widget is taller; page through up to
  eight cards by tapping either side or a dot; optional auto-rotate; background plate and text
  colour that follow the wallpaper.
- Colours: the system palette by default, or the launcher's colours while Origami is the home app.

### Cards
- **Calendar & travel**: event countdowns, leave-by times with free place lookup and OSRM driving
  routes, a morning commute card to your work address, flights, Wallet passes and parcels.
- **Weather & sky**: weather on the date card, rain soon, weather warnings (Met Office in the UK,
  MeteoAlarm across Europe), and UV index, pollen and golden hour on the days they matter.
- **Timers & alarms**: next alarm (Sleep as Android, Google and Samsung Clock), phone and Google Home
  speaker timers.
- **Energy**: Great Britain's greenest grid times and high-carbon warnings, plus Octopus Energy
  (Agile, Tracker, Go / Intelligent Go, Saving Sessions, usage) with your own API key.
- **Sport**: the F1 live tracker (countdowns, a live card, results, alerts, standings, and a
  Preview a race replay) and football teams with live scores.
- **Now playing** on the phone, Cast devices and Home Assistant, with media buttons.
- **Phone & devices**: earbuds and watch battery with a low-battery nudge, torch, phone battery,
  birthdays.
- Cards posted by other apps through the Cards API (GLANCE_POST), and launcher mode (native
  launcher API, Smartspacer).

### Settings
- First-run setup and a health check on the settings home with one-tap fixes.
- Settings reorganised: a page per category and per card, each card with its own main switch,
  search over every option with breadcrumbs, two panes on an unfolded Fold, predictive back.
- In-app updates (About › Updates) with an **Update channel**: Stable (the default; `v*` releases)
  or Nightly (`glance-nightly`), compared by build number and never offering a downgrade; a daily
  check with a notification, and What's new after each update.

### Install
- Sideload `EnhancedGlance-1.0.0.apk` from the v1.0.0 release (Android 12 or later; allow "Install
  unknown apps" once). It is signed with APK Signature Scheme v3 key rotation to the
  `glance-release` key and installs over earlier builds, nightlies included.

### Known limitations
- The F1 live card hasn't been tested during a live session yet; that waits for the 2027 season
  (Preview a race replays a real race through it).
- Pollen covers Europe only; weather warnings cover the UK and the MeteoAlarm countries.
- Many Wear OS watches report their battery only to their companion app, so they show no level.
- A widget can't animate rolling digits or darken a crest against the wallpaper.
