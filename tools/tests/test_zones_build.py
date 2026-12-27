"""The file with the alert zones: tools/zones/build.py, and the finished file in the app."""
import random
import unittest
from collections import Counter

from zones import build


def feature(code, *rings, name="Somewhere"):
    """One polygon for each ring. The points are (longitude, latitude) like in GeoJSON, the first one is repeated here."""
    return {"properties": {"code": code, "nom": name}, "geometry": {"type": "MultiPolygon", "coordinates": [[ring + ring[:1]] for ring in rings]}}


def box(west, south, east, north):
    return [(west, south), (east, south), (east, north), (west, north)]


def read(text):
    """{code: lines} of the borders, and the kind of every line, the way the app reads the file."""
    lines, kinds = {}, {}
    for row in text.splitlines():
        kind, _, rest = row.partition(" ")
        if kind in ("border", "coast", "island"):
            codes, _, numbers = rest.partition(": ")
            values = list(map(int, numbers.split()))
            points = [(values[0], values[1])]
            for north, east in zip(values[2::2], values[3::2]):
                points.append((points[-1][0] + north, points[-1][1] + east))
            kinds[tuple(points)] = kind
            for code in codes.split(",") if kind != "coast" else []:
                lines.setdefault(code, []).append(points)
    return lines, kinds


def owners(lines, latitude, longitude):
    """The departments around a point: a line to the east crosses their borders an odd number of times."""
    def crossings(border):
        return sum((a[0] > latitude) != (b[0] > latitude) and longitude < (b[1] - a[1]) * (latitude - a[0]) / (b[0] - a[0]) + a[1]
                   for line in border for a, b in zip(line, line[1:]))
    return [code for code, border in lines.items() if crossings(border) % 2]


def exact(code, *rings):
    """As IGN writes it."""
    return {**feature(code, *rings), "properties": {"code_insee": code, "nom_officiel": "Not used"}}


# The sea is in the west. 01 is at the coast and has an island, 02 lies behind it and next to another country, 03 lies inside of 02.
DEPARTMENTS = {"features": [
    feature("01", [(0, 45), (1, 45), (1, 46), (0, 46), (0, 45.5)], name="Côte"),
    feature("02", [(1, 45), (2, 45), (2, 46), (1, 46)]),
    feature("03", box(1.4, 45.4, 1.6, 45.6)),
]}
# The border between 01 and 02 makes a bend that matters, and one of 10 metres that does not. There are a rock and a department overseas.
BEND = [(1, 45), (1.0001, 45.2), (1, 45.4), (1.01, 45.5), (1, 45.6), (1, 46)]
ROCK = 0.001
BORDERS = {"features": [
    exact("01", [(0, 45), *BEND, (0, 46), (0, 45.5)], box(-0.3, 45.4, -0.2, 45.5), box(-0.1, 45.4, ROCK - 0.1, ROCK + 45.4)),
    exact("02", [*BEND[::-1], (2, 45), (2, 46)][::-1]),
    exact("03", box(1.4, 45.4, 1.6, 45.6)),
    exact("971", box(-62, 16, -61, 17)),
]}
BORDERS["features"][1]["geometry"]["coordinates"][0].append([*box(1.4, 45.4, 1.6, 45.6), (1.4, 45.4)])
COAST = {"features": [feature("0110", box(-0.5, 45, -0.1, 46))]}
ENDS = ((45, 0), (46, 0))


class BuildTest(unittest.TestCase):
    def setUp(self):
        self.text = build.build(BORDERS, DEPARTMENTS, COAST, ENDS)
        self.lines, self.kinds = read(self.text)

    def test_a_line_between_two_departments_is_stored_once_and_without_what_does_not_matter(self):
        self.assertEqual(1, self.text.count("border 01,02: 450000 10000 4000 0 1000 100 1000 -100 4000 0\n"))
        self.assertEqual(1, self.text.count("border 02,03:"))

    def test_the_lines_along_the_sea(self):
        def lines(kind):
            return {line for line, its_kind in self.kinds.items() if its_kind == kind}
        self.assertEqual({((450000, 0), (455000, 0), (460000, 0))}, lines("coast"))
        # A rock of 100 metres is left out.
        self.assertEqual({((454000, -3000), (454000, -2000), (455000, -2000), (455000, -3000), (454000, -3000))}, lines("island"))

    def test_departments_overseas_are_left_out(self):
        self.assertNotIn("971", self.text)

    def test_departments_have_their_names_and_a_mark_when_there_is_a_coastal_zone(self):
        self.assertIn("department 01* Côte\n", self.text)
        self.assertIn("department 02 Somewhere\n", self.text)

    def test_the_departments_are_where_they_were(self):
        for latitude, longitude, expected in ((45.45, 0.5, ["01"]), (45.45, -0.25, ["01"]), (45.45, 1.5, ["03"]), (45.45, 1.2, ["02"]),
                                              (45.5, 1.009, ["01"]), (45.45, -0.15, []), (45.45, 2.5, [])):
            self.assertEqual(expected, owners(self.lines, latitude * 10_000, longitude * 10_000), (latitude, longitude))

    def test_a_coastal_zone_without_a_department_stops_the_tool(self):
        for code in ("0910", "0111"):
            with self.assertRaises(SystemExit):
                build.build(BORDERS, DEPARTMENTS, {"features": [feature(code, box(-0.5, 45, -0.1, 46))]}, ENDS)

    def test_a_department_without_borders_stops_the_tool(self):
        with self.assertRaises(SystemExit):
            build.build({"features": BORDERS["features"][:2]}, DEPARTMENTS, COAST, ENDS)


class FinishedFileTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.text = build.ASSET.read_text(encoding="utf-8")
        cls.lines, cls.kinds = read(cls.text)

    def test_all_zones_of_the_bulletin_are_there(self):
        departments = [row.split()[1] for row in self.text.splitlines() if row.startswith("department ")]
        self.assertEqual(96, len(departments))
        self.assertEqual(25, sum(code.endswith("*") for code in departments))
        self.assertEqual({code.rstrip("*") for code in departments}, set(self.lines))

    def test_every_border_is_closed(self):
        for code, lines in self.lines.items():
            ends = Counter(end for line in lines for end in (line[0], line[-1]))
            self.assertEqual([], [end for end, count in ends.items() if count % 2], code)

    def test_no_point_belongs_to_two_departments(self):
        points = random.Random(1)
        found = [owners(self.lines, points.uniform(425_000, 500_000), points.uniform(-10_000, 65_000)) for _ in range(300)]
        self.assertLessEqual(max(map(len, found)), 1)
        self.assertGreater(len({code for codes in found for code in codes}), 60)


if __name__ == "__main__":
    unittest.main()
