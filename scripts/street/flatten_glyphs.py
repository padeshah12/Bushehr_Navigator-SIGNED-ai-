#!/usr/bin/env python3
"""Turn build_pbf_glyphs output (<Font Name>/<start>-<end>.pbf) into flat package files.

Flat names (glyph-<Font-Name>-<start>-<end>.pbf) let the package stay a single directory and
let the style use one local URL template. Ranges with no glyphs are dropped; the ranges that the
labels must have are always kept.
"""
import argparse
import sys
from pathlib import Path

REQUIRED = ("0-255", "1536-1791", "65024-65279")
EMPTY_BELOW = 80  # bytes: a range with no glyph bitmaps is just the stack name and range


def varint(n):
    out = bytearray()
    while True:
        b = n & 0x7F
        n >>= 7
        out.append(b | (0x80 if n else 0))
        if not n:
            return bytes(out)


def empty_range(stack, rng):
    """A valid glyph file with no glyphs. MapLibre asks for every range a label touches; a range the
    font does not cover must still exist or the renderer logs a load failure for it."""
    name, r = stack.encode(), rng.encode()
    inner = b"\x0a" + varint(len(name)) + name + b"\x12" + varint(len(r)) + r
    return b"\x0a" + varint(len(inner)) + inner


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("src")
    ap.add_argument("dst")
    a = ap.parse_args()
    src, dst = Path(a.src), Path(a.dst)
    dst.mkdir(parents=True, exist_ok=True)
    kept, total = 0, 0
    stacks = []
    for font_dir in sorted(p for p in src.iterdir() if p.is_dir()):
        stack = font_dir.name.replace(" ", "-")
        stacks.append(stack)
        names = set()
        for f in sorted(font_dir.glob("*.pbf")):
            if f.stat().st_size >= EMPTY_BELOW or f.stem in REQUIRED:
                out = dst / f"glyph-{stack}-{f.stem}.pbf"
                out.write_bytes(f.read_bytes())
                names.add(f.stem)
                kept += 1
                total += f.stat().st_size
        for r in REQUIRED:
            if r not in names:
                sys.exit(f"{stack}: required glyph range {r} was not produced")
        filled = 0
        for start in range(0, 65536, 256):
            rng = f"{start}-{start + 255}"
            if rng not in names:
                (dst / f"glyph-{stack}-{rng}.pbf").write_bytes(empty_range(stack, rng))
                filled += 1
        print(f"{stack}: {len(names)} ranges with glyphs, {filled} empty placeholders")
    print(f"{kept} glyph files for {stacks}, {total / 1e6:.2f} MB")
    (dst / "stacks.txt").write_text("\n".join(stacks), encoding="utf-8")


if __name__ == "__main__":
    main()
