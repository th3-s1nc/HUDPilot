import os, re, unittest

HTML = os.path.join(os.path.dirname(__file__), "..", "updater", "static", "index.html")


class AnsichtenTest(unittest.TestCase):
    """Update-Karte der Übersicht: drei Ansichten A/B/C mit Umschalter, gemerkt im Browser."""

    @classmethod
    def setUpClass(cls):
        cls.h = open(HTML, encoding="utf-8").read()

    def test_umschalter_vorhanden(self):
        for v in "ABC":
            self.assertIn('data-v="%s"' % v, self.h)

    def test_wahl_wird_gemerkt_und_geprueft(self):
        self.assertIn('localStorage.getItem("hpvar")', self.h)
        self.assertIn('localStorage.setItem("hpvar"', self.h)
        self.assertIn('/^[ABC]$/.test(VAR)', self.h)   # kaputter gespeicherter Wert fällt auf B zurück

    def test_alle_varianten_gebaut(self):
        self.assertIn('VAR=="A"', self.h)
        self.assertIn('VAR=="C"', self.h)
        self.assertIn('class="tl"', self.h)   # B: Zeitleiste

    def test_laufanzeige_ist_fuer_alle_gleich(self):
        # Der Lauf-Zweig steht vor der Variantenwahl
        self.assertLess(self.h.index('if(s.state=="running")'), self.h.index('VAR=="A"'))


if __name__ == "__main__":
    unittest.main()
