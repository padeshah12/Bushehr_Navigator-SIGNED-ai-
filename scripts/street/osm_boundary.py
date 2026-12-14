#!/usr/bin/env python3
"""Build the operational Bushehr boundary from OpenStreetMap relation 269575 and a clip polygon.

Decision (project client, 14 Dec 2026, relayed in the task order): the OSM boundary is the
OPERATIONAL boundary of the map. This is not an official or legal boundary and nothing here says so.

Input : the same Geofabrik Iran PBF the tiles are built from (so boundary and tiles share one snapshot).
Output (in --out):
  osm-boundary-269575.geojson   exact boundary, assembled from the relation's member ways
  boundary-clip.geojson / .poly exact boundary + margin (the clip used by osmium and Planetiler)
  boundary-meta.json            relation id/version/timestamp/changeset/tags, PBF source, hashes, geometry checks
  boundary-report.md            human-readable geometry report
Needs: osmium CLI, shapely>=2, pyproj. Exit 2 when the geometry fails the hard checks (report is still written).
"""
import argparse
import datetime as dt
import hashlib
import json
import re
import subprocess
import sys
from pathlib import Path

from pyproj import Transformer
from shapely.geometry import LineString, MultiPolygon, Polygon, mapping, shape
from shapely.ops import linemerge, polygonize_full, transform, unary_union
from shapely.validation import explain_validity

RELATION = 269575
MARGIN_M = 3000.0  # display/processing margin around the exact boundary, kept separate and documented
SLIVER_KM2 = 1.0
TO_UTM = Transformer.from_crs(4326, 32639, always_xy=True).transform
FROM_UTM = Transformer.from_crs(32639, 4326, always_xy=True).transform


def km2(g):
    return transform(TO_UTM, g).area / 1e6


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def unescape(s):
    return re.sub(r"%([0-9a-fA-F]+)%", lambda m: chr(int(m.group(1), 16)), s)


def parse_opl(text):
    """Return (relation_fields, ways{id: [node ids]}, nodes{id: (lon, lat)})."""
    rel, ways, nodes = None, {}, {}
    for line in text.splitlines():
        if not line:
            continue
        kind = line[0]
        parts = line.split(" ")
        oid = int(parts[0][1:])
        fields = {p[0]: p[1:] for p in parts[1:] if p}
        if kind == "n" and "x" in fields and "y" in fields:
            nodes[oid] = (float(fields["x"]), float(fields["y"]))
        elif kind == "w":
            ways[oid] = [int(n[1:]) for n in fields.get("N", "").split(",") if n]
        elif kind == "r" and oid == RELATION:
            rel = fields
    return rel, ways, nodes


def poly_file(geom, name="bushehr-clip"):
    lines = [name]
    polys = list(geom.geoms) if isinstance(geom, MultiPolygon) else [geom]
    n = 0
    for p in polys:
        n += 1
        lines.append(str(n))
        lines += [f"   {x:.7f} {y:.7f}" for x, y in p.exterior.coords]
        lines.append("END")
        for ring in p.interiors:
            n += 1
            lines.append(f"!{n}")
            lines += [f"   {x:.7f} {y:.7f}" for x, y in ring.coords]
            lines.append("END")
    lines.append("END")
    return "\n".join(lines) + "\n"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--pbf", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--margin-m", type=float, default=MARGIN_M)
    ap.add_argument("--compare", nargs="*", default=[], help="GeoJSON files to compare with (informational)")
    a = ap.parse_args()
    out = Path(a.out)
    out.mkdir(parents=True, exist_ok=True)
    started = dt.datetime.now(dt.timezone.utc).isoformat(timespec="seconds")
    fails, checks = [], {}

    rel_pbf = out / "relation-269575.osm.pbf"
    got = subprocess.run(["osmium", "getid", "-r", "--overwrite", "-o", str(rel_pbf), a.pbf, f"r{RELATION}"],
                         capture_output=True, text=True)
    print("osmium getid rc", got.returncode, "stdout:", got.stdout.strip(), "stderr:", got.stderr.strip(), flush=True)
    if got.returncode != 0 or not rel_pbf.is_file():
        # Diagnose: is relation 269575 in this snapshot at all? List the admin_level=4 relations that are.
        cand = out / "admin4-candidates.osm.pbf"
        subprocess.run(["osmium", "tags-filter", "--overwrite", "-o", str(cand), a.pbf, "r/admin_level=4"], check=False)
        listing = subprocess.run(["osmium", "cat", str(cand), "-f", "opl"], capture_output=True, text=True).stdout
        rows = [l.split(" ")[0] + " " + " ".join(p for p in l.split(" ") if p[:1] in "vt" and p[:1] != "") for l in listing.splitlines() if l.startswith("r")]
        names = [l[:600] for l in listing.splitlines() if l.startswith("r") and "name:en=Bushehr" in l or "Bushehr" in l and l.startswith("r")]
        (out / "relation-search.txt").write_text("\n".join(names) or "\n".join(rows), encoding="utf-8")
        print("admin_level=4 relations mentioning Bushehr in this snapshot:\n" + "\n".join(names[:5]), flush=True)
        sys.exit(f"relation {RELATION} could not be extracted from {a.pbf}; see lines above")
    opl = subprocess.run(["osmium", "cat", str(rel_pbf), "-f", "opl"], check=True, capture_output=True, text=True).stdout
    rel, ways, nodes = parse_opl(opl)
    if rel is None:
        sys.exit(f"relation {RELATION} is not in {a.pbf}")

    tags = {}
    for kv in filter(None, rel.get("T", "").split(",")):
        k, _, v = kv.partition("=")
        tags[unescape(k)] = unescape(v)
    members = [m for m in rel.get("M", "").split(",") if m]
    outer_ids, inner_ids, other = [], [], []
    for m in members:
        ref, _, role = m.partition("@")
        if ref[0] == "w":
            (inner_ids if role == "inner" else outer_ids).append(int(ref[1:]))
        else:
            other.append(m)
    missing_ways = [w for w in outer_ids + inner_ids if w not in ways]
    missing_nodes = sorted({n for w in outer_ids + inner_ids for n in ways.get(w, []) if n not in nodes})
    checks["relation"] = {
        "id": RELATION, "version": int(rel.get("v", 0)), "timestamp": rel.get("t"), "changeset": rel.get("c"),
        "user": rel.get("u"), "tags": tags, "member_ways_outer": len(outer_ids), "member_ways_inner": len(inner_ids),
        "other_members_ignored": len(other),
    }
    if tags.get("type") not in ("boundary", "multipolygon") or tags.get("admin_level") != "4":
        fails.append(f"unexpected relation tags: type={tags.get('type')} admin_level={tags.get('admin_level')}")
    if missing_ways or missing_nodes:
        fails.append(f"member data missing in the snapshot: {len(missing_ways)} ways, {len(missing_nodes)} nodes")

    def lines_of(ids):
        return [LineString([nodes[n] for n in ways[w] if n in nodes]) for w in ids if w in ways and len(ways[w]) > 1]

    # ---- assemble: rings must close (gap check), then faces minus inner rings
    outer_union = unary_union(lines_of(outer_ids))
    faces, cuts, dangles, invalid = polygonize_full(outer_union)
    gap_len_km = round(transform(TO_UTM, unary_union([dangles, cuts])).length / 1000, 3) if (not dangles.is_empty or not cuts.is_empty) else 0.0
    checks["assembly"] = {
        "rings_closed": gap_len_km == 0.0 and invalid.is_empty,
        "dangling_or_cut_length_km": gap_len_km, "invalid_rings": len(getattr(invalid, "geoms", [])),
        "faces": len(faces.geoms),
    }
    if not checks["assembly"]["rings_closed"]:
        fails.append(f"member ways do not form closed rings (gap/dangle length {gap_len_km} km)")
    geom = unary_union(list(faces.geoms))
    if inner_ids:
        holes_faces, *_ = polygonize_full(unary_union(lines_of(inner_ids)))
        geom = geom.difference(unary_union(list(holes_faces.geoms)))

    # ---- geometry checks
    valid = geom.is_valid
    why = explain_validity(geom)
    repaired_delta_pct = 0.0
    if not valid:
        from shapely.validation import make_valid
        fixed = make_valid(geom)
        repaired_delta_pct = abs(km2(fixed) - km2(geom)) / max(km2(geom), 1e-9) * 100
        geom = fixed
        if repaired_delta_pct > 0.1:
            fails.append(f"geometry invalid ({why}); repair changed the area by {repaired_delta_pct:.3f}%")
    polys = [p for p in (geom.geoms if hasattr(geom, "geoms") else [geom]) if isinstance(p, Polygon)]
    parts = sorted((round(km2(p), 3) for p in polys), reverse=True)
    interiors = [round(km2(Polygon(r)), 3) for p in polys for r in p.interiors]
    slivers = [x for x in parts if x < SLIVER_KM2]
    minx, miny, maxx, maxy = geom.bounds
    checks["geometry"] = {
        "valid_as_assembled": valid, "validity_note": why, "repair_area_change_pct": round(repaired_delta_pct, 5),
        "polygon_parts": len(polys), "part_areas_km2": parts, "slivers_under_1km2": slivers,
        "holes": len(interiors), "hole_areas_km2": interiors, "area_km2": round(km2(geom), 3),
        "bounds_lonlat_WSEN": [round(v, 6) for v in (minx, miny, maxx, maxy)],
        "vertices": sum(len(p.exterior.coords) + sum(len(r.coords) for r in p.interiors) for p in polys),
    }
    if geom.is_empty or not polys:
        fails.append("empty geometry")
    if not (49.0 < minx and maxx < 54.0 and 26.5 < miny and maxy < 31.0):
        fails.append("bounds are not plausible for Bushehr province")
    if not (20000 < checks["geometry"]["area_km2"] < 27000):
        fails.append(f"area {checks['geometry']['area_km2']} km2 is outside the plausible 20,000-27,000 km2 range")

    # ---- clip = exact + margin (separate, documented)
    utm = transform(TO_UTM, geom)
    clip = transform(FROM_UTM, utm.buffer(a.margin_m, 16).simplify(25.0, preserve_topology=True))
    cminx, cminy, cmaxx, cmaxy = clip.bounds
    checks["clip"] = {
        "margin_m": a.margin_m, "area_km2": round(km2(clip), 3), "margin_area_km2": round(km2(clip) - km2(geom), 3),
        "bbox_wsen": [round(v, 5) for v in (cminx, cminy, cmaxx, cmaxy)], "simplify_m": 25.0,
        "contains_exact_boundary": bool(clip.buffer(1e-9).contains(geom)),
    }
    if not checks["clip"]["contains_exact_boundary"]:
        fails.append("clip polygon does not contain the exact boundary")

    # ---- informational comparison with other candidates
    comp = {}
    for path in a.compare:
        p = Path(path)
        if not p.is_file():
            continue
        o = unary_union([shape(f["geometry"]) for f in json.loads(p.read_text())["features"]])
        inter, uni = km2(geom.intersection(o)), km2(geom.union(o))
        comp[p.name] = {"area_km2": round(km2(o), 1), "iou": round(inter / uni, 5), "only_in_relation_km2": round(km2(geom.difference(o)), 1),
                        "only_in_other_km2": round(km2(o.difference(geom)), 1)}
    checks["informational_comparison"] = comp

    props = {"source": "OpenStreetMap", "relation": RELATION, "version": checks["relation"]["version"],
             "timestamp": checks["relation"]["timestamp"], "name": tags.get("name"), "name:fa": tags.get("name:fa"),
             "license": "ODbL-1.0", "attribution": "© OpenStreetMap contributors",
             "status": "operational boundary (OSM-based); not an official or legal boundary"}
    (out / "osm-boundary-269575.geojson").write_text(json.dumps(
        {"type": "FeatureCollection", "features": [{"type": "Feature", "properties": props, "geometry": mapping(geom)}]},
        ensure_ascii=False), encoding="utf-8")
    (out / "boundary-clip.geojson").write_text(json.dumps(
        {"type": "FeatureCollection", "features": [{"type": "Feature", "properties": {"margin_m": a.margin_m}, "geometry": mapping(clip)}]}), encoding="utf-8")
    (out / "boundary-clip.poly").write_text(poly_file(clip if isinstance(clip, (Polygon, MultiPolygon)) else unary_union(clip)), encoding="utf-8")
    (out / "bbox.json").write_text(json.dumps({"bbox": checks["clip"]["bbox_wsen"]}), encoding="utf-8")
    rel_pbf.unlink()

    src = Path(a.pbf + ".source.txt")
    info = dict(l.split("=", 1) for l in src.read_text().splitlines() if "=" in l) if src.is_file() else {}
    meta = {
        "decision": {"boundary": "OpenStreetMap relation 269575 is the operational boundary of the map",
                     "decided_by": "project client, relayed by the project's coding partner (ChatGPT)", "date": "2026-12-14",
                     "claim": "operational, OSM-based; NO claim that it is official or legally authoritative"},
        "osm_source_snapshot": {"file": "Geofabrik Iran PBF", "url": info.get("url"), "retrieved_utc": info.get("retrieved_utc"),
                                "pbf_sha256": info.get("local_sha256"), "provider_md5": info.get("provider_md5")},
        "license": {"data": "Open Database License 1.0", "attribution": "© OpenStreetMap contributors",
                    "copyright": "https://www.openstreetmap.org/copyright", "text": "https://opendatacommons.org/licenses/odbl/1-0/"},
        "checks": checks, "hard_failures": fails,
        "files": {n: sha256(out / n) for n in ("osm-boundary-269575.geojson", "boundary-clip.geojson", "boundary-clip.poly")},
        "run_started_utc": started, "run_finished_utc": dt.datetime.now(dt.timezone.utc).isoformat(timespec="seconds"),
    }
    (out / "boundary-meta.json").write_text(json.dumps(meta, indent=2, ensure_ascii=False), encoding="utf-8")
    g, r, c = checks["geometry"], checks["relation"], checks["clip"]
    md = [
        "## OSM boundary (operational, not official)", "",
        f"- relation r{RELATION} · version {r['version']} · timestamp {r['timestamp']} · changeset {r['changeset']}",
        f"- tags: {r['tags']}",
        f"- snapshot: {info.get('url')} retrieved {info.get('retrieved_utc')} sha256 {info.get('local_sha256')}",
        f"- members: {r['member_ways_outer']} outer ways, {r['member_ways_inner']} inner ways, {r['other_members_ignored']} other members ignored",
        f"- rings closed: {checks['assembly']['rings_closed']} (dangling/cut length {checks['assembly']['dangling_or_cut_length_km']} km)",
        f"- valid as assembled: {g['valid_as_assembled']} ({g['validity_note']}); repair area change {g['repair_area_change_pct']}%",
        f"- parts: {g['polygon_parts']} {g['part_areas_km2']} km²; slivers < {SLIVER_KM2} km²: {g['slivers_under_1km2']}; holes: {g['holes']}",
        f"- area {g['area_km2']} km² · bounds W,S,E,N {g['bounds_lonlat_WSEN']} · {g['vertices']} vertices",
        f"- clip = boundary + {c['margin_m']:.0f} m margin: {c['area_km2']} km² (margin {c['margin_area_km2']} km²), bbox {c['bbox_wsen']}",
        f"- comparison (informational): {comp}",
        f"- hard failures: {fails or 'none'}",
    ]
    (out / "boundary-report.md").write_text("\n".join(md) + "\n", encoding="utf-8")
    print("\n".join(md))
    if fails:
        sys.exit(2)


if __name__ == "__main__":
    main()
