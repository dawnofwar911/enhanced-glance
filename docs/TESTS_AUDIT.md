# Enhanced Glance test suite audit — 2 Jan 2027

Applied in the same PR (branch `tests/edit-before-you-add`) against `main` @ `645a11e` (#64, nightly
252). Test dir: `app/src/test/java/dev/dawnofwar911/enhancedglance` (+ `app/src/test/resources`).
Rules: origami-core [TESTING.md](https://github.com/dawnofwar911/origami-core/blob/main/TESTING.md)
("Tests: edit before you add"). Structure copied from Origami's audit of the same day.

## 0. Headline

- **Before: 636 tests in 87 files. After: 613 tests in 85 files (−23, ≈3.6%).** Nothing a test
  asserted before is lost: every removed test is listed in §2–§4 with the place its rule is still
  asserted.
- No coverage tool is configured (no JaCoCo in `app/build.gradle.kts`), so coverage was checked by
  hand, rule by rule: each removed or merged test's assertions were matched to a row or line that
  still asserts the same input → output, and where no row did, the row was added (noted as *moved*).
- The suite was already mostly one file per class. The overlap came from three places:
  1. the Samsung timer PRs (#46–#48, 31 Dec) each adding a file and putting `TimerSources` /
     `TimerViewsScan` checks in whichever file was new;
  2. the JSON regression cases (`app/src/test/resources/cases/`, from the Origami parity fixtures)
     running in their own `RegressionCasesTest` while `GlanceNoticesTest` and `NowPlayingMatchTest`
     kept hand-written copies of the same cases;
  3. single asserts of class A living in class B's file (button ids, ringing hold, update sha).
- No screenshot goldens in this repo (no Paparazzi/Roborazzi), so §5 is empty. CI time is dominated by
  Kotlin compile and lint, not the ~600 JVM tests; the gain is maintenance (one file to change per
  rule), not speed.

## 1. Count by area and growth

| Area (package) | Files before → after | Tests before → after |
|---|---|---|
| root (settings, timers scan, first run, colours) | 19 → 19 | 143 → 138 |
| `smartspace/glance` (cards, timers, now playing, notices) | 26 → 25 | 205 → 188 |
| `f1/core` | 9 → 9 | 81 → 81 |
| `launcher` (launcher API, wide wire, settings API) | 10 → 10 | 67 → 67 |
| `widget` (rendering, wide layouts, charts) | 7 → 7 | 45 → 45 |
| `update` | 3 → 3 | 37 → 36 |
| `energy` | 3 → 3 | 22 → 22 |
| `backup` | 3 → 2 | 13 → 13 |
| `debug` | 2 → 2 | 6 → 6 |
| `countdown`, `prefs`, `tasks`, `travel`, `units` | 5 → 5 | 17 → 17 |
| **Total** | **87 → 85** | **636 → 613** |

Largest files: NowPlayingIgnoreTest 27, GlanceSubtitleTest 18, GlanceSettingsRulesTest 15,
UpdateVersionTest 15, PhoneMediaRulesTest 15.

Growth (tests on main after each merge that changed the count, `git grep -c @Test`, commit time):

| When | Merge | Tests | Files |
|---|---|---|---|
| 29 Dec 19:23 | #3 glance-parity (suite starts) | 58 | 10 |
| 29 Dec 20:32 | #7 glance-f1 | 163 | 24 |
| 30 Dec 15:27 | #17 settings-reorg | 314 | 49 |
| 30 Dec 18:07 | #18 release 1.0.0 | 320 | 49 |
| 31 Dec 05:50 | #38 glance-settings-v1 | 447 | 67 |
| 31 Dec 21:31 | #46–#48 Samsung timer countdown / live extras / paused | 559 | 79 |
| 1 Jan 17:10 | #56 timer-actions | 612 | 83 |
| 2 Jan 08:01 | #64 hide-not-grey | 636 | 87 |
| this PR | tests: edit before you add | **613** | **85** |

## 2. Duplicates / overlaps → merged or tabled

| # | Tests (before) | Why | Action | Δ | Rule still asserted in |
|---|---|---|---|---|---|
| D1 | `GlanceNoticesTest` (9: `walletAppNames`, `boardingPassWithGate`, `ticketWithSeatDetails`, `loyaltyCardNeedsToBeOngoing`, `offersAreNeverPasses`, `paymentsAreNeverPasses`, `otherAppsAreSkipped`, `flightCodes`, `parcelStates`) + `RegressionCasesTest.glanceNotices` | Every hand-written case is also a row in `cases/glance_notices.json` (54 rows), which asserts `kind` **and** `reason` (stronger than the hand tests' `show`, which is `kind != null`) | `GlanceNoticesTest.cases()` runs the JSON table; hand tests deleted | −9 | `glance_notices.json`: walletAppName 4 rows, classifyWallet 24, flightCodeIn 7, parcelState 19 (each deleted hand case is one of these rows, same input) |
| D2 | `NowPlayingMatchTest` (7: `sameTrack`, `sameTrackMatchesEvenWhenLocal`, `localPlaybackOfAnotherTrackIsNotTheHousePlayer`, `remoteSessionNamingTheCastApp`, `remoteSessionNamingTheDevice`, `remoteSessionOfTheSamePackage`, `remoteSessionAndTheOnlyDevicePlaying`) + `RegressionCasesTest.nowPlayingMatch` | Same: every branch of `NowPlayingMatch.why` and every `sameTrack` case (case, punctuation, artist containment, missing artist either side, other artist, other title, blank/null title) is a row in `cases/now_playing_match.json` (sameTrack 9, why 15) | `NowPlayingMatchTest.cases()` runs the JSON table; `normalize` kept | −7 | `now_playing_match.json`: "same track, local playback", "same track, house artist missing", "different track, local playback", "Assistant cast…", "remote session names the device…", "remote session of the same package", "remote, nothing named, only device playing / two devices playing / house paused" |
| D3 | `RegressionCasesTest` (file) | Named after the fixture, not a class; its two tests duplicated D1/D2 | File deleted; the runner is `RegressionCases.check()` (test support, no tests of its own) | (in D1/D2) | — |
| D4 | `TimerViewsScanTest.{futureBaseCountsDownEvenWithoutTheFlag, pastBaseCountingUpIsAStopwatch, pastBaseCountingDownHasEnded, baseMoreThanADayAwayIsIgnored}` | Four hand-picked inputs of one function, `TimerViewsScan.endsAt` | One table `endsAtFromTheBase` (5 rows: the 4 + the "direction unknown" case the stopwatch test had as a second assert) | −3 | `TimerViewsScanTest.endsAtFromTheBase` |
| D5 | `TimerViewsScanTest.{samsungBareTimerTextsHoldNoTimeLeft, textRemaining, futureWhenIsTheEnd}`, `LiveTimerExtrasTest.{wordedDurations, samsungLiveKeysWithOrWithoutAndroidPrefix}` | `TimerSources` tested in two other classes' files (added by #46/#47) | Moved to `TimerSourcesTest`; `samsungBareTimerTexts…` + `textRemaining` (both `remainingFromText`/`hasTime`) → one `textTimeLeft` | −1 | `TimerSourcesTest.{textTimeLeft, futureWhenIsTheEnd, wordedDurations, samsungLiveKeysWithOrWithoutAndroidPrefix}` |
| D6 | `PausedTimersTest.{readsChipTextsFromAndroid12PlusParcel, readsChipTextsFromOlderString16Parcel, chipTextWithoutKindWordAndNoTexts}` + a second copy of the `FakeParcel` helper | They test `TimerViewsScan.texts`, in `PausedTimers`' file (#48) | Moved to `TimerViewsScanTest` (its `FakeParcel`); the copy in PausedTimersTest deleted. The Android 12 test's extra `PausedTimers.resolve(…"12:49"…)` assert dropped | 0 | `TimerViewsScanTest.readsChipTexts*`; the "12:49 → CHIP_TEXT 769 000" resolve is row 2 of `PausedTimersTest.resolveOrder` |
| D7 | `TimerActionsTest.timerButtonsHaveStableIds` | Tests `GlanceBundles.buttonIds` | A row in `GlanceBundlesTest.buttonIdsAreStableAndUnique` | −1 | `GlanceBundlesTest.buttonIdsAreStableAndUnique` |
| D8 | `TimerActionsTest.aRingingTimerStaysRingingWhileItsAppSaysSo` | Tests `GlanceTimers.stateOf` / `mostUrgent` | Moved to `GlanceTimersTest` (same name) | 0 | `GlanceTimersTest.aRingingTimerStaysRingingWhileItsAppSaysSo` |
| D9 | `TimerRingingTest.finishedWithDismissAndRestart` (its `TimerActions.pick` half), `TimerRingingTest.wordsInTheAppsLanguages` (its `TimerActions.classify("Close")` line) | `TimerActions` asserted in `TimerRinging`'s file | Pick → row `actions("Dismiss", "Restart")` in `TimerActionsTest.ringingPicksStopFirstAndPrimary` (Stop primary already asserted there for the Samsung order); "Close" → row in `classifiesEnglishClockTitles` | 0 | `TimerActionsTest` |
| D10 | `UpdateChangesTest.shaParsingIsCaseInsensitiveAndRejectsNonHex` | Tests `UpdateVersion.installed` / `parseAsset`, in `UpdateChanges`' file | Rows in `UpdateVersionTest.parsesNightlyAssetNames` (non-hex sha refused) and `readsTheInstalledBuild` (upper-case sha lower-cased); upper-case asset and "-local" already rows there | −1 | `UpdateVersionTest` |
| D11 | `FirstRunTest.nightlyUpdate_rangeStartsAtTheBuildLastSeen` (its `UpdateChanges.header` assert and its stable→nightly `range` assert) | `UpdateChanges` rules re-asserted in FirstRun's file | Header line dropped (same "#N → #M" rule in `UpdateChangesTest.headerShowsBuildsOrVersions`); stable-tag → nightly-commit range moved as a row to `UpdateChangesTest.stableComparesTags` (it had only stable→stable and nightly→stable); FirstRun keeps its own rule (`lastSeen` parsing, incl. a new stable line) | 0 | `UpdateChangesTest.{headerShowsBuildsOrVersions, stableComparesTags}`, `FirstRunTest` |
| D12 | `BackupCoverageTest` (2) | Named after a property, tests `GlanceBackup` + `GlancePrefs.ALL` | Both tests moved into `GlanceBackupTest`; file deleted | 0 | `GlanceBackupTest.{every setting is backed up, secrets never live in the settings}` |
| D13 | `GlanceFootballParseTest` | Tests `GlanceFootball` (parse is one of its jobs) | Renamed `GlanceFootballTest` | 0 | — |

Not flagged (looked, distinct enough):
- `SettingsSearchTest` developer-options vs hidden-rows tests: different functions (`searchable` vs
  `applies`). `GlanceHostRuleTest.searchHidesTheWidgetOnlyOptions`: a third, separate filter.
- `LiveTimerExtrasTest.aStoppedChronometerIsPausedWithTimeLeft` vs `PausedTimersTest.stoppedChronometerLeft`:
  different classes (extras map vs `PausedTimers.stoppedLeft`).
- `GlanceWideTest` (GlanceWide: kinds, tiles, `capped`) vs `GlanceWideWireTest` (wire payload, room,
  layouts): different classes. `GlanceWideChartModelTest.a chart panel is cut to the room it has`
  calls `GlanceWide.capped` for charts and could become rows of GlanceWideTest's capped test; left
  because it uses the chart model's `bars()` fixtures (candidate for the next wide PR).
- `GlanceHostedBackingTest`: one rule (no backing of ours while hosted) checked across
  `GlanceHostRule`, the wide payload and every card Bundle key; named after the rule, kept whole.
- `GlanceWideFixturesTest` (1 test): the glance-wide fixture runner, like the cases runner; kept.
- `BackupSecretsTest` vs `GlanceBackupTest`: secrets file format vs settings backup; distinct.
- `DebugRedactionTest` vs `GlanceDebugReportTest`: redaction rules vs report layout; distinct.
- Update: `UpdateReleaseNotesTest` (parse/clean) vs `UpdateChangesTest.fallbackNotesAreTheReleaseBullets`
  : the latter tests which blocks `releaseNotes` picks (bullets, else paragraphs without the CI build line) on top of the parser; kept.

## 3. Obsolete / superseded

Nothing removed. One-time migrations still have live code, so their tests stay until the code goes:

| # | Test | Why | Action |
|---|---|---|---|
| O1 | `SettingsCleanupMigrationTest` (2) | One-time removal of retired keys | Keep; delete with the migration code (rule 4) |
| O2 | `GlanceHostKeyMigrationTest` (4) | One-time clean-up of the removed launcher host key (29 Dec) | Keep; delete with `GlanceHostKeyMigration`. `namesMatchTheOldStore` pins on-disk names the migration must match (like a wire pin), kept for the same reason |
| O3 | `F1TopTest.migrationReplacesTheLeaderWithTopThree` | One-time leader → top-3 field migration | Keep; delete with `F1LiveField.migrateToTop3` |

## 4. Trivial (constants / getters / tautologies)

| Test | Action | Δ |
|---|---|---|
| `SettingsSearchTest.every row search can hide is in the index` | Deleted: it built its "hidden" list from `options` and then checked `options` contains it, which is always true. Its only real check (some row can be hidden) is asserted, row by row, in `rows hidden on their page are left out of search…` | −1 |

Kept on purpose (rule 5's exception: pins of a contract):
`GlanceSizeRequestTest.extraNameIsOrigamis` (Origami's extra name), `GlanceHostKeyMigrationTest.namesMatchTheOldStore`
(on-disk names), `SettingsSearchTest.the warning sources search reads match the stored ones`
(the search index's copies of stored values), `F1TopTest.topThreeIsOnByDefault` (default fields
behaviour, not a bare constant). Log classes (`GlanceSettingsLogTest`, `GlanceWeatherLogTest`,
`TimerEventLogTest`) test ring buffers and redaction, not wording; kept.

## 5. Screenshot goldens

None in this repo.

## 6. Result

| | Files | Tests |
|---|---|---|
| main @ 645a11e | 87 | 636 |
| §2 merges/tables | −2 (`RegressionCasesTest`, `BackupCoverageTest`) | −22 |
| §3 obsolete | 0 | 0 |
| §4 trivial | 0 | −1 |
| **This PR** | **85** | **613** |
| Later, with migration sunsets (O1–O3) | 83 | ≈606 |

## Top consolidations

1. **D1+D2 JSON cases are the tables** (Wallet/parcel/flight notices, Now Playing matching) — −16;
   a bug fix there is one new JSON row.
2. **D4–D6 timer parsing** (`TimerSources`, `TimerViewsScan` each back in their own file; one
   `endsAt` table; one `FakeParcel`) — −4, and the next Samsung timer fix touches one file.
3. **D7–D11 one home per assert** (button ids, ringing hold, TimerActions rows, update sha/range) — −2.

## Standing rule

Follow origami-core [TESTING.md](https://github.com/dawnofwar911/origami-core/blob/main/TESTING.md)
("Tests: edit before you add"); `app/src/test/README.md` points there. Each PR states tests added /
changed / removed and the new total.
