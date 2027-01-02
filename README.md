# Enhanced Glance

A Pixel-style At a Glance widget for any launcher, Samsung One UI included: contextual cards
(calendar, alarms, timers, rain, flights, parcels, football, F1, now playing and more) on a resizable
home-screen widget, one row or the bold two-row style when you make it taller. It is also the At a
Glance provider for the Origami launcher, and the single source of truth for Glance behaviour; what it
shares with launchers is in [docs/CONTRACT.md](docs/CONTRACT.md).

Status: **1.0.0**, the first stable release (30 Dec 2026). What changed: [CHANGELOG.md](CHANGELOG.md);
how it is built: [docs/PLAN.md](docs/PLAN.md).

Design language (shared with Origami and Enhanced Feed; read before any UI work):
[docs/DESIGN.md](docs/DESIGN.md).

Tests (shared rules with Origami and Enhanced Feed, **Tests: edit before you add**; read before
adding a test): origami-core
[TESTING.md](https://github.com/dawnofwar911/origami-core/blob/main/TESTING.md). This repo's audit
against them: [docs/TESTS_AUDIT.md](docs/TESTS_AUDIT.md).

## Features

- Calendar countdowns, next alarm (Sleep as Android, Google and Samsung Clock), weather and rain soon
- Phone and Google Home speaker timers, now playing (phone, Cast and Home Assistant, with buttons)
- Flights, Wallet passes, parcels, earbuds & watch battery (with a low-battery nudge), torch, battery
- Football teams (live scores), birthdays, leave-by for calendar events and a morning commute
  card for your work address (free geocoding and OSRM routing)
- **Energy**: Great Britain's greenest grid times and high-carbon warnings (free Carbon Intensity
  API, no account), and optionally your supplier: Octopus Energy (your own API key) for Agile
  cheapest slots, Tracker prices, Go / Intelligent Go off-peak windows, Saving Sessions and usage
- Weather warnings (Met Office in the UK, MeteoAlarm across Europe), UV index and pollen on the days
  they're high, golden hour before sunset (Open-Meteo)
- **F1 live tracker**: a countdown to the sessions you choose, a live card during them (leader and
  gap, your drivers' positions and gaps, lap, safety car / VSC / red flag, fastest lap, places
  gained, pit stops, race control; you pick), a results card afterwards, alerts (session start,
  red flag / safety car, your drivers overtaking or retiring, final result) and a standings
  screen. Live data from F1 live timing, OpenF1 as the fallback, schedule and standings from
  Jolpica. Follows only while a session is live. **Preview a race** (Settings → Formula 1) plays the 2026
  Abu Dhabi race through the real card in about two minutes, labelled Replay.
- Cards posted by other apps (GLANCE_POST, with this app's own key; see
  [docs/GLANCE_API.md](docs/GLANCE_API.md)), and launcher mode (native API, Smartspacer)

**Install**: download `EnhancedGlance-1.0.0.apk` from the
[v1.0.0 release](https://github.com/dawnofwar911/enhanced-glance/releases/tag/v1.0.0) (or the
[latest release](https://github.com/dawnofwar911/enhanced-glance/releases/latest)) on your phone,
allow your browser or file manager to "Install unknown apps" when Android asks, install it, then add
the widget from your launcher's widget list (Android 12 or later). It installs over any earlier
Enhanced Glance build, nightlies included.

**Updates**: Settings › About & troubleshooting › Updates. **Update channel** picks where updates come
from: **Stable** (the default; the latest `v*` release, like v1.0.0) or **Nightly** (the rolling
[`glance-nightly`](https://github.com/dawnofwar911/enhanced-glance/releases/tag/glance-nightly)
pre-release, a build of every change merged to main). Builds are compared by build number and a
downgrade is never offered: on a nightly newer than the latest stable release, Stable says you're
ahead of it and offers nothing until a later stable release is out. **Download and install**
fetches the APK from GitHub (no account or token needed), checks its SHA-256 and that it is signed
with this app's key, then Android asks you to confirm the update. The first time, allow Enhanced
Glance to "Install unknown apps" when Android asks. A daily check (on by default, switch in the same
place) posts a notification when a new build is out on your channel.

**Settings** look like Origami's: the home shows what still needs a permission (one tap to allow)
and whether the widget is on your home screen, a search over every option, then the categories:
Cards (a page per category: Calendar & travel, Weather & sky, Timers & alarms, Sport with Formula 1
and Football, Now playing, Energy, Phone & devices; a page per card with options, each with its own
main switch), Appearance (colours, plate, text colour, paging, rotation, date and time),
Connections (Home Assistant, Google Home, your energy supplier), Cards API, Launcher mode and About
& troubleshooting (updates, developer options). On the unfolded Fold the categories stay on the
left. What each setting does, where it moved and what was removed
in the redesign: [docs/SETTINGS.md](docs/SETTINGS.md).

### Translations

Besides English, the app is available in German, French, Spanish, Italian, Brazilian Portuguese,
Dutch and Polish. Pick one for Enhanced Glance alone in the phone's settings (Android 13+: Settings ›
System › Languages › App languages, or Appearance › Language in the app); otherwise it follows the
phone. These translations are machine-made, so expect some odd wording: corrections are very welcome
as issues or pull requests against `app/src/main/res/values-<language>/strings.xml`. Strings that
aren't translated yet show in English.

Licensed under the Apache License 2.0. Contains code derived from Origami and AOSP Launcher3; see
[NOTICE](NOTICE).

## Releasing

1. Merge what goes in to main and test its nightly (`glance-nightly`); update CHANGELOG.md.
2. Tag the tested commit on main, `vX.Y.Z` (never move a published tag), and push the tag.
3. `.github/workflows/release.yml` builds and signs that commit (the same keys as main's builds),
   with versionName exactly `X.Y.Z` (no commit hash) and versionCode one above every build so far,
   checks the v3 release signer, versionCode and versionName, and attaches
   `EnhancedGlance-X.Y.Z.apk` to the tag's release (a draft is created when there is none; write its notes
   and publish it). It also adds the hidden `<!-- build: N sha: abc1234 -->` line the in-app
   updater's Stable channel compares by; keep it when editing the notes.
4. To redo the APK of a tag pushed earlier: Actions › "Enhanced Glance release APK" › Run workflow
   with the tag; it replaces the release's APK and updates the build line. (v1.0.0 predates this and
   can't be rebuilt with a plain versionName; see docs/PLAN.md.)

## Signing

Release builds are signed with APK Signature Scheme v3 only, by the private `glance-release-2` key,
certificate SHA-256 **`1D:3E:E5:87:84:24:F6:C7:D0:FD:72:92:B7:DA:20:A0:54:E0:F9:4E:9B:7E:28:EF:9C:71:80:5F:CE:38:DA:40`**,
carrying a rotation lineage from the retired keys (`ci`, then `glance-release`), so builds already
installed update in place. Apps that need to trust Enhanced Glance should check that digest with
`PackageManager.hasSigningCertificate(..., CERT_INPUT_SHA256)`, which follows the lineage. No key
is in git: CI decodes it from Actions secrets. Details: [signing/README.md](signing/README.md).
