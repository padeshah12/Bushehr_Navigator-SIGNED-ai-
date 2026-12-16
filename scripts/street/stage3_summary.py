#!/usr/bin/env python3
"""Fold the profile audit and the data-quality audit into one PASS / FAIL / NEEDS REVIEW list (stage3-tests.json/.md).
Usage: stage3_summary.py <audit-out-dir>   (the dir that holds profile/ and quality/)"""
import csv
import json
import sys
from collections import Counter
from pathlib import Path

d = Path(sys.argv[1])
prof = json.loads((d / "profile/profile-summary.json").read_text())
vc = prof["verdict_counts"]
tests = []


def add(name, status, checked, failed, detail):
    tests.append({"name": name, "status": status, "checked": checked, "failed": failed, "detail": detail})


tr = prof["tracks"]
bad = [t for t in tr if t["mini_profile_z13_transportation_features"] != 0 or t["mini_z14_classes"] != t["package_z14_children_classes"] or t["package_z13_tile_present"]]
add("S1 highway=track absent in z13 is the profile's rule; z14 children equal profile output", "PASS" if not bad else "FAIL", len(tr), len(bad),
    "profile alone gives 0 z13 transportation features; z14 children: " + "; ".join(f"{t['tile']} profile={t['mini_z14_classes']} package={t['package_z14_children_classes']}" for t in tr))
named_poi = {k: v for k, v in vc.items() if k.startswith("poi|named")}
unexp = sum(v for k, v in named_poi.items() if "UNEXPECTED" in k)
add("S2 named POIs missing from the package: does the profile itself drop them", "PASS" if unexp == 0 else "FAIL", sum(named_poi.values()), unexp, str(named_poi))
add("S3 unnamed POIs: package holds at least what the profile alone emits per (tile, subclass)",
    "PASS" if vc.get("poi|unnamed-tile-subclass-cells-with-fewer-package-features|n", 0) == 0 else "FAIL", vc.get("poi|unnamed-features-emitted-by-profile-alone|n", 0),
    vc.get("poi|unnamed-tile-subclass-cells-with-fewer-package-features|n", 0), f"source unnamed objects {vc.get('poi|unnamed-objects-in-source|n')}, package features in same cells {vc.get('poi|unnamed-features-in-package-same-tiles-and-subclasses|n')}")
tl = list(csv.DictReader(open(d / "profile/tile-level-mismatch-objects.csv", encoding="utf-8")))
tlu = [x for x in tl if x["verdict"].startswith("UNEXPECTED")]
add("S4 objects in z14 tiles that carry no POI/place layer: all explained by the profile", "PASS" if not tlu else "FAIL", len(tl), len(tlu),
    f"{Counter(x['verdict'].split(' ')[0] for x in tl)}; " + "; ".join(f"{x['id']} {x['key']} {x['name'] or '(unnamed)'} {x['z14']}" for x in tl))
pl = {k: v for k, v in vc.items() if k.startswith("place|")}
add("S5 named places missing from the package are dropped by the profile itself", "PASS" if not any("UNEXPECTED" in k for k in pl) else "FAIL", sum(pl.values()), sum(v for k, v in pl.items() if "UNEXPECTED" in k), str(pl))
# the 4 unnamed core villages, one by one
unn = [r for r in csv.DictReader(open(d / "quality/core-settlements.csv", encoding="utf-8")) if r["status"] == "unnamed-in-source"]
ver = {r["id"]: r for r in csv.DictReader(open(d / "profile/profile-verdicts.csv", encoding="utf-8"))}
bad_u = [r["id"] for r in unn if not ver.get(r["id"], {}).get("verdict", "").startswith("INTENTIONAL")]
add("S4b every unnamed core village/hamlet: the profile itself emits no label for it", "PASS" if not bad_u else "NEEDS REVIEW", len(unn), len(bad_u),
    "; ".join(f"{r['id']} {r['class']} ({r['lon']},{r['lat']}): {ver.get(r['id'], {}).get('verdict', 'NOT RUN')[:40]}" for r in unn))
# nature reserves / protected areas (closed ways) and the park layer
cs = json.loads((d / "profile/collect-summary.json").read_text())
park_in = cs.get("park:in-package", 0)
park_out = cs.get("park:not-in-package", 0)
park_v = {k: v for k, v in vc.items() if k.startswith("park|")}
park_bad = sum(v for k, v in park_v.items() if "UNEXPECTED" in k)
add("S7 nature reserves / protected areas (closed ways in the core) are in the package park layer, or dropped by the profile itself",
    "FAIL" if park_bad else ("NEEDS REVIEW" if any("NOT-TESTED" in k for k in park_v) else "PASS"), park_in + park_out, park_bad,
    f"in package {park_in}, not in package {park_out}, profile verdicts {park_v}; park polygons in the package by class: {json.loads((d / 'profile/package-park-classes.json').read_text())}")
mw = d / "profile/missing-ways.json"
if mw.is_file():
    m = json.loads(mw.read_text())
    add(m["test"]["name"], m["test"]["status"], 3, 0 if m["test"]["status"] == "PASS" else 3,
        f"added inside land/core/clip/8 km-of-land km2: {m['added_inside_land_part_km2']}/{m['added_inside_core_km2']}/{m['added_inside_clip_km2']}/{m['added_within_8km_of_land_km2']}; whole added area {m['geometry_added_km2']} km2 (open sea)")
bd = d / "profile/building-debug-compare.json"
if bd.is_file():
    b = json.loads(bd.read_text())
    badb = [k for k, v in b.items() if not v.get("package_has_polygon_equal_in_area_to_profile_alone")]
    add("S6 buildings flagged by the centroid test: package polygon equals the profile output", "PASS" if not badb else "FAIL", len(b), len(badb), "; ".join(f"{k}: package equal-area polygon={v.get('package_has_polygon_equal_in_area_to_profile_alone')}" for k, v in b.items()))
q = json.loads((d / "quality/quality-tests.json").read_text())
tests += q
dj = d / "quality/old-new-z12-diff.json"
if dj.is_file():
    tests += json.loads(dj.read_text())["tests"]
(d / "stage3-tests.json").write_text(json.dumps(tests, indent=1, ensure_ascii=False))
md = ["## Stage 3 tests", "", "| Test | Status | Checked | Failed | Detail |", "|---|---|---|---|---|"]
md += [f"| {t['name']} | **{t['status']}** | {t['checked']} | {t['failed']} | {str(t['detail'])[:260].replace('|', '/')} |" for t in tests]
(d / "stage3-tests.md").write_text("\n".join(md) + "\n", encoding="utf-8")
print("\n".join(md))
print(Counter(t["status"] for t in tests))
