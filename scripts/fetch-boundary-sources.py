#!/usr/bin/env python3
"""Fetch independent OCHA COD-AB and OSM Bushehr Province boundary candidates."""
import hashlib
import io
import json
import os
import urllib.request
import zipfile
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "data" / "boundaries"
OUT.mkdir(parents=True, exist_ok=True)
UA = "BushehrNavigatorBoundaryQA/0.2 (open-source mapping project)"


def get(url, data=None, content_type=None):
    headers = {"User-Agent": UA}
    if content_type:
        headers["Content-Type"] = content_type
    req = urllib.request.Request(url, data=data, headers=headers)
    with urllib.request.urlopen(req, timeout=240) as response:
        return response.read(), dict(response.headers.items())


def sha256(blob):
    return hashlib.sha256(blob).hexdigest()


print("[1/3] Query HDX CKAN for OCHA Iran COD-AB resources")
meta_blob, _ = get("https://data.humdata.org/api/3/action/package_show?id=cod-ab-irn")
meta = json.loads(meta_blob)
if not meta.get("success"):
    raise SystemExit("HDX package_show failed")
package = meta["result"]
resources = package.get("resources", [])
candidates = [
    item for item in resources
    if "geojson" in (
        str(item.get("format", "")) + " " +
        str(item.get("name", "")) + " " +
        str(item.get("url", ""))
    ).lower()
]
if not candidates:
    raise SystemExit("No GeoJSON resource found in HDX package metadata; inspect current package manually.")
resource = next(
    (item for item in candidates if "geojson.zip" in str(item.get("url", "")).lower()),
    candidates[0],
)
url = resource["url"]
print("Downloading:", resource.get("name"), url)
blob, _ = get(url)
features = []
if zipfile.is_zipfile(io.BytesIO(blob)):
    with zipfile.ZipFile(io.BytesIO(blob)) as archive:
        names = [name for name in archive.namelist() if name.lower().endswith((".geojson", ".json"))]
        if not names:
            raise SystemExit("Downloaded OCHA archive contains no GeoJSON/JSON resource.")
        for name in names:
            obj = json.loads(archive.read(name))
            features += obj.get("features", []) if obj.get("type") == "FeatureCollection" else [obj]
else:
    obj = json.loads(blob)
    features = obj.get("features", []) if obj.get("type") == "FeatureCollection" else [obj]

def normalized_key(value):
    return "".join(ch for ch in str(value).lower() if ch.isalnum())


matches = []
for feature in features:
    properties = feature.get("properties") or {}
    props = {normalized_key(key): value for key, value in properties.items()}
    admin1_names = [
        str(value).casefold()
        for key, value in props.items()
        if key in ("admin1name", "admin1name1", "admin1name2", "adm1name")
    ]
    admin2_values = [
        value for key, value in props.items()
        if key in ("admin2name", "admin2name1", "admin2name2", "adm2name")
    ]
    admin_level = str(props.get("adminlevel", props.get("admin_level", ""))).strip()
    is_bushehr_admin1 = any("bushehr" in name or "بوشهر" in name for name in admin1_names)
    has_no_admin2 = not admin2_values or all(value in (None, "") for value in admin2_values)
    if is_bushehr_admin1 and (has_no_admin2 or admin_level == "1"):
        matches.append(feature)

if len(matches) != 1:
    print("Matched OCHA feature properties (first five):")
    shown = 0
    for feature in features:
        properties = feature.get("properties") or {}
        values = " ".join(str(value) for value in properties.values()).casefold()
        if "bushehr" in values or "بوشهر" in values:
            print(json.dumps(properties, ensure_ascii=False, sort_keys=True))
            shown += 1
            if shown >= 5:
                break
    raise SystemExit(
        f"Expected exactly one Bushehr Admin-1 feature, found {len(matches)}; inspect OCHA field names and levels."
    )

# All Admin-1 polygons, only so the extent report can name the neighbouring provinces the rectangle cuts into.
admin1_all = []
for feature in features:
    properties = feature.get("properties") or {}
    props = {normalized_key(key): value for key, value in properties.items()}
    admin2_values = [v for k, v in props.items() if k in ("admin2name", "admin2name1", "admin2name2", "adm2name")]
    if all(v in (None, "") for v in admin2_values):
        admin1_all.append(feature)
(OUT / "ocha-iran-admin1-all.geojson").write_text(
    json.dumps({"type": "FeatureCollection", "features": admin1_all}, ensure_ascii=False), encoding="utf-8"
)

ocha = {
    "type": "FeatureCollection",
    "name": "OCHA COD-AB Iran Admin 1 — Bushehr",
    "features": matches,
}
(OUT / "ocha-bushehr-admin1.geojson").write_text(
    json.dumps(ocha, ensure_ascii=False), encoding="utf-8"
)

osm_source = {
    "relation_id": 269575,
    "source_url": "https://www.openstreetmap.org/relation/269575",
    "license": "Open Database License 1.0 (ODbL)",
    "attribution": "© OpenStreetMap contributors",
}
if os.environ.get("SKIP_OVERPASS", "0") == "1":
    print("[2/3] Reuse the committed OSM-derived province candidate; skip slow Overpass refresh")
    candidate_path = OUT / "bushehr-osm-admin4.geojson"
    if not candidate_path.is_file():
        raise SystemExit("Missing committed OSM boundary candidate: " + str(candidate_path))
    osm_source["candidate_path"] = str(candidate_path.relative_to(ROOT))
    osm_source["candidate_sha256"] = sha256(candidate_path.read_bytes())
else:
    print("[2/3] Download OSM relation 269575 through Overpass")
    query = "[out:json][timeout:180];relation(269575);out geom;"
    osm_blob, _ = get(
        "https://overpass-api.de/api/interpreter",
        data=query.encode(),
        content_type="application/x-www-form-urlencoded",
    )
    osm = json.loads(osm_blob)
    (OUT / "osm-bushehr-relation.json").write_text(
        json.dumps(osm, ensure_ascii=False), encoding="utf-8"
    )

    print("[3/3] Convert OSM relation to GeoJSON")
    try:
        import osm2geojson
    except ImportError:
        raise SystemExit("Install requirements first: python -m pip install -r requirements-boundary.txt")
    geo = osm2geojson.json2geojson(osm)
    osm_features = geo.get("features", [])
    if not osm_features:
        raise SystemExit("OSM relation conversion produced no features.")
    osm_geojson = OUT / "osm-bushehr-admin1.geojson"
    osm_geojson.write_text(
        json.dumps({"type": "FeatureCollection", "features": osm_features}, ensure_ascii=False),
        encoding="utf-8",
    )
    osm_source["download_sha256"] = sha256(osm_blob)
    osm_source["geojson_sha256"] = sha256(osm_geojson.read_bytes())
    osm_source["overpass_url"] = "https://overpass-api.de/api/interpreter"

sources = {
    "retrieved_utc": datetime.now(timezone.utc).isoformat(),
    "ocha": {
        "dataset_id": package.get("id"),
        "dataset_title": package.get("title"),
        "metadata_modified": package.get("metadata_modified"),
        "license_id": package.get("license_id"),
        "license_title": package.get("license_title"),
        "license_url": package.get("license_url"),
        "resource_name": resource.get("name"),
        "resource_id": resource.get("id"),
        "resource_format": resource.get("format"),
        "resource_url": url,
        "download_sha256": sha256(blob),
        "note": "Review the current source license and attribution terms before redistribution.",
    },
    "osm": osm_source,
}
(OUT / "sources.json").write_text(
    json.dumps(sources, ensure_ascii=False, indent=2), encoding="utf-8"
)
print("Boundary candidates and source provenance saved under data/boundaries/.")
print("Review licenses, geometry differences and all MultiPolygon parts; do not auto-correct.")
