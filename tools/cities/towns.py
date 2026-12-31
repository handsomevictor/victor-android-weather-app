#!/usr/bin/env python3
"""Makes the list of towns that is part of the app. It is for one question only: which town is a position near to? The app asks it when the
phone has no service for the names of places.

    python tools/cities/towns.py cities500.txt alternateNamesV2.zip app/src/main/assets/cities.tsv app/src/main/assets/towns.tsv

The towns are from GeoNames, under CC BY 4.0. The files cities500.zip and alternateNamesV2.zip are at https://download.geonames.org/export/dump/
The larger cities have the names of the other list of the app, see build.py.

The first line says where every degree of latitude begins, from -90 to 90: so many bytes after this line. So the app reads only the part that it
needs.

Each other line is a town, from south to north. These are the columns, with a tab between them:

    latitude    three decimals
    longitude
    reach       about how far the town goes from its middle, in tenths of a kilometer. Empty for one kilometer, as most of them have it.
    area        a number for the region where the town is, and a second one for the part of the region: "7.2". Towns with the same area can be
                parts of one large city. Empty when no large city is near enough for that
    country     its two letters. Hong Kong and Macau have their own
    name        in English, or as the people there write it
    chinese     when it is known, often in traditional letters

A line that ends after the country is not a town. It only says that this place beside a border, such as a part of a town, belongs to this country.
"""
import argparse
import math
import zipfile
from bisect import bisect_left, bisect_right
from collections import defaultdict
from io import TextIOWrapper
from pathlib import Path

# Parts of a town, and places where nobody lives any more.
LEFT_OUT = {"PPLX", "PPLA5", "PPLH", "PPLQ", "PPLW", "PPLCH", "STLMT"}
LEAST_PEOPLE = 1000
# Nobody lives there any more, so they say nothing about a border.
GONE = {"PPLH", "PPLQ", "PPLW", "PPLCH"}
# In kilometers. So far from the towns of other countries, a place says something about the border.
BESIDE_BORDER = 30
# In a city, so many people live on a square kilometer.
DENSITY = 4000
# The best one first. The app writes traditional letters in simplified ones.
CHINESE = ["zh-CN", "zh-Hans", "zh", "zh-SG", "zh-TW", "zh-Hant", "zh-HK"]


def reach(people):
    """In tenths of a kilometer."""
    return max(10, round(10 * math.sqrt(people / (math.pi * DENSITY))))


def towns_in(lines):
    for line in lines:
        column = line.rstrip("\n").split("\t")
        if column[7] not in LEFT_OUT and int(column[14]) >= LEAST_PEOPLE:
            yield {
                "number": int(column[0]), "name": " ".join(column[1].split()), "latitude": float(column[4]), "longitude": float(column[5]),
                "people": int(column[14]), "region": (column[8], column[10]), "part": column[11],
            }


def distance(a, b):
    """In kilometers."""
    north = math.sin(math.radians(a["latitude"] - b["latitude"]) / 2) ** 2
    east = math.sin(math.radians(a["longitude"] - b["longitude"]) / 2) ** 2
    return 12_742 * math.asin(math.sqrt(north + math.cos(math.radians(a["latitude"])) * math.cos(math.radians(b["latitude"])) * east))


def areas(towns):
    """The area of every town that can be a part of a large city, and of these cities. The keys are the numbers of the towns."""
    regions = defaultdict(list)
    for town in sorted(towns, key=lambda town: town["latitude"]):
        regions[town["region"]].append(town)
    found = {}
    for number, region in enumerate(regions[key] for key in sorted(regions)):
        latitudes = [town["latitude"] for town in region]
        parts = {part: index for index, part in enumerate(sorted({town["part"] for town in region if town["part"]}))}
        for city in region:
            size = reach(city["people"]) / 10
            for town in region[bisect_left(latitudes, city["latitude"] - (size + 1) / 100):bisect_right(latitudes, city["latitude"] + (size + 1) / 100)]:
                smaller = reach(town["people"]) / 10
                # Up to half of its reach, a town is well inside of a city. There, the other one can be the nearer one.
                if smaller < size and city["part"] in ("", town["part"]) and distance(city, town) < (size + smaller) / 2 + 1:
                    for one in (city, town):
                        found[one["number"]] = "%d.%d" % (number, parts[one["part"]]) if one["part"] else str(number)
    return found


def beside_borders(towns, lines):
    """The places that are not in the list of towns, and have a town of another country near them: latitude, longitude, country."""
    listed, squares = {town["number"] for town in towns}, defaultdict(list)
    for town in towns:
        squares[math.floor(town["latitude"]), math.floor(town["longitude"])].append(town)
    for line in lines:
        column = line.rstrip("\n").split("\t")
        if int(column[0]) in listed or column[7] in GONE:
            continue
        place = {"latitude": float(column[4]), "longitude": float(column[5])}
        south, west = math.floor(place["latitude"]), math.floor(place["longitude"])
        # A degree of longitude gets shorter to the north.
        wide = math.ceil(BESIDE_BORDER / 111 / max(0.05, math.cos(math.radians(place["latitude"]))))
        near = (
            town for latitude in range(south - 1, south + 2) for longitude in range(west - wide, west + wide + 1)
            for town in squares.get((latitude, (longitude + 180) % 360 - 180), ()) if town["region"][0] != column[8]
        )
        if any(distance(place, town) < BESIDE_BORDER for town in near):
            yield place["latitude"], place["longitude"], column[8]


def chinese_names(numbers, lines):
    """The best Chinese name of every town."""
    best = {}
    for line in lines:
        _, number, language, name, is_preferred, _, is_colloquial, is_historic = line.rstrip("\n").split("\t")[:8]
        if language not in CHINESE or is_colloquial or is_historic or not any("\u4e00" <= letter <= "\u9fff" for letter in name):
            continue
        number = int(number)
        if number not in numbers:
            continue
        rank = (not is_preferred, CHINESE.index(language), len(name), name)
        if number not in best or rank < best[number]:
            best[number] = rank
    return {number: " ".join(rank[3].split()) for number, rank in best.items()}


def names_in_app(lines):
    """The English and Chinese names of the larger cities, by their number."""
    columns = [line.rstrip("\n").split("\t") for line in lines]
    return {int(column[0]): (column[1], column[3]) for column in columns if column[0]}


def build(geonames, alternate_names, cities):
    geonames = list(geonames)
    towns = list(towns_in(geonames))
    known = names_in_app(cities)
    area = areas(towns)
    chinese = chinese_names({town["number"] for town in towns} - known.keys(), alternate_names)
    result = []
    for town in sorted(towns, key=lambda town: (town["latitude"], town["longitude"], town["number"])):
        name, in_chinese = known.get(town["number"], (town["name"], chinese.get(town["number"], "")))
        size = reach(town["people"])
        columns = ["%.3f" % town["latitude"], "%.3f" % town["longitude"], "" if size == 10 else str(size), area.get(town["number"], ""), town["region"][0], name, "" if in_chinese == name else in_chinese]
        if any("\t" in column or "\n" in column for column in columns) or not name:
            raise ValueError("a tab, a new line or no name in %r" % columns)
        result.append("\t".join(columns).rstrip("\t"))
    result += ["%.3f\t%.3f\t\t\t%s" % place for place in beside_borders(towns, geonames)]
    return sorted(result, key=lambda line: float(line.split("\t", 1)[0]))


def with_index(lines):
    """The lines, and the first one that says where each degree begins."""
    begins, position, degree = [], 0, -90
    for line in lines:
        while degree <= float(line.split("\t", 1)[0]):
            begins.append(position)
            degree += 1
        position += len(line.encode("utf-8")) + 1
    begins += [position] * (91 - degree)
    return ["\t".join(map(str, begins)), *lines]


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("geonames", type=Path)
    parser.add_argument("names", type=Path)
    parser.add_argument("cities", type=Path)
    parser.add_argument("result", type=Path)
    arguments = parser.parse_args()
    with arguments.geonames.open(encoding="utf-8") as geonames, arguments.cities.open(encoding="utf-8") as cities, \
            zipfile.ZipFile(arguments.names) as archive, archive.open("alternateNamesV2.txt") as names:
        lines = build(geonames, TextIOWrapper(names, encoding="utf-8"), cities)
    arguments.result.write_text("\n".join(with_index(lines)) + "\n", encoding="utf-8")
    print("%d lines, %d bytes" % (len(lines), arguments.result.stat().st_size))


if __name__ == "__main__":
    main()
