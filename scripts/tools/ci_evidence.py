#!/usr/bin/env python3
"""Evidence table straight from the GitHub API: nothing is typed by hand.

usage: ci_evidence.py REPO OUT.md RUN_ID [RUN_ID ...]
For every run: commit, start/end, then one row per non-skipped real step (setup/post/checkout steps are skipped).
Times are UTC, Asia/Tehran (UTC+03:30, no DST) and the Jalali date in Tehran. Durations are end minus start.
"""
import datetime as dt
import json
import subprocess
import sys

TEHRAN = dt.timedelta(hours=3, minutes=30)
SKIP = ("Set up job", "Complete job", "Post ", "Run actions/")


def jalali(gy, gm, gd):
    g_d_m = [0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334]
    gy2 = gy + 1 if gm > 2 else gy
    days = 355666 + 365 * gy + (gy2 + 3) // 4 - (gy2 + 99) // 100 + (gy2 + 399) // 400 + gd + g_d_m[gm - 1]
    jy = -1595 + 33 * (days // 12053)
    days %= 12053
    jy += 4 * (days // 1461)
    days %= 1461
    if days > 365:
        jy += (days - 1) // 365
        days = (days - 1) % 365
    if days < 186:
        jm, jd = 1 + days // 31, 1 + days % 31
    else:
        jm, jd = 7 + (days - 186) // 30, 1 + (days - 186) % 30
    return jy, jm, jd


def api(path):
    return json.loads(subprocess.run(["gh", "api", path], check=True, capture_output=True, text=True).stdout)


def parse(t):
    return dt.datetime.strptime(t, "%Y-%m-%dT%H:%M:%SZ").replace(tzinfo=dt.timezone.utc)


def fmt(t):
    th = t + TEHRAN
    jy, jm, jd = jalali(th.year, th.month, th.day)
    return f"{t:%Y-%m-%d %H:%M:%S}Z", f"{th:%Y-%m-%d %H:%M:%S}", f"{jy}/{jm:02d}/{jd:02d}"


def dur(a, b):
    s = int((b - a).total_seconds())
    return f"{s // 60} m {s % 60:02d} s"


repo, out, runs = sys.argv[1], sys.argv[2], sys.argv[3:]
L = ["| Run / step | Commit | Start UTC | End UTC | Start Tehran (UTC+3:30) | End Tehran | Jalali date (Tehran start) | Duration | Result | Log |",
     "|---|---|---|---|---|---|---|---|---|---|"]
for rid in runs:
    run = api(f"repos/{repo}/actions/runs/{rid}")
    sha = run["head_sha"][:7]
    arts = api(f"repos/{repo}/actions/runs/{rid}/artifacts")["total_count"]
    jobs = api(f"repos/{repo}/actions/runs/{rid}/jobs")["jobs"]
    s0, e0 = parse(run["run_started_at"]), parse(run["updated_at"])
    a, b, c = fmt(s0)
    a2, b2, c2 = fmt(e0)
    L.append(f"| **{run['name']}** (run {rid}; GitHub artifacts: {arts}) | `{sha}` | {a} | {a2} | {b} | {b2} | {c} | {dur(s0, e0)} | **{run['conclusion'].upper()}** | [{run['html_url'].split('/')[-1]}]({run['html_url']}) |")
    for job in jobs:
        for st in job["steps"]:
            if st["conclusion"] == "skipped" or st["name"].startswith(SKIP) or not st["started_at"] or not st["completed_at"]:
                continue
            t0, t1 = parse(st["started_at"]), parse(st["completed_at"])
            a, b, c = fmt(t0)
            a2, b2, _ = fmt(t1)
            res = {"success": "PASS", "failure": "FAIL"}.get(st["conclusion"], st["conclusion"].upper())
            L.append(f"| &nbsp;&nbsp;{st['name']} | `{sha}` | {a} | {a2} | {b} | {b2} | {c} | {dur(t0, t1)} | {res} | [job]({job['html_url']}) |")
open(out, "w", encoding="utf-8").write("\n".join(L) + "\n")
print("\n".join(L))
