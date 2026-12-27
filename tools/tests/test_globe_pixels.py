"""What a pixel means: tools/globe/pixels.py. The shader of the app relies on the same numbers."""
import unittest

import numpy as np

from globe import pixels


def smooth(latitude, longitude):
    """A pattern without any symmetry, so that every shift, turn or mirror changes it."""
    latitude, longitude = np.radians(latitude), np.radians(longitude)
    return 30 * np.sin(latitude) + np.cos(latitude) * (20 * np.cos(longitude) + 10 * np.sin(longitude))


def grid_of_ecmwf(pattern):
    """The points in the order of ECMWF: from 90 N to 90 S, and in each row from 180 W to the east."""
    return pattern(90 - 0.25 * np.arange(721)[:, None], 180 + 0.25 * np.arange(1440)[None, :])


class ValuesTest(unittest.TestCase):
    def test_temperature_is_linear_from_minus_80_to_55_degrees(self):
        self.assertEqual([0, 64, 151, 255], pixels.from_celsius(np.array([-80, -46.12, 0, 55])).tolist())

    def test_precipitation_is_logarithmic_from_0_to_50_millimetres(self):
        self.assertEqual([0, 45, 116, 156, 255], pixels.from_millimetres(np.array([0, 1, 5, 10, 50])).tolist())

    def test_values_outside_are_cut_off(self):
        self.assertEqual([0, 0, 255, 255], pixels.from_celsius(np.array([-300, -80.5, 55.5, 900])).tolist())
        self.assertEqual([0, 0, 255, 255], pixels.from_millimetres(np.array([-5, -0.01, 51, 2000])).tolist())

    def test_less_than_a_rain_gauge_can_measure_is_dry(self):
        self.assertEqual([0, 12], pixels.from_millimetres(np.array([0.19, 0.2])).tolist())

    def test_temperature_there_and_back(self):
        celsius = np.linspace(-80, 55, 10_001)
        self.assertLessEqual(np.abs(pixels.to_celsius(pixels.from_celsius(celsius)) - celsius).max(), 0.265)

    def test_precipitation_there_and_back(self):
        millimetres = np.linspace(0.2, 50, 10_001)
        error = np.abs(pixels.to_millimetres(pixels.from_millimetres(millimetres)) - millimetres)
        self.assertLessEqual((error / (millimetres + 1)).max(), 0.008)

    def test_a_missing_value_is_an_error(self):
        for convert in (pixels.from_celsius, pixels.from_millimetres):
            with self.assertRaises(ValueError):
                convert(np.array([1, np.nan]))


class PlacesTest(unittest.TestCase):
    def test_a_point_belongs_to_the_four_pixels_around_it(self):
        grid = np.zeros((721, 1440))
        grid[100, 200] = 4  # 65 N, 130 W
        rows, columns = np.nonzero(pixels.from_grid(grid))
        self.assertEqual([(99, 199), (99, 200), (100, 199), (100, 200)], list(zip(rows.tolist(), columns.tolist())))
        self.assertEqual(1, pixels.from_grid(grid).max())

    def test_the_first_column_of_points_also_belongs_to_the_last_pixels(self):
        grid = np.zeros((721, 1440))
        grid[:, 0] = 4  # 180 degrees
        self.assertEqual([0, 1439], np.nonzero(pixels.from_grid(grid)[300])[0].tolist())

    def test_every_place_has_its_own_value(self):
        # Half a pixel more or less would miss by up to 0.06 degrees.
        picture = pixels.from_grid(grid_of_ecmwf(smooth))
        for latitude in (89, 65.1, 48.86, 12.3, 0, -22.95, -54.8, -89):
            for longitude in (-180, -179.99, -123.4, -43.21, 0, 2.29, 90, 139.77, 179.99, 180):
                self.assertAlmostEqual(smooth(latitude, longitude), pixels.at(picture, latitude, longitude), delta=0.005)

    def test_the_middle_of_the_first_pixel(self):
        picture = np.zeros((720, 1440))
        picture[0, 0] = 1
        half = 0.125
        self.assertEqual(1, pixels.at(picture, 90 - half, -180 + half))
        self.assertEqual(1, pixels.at(picture, 90 - half, 180 + half))

    def test_the_poles_are_the_edges(self):
        picture = pixels.from_grid(grid_of_ecmwf(smooth))
        self.assertAlmostEqual(30, pixels.at(picture, 90, 77), delta=0.05)
        self.assertAlmostEqual(-30, pixels.at(picture, -90, 77), delta=0.05)

    def test_another_grid_is_an_error(self):
        with self.assertRaises(ValueError):
            pixels.from_grid(np.zeros((720, 1440)))


if __name__ == "__main__":
    unittest.main()
