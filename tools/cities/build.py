#!/usr/bin/env python3
"""Makes the list of cities that is part of the app. The place search needs it: Open-Meteo does not find many cities by their Chinese name.

    python tools/cities/build.py places.geojson cities500.txt alternateNamesV2.zip countryInfo.txt app/src/main/assets/cities.tsv

The cities and their names are from Natural Earth, populated places, scale 1:10 million, version 5.1.2, in the public domain:
https://raw.githubusercontent.com/nvkelso/natural-earth-vector/v5.1.2/geojson/ne_10m_populated_places.geojson
Their numbers, countries and positions, and their names in the languages of the country, are from GeoNames, under CC BY 4.0. The files
cities500.zip, alternateNamesV2.zip and countryInfo.txt are at https://download.geonames.org/export/dump/

Each line of the result is a city, the largest one first. Of cities with the same name, the best known one is first. These are the columns,
with a tab between them:

    number      of the city at GeoNames. Open-Meteo has the same numbers. Empty when it is not known.
    english
    others      the names in the country, with a | between them. Only for finding the city, nobody sees them.
    chinese     in simplified letters
    country     two letters
    region      only where people need it to know which city is meant
    chinese region
    latitude    two decimals, as everywhere in the app. Four in France: the app looks once in which department the place lies, and for the
                alerts a street can make a difference
    longitude

The Chinese names of the source come from many hands. Some have traditional letters, and some belong to something else with that name.
The 300 largest cities, those of China and the best known ones elsewhere were read one by one. What was wrong is corrected below.
"""
import argparse
import json
import math
import re
import unicodedata
import zipfile
from io import TextIOWrapper
from pathlib import Path

# Only the letters that occur in the source. 阪 stays: 大阪 is written like this in simplified Chinese, too.
TRADITIONAL = (
    "亞佈來倫傑儂兒內凱別劍勞區喬圖夢奧孫實寧寬將專岡島峽崑庫廣彥徹恆愛懷戶揚曉東棟楨極樂樓橋檳欽歐歷溫漢澤濟濱灘灣烏爾瑪環瓊當盧碼約納紐紹統綏綠維緬縣總"
    "羅義聖聯興茲華萊萬葉蓋薩蘇蘭蘿裏訥誇諫諾謝讓豐貝貢費賈賓賽贊車軍農連達邁鄧錫鎮長門開關陽雙韋順頓領馬魚魯鮑鮭鷹麗麥麼齊龍龐")
SIMPLIFIED = (
    "亚布来伦杰侬儿内凯别剑劳区乔图梦奥孙实宁宽将专冈岛峡昆库广彦彻恒爱怀户扬晓东栋桢极乐楼桥槟钦欧历温汉泽济滨滩湾乌尔玛环琼当卢码约纳纽绍统绥绿维缅县总"
    "罗义圣联兴兹华莱万叶盖萨苏兰萝里讷夸谏诺谢让丰贝贡费贾宾赛赞车军农连达迈邓锡镇长门开关阳双韦顺顿领马鱼鲁鲍鲑鹰丽麦么齐龙庞")

# The name in the source (its column NAMEASCII) and the country, with the region when there are several.
CHINESE = {
    ("Ahmedabad", "IN"): "艾哈迈达巴德",
    ("Auburn", "US"): "奥本",
    ("Auckland", "NZ"): "奥克兰",
    ("Aurangabad", "IN"): "奥兰加巴德",
    ("Ballarat", "AU"): "巴拉瑞特",
    ("Bologna", "IT"): "博洛尼亚",
    ("Bullhead City", "US"): "布尔黑德城",
    ("Burlington", "US"): "伯灵顿",
    ("Burnie", "AU"): "伯尼",
    ("Cardiff", "GB"): "加的夫",
    ("Catania", "IT"): "卡塔尼亚",
    ("Charlottesville", "US"): "夏洛茨维尔",
    ("Chevery", "CA"): "谢弗里",
    ("Christchurch", "NZ"): "基督城",
    ("Cleveland", "US"): "克利夫兰",
    ("Clovis", "US"): "克洛维斯",
    ("Coimbatore", "IN"): "哥印拜陀",
    ("Daejeon", "KR"): "大田",
    ("Dali", "CN", "Shaanxi"): "大荔",
    ("Dar es Salaam", "TZ"): "达累斯萨拉姆",
    ("Durham", "US"): "达勒姆",
    ("Dusseldorf", "DE"): "杜塞尔多夫",
    ("Eau Claire", "US"): "欧克莱尔",
    ("El Paso", "US"): "埃尔帕索",
    ("Florence", "US"): "弗洛伦斯",
    ("Frankfurt", "DE"): "法兰克福",
    ("Ft. Myers", "US"): "迈尔斯堡",
    ("George Town", "MY"): "乔治市",
    ("Guatemala", "GT"): "危地马拉城",
    ("Gwangju", "KR"): "光州",
    ("Havre", "US"): "哈弗尔",
    ("Hay River", "CA"): "海里弗",
    ("Ho Chi Minh City", "VN"): "胡志明市",
    ("Hopkinsville", "US"): "霍普金斯维尔",
    ("Hue", "VN"): "顺化",
    ("Hyderabad", "IN"): "海得拉巴",
    ("Incheon", "KR"): "仁川",
    ("Ingham", "AU"): "英厄姆",
    ("Iron Mountain", "US"): "艾恩芒廷",
    ("Irvine", "US"): "尔湾",
    ("Jining", "CN", "Nei Mongol"): "集宁",
    ("Kelowna", "CA"): "基洛纳",
    ("Kingston upon Hull", "GB"): "赫尔",
    ("Kitchener", "CA"): "基奇纳",
    ("Kochi", "IN"): "科钦",
    ("Lafayette", "US"): "拉斐特",
    ("Launceston", "AU"): "朗塞斯顿",
    ("Lawrence", "US"): "劳伦斯",
    ("Lima", "US"): "利马",
    ("Longview", "US"): "朗维尤",
    ("Managua", "NI"): "马那瓜",
    ("Mankato", "US"): "曼卡托",
    ("Mansfield", "US"): "曼斯菲尔德",
    ("Merced", "US"): "默塞德",
    ("Messina", "IT"): "墨西拿",
    ("Montpelier", "US"): "蒙彼利埃",
    ("Mundybash", "RU"): "蒙德巴什",
    ("Nampo", "KP"): "南浦",
    ("Newark", "US"): "纽瓦克",
    ("Newcastle", "GB"): "纽卡斯尔",
    ("Oklahoma City", "US"): "俄克拉何马城",
    ("Perth", "GB"): "珀斯",
    ("Port Macquarie", "AU"): "麦夸里港",
    ("Poughkeepsie", "US"): "波基普西",
    ("Provo", "US"): "普罗沃",
    ("Quang Tri", "VN"): "广治",
    ("Quebec", "CA"): "魁北克市",
    ("Quezon City", "PH"): "奎松城",
    ("Rajkot", "IN"): "拉杰科特",
    ("Reno", "US"): "里诺",
    ("Riyadh", "SA"): "利雅得",
    ("Rochester", "US"): "罗切斯特",
    ("Sacramento", "US"): "萨克拉门托",
    ("San Jose", "CR"): "圣何塞",
    ("San Mateo", "US"): "圣马特奥",
    ("Santiago", "DO"): "圣地亚哥",
    ("Shepparton", "AU"): "谢珀顿",
    ("Sherlovaya Gora", "RU"): "舍尔洛瓦亚戈拉",
    ("Shiraz", "IR"): "设拉子",
    ("Sholapur", "IN"): "索拉普尔",
    ("Sioux Falls", "US"): "苏福尔斯",
    ("Son Tay", "VN"): "山西",
    ("St. Cloud", "US"): "圣克劳德",
    ("St. Joseph", "US"): "圣约瑟夫",
    ("St. Petersburg", "US"): "圣彼得斯堡",
    ("Stamford", "US"): "斯坦福德",
    ("Ulsan", "KR"): "蔚山",
    ("Upper Hutt", "NZ"): "上哈特",
    ("Utica", "US"): "尤蒂卡",
    ("Varanasi", "IN"): "瓦拉纳西",
    ("Victoria Falls", "ZW"): "维多利亚瀑布城",
    ("Virginia Beach", "US"): "弗吉尼亚比奇",
    ("Warrnambool", "AU"): "瓦南布尔",
    ("Washington, D.C.", "US"): "华盛顿",
    ("Waterloo", "US"): "滑铁卢",
}

# Here the English name is wrong as well, mostly because it belongs to the region or to a neighbour.
BOTH = {
    ("Al Amarah", "IQ"): ("Amarah", "阿马拉"),
    ("Aldama", "MX"): ("Aldama", "阿尔达马"),
    ("Bafang", "CM"): ("Bafang", "巴方"),
    ("Bhuj", "IN"): ("Bhuj", "普杰"),
    ("Bose", "CN"): ("Baise", "百色"),
    ("Celaya", "MX"): ("Celaya", "塞拉亚"),
    ("Changping", "CN"): ("Changping", "昌平"),
    ("Colon", "PA"): ("Colón", "科隆"),
    ("Coquimbo", "CL"): ("Coquimbo", "科金博"),
    ("Cuttack", "IN"): ("Cuttack", "克塔克"),
    ("Dongola", "SD"): ("Dongola", "栋古拉"),
    ("El Mansura", "EG"): ("Mansoura", "曼苏拉"),
    ("Hail", "SA"): ("Hail", "哈伊勒"),
    ("Hami", "CN"): ("Hami", "哈密"),
    ("Hangu", "CN"): ("Hangu", "汉沽"),
    ("Ingeniero Guillermo N. Juarez", "AR"): ("Ingeniero Guillermo N. Juárez", "因赫涅罗华雷斯"),
    ("Jianmen", "CN"): ("Tianmen", "天门"),
    ("Jinxi", "CN"): ("Huludao", "葫芦岛"),
    ("Jyekundo", "CN"): ("Yushu", "玉树"),
    ("Kuta", "ID"): ("Kuta", "库塔"),
    ("Maradi", "NE"): ("Maradi", "马拉迪"),
    ("Mazatlan", "MX"): ("Mazatlán", "马萨特兰"),
    ("Mbanza-Ngungu", "CD"): ("Mbanza-Ngungu", "姆班扎恩古恩古"),
    ("Nancha", "CN"): ("Nancha", "南岔"),
    ("Ninde", "CN"): ("Ningde", "宁德"),
    ("Oujda", "MA"): ("Oujda", "乌季达"),
    ("Pyongsan", "KP"): ("Pyongsan", "平山"),
    ("Shache", "CN"): ("Yarkant", "莎车"),
    ("Sunshine Coast", "AU"): ("Sunshine Coast", "阳光海岸"),
    ("Tacuarembo", "UY"): ("Tacuarembó", "塔夸伦博"),
    ("Tampico", "MX"): ("Tampico", "坦皮科"),
    ("Tengchong", "CN"): ("Tengchong", "腾冲"),
    ("Tura", "RU"): ("Tura", "图拉"),
    ("Vallenar", "CL"): ("Vallenar", "巴耶纳尔"),
    ("Zvezdnyj", "RU"): ("Zvyozdny", "兹韦兹德内"),
}

# "莎车县" is found as "莎车". The app also finds it with the ending.
ENDINGS = re.compile("(?<=..)(?:街道|市|县|区|镇)$")
WHOLE = {"景德镇"}
LAND_WITH_ENDINGS = {"CN", "TW"}

# Smaller than another city with the same name in one of the two languages, but nearly everybody means these.
BEST_KNOWN = {
    ("Cadiz", "ES"), ("Dover", "GB"), ("Newcastle", "GB"), ("Pasadena", "US", "California"), ("Queenstown", "NZ"), ("Salamanca", "ES"),
    ("Santa Fe", "US"), ("St. Louis", "US"), ("Toledo", "ES"), ("Valencia", "ES"), ("Victoria", "CA"),
}

# Endings of English names that the source itself does not have in its own name: "Rafha governorate", "New York City".
ADDED = re.compile(r"[ -](?:city|county|governorate|municipality|region|town|township|district)$", re.IGNORECASE)
BELONGS = {"Quebec City", "Guatemala City"}
NEVER = re.compile("(?:governorate|County)$")

# Where Natural Earth has no code, or another one than GeoNames and with it the place search.
COUNTRIES = {"KOS": "XK", "CYN": "CY", "SOL": "SO"}
CRIMEA = {"Crimea", "Sevastopol"}

# In these countries, people always say the region.
LANDS_WITH_REGIONS = {"US", "CA", "AU"}
# Not those of China: all its cities have different Chinese names.
REGIONS = {
    "Alabama": "亚拉巴马州", "Alaska": "阿拉斯加州", "Arizona": "亚利桑那州", "Arkansas": "阿肯色州", "California": "加利福尼亚州", "Colorado": "科罗拉多州",
    "Connecticut": "康涅狄格州", "Delaware": "特拉华州", "District of Columbia": "哥伦比亚特区", "Florida": "佛罗里达州", "Georgia": "佐治亚州",
    "Hawaii": "夏威夷州", "Idaho": "爱达荷州", "Illinois": "伊利诺伊州", "Indiana": "印第安纳州", "Iowa": "艾奥瓦州", "Kansas": "堪萨斯州", "Kentucky": "肯塔基州",
    "Louisiana": "路易斯安那州", "Maine": "缅因州", "Maryland": "马里兰州", "Massachusetts": "马萨诸塞州", "Michigan": "密歇根州", "Minnesota": "明尼苏达州",
    "Mississippi": "密西西比州", "Missouri": "密苏里州", "Montana": "蒙大拿州", "Nebraska": "内布拉斯加州", "Nevada": "内华达州", "New Hampshire": "新罕布什尔州",
    "New Jersey": "新泽西州", "New Mexico": "新墨西哥州", "New York": "纽约州", "North Carolina": "北卡罗来纳州", "North Dakota": "北达科他州", "Ohio": "俄亥俄州",
    "Oklahoma": "俄克拉何马州", "Oregon": "俄勒冈州", "Pennsylvania": "宾夕法尼亚州", "Rhode Island": "罗得岛州", "South Carolina": "南卡罗来纳州",
    "South Dakota": "南达科他州", "Tennessee": "田纳西州", "Texas": "得克萨斯州", "Utah": "犹他州", "Vermont": "佛蒙特州", "Virginia": "弗吉尼亚州",
    "Washington": "华盛顿州", "West Virginia": "西弗吉尼亚州", "Wisconsin": "威斯康星州", "Wyoming": "怀俄明州",
    "Alberta": "艾伯塔省", "British Columbia": "不列颠哥伦比亚省", "Manitoba": "马尼托巴省", "New Brunswick": "新不伦瑞克省",
    "Newfoundland and Labrador": "纽芬兰与拉布拉多省", "Northwest Territories": "西北地区", "Nova Scotia": "新斯科舍省", "Nunavut": "努纳武特地区",
    "Ontario": "安大略省", "Prince Edward Island": "爱德华王子岛省", "Quebec": "魁北克省", "Saskatchewan": "萨斯喀彻温省", "Yukon": "育空地区",
    "Australian Capital Territory": "澳大利亚首都领地", "New South Wales": "新南威尔士州", "Northern Territory": "北领地", "Queensland": "昆士兰州",
    "South Australia": "南澳大利亚州", "Tasmania": "塔斯马尼亚州", "Victoria": "维多利亚州", "Western Australia": "西澳大利亚州",
    "Bihar": "比哈尔邦", "Buenos Aires": "布宜诺斯艾利斯省", "Corrientes": "科连特斯省", "Eastern Cape": "东开普省", "Kaliningrad": "加里宁格勒州",
    "Kaluga": "卡卢加州", "Kirov": "基洛夫州", "Maharashtra": "马哈拉施特拉邦", "Mpumalanga": "姆普马兰加省", "Nayarit": "纳亚里特州", "Paraná": "巴拉那州",
    "Tocantins": "托坎廷斯州", "Veracruz": "韦拉克鲁斯州",
}
ENGLISH_REGIONS = {"Ciudad de Buenos Aires": "Buenos Aires", "Nei Mongol": "Inner Mongolia", "Québec": "Quebec"}
LEFT_OUT = {"Historic place", "Meteorological Station"}
# Villages that have the name and the inhabitants of a large city.
WRONG = {("Mazatlan", "Sonora"), ("Nakhodka", "Yamal-Nenets")}
# A place with the same name can be the same city, even when its position in one of the sources is not very good.
NEAR_KM = 25
SAME_NAME_KM = 50

# The English name has its own column, and the Chinese one as well. The app writes traditional letters in simplified ones itself.
FOUND_ANYWAY = {"en", "zh"}
IN_BRACKETS = re.compile(r"\(.*?\)")


def fold(name):
    """For comparing: small letters without accents, everything else left out."""
    letters = unicodedata.normalize("NFD", name.casefold())
    return "".join(letter for letter in letters if letter.isalnum())


def distance_km(a, b):
    north = math.radians(a["latitude"] - b["latitude"])
    east = math.radians((a["longitude"] - b["longitude"] + 180) % 360 - 180) * math.cos(math.radians((a["latitude"] + b["latitude"]) / 2))
    return 6371 * math.hypot(north, east)


def city(row):
    """One entry of the source in the form of the app."""
    country = "UA" if row["ADM1NAME"] in CRIMEA else COUNTRIES.get(row["ADM0_A3"], row["ISO_A2"])
    local = " ".join(row["NAME"].split())
    english = " ".join(row["NAME_EN"].split())
    chinese = row["NAME_ZH"].translate(str.maketrans(TRADITIONAL, SIMPLIFIED))
    short = ADDED.sub("", english)
    if (fold(short) == fold(local) or NEVER.search(english)) and english not in BELONGS:
        english = short
    chinese = re.sub(r"\s*[-－—–]\s*", "-", re.sub("[（(].*", "", chinese))
    if country in LAND_WITH_ENDINGS and chinese not in WHOLE:
        chinese = ENDINGS.sub("", chinese)
    region = row["ADM1NAME"] or ""
    key = (row["NAMEASCII"], country)
    if key + (region,) in CHINESE or key + (region,) in BEST_KNOWN:
        key += (region,)
    chinese = CHINESE.get(key, chinese)
    english, chinese = BOTH.get(key, (english, chinese))
    return {
        "number": max(row["GEONAMESID"] or 0, 0),
        "english": english,
        "local": "" if fold(local) in fold(english) else local,
        "chinese": chinese,
        "country": country,
        "region": "" if "?" in region else ENGLISH_REGIONS.get(region, region),
        "latitude": row["LATITUDE"],
        "longitude": row["LONGITUDE"],
        "people": row["POP_MAX"],
        "key": key,
        "names": {fold(name) for name in [english, local, row["NAMEASCII"]] + ([] if key in BOTH else [row["NAME_EN"]])},
    }


def places_of(cities, lines):
    """All places at GeoNames that have a name or the number of one of the cities. They can be found by both."""
    wanted = {name for one in cities for name in one["names"]} | {one["number"] for one in cities}
    found = {}
    for line in lines:
        column = line.rstrip("\n").split("\t")
        place = {
            "number": int(column[0]), "name": fold(column[1]), "latitude": float(column[4]), "longitude": float(column[5]), "country": column[8],
            "people": int(column[14]),
        }
        for key in ({fold(name) for name in [column[1], column[2], *column[3].split(",")]} | {place["number"]}) & wanted:
            found.setdefault(key, []).append(place)
    return found


def located(one, places):
    """The city with its number, country and position at GeoNames. The source has the numbers of namesakes on other continents, small
    towns at a wrong position, and villages with the number of people of a large city: what is not at GeoNames goes to the end of the list."""
    def is_same(place):
        has_name, distance = place["name"] in one["names"], distance_km(one, place)
        if place["number"] == one["number"] and place["country"] == one["country"] and has_name:
            return True
        return distance < (SAME_NAME_KM if has_name else NEAR_KM)

    def likeness(place):
        names = (place["name"] in one["names"]) + (place["people"] > 0)
        return place["country"] == one["country"], names, place["number"] == one["number"], place["people"]

    same = [place for key in [*one["names"], one["number"]] for place in places.get(key, []) if is_same(place)]
    if not same:
        return {**one, "number": 0, "people": 0, "size": 0}
    best = max(same, key=likeness)
    # The source counts everybody around, GeoNames only the city itself. Each of them has mistakes, so both have a say. For one, Oakland has the
    # people of the whole bay, and is larger than Auckland. The list of GeoNames begins at 500 people.
    size = math.sqrt(one["people"] * max(best["people"], 500))
    return {**one, "size": size, **{key: best[key] for key in ("number", "country", "latitude", "longitude")}}


def without_doubles(cities):
    """The source has some cities twice, and some large ones once more at a wrong place in another part of the country. The larger one stays."""
    kept, names = [], {}
    for one in sorted(cities, key=lambda one: (-one["people"], one["number"] == 0, one["english"])):
        others = names.setdefault((fold(one["english"]), one["country"]), [])
        if any(one["number"] in (0, other["number"]) or distance_km(one, other) < NEAR_KM for other in others):
            continue
        others.append(one)
        kept.append(one)
    for one in kept:
        if one["country"] not in LANDS_WITH_REGIONS and len(names[(fold(one["english"]), one["country"])]) == 1:
            one["region"] = ""
    return kept


def in_order(cities):
    """The largest one first. A city that is better known than larger ones with its name comes right before them."""
    largest = {}
    for one in cities:
        for name in (one["english"], one["chinese"]):
            largest[fold(name)] = max(largest.get(fold(name), 0), one["size"])

    def place(one):
        is_known = one["key"] in BEST_KNOWN
        size = max(largest[fold(name)] for name in (one["english"], one["chinese"])) if is_known else one["size"]
        return -size, not is_known, -one["people"], one["english"]

    return sorted(cities, key=place)


def languages_of(lines):
    """The languages of every country, the most important one first."""
    columns = [one.rstrip("\n").split("\t") for one in lines if not one.startswith("#")]
    return {column[0]: [language.split("-")[0] for language in column[15].split(",") if language] for column in columns}


def names_of(cities, lines):
    """What people call the cities today: by the number of the city, the languages and the names."""
    wanted, found = {str(one["number"]) for one in cities if one["number"]}, {}
    for one in lines:
        _, number, language, name, _, _, is_colloquial, is_historic = one.rstrip("\n").split("\t")[:8]
        # "Frankfurt/Main" and "Washington, D.C." are other ways to write a name that is there as well.
        name = " ".join(IN_BRACKETS.sub("", name).split())
        if number in wanted and not is_colloquial and not is_historic and not set(name) & set("(),;/|"):
            found.setdefault(int(number), []).append((language.split("-")[0], name))
    return found


def with_names(cities, names, languages):
    """Every city with its names in the languages of its country, so that Munich is also found as "München".

    A city must not lose its own name to a larger one that is only called so by a few people in its country. In the USA, some say San Luis to
    St. Louis, but San Luis is in Argentina. The most important language of a country counts more: Roma is in Italy, and not in Australia."""
    def first(country):
        return (languages.get(country) or [""])[0]

    own, chinese = {}, {}
    for one in cities:
        important = [name for language, name in names.get(one["number"], []) if language == first(one["country"])]
        for name in [one["english"], one["local"], *important]:
            own.setdefault(fold(name), set()).add(id(one))
        chinese.setdefault(fold(one["chinese"]), set()).add(id(one))

    def others(one):
        known, result = {fold(one["english"]), fold(one["chinese"])}, []
        spoken = languages.get(one["country"], [])
        candidates = [("", one["local"])] + [(language, name) for language, name in names.get(one["number"], []) if language in spoken]
        for language, name in candidates:
            key = fold(name)
            # The search begins with two letters, or with one Chinese character.
            if not key or (len(key) == 1 and not "\u4e00" <= key <= "\u9fff") or key in known or language in FOUND_ANYWAY:
                continue
            is_side = language not in ("", first(one["country"]))
            if chinese.get(key, set()) - {id(one)} or (is_side and own.get(key, set()) - {id(one)}):
                continue
            known.add(key)
            result.append(name)
        return result

    return [{**one, "others": others(one)} for one in cities]


def line(one):
    decimals = 4 if one["country"] == "FR" else 2
    columns = [
        str(one["number"] or ""), one["english"], "|".join(one["others"]), one["chinese"], one["country"],
        one["region"], "" if one["country"] == "CN" or not one["region"] else REGIONS[one["region"]],
        "%.*f" % (decimals, one["latitude"]), "%.*f" % (decimals, one["longitude"]),
    ]
    if any("\t" in column or "\n" in column for column in columns) or any("|" in name for name in one["others"]):
        raise ValueError("a tab, a new line or a | in %r" % columns)
    return "\t".join(columns)


def build(source, geonames, names, countries):
    """All lines of the list. Every correction has to be of use, otherwise the source has changed and somebody has to look at it."""
    rows = [feature["properties"] for feature in source["features"]]
    cities = [city(row) for row in rows if row["FEATURECLA"] not in LEFT_OUT and (row["NAMEASCII"], row["ADM1NAME"]) not in WRONG]
    unused = (CHINESE.keys() | BOTH.keys() | BEST_KNOWN) - {one["key"] for one in cities}
    if unused:
        raise ValueError("corrections without a city: %s" % sorted(unused))
    places = places_of(cities, geonames)
    cities = in_order(without_doubles([located(one, places) for one in cities]))
    return [line(one) for one in with_names(cities, names_of(cities, names), languages_of(countries))]


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("source", type=Path)
    parser.add_argument("geonames", type=Path)
    parser.add_argument("names", type=Path)
    parser.add_argument("countries", type=Path)
    parser.add_argument("result", type=Path)
    arguments = parser.parse_args()
    with arguments.geonames.open(encoding="utf-8") as geonames, arguments.countries.open(encoding="utf-8") as countries, \
            zipfile.ZipFile(arguments.names) as archive, archive.open("alternateNamesV2.txt") as names:
        lines = build(json.loads(arguments.source.read_text(encoding="utf-8")), geonames, TextIOWrapper(names, encoding="utf-8"), countries)
    arguments.result.parent.mkdir(parents=True, exist_ok=True)
    arguments.result.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print("%d cities, %d bytes" % (len(lines), arguments.result.stat().st_size))


if __name__ == "__main__":
    main()
