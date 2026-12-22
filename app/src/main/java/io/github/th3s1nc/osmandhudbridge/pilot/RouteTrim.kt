package io.github.th3s1nc.osmandhudbridge.pilot

/** Schneidet den schon gefahrenen Teil von der Route ab, damit die Karte dahinter wieder die normale Straßenfarbe zeigt. */
object RouteTrim {
    /** Abstand in Metern, ab dem die gezeichnete Linie neu geschnitten wird (spart Rechenzeit und Akku). */
    const val STEP_M = 30

    /** Punkte ab [progressM] bis zum Ziel; der erste Punkt liegt genau auf der Route bei [progressM]. */
    fun remaining(points: List<RoutePoint>, cumM: IntArray, progressM: Int): List<RoutePoint> {
        val n = points.size
        if (n < 2 || cumM.size != n || progressM <= 0) return points
        if (progressM >= cumM[n - 1]) return points.subList(n - 2, n)
        var i = 0
        while (i < n - 2 && cumM[i + 1] <= progressM) i++
        val a = points[i]; val b = points[i + 1]
        val seg = (cumM[i + 1] - cumM[i]).toDouble()
        val f = if (seg <= 0.0) 0.0 else ((progressM - cumM[i]) / seg).coerceIn(0.0, 1.0)
        val out = ArrayList<RoutePoint>(n - i)
        out.add(a.copy(lat = a.lat + (b.lat - a.lat) * f, lon = a.lon + (b.lon - a.lon) * f))
        for (k in i + 1 until n) out.add(points[k])
        return out
    }
}
