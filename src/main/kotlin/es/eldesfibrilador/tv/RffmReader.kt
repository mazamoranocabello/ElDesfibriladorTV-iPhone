package es.eldesfibrilador.tv

import org.jsoup.Jsoup
import org.json.JSONObject
import org.json.JSONArray

object RffmReader {
    private const val BASE = "https://www.rffm.es/competicion/clasificaciones?temporada=22&competicion=26738324&grupo=26738334&tipojuego=1"
    fun read(round: Int?): JSONObject {
        val url = BASE + (round?.let { "&jornada=$it" } ?: "")
        val doc = Jsoup.connect(url).userAgent("Mozilla/5.0").timeout(30000).get()
        val raw = doc.selectFirst("script#__NEXT_DATA__")?.data() ?: error("RFFM: datos no disponibles")
        val props = JSONObject(raw).getJSONObject("props").getJSONObject("pageProps")
        val rounds = props.getJSONObject("rounds")
        val standings = props.getJSONObject("standings")
        val current = standings.getString("jornada").toInt()
        check(round == null || current == round) { "RFFM: jornada distinta de la solicitada" }
        val source = standings.getJSONArray("clasificacion")
        check(source.length() > 0) { "RFFM: clasificación vacía" }
        val rows = JSONArray()
        for (i in 0 until source.length()) {
            val row = source.getJSONObject(i)
            val item = JSONObject().put("name", row.getString("nombre")).put("id",row.getString("codequipo")).put("ours", row.getString("codequipo") == "26745951").put("image", "")
            for (key in listOf("posicion", "puntos", "jugados", "ganados", "empatados", "perdidos", "goles_a_favor", "goles_en_contra")) item.put(key, row.getString(key))
            rows.put(item)
        }
        check((0 until rows.length()).any { rows.getJSONObject(it).getBoolean("ours") }) { "RFFM: FDT no encontrado" }
        return JSONObject().put("round", current).put("rounds", rounds.getJSONArray("jornadas")).put("rows", rows).put("stamp", System.currentTimeMillis())
    }

    fun readScorers(): JSONObject {
        val doc = Jsoup.connect(BASE.replace("/clasificaciones?", "/goleadores?")).userAgent("Mozilla/5.0").timeout(30000).get()
        val raw = doc.selectFirst("script#__NEXT_DATA__")?.data() ?: error("RFFM: datos no disponibles")
        val props = JSONObject(raw).getJSONObject("props").getJSONObject("pageProps")
        check(props.getJSONObject("group").getString("codigo") == "26738334") { "Grupo incorrecto" }
        val source = props.getJSONObject("scorers").getJSONArray("goles")
        val rows = JSONArray()
        for (i in 0 until source.length()) {
            val r = source.getJSONObject(i)
            rows.put(JSONObject().put("name", r.getString("jugador")).put("id",r.getString("codigo_equipo")).put("team", r.getString("nombre_equipo")).put("ours", r.getString("codigo_equipo") == "26745951").put("goals", r.getString("goles")).put("played", r.getString("partidos_jugados")).put("penalties", r.getString("goles_penalti")).put("average", r.getString("goles_por_partidos")))
        }
        return JSONObject().put("rows", rows).put("stamp", System.currentTimeMillis())
    }
}
