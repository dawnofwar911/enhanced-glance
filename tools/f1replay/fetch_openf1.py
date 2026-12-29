#!/usr/bin/env python3
"""Fetches one session's OpenF1 rows (CSV, which keeps full-precision timestamps) and writes them
as JSON arrays (OpenF1's own JSON shape) for BuildReplay.kt. Usage: fetch_openf1.py 11436 outdir"""
import csv, io, json, os, sys, urllib.request

ENDPOINTS = ["position", "intervals", "laps", "race_control", "pit", "session_result", "drivers", "sessions"]
TEXT = {"team_colour", "message", "name_acronym", "broadcast_name", "full_name", "gmt_offset", "gap_to_leader", "interval"}


def value(key, v):
    if v == "":
        return None
    if v in ("True", "False"):
        return v == "True"
    if key in ("date", "date_start", "date_end"):
        return v.replace(" ", "T")
    try:
        return float(v) if any(c in v for c in ".eE") else int(v)
    except ValueError:
        return v


def main(session, out):
    os.makedirs(out, exist_ok=True)
    for e in ENDPOINTS:
        url = f"https://api.openf1.org/v1/{e}?session_key={session}&csv=true"
        text = urllib.request.urlopen(url, timeout=120).read().decode()
        rows = [{k: value(k, v) for k, v in r.items()} for r in csv.DictReader(io.StringIO(text))]
        json.dump(rows, open(os.path.join(out, e + ".json"), "w"))
        print(e, len(rows))


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
