#!/usr/bin/env python3
"""Compares the temperature in a picture with Open-Meteo.

    python tools/globe/compare.py ./out                 Manaus, Vostok Station in Antarctica and Paris
    python tools/globe/compare.py ./out 64.14,-21.90    other places, each as latitude,longitude

./out is a folder that build.py has made. The script takes the picture whose hour is closest to now, reads every place in it as the
shader does, and asks Open-Meteo for the same place and hour, one request after the other. More than 3 degrees is a failure.

Take places in flat country. A pixel is the mean of up to 28 x 28 km. In Tromsø, between mountains and the sea, one point was up to
7.5 degrees away from that mean, and the picture was right all the same.
"""
import argparse
import json
import sys
import urllib.parse
import urllib.request
from datetime import datetime, timezone
from pathlib import Path

import numpy as np
from PIL import Image

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))  # for "from globe", also when this file is started as a script
from globe import pixels  # noqa: E402

PLACES = {"Manaus": (-3.13, -60.02), "Vostok Station": (-78.46, 106.84), "Paris": (48.86, 2.29)}
ALLOWED = 3.0


def closest_frame(manifest, now):
    return min(manifest["layers"]["t2m"]["frames"], key=lambda frame: abs(datetime.fromisoformat(frame["valid"]) - now))


def open_meteo(latitude, longitude, hour):
    """The temperature in the forecast of Open-Meteo. The hour looks like 2026-12-23T12:00 and is in UTC."""
    query = {"latitude": latitude, "longitude": longitude, "hourly": "temperature_2m", "start_hour": hour, "end_hour": hour}
    with urllib.request.urlopen("https://api.open-meteo.com/v1/forecast?" + urllib.parse.urlencode(query), timeout=30) as answer:
        hourly = json.load(answer)["hourly"]
    if hourly["time"] != [hour]:
        raise ValueError("Open-Meteo answered for %s instead of %s" % (hourly["time"], hour))
    return hourly["temperature_2m"][0]


def compare(folder, places, now, ask=open_meteo):
    """Print one line for each place. Returns whether all of them agree."""
    manifest = json.loads((folder / "manifest.json").read_text(encoding="utf-8"))
    frame = closest_frame(manifest, now)
    picture = np.asarray(Image.open(folder / frame["file"]))
    print("%s, valid at %s" % (frame["file"], frame["valid"]))
    print("The last two columns prove that the comparison is not blind: the difference if the picture were turned or upside down.\n")
    print("%-16s %8s %11s %11s %8s %12s" % ("place", "picture", "Open-Meteo", "difference", "turned", "upside down"))
    differences = []
    for name, (latitude, longitude) in places.items():
        expected = ask(latitude, longitude, frame["valid"][:16])
        here, turned, flipped = (
            float(pixels.to_celsius(pixels.at(picture, *place)))
            for place in ((latitude, longitude), (latitude, longitude + 180), (-latitude, longitude)))
        differences.append([abs(value - expected) for value in (here, turned, flipped)])
        print("%-16s %8.1f %11.1f %11.1f %8.1f %12.1f" % (name, here, expected, *differences[-1]))
    worst, turned, flipped = (max(column) for column in zip(*differences))
    blind = min(turned, flipped) <= ALLOWED
    agree = worst <= ALLOWED and not blind
    print("\n%s: the largest difference is %.1f degrees, %.1f are allowed." % ("PASS" if agree else "FAIL", worst, ALLOWED))
    if blind:
        print("These places cannot tell whether the picture is turned or upside down. Choose others.")
    return agree


def place(text):
    latitude, longitude = map(float, text.split(","))
    return latitude, longitude


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("folder", type=Path, help="made by build.py")
    # Python takes "-3.13,-60.02" for an option, so a southern place needs "--" before it.
    parser.add_argument("places", nargs="*", type=place, help="latitude,longitude, after -- when the first one starts with a minus")
    options = parser.parse_args()
    places = {"%.2f,%.2f" % given: given for given in options.places} or PLACES
    sys.exit(0 if compare(options.folder, places, datetime.now(timezone.utc)) else 1)


if __name__ == "__main__":
    main()
