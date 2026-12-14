#!/usr/bin/env python3
"""Compare the previous (rectangle) and the new (OSM polygon) package reports. Writes markdown."""
import json
import sys
from pathlib import Path

old_dir, new_dir, out = map(Path, sys.argv[1:4])
op, np_ = (json.loads((d / "package-report.json").read_text()) for d in (old_dir, new_dir))
oc, nc = (json.loads((d / "coverage-report.json").read_text()) for d in (old_dir, new_dir))
L = ["## Old (rectangle) vs new (OSM polygon) package", ""]


def row(name, a, b):
    d = "" if not isinstance(a, (int, float)) or not isinstance(b, (int, float)) else f"{b - a:+,.4g}"
    L.append(f"| {name} | {a} | {b} | {d} |")


L += ["| measure | old | new | change |", "|---|---:|---:|---:|"]
row("tiles total", op["archive"]["tiles"], np_["archive"]["tiles"])
for z in map(str, range(0, 15)):
    row(f"tiles z{z}", op["archive"]["tilesPerZoom"].get(z, 0), np_["archive"]["tilesPerZoom"].get(z, 0))
row("tiles MB", op["package"]["tilesMB"], np_["package"]["tilesMB"])
row("package MB", op["package"]["totalMB"], np_["package"]["totalMB"])
for k in sorted(set(op["places"]["byClass"]) | set(np_["places"]["byClass"])):
    row(f"places: {k}", op["places"]["byClass"].get(k, 0), np_["places"]["byClass"].get(k, 0))
row("places with Persian name", op["places"]["withPersianName"], np_["places"]["withPersianName"])
for k in sorted(set(op["roads"]) | set(np_["roads"])):
    row(f"roads z-scan: {k}", op["roads"].get(k, 0), np_["roads"].get(k, 0))
L += ["", "### Areas (features in the 3x3 tiles around the cited coordinate)", "",
      "| area | z12 old | z12 new | z14 old | z14 new |", "|---|---:|---:|---:|---:|"]
tot = lambda a, z: sum((a.get("zoom", {}).get(z, {}).get("features") or {}).values())
for name in oc["areas"]:
    a, b = oc["areas"][name], nc["areas"].get(name, {})
    L.append(f"| {name} | {tot(a,'z12')} | {tot(b,'z12')} | {tot(a,'z14')} | {tot(b,'z14')} |")
L += ["", "### Corridors and villages", ""]
for name in oc["corridors"]:
    a, b = oc["corridors"][name], nc["corridors"].get(name, {})
    L.append(f"- {name}: old {a.get('with_major_road_nearby')}/{a.get('samples')} -> new {b.get('with_major_road_nearby')}/{b.get('samples')}")
key = lambda v: v.get("distinct_villages_z10", v.get("villages_z10"))
L.append(f"- villages sampled with roads z14: old {oc['villages']['with_roads_z14']}/{oc['villages']['sampled']} -> new {nc['villages']['with_roads_z14']}/{nc['villages']['sampled']}")
L.append(f"- distinct villages seen at z10: old {key(oc['villages'])} -> new {key(nc['villages'])}")
out.write_text("\n".join(L) + "\n", encoding="utf-8")
print("\n".join(L))
