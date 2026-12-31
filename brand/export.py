#!/usr/bin/env python3
"""Derives every brand asset from the master logo, so the mark is drawn once.

    python3 brand/export.py          (needs Inkscape for the PNG files)

Writes the transparent SVG variants, the Android vector drawables and the Google Play graphics.
"""

import pathlib
import subprocess
import xml.etree.ElementTree as ET

BRAND = pathlib.Path(__file__).resolve().parent
ROOT = BRAND.parent
DRAWABLE = ROOT / "android/app/src/main/res/drawable"
STORE = ROOT / "docs/store/images"
GREEN = "#286851"
SVG = "{http://www.w3.org/2000/svg}"

# The mark's smallest enclosing circle and its bounding box, in the master's units.
CENTRE, RADIUS = (1056.0, 963.5), 886.69
LEFT, TOP, RIGHT, BOTTOM = 360, 413, 1752, 1525

paths = [p.get("d") for p in ET.parse(BRAND / "vocabsprig.svg").iter(f"{SVG}path")]


def placement(size, centre, scale):
    """Scale about the origin, then move [centre] of the master to the middle of a square of [size]."""
    return scale, size / 2 - scale * centre[0], size / 2 - scale * centre[1]


def drawable(name, size, centre, scale):
    scale, x, y = placement(size, centre, scale)
    shapes = "".join(
        f'\n        <path\n            android:fillColor="#FFFFFFFF"\n            android:fillType="evenOdd"\n'
        f'            android:pathData="{d}" />'
        for d in paths
    )
    (DRAWABLE / f"{name}.xml").write_text(
        f'<?xml version="1.0" encoding="utf-8"?>\n<!-- Generated from brand/vocabsprig.svg by brand/export.py. -->\n'
        f'<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
        f'    android:width="{size}dp"\n    android:height="{size}dp"\n'
        f'    android:viewportWidth="{size}"\n    android:viewportHeight="{size}">\n'
        f'    <group\n        android:scaleX="{scale:.6f}"\n        android:scaleY="{scale:.6f}"\n'
        f'        android:translateX="{x:.3f}"\n        android:translateY="{y:.3f}">{shapes}\n'
        f'    </group>\n</vector>\n'
    )


def mark(name, view_box, fill, transform=None):
    shapes = "".join(f'\n    <path d="{d}"/>' for d in paths)
    group = f' transform="{transform}"' if transform else ""
    (BRAND / f"{name}.svg").write_text(
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="{view_box}" role="img" aria-label="VocabSprig">\n'
        f'  <g fill="{fill}" fill-rule="evenodd"{group}>{shapes}\n  </g>\n</svg>\n'
    )


def png(source, target, width, height, mode="RGBA_8"):
    subprocess.run(
        ["inkscape", str(source), "--export-type=png", f"--export-filename={target}",
         f"--export-width={width}", f"--export-height={height}", f"--export-png-color-mode={mode}"],
        check=True, capture_output=True,
    )


# Launcher foreground: the mark inside the 66 dp circle every mask keeps, with a small margin.
foreground = 31 / RADIUS
drawable("ic_launcher_foreground", 108, CENTRE, foreground)
# Status bar: the mark's box across 22 of 24 dp.
drawable("ic_notification", 24, ((LEFT + RIGHT) / 2, (TOP + BOTTOM) / 2), 22 / (RIGHT - LEFT))

scale, x, y = placement(108, CENTRE, foreground)
mark("vocabsprig-foreground", "0 0 108 108", "#ffffff", f"translate({x:.3f} {y:.3f}) scale({scale:.6f})")
margin = 24
mark("vocabsprig-mark", f"{LEFT - margin} {TOP - margin} {RIGHT - LEFT + 2 * margin} {BOTTOM - TOP + 2 * margin}", GREEN)

STORE.mkdir(parents=True, exist_ok=True)
png(BRAND / "vocabsprig.svg", STORE / "icon-512.png", 512, 512)
# Play refuses transparency in the feature graphic.
png(BRAND / "feature-graphic.svg", STORE / "feature-graphic.png", 1024, 500, mode="RGB_8")
