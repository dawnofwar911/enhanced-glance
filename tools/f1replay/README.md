# F1 replay bundle

`app/src/main/assets/f1/replay_abu_dhabi_2026_race.jsonl` is the 2026 Abu Dhabi Grand Prix race
(OpenF1 session 11436), 13:01 to 14:39 UTC, in the `eg-f1-replay/1` format (see
`f1/core/F1Replay.kt`). It was made with the app's own OpenF1 converter, so it feeds the same
`[topic, patch]` updates as live timing:

1. `python3 fetch_openf1.py 11436 /tmp/f1data`
2. compile `app/src/main/java/dev/dawnofwar911/enhancedglance/f1/core/*.kt` with kotlinc and
   kotlinx-serialization-json, then compile and run `BuildReplay.kt` against it:
   `BuildReplayKt /tmp/f1data replay.jsonl 10000 0.1` (10 s buckets; gaps to the leader only, kept
   when they move by 0.1 s or more)
3. `cp replay.jsonl app/src/main/assets/f1/replay_abu_dhabi_2026_race.jsonl` (plain text: the Android Gradle plugin packages an asset named `x.gz` as `x`, decompressed, so a `.gz` name can't be opened on the device; the APK deflates it to about 44 KB)

747 events over 97.5 min; 355 KB as text, 44 KB deflated in the APK.
