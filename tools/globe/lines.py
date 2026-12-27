#!/usr/bin/env python3
"""Makes the two line pictures of the globe: the coast lines and the borders of the countries.

    python tools/globe/lines.py --out app/src/main/assets/globe

They are part of the app, so this runs only when their meaning changes, not with every forecast. The lines are those of Natural Earth,
scale 1:110 million, which are in the public domain.

What a pixel means. The shader of the app (ui/globe/GlobeShader.kt) depends on this text, so change it only together with the app.

    Both pictures have 2880 x 1440 pixels with 8 bits, and their edges are 180 W, 180 E, 90 N and 90 S. So a degree has 8 pixels:

        x = (longitude + 180) * 8        y = (90 - latitude) * 8        (the middle of the first pixel is x = 0.5, y = 0.5)

    A pixel does not say whether there is a line. It says how far away the nearest line is, in degrees on the ground (1 degree is
    111 km), up to REACH. So the shader can draw a line that is thin and sharp at every zoom and at every latitude. A picture of the
    lines themselves would be 9 pixels of the screen wide and blurred when the globe is as large as possible.

    coast.png       distance = (pixel / 127.5 - 1) * 0.5        positive on land, negative on the sea, 0 on the coast line
                    Between the pixels it is a straight line, so one reading with a linear filter finds the coast line exactly.
    borders.png     distance = (pixel // 4) / 63 * 0.5
                    pixel & 1: a border crosses the way from the middle of this pixel to the middle of the pixel on the right
                    pixel & 2: the same for the way to the pixel below
                    Borders have no inside and no outside, so the shader takes the sides from these two bits: two of the four pixels
                    around a point are on different sides when a border crosses the way between them.

    A border that countries do not agree on is a row of dashes. They are part of the picture.

What is too small for the picture. In a fjord that is narrower than a pixel, some pixels are on the water and some are not. On the
globe that was a row of dots and white blots. So a disc with the radius ROOM rolls through all waters, and where it has no room, the
water becomes land: a fjord ends earlier and has a round end. So does what lies behind a narrow place, otherwise it would be a lake.
But a strait between two islands must not disappear. There the disc rolls between the shores and takes the room that it needs.
"""
import argparse
import json
import math
from pathlib import Path

import numpy as np
from PIL import Image

WIDTH, HEIGHT = 2880, 1440
PIXELS_PER_DEGREE = 8
REACH = 0.5
ROOM = 0.09
FINE = 4
LAKE = 1
STEPS = 63
DASH, GAP = 0.6, 0.45
ADDRESS = "https://raw.githubusercontent.com/nvkelso/natural-earth-vector/v5.1.2/geojson/ne_110m_%s.geojson"
COAST, LAND, BORDERS = "coastline", "land", "admin_0_boundary_lines_land"
AGREED = "International boundary (verify)"


def longitudes(scale=1):
    """Of the middle of the pixels. With a scale of 4, the picture has 4 times as many columns and rows."""
    return -180 + (np.arange(WIDTH * scale) + 0.5) / (PIXELS_PER_DEGREE * scale)


def latitudes(scale=1):
    return 90 - (np.arange(HEIGHT * scale) + 0.5) / (PIXELS_PER_DEGREE * scale)


def read(folder, name):
    """All lines of a file as (properties, points), with a point as (longitude, latitude). A polygon gives one line for each ring."""
    file = folder / ("ne_110m_%s.geojson" % name)
    if not file.exists():
        import requests  # only here, because the tests need no network
        answer = requests.get(ADDRESS % name, timeout=60)
        answer.raise_for_status()
        folder.mkdir(parents=True, exist_ok=True)
        file.write_bytes(answer.content)
    lines = []
    for feature in json.loads(file.read_text())["features"]:
        shape = feature["geometry"]
        parts = [shape["coordinates"]]
        for _ in range({"LineString": 0, "MultiLineString": 1, "Polygon": 1, "MultiPolygon": 2}[shape["type"]]):
            parts = [part for several in parts for part in several]
        lines += [(feature["properties"], np.array(part, float)[:, :2]) for part in parts]
    return lines


def distance_to(lines, scale=1, reach=REACH):
    """Degrees on the ground from the middle of every pixel to the nearest line, or infinity where that is more than the reach."""
    return nearest_line(lines, scale, reach)[0]


def nearest_line(lines, scale=1, reach=REACH):
    """The distance, and the number of the line."""
    width, height, density = WIDTH * scale, HEIGHT * scale, PIXELS_PER_DEGREE * scale
    latitude = latitudes(scale)
    nearest = np.full((height, width), np.inf, float if scale == 1 else np.float32)
    numbers = np.zeros((height, width), np.int32)
    for number, line in enumerate(lines):
        for start, end in zip(line, line[1:]):
            south, north = sorted((start[1], end[1]))
            rows = np.arange(max(0, int((90 - north - reach) * density)), min(height, int((90 - south + reach) * density) + 1))
            if not len(rows):
                continue
            # A degree of longitude gets shorter towards the poles.
            shrink = np.cos(np.radians(latitude[rows]))[:, None]
            aside = min(180, reach / shrink.min())
            west, east = sorted((start[0], end[0]))
            # These columns may lie beyond 180 degrees. Then they belong to the other side of the picture.
            columns = np.arange(math.floor((west - aside + 180) * density), math.ceil((east + aside + 180) * density) + 1)
            x = (-180 + (columns + 0.5) / density - start[0]) * shrink
            y = np.broadcast_to((latitude[rows] - start[1])[:, None], x.shape)
            along_x, along_y = (end[0] - start[0]) * shrink, end[1] - start[1]
            share = np.clip((x * along_x + y * along_y) / np.maximum(along_x ** 2 + along_y ** 2, 1e-12), 0, 1)
            distance = np.hypot(share * along_x - x, share * along_y - y)
            # Close to a pole there are more columns than the picture has, so a pixel can come more than once.
            for block in range(0, len(columns), width):
                part = slice(block, block + width)
                place = np.ix_(rows, columns[part] % width)
                closer = distance[:, part] < nearest[place]
                nearest[place] = np.where(closer, distance[:, part], nearest[place])
                numbers[place] = np.where(closer, number, numbers[place])
    nearest[nearest > reach] = np.inf
    return nearest, numbers


def inside(rings, scale=1):
    """True for every pixel whose middle is inside: an odd number of rings lies to the west of it."""
    longitude, latitude, density = longitudes(scale), latitudes(scale), PIXELS_PER_DEGREE * scale
    crossings = [[] for _ in latitude]
    for ring in rings:
        for start, end in zip(ring, ring[1:]):
            south, north = sorted((start[1], end[1]))
            for row in range(max(0, math.ceil((90 - north) * density - 0.5)),
                             min(len(latitude), math.floor((90 - south) * density - 0.5) + 1)):
                if south <= latitude[row] < north:
                    crossings[row].append(start[0] + (latitude[row] - start[1]) / (end[1] - start[1]) * (end[0] - start[0]))
    result = np.zeros((len(latitude), len(longitude)), bool)
    for row, places in enumerate(crossings):
        places.sort()
        for west, east in zip(places[::2], places[1::2]):
            result[row] ^= (longitude >= west) & (longitude < east)
    return result


def coast_picture(lines, rings):
    # Where the middle of the disc can be: the waters in which the next shore is at least ROOM away. Its edge is found on a finer grid.
    near, line = nearest_line(lines, FINE, ROOM + 0.1)
    depth = np.where(inside(rings, FINE), -near, near)
    is_deep = np.where(inside(rings), -1, distance_to(lines)) >= ROOM
    from_strait = distance_to(middle_of_straits(depth, island_numbers(lines)[line]))

    def water():
        """How far a place is from the edge of what the disc reaches, positive on the water."""
        from_edge = distance_to(level_line(depth, ROOM))
        return np.maximum(np.where(is_deep, ROOM + from_edge, ROOM - from_edge), ROOM - from_strait)

    lake = lakes(water() >= 0)
    is_deep &= ~lake
    depth[lake.repeat(FINE, 0).repeat(FINE, 1)] = 0
    return np.rint(127.5 - 127.5 * np.clip(water() / REACH, -1, 1)).astype(np.uint8)


def lakes(water):
    """The parts of the water that are smaller than LAKE, in square degrees on the ground."""
    size = np.cos(np.radians(latitudes())) / PIXELS_PER_DEGREE ** 2
    parts, areas, runs, before = [], [], [], []

    def part_of(run):
        while parts[run] != run:
            parts[run] = run = parts[parts[run]]
        return run

    for row, pixels in enumerate(water):
        edges = np.flatnonzero(np.diff(pixels, prepend=False, append=False))
        now = []
        for start, end in zip(edges[::2], edges[1::2]):
            number = len(parts)
            parts.append(number)
            areas.append((end - start) * size[row])
            now.append((start, end, number))
            for start_before, end_before, other in before:
                if start_before < end and start < end_before:
                    parts[part_of(other)] = number
        if now and now[0][0] == 0 and now[-1][1] == len(pixels):
            parts[part_of(now[0][2])] = part_of(now[-1][2])
        runs += [(row, *run) for run in now]
        before = now
    total = np.bincount([part_of(run) for run in range(len(parts))], areas)
    result = np.zeros_like(water)
    for row, start, end, number in runs:
        result[row, start:end] = total[part_of(number)] < LAKE
    return result


def island_numbers(lines):
    """A number for every line, the same one for all lines of a shore. The source cuts some shores, for example at 180 degrees."""
    numbers = np.arange(len(lines))
    ends = [{(round(x % 360, 3), round(y, 3)) for x, y in (line[0], line[-1])} for line in lines]
    for one in range(len(lines)):
        for other in range(one):
            if ends[one] & ends[other]:
                numbers[numbers == numbers[one]] = numbers[other]
    return numbers


def level_line(values, level):
    """Short lines where the values cross a level, exact between the pixels. The values are on the fine grid."""
    above = values - level
    corners = above[:-1], np.roll(above, -1, 1)[:-1], np.roll(above, -1, 1)[1:], above[1:]  # clockwise, beginning at the upper left
    signs = [corner > 0 for corner in corners]
    row, column = np.nonzero((signs[0] != signs[1]) | (signs[1] != signs[2]) | (signs[2] != signs[3]))
    corners = np.stack([corner[row, column] for corner in corners])
    start, end = corners, np.roll(corners, -1, 0)
    crossed = ((start > 0) != (end > 0)).T
    with np.errstate(divide="ignore", invalid="ignore"):
        share = np.where(crossed.T, start / (start - end), 0)
    x = np.stack([share[0], np.ones_like(share[1]), 1 - share[2], np.zeros_like(share[3])], 1) + column[:, None]
    y = np.stack([np.zeros_like(share[0]), share[1], np.ones_like(share[2]), 1 - share[3]], 1) + row[:, None]
    points = np.stack([-180 + (x + 0.5) / (PIXELS_PER_DEGREE * FINE), 90 - (y + 0.5) / (PIXELS_PER_DEGREE * FINE)], -1)
    order = np.argsort(~crossed, axis=1, kind="stable")
    result = []
    for first in (0, 2):
        cells = np.flatnonzero(crossed.sum(1) >= first + 2)
        result.append(np.stack([points[cells, order[cells, first]], points[cells, order[cells, first + 1]]], 1))
    return np.concatenate(result)


def middle_of_straits(depth, island):
    """Points between two islands where the water is too narrow. A fjord has the same island on both sides."""
    narrow = (depth > 0) & (depth < ROOM)
    result = []
    for down, right in ((0, 1), (1, 0)):
        def neighbour(of):
            return np.roll(of, -1, 1) if right else np.concatenate([of[1:], of[-1:]])
        row, column = np.nonzero(narrow & neighbour(narrow) & (island != neighbour(island)))
        longitude = -180 + (column + 0.5 + right / 2) / (PIXELS_PER_DEGREE * FINE)
        latitude = 90 - (row + 0.5 + down / 2) / (PIXELS_PER_DEGREE * FINE)
        result.append(np.stack([longitude, latitude], 1))
    return [np.stack([point, point]) for point in np.concatenate(result)]


def crossed(lines):
    """Two pictures of yes and no: does a line cross the way to the pixel on the right, and to the pixel below?"""
    right, below = np.zeros((HEIGHT, WIDTH), bool), np.zeros((HEIGHT, WIDTH), bool)
    for line in lines:
        x, y = _in_pixels(line)
        # A line that crosses a way and comes back has the same pixels on its sides as before. But when two lines cross the same way,
        # the strip between them is too narrow for this picture, and they are drawn as one.
        for ways, across, along in ((right, x, y), (below, y, x)):
            found = {}
            for a0, a1, b0, b1 in zip(across, across[1:], along, along[1:]):
                for step in range(math.ceil(min(b0, b1)), math.ceil(max(b0, b1))):
                    way = (step, math.floor(a0 + (step - b0) / (b1 - b0) * (a1 - a0)))
                    found[way] = not found.get(way, False)
            for (step, before), odd in found.items():
                row, column = (step, before) if ways is right else (before, step)
                if odd and 0 <= row < HEIGHT:
                    ways[row, column % WIDTH] = True
    return right, below


def until_the_next_way(line, first=True, last=True):
    """The line, longer at its ends until they reach a way between two pixels. The shader does not draw an end between such ways."""
    line = np.array(line, float)
    for end, inner in ((0, 1),) * first + ((-1, -2),) * last:
        x, y = _in_pixels(line)
        step = np.array([x[end] - x[inner], y[end] - y[inner]])
        reached = []
        for position, along in zip((x[end], y[end]), step):
            if abs(along) > 1e-9:
                edge = math.floor(position) + 1 if along > 0 else math.ceil(position) - 1
                reached.append((edge - position) / along)
        # A little further than the way itself, because a line that only touches it does not cross it.
        if reached:
            line[end] += (line[end] - line[inner]) * (min(reached) + 1e-6 / np.hypot(*step))
    return line


def dashes(line):
    """Dashes of the same length on the ground, whatever the latitude is."""
    lengths = np.hypot(np.diff(line[:, 0]) * np.cos(np.radians((line[1:, 1] + line[:-1, 1]) / 2)), np.diff(line[:, 1]))
    walked = np.concatenate([[0], np.cumsum(lengths)])
    result = []
    for start in np.arange(0, walked[-1], DASH + GAP):
        end = min(start + DASH, walked[-1])
        places = np.concatenate([[start], walked[(walked > start) & (walked < end)], [end]])
        result.append(np.stack([np.interp(places, walked, line[:, 0]), np.interp(places, walked, line[:, 1])], axis=1))
    return result


def border_picture(lines):
    """Every line gets longer at an end that stands alone. Ends that meet are left as they are, they close by themselves."""
    corners = {}
    for line in lines:
        for point in {tuple(point) for point in np.round(line, 3).tolist()}:
            corners[point] = corners.get(point, 0) + 1
    alone = [[corners[tuple(line[end])] == 1 for end in (0, -1)] for line in (np.round(line, 3).tolist() for line in lines)]
    lines = [until_the_next_way(line, *ends) for line, ends in zip(lines, alone)]
    right, below = crossed(lines)
    distance = np.minimum(distance_to(lines), REACH) / REACH
    return (np.rint(distance * STEPS) * 4 + below * 2 + right).astype(np.uint8)


def _in_pixels(line):
    """Positions in the picture, in which the middle of a pixel is a whole number."""
    return (line[:, 0] + 180) * PIXELS_PER_DEGREE - 0.5, (90 - line[:, 1]) * PIXELS_PER_DEGREE - 0.5


def main():
    arguments = argparse.ArgumentParser(description="Makes the pictures of the coast lines and the borders for the globe.")
    arguments.add_argument("--out", type=Path, required=True)
    arguments.add_argument("--source", type=Path, default=Path(".toolchain/natural-earth"), help="folder that keeps the downloaded files")
    arguments = arguments.parse_args()
    coast = coast_picture([line for _, line in read(arguments.source, COAST)], [ring for _, ring in read(arguments.source, LAND)])
    borders = []
    for about, line in read(arguments.source, BORDERS):
        borders += [line] if about["FEATURECLA"] == AGREED else dashes(line)
    arguments.out.mkdir(parents=True, exist_ok=True)
    for name, picture in (("coast.png", coast), ("borders.png", border_picture(borders))):
        Image.fromarray(picture).save(arguments.out / name, optimize=True)
        print("%s: %d KB" % (name, (arguments.out / name).stat().st_size // 1024))


if __name__ == "__main__":
    main()
