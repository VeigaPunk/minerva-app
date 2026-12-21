#!/usr/bin/env python3
"""Drops the Nerd Font icon glyphs (Unicode private use areas) that Minerva never draws.

Usage: pip install fonttools && tools/subset-fonts.py UPSTREAM.ttf app/src/main/res/font/NAME.ttf
Every text and symbol code point outside the private use areas is kept, with its hinting, and the
vertical metrics stay those of the upstream font so line heights do not move.
"""
import sys

from fontTools import subset
from fontTools.ttLib import TTFont


def private_use(code):
    return 0xE000 <= code <= 0xF8FF or code >= 0xF0000


def main(source, target):
    font = TTFont(source, recalcBBoxes=False, recalcTimestamp=False)
    options = subset.Options(
        layout_features=["*"], name_IDs=["*"], name_languages=["*"], name_legacy=True,
        notdef_outline=True, glyph_names=False, recalc_bounds=False, recalc_timestamp=False,
        recalc_average_width=False)
    options.drop_tables += ["FFTM", "PfEd"]  # FontForge editor data
    subsetter = subset.Subsetter(options)
    subsetter.populate(unicodes=[code for code in font.getBestCmap() if not private_use(code)])
    subsetter.subset(font)
    font.save(target)


if __name__ == "__main__":
    main(*sys.argv[1:])
