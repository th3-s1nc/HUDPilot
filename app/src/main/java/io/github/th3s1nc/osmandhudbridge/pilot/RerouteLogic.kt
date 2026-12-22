package io.github.th3s1nc.osmandhudbridge.pilot

/**
 * Neuberechnung nach einer Abweichung. Regeln:
 *  1. Die neue Route beginnt immer in Fahrtrichtung, nie mit einem Umdrehen (sonst fällt die Stufe durch).
 *  2. Standard: volle Route von hier über alle Zwischenziele, die du noch nicht angefahren hast, dann zum Ziel (kein Weg zurück auf die
 *     alte Route). Nur mit [plan] rejoin = true: zuerst zurück auf die alte Route (4, 10, 25 km voraus, nie hinter den nächsten Wegpunkt).
 *  3. Nur mit autoSkip = true: wird der Weg zum nächsten Zwischenziel viel länger als geplant (mehr als [SKIP_DETOUR_S]), wird es
 *     übersprungen und die Route führt zum nächsten. Das Endziel wird nie übersprungen.
 * Reine Rechnung ohne Android; der Router kommt als Funktion herein.
 */
object RerouteLogic {
    /** So weit voraus auf der alten Route wird nacheinander versucht, wieder einzusteigen (m). */
    val AHEADS = intArrayOf(4_000, 10_000, 25_000)
    /** Dauert der Weg zum nächsten Zwischenziel so viel länger als geplant (s), wird es übersprungen. */
    const val SKIP_DETOUR_S = 20 * 60

    /** Beginnt die neue Route weiter als so viele Meter neben dir, ist dein Weg für den Router gesperrt (z. B. eine gemiedene Straße). */
    const val START_FAR_M = 30

    /** startM = Abstand des Routenstarts zu deiner Position (m); relaxed = ohne Meiden-Einstellungen gerechnet. */
    class Result(val route: PilotRoute, val wps: List<Waypoint>, val how: String, val skipped: List<Waypoint>, val startM: Int = 0, val relaxed: Boolean = false)

    fun startDistance(r: PilotRoute, lat: Double, lon: Double): Int {
        val p = r.points.firstOrNull() ?: return 0
        return Geo.distance(lat, lon, p.lat, p.lon).toInt()
    }

    /** Geschätzte Fahrzeit (s) von Anfang der Route bis zum Wegpunkt [j] (anteilig nach Strecke), oder null. */
    fun secondsTo(r: PilotRoute, j: Int): Double? {
        val idx = r.waypointIndex.getOrNull(j) ?: return null
        if (r.totalM <= 0 || r.cumM.isEmpty()) return null
        return r.seconds.toDouble() * r.cumM[idx.coerceIn(0, r.cumM.size - 1)] / r.totalM
    }

    /**
     * @param old die Route, von der du abgewichen bist; [progressM] dein Fortschritt darauf
     * @param wps Position, Wegpunkte, die noch vor dir liegen, und das Ziel (wie [Replan.remaining])
     * @param baseS je Wegpunkt in [wps] (gleicher Index) die ursprünglich geplante Fahrzeit (s) bis dorthin, oder null
     * @param heading Fahrtrichtung in Grad, null wenn unbekannt oder zu langsam
     * @param rejoin true = erst versuchen, kurz zurück auf die alte Route zu führen (Standard: aus, es wird von hier aus zum nächsten Ziel gerechnet)
     * @param autoSkip true = ein Zwischenziel überspringen, wenn der Weg dorthin über [SKIP_DETOUR_S] länger wird (Standard: aus)
     * @param compute der Router: Wegpunkte rein, Route raus (null = gescheitert)
     * @param computeRelaxed derselbe Router ohne Meiden-Einstellungen; wird nur gebraucht, wenn die Route weit neben dir startet
     * @param log Protokollzeile (Deutsch, Englisch)
     * @return die Route mit den (ggf. gekürzten) Wegpunkten oder null, wenn es keine Route ohne Umdrehen gibt (dann weiterfahren)
     */
    fun plan(
        old: PilotRoute, progressM: Int, lat: Double, lon: Double, heading: Int?,
        wps: List<Waypoint>, baseS: List<Double?>,
        rejoin: Boolean = false, autoSkip: Boolean = false,
        compute: (List<Waypoint>) -> PilotRoute?,
        computeRelaxed: ((List<Waypoint>) -> PilotRoute?)? = null,
        log: (String, String) -> Unit
    ): Result? {
        var relaxedUsed = false
        fun against(r: PilotRoute) = heading != null && RouteDirection.startsAgainst(r, heading)

        fun stages(w: List<Waypoint>, allowSplice: Boolean): Pair<PilotRoute, String>? {
            if (allowSplice) {
                val tried = HashSet<Int>()
                for (ahead in AHEADS) {
                    val t = RouteSplice.target(old, progressM, ahead) ?: continue
                    if (!tried.add(t.index)) continue
                    val tp = old.points[t.index]
                    val so = compute(listOf(Waypoint(lat, lon, false, "Position"), Waypoint(tp.lat, tp.lon, false, "Wiedereinstieg"))) ?: continue
                    if (!RouteSplice.acceptable(so, lat, lon, tp.lat, tp.lon)) {
                        log("Wiedereinstieg ${ahead / 1000} km voraus verworfen: zu großer Umweg", "Rejoin ${ahead / 1000} km ahead dropped: too long a detour")
                        continue
                    }
                    if (against(so)) {
                        log("Wiedereinstieg ${ahead / 1000} km voraus verworfen: würde dich umdrehen lassen", "Rejoin ${ahead / 1000} km ahead dropped: would send you back")
                        continue
                    }
                    val joined = RouteSplice.splice(old, t, so, progressM)
                    if (joined == null || joined.waypointIndex.size != w.size) continue
                    return Pair(joined, "Wiedereinstieg ${ahead / 1000} km voraus")
                }
            }
            var full = compute(w) ?: return null
            // Startet die Route weit neben dir, darf der Router deine Straße nicht benutzen (z. B. "Autobahn meiden" auf einer Kraftfahrstraße).
            // Dann einmal ohne Meiden-Einstellungen rechnen: Die Route muss dort beginnen, wo du bist.
            val d0 = startDistance(full, lat, lon)
            if (d0 > START_FAR_M && computeRelaxed != null) {
                val relaxed = computeRelaxed(w)
                if (relaxed != null && startDistance(relaxed, lat, lon) < d0) {
                    log("Route startete $d0 m neben dir: ohne Meiden-Einstellungen neu gerechnet, Start jetzt ${startDistance(relaxed, lat, lon)} m",
                        "Route started $d0 m away from you: recalculated without avoid settings, start now ${startDistance(relaxed, lat, lon)} m")
                    full = relaxed
                    relaxedUsed = true
                } else {
                    log("Route startet $d0 m neben dir, auch ohne Meiden-Einstellungen kein Start in der Nähe", "Route starts $d0 m away from you, even without avoid settings no start nearby")
                }
            }
            if (against(full)) {
                log("Route zum nächsten Ziel verworfen: würde dich umdrehen lassen", "Route to the next target dropped: would send you back")
                return null
            }
            return Pair(full, if (relaxedUsed) "volle Route, ohne Meiden" else "volle Route")
        }

        var w = wps
        var base = baseS
        val skipped = ArrayList<Waypoint>()
        var res = stages(w, rejoin) ?: return null
        // Zwischenziel (oder Formpunkt) viel zu weit weg geworden? Dann überspringen, nie das Endziel.
        while (autoSkip && w.size > 2) {
            val b = base.getOrNull(1)
            val tNew = secondsTo(res.first, 1)
            if (b == null || tNew == null || tNew - b <= SKIP_DETOUR_S) break
            val mins = ((tNew - b) / 60.0).toInt()
            log("Wegpunkt \"${w[1].name.ifEmpty { "Zwischenziel" }}\" übersprungen: Weg dorthin $mins min länger als geplant",
                "Waypoint \"${w[1].name.ifEmpty { "waypoint" }}\" skipped: the way there is $mins min longer than planned")
            skipped.add(w[1])
            w = w.filterIndexed { i, _ -> i != 1 }
            base = base.filterIndexed { i, _ -> i != 1 }
            res = stages(w, false) ?: return null
        }
        return Result(res.first, w, res.second, skipped, startDistance(res.first, lat, lon), relaxedUsed)
    }
}
