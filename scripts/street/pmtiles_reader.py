"""Small, dependency-free PMTiles v3 reader and MVT decoder used by the street-package checks.

Unlike scripts/make-sample-package.py this handles leaf directories (real Planetiler output)
and never loads the whole archive into memory.
"""
from __future__ import annotations

import gzip
import json
import math
import struct
from pathlib import Path

HEADER = struct.Struct("<7sB11QBBBBBBiiiiBii")
assert HEADER.size == 127


def _rotate(n, x, y, rx, ry):
    if ry == 0:
        if rx == 1:
            x = n - 1 - x
            y = n - 1 - y
        x, y = y, x
    return x, y


def zxy_to_tileid(z, x, y):
    acc = 0
    for t in range(z):
        acc += (1 << t) * (1 << t)
    n = 1 << z
    d = 0
    s = n // 2
    while s > 0:
        rx = 1 if (x & s) else 0
        ry = 1 if (y & s) else 0
        d += s * s * ((3 * rx) ^ ry)
        x, y = _rotate(n, x, y, rx, ry)
        s //= 2
    return acc + d


def tileid_to_zxy(tid):
    z = 0
    while True:
        count = (1 << z) * (1 << z)
        if tid < count:
            break
        tid -= count
        z += 1
    n = 1 << z
    x = y = 0
    t = tid
    s = 1
    while s < n:
        rx = 1 & (t // 2)
        ry = 1 & (t ^ rx)
        x, y = _rotate(s, x, y, rx, ry)
        x += s * rx
        y += s * ry
        t //= 4
        s *= 2
    return z, x, y


def lonlat_to_tile(lon, lat, z):
    n = 1 << z
    x = int((lon + 180.0) / 360.0 * n)
    lat_r = math.radians(lat)
    y = int((1.0 - math.asinh(math.tan(lat_r)) / math.pi) / 2.0 * n)
    return min(max(x, 0), n - 1), min(max(y, 0), n - 1)


def _read_varint(data, pos):
    value = shift = 0
    while True:
        b = data[pos]
        pos += 1
        value |= (b & 0x7F) << shift
        if not b & 0x80:
            return value, pos
        shift += 7


def _decompress(data, kind):
    if kind == 2:
        return gzip.decompress(data)
    if kind in (0, 1):
        return data
    raise ValueError(f"unsupported compression {kind}")


def _parse_directory(data):
    pos = 0
    n, pos = _read_varint(data, pos)
    ids, last = [], 0
    for _ in range(n):
        delta, pos = _read_varint(data, pos)
        last += delta
        ids.append(last)
    runs = []
    for _ in range(n):
        v, pos = _read_varint(data, pos)
        runs.append(v)
    lengths = []
    for _ in range(n):
        v, pos = _read_varint(data, pos)
        lengths.append(v)
    offsets, prev_end = [], None
    for i in range(n):
        v, pos = _read_varint(data, pos)
        offsets.append(prev_end if v == 0 else v - 1)
        prev_end = offsets[-1] + lengths[i]
    return list(zip(ids, runs, lengths, offsets))


class PMTiles:
    def __init__(self, path):
        self.path = Path(path)
        self.size = self.path.stat().st_size
        self._f = open(self.path, "rb")
        h = HEADER.unpack(self._f.read(127))
        if h[0] != b"PMTiles" or h[1] != 3:
            raise ValueError("not a PMTiles v3 archive")
        (self.root_off, self.root_len, self.meta_off, self.meta_len, self.leaf_off, self.leaf_len,
         self.data_off, self.data_len, self.addressed, self.entries, self.contents) = h[2:13]
        (self.clustered, self.internal_comp, self.tile_comp, self.tile_type,
         self.min_zoom, self.max_zoom) = h[13:19]
        self.bounds = tuple(v / 1e7 for v in h[19:23])
        self.center_zoom = h[23]
        self.center = (h[24] / 1e7, h[25] / 1e7)
        if self.data_off + self.data_len > self.size:
            raise ValueError("tile data extends past the end of the file")
        self._root = None

    def close(self):
        self._f.close()

    def _read(self, offset, length):
        self._f.seek(offset)
        data = self._f.read(length)
        if len(data) != length:
            raise ValueError("short read")
        return data

    def metadata(self):
        raw = _decompress(self._read(self.meta_off, self.meta_len), self.internal_comp)
        return json.loads(raw)

    def _directory(self, offset, length):
        return _parse_directory(_decompress(self._read(offset, length), self.internal_comp))

    def root(self):
        if self._root is None:
            self._root = self._directory(self.root_off, self.root_len)
        return self._root

    def walk(self):
        """Yield (tile_id, offset, length) for every addressed tile (runs expanded)."""
        stack = [self.root()]
        while stack:
            for tid, run, length, offset in stack.pop():
                if run == 0:
                    stack.append(self._directory(self.leaf_off + offset, length))
                else:
                    for k in range(run):
                        yield tid + k, offset, length

    def get_raw(self, z, x, y):
        tid = zxy_to_tileid(z, x, y)
        entries = self.root()
        for _ in range(4):
            lo, hi, found = 0, len(entries) - 1, None
            while lo <= hi:
                mid = (lo + hi) // 2
                if entries[mid][0] <= tid:
                    found, lo = mid, mid + 1
                else:
                    hi = mid - 1
            if found is None:
                return None
            eid, run, length, offset = entries[found]
            if run == 0:
                entries = self._directory(self.leaf_off + offset, length)
                continue
            if tid < eid + run:
                return self._read(self.data_off + offset, length)
            return None
        return None

    def get_tile(self, z, x, y):
        raw = self.get_raw(z, x, y)
        return None if raw is None else _decompress(raw, self.tile_comp)


# ---------------------------------------------------------------- MVT

def _fields(data):
    pos = 0
    while pos < len(data):
        key, pos = _read_varint(data, pos)
        num, wire = key >> 3, key & 7
        if wire == 0:
            val, pos = _read_varint(data, pos)
        elif wire == 2:
            ln, pos = _read_varint(data, pos)
            val = data[pos:pos + ln]
            pos += ln
        elif wire == 1:
            val = data[pos:pos + 8]
            pos += 8
        elif wire == 5:
            val = data[pos:pos + 4]
            pos += 4
        else:
            raise ValueError(f"wire type {wire}")
        yield num, wire, val


def _packed_varints(data):
    pos, out = 0, []
    while pos < len(data):
        v, pos = _read_varint(data, pos)
        out.append(v)
    return out


def _value(data):
    for num, _, val in _fields(data):
        if num == 1:
            return val.decode("utf-8")
        if num == 2:
            return struct.unpack("<f", val)[0]
        if num == 3:
            return struct.unpack("<d", val)[0]
        if num in (4, 5):
            return val
        if num == 6:
            return (val >> 1) ^ -(val & 1)
        if num == 7:
            return bool(val)
    return None


def _zigzag(n):
    return (n >> 1) ^ -(n & 1)


def _points(geometry):
    """Decode a MVT point geometry to [(x, y)] in tile units."""
    vals, out, x, y, i = _packed_varints(geometry), [], 0, 0, 0
    while i < len(vals):
        cmd, count = vals[i] & 7, vals[i] >> 3
        i += 1
        if cmd == 1:
            for _ in range(count):
                x += _zigzag(vals[i])
                y += _zigzag(vals[i + 1])
                i += 2
                out.append((x, y))
        else:
            break
    return out


def _paths(geometry):
    """Decode MVT line/polygon geometry to a list of paths [(x, y), ...] in tile units (polygon rings are not re-closed)."""
    vals, paths, cur, x, y, i = _packed_varints(geometry), [], None, 0, 0, 0
    while i < len(vals):
        cmd, count = vals[i] & 7, vals[i] >> 3
        i += 1
        if cmd == 7:
            continue
        for _ in range(count):
            x += _zigzag(vals[i])
            y += _zigzag(vals[i + 1])
            i += 2
            if cmd == 1:
                cur = [(x, y)]
                paths.append(cur)
            else:
                cur.append((x, y))
    return paths


def tile_point_to_lonlat(z, tx, ty, x, y, extent=4096):
    n = 1 << z
    lon = (tx + x / extent) / n * 360.0 - 180.0
    lat = math.degrees(math.atan(math.sinh(math.pi * (1 - 2 * (ty + y / extent) / n))))
    return lon, lat


def decode_mvt(data):
    """Return {layer: [{'type': int, 'props': dict, 'points': [(x, y)] (type 1 only)}]}; extents in 'extent'."""
    layers = {}
    for num, _, body in _fields(data):
        if num != 3:
            continue
        name, keys, values, feats, extent = None, [], [], [], 4096
        for n2, _, v2 in _fields(body):
            if n2 == 1:
                name = v2.decode("utf-8")
            elif n2 == 2:
                feats.append(v2)
            elif n2 == 3:
                keys.append(v2.decode("utf-8"))
            elif n2 == 4:
                values.append(_value(v2))
            elif n2 == 5:
                extent = v2
        out = []
        for f in feats:
            gtype, tags, geom = 0, [], b""
            for n3, _, v3 in _fields(f):
                if n3 == 3:
                    gtype = v3
                elif n3 == 2:
                    tags = _packed_varints(v3)
                elif n3 == 4:
                    geom = v3
            props = {keys[tags[i]]: values[tags[i + 1]] for i in range(0, len(tags) - 1, 2)}
            item = {"type": gtype, "props": props, "extent": extent}
            if gtype == 1:
                item["points"] = _points(geom)
            elif gtype in (2, 3):
                item["paths"] = _paths(geom)
            out.append(item)
        layers[name] = out
    return layers
