package io.github.th3s1nc.osmandhudbridge

import io.github.th3s1nc.osmandhudbridge.pilot.Geo
import io.github.th3s1nc.osmandhudbridge.pilot.HintAudit
import io.github.th3s1nc.osmandhudbridge.pilot.PilotRoute
import io.github.th3s1nc.osmandhudbridge.pilot.RerouteLogic
import io.github.th3s1nc.osmandhudbridge.pilot.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Gerade Straße nach Norden auf Längengrad [lon], von [from] bis [to], Punkte alle 50 m. */
private fun straight(from: Double, to: Double, lon: Double): PilotRoute {
    val n = ((to - from) / 0.00045).toInt().coerceAtLeast(1)
    val lats = DoubleArray(n + 1) { from + (to - from) * it / n }
    return PilotRoute.build(lats, DoubleArray(lats.size) { lon }, FloatArray(lats.size), 1000, 0, IntArray(0), IntArray(0), IntArray(0), intArrayOf(0, lats.size - 1), BooleanArray(2))
}

/**
 * Das Straßennetz der Simulation: Die B20 liegt auf Längengrad 12.000 und ist für den Router gesperrt, solange "Autobahn meiden" an ist.
 * Daneben läuft eine erlaubte Nebenstraße auf 12.003 (etwa 220 m entfernt). Mit Meiden startet der Router auf der Nebenstraße,
 * ohne Meiden dort, wo man ist.
 */
private class Net(val dest: Double = 48.20) {
    var strictCalls = 0
    var relaxedCalls = 0
    val strict: (List<Waypoint>) -> PilotRoute? = { w -> strictCalls++; straight(w[0].lat, dest, 12.003) }
    val relaxed: (List<Waypoint>) -> PilotRoute? = { w -> relaxedCalls++; straight(w[0].lat, dest, w[0].lon) }
}

private fun wps(lat: Double, lon: Double, dest: Double = 48.20) = listOf(Waypoint(lat, lon, false, "Position"), Waypoint(dest, 12.0, false, "Ziel"))

class RerouteStartTest {
    private val old = straight(48.0, 48.2, 12.003)

    private fun run(net: Net, lat: Double, withRelaxed: Boolean, heading: Int? = 0): RerouteLogic.Result? =
        RerouteLogic.plan(old, 1000, lat, 12.0, heading, wps(lat, 12.0, net.dest), listOf(null, null),
            compute = net.strict, log = { _, _ -> }, computeRelaxed = if (withRelaxed) net.relaxed else null)

    @Test fun gesperrteStrasseStartetOhneMeidenNeuDortWoDuBist() {
        val net = Net()
        val r = run(net, 48.05, true)
        assertNotNull(r)
        assertTrue(r!!.relaxed)
        assertTrue(r.startM <= 5)
        assertTrue(r.how.contains("ohne Meiden"))
        assertEquals(1, net.strictCalls); assertEquals(1, net.relaxedCalls)
    }

    @Test fun startetDieRouteNahWirdNichtZweimalGerechnet() {
        val net = Net()
        val near: (List<Waypoint>) -> PilotRoute? = { w -> net.strictCalls++; straight(w[0].lat, net.dest, w[0].lon) }
        val r = RerouteLogic.plan(old, 1000, 48.05, 12.0, 0, wps(48.05, 12.0), listOf(null, null),
            compute = near, log = { _, _ -> }, computeRelaxed = net.relaxed)
        assertNotNull(r)
        assertFalse(r!!.relaxed)
        assertEquals(0, net.relaxedCalls)
    }

    @Test fun auchOhneMeidenKeinNaherStartDannBleibtDieErsteRoute() {
        val net = Net()
        val far: (List<Waypoint>) -> PilotRoute? = { w -> net.relaxedCalls++; straight(w[0].lat, net.dest, 12.004) }   // noch weiter weg
        val r = RerouteLogic.plan(old, 1000, 48.05, 12.0, 0, wps(48.05, 12.0), listOf(null, null),
            compute = net.strict, log = { _, _ -> }, computeRelaxed = far)
        assertNotNull(r)
        assertFalse(r!!.relaxed)
        assertTrue(r.startM > RerouteLogic.START_FAR_M)
    }

    @Test fun dieErleichterteRouteDarfDichNieUmdrehenLassen() {
        val net = Net()
        val back: (List<Waypoint>) -> PilotRoute? = { w -> net.relaxedCalls++; straight(w[0].lat, w[0].lat - 0.05, w[0].lon) }   // führt nach Süden
        val r = RerouteLogic.plan(old, 1000, 48.05, 12.0, 0, wps(48.05, 12.0), listOf(null, null),
            compute = net.strict, log = { _, _ -> }, computeRelaxed = back)
        assertNull(r)
    }

    /**
     * Fahrt auf der gesperrten B20 nach Norden, alle 5 s eine Position (100 m weiter). Liegt die Position mehr als 30 m neben der Route,
     * wird neu gerechnet. Zählt die Neuberechnungen.
     */
    private fun drive(withRelaxed: Boolean): Int {
        val net = Net()
        var route = straight(48.0, 48.2, 12.003)    // die ursprüngliche Route lief auf der Nebenstraße
        var count = 0
        var lat = 48.02
        repeat(20) {
            lat += 0.0009
            val dist = route.points.minOf { Geo.distance(lat, 12.0, it.lat, it.lon) }
            if (dist > 30.0) {
                count++
                val r = RerouteLogic.plan(route, 1000, lat, 12.0, 0, wps(lat, 12.0), listOf(null, null),
                    compute = net.strict, log = { _, _ -> }, computeRelaxed = if (withRelaxed) net.relaxed else null)
                if (r != null) route = r.route
            }
        }
        return count
    }

    @Test fun simulationAufDerGesperrtenStrasseNeuberechnungEinmalStattImmerWieder() {
        assertEquals(20, drive(false))   // wie am 22.12.: jede Route startet daneben, 20 Versuche in 20 Schritten
        assertEquals(1, drive(true))     // jetzt: eine Neuberechnung, danach liegst du auf der Route
    }
}

class HintAuditTest {
    private fun m(lat0: Double, lon0: Double, pts: List<Pair<Double, Double>>): PilotRoute {
        val lats = pts.map { lat0 + it.second / 111_320.0 }.toDoubleArray()
        val lons = pts.map { lon0 + it.first / (111_320.0 * Math.cos(Math.toRadians(lat0))) }.toDoubleArray()
        return PilotRoute.build(lats, lons, FloatArray(lats.size), 100, 0, IntArray(0), IntArray(0), IntArray(0), intArrayOf(0, lats.size - 1), BooleanArray(2))
    }

    @Test fun geradeausIstNullGrad() {
        val r = m(48.0, 12.0, (0..20).map { 0.0 to it * 10.0 })
        assertEquals(0, HintAudit.angle(r, 100.0, 30.0)!!)
    }

    @Test fun rechtsabbiegenIstPlus90() {
        // 100 m nach Norden, dann 100 m nach Osten
        val r = m(48.0, 12.0, (0..10).map { 0.0 to it * 10.0 } + (1..10).map { it * 10.0 to 100.0 })
        assertEquals(90, HintAudit.angle(r, 100.0, 30.0)!!)
    }

    @Test fun linkskurveIstNegativ() {
        // nach Westen, dann 57 Grad nach links (Richtung Südsüdwest, wie am 22.12.)
        val rad = Math.toRadians(57.0)
        val west = (0..10).map { -it * 10.0 to 0.0 }
        val bend = (1..10).map { -100.0 - Math.cos(rad) * it * 10.0 to -Math.sin(rad) * it * 10.0 }
        val r = m(48.0, 12.0, west + bend)
        val a = HintAudit.angle(r, 100.0, 30.0)!!
        assertTrue("Winkel $a", a in -60..-54)
    }

    @Test fun zeilenEnthaltenStelleBefehlUndWinkel() {
        val pts = (0..10).map { 0.0 to it * 10.0 } + (1..10).map { it * 10.0 to 100.0 }
        val base = m(48.0, 12.0, pts)
        val ins = io.github.th3s1nc.osmandhudbridge.pilot.Instruction(10, 100, 5, 0, null)
        val r = PilotRoute(base.points, base.cumM, listOf(ins), 100, 0, intArrayOf(0, pts.size - 1))
        val lines = HintAudit.lines(r)
        assertEquals(1, lines.size)
        assertTrue(lines[0], lines[0].contains("Rechts abbiegen") && lines[0].contains("BRouter-Befehl 5") && lines[0].contains("30 m: 90°"))
    }
}
