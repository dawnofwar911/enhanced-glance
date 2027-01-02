# What Enhanced Glance shares with launchers

**Enhanced Glance is the single source of truth for Glance behaviour**: its sources, ranking,
card wording and look, F1, football, Now Playing, the cards API ([GLANCE_API.md](GLANCE_API.md))
and its settings. Nothing here has to match another app's logic. Origami's built-in At a Glance
and feed are gone (Origami #38, merged `5da017d`; #39, `12c2fbe`), and so are the old parity
index and the shared golden fixtures.

Only the surfaces below are shared. Origami's side of the same contract is
[origami docs/ENHANCED_APPS.md](https://github.com/dawnofwar911/origami/blob/main/docs/ENHANCED_APPS.md).

## origami-core (wire values)

[origami-core](https://github.com/dawnofwar911/origami-core), the `core/` git submodule built as
`:core-protocol`, pinned to a tag (`v0.2.1`, `61fa2c1`). A value in it changes only by a tag bump,
in a normal PR, together with the other apps' bumps.

| Surface | In core | Used by Enhanced Glance |
| --- | --- | --- |
| Launcher API AIDL (`IGlanceProvider`, `IGlanceListener`) and constants (`LauncherApi`) | `core-protocol/src/main/aidl/.../api/`, `LauncherApi` | `launcher/GlanceProviderService.kt` |
| GLANCE_POST / GLANCE_REMOVE action names | `GlancePost` | `smartspace/glance/GlanceApi.kt` |
| Additive header action keys `titleFormat`, `countdownEndsAt`, `emphasis` | `GlanceBundles` (v0.1.2) | `launcher/GlanceBundles.kt` aliases them (values unchanged) |
| Packages (`Packages`), Signing pins (`SigningPins`), Glass keys (`GlassKeys`) | `Packages`, `SigningPins`, `GlassKeys` | Not used here. No launcher key is accepted and nothing is signature-checked against Origami, so Origami's key rotation to `origami-release-2` (`56:D4:D1:B3:…:B4:97`, v0.1.2) needs no change. `GlassKeys` is Enhanced Feed's feed overlay protocol. `HostKey` was removed from core in v0.1.1. |

`core/fixtures/` is not run by Enhanced Glance. Its own regression cases for Wallet / parcel
notices and Now Playing matching are `app/src/test/resources/cases/` (`GlanceNoticesTest`, `NowPlayingMatchTest`),
changed together with the code they cover.

## Launcher contract

| Surface | Spec |
| --- | --- |
| Launcher API v1: discovery by meta-data, `READ_GLANCE`, AIDL codes 1-8, target / action / bold / button Bundles, stable button ids, `rank`, activity starts | [LAUNCHER_API.md](LAUNCHER_API.md) sections 1-10 |
| Settings entry point: `Intent(ACTION_APPLICATION_PREFERENCES).setPackage("dev.dawnofwar911.enhancedglance")` opens the settings home (Origami #42, `cfcb107`) | [LAUNCHER_API.md](LAUNCHER_API.md) section 6 |

The wire format only grows by additions (LAUNCHER_API.md section 7). `import_settings` (the
one-time Origami hand-over) is removed (LAUNCHER_API.md section 12), and so are `set_host_key` and
Origami's GLANCE_POST relay (section 11): nothing about posting is shared with launchers any more.
The cards API ([GLANCE_API.md](GLANCE_API.md)) lives only in Enhanced Glance, and posts take its own
key, a trusted package or `POST_GLANCE`.
