"""Profile: Kraftfahrstrassen (motorroad=yes) zaehlen nicht als Autobahn."""
import glob
import os
import unittest

PROFILE = os.path.join(os.path.dirname(__file__), "..", "updater", "brouter-profiles", "*.brf")


class AutobahnTest(unittest.TestCase):
    def test_nur_echte_autobahn(self):
        files = glob.glob(PROFILE)
        self.assertGreaterEqual(len(files), 7)
        for f in files:
            lines = [l.strip() for l in open(f, encoding="utf-8") if l.startswith("assign ismotorway")]
            self.assertEqual(lines, ["assign ismotorway = highway=motorway|motorway_link"], os.path.basename(f))

    def test_motorroad_nirgends_in_regeln(self):
        for f in glob.glob(PROFILE):
            for l in open(f, encoding="utf-8"):
                if l.lstrip().startswith("#"):
                    continue
                self.assertNotIn("motorroad", l, os.path.basename(f))


if __name__ == "__main__":
    unittest.main()
