package es.eldesfibrilador.tv

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Exporta solamente los datos que la aplicación FDT ya muestra.
 * Los lectores de Sites y RFFM se conservan de Android; no hay credenciales.
 */
private class Exporter(private val output: File, private val cache: File) {
    private val snapshots = File(cache, "snapshots")
    private val reads = File(cache, "reads")
    private val report = mutableListOf<String>()
    private val now = System.currentTimeMillis()
    private var freshCount = 0

    init {
        output.mkdirs(); snapshots.mkdirs(); reads.mkdirs()
        // No borrar el último resultado correcto si una fuente falla.
        snapshots.listFiles()?.filter { it.extension == "json" }?.forEach { old ->
            try {
                val value = JSONObject(old.readText())
                value.put("saved", true).put("message", "Datos de una consulta anterior")
                File(output, old.name).writeText(value.toString())
            } catch (_: Exception) { }
        }
    }

    private fun readFile(dir: File, key: String) = File(dir, "$key.json")
    private fun old(key: String): JSONObject? = try {
        JSONObject(readFile(reads,key).readText())
    } catch (_: Exception) { null }
    private fun obtain(key: String, maxAge: Long, read: () -> JSONObject): PreviewSnapshot {
        val stored = old(key)
        if (stored != null && now - stored.optLong("stamp") <= maxAge)
            return PreviewSnapshot(stored.getJSONObject("data"), false)
        return try {
            val value = read()
            readFile(reads,key).writeText(JSONObject().put("stamp",System.currentTimeMillis()).put("data",value).toString())
            PreviewSnapshot(value, false)
        } catch (e: Exception) {
            if (stored == null) throw e
            PreviewSnapshot(stored.getJSONObject("data"), true)
        }
    }
    private fun write(key: String, value: Any, saved: Boolean = false, stamp: Long = System.currentTimeMillis(), note: String = "") {
        val envelope = JSONObject().put("data",value).put("stamp",stamp).put("saved",saved).put("message",note)
        readFile(output,key).writeText(envelope.toString())
        readFile(snapshots,key).writeText(envelope.toString())
        if (!saved) freshCount++
        report.add("$key: "+if(saved) "datos guardados/incompletos" else "OK")
    }
    private fun fail(key: String, e: Exception) {
        val file = readFile(output,key)
        val message = (e.message ?: "Error de conexión").replace(Regex("[\\r\\n]+")," ").take(180)
        // Mostrar errores de origen en Actions, no publicar respuestas HTML ni secretos.
        println("::warning::$key: $message")
        if (!file.isFile) file.writeText(JSONObject().put("data",JSONObject.NULL).put("stamp",0)
            .put("saved",true).put("message","No se pudo consultar la fuente.").toString())
        report.add("$key: fuente no disponible")
    }
    private fun site(key: String, operation: () -> JSONArray): JSONArray? = try {
        val data = operation()
        write(key,data); data
    } catch (e: Exception) { fail(key,e); null }

    fun run() {
        val matches = site("jornadas",SitesReader::readMatches)
        site("pretemporada",SitesReader::readPreseason)
        site("madcup",SitesReader::readMadcup)
        site("avila",SitesReader::readAvila)
        site("upcoming",SitesReader::readUpcoming)
        site("marco",SitesReader::readMarco)
        site("instagram",SitesReader::readInstagram)

        val latest = try {
            val item = obtain("standings-latest",5*60000L) { RffmReader.read(null) }
            val stamp = item.data.optLong("stamp", now)
            write("standings-latest",item.data,item.saved,stamp)
            item
        } catch (e: Exception) { fail("standings-latest",e); null }
        val scorers = try {
            val item = obtain("scorers",5*60000L) { RffmReader.readScorers() }
            write("scorers",item.data,item.saved,item.data.optLong("stamp",now))
            item
        } catch (e: Exception) { fail("scorers",e); null }

        // Clasificación de jornadas anteriores, reutilizada durante un día.
        if (latest != null) {
            val last = latest.data.getInt("round")
            val rows = JSONArray()
            val missing = JSONArray()
            var partial = latest.saved
            var fails = 0
            for (r in MatchPreview.items(latest.data.getJSONArray("rounds"))) {
                val n = r.optString("codjornada").toIntOrNull() ?: continue
                if (n !in 1..last) continue
                try {
                    val item = if(n == last) latest else obtain("standings-$n",24*3600000L) {
                        check(fails < 2) { "Conexión interrumpida" }
                        RffmReader.read(n)
                    }
                    val table = item.data.getJSONArray("rows")
                    val own = MatchPreview.items(table).firstOrNull { it.optBoolean("ours") }
                        ?: error("No se encontró FDT")
                    rows.put(JSONObject().put("round",n).put("position",own.getString("posicion"))
                        .put("points",own.getString("puntos")).put("teams",table.length()))
                    write("standings-$n",item.data,item.saved,item.data.optLong("stamp",now))
                    partial = partial || item.saved
                    fails = if (item.saved) fails+1 else 0
                } catch (e: Exception) { missing.put(n); partial = true; fails++; fail("standings-$n",e) }
            }
            if (rows.length() > 0) write("evolution",JSONObject().put("rows",rows).put("missing",missing)
                .put("stamp",latest.data.optLong("stamp",now)),partial,latest.data.optLong("stamp",now))
        } else fail("evolution",IllegalStateException("Clasificación no disponible"))

        try {
            val calendar = obtain("calendar",5*60000L) {
                val page = try { RffmResultsReader.read() } catch (_:Exception) { RffmResultsReader.read(8) }
                readFile(reads,"round_"+page.getInt("round")).writeText(
                    JSONObject().put("stamp",System.currentTimeMillis()).put("data",page).toString())
                JSONObject().put("rounds",page.getJSONArray("rounds"))
            }
            val pages = mutableMapOf<Int,JSONObject>()
            val stale = mutableSetOf<Int>()
            var failures = 0
            val history = TeamResultHistory.collect(calendar.data.getJSONArray("rounds"),
                RffmResultsReader.TEAM,calendar.saved,{ true },{ println(it) },
                { n, currentOrFuture ->
                    try {
                        val item = obtain("round_$n",if(currentOrFuture) 5*60000L else 24*3600000L) {
                            check(failures < 2) { "Conexión interrumpida" }
                            RffmResultsReader.read(n)
                        }
                        if(item.saved) { stale.add(n); failures++ } else failures = 0
                        pages[n]=item.data; item.data
                    } catch (_:Exception) { failures++; null }
                },stale)
            val incomplete = calendar.saved || stale.isNotEmpty() || (history.optJSONArray("missing")?.length() ?: 0)>0
            val calendarStamp = old("calendar")?.optLong("stamp",now) ?: now
            write("team-results",history,incomplete,calendarStamp)
            val games = pages.values.flatMap(MatchPreview::games)
            val team = RffmResultsReader.TEAM
            val fixture = MatchPreview.next(games,team)
            if (fixture != null) enrich(fixture,matches)
            val header = JSONObject().put("next",fixture ?: JSONObject.NULL).put("teamId",team)
                .put("saved",incomplete).put("note",if(incomplete) "Calendario incompleto · por confirmar" else "Calendario RFFM")
            val panels = JSONObject()
            if(fixture != null) {
                panels.put("standings", latest?.let { MatchPreview.standings(it.data,fixture,team,false,it.saved) }
                    ?: JSONObject().put("error","Clasificación no disponible"))
                panels.put("scorers", scorers?.let { MatchPreview.scorers(it.data,fixture,team,false,it.saved) }
                    ?: JSONObject().put("error","Goleadores no disponibles"))
                val missing = history.optJSONArray("missing")
                panels.put("history",MatchPreview.history(games,fixture,team,
                    if(missing==null) emptyList() else (0 until missing.length()).map { missing.getInt(it) },incomplete))
            }
            // Si el calendario incompleto omite el partido, conservar una previa futura anterior,
            // marcada como guardada, antes que sustituirla por datos no concluyentes.
            if (fixture == null && incomplete && readFile(output,"preview").isFile) {
                fail("preview",IllegalStateException("Calendario incompleto"))
            } else write("preview",JSONObject().put("header",header).put("panels",panels),incomplete,calendarStamp)
        } catch (e:Exception) { fail("team-results",e); fail("preview",e) }

        val valid = output.listFiles()?.filter { it.extension == "json" && it.name != "meta.json" }?.mapNotNull {
            try { JSONObject(it.readText()).takeIf { o -> !o.isNull("data") } } catch (_:Exception) { null }
        } ?: emptyList()
        File(output,"meta.json").writeText(JSONObject().put("stamp",valid.maxOfOrNull { it.optLong("stamp",0) } ?: 0)
            .put("attempt",now).put("fresh",freshCount).put("available",valid.size).toString())
        System.getenv("GITHUB_STEP_SUMMARY")?.let { File(it).appendText(
            "## FDT · actualización de datos\n\nFuentes recientes: $freshCount. Ficheros disponibles: ${valid.size}.\n\n"+
                report.joinToString("\n") { "- $it" }+"\n") }
        println("FDT: $freshCount fuentes recientes; ${valid.size} ficheros disponibles.")
    }

    private fun enrich(m: JSONObject, matches: JSONArray?) {
        val ownHome = m.optString("homeId") == RffmResultsReader.TEAM
        val ownKey = if(ownHome) "homeShield" else "awayShield"
        if(m.optString(ownKey).isBlank()) m.put(ownKey,"https://www.rffm.es/pnfg/pimg/Clubes/00100_0014265936_FDT.png")
        val rival = m.optString(if(ownHome) "away" else "home")
        fun club(s: String): String = MatchPreview.norm(s).let { n -> if(n.startsWith("CD")||n.startsWith("CF")||n.startsWith("ED")) n.drop(2) else n }
        val match = MatchPreview.items(matches).firstOrNull { item ->
            item.optInt("round")==m.optInt("round") &&
            TeamResultHistory.dateKey(item.optString("date"))==TeamResultHistory.dateKey(m.optString("date")) &&
            club(item.optString(if(ownHome) "away" else "home"))==club(rival) && club(rival).isNotBlank() &&
            item.optString(if(ownHome) "home" else "away").startsWith("FDT",true)
        }
        if(match!=null) {
            val key = if(ownHome) "awayShield" else "homeShield"
            val shield = match.optString("image")
            if(shield.startsWith("https://") && m.optString(key).isBlank()) m.put(key,shield)
            if(m.optString("venue").isBlank() && match.optString("venue").isNotBlank())
                m.put("venue",match.optString("venue")).put("venueSource","Google Sites")
        }
    }
}

fun main() {
    Exporter(File("web/data"),File(".fdt-cache")).run()
}
