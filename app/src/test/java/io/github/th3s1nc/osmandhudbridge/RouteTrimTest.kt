package io.github.th3s1nc.osmandhudbridge

import io.github.th3s1nc.osmandhudbridge.pilot.RoutePoint
import io.github.th3s1nc.osmandhudbridge.pilot.RouteTrim
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteTrimTest {
    private val pts = listOf(RoutePoint(48.0, 11.0, 0f), RoutePoint(48.0, 11.01, 0f), RoutePoint(48.0, 11.02, 0f))
    private val cum = intArrayOf(0, 1000, 2000)

    @Test fun amAnfangBleibtAllesStehen() = assertEquals(3, RouteTrim.remaining(pts, cum, 0).size)

    @Test fun mitteEinesAbschnittsSchneidetGenauAufDerRoute() {
        val r = RouteTrim.remaining(pts, cum, 1500)
        assertEquals(2, r.size)
        assertEquals(11.015, r[0].lon, 1e-9)
        assertEquals(11.02, r[1].lon, 1e-9)
    }

    @Test fun genauAufEinemPunkt() {
        val r = RouteTrim.remaining(pts, cum, 1000)
        assertEquals(11.01, r[0].lon, 1e-9)
        assertEquals(2, r.size)
    }

    @Test fun amZielBleibenZweiPunkte() {
        assertEquals(2, RouteTrim.remaining(pts, cum, 2000).size)
        assertEquals(2, RouteTrim.remaining(pts, cum, 5000).size)
    }

    @Test fun ungueltigeDatenLassenDieRouteUnveraendert() {
        assertTrue(RouteTrim.remaining(pts, intArrayOf(0, 1), 500) === pts)
    }
}
