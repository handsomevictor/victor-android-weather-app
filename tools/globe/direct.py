#!/usr/bin/env python3
"""Checks that the app makes the same pictures as build.py, from real files of ECMWF. Also those with more detail, which build.py does not make.

    python tools/globe/direct.py .toolchain/tmp/ecmwf
    VAW_GRIB="$PWD/.toolchain/tmp/ecmwf" scripts/test-quick.sh RealGribTest

Loads the temperature and the precipitation after 3 and 6 hours of the newest forecast, as the app does it, and writes what the software of
ECMWF and pixels.py make of them. The test then compares every pixel. The files are not part of the repository, which holds no binaries.
"""
import json
import sys
from datetime import datetime, timedelta, timezone
from pathlib import Path

import eccodes
import numpy as np
import requests

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))  # for "from globe", also when this file is started as a script
from globe import pixels  # noqa: E402

ADDRESS = "https://data.ecmwf.int/forecasts/{0:%Y%m%d}/{0:%H}z/ifs/{3}/oper/{0:%Y%m%d%H}0000-{1}h-oper-fc{4}.{2}"
WHOLE, DETAILED = ("0p25", ""), ("0p1", "-sfc")


def field(run, step, name, files=WHOLE):
    """The bytes of one field, or None when this forecast is not published yet."""
    index = requests.get(ADDRESS.format(run, step, "index", *files), timeout=30)
    if index.status_code == 404:
        return None
    index.raise_for_status()
    entry = next(entry for entry in map(json.loads, index.text.splitlines()) if entry["param"] == name)
    first, last = entry["_offset"], entry["_offset"] + entry["_length"] - 1
    answer = requests.get(ADDRESS.format(run, step, "grib2", *files), headers={"Range": "bytes=%d-%d" % (first, last)}, timeout=60)
    answer.raise_for_status()
    return answer.content


def grid(message):
    handle = eccodes.codes_new_from_message(message)
    try:
        size = [eccodes.codes_get(handle, name) for name in ("Nj", "Ni")]
        return eccodes.codes_get_values(handle).reshape(size).astype(np.float32)
    finally:
        eccodes.codes_release(handle)


def main(folder):
    now = datetime.now(timezone.utc).replace(tzinfo=None, minute=0, second=0, microsecond=0)
    newest = now - timedelta(hours=now.hour % 6)
    run, warm = next((run, first) for run in (newest - timedelta(hours=6 * n) for n in range(8)) if (first := field(run, 3, "2t", DETAILED)))
    fine = {"detailed_2t_003": warm, **{"detailed_tp_%03d" % step: field(run, step, "tp", DETAILED) for step in (3, 6)}}
    warm = field(run, 3, "2t")
    rain = {step: field(run, step, "tp") for step in (3, 6)}
    pictures = {
        "t2m": pixels.from_celsius(pixels.from_grid(grid(warm) - np.float32(273.15))),
        "precip_000": pixels.from_millimetres(pixels.from_grid(grid(rain[3]) * 1000)),
        "precip_003": pixels.from_millimetres(pixels.from_grid((grid(rain[6]) - grid(rain[3])) * 1000)),
    }
    fallen = grid(fine["detailed_tp_006"]) - grid(fine["detailed_tp_003"])
    pictures["detailed_t2m"] = pixels.from_celsius(pixels.from_grid(grid(fine["detailed_2t_003"]) - np.float32(273.15)))
    pictures["detailed_precip"] = pixels.from_millimetres(pixels.from_grid(fallen * 1000))
    folder.mkdir(parents=True, exist_ok=True)
    for name, data in {"2t_003": warm, "tp_003": rain[3], "tp_006": rain[6], **fine}.items():
        (folder / (name + ".grib2")).write_bytes(data)
    for name, picture in pictures.items():
        (folder / (name + ".raw")).write_bytes(picture.tobytes())
    (folder / "run.txt").write_text(run.strftime("%Y-%m-%dT%H:%M:%SZ"))
    print("The forecast of %s UTC is in %s" % (run, folder))


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    main(Path(sys.argv[1]))
