package es.eldesfibrilador.tv

import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.util.Locale

/** Presentación común: no consulta ni mezcla federaciones. */
object MatchPreview {
    fun items(a: JSONArray?): List<JSONObject> = if (a == null) emptyList() else
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }

    fun norm(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").uppercase(Locale.ROOT).replace(Regex("[^A-Z0-9]"), "")

    fun sameTeam(a: String, b: String): Boolean =
        a.isNotBlank() && b.isNotBlank() && norm(a) == norm(b)

    private val marker = Regex("""^(\d+)\s*-\s*(\d+)$""")
    fun games(page: JSONObject): List<JSONObject> = items(page.optJSONArray("results")).map { m ->
        JSONObject(m.toString()).put("round", page.optInt("round")).put("date",
            m.optString("date").takeIf { TeamResultHistory.dateKey(it) != null } ?: page.optString("date"))
    }.filter { it.optString("homeId").toLongOrNull()?.let { n -> n > 0 } == true &&
        it.optString("awayId").toLongOrNull()?.let { n -> n > 0 } == true &&
        it.optString("homeId") != it.optString("awayId") &&
        it.optString("home").isNotBlank() && it.optString("away").isNotBlank() }

    fun next(matches: List<JSONObject>, team: String, today: String = TeamResultHistory.today()): JSONObject? =
        matches.filter { (it.optString("homeId") == team || it.optString("awayId") == team) &&
            it.optString("score").isBlank() && (TeamResultHistory.dateKey(it.optString("date")) ?: "") >= today }
            .minWithOrNull(compareBy<JSONObject>({ TeamResultHistory.dateKey(it.optString("date")) }, { it.optInt("round") }))

    fun opponent(m: JSONObject, team: String): String =
        if (m.optString("homeId") == team) m.optString("awayId") else m.optString("homeId")
    fun teamName(m: JSONObject, team: String): String =
        if (m.optString("homeId") == team) m.optString("home") else m.optString("away")

    fun history(matches: List<JSONObject>, fixture: JSONObject, team: String, missing: List<Int>, saved: Boolean): JSONObject {
        val rival = opponent(fixture, team)
        val played = matches.filter { marker.matches(it.optString("score")) && TeamResultHistory.dateKey(it.optString("date")) != null }
            .distinctBy { "${it.optInt("round")}|${it.optString("homeId")}|${it.optString("awayId")}" }
            .sortedWith(compareByDescending<JSONObject> { TeamResultHistory.dateKey(it.optString("date")) }.thenByDescending { it.optInt("round") })
        fun list(id: String): JSONArray = JSONArray(played.filter { it.optString("homeId") == id || it.optString("awayId") == id }.map { m ->
            val g = marker.matchEntire(m.optString("score"))!!
            val local = m.optString("homeId") == id
            val gf = g.groupValues[if (local) 1 else 2].toInt()
            val ga = g.groupValues[if (local) 2 else 1].toInt()
            JSONObject().put("round", m.optInt("round")).put("date", m.optString("date"))
                .put("rival", m.optString(if (local) "away" else "home"))
                .put("venue", if (local) "Local" else "Visitante").put("score", "$gf - $ga")
                .put("gf", gf).put("ga", ga).put("outcome", if (gf > ga) "G" else if (gf == ga) "E" else "P")
        })
        val previous = played.firstOrNull { m ->
            m.optInt("round") < fixture.optInt("round") &&
                setOf(m.optString("homeId"), m.optString("awayId")) == setOf(team, rival)
        }
        return JSONObject().put("own", list(team)).put("rival", list(rival))
            .put("meeting", previous ?: JSONObject.NULL).put("missing", JSONArray(missing.distinct().sorted()))
            .put("saved", saved)
    }

    /** IDs cuando existen; nombre exacto normalizado solo para datos anteriores sin ID. */
    fun belongs(row: JSONObject, id: String, name: String, ours: Boolean, nameKey: String): Boolean {
        val code = row.optString("id")
        if (code.isNotBlank()) return code == id
        if (ours && row.optBoolean("ours")) return true
        return sameTeam(row.optString(nameKey), name)
    }

    fun standings(data: JSONObject, fixture: JSONObject, team: String, ffcm: Boolean, saved: Boolean): JSONObject {
        val rival = opponent(fixture, team)
        val rows = items(data.optJSONArray("rows"))
        val nk = if (ffcm) "team" else "name"
        fun entry(id: String, ours: Boolean): JSONObject {
            val r = rows.firstOrNull { belongs(it, id, teamName(fixture, id), ours, nk) } ?: return JSONObject()
            val fields = if (ffcm) listOf("pos","pts","pj","g","e","p","gf","ga")
                         else listOf("posicion","puntos","jugados","ganados","empatados","perdidos","goles_a_favor","goles_en_contra")
            val out = JSONObject()
            for ((i,k) in listOf("pos","pts","pj","g","e","p","gf","ga").withIndex()) {
                r.optString(fields[i]).toIntOrNull()?.let { out.put(k,it) }
            }
            return out
        }
        return JSONObject().put("own",entry(team,true)).put("rival",entry(rival,false))
            .put("round",data.optInt("round")).put("saved",saved)
    }

    fun scorers(data: JSONObject, fixture: JSONObject, team: String, ffcm: Boolean, saved: Boolean): JSONObject {
        val rival = opponent(fixture,team)
        val rows = items(data.optJSONArray("rows"))
        fun leaders(id: String, ours: Boolean): JSONArray = JSONArray(rows
            .filter { belongs(it,id,teamName(fixture,id),ours,"team") && (it.optString("goals").toIntOrNull() ?: 0) > 0 }
            .sortedByDescending { it.optString("goals").toIntOrNull() ?: 0 }.take(3)
            .map { JSONObject().put("player",it.optString(if(ffcm) "player" else "name"))
                .put("goals",it.optString("goals").toInt()).put("pj",it.optString(if(ffcm) "pj" else "played")) })
        return JSONObject().put("own",leaders(team,true)).put("rival",leaders(rival,false)).put("saved",saved)
    }
}
