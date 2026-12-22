package io.github.th3s1nc.osmandhudbridge.pilot

import java.util.Locale

/**
 * Protokollzeilen für die Hinweise einer Route: Stelle, BRouter-Befehl und der Winkel, den wir selbst aus der Streckenform messen
 * (Richtung 30 m vor der Stelle gegen Richtung 30 m danach, und dasselbe mit 60 m). Damit lässt sich nach einer Fahrt prüfen,
 * ob eine falsche Ansage (z. B. "abbiegen" bei einer Kurve) von BRouter oder von der Strecke kommt. Reine Rechnung ohne Android.
 */
object HintAudit {
    /** Vorzeichenbehafteter Winkel (Grad, negativ = links) der Richtungsänderung bei [atM] über ±[spanM] Meter, oder null. */
    fun angle(route: PilotRoute, atM: Double, spanM: Double): Int? {
        val a = RouteWalk.pointAt(route, atM - spanM) ?: return null
        val b = RouteWalk.pointAt(route, atM) ?: return null
        val c = RouteWalk.pointAt(route, atM + spanM) ?: return null
        val b1 = Geo.bearing(a.lat, a.lon, b.lat, b.lon)
        val b2 = Geo.bearing(b.lat, b.lon, c.lat, c.lon)
        return Math.round(((b2 - b1 + 540.0) % 360.0) - 180.0).toInt()
    }

    /** Zeilen für die ersten [max] Hinweise ab [fromM] (Zwischenziele und Ziel werden übersprungen). */
    fun lines(route: PilotRoute, fromM: Int = 0, max: Int = Int.MAX_VALUE): List<String> {
        val out = ArrayList<String>()
        var n = 0
        for (ins in route.instructions) {
            if (ins.brCmd == BrouterCmd.VIA || ins.brCmd == BrouterCmd.END || ins.atM < fromM) continue
            n++
            if (n > max) break
            val p = RouteWalk.pointAt(route, ins.atM.toDouble()) ?: continue
            val a30 = angle(route, ins.atM.toDouble(), 30.0)
            val a60 = angle(route, ins.atM.toDouble(), 60.0)
            out.add(String.format(Locale.ROOT, "Hinweis %d: %s bei %d m (%.5f,%.5f), BRouter-Befehl %d, Winkel 30 m: %s, 60 m: %s",
                n, ins.text(), ins.atM, p.lat, p.lon, ins.brCmd, a30?.let { "$it°" } ?: "?", a60?.let { "$it°" } ?: "?"))
        }
        return out
    }
}
