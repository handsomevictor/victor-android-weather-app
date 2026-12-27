"""The comparison with Open-Meteo: tools/globe/compare.py. It must see a wrong picture, so it is tested with three of them."""
import contextlib
import io
import json
import tempfile
import unittest
from datetime import datetime, timezone
from pathlib import Path

import numpy as np
from PIL import Image

from globe import compare, pixels

TEMPORARY = Path(__file__).resolve().parents[2] / ".toolchain" / "tmp"
LONGITUDE = np.broadcast_to(-179.875 + 0.25 * np.arange(1440), (720, 1440))
LATITUDE = np.broadcast_to(89.875 - 0.25 * np.arange(720)[:, None], (720, 1440))
RIGHT = LATITUDE / 3 + LONGITUDE / 9


class CompareTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory(prefix="globe-test-", dir=TEMPORARY if TEMPORARY.is_dir() else None)
        self.addCleanup(folder.cleanup)
        self.folder = Path(folder.name)
        frames = [{"valid": "2026-12-22T%02d:00:00Z" % hour, "file": "%d.png" % hour} for hour in (6, 9, 12)]
        (self.folder / "manifest.json").write_text(json.dumps({"layers": {"t2m": {"frames": frames}}}), encoding="utf-8")

    def compare(self, celsius, places=compare.PLACES):
        """Only the picture of 09:00 exists, because it is 10:29."""
        Image.fromarray(pixels.from_celsius(celsius)).save(self.folder / "9.png")
        self.hours = []

        def ask(latitude, longitude, hour):
            self.hours.append(hour)
            return latitude / 3 + longitude / 9

        with contextlib.redirect_stdout(io.StringIO()) as printed:
            result = compare.compare(self.folder, places, datetime(2026, 12, 22, 10, 29, tzinfo=timezone.utc), ask)
        self.printed = printed.getvalue()
        return result

    def test_the_right_picture_passes(self):
        self.assertTrue(self.compare(RIGHT))
        self.assertIn("PASS: the largest difference is 0.", self.printed)
        self.assertEqual(["2026-12-22T09:00"] * 3, self.hours)

    def test_wrong_pictures_fail(self):
        for what, picture in (("turned", np.roll(RIGHT, 720, axis=1)), ("upside down", RIGHT[::-1]), ("too warm", RIGHT + 3.5)):
            with self.subTest(what):
                self.assertFalse(self.compare(picture))
                self.assertIn("FAIL", self.printed)

    def test_places_that_prove_nothing_fail(self):
        self.assertFalse(self.compare(RIGHT, {"on the equator": (0, 20)}))
        self.assertIn("cannot tell", self.printed)


if __name__ == "__main__":
    unittest.main()
