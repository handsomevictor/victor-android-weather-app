#!/usr/bin/env python3
"""Makes the pictures of the globe from the newest forecast of ECMWF.

    python tools/globe/build.py --out ./out

The folder then holds manifest.json, 17 pictures of the temperature (from the start of the run to 48 hours later, every 3 hours) and 16
of the precipitation (one for each of the 3 hours between them). pixels.py says what a pixel means.

- The folder is exchanged at the very end. After any error it is as it was before, and the exit code is not 0.
- The time of the run is part of every file name. So one name always means the same picture, and an app that still uses the manifest
  of the run before never gets a picture of the new one.
- "valid" of a precipitation picture is the start of its 3 hours, like the rain everywhere else in the app.
"""
import argparse
import json
import re
import shutil
import sys
import tempfile
from datetime import datetime, timedelta, timezone
from pathlib import Path

import eccodes
import numpy as np
import requests
from ecmwf.opendata import Client
from PIL import Image

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))  # for "from globe", also when this file is started as a script
from globe import pixels  # noqa: E402

STEPS = range(0, 49, 3)
BETWEEN_RUNS = timedelta(hours=6)
# When everything is on time, the newest run is never older than 14 hours: 18 UTC, until 00 UTC follows at 07:34.
TOO_OLD = timedelta(hours=24)
# The same files in three places. The next one is only asked when something is wrong with the one before.
SOURCES = ("ecmwf", "google", "aws")
UNITS = {"2t": "K", "tp": "m"}
# pixels.from_grid() relies on this order of the points: from north to south, and in each row from 180 W to the east.
GRID = {
    "gridType": "regular_ll", "Ni": pixels.WIDTH, "Nj": pixels.HEIGHT + 1, "scanningMode": 0, "numberOfMissing": 0,
    "latitudeOfFirstGridPointInDegrees": 90, "longitudeOfFirstGridPointInDegrees": 180,
    "latitudeOfLastGridPointInDegrees": -90, "longitudeOfLastGridPointInDegrees": 179.75,
}
OUR_FILES = re.compile(r"manifest\.json|(t2m|precip)_\d{10}_\d{3}\.png|\.DS_Store")
# The wording that https://apps.ecmwf.int/datasets/licences/general/ asks for, read on 2026-12-23.
ATTRIBUTION = (
    "Copyright © %d European Centre for Medium-Range Weather Forecasts (ECMWF). "
    "This output is based on data and products of the European Centre for Medium-Range Weather Forecasts (ECMWF). "
    "Source: www.ecmwf.int. "
    "This data is published under a Creative Commons Attribution 4.0 International (CC BY 4.0). "
    "https://creativecommons.org/licenses/by/4.0/ "
    "ECMWF does not accept any liability whatsoever for any error or omission in the data, their availability, "
    "or for any loss or damage arising from their use. "
    "The data has been modified: averaged to pixels, rounded to 256 steps, and precipitation turned into amounts per 3 hours."
)


class Problem(Exception):
    """Something is wrong with the data or the folder. The text is for the person who started the script."""


class WithTimeout(requests.adapters.HTTPAdapter):
    """The package waits for an answer without any limit. A server that hangs would stop everything."""

    def send(self, request, timeout=None, **more):
        return super().send(request, timeout=timeout or 60, **more)


def download(source, run, file):
    """Save the fields of one run, or of the newest run when there is none given. Returns the time of the run in UTC."""
    client = Client(source=source, maximum_retries=3, retry_after=10)
    client.session.mount("https://", WithTimeout())
    request = {"type": "fc", "stream": "oper", "step": list(STEPS), "param": list(UNITS)}
    run = run or client.latest(**request)
    client.retrieve(date=run, target=str(file), **request)
    return run


def read_fields(file, run):
    """All fields as {(name, step): grid}. Every header is checked, because a wrong grid would still give a picture that looks fine."""
    fields = {}
    with open(file, "rb") as stream:
        while (message := eccodes.codes_grib_new_from_file(stream)) is not None:
            try:
                name, step = eccodes.codes_get(message, "shortName"), eccodes.codes_get_long(message, "endStep")
                expected = {**GRID, "units": UNITS.get(name), "dataDate": int(run.strftime("%Y%m%d")), "dataTime": run.hour * 100}
                for key, value in expected.items():
                    found = eccodes.codes_get(message, key)
                    if found != value:
                        raise Problem("%s after %d hours: %s is %s, expected was %s" % (name, step, key, found, value))
                grid = eccodes.codes_get_values(message).reshape(GRID["Nj"], GRID["Ni"])
                fields[name, step] = grid.astype(np.float32)
            finally:
                eccodes.codes_release(message)
    missing = ["%s after %d hours" % (name, step) for name in UNITS for step in STEPS if (name, step) not in fields]
    if missing:
        raise Problem("%d fields are missing, first %s" % (len(missing), missing[0]))
    return fields


def complete_run(folder, run=None):
    """The time and the fields of a run, from the first source that has all of it without an error."""
    for source in SOURCES:
        file = folder / (source + ".grib2")
        try:
            found = download(source, run, file)
            if run is None and now() - found > TOO_OLD:
                raise Problem("its newest run is the one of %s" % in_utc(found))
            return found, read_fields(file, found)
        except Exception as error:  # whatever it is, the next source may be fine
            print("%s: %s: %s" % (source, type(error).__name__, error), file=sys.stderr)
        finally:
            file.unlink(missing_ok=True)
    raise Problem("No source has a complete run.")


def now():
    return datetime.now(timezone.utc).replace(tzinfo=None)  # without a time zone, like the times of ECMWF's package


def in_utc(time):
    return time.strftime("%Y-%m-%dT%H:%M:%SZ")


def draw(fields, run, folder):
    """Write the pictures of one run. Returns the frames for the manifest."""
    frames = {"t2m": [], "precip": []}

    def save(layer, step, picture):
        name = "%s_%s_%03d.png" % (layer, run.strftime("%Y%m%d%H"), step)
        Image.fromarray(picture).save(folder / name, optimize=True)
        frames[layer].append({"valid": in_utc(run + timedelta(hours=step)), "file": name})

    for step in STEPS:
        save("t2m", step, pixels.from_celsius(pixels.from_grid(fields["2t", step] - 273.15)))
    for step, end in zip(STEPS, STEPS[1:]):
        fallen = (fields["tp", end] - fields["tp", step]) * 1000
        # Rounding makes some differences a little smaller than 0. More than that means that the two fields do not belong together.
        if fallen.min() < -1:
            raise Problem("The precipitation shrinks by %.1f mm after %d hours." % (-fallen.min(), step))
        save("precip", step, pixels.from_millimetres(pixels.from_grid(fallen)))
    return frames


def manifest(run, frames):
    scales = {
        "t2m": {"unit": "C", "min": pixels.COLDEST, "max": pixels.WARMEST, "scale": "linear"},
        "precip": {"unit": "mm/3h", "min": 0, "max": pixels.WETTEST, "scale": "log"},
    }
    return {
        "schema": 1,
        "model": "ecmwf-ifs-0.25",
        "run": in_utc(run),
        "generated_at": in_utc(now()),
        "layers": {layer: {**scale, "frames": frames[layer]} for layer, scale in scales.items()},
        "attribution": ATTRIBUTION % run.year,
    }


def build(out, runs=1):
    """Fill the folder with the pictures of the newest run, and of the runs before it when more than one is wanted."""
    out = Path(out).absolute()
    foreign = [file.name for file in out.iterdir() if not OUR_FILES.fullmatch(file.name)] if out.exists() else []
    if foreign:
        raise Problem("%s also holds %s, and this script replaces the whole folder. Choose another one." % (out, foreign[0]))
    out.parent.mkdir(parents=True, exist_ok=True)
    # Next to the target, so that the exchange is only a change of names.
    with tempfile.TemporaryDirectory(prefix=".globe-", dir=out.parent) as folder:
        work, pictures = Path(folder), Path(folder, "pictures")
        pictures.mkdir()
        run, fields = complete_run(work)
        text = json.dumps(manifest(run, draw(fields, run, pictures)), indent=2, ensure_ascii=False)
        (pictures / "manifest.json").write_text(text + "\n", encoding="utf-8")
        for back in range(1, runs):
            older = run - back * BETWEEN_RUNS
            try:
                draw(complete_run(work, older)[1], older, pictures)
            except Problem as problem:  # only phones with an old manifest need it, the new pictures are more important
                print("Without the run of %s: %s" % (in_utc(older), problem), file=sys.stderr)
        exchange(pictures, out, work / "old")
    files = list(out.iterdir())
    print("Run of %s: %d files, %.1f MB, in %s" % (in_utc(run), len(files), sum(f.stat().st_size for f in files) / 1e6, out))


def exchange(new, target, old):
    if target.exists():
        target.rename(old)
    try:
        new.rename(target)
    except OSError:
        if old.exists():
            old.rename(target)
        raise


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--out", required=True, help="folder for the pictures, it is replaced")
    parser.add_argument("--runs", type=int, default=1, help="how many runs to keep, the manifest is about the newest (default 1)")
    options = parser.parse_args()
    try:
        build(options.out, options.runs)
    except Problem as problem:
        sys.exit("Nothing was changed. %s" % problem)


if __name__ == "__main__":
    main()
