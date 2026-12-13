#!/usr/bin/env python3
"""Build and verify the *sample* offline map package used to exercise the Android map pipeline.

This is NOT a production Bushehr street map. It renders only:
  - the committed OSM-derived Bushehr province boundary candidate (unapproved, ODbL), and
  - a plain latitude/longitude graticule.
It contains no roads, places, labels or imagery, and the manifest says so. The real street
package comes from scripts/build-street-map.sh after the boundary audit has been approved by a
human. This script never reads or sets BOUNDARY_AUDIT_APPROVED.

Standard library only. Usage:
  python3 scripts/make-sample-package.py --out <dir>      build the package
  python3 scripts/make-sample-package.py --verify <dir>   verify an existing package
  python3 scripts/make-sample-package.py --self-test      check the PMTiles/MVT primitives
"""
import argparse
import gzip
import hashlib
import json
import math
import struct
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
BOUNDARY = ROOT / "data" / "boundaries" / "bushehr-osm-admin4.geojson"
AUDIT = "data/boundaries/audits/2026-12-11-ocha-osm-comparison.json"

PACKAGE_ID = "bushehr-sample-boundary"
EXTENT = 4096
BUFFER = 64
MIN_ZOOM = 0
MAX_ZOOM = 10
GRATICULE_STEP = 0.5
ATTRIBUTION = "© OpenStreetMap contributors"
CREATED_AT = "2026-12-12T00:00:00Z"
DATA_DATE = "2026-12-11"

LAYER_AREA = "sample_province_area"
LAYER_OUTLINE = "sample_province_outline"
LAYER_GRATICULE = "sample_graticule"


# ---------------------------------------------------------------- protobuf / MVT

def varint(n):
    if n < 0:
        raise ValueError("negative varint")
    out = bytearray()
    while True:
        b = n & 0x7F
        n >>= 7
        if n:
            out.append(b | 0x80)
        else:
            out.append(b)
            return bytes(out)


def zigzag(n):
    return n * 2 if n >= 0 else -n * 2 - 1


def f_varint(num, val):
    return varint((num << 3) | 0) + varint(val)


def f_bytes(num, data):
    return varint((num << 3) | 2) + varint(len(data)) + data


def f_packed(num, values):
    return f_bytes(num, b"".join(varint(v) for v in values))


class MvtLayer:
    def __init__(self, name):
        self.name = name
        self.keys = []
        self.values = []
        self.features = []

    def _key(self, k):
        if k not in self.keys:
            self.keys.append(k)
        return self.keys.index(k)

    def _value(self, v):
        if isinstance(v, bool):
            enc = f_varint(7, 1 if v else 0)
        elif isinstance(v, int):
            enc = f_varint(4, v) if v >= 0 else f_varint(6, zigzag(v))
        elif isinstance(v, float):
            enc = varint((3 << 3) | 1) + struct.pack("<d", v)
        else:
            enc = f_bytes(1, str(v).encode("utf-8"))
        if enc not in self.values:
            self.values.append(enc)
        return self.values.index(enc)

    def add(self, geom_type, geometry, props=None):
        tags = []
        for k, v in (props or {}).items():
            tags += [self._key(k), self._value(v)]
        body = b""
        if tags:
            body += f_packed(2, tags)
        body += f_varint(3, geom_type) + f_packed(4, geometry)
        self.features.append(body)

    def encode(self):
        out = f_varint(15, 2) + f_bytes(1, self.name.encode("utf-8"))
        for feat in self.features:
            out += f_bytes(2, feat)
        for k in self.keys:
            out += f_bytes(3, k.encode("utf-8"))
        for v in self.values:
            out += f_bytes(4, v)
        out += f_varint(5, EXTENT)
        return f_bytes(3, out)  # Tile.layers = 3

    def empty(self):
        return not self.features


def encode_lines(lines):
    """MVT LineString geometry for polylines given as [(x, y), ...] integer tile coordinates."""
    cmds, cx, cy = [], 0, 0
    for line in lines:
        (x0, y0), rest = line[0], line[1:]
        cmds += [(1 & 7) | (1 << 3), zigzag(x0 - cx), zigzag(y0 - cy)]
        cx, cy = x0, y0
        cmds.append((2 & 7) | (len(rest) << 3))
        for x, y in rest:
            cmds += [zigzag(x - cx), zigzag(y - cy)]
            cx, cy = x, y
    return cmds


def encode_polygon(rings):
    """MVT Polygon geometry for rings given as [(x, y), ...] without the repeated closing point."""
    cmds, cx, cy = [], 0, 0
    for ring in rings:
        (x0, y0), rest = ring[0], ring[1:]
        cmds += [(1 & 7) | (1 << 3), zigzag(x0 - cx), zigzag(y0 - cy)]
        cx, cy = x0, y0
        cmds.append((2 & 7) | (len(rest) << 3))
        for x, y in rest:
            cmds += [zigzag(x - cx), zigzag(y - cy)]
            cx, cy = x, y
        cmds.append((7 & 7) | (1 << 3))
    return cmds


def decode_varints(data):
    out, shift, cur = [], 0, 0
    for b in data:
        cur |= (b & 0x7F) << shift
        if b & 0x80:
            shift += 7
        else:
            out.append(cur)
            shift, cur = 0, 0
    return out


def read_fields(data):
    pos = 0
    while pos < len(data):
        key, shift = 0, 0
        while True:
            b = data[pos]
            pos += 1
            key |= (b & 0x7F) << shift
            if not b & 0x80:
                break
            shift += 7
        num, wire = key >> 3, key & 7
        if wire == 0:
            val, shift = 0, 0
            while True:
                b = data[pos]
                pos += 1
                val |= (b & 0x7F) << shift
                if not b & 0x80:
                    break
                shift += 7
            yield num, wire, val
        elif wire == 2:
            ln, shift = 0, 0
            while True:
                b = data[pos]
                pos += 1
                ln |= (b & 0x7F) << shift
                if not b & 0x80:
                    break
                shift += 7
            yield num, wire, data[pos:pos + ln]
            pos += ln
        elif wire == 1:
            yield num, wire, data[pos:pos + 8]
            pos += 8
        elif wire == 5:
            yield num, wire, data[pos:pos + 4]
            pos += 4
        else:
            raise ValueError(f"unsupported wire type {wire}")


def decode_tile(data):
    """Return {layer_name: [(geom_type, geometry_commands)]} and validate geometry commands."""
    layers = {}
    for num, _, val in read_fields(data):
        if num != 3:
            raise ValueError("unexpected tile field")
        name, feats, extent = None, [], None
        for n2, w2, v2 in read_fields(val):
            if n2 == 1:
                name = v2.decode("utf-8")
            elif n2 == 2:
                feats.append(v2)
            elif n2 == 5:
                extent = v2
        if extent != EXTENT:
            raise ValueError(f"layer {name} extent {extent}")
        decoded = []
        for feat in feats:
            gtype, geom = None, None
            for n3, w3, v3 in read_fields(feat):
                if n3 == 3:
                    gtype = v3
                elif n3 == 4:
                    geom = decode_varints(v3)
            validate_geometry(gtype, geom)
            decoded.append((gtype, geom))
        layers[name] = decoded
    return layers


def validate_geometry(gtype, geom):
    i, cx, cy, signed_areas, ring = 0, 0, 0, [], []
    while i < len(geom):
        cmd, count = geom[i] & 7, geom[i] >> 3
        i += 1
        if cmd in (1, 2):
            for _ in range(count):
                dx, dy = geom[i], geom[i + 1]
                i += 2
                cx += (dx >> 1) ^ -(dx & 1)
                cy += (dy >> 1) ^ -(dy & 1)
                if cmd == 1 and ring:
                    raise ValueError("MoveTo inside an open ring")
                ring.append((cx, cy))
        elif cmd == 7:
            if gtype != 3 or len(ring) < 3:
                raise ValueError("bad ClosePath")
            area = sum(ring[k][0] * ring[(k + 1) % len(ring)][1] - ring[(k + 1) % len(ring)][0] * ring[k][1]
                       for k in range(len(ring)))
            signed_areas.append(area)
            ring = []
        else:
            raise ValueError(f"bad command {cmd}")
    if gtype == 3:
        if ring:
            raise ValueError("unclosed ring")
        if not signed_areas or signed_areas[0] <= 0:
            raise ValueError("exterior ring must have positive area in tile space")
    elif gtype == 2 and len(ring) < 2:
        raise ValueError("line with fewer than 2 points")


# ---------------------------------------------------------------- PMTiles v3

def rotate(n, x, y, rx, ry):
    if ry == 0:
        if rx == 1:
            x, y = n - 1 - x, n - 1 - y
        x, y = y, x
    return x, y


def zxy_to_tileid(z, x, y):
    n = 1 << z
    if x >= n or y >= n:
        raise ValueError("tile out of range")
    acc = ((1 << (2 * z)) - 1) // 3
    d, s, tx, ty = 0, n // 2, x, y
    while s > 0:
        rx = 1 if tx & s else 0
        ry = 1 if ty & s else 0
        d += s * s * ((3 * rx) ^ ry)
        tx, ty = rotate(n, tx, ty, rx, ry)
        s //= 2
    return acc + d


def tileid_to_zxy(tid):
    z = 0
    while True:
        count = (1 << (2 * z))
        if tid < count:
            break
        tid -= count
        z += 1
    n = 1 << z
    # invert Hilbert: d2xy
    x = y = 0
    t = tid
    s = 1
    while s < n:
        rx = 1 & (t // 2)
        ry = 1 & (t ^ rx)
        x, y = rotate(s, x, y, rx, ry)
        x += s * rx
        y += s * ry
        t //= 4
        s *= 2
    return z, x, y


HEADER = struct.Struct("<7sB11QBBBBBBiiiiBii")
assert HEADER.size == 127


def gz(data):
    return gzip.compress(data, compresslevel=9, mtime=0)


def serialize_directory(entries):
    """entries: [(tile_id, offset, length)] sorted by tile_id; run length is always 1."""
    out = bytearray(varint(len(entries)))
    last = 0
    for tid, _, _ in entries:
        out += varint(tid - last)
        last = tid
    for _ in entries:
        out += varint(1)
    for _, _, length in entries:
        out += varint(length)
    prev_end = None
    for _, offset, length in entries:
        out += varint(0 if prev_end == offset else offset + 1)
        prev_end = offset + length
    return gz(bytes(out))


def parse_directory(compressed):
    data = gzip.decompress(compressed)
    vals, pos = [], 0

    def read():
        nonlocal pos
        v, shift = 0, 0
        while True:
            b = data[pos]
            pos += 1
            v |= (b & 0x7F) << shift
            if not b & 0x80:
                return v
            shift += 7
    n = read()
    ids, last = [], 0
    for _ in range(n):
        last += read()
        ids.append(last)
    runs = [read() for _ in range(n)]
    lengths = [read() for _ in range(n)]
    offsets, prev_end = [], None
    for i in range(n):
        o = read()
        offsets.append(prev_end if o == 0 else o - 1)
        prev_end = offsets[-1] + lengths[i]
    return list(zip(ids, runs, lengths, offsets))


def write_pmtiles(path, tiles, bounds, center, metadata):
    """tiles: {tile_id: gzip-compressed MVT bytes}."""
    data, entries = bytearray(), []
    for tid in sorted(tiles):
        entries.append((tid, len(data), len(tiles[tid])))
        data += tiles[tid]
    root = serialize_directory(entries)
    if 127 + len(root) > 16384:
        raise SystemExit("root directory too large; leaf directories are not implemented")
    meta = gz(json.dumps(metadata, ensure_ascii=False, sort_keys=True).encode("utf-8"))
    root_off = 127
    meta_off = root_off + len(root)
    leaf_off = meta_off + len(meta)
    data_off = leaf_off
    header = HEADER.pack(
        b"PMTiles", 3,
        root_off, len(root), meta_off, len(meta), leaf_off, 0, data_off, len(data),
        len(entries), len(entries), len(entries),
        1, 2, 2, 1,  # clustered, internal gzip, tile gzip, tile type MVT
        MIN_ZOOM, MAX_ZOOM,
        round(bounds[0] * 1e7), round(bounds[1] * 1e7), round(bounds[2] * 1e7), round(bounds[3] * 1e7),
        center[2], round(center[0] * 1e7), round(center[1] * 1e7),
    )
    Path(path).write_bytes(header + root + meta + bytes(data))


def read_pmtiles(path):
    blob = Path(path).read_bytes()
    h = HEADER.unpack(blob[:127])
    if h[0] != b"PMTiles" or h[1] != 3:
        raise ValueError("not a PMTiles v3 archive")
    root_off, root_len, meta_off, meta_len, _, _, data_off, data_len = h[2:10]
    entries = parse_directory(blob[root_off:root_off + root_len])
    metadata = json.loads(gzip.decompress(blob[meta_off:meta_off + meta_len]))
    tiles = {tid: blob[data_off + off:data_off + off + ln] for tid, _, ln, off in entries}
    if data_off + data_len != len(blob):
        raise ValueError("tile data length does not match file size")
    return h, metadata, tiles


# ---------------------------------------------------------------- geometry

def lonlat_to_world(lon, lat):
    x = (lon + 180.0) / 360.0
    s = math.sin(math.radians(lat))
    y = 0.5 - math.log((1 + s) / (1 - s)) / (4 * math.pi)
    return x, y


def simplify(points, tol):
    """Iterative Douglas-Peucker on an open polyline."""
    if len(points) < 3:
        return points[:]
    keep = [False] * len(points)
    keep[0] = keep[-1] = True
    stack = [(0, len(points) - 1)]
    tol2 = tol * tol
    while stack:
        a, b = stack.pop()
        ax, ay = points[a]
        bx, by = points[b]
        dx, dy = bx - ax, by - ay
        seg2 = dx * dx + dy * dy
        far, idx = -1.0, -1
        for i in range(a + 1, b):
            px, py = points[i]
            if seg2 == 0:
                d2 = (px - ax) ** 2 + (py - ay) ** 2
            else:
                t = max(0.0, min(1.0, ((px - ax) * dx + (py - ay) * dy) / seg2))
                d2 = (px - ax - t * dx) ** 2 + (py - ay - t * dy) ** 2
            if d2 > far:
                far, idx = d2, i
        if far > tol2:
            keep[idx] = True
            stack += [(a, idx), (idx, b)]
    return [p for p, k in zip(points, keep) if k]


def clip_polygon(ring, lo, hi):
    """Sutherland-Hodgman against the square [lo, hi]^2."""
    def clip(pts, inside, intersect):
        out = []
        for i, cur in enumerate(pts):
            prev = pts[i - 1]
            if inside(cur):
                if not inside(prev):
                    out.append(intersect(prev, cur))
                out.append(cur)
            elif inside(prev):
                out.append(intersect(prev, cur))
        return out

    def ix(x):
        return lambda a, b: (x, a[1] + (b[1] - a[1]) * (x - a[0]) / (b[0] - a[0]))

    def iy(y):
        return lambda a, b: (a[0] + (b[0] - a[0]) * (y - a[1]) / (b[1] - a[1]), y)

    pts = ring
    for inside, inter in (
        (lambda p: p[0] >= lo, ix(lo)), (lambda p: p[0] <= hi, ix(hi)),
        (lambda p: p[1] >= lo, iy(lo)), (lambda p: p[1] <= hi, iy(hi)),
    ):
        if not pts:
            return []
        pts = clip(pts, inside, inter)
    return pts


def clip_segment(a, b, lo, hi):
    """Liang-Barsky; returns clipped (a, b) or None."""
    x0, y0 = a
    dx, dy = b[0] - x0, b[1] - y0
    t0, t1 = 0.0, 1.0
    for p, q in ((-dx, x0 - lo), (dx, hi - x0), (-dy, y0 - lo), (dy, hi - y0)):
        if p == 0:
            if q < 0:
                return None
        else:
            r = q / p
            if p < 0:
                if r > t1:
                    return None
                t0 = max(t0, r)
            else:
                if r < t0:
                    return None
                t1 = min(t1, r)
    return (x0 + t0 * dx, y0 + t0 * dy), (x0 + t1 * dx, y0 + t1 * dy)


def to_int_ring(points):
    out = []
    for x, y in points:
        p = (round(x), round(y))
        if not out or out[-1] != p:
            out.append(p)
    if len(out) > 1 and out[0] == out[-1]:
        out.pop()
    return out


def signed_area(ring):
    return sum(ring[i][0] * ring[(i + 1) % len(ring)][1] - ring[(i + 1) % len(ring)][0] * ring[i][1]
               for i in range(len(ring)))


def load_boundary():
    feature = json.loads(BOUNDARY.read_text(encoding="utf-8"))
    if feature.get("type") == "FeatureCollection":
        feature = feature["features"][0]
    geom = feature["geometry"]
    polys = geom["coordinates"] if geom["type"] == "MultiPolygon" else [geom["coordinates"]]
    rings = []
    for poly in polys:
        outer = poly[0]
        if outer[0] == outer[-1]:
            outer = outer[:-1]
        rings.append([lonlat_to_world(lon, lat) for lon, lat in outer])
    return rings


# ---------------------------------------------------------------- tiles

def snap_down(v, step):
    return math.floor(v / step + 1e-9) * step


def snap_up(v, step):
    return math.ceil(v / step - 1e-9) * step


def build_tiles(rings, bounds):
    west, south, east, north = bounds
    uw, vn = lonlat_to_world(west, north)
    ue, vs = lonlat_to_world(east, south)
    tiles = {}
    meridians = [round(west + i * GRATICULE_STEP, 6) for i in range(int(round((east - west) / GRATICULE_STEP)) + 1)]
    parallels = [round(south + i * GRATICULE_STEP, 6) for i in range(int(round((north - south) / GRATICULE_STEP)) + 1)]
    grid_lines = []
    for lon in meridians:
        (x, y0), (_, y1) = lonlat_to_world(lon, south), lonlat_to_world(lon, north)
        grid_lines.append(((x, y0), (x, y1), {"kind": "lon", "deg": lon, "major": lon == round(lon)}))
    for lat in parallels:
        (x0, y), (x1, _) = lonlat_to_world(west, lat), lonlat_to_world(east, lat)
        grid_lines.append(((x0, y), (x1, y), {"kind": "lat", "deg": lat, "major": lat == round(lat)}))

    for z in range(MIN_ZOOM, MAX_ZOOM + 1):
        n = 1 << z
        tol = 1.5 / (EXTENT * n)
        simple = []
        for ring in rings:
            closed = simplify(ring + [ring[0]], tol)[:-1]
            if len(closed) >= 3:
                simple.append(closed)
        x_lo, x_hi = int(math.floor(uw * n)), min(n - 1, int(math.floor(ue * n - 1e-12)))
        y_lo, y_hi = int(math.floor(vn * n)), min(n - 1, int(math.floor(vs * n - 1e-12)))
        for tx in range(x_lo, x_hi + 1):
            for ty in range(y_lo, y_hi + 1):
                def local(p):
                    return ((p[0] * n - tx) * EXTENT, (p[1] * n - ty) * EXTENT)

                area, outline, grid = MvtLayer(LAYER_AREA), MvtLayer(LAYER_OUTLINE), MvtLayer(LAYER_GRATICULE)
                for ring in simple:
                    pts = [local(p) for p in ring]
                    clipped = to_int_ring(clip_polygon(pts, -BUFFER, EXTENT + BUFFER))
                    if len(clipped) >= 3:
                        if signed_area(clipped) < 0:
                            clipped.reverse()
                        if signed_area(clipped) > 0:
                            area.add(3, encode_polygon([clipped]), {"kind": "province-candidate"})
                    lines, current = [], []
                    for i in range(len(pts)):
                        seg = clip_segment(pts[i], pts[(i + 1) % len(pts)], -BUFFER, EXTENT + BUFFER)
                        if seg is None:
                            if len(current) > 1:
                                lines.append(current)
                            current = []
                            continue
                        a, b = (round(seg[0][0]), round(seg[0][1])), (round(seg[1][0]), round(seg[1][1]))
                        if current and current[-1] == a:
                            current.append(b)
                        else:
                            if len(current) > 1:
                                lines.append(current)
                            current = [a, b]
                    if len(current) > 1:
                        lines.append(current)
                    for line in lines:
                        dedup = [line[0]] + [p for i, p in enumerate(line[1:], 1) if p != line[i - 1]]
                        if len(dedup) > 1:
                            outline.add(2, encode_lines([dedup]), {"kind": "province-candidate"})
                for a, b, props in grid_lines:
                    seg = clip_segment(local(a), local(b), -BUFFER, EXTENT + BUFFER)
                    if seg:
                        p0 = (round(seg[0][0]), round(seg[0][1]))
                        p1 = (round(seg[1][0]), round(seg[1][1]))
                        if p0 != p1:
                            grid.add(2, encode_lines([[p0, p1]]), props)
                payload = b"".join(l.encode() for l in (area, outline, grid) if not l.empty())
                if payload:
                    tiles[zxy_to_tileid(z, tx, ty)] = gz(payload)
    return tiles


# ---------------------------------------------------------------- package

def style(dark):
    c = {
        "bg": "#0F1A1F" if dark else "#EEF2F3",
        "fill": "#1E3B3C" if dark else "#BFD9D6",
        "fill_opacity": 0.75 if dark else 0.55,
        "outline": "#5FD3C6" if dark else "#1F7A74",
        "grid": "#2C4650" if dark else "#9DB0B5",
        "grid_major": "#3C5C68" if dark else "#7F969C",
    }
    src = "bushehr-sample"
    return {
        "version": 8,
        "name": "Bushehr Navigator · Sample package (" + ("dark" if dark else "light") + ")",
        "metadata": {"bushehr:package": PACKAGE_ID, "bushehr:note": "Sample data only. No roads, places or labels."},
        "sources": {src: {"type": "vector", "url": "{{TILES_URL}}", "minzoom": MIN_ZOOM, "maxzoom": MAX_ZOOM,
                          "attribution": ATTRIBUTION}},
        "layers": [
            {"id": "background", "type": "background", "paint": {"background-color": c["bg"]}},
            {"id": "sample-province-area", "type": "fill", "source": src, "source-layer": LAYER_AREA,
             "paint": {"fill-color": c["fill"], "fill-opacity": c["fill_opacity"]}},
            {"id": "sample-graticule", "type": "line", "source": src, "source-layer": LAYER_GRATICULE,
             "paint": {"line-color": ["case", ["==", ["get", "major"], True], c["grid_major"], c["grid"]],
                       "line-width": ["case", ["==", ["get", "major"], True], 1.0, 0.6]}},
            {"id": "sample-province-outline", "type": "line", "source": src, "source-layer": LAYER_OUTLINE,
             "layout": {"line-join": "round"},
             "paint": {"line-color": c["outline"], "line-dasharray": [3, 2],
                       "line-width": ["interpolate", ["linear"], ["zoom"], 6, 1.2, 10, 2.4]}},
        ],
    }


def sha256(path):
    return hashlib.sha256(Path(path).read_bytes()).hexdigest()


def build(out_dir):
    out = Path(out_dir)
    out.mkdir(parents=True, exist_ok=True)
    rings = load_boundary()
    lons = [p for r in rings for p in r]
    xs = [p[0] for p in lons]
    ys = [p[1] for p in lons]

    def world_to_lonlat(x, y):
        lon = x * 360.0 - 180.0
        lat = math.degrees(math.atan(math.sinh(math.pi * (1 - 2 * y))))
        return lon, lat

    w, n_ = world_to_lonlat(min(xs), min(ys))
    e, s_ = world_to_lonlat(max(xs), max(ys))
    bounds = [snap_down(w, GRATICULE_STEP), snap_down(s_, GRATICULE_STEP),
              snap_up(e, GRATICULE_STEP), snap_up(n_, GRATICULE_STEP)]
    center = [round((bounds[0] + bounds[2]) / 2, 4), round((bounds[1] + bounds[3]) / 2, 4), 7]

    tiles = build_tiles(rings, bounds)
    vector_layers = [{"id": name, "fields": {}, "minzoom": MIN_ZOOM, "maxzoom": MAX_ZOOM}
                     for name in (LAYER_AREA, LAYER_OUTLINE, LAYER_GRATICULE)]
    metadata = {"name": PACKAGE_ID, "format": "pbf", "type": "baselayer", "version": "1",
                "description": "Sample package: unapproved OSM-derived province boundary candidate and a graticule. "
                               "No roads, places or labels.",
                "attribution": ATTRIBUTION, "minzoom": str(MIN_ZOOM), "maxzoom": str(MAX_ZOOM),
                "vector_layers": vector_layers}
    write_pmtiles(out / "tiles.pmtiles", tiles, bounds, center, metadata)
    for name, dark in (("style-light.json", False), ("style-dark.json", True)):
        (out / name).write_text(json.dumps(style(dark), ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    manifest = {
        "schemaVersion": 1,
        "packageId": PACKAGE_ID,
        "name": "Bushehr sample package",
        "nameFa": "بستهٔ نمونهٔ بوشهر (آزمایشی)",
        "version": 1,
        "dataDate": DATA_DATE,
        "createdAt": CREATED_AT,
        "kind": "street",
        "coverage": {"kind": "sample",
                     "description": "Unapproved OSM-derived province boundary candidate plus a graticule. "
                                    "Not a street map: no roads, places, labels or imagery."},
        "bounds": bounds,
        "center": center,
        "tiles": {"file": "tiles.pmtiles", "format": "pmtiles", "tileType": "mvt",
                  "sizeBytes": (out / "tiles.pmtiles").stat().st_size, "sha256": sha256(out / "tiles.pmtiles"),
                  "minZoom": MIN_ZOOM, "maxZoom": MAX_ZOOM},
        "styles": {"light": {"file": "style-light.json", "sha256": sha256(out / "style-light.json")},
                   "dark": {"file": "style-dark.json", "sha256": sha256(out / "style-dark.json")}},
        "boundary": {"status": "unapproved-candidate",
                     "source": "data/boundaries/bushehr-osm-admin4.geojson",
                     "auditReport": AUDIT,
                     "note": "Differs materially from the OCHA reference; awaiting GIS review."},
        "license": {"dataLicense": "ODbL-1.0", "attribution": ATTRIBUTION, "redistributionReviewed": False},
        "layers": {"places": {"status": "not-included"}, "roads": {"status": "not-included"},
                   "routingGraph": {"status": "not-included"}},
        "generator": {"name": "scripts/make-sample-package.py", "version": "1"},
    }
    (out / "manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"Built {len(tiles)} tiles, {manifest['tiles']['sizeBytes']} bytes -> {out}")
    verify(out)


def verify(out_dir):
    out = Path(out_dir)
    manifest = json.loads((out / "manifest.json").read_text(encoding="utf-8"))
    assert manifest["schemaVersion"] == 1
    tiles_meta = manifest["tiles"]
    assert sha256(out / tiles_meta["file"]) == tiles_meta["sha256"], "tiles checksum mismatch"
    assert (out / tiles_meta["file"]).stat().st_size == tiles_meta["sizeBytes"], "tiles size mismatch"
    for theme in ("light", "dark"):
        entry = manifest["styles"][theme]
        text = (out / entry["file"]).read_text(encoding="utf-8")
        assert sha256(out / entry["file"]) == entry["sha256"], f"{theme} style checksum mismatch"
        assert "http://" not in text and "https://" not in text, "style must not reference the network"
        assert text.count("{{TILES_URL}}") == 1
        json.loads(text)
    header, metadata, tiles = read_pmtiles(out / tiles_meta["file"])
    # header fields: 14 internal compression, 15 tile compression, 16 tile type, 17/18 zoom range
    assert (header[14], header[15], header[16]) == (2, 2, 1), "expected gzip directories, gzip tiles, MVT"
    assert (header[17], header[18]) == (tiles_meta["minZoom"], tiles_meta["maxZoom"]), "zoom range mismatch"
    bounds = [v / 1e7 for v in header[19:23]]
    assert all(abs(a - b) < 1e-6 for a, b in zip(bounds, manifest["bounds"])), "bounds mismatch"
    counts = {}
    for tid, blob in tiles.items():
        z, x, y = tileid_to_zxy(tid)
        assert zxy_to_tileid(z, x, y) == tid
        for name, feats in decode_tile(gzip.decompress(blob)).items():
            counts[name] = counts.get(name, 0) + len(feats)
    assert counts.get(LAYER_AREA) and counts.get(LAYER_OUTLINE) and counts.get(LAYER_GRATICULE), counts
    declared = {l["id"] for l in metadata["vector_layers"]}
    assert declared == set(counts), (declared, counts)
    print(f"Verified {len(tiles)} tiles; features per layer: {counts}")


def self_test():
    vectors = {(0, 0, 0): 0, (1, 0, 0): 1, (1, 0, 1): 2, (1, 1, 1): 3, (1, 1, 0): 4, (2, 0, 0): 5, (2, 3, 0): 20}
    for (z, x, y), tid in vectors.items():
        assert zxy_to_tileid(z, x, y) == tid, ((z, x, y), tid, zxy_to_tileid(z, x, y))
        assert tileid_to_zxy(tid) == (z, x, y), (tid, tileid_to_zxy(tid))
    for z in range(0, 6):
        seen = set()
        for x in range(1 << z):
            for y in range(1 << z):
                tid = zxy_to_tileid(z, x, y)
                assert tid not in seen and tileid_to_zxy(tid) == (z, x, y)
                seen.add(tid)
    assert varint(300) == b"\xac\x02" and zigzag(-1) == 1 and zigzag(1) == 2
    print("PMTiles tile ids and MVT primitives OK")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--out")
    group.add_argument("--verify")
    group.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    self_test()
    if args.out:
        build(args.out)
    elif args.verify:
        verify(args.verify)


if __name__ == "__main__":
    sys.exit(main())
