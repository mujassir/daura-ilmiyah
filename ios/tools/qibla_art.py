"""Makes what the Qibla screen of both apps is drawn with: the land on its dial, the prayer mat, the Kaaba and the sun.

    python3 tools/qibla_art.py <land-110m.json>

The land is Natural Earth's (public domain), as the npm package world-atlas 2.0.2 has it (land-110m.json). It becomes
Daura/Resources/qibla-land.json: a list of outlines, each `[lng, lat, lng, lat, …]` in hundredths of a degree. The
pictures become SVG in Assets.xcassets for iOS and vector drawables of feature/prayer for Android.
"""
import json
import math
import sys
from pathlib import Path

IOS = Path(__file__).parent.parent / "Daura"
ANDROID = Path(__file__).parent.parent.parent / "android-native/feature/prayer/src/main/res/drawable"


def land(source):
    world = json.loads(Path(source).read_text())
    (sx, sy), (tx, ty) = world["transform"]["scale"], world["transform"]["translate"]
    arcs = []
    for arc in world["arcs"]:
        x = y = 0
        points = []
        for dx, dy in arc:
            x, y = x + dx, y + dy
            points.append((round((x * sx + tx) * 100), round((y * sy + ty) * 100)))
        arcs.append(points)
    rings = []
    for shape in world["objects"]["land"]["geometries"]:
        for polygon in shape["arcs"] if shape["type"] == "MultiPolygon" else [shape["arcs"]]:
            for ring in polygon:
                points = []
                for index in ring:
                    for point in arcs[index] if index >= 0 else reversed(arcs[~index]):
                        if not points or points[-1] != point:
                            points.append(point)
                rings.append([value for point in points for value in point])
    (IOS / "Resources/qibla-land.json").write_text(json.dumps(rings, separators=(",", ":")) + "\n")


# A picture is a list of (path, fill, stroke, width, opacity), around 0, 0.
def fill(path, color, opacity=1.0):
    return path, color, None, 0, opacity


def line(path, color, width, filled=None):
    return path, filled, color, width, 1.0


def polygon(points):
    return "M" + "L".join(f"{x:.2f},{y:.2f}" for x, y in points) + "Z"


def box(x, y, w, h):
    return polygon([(x, y), (x + w, y), (x + w, y + h), (x, y + h)])


def ellipse(rx, ry, cy=0.0):
    return f"M{-rx},{cy}A{rx},{ry} 0 1 1 {rx},{cy}A{rx},{ry} 0 1 1 {-rx},{cy}Z"


def mat():
    """Seen from above, its niche to the top."""
    gold, cream, red, bright, green = "#D9AE55", "#ECD9A8", "#6F2430", "#8D3340", "#174A33"
    diamonds = [(x, y) for x in range(-30, 31, 12) for y in (-56, 56)] + [(x, y) for y in range(-44, 45, 11) for x in (-32, 32)]
    return [
        fill(box(-40, -65, 84, 134), "#000000", 0.16),
        line("".join(f"M{x},-72V72" for x in range(-40, 41, 4)), "#E9D9B4", 1.5),
        fill(box(-42, -66, 84, 132), red),
        line(box(-38, -62, 76, 124), gold, 1.5),
        fill("".join(polygon([(x, y - 3.5), (x + 3.5, y), (x, y + 3.5), (x - 3.5, y)]) for x, y in diamonds), cream),
        line(box(-26, -50, 52, 100), gold, 1, bright),
        line("M-19,44V-14C-19,-28 -6,-32 0,-44C6,-32 19,-28 19,-14V44Z", cream, 1.5, green),
        # A lamp in the niche, and a plant under it.
        line("M0,-43V-22", gold, 1),
        fill("M-4,-22H4L6,-12L0,-7L-6,-12Z", gold),
        line("M0,40V8M0,28C-10,26 -11,18 -10,12M0,28C10,26 11,18 10,12", gold, 1.5),
    ]


def kaaba():
    """From above one corner: black cloth with its gold band, the door, a pale roof and the marble foot."""
    left, back, right, front = (-26, -17), (2, -26), (26, -18), (-4, -9)

    def side(a, b, high, low):
        return lambda u, v: (a[0] + (b[0] - a[0]) * u, a[1] + (b[1] - a[1]) * u + (high + (low - high) * u) * v)

    shade, light = side(left, front, 31, 35), side(front, right, 35, 33)

    def part(of, u0, u1, v0, v1):
        return polygon([of(u0, v0), of(u1, v0), of(u1, v1), of(u0, v1)])

    def folds(of):
        return "".join("M%.2f,%.2fL%.2f,%.2f" % (*of(u, 0.42), *of(u, 0.97)) for u in (0.2, 0.4, 0.6, 0.8))

    def pattern(of):
        return "".join(part(of, 0.08 + i * 0.155, 0.15 + i * 0.155, 0.25, 0.31) for i in range(6))

    return [
        fill(ellipse(31, 7, 25), "#000000", 0.22),
        fill(polygon([(-29, 13), (-4, 23), (29, 14), (29, 18), (-4, 29), (-29, 17)]), "#E9E4D8"),
        fill(polygon([(-4, 23), (29, 14), (29, 18), (-4, 29)]), "#C9C2B2"),
        # The pale edge keeps it apart from a dark screen.
        line(polygon([left, back, right, (26, 15), (-4, 26), (-26, 14)]), "#F4EFE2", 1.5, "#111214"),
        fill(part(shade, 0, 1, 0, 1), "#0E0F11"),
        fill(part(light, 0, 1, 0, 1), "#26282C"),
        line(folds(shade), "#24262A", 0.9),
        line(folds(light), "#3A3D42", 0.9),
        fill(polygon([left, back, right, front]), "#C9C4B8"),
        fill(polygon([(-21, -17), (2, -24), (21, -18), (-4, -11.5)]), "#E9E4D8"),
        fill(part(shade, 0, 1, 0.2, 0.36), "#B98A2E"),
        fill(part(light, 0, 1, 0.2, 0.36), "#E8BD5A"),
        fill(pattern(shade), "#6B4C12"),
        fill(pattern(light), "#8A6418"),
        fill(part(light, 0.16, 0.44, 0.46, 0.9), "#F3D27C"),
        fill(part(light, 0.2, 0.4, 0.51, 0.9), "#C8952F"),
        line("M%.2f,%.2fL%.2f,%.2f" % (*light(0.3, 0.51), *light(0.3, 0.9)), "#7D5A14", 1),
    ]


def sun():
    turns = [math.radians(degrees) for degrees in range(0, 360, 45)]
    return [
        line("".join("M%.2f,%.2fL%.2f,%.2f" % (14 * math.sin(t), -14 * math.cos(t), 20 * math.sin(t), -20 * math.cos(t)) for t in turns), "#E8961E", 3),
        fill(ellipse(11, 11), "#F6B73C"),
    ]


def save(name, picture, width, height):
    folder = IOS / f"Assets.xcassets/Qibla{name}.imageset"
    folder.mkdir(exist_ok=True)
    svg = [f'<svg xmlns="http://www.w3.org/2000/svg" width="{width}" height="{height}" viewBox="0 0 {width} {height}">',
           f'<g transform="translate({width / 2:g} {height / 2:g})" stroke-linecap="round" stroke-linejoin="round">']
    vector = ["<!-- Made by ios/tools/qibla_art.py. -->", '<vector xmlns:android="http://schemas.android.com/apk/res/android"',
              f'    android:width="{width}dp" android:height="{height}dp" android:viewportWidth="{width}" android:viewportHeight="{height}">',
              f'    <group android:translateX="{width / 2:g}" android:translateY="{height / 2:g}">']
    for path, filled, stroke, thick, opacity in picture:
        svg.append(f'<path d="{path}" fill="{filled or "none"}"' + (f' fill-opacity="{opacity}"' if opacity < 1 else "")
                   + (f' stroke="{stroke}" stroke-width="{thick}"' if stroke else "") + "/>")
        vector.append(f'        <path android:pathData="{path}"' + (f' android:fillColor="{filled}"' if filled else "")
                      + (f' android:fillAlpha="{opacity}"' if opacity < 1 else "")
                      + (f' android:strokeColor="{stroke}" android:strokeWidth="{thick}" android:strokeLineCap="round" android:strokeLineJoin="round"' if stroke else "") + " />")
    (folder / f"{name.lower()}.svg").write_text("\n".join(svg + ["</g>", "</svg>"]) + "\n")
    (folder / "Contents.json").write_text(json.dumps({
        "images": [{"filename": f"{name.lower()}.svg", "idiom": "universal"}], "info": {"author": "xcode", "version": 1},
        "properties": {"preserves-vector-representation": True}}, indent=2) + "\n")
    (ANDROID / f"qibla_{name.lower()}.xml").write_text("\n".join(vector + ["    </group>", "</vector>"]) + "\n")


if __name__ == "__main__":
    land(sys.argv[1])
    save("Mat", mat(), 92, 148)
    save("Kaaba", kaaba(), 68, 68)
    save("Sun", sun(), 46, 46)
