"""Verbindungsabbrüche: nur eine Kurzzeile im Protokoll, kein Traceback; echte Fehler bleiben sichtbar."""
import io, os, socket, struct, sys, tempfile, threading, time, unittest, contextlib
from http.server import BaseHTTPRequestHandler
TMPD = tempfile.mkdtemp()
os.environ["DATA_DIR"] = TMPD
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "updater"))
import update as U


class Abbruch(unittest.TestCase):
    def setUp(self):
        self._cats = U.CFG.get("log_cats"); U.CFG["log_cats"] = ["handy"]
        U._DISC_LOG.clear(); self._n = len(U.LOG)
        self._orig = BaseHTTPRequestHandler.handle_one_request
    def tearDown(self):
        BaseHTTPRequestHandler.handle_one_request = self._orig
        U.CFG["log_cats"] = self._cats if self._cats is not None else []

    def _handler(self, exc):
        def boom(self_): raise exc
        BaseHTTPRequestHandler.handle_one_request = boom
        h = object.__new__(U.H); h.path = "/api/ride/gpx?id=5"; h.close_connection = False
        return h

    def test_alle_drei_abbrueche_werden_still_abgefangen(self):
        for exc in (BrokenPipeError(32, "Broken pipe"), ConnectionResetError(104, "x"), ConnectionAbortedError(103, "x")):
            U._DISC_LOG.clear(); h = self._handler(exc)
            h.handle_one_request()                       # darf nichts werfen
            self.assertTrue(h.close_connection)
        zeilen = [l for l in list(U.LOG)[self._n:] if "getrennt" in l]
        self.assertEqual(len(zeilen), 3)
        self.assertIn("Client hat Verbindung getrennt (/api/ride/gpx)", zeilen[0])   # Pfad ohne Abfrage

    def test_kurzzeile_ohne_fehlerwoerter(self):
        self._handler(BrokenPipeError()).handle_one_request()
        z = [l for l in list(U.LOG)[self._n:] if "getrennt" in l][0].lower()
        for w in ("fehler", "error", "traceback", "broken"): self.assertNotIn(w, z)

    def test_viele_abbrueche_desselben_pfads_fluten_das_protokoll_nicht(self):
        for _ in range(20): self._handler(BrokenPipeError()).handle_one_request()
        self.assertEqual(len([l for l in list(U.LOG)[self._n:] if "getrennt" in l]), 1)

    def test_echte_fehler_werden_nicht_verschluckt(self):
        h = self._handler(ValueError("echt"))
        with self.assertRaises(ValueError): h.handle_one_request()

    def test_server_handle_error_still_bei_abbruch_und_laut_bei_echtem_fehler(self):
        srv = object.__new__(U.Srv)
        err = io.StringIO()
        with contextlib.redirect_stderr(err):
            try: raise BrokenPipeError(32, "Broken pipe")
            except BrokenPipeError: srv.handle_error(None, ("1.2.3.4", 1))
        self.assertEqual(err.getvalue(), "")
        err = io.StringIO()
        with contextlib.redirect_stderr(err):
            try: raise RuntimeError("wirklich kaputt")
            except RuntimeError: srv.handle_error(None, ("1.2.3.4", 1))
        self.assertIn("Traceback", err.getvalue()); self.assertIn("wirklich kaputt", err.getvalue())

    def test_echter_server_client_reisst_verbindung_ab(self):
        """Ein Client schickt eine Anfrage und trennt hart (RST), während der Server antwortet: kein Traceback."""
        srv = U.Srv(("127.0.0.1", 0), U.H); port = srv.server_address[1]
        t = threading.Thread(target=srv.serve_forever, daemon=True); t.start()
        err = io.StringIO()
        try:
            with contextlib.redirect_stderr(err):
                for _ in range(15):
                    s = socket.create_connection(("127.0.0.1", port))
                    s.setsockopt(socket.SOL_SOCKET, socket.SO_LINGER, struct.pack("ii", 1, 0))
                    s.sendall(b"GET /logo.png HTTP/1.1\r\nHost: x\r\n\r\n"); s.close()
                time.sleep(0.6)
        finally:
            srv.shutdown(); srv.server_close()
        self.assertNotIn("Traceback", err.getvalue()); self.assertNotIn("BrokenPipe", err.getvalue())


if __name__ == "__main__": unittest.main()
