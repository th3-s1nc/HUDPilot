"""Blitzer-Weg /api/blitzer: von außen nur mit Profil, /cameras.csv bleibt von außen gesperrt, Stand-Abfrage, Anmelde-Sperre."""
import gzip, json, os, sys, tempfile, threading, unittest, urllib.request, urllib.error

TMPD = tempfile.mkdtemp()
os.environ["DATA_DIR"] = TMPD
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "updater"))
import update as U

CSV = "name,lat,lon\nA,48.1,11.5\nB,48.2,11.6\n"


class BlitzerWeg(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        os.makedirs(U.PUB, exist_ok=True); cls.cp = f"{U.PUB}/cameras.csv"
        open(cls.cp, "w", encoding="utf-8").write(CSV); os.utime(cls.cp, (1_800_000_000, 1_800_000_000))
        U.PST["profiles"].clear(); U.PST["profiles"]["Anna"] = {"slug": "anna"}
        U.code_set(U.PST["profiles"]["Anna"], "GEHEIM12", True)
        cls._npm = U.NPM_IPS; U.NPM_IPS = ("127.0.0.1",)          # Anfragen vom Test gelten wie von außen (über den Proxy)
        cls.srv = U.Srv(("127.0.0.1", 0), U.H); cls.port = cls.srv.server_address[1]
        threading.Thread(target=cls.srv.serve_forever, daemon=True).start()
    @classmethod
    def tearDownClass(cls):
        cls.srv.shutdown(); cls.srv.server_close(); U.NPM_IPS = cls._npm   # Zustand zurücksetzen, damit andere Tests nicht als "extern" gelten
        U.PST["profiles"].clear(); U.VERIFIED.clear(); U.FAILS.clear()
    def setUp(self): U.FAILS.clear(); U.VERIFIED.clear(); U.CFG["extern_karten"] = False; U.CFG["sperre_aus_bis"] = 0

    def get(self, path, headers=None):
        req = urllib.request.Request(f"http://127.0.0.1:{self.port}{path}", headers=headers or {})
        try:
            r = urllib.request.urlopen(req, timeout=5); return r.status, r.read(), r.headers
        except urllib.error.HTTPError as e: return e.code, e.read(), e.headers
    ok = {"X-Profile": "Anna", "X-Code": "GEHEIM12"}

    def test_ohne_anmeldung_von_aussen_nichts(self):
        c, b, _ = self.get("/api/blitzer", {"X-Forwarded-For": "1.2.3.4"})
        self.assertEqual(c, 401); self.assertNotIn(b"48.1", b)

    def test_falsches_passwort_nichts(self):
        c, b, _ = self.get("/api/blitzer", {"X-Forwarded-For": "1.2.3.4", "X-Profile": "Anna", "X-Code": "falsch"})
        self.assertEqual(c, 401); self.assertNotIn(b"48.1", b)

    def test_unbekanntes_profil_nichts(self):
        c, b, _ = self.get("/api/blitzer", {"X-Forwarded-For": "1.2.3.4", "X-Profile": "Bob", "X-Code": "GEHEIM12"})
        self.assertEqual(c, 401)

    def test_mit_richtigem_profil_kommt_die_liste(self):
        c, b, h = self.get("/api/blitzer", {"X-Forwarded-For": "1.2.3.4", **self.ok})
        self.assertEqual(c, 200); self.assertEqual(b.decode(), CSV); self.assertEqual(h["X-Stand"], "1800000000")
        self.assertIn("text/csv", h["Content-Type"])

    def test_gzip(self):
        c, b, h = self.get("/api/blitzer", {"X-Forwarded-For": "1.2.3.4", "Accept-Encoding": "gzip", **self.ok})
        self.assertEqual(c, 200); self.assertEqual(h["Content-Encoding"], "gzip"); self.assertEqual(gzip.decompress(b).decode(), CSV)

    def test_aktuell_wird_nicht_nochmal_geschickt(self):
        c, b, _ = self.get("/api/blitzer?stand=1800000000", {"X-Forwarded-For": "1.2.3.4", **self.ok})
        j = json.loads(b); self.assertEqual(c, 200); self.assertEqual(j, {"stand": 1800000000, "neu": False})
        c, b, _ = self.get("/api/blitzer?stand=1700000000", {"X-Forwarded-For": "1.2.3.4", **self.ok})
        self.assertEqual(b.decode(), CSV)                      # älterer Stand -> Liste kommt
        c, b, _ = self.get("/api/blitzer?stand=abc", {"X-Forwarded-For": "1.2.3.4", **self.ok})
        self.assertEqual(b.decode(), CSV)                      # Unsinn im Parameter -> wie ohne Stand

    def test_cameras_csv_bleibt_von_aussen_gesperrt_auch_mit_profil(self):
        c, b, _ = self.get("/cameras.csv", {"X-Forwarded-For": "1.2.3.4", **self.ok})
        self.assertEqual(c, 403); self.assertNotIn(b"48.1", b)
        c, b, _ = self.get("/manifest.json", {"X-Forwarded-For": "1.2.3.4", **self.ok}); self.assertEqual(c, 403)

    def test_ueber_den_proxy_zaehlt_als_extern_auch_ohne_kopf(self):
        c, _, _ = self.get("/api/blitzer"); self.assertEqual(c, 401)   # kommt von NPM_IPS -> extern, ohne Profil nichts

    def test_viele_falsche_anmeldungen_sperren(self):
        for _ in range(6): self.get("/api/blitzer", {"X-Forwarded-For": "5.6.7.8", "X-Profile": "Anna", "X-Code": "nein"})
        c, b, _ = self.get("/api/blitzer", {"X-Forwarded-For": "5.6.7.8", **self.ok})
        self.assertEqual(c, 429); self.assertNotIn(b"48.1", b)   # auch mit richtigem Passwort: gesperrt

    def test_ohne_liste_leer_aber_nur_mit_profil(self):
        os.rename(self.cp, self.cp + ".weg")
        try:
            c, b, _ = self.get("/api/blitzer", {"X-Forwarded-For": "1.2.3.4"}); self.assertEqual(c, 401)
            c, b, _ = self.get("/api/blitzer", {"X-Forwarded-For": "1.2.3.4", **self.ok}); self.assertEqual(json.loads(b)["leer"], True)
        finally: os.rename(self.cp + ".weg", self.cp)


if __name__ == "__main__": unittest.main()
