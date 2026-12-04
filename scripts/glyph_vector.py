"""Write a Material Symbols Rounded glyph (filled, weight 400) from the family font as an Android vector drawable.

    python3 scripts/glyph_vector.py E1A3 ic_widget_charging   (the codepoint of the glyph in family/.../Glyphs.kt)
"""
import sys
from pathlib import Path

from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen
from fontTools.ttLib import TTFont
from fontTools.varLib.instancer import instantiateVariableFont

FONT = Path(__file__).resolve().parents[1] / "family/src/main/res/font/material_symbols.ttf"
RES = Path(__file__).resolve().parents[1] / "app/src/main/res/drawable"


def main(name: str, out: str) -> None:
    font = TTFont(FONT)
    axes = {a.axisTag: a for a in font["fvar"].axes}
    limits = {"FILL": 1, "wght": 400, "GRAD": 0, "opsz": 24}
    font = instantiateVariableFont(font, {k: v for k, v in limits.items() if k in axes})
    glyph_set = font.getGlyphSet()
    target = "uni" + name.upper()
    if target not in glyph_set:
        raise SystemExit(f"glyph {name} not found")
    pen = SVGPathPen(glyph_set)
    # The font is 960 units to the em, the same as the vector's viewport: only the y axis is flipped.
    glyph_set[target].draw(TransformPen(pen, (1, 0, 0, -1, 0, 960)))
    path = pen.getCommands()
    (RES / f"{out}.xml").write_text(
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
        '    android:width="24dp" android:height="24dp"\n'
        '    android:viewportWidth="960" android:viewportHeight="960">\n'
        f'    <path android:fillColor="#FF000000"\n        android:pathData="{path}" />\n</vector>\n'
    )


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
