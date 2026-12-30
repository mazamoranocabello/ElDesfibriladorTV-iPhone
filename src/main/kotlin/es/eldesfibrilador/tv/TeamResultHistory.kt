package es.eldesfibrilador.tv

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Modelo común de presentación. No realiza peticiones ni mezcla federaciones. */
object TeamResultHistory {
    private val zone = TimeZone.getTimeZone("Europe/Madrid")
    private val score = Regex("""^(\d+)\s*-\s*(\d+)$""")
    private fun format(pattern: String) = SimpleDateFormat(pattern, Locale.ROOT).apply {
        isLenient = false; timeZone = zone
    }

    fun dateKey(s: String): String? {
        val raw = s.trim().replace('/', '-')
        if (!raw.matches(Regex("""\d{1,2}-\d{1,2}-\d{4}"""))) return null
        return try { format("dd-MM-yyyy").parse(raw)?.let { format("yyyyMMdd").format(it) } }
        catch (_: Exception) { null }
    }

    fun today() = format("yyyyMMdd").format(Date())
    private fun objects(a: JSONArray) = (0 until a.length()).map { a.getJSONObject(it) }
    private fun involved(m: JSONObject, id: String) = m.optString("homeId") == id || m.optString("awayId") == id
    private fun valid(m: JSONObject) = m.optString("homeId").toLongOrNull()?.let { it > 0 } == true &&
        m.optString("awayId").toLongOrNull()?.let { it > 0 } == true &&
        m.optString("home").isNotBlank() && m.optString("away").isNotBlank() &&
        !m.optString("home").contains("descansa", true) && !m.optString("away").contains("descansa", true)

    fun collect(
        calendar: JSONArray, teamId: String,
        calendarSaved: Boolean,
        active: () -> Boolean,
        progress: (String) -> Unit,
        readRound: (Int, Boolean) -> JSONObject?,
        stale: MutableSet<Int>,
        todayKey: String = today()
    ): JSONObject {
        val rounds = objects(calendar).filter { dateKey(it.optString("date")) != null }
            .distinctBy { it.getInt("round") }.sortedWith(compareBy<JSONObject>({ dateKey(it.optString("date")) }, { it.getInt("round") }))
        check(rounds.isNotEmpty()) { "Calendario no disponible" }
        val past = rounds.filter { dateKey(it.optString("date"))!! <= todayKey }
        val future = rounds.filter { dateKey(it.optString("date"))!! > todayKey }
        val games = mutableListOf<JSONObject>()
        val missing = mutableSetOf<Int>()
        val unavailableFuture = mutableSetOf<Int>()
        var count = 0

        fun read(r: JSONObject, currentOrFuture: Boolean): Boolean {
            check(active()) { "Consulta cancelada" }
            val n = r.getInt("round")
            progress("Consultando jornada $n…")
            val page = readRound(n, currentOrFuture)
            if (page == null) { missing.add(n); return false }
            count++
            objects(page.getJSONArray("results")).filter(::valid).forEach { m ->
                val d = m.optString("date").takeIf { dateKey(it) != null }
                    ?: page.optString("date").takeIf { dateKey(it) != null } ?: r.getString("date")
                games.add(JSONObject(m.toString()).put("round", n).put("date", d))
            }
            return true
        }

        // La jornada de hoy puede contener partidos y descansos. Consultar primero
        // las próximas jornadas, hasta localizar un encuentro real del equipo.
        fun candidates() = games.filter { involved(it, teamId) &&
            it.optString("score").isBlank() && (dateKey(it.optString("date")) ?: "") >= todayKey }
            .sortedWith(compareBy<JSONObject>({ dateKey(it.optString("date")) }, { it.getInt("round") }))
        val recent = past.takeLast(1)
        recent.forEach { if (!read(it, true)) unavailableFuture.add(it.getInt("round")) }
        for (r in future) {
            val first = candidates().firstOrNull()
            if (first != null && dateKey(r.optString("date"))!! > dateKey(first.optString("date"))!!) break
            if (!read(r, true)) {
                unavailableFuture.add(r.getInt("round"))
                // No afirmar que hay un próximo rival si falta una jornada previa.
                if (unavailableFuture.size >= 2) break
            }
        }
        // Pasado, del más reciente al más antiguo; incluye aplazados con fecha
        // actualizada en las fuentes que publican fecha individual (RFFM).
        past.dropLast(recent.size).asReversed().forEach { read(it, false) }
        check(count > 0) { "No se pudieron consultar partidos de la federación" }
        val next = candidates().firstOrNull()
        val opponentId = next?.let { if (it.optString("homeId") == teamId) it.optString("awayId") else it.optString("homeId") }
        val opponentName = next?.let { if (it.optString("homeId") == teamId) it.optString("away") else it.optString("home") }
        val nextObject = if (next != null && opponentId != null) JSONObject()
            .put("teamId", opponentId).put("team", opponentName).put("round", next.getInt("round"))
            .put("date", next.optString("date")).put("home", next.optString("home")).put("away", next.optString("away"))
            .put("uncertain", unavailableFuture.isNotEmpty() || calendarSaved || stale.contains(next.getInt("round")))
        else null

        fun results(id: String): JSONArray {
            val result = JSONArray()
            val sorted = games.filter { involved(it, id) && score.matches(it.optString("score")) }
                .distinctBy { "${it.getInt("round")}|${it.optString("homeId")}|${it.optString("awayId")}" }
                .sortedWith(compareByDescending<JSONObject> { dateKey(it.optString("date")) }.thenByDescending { it.getInt("round") })
            for (m in sorted) {
                val match = score.matchEntire(m.getString("score")) ?: continue
                val home = m.optString("homeId") == id
                val gf = match.groupValues[if (home) 1 else 2].toInt()
                val ga = match.groupValues[if (home) 2 else 1].toInt()
                result.put(JSONObject().put("round", m.getInt("round")).put("date", m.optString("date"))
                    .put("local", m.optString("home")).put("visitor", m.optString("away"))
                    .put("rival", m.optString(if (home) "away" else "home"))
                    .put("venue", if (home) "Local" else "Visitante").put("score", "$gf - $ga")
                    .put("gf", gf).put("ga", ga).put("outcome", if (gf > ga) "G" else if (gf == ga) "E" else "P"))
            }
            return result
        }
        return JSONObject().put("own", results(teamId)).put("rival", opponentId?.let { results(it) } ?: JSONArray())
            .put("next", nextObject ?: JSONObject.NULL).put("missing", JSONArray(missing.sorted()))
            .put("stale", JSONArray(stale.sorted())).put("calendarSaved", calendarSaved)
            .put("nextUncertain", unavailableFuture.isNotEmpty() || calendarSaved)
            .put("today", todayKey)
    }
}
