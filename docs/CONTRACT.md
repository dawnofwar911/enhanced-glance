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
`:core-protocol`, pinned to a tag (`v0.1.0`, `dc3b866`). A value in it changes only by a tag bump,
in a normal PR, together with the other apps' bumps.

| Surface | In core | Used by Enhanced Glance |
| --- | --- | --- |
| Launcher API AIDL (`IGlanceProvider`, `IGlanceListener`) and constants (`LauncherApi`) | `core-protocol/src/main/aidl/.../api/`, `LauncherApi` | `launcher/GlanceProviderService.kt` |
| Host key (`HostKey`: `__host__`, `set_host_key`, extras) | `HostKey` | `launcher/GlanceProviderService.kt`, `GlanceHostTrust.kt` |
| GLANCE_POST / GLANCE_REMOVE action names | `GlancePost` | `smartspace/glance/GlanceApi.kt` |
| Packages | `Packages` | `launcher/HostKeyPolicy.kt` |
| Signing pins | `SigningPins` | Origami's `origami-release` pin (`71:16:A6:5A:…:0F:FF`) is trusted for `set_host_key` (`HostKeyPolicy.TRUSTED`, colon-less). The retired public `fold-ci` key (`C7:77:03:D6:…:DB:2E`) is **not** trusted. |
| Glass keys | `GlassKeys` | Not used here (the feed overlay protocol is Enhanced Feed's). |

`core/fixtures/` is not run by Enhanced Glance. Its own regression cases for Wallet / parcel
notices and Now Playing matching are `app/src/test/resources/cases/` (`RegressionCasesTest`),
changed together with the code they cover.

## Launcher contract

| Surface | Spec |
| --- | --- |
| Launcher API v1: discovery by meta-data, `READ_GLANCE`, AIDL codes 1-8, target / action / bold / button Bundles, stable button ids, `rank`, activity starts | [LAUNCHER_API.md](LAUNCHER_API.md) sections 1-10 |
| `set_host_key`: the launcher's GLANCE_POST key, trust by `hasSigningCertificate` | [LAUNCHER_API.md](LAUNCHER_API.md) section 11 |
| GLANCE_POST relay: Origami forwards posts sent to it, unchanged, with its key | [LAUNCHER_API.md](LAUNCHER_API.md) section 11, [GLANCE_API.md](GLANCE_API.md) |

The wire format only grows by additions (LAUNCHER_API.md section 7). `import_settings` (the
one-time Origami hand-over) is removed (LAUNCHER_API.md section 12).
