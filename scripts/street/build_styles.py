#!/usr/bin/env python3
"""Generate the light and dark MapLibre styles for the Bushehr street package.

Targets the OpenMapTiles schema produced by Planetiler's default profile. Everything is local:
- tiles come from {{TILES_URL}} (replaced by the app with a pmtiles://file:// URL),
- glyphs come from {{GLYPHS_URL}} (replaced with a file:// template to the package directory),
- there is no sprite, so points of interest are small circles with text, not icons.

Labels are bilingual: the OSM `name` (Persian in this province) with the English name on a second,
smaller line where one exists and differs. Nothing here reaches the network.
"""
import argparse
import json
from pathlib import Path

SRC = "bushehr"
FONT = ["Vazirmatn-Regular"]
FONT_BOLD = ["Vazirmatn-Bold"]

LIGHT = dict(
    bg="#EFEDE6", water="#9CCBE0", water_line="#8DBCD2", sand="#F0E6C8", rock="#DDD8CB", wood="#C7DDB4",
    grass="#D8E8C6", farm="#E5EBCB", wetland="#CFE3D4", residential="#E6E2D8", industrial="#DAD7D6",
    commercial="#E8DCD8", park="#CDE3B8", building="#D6D0C4", building_line="#C4BDB0", aeroway="#D9D7E2",
    motorway="#F3A95F", motorway_c="#C7782A", trunk="#F7C77E", trunk_c="#C99A4E", primary="#FBE08E",
    primary_c="#C9B063", secondary="#FFFFFF", secondary_c="#BDBDB4", tertiary="#FFFFFF", tertiary_c="#C8C8BF",
    minor="#FFFFFF", minor_c="#CFCFC6", service="#FAFAF8", service_c="#D6D6CE", track="#A98F6A", path="#8F8F8F",
    rail="#8B8B8B", boundary="#8A6F9E", text="#22313A", text_halo="#FFFFFF", water_text="#2F6F8E",
    place_dim="#4B5A63", poi="#B45B2B",
)
DARK = dict(
    bg="#141C21", water="#0B2432", water_line="#0E2C3D", sand="#241F18", rock="#1D2226", wood="#15251E",
    grass="#18271F", farm="#1B2619", wetland="#15272A", residential="#1B2227", industrial="#1A1D22",
    commercial="#221E22", park="#15281F", building="#252C33", building_line="#2E3740", aeroway="#232433",
    motorway="#B8743A", motorway_c="#5C3818", trunk="#A98650", trunk_c="#4F3F20", primary="#9A8A4E",
    primary_c="#463F22", secondary="#586670", secondary_c="#2A333A", tertiary="#4E5B65", tertiary_c="#272F35",
    minor="#414D56", minor_c="#252C32", service="#39444C", service_c="#22292E", track="#6B5C45", path="#6E7880",
    rail="#5E6A73", boundary="#9E86B4", text="#DCE8EC", text_halo="#0F161A", water_text="#7DB5CF",
    place_dim="#A9B8BF", poi="#E0A070",
)


def z(*pairs):
    """Zoom interpolation helper: z((4, 1), (14, 8))."""
    out = ["interpolate", ["exponential", 1.4], ["zoom"]]
    for zoom, value in pairs:
        out += [zoom, value]
    return out


def cls(*names):
    return ["in", ["get", "class"], ["literal", list(names)]]


def not_tunnel():
    return ["!=", ["get", "brunnel"], "tunnel"]


FA = ["coalesce", ["get", "name"], ["get", "name_en"], ["get", "name:latin"], ""]
EN = ["coalesce", ["get", "name_en"], ["get", "name:latin"], ""]


def bilingual():
    """Persian name, plus the English name below it when it exists and differs."""
    return [
        "let", "fa", FA, "en", EN,
        ["case",
         ["all", ["!=", ["var", "en"], ""], ["!=", ["var", "en"], ["var", "fa"]]],
         ["format", ["var", "fa"], {}, "\n", {}, ["var", "en"], {"font-scale": 0.78}],
         ["var", "fa"]],
    ]


def persian_only():
    return ["coalesce", ["get", "name"], ["get", "name_en"], ["get", "name:latin"], ""]


def outside_mask(clip_path, tolerance=0.0004):
    """GeoJSON polygon: everything inside a padded box EXCEPT the clip polygon the tiles were cut with.

    Tiles are cut to the clip polygon, so outside it the style background (land colour) would show even over
    open sea. The mask paints that area as a neutral 'no data' tone instead of letting it pass for land.
    """
    from shapely.geometry import box, mapping, shape
    from shapely.ops import unary_union
    data = json.loads(Path(clip_path).read_text(encoding="utf-8"))
    feats = data.get("features") if data.get("type") == "FeatureCollection" else [data]
    geoms = [shape(f["geometry"] if f.get("type") == "Feature" else f) for f in feats]
    clip = unary_union(geoms)
    minx, miny, maxx, maxy = clip.bounds
    world = box(minx - 3, miny - 3, maxx + 3, maxy + 3)
    # simplify the HOLE outwards: buffer after simplify so the mask never covers data
    hole = clip.simplify(tolerance, preserve_topology=True).buffer(tolerance * 1.5)
    mask = world.difference(hole)
    return {"type": "Feature", "properties": {}, "geometry": mapping(mask)}


def build(c, dark, mask=None):
    L = []

    def add(layer):
        layer.setdefault("source", SRC)
        L.append(layer)

    L.append({"id": "background", "type": "background", "paint": {"background-color": c["bg"]}})

    add({"id": "landcover-sand", "type": "fill", "source-layer": "landcover",
         "filter": cls("sand"), "paint": {"fill-color": c["sand"]}})
    add({"id": "landcover-rock", "type": "fill", "source-layer": "landcover",
         "filter": cls("rock"), "paint": {"fill-color": c["rock"], "fill-opacity": 0.8}})
    add({"id": "landcover-wood", "type": "fill", "source-layer": "landcover",
         "filter": cls("wood"), "paint": {"fill-color": c["wood"], "fill-opacity": 0.85}})
    add({"id": "landcover-grass", "type": "fill", "source-layer": "landcover",
         "filter": cls("grass", "scrub"), "paint": {"fill-color": c["grass"], "fill-opacity": 0.85}})
    add({"id": "landcover-farm", "type": "fill", "source-layer": "landcover",
         "filter": cls("farmland"), "paint": {"fill-color": c["farm"], "fill-opacity": 0.85}})
    add({"id": "landcover-wetland", "type": "fill", "source-layer": "landcover",
         "filter": cls("wetland"), "paint": {"fill-color": c["wetland"]}})
    add({"id": "park", "type": "fill", "source-layer": "park", "paint": {"fill-color": c["park"], "fill-opacity": 0.7}})
    add({"id": "landuse-residential", "type": "fill", "source-layer": "landuse",
         "filter": cls("residential", "suburb", "neighbourhood", "quarter"), "paint": {"fill-color": c["residential"]}})
    add({"id": "landuse-commercial", "type": "fill", "source-layer": "landuse", "minzoom": 10,
         "filter": cls("commercial", "retail", "hospital", "school", "university", "stadium"),
         "paint": {"fill-color": c["commercial"], "fill-opacity": 0.8}})
    add({"id": "landuse-industrial", "type": "fill", "source-layer": "landuse", "minzoom": 9,
         "filter": cls("industrial", "railway", "quarry", "garages"), "paint": {"fill-color": c["industrial"]}})
    add({"id": "aeroway-area", "type": "fill", "source-layer": "aeroway", "minzoom": 9,
         "filter": ["==", ["geometry-type"], "Polygon"], "paint": {"fill-color": c["aeroway"]}})

    add({"id": "water", "type": "fill", "source-layer": "water", "paint": {"fill-color": c["water"]}})
    add({"id": "waterway", "type": "line", "source-layer": "waterway", "minzoom": 8,
         "paint": {"line-color": c["water_line"], "line-width": z((8, 0.5), (14, 2))}})

    add({"id": "aeroway-runway", "type": "line", "source-layer": "aeroway", "minzoom": 10,
         "filter": ["all", ["==", ["geometry-type"], "LineString"], cls("runway")],
         "paint": {"line-color": c["trunk"], "line-width": z((10, 2), (14, 14))}})
    add({"id": "aeroway-taxiway", "type": "line", "source-layer": "aeroway", "minzoom": 12,
         "filter": ["all", ["==", ["geometry-type"], "LineString"], cls("taxiway")],
         "paint": {"line-color": c["minor_c"], "line-width": z((12, 1), (14, 4))}})

    add({"id": "building", "type": "fill", "source-layer": "building", "minzoom": 13,
         "paint": {"fill-color": c["building"], "fill-outline-color": c["building_line"]}})

    def road(name, classes, color, casing, w0, w1, minzoom, extra=None):
        flt = ["all", ["==", ["geometry-type"], "LineString"], cls(*classes), not_tunnel()]
        if extra:
            flt.append(extra)
        add({"id": f"{name}-casing", "type": "line", "source-layer": "transportation", "minzoom": minzoom,
             "filter": flt, "layout": {"line-cap": "butt", "line-join": "round"},
             "paint": {"line-color": casing, "line-width": z((minzoom, w0 * 1.5), (16, w1 * 1.35))}})
        add({"id": name, "type": "line", "source-layer": "transportation", "minzoom": minzoom,
             "filter": flt, "layout": {"line-cap": "round", "line-join": "round"},
             "paint": {"line-color": color, "line-width": z((minzoom, w0), (16, w1))}})

    add({"id": "road-tunnel", "type": "line", "source-layer": "transportation", "minzoom": 12,
         "filter": ["all", ["==", ["geometry-type"], "LineString"], ["==", ["get", "brunnel"], "tunnel"],
                    cls("motorway", "trunk", "primary", "secondary", "tertiary", "minor")],
         "layout": {"line-join": "round"},
         "paint": {"line-color": c["minor_c"], "line-dasharray": [2, 2], "line-width": z((12, 1), (16, 5))}})
    add({"id": "road-track", "type": "line", "source-layer": "transportation", "minzoom": 12,
         "filter": ["all", ["==", ["geometry-type"], "LineString"], cls("track"), not_tunnel()],
         "layout": {"line-join": "round"},
         "paint": {"line-color": c["track"], "line-dasharray": [3, 2], "line-width": z((12, 0.8), (16, 2.2))}})
    add({"id": "road-path", "type": "line", "source-layer": "transportation", "minzoom": 13,
         "filter": ["all", ["==", ["geometry-type"], "LineString"], cls("path", "pedestrian"), not_tunnel()],
         "layout": {"line-join": "round"},
         "paint": {"line-color": c["path"], "line-dasharray": [1, 2], "line-width": z((13, 0.6), (16, 1.6))}})
    road("road-service", ["service"], c["service"], c["service_c"], 0.6, 4, 13)
    road("road-minor", ["minor"], c["minor"], c["minor_c"], 0.7, 8, 11)
    road("road-tertiary", ["tertiary"], c["tertiary"], c["tertiary_c"], 0.9, 11, 9)
    road("road-secondary", ["secondary"], c["secondary"], c["secondary_c"], 1.0, 13, 8)
    road("road-primary", ["primary"], c["primary"], c["primary_c"], 1.2, 15, 6)
    road("road-trunk", ["trunk"], c["trunk"], c["trunk_c"], 1.4, 16, 5)
    road("road-motorway", ["motorway"], c["motorway"], c["motorway_c"], 1.6, 17, 4)

    add({"id": "rail", "type": "line", "source-layer": "transportation", "minzoom": 9,
         "filter": cls("rail"), "paint": {"line-color": c["rail"], "line-width": z((9, 0.6), (16, 2)),
                                          "line-dasharray": [4, 2]}})
    add({"id": "ferry", "type": "line", "source-layer": "transportation", "minzoom": 8,
         "filter": cls("ferry"), "paint": {"line-color": c["water_text"], "line-dasharray": [2, 2], "line-width": 1.2}})

    add({"id": "boundary-country", "type": "line", "source-layer": "boundary", "minzoom": 2,
         "filter": ["all", ["==", ["get", "admin_level"], 2], ["!=", ["get", "maritime"], 1]],
         "layout": {"line-join": "round"},
         "paint": {"line-color": c["boundary"], "line-width": z((2, 0.8), (12, 2.4)), "line-dasharray": [4, 2]}})
    add({"id": "boundary-province", "type": "line", "source-layer": "boundary", "minzoom": 5,
         "filter": ["all", ["==", ["get", "admin_level"], 4], ["!=", ["get", "maritime"], 1]],
         "layout": {"line-join": "round"},
         "paint": {"line-color": c["boundary"], "line-opacity": 0.7, "line-width": z((5, 0.6), (12, 1.6)),
                   "line-dasharray": [3, 3]}})

    def halo(w=1.4):
        return {"text-color": c["text"], "text-halo-color": c["text_halo"], "text-halo-width": w, "text-halo-blur": 0.4}

    add({"id": "water-name", "type": "symbol", "source-layer": "water_name", "minzoom": 3,
         "layout": {"text-field": bilingual(), "text-font": FONT, "text-size": z((3, 11), (14, 15)),
                    "text-letter-spacing": 0.1, "text-max-width": 8},
         "paint": {"text-color": c["water_text"], "text-halo-color": c["text_halo"], "text-halo-width": 1.2}})
    add({"id": "road-name", "type": "symbol", "source-layer": "transportation_name", "minzoom": 12,
         "filter": ["!=", ["get", "class"], "service"],
         "layout": {"symbol-placement": "line", "text-field": persian_only(), "text-font": FONT,
                    "text-size": z((12, 10), (16, 13)), "symbol-spacing": 280, "text-rotation-alignment": "map",
                    "text-pitch-alignment": "viewport"},
         "paint": halo(1.6)})
    add({"id": "road-ref", "type": "symbol", "source-layer": "transportation_name", "minzoom": 8,
         "filter": ["all", ["has", "ref"], cls("motorway", "trunk", "primary")],
         "layout": {"symbol-placement": "line", "text-field": ["get", "ref"], "text-font": FONT_BOLD,
                    "text-size": 11, "symbol-spacing": 400},
         "paint": halo(1.6)})
    add({"id": "poi", "type": "circle", "source-layer": "poi", "minzoom": 14,
         "filter": ["<=", ["coalesce", ["get", "rank"], 99], 25],
         "paint": {"circle-radius": 3, "circle-color": c["poi"], "circle-stroke-color": c["text_halo"],
                   "circle-stroke-width": 1}})
    add({"id": "poi-name", "type": "symbol", "source-layer": "poi", "minzoom": 14.5,
         "filter": ["all", ["has", "name"], ["<=", ["coalesce", ["get", "rank"], 99], 25]],
         "layout": {"text-field": persian_only(), "text-font": FONT, "text-size": 11, "text-anchor": "top",
                    "text-offset": [0, 0.6], "text-max-width": 7},
         "paint": {"text-color": c["poi"], "text-halo-color": c["text_halo"], "text-halo-width": 1.3}})
    add({"id": "aerodrome-name", "type": "symbol", "source-layer": "aerodrome_label", "minzoom": 9,
         "layout": {"text-field": bilingual(), "text-font": FONT, "text-size": 11, "text-max-width": 8},
         "paint": halo()})

    place_layout = lambda size, font=FONT, field=None, **kw: dict(
        {"text-field": field or bilingual(), "text-font": font, "text-size": size, "text-max-width": 7,
         "text-padding": 4}, **kw)
    add({"id": "place-island", "type": "symbol", "source-layer": "place", "minzoom": 9,
         "filter": cls("island"), "layout": place_layout(z((9, 11), (14, 15))), "paint": halo()})
    add({"id": "place-hamlet", "type": "symbol", "source-layer": "place", "minzoom": 12,
         "filter": cls("hamlet", "isolated_dwelling"),
         "layout": place_layout(z((12, 10), (15, 13)), field=persian_only()),
         "paint": dict(halo(), **{"text-color": c["place_dim"]})})
    add({"id": "place-suburb", "type": "symbol", "source-layer": "place", "minzoom": 11,
         "filter": cls("suburb", "neighbourhood", "quarter"),
         "layout": place_layout(z((11, 10), (15, 14)), field=persian_only()),
         "paint": dict(halo(), **{"text-color": c["place_dim"]})})
    add({"id": "place-village", "type": "symbol", "source-layer": "place", "minzoom": 9,
         "filter": cls("village"), "layout": place_layout(z((9, 10), (15, 15))), "paint": halo()})
    add({"id": "place-town", "type": "symbol", "source-layer": "place", "minzoom": 7,
         "filter": cls("town"), "layout": place_layout(z((7, 12), (14, 17)), font=FONT_BOLD), "paint": halo()})
    add({"id": "place-city", "type": "symbol", "source-layer": "place", "minzoom": 4,
         "filter": cls("city"), "layout": place_layout(z((4, 12), (12, 21)), font=FONT_BOLD, **{"text-max-width": 8}),
         "paint": halo(1.8)})
    add({"id": "place-state", "type": "symbol", "source-layer": "place", "minzoom": 4, "maxzoom": 9,
         "filter": cls("state", "province"),
         "layout": {"text-field": bilingual(), "text-font": FONT, "text-size": z((4, 11), (8, 15)),
                    "text-letter-spacing": 0.12, "text-transform": "none", "text-max-width": 8},
         "paint": dict(halo(), **{"text-color": c["place_dim"]})})
    add({"id": "place-country", "type": "symbol", "source-layer": "place", "minzoom": 2, "maxzoom": 7,
         "filter": cls("country"),
         "layout": {"text-field": bilingual(), "text-font": FONT_BOLD, "text-size": z((2, 12), (6, 18))},
         "paint": halo(1.8)})

    sources = {SRC: {"type": "vector", "url": "{{TILES_URL}}", "attribution": "© OpenStreetMap contributors · © OpenMapTiles"}}
    if mask is not None:
        sources["outside-coverage"] = {"type": "geojson", "data": mask}
        layer = {"id": "outside-coverage", "type": "fill", "source": "outside-coverage",
                 "paint": {"fill-color": "#0B1216" if dark else "#9AA5AA", "fill-opacity": 0.92 if dark else 0.85}}
        first_symbol = next((i for i, l in enumerate(L) if l["type"] == "symbol"), len(L))
        L.insert(first_symbol, layer)

    return {
        "version": 8,
        "name": "Bushehr Navigator street " + ("dark" if dark else "light"),
        "metadata": {"generator": "scripts/street/build_styles.py", "schema": "openmaptiles",
                     "labels": "name (fa) + name_en"},
        "sources": sources,
        "glyphs": "{{GLYPHS_URL}}",
        "layers": L,
    }


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", required=True)
    ap.add_argument("--maxzoom", type=int, default=14)
    ap.add_argument("--clip", help="boundary-clip.geojson: paint everything outside it as 'outside coverage'")
    a = ap.parse_args()
    out = Path(a.out)
    out.mkdir(parents=True, exist_ok=True)
    mask = outside_mask(a.clip) if a.clip else None
    for name, palette, dark in (("light", LIGHT, False), ("dark", DARK, True)):
        style = build(palette, dark, mask)
        style["sources"][SRC]["minzoom"] = 0
        style["sources"][SRC]["maxzoom"] = a.maxzoom
        text = json.dumps(style, ensure_ascii=False, indent=1)
        assert "http://" not in text and "https://" not in text, "style must not reference the network"
        assert text.count("{{TILES_URL}}") == 1 and text.count("{{GLYPHS_URL}}") == 1
        (out / f"style-{name}.json").write_text(text, encoding="utf-8")
        print(f"wrote style-{name}.json ({len(style['layers'])} layers)")


if __name__ == "__main__":
    main()
