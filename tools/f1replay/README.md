# F1 replay bundle

`app/src/main/assets/f1/replay_abu_dhabi_2026_race.jsonl.gz` is the 2026 Abu Dhabi Grand Prix race
(OpenF1 session 11436), 13:01 to 14:39 UTC, in the `eg-f1-replay/1` format (see
`f1/core/F1Replay.kt`). It was made with the app's own OpenF1 converter, so it feeds the same
`[topic, patch]` updates as live timing:

1. `python3 fetch_openf1.py 11436 /tmp/f1data`
2. compile `app/src/main/java/dev/dawnofwar911/enhancedglance/f1/core/*.kt` with kotlinc and
   kotlinx-serialization-json, then compile and run `BuildReplay.kt` against it:
   `BuildReplayKt /tmp/f1data replay.jsonl 10000 0.1` (10 s buckets; gaps to the leader only, kept
   when they move by 0.1 s or more)
3. `gzip -9 -c replay.jsonl > app/src/main/assets/f1/replay_abu_dhabi_2026_race.jsonl.gz`

747 events over 97.5 min; 355 KB as text, 42 KB gzipped.
