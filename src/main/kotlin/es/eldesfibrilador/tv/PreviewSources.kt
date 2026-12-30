package es.eldesfibrilador.tv

import org.json.JSONArray
import org.json.JSONObject

/** Adaptadores de previa. Cada federación tiene su lector y almacenamiento propios. */
class PreviewCache(
    val get: (String, Long) -> JSONObject?,
    val save: (String, JSONObject) -> Unit
) {
    fun old(key: String) = get(key, Long.MAX_VALUE)
    fun obtain(key: String, force: Boolean, age: Long = 5 * 60000L, read: () -> JSONObject): PreviewSnapshot {
        if (!force) get(key,age)?.let { return PreviewSnapshot(it,false) }
        return try { PreviewSnapshot(read().also { save(key,it) },false) }
        catch (e: Exception) { PreviewSnapshot(old(key) ?: throw e,true) }
    }
}
data class PreviewSnapshot(val data: JSONObject, val saved: Boolean)
data class PreviewSchedule(
    val next: JSONObject?, val rounds: JSONArray, val saved: Boolean, val note: String
)
interface PreviewSource {
    val team: String
    fun schedule(force: Boolean): PreviewSchedule
    fun standings(s: PreviewSchedule, force: Boolean): JSONObject
    fun history(s: PreviewSchedule, force: Boolean): JSONObject
    fun scorers(s: PreviewSchedule, force: Boolean): JSONObject
}

class FdtPreviewSource(private val cache: PreviewCache, private val stats: PreviewCache,
                       private val active: () -> Boolean) : PreviewSource {
    override val team = RffmResultsReader.TEAM
    private val today = TeamResultHistory.today()
    private val pages = mutableMapOf<Int,PreviewSnapshot>()
    private fun live() = check(active()) { "Consulta cancelada" }
    private fun round(n: Int, force: Boolean, upcoming: Boolean): PreviewSnapshot {
        live()
        pages[n]?.let { return it }
        val snap = cache.obtain("round_$n",force,if(upcoming) 5*60000L else 24*3600000L) { RffmResultsReader.read(n) }
        pages[n] = snap
        return snap
    }
    override fun schedule(force: Boolean): PreviewSchedule {
        live()
        val cal = cache.obtain("calendar",force) {
            val p = try { RffmResultsReader.read() } catch (_:Exception) { RffmResultsReader.read(8) }
            val n = p.getInt("round")
            pages[n] = PreviewSnapshot(p,false)
            cache.save("round_$n",p)
            JSONObject().put("rounds",p.getJSONArray("rounds"))
        }
        val rounds = cal.data.getJSONArray("rounds")
        val ordered = MatchPreview.items(rounds).filter { TeamResultHistory.dateKey(it.optString("date")) != null }
            .sortedWith(compareBy<JSONObject>({ TeamResultHistory.dateKey(it.optString("date")) },{it.optInt("round")}))
        val past = ordered.filter { TeamResultHistory.dateKey(it.optString("date"))!! <= today }
        val future = ordered.filter { TeamResultHistory.dateKey(it.optString("date"))!! > today }
        val candidates = (past.takeLast(1) + future)
        val matches = mutableListOf<JSONObject>()
        var uncertain = cal.saved
        var consecutive = 0
        for (r in candidates) {
            live()
            val found = MatchPreview.next(matches,team,today)
            val date = TeamResultHistory.dateKey(r.optString("date"))!!
            if (found != null && date > (TeamResultHistory.dateKey(found.optString("date")) ?: date)) break
            try {
                val p = round(r.getInt("round"),force,true)
                matches.addAll(MatchPreview.games(p.data))
                uncertain = uncertain || p.saved
                consecutive = 0
            } catch (_:Exception) {
                uncertain = true
                consecutive++
                if (consecutive >= 2) break
            }
        }
        val n = MatchPreview.next(matches,team,today)
        return PreviewSchedule(n,rounds,uncertain,if(uncertain) "Calendario guardado o incompleto · por confirmar" else "Calendario RFFM")
    }
    override fun standings(s: PreviewSchedule, force: Boolean): JSONObject {
        live()
        val p = stats.obtain("rffm_latest",force) { RffmReader.read(null) }
        return MatchPreview.standings(p.data,s.next!!,team,false,p.saved)
    }
    override fun scorers(s: PreviewSchedule, force: Boolean): JSONObject {
        live()
        val p = stats.obtain("rffm_scorers",force) { RffmReader.readScorers() }
        return MatchPreview.scorers(p.data,s.next!!,team,false,p.saved)
    }
    override fun history(s: PreviewSchedule, force: Boolean): JSONObject {
        val games = mutableListOf<JSONObject>()
        val missing = mutableListOf<Int>()
        var saved = s.saved
        var failures = 0
        val past = MatchPreview.items(s.rounds).filter {
            (TeamResultHistory.dateKey(it.optString("date")) ?: "99999999") <= today
        }.sortedByDescending { it.optInt("round") }
        val newest = past.firstOrNull()?.optInt("round")
        for (r in past) {
            live()
            val n = r.getInt("round")
            val p = try {
                if (failures >= 2 && !pages.containsKey(n))
                    cache.old("round_$n")?.let { PreviewSnapshot(it,true) } ?: error("No disponible")
                else round(n,force && n == newest,n == newest)
            } catch (_:Exception) { null }
            if (p == null) { missing.add(n); failures++; continue }
            if (!p.saved) failures = 0 else failures++
            saved = saved || p.saved
            games.addAll(MatchPreview.games(p.data))
        }
        return MatchPreview.history(games,s.next!!,team,missing,saved)
    }
}
