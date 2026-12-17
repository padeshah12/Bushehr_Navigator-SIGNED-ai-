#!/usr/bin/env python3
"""Convert Osmium GeoJSON Text Sequence into Bushehr offline-search JSONL.

The input must be generated from a reviewed provincial extract. No records are
invented: unnamed objects and features outside the reviewed boundary are skipped.
"""
from __future__ import annotations

import argparse
import json
import sys
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Iterator

from shapely.geometry import shape
from shapely.prepared import prep


NAME_KEYS = (
    "name:fa", "name", "name:en", "official_name", "short_name",
    "alt_name", "loc_name", "old_name", "int_name", "brand", "operator",
)
# A settlement name must come from a real name tag, never from brand/operator fallbacks.
PLACE_NAME_KEYS = ("name:fa", "name", "name:en", "official_name")
# is_in is free text such as "bushehr province iran": not a city, so it is not used
CITY_KEYS = ("addr:city", "addr:town", "addr:village", "is_in:city")

CATEGORY_RULES = (
    ("place", None),
    ("amenity", None),
    ("shop", None),
    ("tourism", None),
    ("leisure", None),
    ("healthcare", None),
    ("emergency", None),
    ("public_transport", "public_transport"),
    ("railway", "railway"),
    ("aeroway", "aeroway"),
    ("office", "office"),
    ("craft", "craft"),
    ("highway", "road"),
)


def first_nonempty(tags: dict[str, Any], keys: tuple[str, ...]) -> str:
    for key in keys:
        value = tags.get(key)
        if isinstance(value, str) and value.strip():
            return value.strip()
    return ""


def name_source(tags: dict[str, Any], keys: tuple[str, ...]) -> str:
    for key in keys:
        value = tags.get(key)
        if isinstance(value, str) and value.strip():
            return key
    return ""


def classify(tags: dict[str, Any]) -> str:
    for key, fixed in CATEGORY_RULES:
        value = tags.get(key)
        if isinstance(value, str) and value.strip():
            return fixed or f"{key}:{value.strip()}"
    # named object kept only because it is part of a filtered way (a named junction, gate, ...): no real category
    return "other"


def osm_object_id(raw: Any) -> str:
    """osmium's type_id is n<id>, w<id>, r<id> or a<area id>; areas come from ways (even) or relations (odd)."""
    text = str(raw or "")
    if text[:1] == "a" and text[1:].isdigit():
        number = int(text[1:])
        return f"w{number // 2}" if number % 2 == 0 else f"r{number // 2}"
    return text


def iter_features(path: Path) -> Iterator[dict[str, Any]]:
    with path.open("r", encoding="utf-8") as stream:
        for line_number, raw in enumerate(stream, 1):
            raw = raw.strip().lstrip("\x1e")
            if not raw:
                continue
            try:
                item = json.loads(raw)
            except json.JSONDecodeError as exc:
                raise ValueError(f"Invalid GeoJSON sequence at line {line_number}: {exc}") from exc
            if item.get("type") == "Feature":
                yield item


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--input", required=True, type=Path, help="Osmium GeoJSONSeq export")
    parser.add_argument("--boundary", required=True, type=Path, help="Reviewed Bushehr GeoJSON boundary")
    parser.add_argument("--output", required=True, type=Path, help="Output UTF-8 JSON Lines dataset")
    args = parser.parse_args()

    if not args.input.is_file() or not args.boundary.is_file():
        parser.error("input and boundary files must exist")

    boundary_doc = json.loads(args.boundary.read_text(encoding="utf-8"))
    features = boundary_doc.get("features", []) if boundary_doc.get("type") == "FeatureCollection" else [boundary_doc]
    polygons = [shape(f["geometry"]) for f in features if f.get("geometry")]
    if not polygons:
        parser.error("boundary contains no polygon geometry")
    from shapely.ops import unary_union
    boundary = unary_union(polygons)
    if boundary.is_empty or not boundary.is_valid:
        parser.error("boundary geometry must be non-empty and valid")
    prepared_boundary = prep(boundary)

    updated_at = datetime.now(timezone.utc).date().isoformat()
    source = "OpenStreetMap contributors (ODbL-1.0)"
    seen: set[tuple[str, str, int, int]] = set()
    counts: Counter[str] = Counter()
    written = 0

    args.output.parent.mkdir(parents=True, exist_ok=True)
    with args.output.open("w", encoding="utf-8", newline="\n") as out:
        for feature in iter_features(args.input):
            tags = feature.get("properties") or {}
            keys = PLACE_NAME_KEYS if tags.get("place") else NAME_KEYS
            name = first_nonempty(tags, keys)
            if not name:
                counts["skipped_unnamed"] += 1
                continue
            geometry_doc = feature.get("geometry")
            if not geometry_doc:
                counts["skipped_no_geometry"] += 1
                continue
            try:
                geom = shape(geometry_doc)
            except Exception:
                counts["skipped_invalid_geometry"] += 1
                continue
            if geom.is_empty or not prepared_boundary.intersects(geom):
                counts["skipped_outside_boundary"] += 1
                continue

            point = geom if geom.geom_type == "Point" else geom.representative_point()
            if not prepared_boundary.covers(point):
                point = geom.intersection(boundary).representative_point()
            if point.is_empty:
                counts["skipped_no_interior_point"] += 1
                continue

            category = classify(tags)
            if category == "road":
                # one record per road name and ~2 km cell: a road is hundreds of OSM segments
                key = (name.casefold(), category, round(point.x * 50), round(point.y * 50))
            else:
                key = (name.casefold(), category, round(point.x * 100000), round(point.y * 100000))
            if key in seen:
                counts["skipped_duplicate"] += 1
                continue
            seen.add(key)

            aliases = []
            for alias_key in NAME_KEYS:
                value = tags.get(alias_key)
                if isinstance(value, str) and value.strip() and value.strip() != name:
                    aliases.append(value.strip())
            aliases = list(dict.fromkeys(aliases))
            city = first_nonempty(tags, CITY_KEYS)
            record = {
                "name": name,
                "category": category,
                "city": city,
                "aliases": " | ".join(aliases),
                "latitude": round(point.y, 7),
                "longitude": round(point.x, 7),
                "source": source,
                "updatedAt": updated_at,
                "osmId": osm_object_id(feature.get("id", "")),
                "nameKey": name_source(tags, keys),
            }
            out.write(json.dumps(record, ensure_ascii=False, separators=(",", ":")) + "\n")
            counts[category] += 1
            written += 1

    print(f"Wrote {written} named, in-boundary records to {args.output}")
    print("Counts: " + json.dumps(counts, ensure_ascii=False, sort_keys=True))
    print("Attribution: © OpenStreetMap contributors")
    print("License: ODbL-1.0; see https://www.openstreetmap.org/copyright")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (OSError, ValueError, json.JSONDecodeError) as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        raise SystemExit(2)
