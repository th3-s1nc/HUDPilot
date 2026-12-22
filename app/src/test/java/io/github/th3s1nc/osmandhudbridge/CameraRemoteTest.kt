package io.github.th3s1nc.osmandhudbridge

import io.github.th3s1nc.osmandhudbridge.pilot.RegionLogic
import io.github.th3s1nc.osmandhudbridge.pilot.RegionLogic.CamPlan
import io.github.th3s1nc.osmandhudbridge.pilot.RegionLogic.CamState as S
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Blitzerliste vom Server auch unterwegs: wann geholt wird, wann nicht, und dass Zugangsdaten nur verschlüsselt rausgehen. */
class CameraRemoteTest {
    private val now = 1_800_000_000_000L
    private val https = "https://navi.example.de"

    @Test fun eigenesNetzIstLokal() {
        for (u in listOf("http://192.168.200.225", "http://10.0.0.5", "http://172.16.1.1", "http://172.31.255.1", "http://127.0.0.1",
            "http://169.254.1.1", "http://localhost:8085", "http://nas", "http://hud.local", "http://box.fritz.box", "http://srv.lan"))
            assertTrue(u, RegionLogic.isLocalHost(u))
    }

    @Test fun oeffentlichesIstNichtLokal() {
        for (u in listOf("http://navi.example.de", "http://8.8.8.8", "http://172.32.0.1", "http://172.15.0.1", "http://193.168.1.1",
            "http://192.169.1.1", "http://1.2.3.4", "http://example.com:8080", "", "kaputt"))
            assertFalse(u, RegionLogic.isLocalHost(u))
    }

    @Test fun httpsGehtImmer() {
        assertEquals(CamPlan.GO, RegionLogic.cameraPlan(https, true, 0L, now))
        assertEquals(CamPlan.GO, RegionLogic.cameraPlan("HTTPS://Navi.example.de", true, 0L, now))
    }

    @Test fun httpNurImEigenenNetz() {
        assertEquals(CamPlan.GO, RegionLogic.cameraPlan("http://192.168.200.225", true, 0L, now))
        assertEquals(CamPlan.NEEDS_HTTPS, RegionLogic.cameraPlan("http://navi.example.de", true, 0L, now))
        assertEquals(CamPlan.NEEDS_HTTPS, RegionLogic.cameraPlan("http://1.2.3.4", true, 0L, now))
        assertEquals(CamPlan.NEEDS_HTTPS, RegionLogic.cameraPlan("http://navi.example.de", true, 0L, now, force = true))   // auch erzwungen nie unverschlüsselt nach außen
    }

    @Test fun ohneAdresseOderProfilNichts() {
        assertEquals(CamPlan.NO_URL, RegionLogic.cameraPlan("", true, 0L, now))
        assertEquals(CamPlan.NO_PROFILE, RegionLogic.cameraPlan(https, false, 0L, now))
    }

    @Test fun hoechstensAlleSechsStunden() {
        assertEquals(CamPlan.TOO_SOON, RegionLogic.cameraPlan(https, true, now - 3600_000L, now))
        assertEquals(CamPlan.TOO_SOON, RegionLogic.cameraPlan(https, true, now - RegionLogic.CAM_CHECK_MS + 1, now))
        assertEquals(CamPlan.GO, RegionLogic.cameraPlan(https, true, now - RegionLogic.CAM_CHECK_MS, now))
        assertEquals(CamPlan.GO, RegionLogic.cameraPlan(https, true, now - 3600_000L, now, force = true))
    }

    @Test fun uhrSprungRueckwaertsBlockiertNicht() {
        assertEquals(CamPlan.GO, RegionLogic.cameraPlan(https, true, now + 5 * 3600_000L, now))   // gemerkte Zeit liegt in der Zukunft: trotzdem prüfen
    }

    @Test fun nachFehlerInViertelstundeWiederVersuchen() {
        val last = RegionLogic.cameraCheckAfterFailure(now)
        assertEquals(CamPlan.TOO_SOON, RegionLogic.cameraPlan(https, true, last, now + 10 * 60_000L))
        assertEquals(CamPlan.GO, RegionLogic.cameraPlan(https, true, last, now + RegionLogic.CAM_RETRY_MS))
    }

    @Test fun eigeneListeBleibtUnangetastet() {
        assertTrue(RegionLogic.cameraMayReplace(listExists = false, ownImportFiles = 0, serverStandMs = 0L))   // noch keine Liste: holen
        assertTrue(RegionLogic.cameraMayReplace(listExists = true, ownImportFiles = 0, serverStandMs = now))   // war schon vom Server: aktualisieren
        assertFalse(RegionLogic.cameraMayReplace(listExists = true, ownImportFiles = 2, serverStandMs = now))  // selbst importiert: nicht ersetzen
        assertFalse(RegionLogic.cameraMayReplace(listExists = true, ownImportFiles = 0, serverStandMs = 0L))   // Liste da, Herkunft unbekannt: nicht ersetzen
    }

    @Test fun statusZeileBlitzer() {
        assertEquals(S.SERVER, RegionLogic.cameraState(5230, 0, hasUrl = true, hasProfile = true))
        assertEquals(S.IMPORTED, RegionLogic.cameraState(5230, 2, hasUrl = true, hasProfile = true))
        assertEquals(S.IMPORTED, RegionLogic.cameraState(100, 1, hasUrl = false, hasProfile = false))
        assertEquals(S.NO_URL, RegionLogic.cameraState(0, 0, hasUrl = false, hasProfile = false))
        assertEquals(S.NO_PROFILE, RegionLogic.cameraState(0, 0, hasUrl = true, hasProfile = false))
        assertEquals(S.EMPTY, RegionLogic.cameraState(0, 0, hasUrl = true, hasProfile = true))
    }
}
