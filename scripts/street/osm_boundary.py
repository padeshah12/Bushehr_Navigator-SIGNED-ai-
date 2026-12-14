#!/usr/bin/env python3
"""Build the operational Bushehr boundary from OpenStreetMap relation 269575 and the clip polygon.

Decision (project client, 14 Dec 2026, relayed in the task order): the OSM boundary is the OPERATIONAL
boundary of the map. This is not an official or legal boundary and nothing here says so.

Input : the same Geofabrik Iran PBF the tiles are built from (boundary and tiles share one snapshot).
Geometry layers written to --out:
  osm-boundary-269575.geojson  EXACT relation geometry (every member way; includes the maritime limit)
  osm-land-part.geojson        the relation without its maritime-limit ways, plus island coastline rings inside it
  boundary-core.geojson        land part + SEA_KEEP_M of nearby sea, inside the exact relation: what the package must cover
  boundary-clip.geojson/.poly  core + margin (the polygon osmium and Planetiler clip to)
  boundary-meta.json / boundary-report.md   provenance, licence, geometry checks
Needs: osmium CLI, shapely>=2, pyproj. Exit 2 when a hard geometry check fails (the report is still written).
"""
import argparse
import time
import datetime as dt
import hashlib
import json
import subprocess
import sys
from pathlib import Path

from pyproj import Transformer
from shapely.geometry import LineString, MultiPolygon, Polygon, mapping, shape
from shapely.ops import polygonize_full, transform, unary_union
from shapely.validation import explain_validity, make_valid

RELATION = 269575
MARGIN_M = 3000.0    # display/processing margin around the core, kept separate and documented
SEA_KEEP_M = 5000.0  # sea kept around land and islands (inside the relation); open sea beyond is dropped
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
    out, i = [], 0
    while i < len(s):
        if s[i] == "%":
            j = s.find("%", i + 1)
            if j > 0:
                try:
                    out.append(chr(int(s[i + 1:j], 16)))
                    i = j + 1
                    continue
                except ValueError:
                    pass
        out.append(s[i])
        i += 1
    return "".join(out)


def tags_of(field):
    out = {}
    for kv in filter(None, (field or "").split(",")):
        k, _, v = kv.partition("=")
        out[unescape(k)] = unescape(v)
    return out


def parse_opl(text, want_rel=True):
    """Return (relation_fields, ways{id: [node ids]}, way_tags{id: tags}, nodes{id: (lon, lat)})."""
    rel, ways, wtags, nodes = None, {}, {}, {}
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
            wtags[oid] = tags_of(fields.get("T"))
        elif kind == "r" and oid == RELATION and want_rel:
            rel = fields
    return rel, ways, wtags, nodes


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


def describe(g):
    polys = [p for p in (g.geoms if hasattr(g, "geoms") else [g]) if isinstance(p, Polygon)]
    parts = sorted((round(km2(p), 3) for p in polys), reverse=True)
    interiors = [round(km2(Polygon(r)), 3) for p in polys for r in p.interiors]
    minx, miny, maxx, maxy = g.bounds
    return {
        "valid": g.is_valid, "validity_note": explain_validity(g), "polygon_parts": len(polys),
        "largest_parts_km2": parts[:12], "slivers_under_1km2": [x for x in parts if x < SLIVER_KM2],
        "holes": len(interiors), "hole_areas_km2": interiors[:12], "area_km2": round(km2(g), 3),
        "bounds_lonlat_WSEN": [round(v, 6) for v in (minx, miny, maxx, maxy)],
        "vertices": sum(len(p.exterior.coords) + sum(len(r.coords) for r in p.interiors) for p in polys),
    }


T0 = time.time()


def log(msg):
    print(f"[{time.time() - T0:7.1f}s] {msg}", flush=True)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--pbf", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--margin-m", type=float, default=MARGIN_M)
    ap.add_argument("--sea-keep-m", type=float, default=SEA_KEEP_M)
    ap.add_argument("--compare", nargs="*", default=[], help="GeoJSON files to compare with (informational)")
    a = ap.parse_args()
    out = Path(a.out)
    out.mkdir(parents=True, exist_ok=True)
    started = dt.datetime.now(dt.timezone.utc).isoformat(timespec="seconds")
    fails, checks, warnings = [], {}, []

    # tags-filter keeps every admin_level=4 relation WITH its member ways and nodes (osmium default);
    # `osmium getid -r` exited 1 silently on this snapshot, so it is not used.
    work = out / "admin4.osm.pbf"
    subprocess.run(["osmium", "tags-filter", "--overwrite", "-o", str(work), a.pbf, "r/admin_level=4"], check=True)
    opl = subprocess.run(["osmium", "cat", str(work), "-f", "opl"], check=True, capture_output=True, text=True).stdout
    log(f"admin4 opl {len(opl) // 1_000_000} MB")
    rel, ways, wtags, nodes = parse_opl(opl)
    log(f"parsed {len(ways)} ways {len(nodes)} nodes")
    work.unlink()
    if rel is None:
        sys.exit(f"relation {RELATION} is not in {a.pbf}")
    tags = tags_of(rel.get("T"))
    outer_ids, inner_ids, other = [], [], []
    for m in filter(None, rel.get("M", "").split(",")):
        ref, _, role = m.partition("@")
        if ref[0] == "w":
            (inner_ids if role == "inner" else outer_ids).append(int(ref[1:]))
        else:
            other.append(m)
    missing_ways = [w for w in outer_ids + inner_ids if w not in ways]
    missing_nodes = sorted({n for w in outer_ids + inner_ids for n in ways.get(w, []) if n not in nodes})

    def is_sea(w):
        t = wtags.get(w, {})
        return t.get("maritime") == "yes" or t.get("boundary") == "maritime" or t.get("border_type") == "territorial_waters"

    signature = {}
    for w in outer_ids:
        t = wtags.get(w, {})
        key = ",".join(f"{k}={t[k]}" for k in ("natural", "maritime", "boundary", "border_type", "admin_level") if k in t) or "(untagged)"
        signature[key] = signature.get(key, 0) + 1
    checks["relation"] = {
        "id": RELATION, "version": int(rel.get("v", 0)), "timestamp": rel.get("t"), "changeset": rel.get("c"),
        "tags": tags, "member_ways_outer": len(outer_ids), "member_ways_inner": len(inner_ids),
        "other_members_ignored": len(other), "member_way_tag_signatures": signature,
        "member_ways_not_in_snapshot": missing_ways, "member_nodes_not_in_snapshot": len(missing_nodes),
    }
    if tags.get("type") not in ("boundary", "multipolygon") or tags.get("admin_level") != "4":
        fails.append(f"unexpected relation tags: type={tags.get('type')} admin_level={tags.get('admin_level')}")
    if missing_ways or missing_nodes:
        warnings.append(f"{len(missing_ways)} member ways and {len(missing_nodes)} member nodes are not in the Geofabrik "
                        "snapshot (outside its Iran extract?); the exact geometry is assembled from the members that are present")

    def lines_of(ids):
        out_lines = []
        for w in ids:
            pts = [nodes[n] for n in ways.get(w, []) if n in nodes]
            if len(pts) > 1:
                out_lines.append(LineString(pts))
        return out_lines

    def assemble(ids):
        faces, cuts, dangles, invalid = polygonize_full(unary_union(lines_of(ids)))
        gap = 0.0
        if not dangles.is_empty or not cuts.is_empty:
            gap = round(transform(TO_UTM, unary_union([dangles, cuts])).length / 1000, 3)
        return unary_union(list(faces.geoms)), {"rings_closed": gap == 0.0 and invalid.is_empty,
                                               "dangling_or_cut_length_km": gap, "faces": len(faces.geoms)}

    # ---- 1. the exact relation geometry
    full, checks["assembly"] = assemble(outer_ids)
    if not checks["assembly"]["rings_closed"]:
        fails.append(f"member ways do not form closed rings (gap/dangle length {checks['assembly']['dangling_or_cut_length_km']} km)")
    if inner_ids:
        holes, _ = assemble(inner_ids)
        full = full.difference(holes)
    repair = 0.0
    if not full.is_valid:
        fixed = make_valid(full)
        repair = abs(km2(fixed) - km2(full)) / max(km2(full), 1e-9) * 100
        checks["assembly"]["invalid_before_repair"] = explain_validity(full)
        full = fixed
        if repair > 0.1:
            fails.append(f"geometry invalid; repair changed the area by {repair:.3f}%")
    checks["assembly"]["repair_area_change_pct"] = round(repair, 5)
    log("exact relation assembled")
    checks["exact_relation"] = describe(full)
    g = checks["exact_relation"]
    if full.is_empty:
        fails.append("empty geometry")
    minx, miny, maxx, maxy = full.bounds
    if not (49.0 < minx and maxx < 54.5 and 26.0 < miny and maxy < 31.0):
        fails.append("bounds are not plausible for Bushehr province")

    # ---- 2. land part = (landmass from OSM coastline) inside the exact relation.
    # OSM coastline keeps land on its LEFT. Polygonize coastline + a frame, then call a face land when coastline
    # samples have it on their left. The relation's own maritime-limit ways are not needed for this.
    land_main, land_assembly = assemble([w for w in outer_ids if not is_sea(w)])
    checks["land_assembly_without_maritime_ways"] = {**land_assembly, "maritime_limit_ways": sum(1 for w in outer_ids if is_sea(w))}
    land = None
    try:
        from shapely import STRtree
        from shapely.geometry import Point, box
        fx0, fy0, fx1, fy1 = full.bounds
        frame = box(fx0 - 0.05, fy0 - 0.05, fx1 + 0.05, fy1 + 0.05)
        sub = out / "coast.osm.pbf"
        subprocess.run(["osmium", "extract", "--overwrite", "-b", ",".join(map(str, frame.bounds)), "-o", str(sub), a.pbf], check=True)
        coast = out / "coast-only.osm.pbf"
        subprocess.run(["osmium", "tags-filter", "--overwrite", "-o", str(coast), str(sub), "w/natural=coastline"], check=True)
        copl = subprocess.run(["osmium", "cat", str(coast), "-f", "opl"], check=True, capture_output=True, text=True).stdout
        log(f"coast opl {len(copl) // 1_000_000} MB")
        _, cways, _, cnodes = parse_opl(copl, want_rel=False)
        log(f"coast ways {len(cways)} nodes {len(cnodes)}")
        sub.unlink()
        coast.unlink()
        lines, samples = [], []  # samples: (left point, right point)
        for w, ns in cways.items():
            pts = [cnodes[n] for n in ns if n in cnodes]
            if len(pts) < 2:
                continue
            lines.append(LineString(pts))
            step = max(1, len(pts) // 40)
            for i in range(0, len(pts) - 1, step):
                (x0, y0), (x1, y1) = pts[i], pts[i + 1]
                dx, dy = x1 - x0, y1 - y0
                ln = (dx * dx + dy * dy) ** 0.5
                if ln == 0:
                    continue
                mx, my = (x0 + x1) / 2, (y0 + y1) / 2
                nx, ny = -dy / ln * 2e-4, dx / ln * 2e-4
                samples.append((Point(mx + nx, my + ny), Point(mx - nx, my - ny)))
        clipped = [l.intersection(frame) for l in lines]
        net = unary_union(clipped + [frame.exterior])
        log(f"noded {len(clipped)} coast lines; polygonizing")
        faces, cuts, dangles, _inv = polygonize_full(net)
        log(f"{len(faces.geoms)} faces")
        facelist = list(faces.geoms)
        tree = STRtree(facelist)
        votes = [[0, 0] for _ in facelist]
        for left, right in samples:
            for idx in tree.query(left, predicate="within"):
                votes[int(idx)][0] += 1
            for idx in tree.query(right, predicate="within"):
                votes[int(idx)][1] += 1
        land_faces = [f for f, (l, r) in zip(facelist, votes) if l > r]
        contested = sum(1 for l, r in votes if l and r and min(l, r) > 0.1 * max(l, r))
        landmass = unary_union(land_faces) if land_faces else Polygon()
        log("votes done; intersecting landmass with relation")
        land = landmass.intersection(full)
        log("land derived")
        checks["coastline_landmass"] = {"coastline_ways_in_frame": len(lines), "faces": len(facelist), "land_faces": len(land_faces),
                                        "faces_with_conflicting_votes": contested,
                                        "dangling_coastline_km": round(transform(TO_UTM, dangles).length / 1000, 2) if not dangles.is_empty else 0.0}
        if land.is_empty:
            land = None
    except Exception as exc:  # report, do not hide
        warnings.append(f"land part could not be derived from the coastline: {exc!r}")
        land = None
    if land is None:
        warnings.append("land part not separated; the package covers the whole exact relation (including its sea)")
    checks["land_part"] = describe(land) if land is not None else None
    if land is not None and not (18000 < checks["land_part"]["area_km2"] < 27500):
        warnings.append(f"land part {checks['land_part']['area_km2']} km2 is outside the plausible 18,000-27,500 km2 range; "
                        "not trusted, the package covers the whole exact relation")
        checks["land_part_rejected"] = checks["land_part"]
        checks["land_part"], land = None, None

    # ---- 3. core = land + nearby sea, inside the exact relation; clip = core + margin
    if land is not None:
        log("buffering land")
        core = transform(FROM_UTM, transform(TO_UTM, land).simplify(20.0).buffer(a.sea_keep_m, 8)).intersection(full)
        log("core done")
    else:
        core = full
    checks["core"] = {**describe(core), "sea_keep_m": a.sea_keep_m if land is not None else None,
                      "removed_open_sea_km2": round(km2(full) - km2(core), 1)}
    utm = transform(TO_UTM, core)
    clip = transform(FROM_UTM, utm.buffer(a.margin_m, 16).simplify(25.0, preserve_topology=True))
    cb = clip.bounds
    checks["clip"] = {"margin_m": a.margin_m, "area_km2": round(km2(clip), 3), "margin_area_km2": round(km2(clip) - km2(core), 3),
                      "bbox_wsen": [round(v, 5) for v in cb], "simplify_m": 25.0,
                      "contains_core": bool(clip.buffer(1e-9).contains(core))}
    if not checks["clip"]["contains_core"]:
        fails.append("clip polygon does not contain the core")
    ref = checks["land_part"] or checks["exact_relation"]
    if not (18000 < ref["area_km2"] < 45000):
        fails.append(f"area {ref['area_km2']} km2 is outside the plausible range for Bushehr")

    # ---- informational comparison with other candidates
    comp = {}
    for path in a.compare:
        p = Path(path)
        if not p.is_file():
            continue
        o = unary_union([shape(f["geometry"]) for f in json.loads(p.read_text())["features"]])
        for label, mine in (("exact_relation", full), ("land_part", land)):
            if mine is None:
                continue
            inter, uni = km2(mine.intersection(o)), km2(mine.union(o))
            comp[f"{p.name} vs {label}"] = {"other_area_km2": round(km2(o), 1), "iou": round(inter / uni, 5),
                                           "only_in_ours_km2": round(km2(mine.difference(o)), 1),
                                           "only_in_other_km2": round(km2(o.difference(mine)), 1)}
    checks["informational_comparison"] = comp

    props = {"source": "OpenStreetMap", "relation": RELATION, "version": checks["relation"]["version"],
             "timestamp": checks["relation"]["timestamp"], "name": tags.get("name"), "name:en": tags.get("name:en"),
             "license": "ODbL-1.0", "attribution": "© OpenStreetMap contributors",
             "status": "operational boundary (OSM-based); not an official or legal boundary"}

    def write_geojson(name, geom, extra=None):
        (out / name).write_text(json.dumps({"type": "FeatureCollection", "features": [
            {"type": "Feature", "properties": {**props, **(extra or {})}, "geometry": mapping(geom)}]}, ensure_ascii=False), encoding="utf-8")

    write_geojson("osm-boundary-269575.geojson", full, {"layer": "exact relation geometry (includes maritime limit)"})
    if land is not None:
        write_geojson("osm-land-part.geojson", land, {"layer": "relation without maritime-limit ways + island rings"})
    write_geojson("boundary-core.geojson", core, {"layer": "land + sea_keep_m of sea, inside the relation"})
    write_geojson("boundary-clip.geojson", clip, {"layer": "core + margin_m", "margin_m": a.margin_m})
    (out / "boundary-clip.poly").write_text(poly_file(clip if isinstance(clip, (Polygon, MultiPolygon)) else unary_union(clip)), encoding="utf-8")
    (out / "bbox.json").write_text(json.dumps({"bbox": checks["clip"]["bbox_wsen"]}), encoding="utf-8")

    src = Path(a.pbf + ".source.txt")
    info = dict(l.split("=", 1) for l in src.read_text().splitlines() if "=" in l) if src.is_file() else {}
    names = ["osm-boundary-269575.geojson", "boundary-core.geojson", "boundary-clip.geojson", "boundary-clip.poly"] + (["osm-land-part.geojson"] if land is not None else [])
    meta = {
        "decision": {"boundary": "OpenStreetMap relation 269575 is the operational boundary of the map",
                     "decided_by": "project client, relayed by the project's coding partner (ChatGPT)", "date": "2026-12-14",
                     "claim": "operational, OSM-based; NO claim that it is official or legally authoritative"},
        "osm_source_snapshot": {"file": "Geofabrik Iran PBF", "url": info.get("url"), "retrieved_utc": info.get("retrieved_utc"),
                                "pbf_sha256": info.get("local_sha256"), "provider_md5": info.get("provider_md5")},
        "license": {"data": "Open Database License 1.0", "attribution": "© OpenStreetMap contributors",
                    "copyright": "https://www.openstreetmap.org/copyright", "text": "https://opendatacommons.org/licenses/odbl/1-0/"},
        "checks": checks, "warnings": warnings, "hard_failures": fails,
        "files": {n: sha256(out / n) for n in names},
        "run_started_utc": started, "run_finished_utc": dt.datetime.now(dt.timezone.utc).isoformat(timespec="seconds"),
    }
    (out / "boundary-meta.json").write_text(json.dumps(meta, indent=2, ensure_ascii=False), encoding="utf-8")
    r = checks["relation"]
    lp = checks["land_part"]
    md = [
        "## OSM boundary (operational, not official)", "",
        f"- relation r{RELATION} · version {r['version']} · timestamp {r['timestamp']} · changeset {r['changeset']}",
        f"- tags: { {k: v for k, v in tags.items() if k in ('name', 'name:en', 'admin_level', 'boundary', 'type', 'ISO3166-2', 'wikidata')} }",
        f"- snapshot: {info.get('url')} retrieved {info.get('retrieved_utc')} sha256 {info.get('local_sha256')}",
        f"- members: {r['member_ways_outer']} outer ways, {r['member_ways_inner']} inner ways, {r['other_members_ignored']} other members ignored; "
        f"way tag signatures {r['member_way_tag_signatures']}; not in snapshot: {len(missing_ways)} ways {missing_ways[:10]}",
        f"- exact relation: rings closed {checks['assembly']['rings_closed']} (gap {checks['assembly']['dangling_or_cut_length_km']} km), "
        f"valid {g['valid']} ({g['validity_note']}), repair {checks['assembly']['repair_area_change_pct']}%, "
        f"parts {g['polygon_parts']} {g['largest_parts_km2']}, slivers {g['slivers_under_1km2']}, holes {g['holes']}, "
        f"area {g['area_km2']} km², bounds {g['bounds_lonlat_WSEN']}, {g['vertices']} vertices",
        f"- land part: {('area %s km², parts %s, valid %s, islands %s' % (lp['area_km2'], lp['polygon_parts'], lp['valid'], checks.get('islands'))) if lp else 'not separated'}",
        f"- core (land + {a.sea_keep_m:.0f} m sea): {checks['core']['area_km2']} km², open sea removed {checks['core']['removed_open_sea_km2']} km²",
        f"- clip = core + {a.margin_m:.0f} m margin: {checks['clip']['area_km2']} km² (margin {checks['clip']['margin_area_km2']} km²), bbox {checks['clip']['bbox_wsen']}",
        f"- comparison (informational): {comp}",
        f"- warnings: {warnings or 'none'}",
        f"- hard failures: {fails or 'none'}",
    ]
    (out / "boundary-report.md").write_text("\n".join(md) + "\n", encoding="utf-8")
    print("\n".join(md))
    if fails:
        sys.exit(2)


if __name__ == "__main__":
    main()
