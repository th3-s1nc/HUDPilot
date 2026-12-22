"""ALARM-Marke fürs Docker-Log (Tower Control) und Wiederholversuch beim Karten-Download."""
import os, sys, tempfile, unittest
TMPD = tempfile.mkdtemp()
os.environ["DATA_DIR"] = TMPD
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "updater"))
import update as U


def neu(n):
    return [l for l in list(U.LOG)[n:]]


class AlarmZeile(unittest.TestCase):
    def setUp(self):
        U._ALARM_LAST.clear(); self._n = len(U.LOG)

    def test_eine_zeile_mit_marke_und_zeitstempel(self):
        U.alarm("x", "Update mit Fehlern:\n1 von 4 Regionen")
        z = neu(self._n)
        self.assertEqual(len(z), 1)
        self.assertRegex(z[0], r"^\d{4}-\d\d-\d\d \d\d:\d\d:\d\d ALARM Update mit Fehlern: 1 von 4 Regionen$")
        self.assertNotIn("\n", z[0])

    def test_lange_texte_werden_gekuerzt(self):
        U.alarm("x", "a" * 1000)
        self.assertLess(len(neu(self._n)[0]), 340)

    def test_sperrzeit_je_art(self):
        self.assertTrue(U.alarm("platte", "voll", cool=3600))
        self.assertFalse(U.alarm("platte", "voll", cool=3600))        # gleiche Art, zu früh
        self.assertTrue(U.alarm("brouter", "weg", cool=3600))         # andere Art
        self.assertTrue(U.alarm("lauf", "a")); self.assertTrue(U.alarm("lauf", "b"))   # ohne Sperrzeit immer
        self.assertEqual(len([l for l in neu(self._n) if "ALARM" in l]), 4)

    def test_lauftext_nennt_hoechstens_zwei_regionen(self):
        U.BYID.update({"at": {"name": "Österreich"}, "de": {"name": "Bayern"}, "it": {"name": "Südtirol"}})
        t = U.alarm_text_lauf({"at": "pmtiles extract Fehler 1: x", "de": "POI: y", "it": "z"}, 4, "1 Std")
        self.assertIn("3 von 4 Regionen", t); self.assertIn("Österreich:", t); self.assertIn("Bayern:", t)
        self.assertNotIn("Südtirol", t); self.assertIn(" …)", t)
        self.assertIn("Allgemein:", U.alarm_text_lauf({"_": "Weltkarte weg"}, 1, "1 Min"))


class Notizen(unittest.TestCase):
    def setUp(self):
        U._ALARM_LAST.clear(); self._n = len(U.LOG)

    def test_wichtige_arten_loesen_alarm_aus_auch_wenn_app_meldung_aus_ist(self):
        U.NOTES.d["on"]["platte"] = False
        U.NOTES.add("platte", "Die Festplatte ist zu über 90 % voll.", cool=3600)
        self.assertEqual(len([l for l in neu(self._n) if " ALARM " in l]), 1)
        U.NOTES.d["on"].pop("platte", None)

    def test_andere_arten_loesen_keinen_alarm_aus(self):
        for typ in ("start", "scdb", "profil", "version", "lauf_ok", "lauf_fehler", "test"):
            U.NOTES.add(typ, "egal")
        self.assertEqual([l for l in neu(self._n) if " ALARM " in l], [])


class Wiederholung(unittest.TestCase):
    def setUp(self):
        U._ALARM_LAST.clear(); self._n = len(U.LOG)
        self._run, self._pause, self._stop = U.run_proc, U.EXTRACT_PAUSE, U.S["stop"]
        U.EXTRACT_PAUSE = 0; U.S["stop"] = False; self.calls = 0
    def tearDown(self):
        U.run_proc, U.EXTRACT_PAUSE, U.S["stop"] = self._run, self._pause, self._stop

    def _fake(self, ergebnisse):
        def f(cmd, env=None, on_line=None, tick=None):
            r = ergebnisse[min(self.calls, len(ergebnisse) - 1)]; self.calls += 1; return r
        U.run_proc = f

    def test_zweiter_versuch_klappt(self):
        self._fake([(1, ["stream error"]), (0, [])])
        U.extract("planet", os.path.join(TMPD, "t.pmtiles"), (1, 2, 3, 4), "Bayern")
        self.assertEqual(self.calls, 2)
        z = neu(self._n)
        self.assertEqual(len([l for l in z if "FEHLER Karte Bayern: Versuch 1 von 3" in l]), 1)
        self.assertEqual([l for l in z if " ALARM " in l], [])

    def test_dritter_fehlschlag_wirft_den_letzten_fehler(self):
        self._fake([(1, ["stream error"])])
        with self.assertRaises(RuntimeError) as cm:
            U.extract("planet", os.path.join(TMPD, "t.pmtiles"), (1, 2, 3, 4), "Bayern")
        self.assertEqual(self.calls, 3)
        self.assertIn("pmtiles extract Fehler 1", str(cm.exception))
        self.assertEqual(len([l for l in neu(self._n) if "Versuch" in l]), 2)   # nur die zwei Wiederholungen werden einzeln gemeldet

    def test_abbrechen_waehrend_der_pause(self):
        U.EXTRACT_PAUSE = 5; self._fake([(1, ["x"])])
        def stoppe(cmd, env=None, on_line=None, tick=None):
            self.calls += 1; U.S["stop"] = True; return (1, ["x"])
        U.run_proc = stoppe
        with self.assertRaises(U.Aborted):
            U.extract("planet", os.path.join(TMPD, "t.pmtiles"), (1, 2, 3, 4), "Bayern")
        self.assertEqual(self.calls, 1)


class Laufende(unittest.TestCase):
    """Ein Lauf mit Fehler endet mit genau einer ALARM-Zeile; ein sauberer Lauf mit keiner."""
    def setUp(self):
        U._ALARM_LAST.clear(); self._n = len(U.LOG)
        U.BYID["zz"] = {"id": "zz", "name": "Testland", "bbox": [1, 2, 3, 4]}
        self._o = (U.build_pois, U.cleanup_tmp, U.write_manifest, U.save_state)
        U.cleanup_tmp = lambda: None; U.write_manifest = lambda: None; U.save_state = lambda **k: None
    def tearDown(self):
        U.build_pois, U.cleanup_tmp, U.write_manifest, U.save_state = self._o
        U.BYID.pop("zz", None)

    def test_fehler_gibt_genau_eine_alarmzeile(self):
        def kaputt(r): raise RuntimeError("Geofabrik nicht erreichbar")
        U.build_pois = kaputt
        U.run_once(["zz"], only="poi")
        a = [l for l in neu(self._n) if " ALARM " in l]
        self.assertEqual(len(a), 1)
        self.assertIn("Update mit Fehlern: 1 von 1 Regionen (Testland: POI: Geofabrik nicht erreichbar)", a[0])
        fertig = [l for l in neu(self._n) if "Fertig:" in l][0]
        self.assertNotIn("Fehler", fertig); self.assertIn("mit Problemen", fertig)

    def test_sauberer_lauf_ohne_alarm(self):
        U.build_pois = lambda r: None
        U.run_once(["zz"], only="poi")
        self.assertEqual([l for l in neu(self._n) if " ALARM " in l], [])


if __name__ == "__main__":
    unittest.main()
