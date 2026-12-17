#!/usr/bin/env python3
"""Small synthetic regression test for the OSM-to-JSONL place converter."""
import json
import subprocess
import sys
import tempfile
from pathlib import Path


def feature(geometry, properties):
    return {"type": "Feature", "geometry": geometry, "properties": properties}


def main():
    script = Path(__file__).with_name("convert-osm-places.py")
    boundary = {
        "type": "FeatureCollection",
        "features": [{
            "type": "Feature",
            "properties": {"name": "test"},
            "geometry": {
                "type": "Polygon",
                "coordinates": [[[50, 27], [52, 27], [52, 29], [50, 29], [50, 27]]],
            },
        }],
    }
    rows = [
        feature({"type": "Point", "coordinates": [51, 28]}, {
            "name": "Borazjan School", "name:fa": "مدرسه برازجان",
            "name:en": "Borazjan School", "amenity": "school",
            "addr:city": "برازجان",
        }),
        feature({"type": "Point", "coordinates": [51.1, 28.1]}, {
            "amenity": "pharmacy",
        }),
        feature({"type": "Point", "coordinates": [53, 30]}, {
            "name": "Outside POI", "amenity": "cafe",
        }),
        feature({"type": "Point", "coordinates": [50.5, 28.5]}, {
            "place": "village", "brand": "Only A Brand",
        }),
        feature({"type": "Point", "coordinates": [50.6, 28.6]}, {
            "place": "village", "name": "روستای آزمایش",
        }) | {"id": "n42"},
        feature({"type": "Polygon", "coordinates": [[[50.9, 28.9], [51.0, 28.9], [51.0, 29.0], [50.9, 29.0], [50.9, 28.9]]]}, {
            "place": "village", "name": "روستای مساحتی",
        }) | {"id": "a1000"},
        feature({"type": "Point", "coordinates": [50.7, 28.7]}, {
            "name": "سه راه آزمایش", "barrier": "gate",
        }) | {"id": "n7"},
        feature({"type": "LineString", "coordinates": [[50.2, 27.2], [50.8, 27.8]]}, {
            "name": "خیابان آزمایش", "highway": "residential",
        }),
    ]
    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        boundary_path = root / "boundary.geojson"
        input_path = root / "features.geojsonseq"
        output_path = root / "places.jsonl"
        boundary_path.write_text(json.dumps(boundary, ensure_ascii=False), encoding="utf-8")
        with input_path.open("w", encoding="utf-8") as stream:
            for row in rows:
                stream.write("\x1e" + json.dumps(row, ensure_ascii=False) + "\n")

        subprocess.run([
            sys.executable, str(script), "--input", str(input_path),
            "--boundary", str(boundary_path), "--output", str(output_path),
        ], check=True, capture_output=True, text=True)
        records = [json.loads(line) for line in output_path.read_text(encoding="utf-8").splitlines()]

    assert len(records) == 5, records
    areas = next(row for row in records if row["name"] == "روستای مساحتی")
    assert areas["osmId"] == "w500", areas
    assert next(row for row in records if row["name"] == "سه راه آزمایش")["category"] == "other"
    village = next(row for row in records if row["category"] == "place:village")
    assert village["name"] == "روستای آزمایش" and village["osmId"] == "n42" and village["nameKey"] == "name", village
    school = next(row for row in records if row["category"] == "amenity:school")
    assert school["name"] == "مدرسه برازجان", school
    assert "Borazjan School" in school["aliases"], school
    assert school["city"] == "برازجان", school
    road = next(row for row in records if row["category"] == "road")
    assert road["name"] == "خیابان آزمایش", road
    assert 27 <= road["latitude"] <= 29 and 50 <= road["longitude"] <= 52, road
    print("PASS: Persian name preference, aliases, city, road geometry, and boundary filtering")


if __name__ == "__main__":
    main()
