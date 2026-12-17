#!/usr/bin/env python3
"""Fail unless a font can draw Persian text the way MapLibre needs it.

MapLibre Native shapes Arabic script itself, producing Arabic Presentation Forms code points
(U+FE70-FEFC). A font whose cmap lacks those forms would print isolated or missing letters, so
this is checked rather than assumed. Latin and Persian digits are checked too.
"""
import sys

from fontTools.ttLib import TTFont

PERSIAN_LETTERS = "ابپتثجچحخدذرزژسشصضطظعغفقکگلمنوهیءآأإؤئۀ"
FORMS_B = range(0xFE8D, 0xFEFD)


def main():
    bad = False
    for path in sys.argv[1:]:
        cmap = TTFont(path).getBestCmap()
        base = sum(ord(ch) in cmap for ch in PERSIAN_LETTERS) / len(PERSIAN_LETTERS)
        forms = sum(cp in cmap for cp in FORMS_B) / len(FORMS_B)
        digits = sum(cp in cmap for cp in range(0x06F0, 0x06FA)) / 10
        latin = sum(ord(ch) in cmap for ch in "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789") / 62
        print(f"{path}: persian-letters {base:.0%}, presentation-forms-B {forms:.0%}, persian-digits {digits:.0%}, latin {latin:.0%}")
        if base < 0.95 or forms < 0.85 or digits < 1 or latin < 1:
            bad = True
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    main()
