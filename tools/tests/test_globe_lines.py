"""The two line pictures of the globe: tools/globe/lines.py and the files that it has made for the app."""
import unittest
from pathlib import Path

import numpy as np
from PIL import Image

from globe import lines

ASSETS = Path(__file__).resolve().parents[2] / "app/src/main/assets/globe"


def pixel(latitude, longitude):
    return int((90 - latitude) * lines.PIXELS_PER_DEGREE), int((longitude + 180) * lines.PIXELS_PER_DEGREE) % lines.WIDTH


def line(*points):
    """Points as (latitude, longitude), like everywhere except in Natural Earth."""
    return np.array([(longitude, latitude) for latitude, longitude in points], float)


def drawn(picture, latitude, longitude):
    """Is a border drawn between the four pixels around a place? The same rule as in the shader: two or more ways are crossed."""
    row = int(np.floor((90 - latitude) * lines.PIXELS_PER_DEGREE - 0.5))
    column = int(np.floor((longitude + 180) * lines.PIXELS_PER_DEGREE - 0.5))
    right = picture[row, column] & 1, picture[row + 1, column] & 1
    below = picture[row, column] >> 1 & 1, picture[row, (column + 1) % lines.WIDTH] >> 1 & 1
    return sum(right + below) >= 2


class DistanceTest(unittest.TestCase):
    def test_it_is_measured_on_the_ground_at_every_latitude(self):
        for latitude in (0, 45, 70, 83):
            distance = lines.distance_to([line((latitude - 2, 10), (latitude + 2, 10))])
            row, column = pixel(latitude, 10)
            aside = np.arange(lines.WIDTH)[distance[row] <= lines.REACH]
            width = len(aside) / lines.PIXELS_PER_DEGREE * np.cos(np.radians(lines.latitudes()[row]))
            self.assertAlmostEqual(2 * lines.REACH, width, delta=0.13, msg="at latitude %d" % latitude)
            self.assertAlmostEqual(np.cos(np.radians(lines.latitudes()[row])) * 0.0625, distance[row, column], places=6)

    def test_a_line_at_180_degrees_is_near_on_both_sides(self):
        distance = lines.distance_to([line((10, 179.9), (12, 179.9))])
        row = pixel(11, 0)[0]
        self.assertAlmostEqual(0.0375 * np.cos(np.radians(lines.latitudes()[row])), distance[row, -1], places=6)
        self.assertAlmostEqual(0.1625 * np.cos(np.radians(lines.latitudes()[row])), distance[row, 0], places=6)

    def test_all_longitudes_are_near_a_line_at_the_pole(self):
        distance = lines.distance_to([line((89.9, 0), (89.9, 90))])
        self.assertTrue((distance[0] < 0.2).all())
        self.assertTrue(np.isinf(distance[8]).all())


class NarrowWaterTest(unittest.TestCase):
    """A small world: a block of land with a wide bay, a narrow fjord and a lake behind a narrow entrance, and an island beside it."""

    @classmethod
    def setUpClass(cls):
        land = line((0, 0), (0, 4), (0, 5), (3, 5), (3, 5.05), (0, 5.05), (0, 6), (3, 6), (3, 6.4), (0, 6.4),
                    (0, 8), (2, 8), (2, 7.8), (3, 7.8), (3, 8.3), (2, 8.3), (2, 8.05), (0, 8.05), (0, 10), (10, 10), (10, 0), (0, 0))
        island = line((0, 10.06), (10, 10.06), (10, 14), (0, 14), (0, 10.06))
        cls.lines = [land, island]
        cls.picture = lines.coast_picture(cls.lines, cls.lines)

    def water(self, latitude, longitude):
        return self.picture[pixel(latitude, longitude)] < 128

    def test_a_wide_bay_stays_as_it_is(self):
        self.assertTrue(all(self.water(latitude, 6.2) for latitude in np.arange(-1, 2.8, 0.1)))
        self.assertFalse(self.water(3.2, 6.2))

    def test_a_narrow_fjord_and_the_lake_behind_it_become_land(self):
        for latitude in np.arange(0.2, 3, 0.05):
            for longitude in (4.99, 5.03, 5.1, 7.9, 8.03, 8.1):
                self.assertFalse(self.water(latitude, longitude), "%f %f" % (latitude, longitude))

    def test_a_narrow_strait_between_two_islands_becomes_as_wide_as_it_has_to_be(self):
        between = self.picture[pixel(9.5, 0)[0]:pixel(0.5, 0)[0], pixel(0, 9.5)[1]:pixel(0, 10.5)[1]]
        widths = (127.5 - between).clip(0).max(axis=1) / 127.5 * lines.REACH
        self.assertGreater(widths.min(), 0.04)
        self.assertTrue(connected(self.picture < 128, (-1, 10.03), (11, 10.03), (-2, 12, 9, 11)))

    def test_elsewhere_the_coast_stays_where_it_is(self):
        exact = np.where(lines.inside(self.lines), 1, -1) * lines.distance_to(self.lines).clip(max=lines.REACH)
        for latitude, longitude in ((1, 0.2), (5, -0.2), (9.8, 5), (10.3, 2), (5, 14.2), (-0.2, 12)):
            place = pixel(latitude, longitude)
            self.assertAlmostEqual(exact[place], (self.picture[place] / 127.5 - 1) * lines.REACH, delta=0.006, msg="%s" % ((latitude, longitude),))


class CrossedTest(unittest.TestCase):
    def test_a_line_has_different_sides_all_along(self):
        slanted = line((10.03, 20.03), (13.41, 24.87))
        picture = lines.border_picture([slanted])
        for share in np.linspace(0, 1, 200):
            longitude, latitude = slanted[0] + share * (slanted[1] - slanted[0])
            self.assertTrue(drawn(picture, latitude, longitude), "%f %f" % (latitude, longitude))
        self.assertEqual(0, (picture[pixel(12, 0)[0], :pixel(0, 20)[1]] & 3).sum())

    def test_a_line_that_comes_back_does_not_count(self):
        right, below = lines.crossed([line((10.2, 20.2), (10.3, 20.2), (10.2, 20.21))])
        self.assertFalse(right.any() or below.any())

    def test_two_lines_that_are_too_close_are_drawn_as_one(self):
        right, _ = lines.crossed([line((9.9, 20.20), (10.9, 20.20)), line((9.9, 20.22), (10.9, 20.22))])
        self.assertEqual(8, right.sum())

    def test_a_line_over_180_degrees(self):
        picture = lines.border_picture([line((10.03, 179.7), (10.05, 180.3))])
        for longitude in (179.8, 179.97, -179.98, -179.8):
            self.assertTrue(drawn(picture, 10.04, longitude), str(longitude))


class DashesTest(unittest.TestCase):
    def test_they_have_the_same_length_on_the_ground_everywhere(self):
        for latitude in (0, 60):
            parts = lines.dashes(line((latitude, 0), (latitude, 3), (latitude, 20)))
            lengths = [abs(part[-1, 0] - part[0, 0]) * np.cos(np.radians(latitude)) for part in parts]
            self.assertEqual(int(np.ceil(20 * np.cos(np.radians(latitude)) / (lines.DASH + lines.GAP))), len(parts))
            np.testing.assert_allclose(lengths[:-1], lines.DASH)

    def test_a_corner_stays_in_its_dash(self):
        first = lines.dashes(line((0, 0), (0, 0.4), (1, 0.4)))[0]
        np.testing.assert_allclose(first, [(0, 0), (0.4, 0), (0.4, 0.2)])


class AssetsTest(unittest.TestCase):
    """The files in the app. Made with an older script, they would not fit to the shader."""

    @classmethod
    def setUpClass(cls):
        cls.coast, cls.borders = (np.asarray(Image.open(ASSETS / name)) for name in ("coast.png", "borders.png"))

    def test_size(self):
        for picture in (self.coast, self.borders):
            self.assertEqual(((lines.HEIGHT, lines.WIDTH), np.uint8), (picture.shape, picture.dtype))
        self.assertLess(sum((ASSETS / name).stat().st_size for name in ("coast.png", "borders.png")), 400_000)

    def test_land_and_sea(self):
        # Paris, Sahara, Amazon, Australia, Greenland, South Pole
        for place in ((48.86, 2.35), (23, 5), (-5, -62), (-25, 134), (72, -40), (-89.9, 0)):
            self.assertGreater(self.coast[pixel(*place)], 200, str(place))
        # Atlantic, Pacific, Mediterranean, Black Sea, Caspian Sea, North Pole
        for place in ((30, -40), (0, -160), (34, 18), (43.2, 34), (42, 50.5), (89.9, 0)):
            self.assertLess(self.coast[pixel(*place)], 55, str(place))

    def test_no_line_at_180_degrees_and_at_the_poles(self):
        step = np.abs(np.diff(self.coast.astype(int), axis=1, append=self.coast[:, :1]))
        # A degree of longitude is short near the poles, so the steps there are small. Nowhere is there a step like that from land to sea.
        self.assertLessEqual(step[:, -1].max(), 40)
        self.assertEqual((0, 255), (self.coast[0].max(), self.coast[-1].min()))
        self.assertEqual(252, self.borders[0].min())
        self.assertEqual(252, self.borders[-1].min())

    def test_the_bosporus_and_panama_are_still_there(self):
        # From the Black Sea to the Mediterranean on the water, and from North to South America on the land.
        self.assertTrue(connected(self.coast < 128, (43.2, 34), (34, 18), (30, 45, 15, 42)))
        self.assertTrue(connected(self.coast > 127, (15, -90), (5, -70), (0, 20, -95, -65)))

    def test_no_water_is_too_narrow_for_the_picture(self):
        # The shader draws such water as a row of dots. So each piece of it must be large, and wide enough near every pixel.
        water = self.coast < 128
        self.assertFalse(lines.lakes(water).any())
        depth = (127.5 - self.coast) / 127.5 * lines.REACH
        deepest = depth.copy()
        aside = np.ceil(1 / np.cos(np.radians(lines.latitudes()))).astype(int)
        for row in range(1, lines.HEIGHT - 1):
            near = depth[row - 1:row + 2].max(axis=0)
            deepest[row] = np.max([np.roll(near, step) for step in range(-aside[row], aside[row] + 1)], axis=0)
        row, column = np.nonzero(water & (deepest < 0.04))
        self.assertEqual([], [(round(90 - y / 8, 1), round(x / 8 - 180, 1)) for y, x in zip(row, column)][:20])

    def test_the_strait_of_magellan_can_be_passed(self):
        self.assertTrue(connected(self.coast < 128, (-52.5, -68), (-53, -75), (-54.2, -51, -76, -67)))

    def test_borders(self):
        # France and Spain, the 49th parallel, Germany and Poland. And in the middle of France there is none.
        for south, north, west, east in ((42, 43.5, 0, 2), (48.5, 49.5, -110, -108), (51, 52, 14, 15.5)):
            rows = slice(pixel(north, 0)[0], pixel(south, 0)[0])
            columns = slice(pixel(0, west)[1], pixel(0, east)[1])
            self.assertTrue((self.borders[rows, columns] & 3).any(), "%s %s" % (south, west))
        self.assertEqual(252, self.borders[pixel(47, 2)])

    def test_a_border_without_agreement_is_dashed(self):
        # Between Morocco and Algeria, from 30 to 32 degrees north. An agreed border, like the one of Libya and Egypt, has no gaps.
        def share_of_rows(south, north, west, east):
            rows, columns = slice(pixel(north, 0)[0], pixel(south, 0)[0]), slice(pixel(0, west)[1], pixel(0, east)[1])
            return (self.borders[rows, columns] & 1).any(axis=1).mean()
        self.assertEqual(1, share_of_rows(23, 28, 24, 26))
        self.assertTrue(0.3 < share_of_rows(30, 32, -5, -0.5) < 0.8, share_of_rows(30, 32, -5, -0.5))


def connected(mask, start, end, window):
    """Can one walk from one place to the other without leaving the mask or the window (south, north, west, east)?"""
    south, north, west, east = window
    top, left = pixel(north, west)
    bottom, right = pixel(south, east)
    allowed = mask[top:bottom, left:right]
    reached = np.zeros_like(allowed)
    reached[pixel(*start)[0] - top, pixel(*start)[1] - left] = True
    goal = pixel(*end)[0] - top, pixel(*end)[1] - left
    while True:
        wider = reached.copy()
        wider[1:] |= reached[:-1]
        wider[:-1] |= reached[1:]
        wider[:, 1:] |= reached[:, :-1]
        wider[:, :-1] |= reached[:, 1:]
        wider &= allowed
        if wider[goal] or (wider == reached).all():
            return bool(wider[goal])
        reached = wider


if __name__ == "__main__":
    unittest.main()
