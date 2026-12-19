#!/usr/bin/env python3
"""Province routing area: the OSM-based OPERATIONAL boundary (relation 269575, boundary-core.geojson) buffered by a margin so that
roads crossing the border and the first kilometres of neighbouring roads are in the graph. Not an official or legal boundary.
Usage: province_area.py boundary-core.geojson out.geojson [margin_degrees=0.1]"""
import json, sys
from shapely.geometry import shape, mapping
from shapely.ops import unary_union

src, out = sys.argv[1], sys.argv[2]
margin = float(sys.argv[3]) if len(sys.argv) > 3 else 0.1
d = json.load(open(src))
geoms = []
def collect(o):
    t = o.get("type")
    if t == "FeatureCollection":
        for f in o["features"]: collect(f)
    elif t == "Feature": collect(o["geometry"])
    elif t in ("Polygon", "MultiPolygon"): geoms.append(shape(o))
    elif t == "GeometryCollection":
        for g in o["geometries"]: collect(g)
collect(d)
if not geoms: sys.exit("no polygon in " + src)
u = unary_union(geoms)
b = u.buffer(margin).simplify(0.001)
json.dump({"type": "Feature", "properties": {"note": f"operational OSM boundary + {margin} deg margin; not official"}, "geometry": mapping(b)}, open(out, "w"))
print("input bounds", [round(x, 4) for x in u.bounds], "area_deg2", round(u.area, 4))
print("buffered bounds", [round(x, 4) for x in b.bounds], "margin_deg", margin, "valid", b.is_valid)
