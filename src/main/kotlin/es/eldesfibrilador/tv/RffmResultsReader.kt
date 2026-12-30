package es.eldesfibrilador.tv

import org.jsoup.Jsoup
import org.json.JSONArray
import org.json.JSONObject

/** Resultados RFFM: segunda infantil. No usa el lector ni la caché FFCM. */
object RffmResultsReader {
    const val TEAM = "26745951"
    private const val BASE = "https://www.rffm.es/competicion/resultados-y-jornadas?temporada=22&competicion=26738324&grupo=26738334&tipojuego=1"

    fun read(round: Int? = null): JSONObject {
        require(round == null || round in 1..100)
        val doc = Jsoup.connect(BASE + (round?.let { "&jornada=$it" } ?: ""))
            .userAgent("Mozilla/5.0").timeout(18000).get()
        val raw = doc.selectFirst("script#__NEXT_DATA__")?.data() ?: error("RFFM: página de resultados no disponible")
        val props = JSONObject(raw).getJSONObject("props").getJSONObject("pageProps")
        val result = props.getJSONObject("results")
        check(result.optString("codigo_grupo") == "26738334" &&
            result.optString("codigo_competicion") == "26738324" &&
            props.getJSONObject("season").optString("cod_temporada") == "22") { "RFFM: grupo o temporada incorrectos" }
        val n = result.getString("jornada").toInt()
        check(round == null || n == round) { "RFFM: jornada distinta de la solicitada" }
        val all = props.getJSONObject("rounds").getJSONArray("jornadas")
        val rounds = JSONArray()
        for (i in 0 until all.length()) {
            val r = all.getJSONObject(i)
            val index = r.optString("codjornada").toIntOrNull() ?: continue
            val date = r.optString("fecha_jornada")
            if (index in 1..100 && TeamResultHistory.dateKey(date) != null)
                rounds.put(JSONObject().put("round", index).put("date", date))
        }
        check(rounds.length() > 0) { "RFFM: calendario vacío" }
        val source = result.getJSONArray("partidos")
        val games = JSONArray()
        for (i in 0 until source.length()) {
            val p = source.getJSONObject(i)
            val h = p.optString("CodEquipo_local"); val a = p.optString("CodEquipo_visitante")
            if (h.isBlank() || a.isBlank()) continue
            val hn = p.optString("Nombre_equipo_local"); val an = p.optString("Nombre_equipo_visitante")
            // Descanso y equipos retirados no se consideran rivales ni resultados.
            if (h.toLongOrNull()?.let { it <= 0 } != false || a.toLongOrNull()?.let { it <= 0 } != false ||
                hn.equals("Descansa", true) || an.equals("Descansa", true) ||
                p.optString("Retirado_local") == "1" || p.optString("Retirado_visitante") == "1") continue
            val hg = p.optString("Goles_casa").toIntOrNull()
            val ag = p.optString("Goles_visitante").toIntOrNull()
            val isFinal = hg != null && ag != null && hg >= 0 && ag >= 0 &&
                p.optString("ResultadoProvisional") != "1" && p.optString("partido_en_juego") != "1"
            val date = p.optString("fecha").takeIf { TeamResultHistory.dateKey(it) != null }
                ?: result.optString("fecha_jornada")
            // Escudos y datos del encuentro publicados por la propia RFFM.
            fun crest(raw: String): String = if (raw.startsWith("/pnfg/pimg/Clubes/"))
                "https://www.rffm.es" + raw else ""
            games.put(JSONObject().put("homeId", h).put("awayId", a).put("home", hn).put("away", an)
                .put("score", if (isFinal) "$hg - $ag" else "").put("date", date)
                .put("venue", p.optString("campojuego")).put("time", p.optString("hora"))
                .put("homeShield", crest(p.optString("url_img_local"))).put("awayShield", crest(p.optString("url_img_visitante"))))
        }
        // Un partido no disputado puede carecer de equipos; no se inventan marcadores.
        check(source.length() > 0) { "RFFM: no se encontraron partidos de la jornada" }
        return JSONObject().put("round", n).put("date", result.optString("fecha_jornada"))
            .put("rounds", rounds).put("results", games)
    }
}
