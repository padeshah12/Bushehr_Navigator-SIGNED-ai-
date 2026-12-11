#!/usr/bin/env python3
"""Fetch independent OCHA COD-AB and OSM Bushehr Province boundary candidates."""
import io, json, os, sys, urllib.request, zipfile
from pathlib import Path

ROOT=Path(__file__).resolve().parents[1]
OUT=ROOT/"data"/"boundaries"
OUT.mkdir(parents=True, exist_ok=True)
UA="BushehrNavigatorBoundaryQA/0.1 (open-source mapping project)"

def get(url):
    req=urllib.request.Request(url, headers={"User-Agent":UA})
    with urllib.request.urlopen(req, timeout=120) as r:
        return r.read()

print("[1/3] Query HDX CKAN for OCHA Iran COD-AB resources")
meta=json.loads(get("https://data.humdata.org/api/3/action/package_show?id=cod-ab-irn"))
if not meta.get("success"): raise SystemExit("HDX package_show failed")
resources=meta["result"]["resources"]
candidates=[x for x in resources if "geojson" in (str(x.get("format",""))+" "+str(x.get("name",""))+" "+str(x.get("url",""))).lower()]
if not candidates: raise SystemExit("No GeoJSON resource found in HDX package metadata; inspect current package manually.")
resource=next((x for x in candidates if "geojson.zip" in str(x.get("url","")).lower()), candidates[0])
url=resource["url"]
print("Downloading:", resource.get("name"), url)
blob=get(url)
features=[]
if zipfile.is_zipfile(io.BytesIO(blob)):
    with zipfile.ZipFile(io.BytesIO(blob)) as z:
        names=[n for n in z.namelist() if n.lower().endswith((".geojson",".json"))]
        if not names: raise SystemExit("Downloaded OCHA archive contains no GeoJSON/JSON resource.")
        for name in names:
            obj=json.loads(z.read(name))
            features += obj.get("features",[]) if obj.get("type")=="FeatureCollection" else [obj]
else:
    obj=json.loads(blob)
    features=obj.get("features",[]) if obj.get("type")=="FeatureCollection" else [obj]
matches=[]
for f in features:
    props=f.get("properties") or {}
    text=" ".join(str(v) for v in props.values()).casefold()
    if "bushehr" in text or "بوشهر" in text:
        matches.append(f)
if len(matches)!=1:
    raise SystemExit(f"Expected one Bushehr feature in OCHA Admin-1 dataset, found {len(matches)}; inspect properties manually.")
ocha={"type":"FeatureCollection","name":"OCHA COD-AB Iran Admin 1 — Bushehr","features":matches}
(OUT/"ocha-bushehr-admin1.geojson").write_text(json.dumps(ocha,ensure_ascii=False),encoding="utf-8")
(OUT/"sources.json").write_text(json.dumps({"ocha":{"dataset":"cod-ab-irn","resource_name":resource.get("name"),"resource_url":url,"resource_id":resource.get("id"),"retrieved_utc":__import__("datetime").datetime.now(__import__("datetime").timezone.utc).isoformat(),"license_note":"Review current HDX/OCHA resource license before redistribution."}},ensure_ascii=False,indent=2),encoding="utf-8")
print("[2/3] Download OSM relation 269575 through Overpass")
query='[out:json][timeout:180];relation(269575);out geom;'
req=urllib.request.Request("https://overpass-api.de/api/interpreter",data=query.encode(),headers={"User-Agent":UA,"Content-Type":"application/x-www-form-urlencoded"})
with urllib.request.urlopen(req,timeout=240) as response: osm=json.loads(response.read())
(OUT/"osm-bushehr-relation.json").write_text(json.dumps(osm),encoding="utf-8")
print("[3/3] Convert OSM relation to GeoJSON")
try:
    import osm2geojson
except ImportError:
    raise SystemExit("Install requirements first: python -m pip install -r requirements-boundary.txt")
geo=osm2geojson.json2geojson(osm)
fs=geo.get("features",[])
if not fs: raise SystemExit("OSM relation conversion produced no features.")
(OUT/"osm-bushehr-admin1.geojson").write_text(json.dumps({"type":"FeatureCollection","features":fs},ensure_ascii=False),encoding="utf-8")
print("Boundary candidates saved under data/boundaries/. Review, compare and do not auto-correct.")
