"""The launcher icon: tools/icon/build.py, and the drawables that it has made."""
import math
import re
import unittest
from xml.etree import ElementTree

from icon import build

ANDROID = "{http://schemas.android.com/apk/res/android}"
SAFE = 33


class IconTest(unittest.TestCase):
    def test_the_drawables_of_the_app_are_what_the_script_makes(self):
        for name, text in build.drawables().items():
            self.assertEqual(text, (build.RES / ("drawable/ic_launcher_%s.xml" % name)).read_text(), name)

    def test_every_colour_is_a_token(self):
        tokens = (build.RES / "values/theme_tokens.xml").read_text()
        for text in build.drawables().values():
            self.assertEqual([], re.findall(r'olor="#', text))
            for name in re.findall(r'"@color/(\w+)"', text):
                self.assertIn('name="%s"' % name, tokens)

    def test_no_launcher_cuts_anything(self):
        def reach(x, y, more):
            return math.hypot(x - 54, y - 54) + more
        self.assertLessEqual(reach(*build.SUN), SAFE)
        for circle in build.CIRCLES:
            self.assertLessEqual(reach(*circle), SAFE)
        for x, y in build.DROPS:
            for end in ((x, y), (x + build.DROP[0], y + build.DROP[1])):
                self.assertLessEqual(reach(*end, build.DROP_WIDTH / 2), SAFE)
        for flake in build.FLAKES:
            self.assertLessEqual(reach(*flake, build.FLAKE + build.FLAKE_WIDTH / 2), SAFE)

    def test_the_icon_of_one_colour_has_the_same_parts_without_the_glow(self):
        whole, plain = (ElementTree.fromstring(build.drawables()[name]) for name in ("foreground", "monochrome"))
        paths = [[path.get(ANDROID + "pathData") for path in icon] for icon in (whole, plain)]
        # The cloud, the rain and the snow. The sun has a gap towards the cloud.
        self.assertEqual(paths[0][2:], paths[1][1:])
        self.assertNotIn(paths[1][0], paths[0])


if __name__ == "__main__":
    unittest.main()
