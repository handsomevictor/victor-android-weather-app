"""What a pixel of the value pictures means. The shader of the app depends on this text, so change it only together with the app.

Where a pixel lies

    A picture has 1440 x 720 pixels. Its edges are the lines 180 W, 180 E, 90 N and 90 S, so a degree has 4 pixels:

        x = (longitude + 180) * 4        y = (90 - latitude) * 4

    x and y are distances from the left and the upper edge. The middle of the first pixel is x = 0.5, y = 0.5, which is the place
    179.875 W, 89.875 N. The middle of the last one is 179.875 E, 89.875 S. The left and the right edge are the same line on the globe.

    ECMWF gives values for points: 1440 columns from 180 W to 179.75 E and 721 rows from 90 N to 90 S, both poles included. These
    points are the corners of the pixels, not their middles. So a pixel is the mean of its four corners, and the right corners of the
    last column are the first column of the grid.

    A picture with more detail has 3600 x 1800 pixels, 10 for a degree. Only the phone makes them. Everything else is the same.

What a pixel says

    A pixel is a whole number from 0 to 255. With p = pixel / 255:

        temperature      degrees Celsius = -80 + 135 * p        a step is 0.53 degrees
        precipitation    millimetres in 3 hours = 51 ** p - 1   a step is 1.6 % of (amount + 1 mm)

    What lies outside is cut off: 0 is -80 degrees or colder, 255 is 55 degrees or warmer, or 50 mm or more. Less than 0.2 mm in
    3 hours counts as dry and is 0.
"""
import numpy as np

WIDTH, HEIGHT = 1440, 720
PIXELS_PER_DEGREE = 4
COLDEST, WARMEST = -80, 55
WETTEST = 50
# About the least that a rain gauge measures. ECMWF rounds the precipitation since the start of the run to steps of up to 0.24 mm. So the
# difference of two such amounts can be 0.12 mm where nothing falls. That would be a veil of dots over dry countries.
DRY_BELOW = 0.2


def from_grid(grid):
    """721 x 1440 points become 720 x 1440 pixels, or 1801 x 3600 points 1800 x 3600 pixels."""
    if grid.shape not in ((HEIGHT + 1, WIDTH), (1801, 3600)):
        raise ValueError("the grid has %s points" % " x ".join(map(str, grid.shape)))
    rows = (grid[:-1] + grid[1:]) / 2
    return (rows + np.roll(rows, -1, axis=1)) / 2


def from_celsius(celsius):
    return _whole((celsius - COLDEST) / (WARMEST - COLDEST))


def to_celsius(pixels):
    return COLDEST + (WARMEST - COLDEST) * np.asarray(pixels, float) / 255


def from_millimetres(millimetres):
    return _whole(np.log1p(np.where(millimetres < DRY_BELOW, 0, millimetres)) / np.log1p(WETTEST))


def to_millimetres(pixels):
    return np.expm1(np.log1p(WETTEST) * np.asarray(pixels, float) / 255)


def _whole(share):
    if not np.isfinite(share).all():
        raise ValueError("a value is missing")
    return np.rint(255 * np.clip(share, 0, 1)).astype(np.uint8)


def at(picture, latitude, longitude):
    """The number at a place, between the four nearest pixels. The shader reads the picture in the same way."""
    x = (longitude + 180) * PIXELS_PER_DEGREE - 0.5
    y = min(max((90 - latitude) * PIXELS_PER_DEGREE - 0.5, 0), HEIGHT - 1)
    left, upper = int(np.floor(x)), int(y)
    right, lower = left + 1, min(upper + 1, HEIGHT - 1)
    picture = picture.astype(float)
    above, below = (picture[row, left % WIDTH] * (1 - x + left) + picture[row, right % WIDTH] * (x - left) for row in (upper, lower))
    return above * (1 - y + upper) + below * (y - upper)
