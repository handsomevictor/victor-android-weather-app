"""The list of cities of the app: tools/cities/build.py, and the list that it has made."""
import unittest
from pathlib import Path

from cities.build import (
    BEST_KNOWN, CHINESE, SIMPLIFIED, TRADITIONAL, build, city, distance_km, fold, in_order, languages_of, line, located, names_of, places_of,
    with_names, without_doubles,
)

LIST = Path(__file__).resolve().parents[2] / "app" / "src" / "main" / "assets" / "cities.tsv"


def row(name="Lyon", english=None, chinese="里昂", country="FR", region="Rhône-Alpes", place=(45.77, 4.83), people=1000, number=1, **changes):
    return {
        "NAME": name, "NAMEASCII": name, "NAME_EN": english or name, "NAME_ZH": chinese, "ISO_A2": country, "ADM0_A3": country, "ADM1NAME": region,
        "LATITUDE": place[0], "LONGITUDE": place[1], "POP_MAX": people, "GEONAMESID": number, "FEATURECLA": "Populated place", **changes,
    }


def geonames(number, name, country, place, people=1000, others=""):
    return "\t".join([str(number), name, name, others, *map(str, place), "P", "PPL", country, "", "", "", "", "", str(people), "", "", "GMT", "2026-01-01"])


def found(one, *places):
    here = city(one)
    return located(here, places_of([here], places))


def written(*arguments, **changes):
    return line({**city(row(*arguments, **changes)), "others": []})


def alternative(number, language, name, colloquial="", historic=""):
    return "\t".join(["1", str(number), language, name, "", "", colloquial, historic, "", ""]) + "\n"


def names(*rows):
    return [(one["english"], one["region"], one["people"]) for one in without_doubles([city(one) for one in rows])]


class OneCity(unittest.TestCase):
    def test_columns(self):
        self.assertEqual("2996944\tLyon\t\t里昂\tFR\t\t\t45.7700\t4.8300", written(number=2996944, place=(45.770009, 4.830030), region=""))
        self.assertEqual("1\tPisa\t\t比萨\tIT\t\t\t43.71\t10.40", written("Pisa", None, "比萨", "IT", "", place=(43.70853, 10.4036)))
        self.assertEqual(["Texas", "得克萨斯州"], written("Dallas", country="US", region="Texas").split("\t")[5:7])
        # All cities in China have different names in Chinese.
        self.assertEqual(["Inner Mongolia", ""], written("Jining", country="CN", region="Nei Mongol").split("\t")[5:7])
        self.assertEqual("", written(number=-1, region="").split("\t")[0])
        self.assertEqual("Lyon|Лион", line({**city(row(region="")), "others": ["Lyon", "Лион"]}).split("\t")[2])
        with self.assertRaises(ValueError):
            line({**city(row(region="")), "others": ["a|b"]})

    def test_the_local_name_is_there_when_it_is_another_one(self):
        self.assertEqual("København", city(row("København", "Copenhagen"))["local"])
        self.assertEqual("", city(row("Ōsaka", "Osaka"))["local"])

    def test_additions_of_the_source_are_removed(self):
        self.assertEqual("New York", city(row("New York", "New York City"))["english"])
        self.assertEqual("Mexico City", city(row("Mexico City", "Mexico City"))["english"])
        self.assertEqual("Quebec City", city(row("Québec", "Quebec City"))["english"])
        self.assertEqual("Qatif", city(row("Al-Qatif", "Qatif governorate"))["english"])

    def test_chinese_names_have_simplified_letters(self):
        self.assertEqual("卡尔斯鲁厄", city(row(chinese="卡爾斯魯厄"))["chinese"])
        self.assertEqual("大阪", city(row(chinese="大阪"))["chinese"])
        self.assertEqual("克洛维斯", city(row(chinese="克洛维斯（新墨西哥州）"))["chinese"])
        self.assertEqual(len(TRADITIONAL), len(SIMPLIFIED))
        self.assertEqual(len(TRADITIONAL), len(set(TRADITIONAL)))

    def test_endings_are_cut_only_in_china(self):
        self.assertEqual("莎车", city(row(chinese="莎车县", country="CN"))["chinese"])
        self.assertEqual("郧县", city(row(chinese="郧县", country="CN"))["chinese"])
        self.assertEqual("景德镇", city(row(chinese="景德镇", country="CN"))["chinese"])
        self.assertEqual("丰沙里县", city(row(chinese="丰沙里县", country="LA"))["chinese"])

    def test_wrong_names_are_corrected(self):
        self.assertEqual("达累斯萨拉姆", city(row("Dar es Salaam", chinese="三蘭港", country="TZ"))["chinese"])
        oujda = city(row("Oujda", "Taza", "乌季达", "MA"))
        self.assertEqual(("Oujda", "乌季达"), (oujda["english"], oujda["chinese"]))
        self.assertEqual("集宁", city(row("Jining", chinese="平地泉镇", country="CN", region="Nei Mongol"))["chinese"])
        self.assertEqual("济宁", city(row("Jining", chinese="济宁", country="CN", region="Shandong"))["chinese"])

    def test_countries_are_those_of_the_place_search(self):
        self.assertEqual("XK", city(row("Pristina", country="-99", ADM0_A3="KOS"))["country"])
        self.assertEqual("UA", city(row("Simferopol", country="RU", region="Crimea"))["country"])

    def test_regions_with_lost_letters_are_left_out(self):
        self.assertEqual("", city(row("Haiphong", country="VN", region="Qu?ng Ninh"))["region"])


class AtGeonames(unittest.TestCase):
    def test_the_number_of_a_namesake_far_away_is_replaced(self):
        prague = row("Prague", country="CZ", place=(50.08, 14.47), number=4548393)
        places = geonames(4548393, "Prague", "US", (35.49, -96.69)), geonames(3067696, "Prague", "CZ", (50.09, 14.42))
        self.assertEqual((3067696, "CZ", 50.09), tuple(found(prague, *places)[key] for key in ("number", "country", "latitude")))

    def test_a_wrong_country_or_position_is_corrected(self):
        self.assertEqual("SN", found(row("Saint-Louis", country="MR"), geonames(9, "Saint-Louis", "SN", (45.8, 4.8)))["country"])
        # With this name and this number it can only be the same city.
        self.assertEqual(47.0, found(row(number=9), geonames(9, "Lyon", "FR", (47.0, 4.8)))["latitude"])
        self.assertEqual(0, found(row(), geonames(9, "Lyon", "FR", (47.0, 4.8)))["number"])

    def test_the_place_with_this_name_comes_before_a_larger_one_that_is_also_called_so(self):
        delhi = geonames(8, "Delhi", "IN", (28.65, 77.23), people=11_000_000, others="Dehli,New Delhi")
        capital = geonames(9, "New Delhi", "IN", (28.62, 77.21))
        self.assertEqual(9, found(row("New Delhi", country="IN", place=(28.60, 77.20)), delhi, capital)["number"])
        self.assertEqual(8, found(row("New Delhi", country="IN", place=(28.60, 77.20)), delhi)["number"])
        # A district without inhabitants does not count.
        yining = geonames(8, "Yining", "CN", (43.97, 81.53), people=0), geonames(9, "Ghulja", "CN", (43.92, 81.32), others="Yining")
        self.assertEqual(9, found(row("Yining", country="CN", place=(43.90, 81.35)), *yining)["number"])

    def test_a_city_that_is_not_there_comes_last_and_has_no_number(self):
        unknown = found(row(people=9, number=7), geonames(7, "Lyon", "US", (1, 1)))
        self.assertEqual((0, 0, 45.77), (unknown["number"], unknown["people"], unknown["latitude"]))


class Order(unittest.TestCase):
    def test_both_sources_have_a_say_about_the_size(self):
        oakland = found(row("Oakland", chinese="奥克兰", country="US", people=1_510_271), geonames(1, "Oakland", "US", (45.77, 4.83), people=419_267))
        auckland = found(row("Auckland", country="NZ", people=1_377_200), geonames(1, "Auckland", "NZ", (45.77, 4.83), people=1_547_200))
        self.assertEqual(["Auckland", "Oakland"], [one["english"] for one in in_order([oakland, auckland])])

    def test_the_best_known_one_comes_right_before_a_larger_one(self):
        def sized(size, *arguments, **changes):
            return {**city(row(*arguments, **changes)), "size": size}

        cities = [
            sized(5, "Valencia", chinese="巴伦西亚", country="VE"), sized(3, "Valencia", chinese="巴伦西亚", country="ES"), sized(9), sized(4, "Nice"),
        ]
        self.assertEqual(["FR", "ES", "VE", "FR"], [one["country"] for one in in_order(cities)])


class NamesInTheCountry(unittest.TestCase):
    LANGUAGES = {"DE": ["de"], "CH": ["de", "fr"], "IT": ["it", "ca"], "US": ["en", "es"], "JP": ["ja"], "AR": ["es"]}

    def others(self, cities, names):
        return [one["others"] for one in with_names([city(one) for one in cities], names, self.LANGUAGES)]

    def test_only_the_languages_of_the_country_count(self):
        munich, geneva = row("Munich", chinese="慕尼黑", country="DE"), row("Geneva", chinese="日内瓦", country="CH", number=2)
        names = {1: [("de", "München"), ("fr", "Munique"), ("de", "Munich")], 2: [("fr", "Genève"), ("de", "Genf"), ("en", "Geneva City")]}
        self.assertEqual([["München"], ["Genève", "Genf"]], self.others([munich, geneva], names))
        self.assertEqual([["København"]], self.others([row("København", "Copenhagen", country="DE")], {}))

    def test_a_city_keeps_its_name_when_only_some_people_call_a_larger_one_so(self):
        louis, luis = row("St. Louis", chinese="圣路易斯", country="US"), row("San Luis", chinese="圣路易斯", country="AR", number=2)
        self.assertEqual([[], []], self.others([louis, luis], {1: [("es", "San Luis")]}))
        # But the most important language of a country counts.
        rome, roma = row("Rome", chinese="罗马", country="IT"), row("Roma", chinese="罗马", country="US", number=2)
        self.assertEqual([["Roma"], []], self.others([rome, roma], {1: [("it", "Roma")]}))

    def test_no_name_takes_the_chinese_name_of_another_city(self):
        tsu, jinshi = row("Tsu", chinese="津", country="JP"), row("Jinshi", chinese="津市", country="CN", number=2)
        self.assertEqual([["つし"], []], self.others([tsu, jinshi], {1: [("ja", "津市"), ("ja", "つ"), ("ja", "つし")]}))
        self.assertEqual([["呉"]], self.others([row("Kure", chinese="吴", country="JP")], {1: [("ja", "呉"), ("ja", "く")]}))

    def test_names_of_the_past_and_additions_are_left_out(self):
        lines = [
            alternative(1, "de", "München"), alternative(1, "de-CH", "Münche"), alternative(1, "de", "Minga", colloquial="1"),
            alternative(1, "de", "Munichen", historic="1"), alternative(1, "de", "München/Isar"), alternative(1, "de", "München  (Stadt)"),
            alternative(7, "de", "Köln"),
        ]
        self.assertEqual({1: [("de", "München"), ("de", "Münche"), ("de", "München")]}, names_of([city(row())], lines))

    def test_the_languages_of_a_country(self):
        line = "\t".join(["CH", "CHE", "756", "SZ", "Switzerland", "Bern", "", "", "", ".ch", "CHF", "Franc", "41", "", "", "de-CH,fr-CH,it-CH,rm", ""])
        self.assertEqual({"CH": ["de", "fr", "it", "rm"]}, languages_of(["# a remark\n", line + "\n"]))


class AllCities(unittest.TestCase):
    def test_the_largest_comes_first(self):
        self.assertEqual(["Lyon", "Nice"], [name for name, _, _ in names(row("Nice", people=5, number=2), row("Lyon", people=9))])

    def test_the_same_city_is_there_once(self):
        near = (45.80, 4.90)
        self.assertEqual([("Lyon", "", 9)], names(row(people=9), row(people=7, number=2, place=near)))
        # Far away and without a number: a mistake of the source.
        self.assertEqual([("Lyon", "", 9)], names(row(people=9, number=-1, place=(1, 1)), row(people=9)))

    def test_namesakes_have_a_region(self):
        both = names(row("Suzhou", country="CN", region="Anhui", people=9), row("Suzhou", country="CN", region="Jiangsu", people=7, number=2, place=(1, 1)))
        self.assertEqual([("Suzhou", "Anhui", 9), ("Suzhou", "Jiangsu", 7)], both)
        self.assertEqual([("Lyon", "", 9)], names(row(people=9)))
        self.assertEqual([("Miami", "Florida", 9)], names(row("Miami", country="US", region="Florida", people=9)))

    def test_a_correction_without_a_city_is_an_error(self):
        with self.assertRaisesRegex(ValueError, "Ahmedabad"):
            build({"features": [{"properties": row()}]}, [], [], [])

    def test_the_distance_across_the_date_line(self):
        fiji, samoa = {"latitude": 0, "longitude": 179.5}, {"latitude": 0, "longitude": -179.5}
        self.assertAlmostEqual(111.2, distance_km(fiji, samoa), delta=0.1)


class TheListInTheApp(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.lines = [one.split("\t") for one in LIST.read_text(encoding="utf-8").splitlines()]
        cls.chinese = {one[3]: one for one in reversed(cls.lines)}

    def test_the_names_in_the_country_are_there(self):
        others = {one[1]: one[2].split("|") for one in reversed(self.lines)}
        for english, name in (("Munich", "München"), ("Prague", "Praha"), ("Seoul", "서울"), ("Cairo", "القاهرة"), ("Athens", "Αθήνα")):
            self.assertIn(name, others[english])

    def test_every_line_is_complete(self):
        self.assertGreater(len(self.lines), 7000)
        self.assertLess(LIST.stat().st_size, 500_000)
        for one in self.lines:
            self.assertEqual(9, len(one), one)
            number, english, _, chinese, country, region, chinese_region, latitude, longitude = one
            self.assertTrue(number == "" or int(number) > 0, one)
            self.assertTrue(english and chinese and english.strip() == english, one)
            self.assertRegex(country, "^[A-Z]{2}$")
            self.assertEqual(region != "" and country != "CN", chinese_region != "", one)
            decimals = 4 if country == "FR" else 2
            self.assertRegex(latitude, r"^-?\d+\.\d{%d}$" % decimals)
            self.assertRegex(longitude, r"^-?\d+\.\d{%d}$" % decimals)
            self.assertTrue(-90 <= float(latitude) <= 90 and -180 <= float(longitude) <= 180, one)

    def test_cities_that_the_place_search_does_not_find_in_chinese(self):
        known = {
            "纽约": "US", "首尔": "KR", "台北": "TW", "大阪": "JP", "温哥华": "CA", "伊斯坦布尔": "TR", "东京": "JP", "伦敦": "GB", "罗马": "IT", "米兰": "IT",
            "开罗": "EG", "巴黎": "FR", "里约热内卢": "BR", "雷克雅未克": "IS", "华盛顿": "US", "法兰克福": "DE", "胡志明市": "VN", "基督城": "NZ",
        }
        self.assertEqual(known, {name: self.chinese[name][4] for name in known})

    def test_numbers_are_those_of_the_right_cities(self):
        numbers = [one[0] for one in self.lines if one[0]]
        self.assertEqual(len(numbers), len(set(numbers)))
        # The source has the numbers of namesakes for all of these.
        known = {"布拉格": "3067696", "惠灵顿": "2179537", "蒙得维的亚": "3441575", "天门": "1805618", "阿尔伯克基": "5454711"}
        self.assertEqual(known, {name: self.chinese[name][0] for name in known})

    def test_the_largest_or_best_known_namesake_comes_first(self):
        first = {
            "奥克兰": "NZ", "纽卡斯尔": "GB", "维多利亚": "CA", "圣路易斯": "US", "巴伦西亚": "ES", "圣地亚哥": "CL", "悉尼": "AU", "伯明翰": "GB", "剑桥": "GB",
        }
        self.assertEqual(first, {name: self.chinese[name][4] for name in first})
        english = {one[1]: one for one in reversed(self.lines)}
        regions = {"Suzhou": "Jiangsu", "Portland": "Oregon", "Pasadena": "California", "Columbia": "South Carolina"}
        self.assertEqual(regions, {name: english[name][5] for name in regions})
        # Those in the list of the best known ones really are the first with their name.
        for name, country, *_ in BEST_KNOWN:
            of_country = next(one for one in self.lines if fold(name) in fold(one[1]) and one[4] == country)
            for column in (1, 3):
                self.assertEqual(of_country, next(one for one in self.lines if one[column] == of_country[column]), name)

    def test_no_traditional_letters_are_left(self):
        self.assertEqual([], [one[3] for one in self.lines if set(one[3] + one[6]) & set(TRADITIONAL)])

    def test_chinese_names_in_china_are_unique(self):
        # The region is in English, so the app does not show it there.
        found = [one[3] for one in self.lines if one[4] == "CN"]
        self.assertEqual([], sorted({name for name in found if found.count(name) > 1}))

    def test_all_corrections_are_in_it(self):
        self.assertEqual(set(), set(CHINESE.values()) - set(self.chinese))


if __name__ == "__main__":
    unittest.main()
