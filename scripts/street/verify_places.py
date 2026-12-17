#!/usr/bin/env python3
"""Independent provenance check of the place records.

Every settlement record (place=city/town/village/hamlet) is looked up again by its OSM id in the source extract
with `osmium getid` (a different code path from the export) and its name must equal one of the real name tags.
Nothing is accepted on trust: a record whose id or name cannot be found is a hard failure.
"""
import argparse
import json
import re
import subprocess
import sys
import tempfile
from collections import Counter
from pathlib import Path

SETTLEMENT = ("place:city", "place:town", "place:village", "place:hamlet")
NAME_KEYS = ("name:fa", "name", "name:en", "official_name")
# well known places the demo must find; reported as FOUND / NOT FOUND with the OSM id (never invented)
EXPECTED = ["بوشهر", "برازجان", "عسلویه", "کنگان", "خورموج", "گناوه", "دیر", "جم", "دیلم", "خارک", "بندر ریگ", "شبانکاره", "اهرم", "تنگستان"]


def decode_opl(s):
    # OPL escapes: %hex% ; unquote() understands %hh only, so convert first
    return re.sub(r"%([0-9a-fA-F]+)%", lambda m: chr(int(m.group(1), 16)), s)


def opl_tags(line):
    m = re.search(r" T(\S*)", line)
    out = {}
    if m and m.group(1):
        for part in m.group(1).split(","):
            if "=" in part:
                k, v = part.split("=", 1)
                out[decode_opl(k)] = decode_opl(v)
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--places", required=True)
    ap.add_argument("--pbf", required=True)
    ap.add_argument("--report", required=True)
    a = ap.parse_args()
    rows = [json.loads(l) for l in Path(a.places).read_text(encoding="utf-8").splitlines() if l.strip()]
    cats = Counter(r["category"] for r in rows)
    problems = []
    if not rows:
        problems.append("no records")
    no_id = [r for r in rows if not re.fullmatch(r"[nwr]\d+", r.get("osmId", ""))]
    if no_id:
        problems.append(f"{len(no_id)} records without a valid osmId, e.g. {no_id[0]['name']}")
    sett = [r for r in rows if r["category"] in SETTLEMENT and r not in no_id]
    ids = sorted({r["osmId"] for r in sett})
    verified = 0
    mismatches = []
    if ids:
        with tempfile.TemporaryDirectory() as t:
            idf = Path(t) / "ids.txt"
            idf.write_text("\n".join(ids) + "\n")
            out = subprocess.run(["osmium", "getid", "-i", str(idf), "-f", "opl", "-O", a.pbf, "-o", "-"],
                                 capture_output=True, text=True)
            if out.returncode != 0:
                problems.append(f"osmium getid failed: {out.stderr[:300]}")
            tagmap = {}
            for line in out.stdout.splitlines():
                head = line.split(" ", 1)[0]
                if head[:1] in "nwr":
                    tagmap[head] = opl_tags(line)
            for r in sett:
                tg = tagmap.get(r["osmId"])
                if tg is None:
                    mismatches.append((r["osmId"], r["name"], "object not found in the source extract"))
                elif r["name"] not in [tg.get(k) for k in NAME_KEYS]:
                    mismatches.append((r["osmId"], r["name"], f"no name tag equals it: { {k: tg.get(k) for k in NAME_KEYS} }"))
                elif f"place:{tg.get('place')}" != r["category"]:
                    mismatches.append((r["osmId"], r["name"], f"place tag {tg.get('place')} != {r['category']}"))
                else:
                    verified += 1
    if mismatches:
        problems.append(f"{len(mismatches)} settlement records failed the provenance check")
    found = {}
    for name in EXPECTED:
        # exact name, an alias, or the word inside a longer real name ("بندر کنگان", "شهر بوشهر"); settlements only
        hits = [r for r in rows if r["category"] in SETTLEMENT + ("place:island", "place:suburb") and
                (r["name"] == name or name in r["aliases"].split(" | ") or name in r["name"].split())]
        found[name] = [(h["osmId"], h["category"]) for h in hits[:3]]
    res = {"records": len(rows), "by_category": dict(cats.most_common()), "settlements": len(sett),
           "settlements_verified_against_source": verified, "mismatches": mismatches[:50],
           "expected_places": found, "problems": problems, "ok": not problems}
    Path(a.report + ".json").write_text(json.dumps(res, ensure_ascii=False, indent=1), encoding="utf-8")
    md = [f"# Place records: provenance check", "", f"records {len(rows)}; settlements {len(sett)}; verified {verified}; status **{'PASS' if not problems else 'FAIL'}**", "",
          "## by category", ""] + [f"- {k}: {v}" for k, v in cats.most_common(40)] + ["", "## expected well-known places", ""]
    for n, h in found.items():
        md.append(f"- {n}: {'FOUND ' + ', '.join(f'{i} ({c})' for i, c in h) if h else 'NOT FOUND'}")
    if problems:
        md += ["", "## problems", ""] + [f"- {p}" for p in problems]
    Path(a.report + ".md").write_text("\n".join(md) + "\n", encoding="utf-8")
    print("\n".join(md))
    return 0 if not problems else 1


if __name__ == "__main__":
    sys.exit(main())
