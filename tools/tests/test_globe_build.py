"""From a GRIB file to the folder that the app reads: tools/globe/build.py. The network is replaced, everything else is real."""
import contextlib
import io
import json
import tempfile
import unittest
from datetime import datetime, timedelta
from pathlib import Path
from unittest import mock

import eccodes
import numpy as np
from PIL import Image

from globe import build, pixels

RUN = datetime(2026, 12, 22, 12)
TEMPORARY = Path(__file__).resolve().parents[2] / ".toolchain" / "tmp"
# The place of every point, in the order of ECMWF.
LONGITUDE = np.broadcast_to(-180 + 0.25 * np.arange(1440), (721, 1440))
LATITUDE = np.broadcast_to(90 - 0.25 * np.arange(721)[:, None], (721, 1440))


def fallen_until(step):
    """Millimetres since the start of the run: 1 mm in the first three hours, 2 mm in the next, 16 mm in the last."""
    return sum(range(1, step // 3 + 1))


def message(name, step, values, run=RUN, **changes):
    """One field as ECMWF sends it, made here because a GRIB file in the repository would be a binary that nobody can read."""
    handle = eccodes.codes_grib_new_from_samples("regular_ll_sfc_grib2")
    since_start = name == "tp"
    keys = {
        "centre": "ecmf", "tablesVersion": 32, "dataDate": int(run.strftime("%Y%m%d")), "dataTime": run.hour * 100,
        "stepType": "accum" if since_start else "instant", "shortName": name, "stepRange": "0-%d" % step if since_start and step else step,
        "Ni": 1440, "Nj": 721, "iDirectionIncrementInDegrees": 0.25, "jDirectionIncrementInDegrees": 0.25,
        "latitudeOfFirstGridPointInDegrees": 90, "longitudeOfFirstGridPointInDegrees": 180,
        "latitudeOfLastGridPointInDegrees": -90, "longitudeOfLastGridPointInDegrees": 179.75,
        "packingType": "grid_ccsds", "bitsPerValue": 12, **changes,
    }
    for key, value in keys.items():
        eccodes.codes_set(handle, key, value)
    eccodes.codes_set_values(handle, np.broadcast_to(np.asarray(values, float), (721, 1440)).ravel())
    data = eccodes.codes_get_message(handle)
    eccodes.codes_release(handle)
    return data


def one_run(run=RUN, **other):
    """All 34 fields of a run. The temperature in degrees is the number of the step. "tp_15=..." replaces one of them."""
    fields = {"%s_%d" % (name, step): message(name, step, value, run)
              for step in build.STEPS for name, value in (("2t", 273.15 + step), ("tp", fallen_until(step) / 1000))}
    fields.update(other)
    return b"".join(fields.values())


class BuildTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.good = one_run()

    def setUp(self):
        folder = tempfile.TemporaryDirectory(prefix="globe-test-", dir=TEMPORARY if TEMPORARY.is_dir() else None)
        self.addCleanup(folder.cleanup)
        self.parent = Path(folder.name)
        self.out = self.parent / "globe"

    def build(self, *answers, runs=1, age=24):
        """Build with these answers of the sources, one after the other. An answer is the file or an error. Returns the messages."""
        waiting = list(answers)
        self.asked = []

        def download(source, run, file):
            self.asked.append((source, run))
            answer = waiting.pop(0) if len(waiting) > 1 else waiting[0]
            if isinstance(answer, Exception):
                raise answer
            file.write_bytes(answer)
            return run or RUN

        with mock.patch.object(build, "download", download), contextlib.redirect_stderr(io.StringIO()) as messages, \
                mock.patch.object(build, "now", return_value=RUN + timedelta(hours=age)), contextlib.redirect_stdout(io.StringIO()):
            build.build(self.out, runs)
        return messages.getvalue()

    def picture(self, name):
        with Image.open(self.out / name) as image:
            self.assertEqual(("PNG", "L", (1440, 720)), (image.format, image.mode, image.size))
            return np.asarray(image)

    def test_the_manifest_names_every_picture(self):
        self.build(self.good)
        manifest = json.loads((self.out / "manifest.json").read_text(encoding="utf-8"))
        self.assertEqual((1, "ecmwf-ifs-0.25", "2026-12-22T12:00:00Z"), (manifest["schema"], manifest["model"], manifest["run"]))
        self.assertEqual("2026-12-23T12:00:00Z", manifest["generated_at"])
        temperature, precipitation = manifest["layers"]["t2m"], manifest["layers"]["precip"]
        self.assertEqual(("C", -80, 55, "linear"), tuple(temperature[key] for key in ("unit", "min", "max", "scale")))
        self.assertEqual(("mm/3h", 0, 50, "log"), tuple(precipitation[key] for key in ("unit", "min", "max", "scale")))
        self.assertEqual((17, 16), (len(temperature["frames"]), len(precipitation["frames"])))
        named = {frame["file"] for layer in (temperature, precipitation) for frame in layer["frames"]}
        self.assertEqual(named | {"manifest.json"}, {file.name for file in self.out.iterdir()})

    def test_every_picture_shows_its_own_hour(self):
        self.build(self.good)
        layers = json.loads((self.out / "manifest.json").read_text(encoding="utf-8"))["layers"]
        for number, frame in enumerate(layers["t2m"]["frames"]):  # the last one is 48 hours after the start
            self.assertEqual(RUN + timedelta(hours=3 * number), datetime.strptime(frame["valid"], "%Y-%m-%dT%H:%M:%SZ"))
            self.assertEqual({int(pixels.from_celsius(3 * number))}, set(np.unique(self.picture(frame["file"]))))
        for number, frame in enumerate(layers["precip"]["frames"]):  # "valid" is the start of the three hours, the last one is hour 45
            self.assertEqual(RUN + timedelta(hours=3 * number), datetime.strptime(frame["valid"], "%Y-%m-%dT%H:%M:%SZ"))
            self.assertEqual({int(pixels.from_millimetres(number + 1))}, set(np.unique(self.picture(frame["file"]))))

    def test_north_is_up_and_the_first_column_is_180_west(self):
        self.build(one_run(**{"2t_12": message("2t", 12, 273.15 + LATITUDE / 3 + LONGITUDE / 9)}))
        picture = self.picture("t2m_2026122212_012.png")
        for latitude, longitude in ((80, -170), (80, 170), (-80, -170), (-80, 170), (48.86, 2.29)):
            celsius = float(pixels.to_celsius(pixels.at(picture, latitude, longitude)))
            self.assertAlmostEqual(latitude / 3 + longitude / 9, celsius, delta=0.4)

    def test_rounding_below_zero_is_dry(self):
        # 0.05 mm less than three hours before in the west, 7 mm more in the east.
        rain = np.where(LONGITUDE < 0, fallen_until(12) - 0.05, fallen_until(12) + 7) / 1000
        self.build(one_run(tp_15=message("tp", 15, rain), tp_18=message("tp", 18, rain + 0.001)))
        picture = self.picture("precip_2026122212_012.png")
        self.assertEqual(0, picture[:, 1:719].max())
        self.assertAlmostEqual(7, float(pixels.to_millimetres(picture[360, 1000])), delta=0.1)

    def test_precipitation_that_shrinks_is_an_error(self):
        with self.assertRaisesRegex(build.Problem, "shrinks by 7.0 mm after 12 hours"):
            self.build(one_run(tp_15=message("tp", 15, (fallen_until(12) - 7) / 1000)))
        self.assertEqual([], list(self.parent.iterdir()))

    def test_a_broken_download_changes_nothing(self):
        self.build(self.good)
        before = {file.name: file.read_bytes() for file in self.out.iterdir()}
        half = self.good[:len(self.good) // 2]
        damaged = self.good[:2000] + bytes(500) + self.good[2500:]
        errors = (ConnectionError("no network"), AssertionError("File size mismatch"))
        for answer in (half, damaged, b"", b"<html>Service Unavailable</html>", *errors):
            with self.subTest(answer=str(answer)[:30]), self.assertRaisesRegex(build.Problem, "No source has a complete run"):
                self.build(answer)
            self.assertEqual(["ecmwf", "google", "aws"], [source for source, _ in self.asked])
            self.assertEqual([self.out], list(self.parent.iterdir()))
            self.assertEqual(before, {file.name: file.read_bytes() for file in self.out.iterdir()})

    def test_the_next_source_is_asked_after_an_error(self):
        messages = self.build(ConnectionError("no network"), self.good[:5000], self.good)
        self.assertIn("ecmwf: ConnectionError: no network", messages)
        self.assertEqual(34, len(list(self.out.iterdir())))

    def test_a_source_that_stands_still_is_not_used(self):
        with self.assertRaisesRegex(build.Problem, "No source has a complete run"):
            self.build(self.good, age=25)
        self.assertEqual(["ecmwf", "google", "aws"], [source for source, _ in self.asked])

    def test_a_field_that_does_not_fit_is_an_error(self):
        wrong = {
            "tp after 48 hours": {"tp_48": b""},
            "dataDate": {"2t_24": message("2t", 24, 280, RUN - timedelta(days=1))},
            "units": {"2t_24": message("2d", 24, 280)},
            "longitudeOfFirstGridPointInDegrees": {
                "2t_24": message("2t", 24, 280, longitudeOfFirstGridPointInDegrees=0, longitudeOfLastGridPointInDegrees=359.75)},
            "scanningMode": {"2t_24": message("2t", 24, 280, latitudeOfFirstGridPointInDegrees=-90, latitudeOfLastGridPointInDegrees=90,
                                              jScansPositively=1)},
        }
        for what, fields in wrong.items():
            with self.subTest(what):
                file = self.parent / "fields.grib2"
                file.write_bytes(one_run(**fields))
                with self.assertRaisesRegex(build.Problem, what):
                    build.read_fields(file, RUN)

    def test_the_run_before_stays_available(self):
        before = RUN - timedelta(hours=6)
        self.build(self.good, one_run(before), runs=2)
        self.assertEqual([("ecmwf", None), ("ecmwf", before)], self.asked)
        names = {file.name for file in self.out.iterdir()}
        self.assertEqual(1 + 2 * 33, len(names))
        self.assertIn("precip_2026122206_045.png", names)
        self.assertNotIn("2026122206", (self.out / "manifest.json").read_text(encoding="utf-8"))

    def test_the_newest_run_does_not_need_the_one_before(self):
        self.assertIn("Without the run of 2026-12-22T06:00:00Z", self.build(self.good, ConnectionError("gone"), runs=2))
        self.assertEqual(34, len(list(self.out.iterdir())))

    def test_a_folder_with_other_files_is_never_replaced(self):
        self.out.mkdir()
        (self.out / "holiday.png").write_bytes(b"")
        with self.assertRaisesRegex(build.Problem, "holiday.png"):
            self.build(self.good)
        self.assertEqual(["holiday.png"], [file.name for file in self.out.iterdir()])

    def test_everybody_may_read_the_files(self):  # GitHub Pages refuses them otherwise
        self.build(self.good)
        self.assertEqual(0o755, self.out.stat().st_mode & 0o755)
        self.assertEqual({0o644}, {file.stat().st_mode & 0o644 for file in self.out.iterdir()})

    def test_the_attribution_has_the_required_words(self):
        text = build.manifest(RUN, {"t2m": [], "precip": []})["attribution"]
        for words in ("© 2026 European Centre for Medium-Range Weather Forecasts (ECMWF)",
                      "is based on data and products of the European Centre for Medium-Range Weather Forecasts (ECMWF)",
                      "www.ecmwf.int", "https://creativecommons.org/licenses/by/4.0/",
                      "does not accept any liability whatsoever for any error or omission", "has been modified"):
            self.assertIn(words, text)


if __name__ == "__main__":
    unittest.main()
