#!/usr/bin/env python3
"""Makes the file that tells the app in which alert zones of Météo-France a place lies.

    python tools/zones/build.py [--borders FILE] [--departments FILE] [--coast FILE]

Without files it downloads all three, from IGN and from data.gouv.fr. It writes app/src/main/assets/alert-zones-france.txt:

    department 29* Finistère            code and name, * = there is a coastal zone too, its code is 2910
    border 29,56: 477731 -35251 -5 …    where a department ends: at another one, at another country or at the sea
    coast 29: 486841 -36590 6 …         where the sea begins, only to measure how far away it is
    island 29: 480401 -48571 …          both

The numbers are latitude and longitude of the first point in 1/10000 degree (10 m), then the steps to the next points.

- The borders are those of IGN, simplified by at most 30 m. Then every town hall of France is in its own department. Those of
  Météo-France have a point every 1.4 km, and 16 town halls are on the wrong side.
- A line between two departments is stored once. So there is never a gap or an overlap between them.
- The coast is that of Météo-France. IGN follows the tide far up the rivers, and nobody there needs a warning about waves.
- The zones along the coast are strips in the sea, some kilometres away from the towns. So the app does not use them. It uses the coast line.
"""
import argparse
import json
import math
import urllib.request
from collections import defaultdict
from pathlib import Path

# "ADMIN EXPRESS COG CARTO", the edition of the current year. It does not have the regions overseas as in the alerts, so they are left out.
BORDERS = "https://data.geopf.fr/wfs/ows?SERVICE=WFS&VERSION=2.0.0&REQUEST=GetFeature&TYPENAMES=ADMINEXPRESS-COG-CARTO.LATEST:departement" \
    "&OUTPUTFORMAT=application/json&SRSNAME=EPSG:4326"
DEPARTMENTS = "https://www.data.gouv.fr/api/1/datasets/r/28f88146-bf36-41f3-a70c-e1871a96ebee"
COAST = "https://www.data.gouv.fr/api/1/datasets/r/306ed3be-382a-467b-8d7d-e405c01ab902"
ASSET = Path(__file__).resolve().parents[2] / "app/src/main/assets/alert-zones-france.txt"
SCALE = 10_000
KM_PER_DEGREE = 111.2
# So far a simplified line may be away from the real one: near a border every house counts, at the sea there is only water behind it.
BORDER_KM = 0.03
SHORE_KM = 0.2
SMALLEST_ISLAND_KM = 1
# Where the land border with Belgium, Spain (west and east) and Italy reaches the sea.
ENDS_OF_THE_COAST = ((51.09, 2.55), (43.37, -1.79), (42.43, 3.17), (43.78, 7.53))
NEAR_THE_STRIP_KM = 25


def polygons(feature):
    geometry = feature["geometry"]
    return [geometry["coordinates"]] if geometry["type"] == "Polygon" else geometry["coordinates"]


def points(ring):
    """(latitude, longitude), without the repeated last one. The height above the sea is left out."""
    return [(point[1], point[0]) for point in ring[:-1]]


def kilometres(point, a, b):
    """Distance of a point from the line between a and b."""
    shrink = math.cos(math.radians(point[0]))
    x, y = (point[1] - a[1]) * shrink, point[0] - a[0]
    dx, dy = (b[1] - a[1]) * shrink, b[0] - a[0]
    length = dx * dx + dy * dy
    along = max(0, min(1, (x * dx + y * dy) / length)) if length else 0
    return math.hypot(x - along * dx, y - along * dy) * KM_PER_DEGREE


def simplified(line, most):
    """Leaves out points as long as the line does not move by more than [most] kilometres. Both ends stay."""
    if line[0] == line[-1]:  # a ring: without a second fixed point nothing would be left of it
        far = max(range(len(line)), key=lambda i: kilometres(line[i], line[0], line[0]))
        parts = [(0, far), (far, len(line) - 1)]
    else:
        parts = [(0, len(line) - 1)]
    kept = {end for part in parts for end in part}
    while parts:
        first, last = parts.pop()
        if last - first < 2:
            continue
        at = max(range(first + 1, last), key=lambda i: kilometres(line[i], line[first], line[last]))
        if kilometres(line[at], line[first], line[last]) > most:
            kept.add(at)
            parts += [(first, at), (at, last)]
    return tuple(line[i] for i in sorted(kept))


def cut_into_lines(rings_of):
    """{code: rings} -> {line: codes}. A line ends where the neighbour changes."""
    neighbours = defaultdict(set)
    for rings in rings_of.values():
        for ring in rings:
            for i, point in enumerate(ring):
                neighbours[point].add(frozenset((ring[i - 1], ring[(i + 1) % len(ring)])))
    lines = defaultdict(list)
    for code, rings in rings_of.items():
        for ring in rings:
            ends = [i for i, point in enumerate(ring) if len(neighbours[point]) > 1]
            if not ends:  # an island, or a department inside of another one: always start at the same point
                start = ring.index(min(ring))
                ring = ring[start:] + ring[:start]
                ends = [0]
            for a, b in zip(ends, ends[1:] + [ends[0] + len(ring)]):
                line = tuple(ring[i % len(ring)] for i in range(a, b + 1))
                lines[min(line, line[::-1])].append(code)
    return dict(lines)


def cut_at_the_ends_of_the_coast(lines, ends):
    """The outer line of a department at the sea can go on along another country. Cut it at the points near the given ones."""
    outer = [line for line, codes in lines.items() if len(codes) == 1]
    for latitude, longitude in ends:
        end = (latitude, longitude)
        line = min(outer, key=lambda candidate: min(kilometres(end, p, p) for p in candidate))
        at = min(range(len(line)), key=lambda i: kilometres(end, line[i], line[i]))
        if 0 < at < len(line) - 1:
            codes = lines.pop(line)
            outer.remove(line)
            for part in (line[:at + 1], line[at:]):
                lines[part] = codes
                outer.append(part)
    return lines


def is_coast(line, codes, strips):
    if len(codes) > 1 or codes[0] + "10" not in strips:
        return False
    middle = sorted(min(kilometres(point, a, b) for ring in strips[codes[0] + "10"] for a, b in zip(ring, ring[1:] + ring[:1])) for point in line)
    return middle[len(middle) // 2] < NEAR_THE_STRIP_KM


def size_km(ring):
    return max(kilometres(point, ring[0], ring[0]) for point in ring)


def as_text(kind, codes, line):
    numbers = [(round(latitude * SCALE), round(longitude * SCALE)) for latitude, longitude in line]
    steps = [(b[0] - a[0], b[1] - a[1]) for a, b in zip(numbers, numbers[1:])]
    return "%s %s: %s" % (kind, ",".join(codes), " ".join("%d %d" % step for step in [numbers[0], *steps] if step != (0, 0)))


def coast_of(rings_of, strips, ends):
    """The lines of the coast that Météo-France draws. The other lines of its file are not needed."""
    lines = cut_at_the_ends_of_the_coast(cut_into_lines(rings_of), ends)
    return [("coast", codes, line) for line, codes in lines.items() if is_coast(line, codes, strips)]


def borders_of(rings_of, strips):
    for line, codes in cut_into_lines(rings_of).items():
        is_ring = len(codes) == 1 and line[0] == line[-1]
        if is_ring and size_km(line) < SMALLEST_ISLAND_KM:
            continue
        kind = "island" if is_ring and is_coast(line, codes, strips) else "border"
        yield kind, codes, simplified(line, BORDER_KM if len(codes) > 1 else SHORE_KM)


def build(borders, departments, coast, ends=ENDS_OF_THE_COAST):
    """All arguments are GeoJSON. Returns the text of the asset."""
    def rings_of(features, code):
        return {code(f["properties"]): [points(ring) for polygon in polygons(f) for ring in polygon] for f in features["features"]}

    names = {f["properties"]["code"]: f["properties"]["nom"] for f in departments["features"]}
    strips = rings_of(coast, lambda one: one["code"])
    exact = {code: rings for code, rings in rings_of(borders, lambda one: one["code_insee"]).items() if code in names}
    unknown = [code for code in strips if code[-2:] != "10" or code[:-2] not in names]
    if unknown:
        raise SystemExit("coastal zones without a department: %s" % unknown)
    if len(exact) != len(names):
        raise SystemExit("departments without borders: %s" % sorted(names.keys() - exact.keys()))
    lines = [*coast_of(rings_of(departments, lambda one: one["code"]), strips, ends), *borders_of(exact, strips)]
    without = [code for code in strips if not any(kind == "coast" and codes == [code[:-2]] for kind, codes, _ in lines)]
    if without:
        raise SystemExit("coastal zones without a coast: %s" % without)
    return "\n".join([
        "# The departments of metropolitan France and their coast, to find the alert zones of a place.",
        "# Made by tools/zones/build.py, which explains the format. Do not edit.",
        "# Sources: IGN, ADMIN EXPRESS COG CARTO, and Météo-France on data.gouv.fr. Both Licence Ouverte 2.0, simplified and rearranged.",
        *("department %s%s %s" % (code, "*" if code + "10" in strips else "", names[code]) for code in sorted(names)),
        *sorted(as_text(kind, sorted(codes), line) for kind, codes, line in lines),
    ]) + "\n"


def load(source):
    if source.startswith("https://"):
        with urllib.request.urlopen(source, timeout=120) as answer:
            return json.load(answer)
    return json.loads(Path(source).read_text(encoding="utf-8"))


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--borders", default=BORDERS, help="GeoJSON file instead of the download")
    parser.add_argument("--departments", default=DEPARTMENTS, help="GeoJSON file instead of the download")
    parser.add_argument("--coast", default=COAST, help="GeoJSON file instead of the download")
    parser.add_argument("--out", type=Path, default=ASSET)
    options = parser.parse_args()
    text = build(load(options.borders), load(options.departments), load(options.coast))
    options.out.parent.mkdir(parents=True, exist_ok=True)
    options.out.write_text(text, encoding="utf-8")
    print("%s: %d KB" % (options.out, len(text.encode()) // 1024))


if __name__ == "__main__":
    main()
