"""The list of towns of the app: tools/cities/towns.py."""
import unittest

from cities.towns import areas, beside_borders, build, chinese_names, reach, towns_in, with_index


def geonames(number, name, place, people, kind="PPL", country="FR"):
    return "\t".join([str(number), name, name, "", *map(str, place), "P", kind, country, "", "", "", "", "", str(people), "", "", "GMT", "2026-01-01"]) + "\n"


def alternative(number, language, name, preferred="", colloquial="", historic=""):
    return "\t".join(["1", str(number), language, name, preferred, "", colloquial, historic, "", ""]) + "\n"


class Towns(unittest.TestCase):
    def test_towns_with_enough_people_from_south_to_north(self):
        towns = [
            geonames(1, "Paris", (48.85341, 2.3488), 2_138_551, "PPLC"), geonames(2, "Village", (45.1, 6.2), 1000), geonames(3, "Hamlet", (45.2, 6.3), 999),
            geonames(4, "Part of a town", (48.86, 2.3), 50_000, "PPLX"), geonames(5, "Old  town", (44.0, 1.0), 20_000),
        ]
        self.assertEqual(
            ["44.000\t1.000\t13\t\tFR\tOld town", "45.100\t6.200\t\t\tFR\tVillage\t村", "48.853\t2.349\t130\t\tFR\tParis\t巴黎"],
            build(towns, [alternative(2, "zh", "村"), alternative(1, "zh", "花都")], ["1\tParis\t\t巴黎\tFR\t\t\t48.85\t2.35\n"]),
        )

    def test_the_best_chinese_name(self):
        lines = [
            alternative(1, "zh-TW", "臺北"), alternative(1, "zh", "台北"), alternative(1, "zh-CN", "旧", historic="1"), alternative(1, "zh", "Taipei"),
            alternative(2, "zh", "甲"), alternative(2, "zh-Hant", "乙", preferred="1"), alternative(3, "fr", "丙"), alternative(4, "zh", "丁"),
        ]
        self.assertEqual({1: "台北", 2: "乙"}, chinese_names({1, 2, 3}, lines))

    def test_the_index_says_where_each_degree_begins(self):
        lines = ["-1.500\t0\t\té", "-1.000\t0\t\ta", "2.700\t0\t\tb"]
        index, *rest = with_index(lines)
        begins = dict(zip(range(-90, 91), map(int, index.split("\t"))))
        text = ("\n".join(rest) + "\n").encode("utf-8")
        self.assertEqual((181, lines), (len(index.split("\t")), rest))
        self.assertEqual(lines[0], text[begins[-90]:].decode("utf-8").split("\n")[0])
        self.assertEqual([lines[1]] + [lines[2]] * 3, [text[begins[degree]:].decode("utf-8").split("\n")[0] for degree in (-1, 0, 1, 2)])
        self.assertEqual(len(text), begins[3])

    def test_the_area_says_who_can_be_a_part_of_a_large_city(self):
        def town(number, latitude, people, country="CN", region="23", part=""):
            return {"number": number, "latitude": latitude, "longitude": 121.5, "people": people, "region": (country, region), "part": part}

        towns = [
            town(1, 31.2, 20_000_000), town(2, 31.3, 500_000, part="8"), town(3, 31.31, 500_000, region="24"), town(4, 31.21, 500_000, country="JP"),
            town(5, 32.9, 900_000, part="8"), town(6, 10.0, 900_000, "FR", "11", "75"), town(7, 10.01, 90_000, "FR", "11", "92"), town(8, 10.02, 90_000, "FR", "11", "75"),
        ]
        # The large city stands for the whole region, 6 only for its own part of it.
        self.assertEqual({1: "0", 2: "0.0", 6: "2.0", 8: "2.0"}, areas(towns))

    def test_other_places_beside_a_border_only_say_the_country(self):
        lines = [
            geonames(1, "Strasbourg", (48.584, 7.746), 274_845), geonames(2, "Kehl", (48.573, 7.816), 34_000, country="DE"),
            geonames(3, "Neudorf", (48.57, 7.76), 30_000, "PPLX"), geonames(4, "Far from the border", (48.0, 6.5), 500), geonames(5, "Gone", (48.57, 7.8), 0, "PPLQ"),
        ]
        self.assertEqual([(48.57, 7.76, "FR")], list(beside_borders(list(towns_in(lines)), lines)))
        self.assertEqual("48.570\t7.760\t\t\tFR", build(lines, [], [])[0])

    def test_a_town_grows_with_its_people(self):
        self.assertEqual([10, 10, 28, 130], [reach(people) for people in (1000, 12_000, 100_000, 2_138_551)])


if __name__ == "__main__":
    unittest.main()
