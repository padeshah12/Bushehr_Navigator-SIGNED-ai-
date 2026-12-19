#!/usr/bin/env python3
"""Adds a Valhalla routing graph to an assembled Bushehr street package (directory with manifest.json).
The package store keeps files FLAT (FileNames.isSafe), so the graph is stored as `routing-graph.tar`.
Usage: add_graph_to_package.py PKGDIR GRAPH.tar VERSION [--engine-version 3.9.1] [--note TEXT]
Nothing else in the manifest changes except `version` (must be higher than the installed one, or the store will not replace it)."""
import argparse, hashlib, json, os, shutil, sys

ap = argparse.ArgumentParser()
ap.add_argument("pkg"); ap.add_argument("graph"); ap.add_argument("version", type=int)
ap.add_argument("--engine-version", default="3.9.1"); ap.add_argument("--note", default="")
a = ap.parse_args()
mp = os.path.join(a.pkg, "manifest.json")
m = json.load(open(mp))
old = m.get("version", 0)
if a.version <= old: sys.exit(f"new version {a.version} must exceed current {old}")
name = "routing-graph.tar"
shutil.copyfile(a.graph, os.path.join(a.pkg, name))
h = hashlib.sha256(open(a.graph, "rb").read()).hexdigest()
m["layers"]["routingGraph"] = {
    "status": "included", "file": name, "sha256": h, "engine": "valhalla", "engineVersion": a.engine_version,
    "sizeBytes": os.path.getsize(a.graph),
    "note": a.note or "Valhalla tile_extract built from the audited OSM snapshot. ODbL redistribution review is still open.",
}
m["version"] = a.version
json.dump(m, open(mp, "w"), indent=2, ensure_ascii=False)
print(json.dumps({"old_version": old, "version": a.version, "graph_sha256": h, "bytes": os.path.getsize(a.graph)}))
