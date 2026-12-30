package es.eldesfibrilador.tv

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Locale

object SitesReader {
    private const val URL = "https://sites.google.com/view/eldesfibrilador/fdt/fdt-temp-2627"
    private const val PRESEASON_URL = "https://sites.google.com/view/eldesfibrilador/fdt/pretemporada-fdt"
    private const val MADCUP_URL = "https://sites.google.com/view/eldesfibrilador/torneos/madcup-26"
    private const val AVILA_URL = "https://sites.google.com/view/eldesfibrilador/torneos/torneo-avila"

    fun readMatches(): JSONArray = readPage(URL, false)
    fun readPreseason(): JSONArray = readPage(PRESEASON_URL, true)
    fun readMadcup(): JSONArray = readTournament(MADCUP_URL, false)
    fun readAvila(): JSONArray = readTournament(AVILA_URL, true)

    fun readUpcoming(): JSONArray {
        val url = "https://sites.google.com/view/eldesfibrilador/torneos/proximos-torneos"
        val doc = Jsoup.connect(url).userAgent("Mozilla/5.0").timeout(30000).get()
        val result = JSONArray()
        val leaves = doc.select("section").filter { it.select("section").size <= 1 }
        val sections = leaves.ifEmpty { doc.select("[role=main], main").ifEmpty { listOf(doc.body()) } }
        for (section in sections) {
            if (section.parents().any { it.tagName() in setOf("header", "footer", "nav") || it.attr("role") in setOf("banner", "navigation", "contentinfo") }) continue
            val blocks = JSONArray()
            val seen = mutableSetOf<String>()
            for (el in section.select("h1,h2,h3,h4,h5,h6,p,li,[role=heading],[role=paragraph],img[src]")) {
                if (el.tagName() == "img") {
                    val src = el.absUrl("src")
                    if (src.startsWith("https://") && seen.add(src)) blocks.put(JSONObject().put("image", src))
                } else {
                    if (el.select("h1,h2,h3,h4,h5,h6,p,li,[role=heading],[role=paragraph]").any { it != el }) continue
                    val text = el.text().trim()
                    if (text.isNotBlank() && seen.add(text)) blocks.put(JSONObject().put("text", text))
                }
            }
            if (blocks.length() > 0) result.put(blocks)
        }
        check(result.length() > 0) { "No se encontró contenido de próximos torneos (secciones: ${sections.size}, página: ${doc.title()})" }
        return result
    }

    // V8.3: encabezados independientes del lector de partidos.
    fun readTournamentHeader(competition: String): String {
        val url = when (competition) {
            "madcup" -> MADCUP_URL
            "avila" -> AVILA_URL
            else -> return ""
        }
        val doc = Jsoup.connect(url).userAgent("Mozilla/5.0").timeout(15000).get()
        val roots = doc.select("header, [role=banner], .B5Iq2e")
        val pattern = Regex("""url\(\s*['"]?(https://[^'"\s)]+)['"]?\s*\)""")
        for (root in roots) {
            for (element in root.getAllElements()) {
                val candidate = pattern.find(element.attr("style"))?.groupValues?.get(1)
                if (candidate != null) return candidate
            }
            for (element in root.select("img[src]")) {
                val candidate = element.absUrl("src")
                if (candidate.startsWith("https://") && element.attr("width").toIntOrNull()?.let { it >= 300 } == true) return candidate
            }
        }
        return ""
    }

    private fun readPage(url: String, preseason: Boolean): JSONArray {
        val doc = Jsoup.connect(url).userAgent("Mozilla/5.0").timeout(30000).get()
        val matches = mutableListOf<JSONObject>()
        val round = Regex("""\bJORNADA\s+(\d+)\b""", RegexOption.IGNORE_CASE)
        val friendly = Regex("""\bAMISTOSO\b""", RegexOption.IGNORE_CASE)
        val date = Regex("""\b\d{1,2}/\d{1,2}/\d{4}\b""")
        val score = Regex("""^(.+?)\s+(\d+)\s+(.+?)\s+(\d+)$""")
        val headingPattern = if (preseason) friendly else round
        for (section in doc.select("section")) {
            val texts = section.select("h1,h2,h3,h4,p,[role=heading],[role=paragraph]")
                .map { it.text().trim() }.filter { it.isNotBlank() }.distinct()
            val heading = texts.firstOrNull { headingPattern.containsMatchIn(it) } ?: continue
            val number = if (preseason) matches.size + 1 else round.find(heading)!!.groupValues[1].toInt()
            val matchDate = date.find(heading)?.value ?: if (preseason) {
                texts.firstNotNullOfOrNull { date.find(it)?.value } ?: ""
            } else ""
            val rest = !preseason && (heading.contains("DESCANSO", true) || texts.any { it.contains("DESCANSO", true) })
            val description = texts.filter { it != heading && !headingPattern.containsMatchIn(it) && (!preseason || it != matchDate) }.joinToString(" · ")
            val result = score.matchEntire(description)
            val images = section.select("img[src]").map { it.absUrl("src") }.filter { it.startsWith("https://") }.distinct()
            val videos = videosIn(section)
            val status = when {
                rest -> "Descanso"
                result != null -> "Disputado"
                preseason && videos.isNotEmpty() -> "Disputado"
                else -> "Pendiente"
            }
            matches.add(JSONObject().put("round", number)
                .put("type", if (preseason) "Amistoso" else "Jornada")
                .put("date", matchDate).put("description", if (rest) "Jornada de descanso" else description)
                .put("home", result?.groupValues?.get(1) ?: "")
                .put("away", result?.groupValues?.get(3) ?: "")
                .put("score", if (result != null) "${result.groupValues[2]} - ${result.groupValues[4]}" else "")
                .put("status", status).put("image", images.firstOrNull() ?: "").put("videos", JSONArray(videos)))
        }
        check(matches.isNotEmpty()) { if (preseason) "No se encontraron partidos amistosos" else "No se encontraron jornadas" }
        if (!preseason) return JSONArray(matches.distinctBy { it.getInt("round") }.sortedByDescending { it.getInt("round") })
        val dateFormat = SimpleDateFormat("dd/MM/yyyy", Locale("es", "ES"))
        dateFormat.isLenient = false
        val sorted = matches.distinctBy { it.optString("date") + "|" + it.optString("description") + "|" + it.optString("videos") }
            .sortedByDescending { try { dateFormat.parse(it.optString("date"))?.time ?: 0L } catch (_: Exception) { 0L } }
        sorted.forEachIndexed { index, match -> match.put("round", sorted.size - index) }
        return JSONArray(sorted)
    }

    private fun videosIn(section: Element): List<String> = section.select("iframe[src],a[href]").mapNotNull {
        val videoUrl = it.absUrl(if (it.tagName() == "iframe") "src" else "href")
        try {
            val uri = URI(videoUrl)
            val host = uri.host ?: ""
            val id = when {
                host in listOf("www.youtube.com", "youtube.com", "www.youtube-nocookie.com") && uri.path.startsWith("/embed/") -> uri.path.substringAfter("/embed/")
                host in listOf("www.youtube.com", "youtube.com", "m.youtube.com") && uri.path.startsWith("/shorts/") -> uri.path.substringAfter("/shorts/").substringBefore('/')
                host == "youtu.be" -> uri.path.trim('/')
                host in listOf("www.youtube.com", "youtube.com") -> uri.rawQuery?.split('&')?.firstOrNull { q -> q.startsWith("v=") }?.substringAfter("v=") ?: ""
                else -> ""
            }
            if (id.matches(Regex("[A-Za-z0-9_-]{11}"))) "https://www.youtube.com/watch?v=$id" else null
        } catch (_: Exception) { null }
    }.distinct()

    private fun readTournament(url: String, avila: Boolean): JSONArray {
        val doc = Jsoup.connect(url).userAgent("Mozilla/5.0").timeout(30000).get()
        val matches = mutableListOf<JSONObject>()
        val seen = mutableSetOf<String>()
        var phase = ""
        val phasePattern = Regex("""^(FASE\b.*|OCTAVOS.*|CUARTOS.*|SEMIFINAL(?:ES)?|FINAL|TERCER.*)$""", RegexOption.IGNORE_CASE)
        val scorePattern = Regex("""^(.+?)\s+(\d+)\s+(.+?)\s+(\d+)$""")
        val datePattern = Regex("""\b\d{1,2}/\d{1,2}/\d{4}\b""")
        fun add(description: String, home: String, away: String, score: String, image: String, videos: List<String>, date: String, shield: String = "") {
            val key = if (avila && home.isNotBlank() && away.isNotBlank()) "$phase|$home|$away|$date" else videos.joinToString("|")
            if (!seen.add(key)) return
            matches.add(JSONObject().put("round", matches.size + 1).put("type", "Partido")
                .put("phase", phase).put("team", if (avila) "VALDELUZ" else "FDT")
                .put("date", date).put("description", description).put("home", home).put("away", away)
                .put("score", score).put("image", image).put("shield", shield).put("videos", JSONArray(videos))
                .put("status", if (score.isNotBlank() || videos.isNotEmpty()) "Disputado" else "Pendiente"))
        }
        // Google Sites normally stores each content block in a leaf section.
        for (section in doc.select("section").filter { section -> section.select("section").size <= 1 }) {
            val texts = section.select("h1,h2,h3,h4,p,[role=heading],[role=paragraph]")
                .map { it.text().trim() }.filter { it.isNotBlank() }.distinct()
            texts.firstOrNull { phasePattern.matches(it) }?.let { phase = it }
            val videos = videosIn(section)
            if (!avila) {
                for (video in videos) {
                    val fallback = "Vídeo ${matches.size + 1}"
                    add(youtubeTitle(video) ?: fallback, "", "", "", "", listOf(video), "")
                }
                continue
            }
            val matchDate = texts.firstNotNullOfOrNull { datePattern.find(it)?.value } ?: ""
            val teams = texts.filter { !phasePattern.matches(it) && it != matchDate && !it.matches(Regex("""(?i)PARTIDO\s+\d+""")) }
            val teamIndex = teams.indexOfFirst { it.contains("VALDELUZ", true) }
            if (teamIndex < 0) continue
            val combined = scorePattern.matchEntire(teams.joinToString(" "))
            val pending = Regex("""(?i)^(.+?)\s+(VALDELUZ)\s*$|^(VALDELUZ)\s+(.+)$""").matchEntire(teams.joinToString(" "))
            val pendingHome = pending?.let { it.groupValues[1].ifBlank { it.groupValues[3] } }.orEmpty()
            val pendingAway = pending?.let { it.groupValues[2].ifBlank { it.groupValues[4] } }.orEmpty()
            val home = combined?.groupValues?.get(1) ?: pendingHome.ifBlank { teams.getOrNull(0).orEmpty() }
            val away = combined?.groupValues?.get(3) ?: pendingAway.ifBlank { teams.getOrNull(1).orEmpty() }
            if (away.isBlank()) continue
            val score = if (combined != null) "${combined.groupValues[2]} - ${combined.groupValues[4]}" else ""
            val pictures = section.select("img[src]")
                .filter { it.absUrl("src").startsWith("https://") }
                .distinctBy { it.absUrl("src") }
            fun ratio(img: Element): Double {
                val w = img.attr("width").toDoubleOrNull() ?: 0.0
                val h = img.attr("height").toDoubleOrNull() ?: 0.0
                return if (h > 0) w / h else 0.0
            }
            val thumbnail = pictures.firstOrNull { ratio(it) >= 1.4 }
                ?: if (videos.isEmpty()) pictures.lastOrNull() else null
            val shield = pictures.firstOrNull { it != thumbnail && ratio(it) in 0.5..1.35 }
                ?: pictures.firstOrNull { it != thumbnail }
            add("$home - $away", home, away, score, thumbnail?.absUrl("src").orEmpty(), videos, matchDate, shield?.absUrl("src").orEmpty())
        }
        check(matches.isNotEmpty()) { "No se encontraron partidos del torneo" }
        return JSONArray(matches)
    }

    fun readInstagram(): JSONArray {
        val doc = Jsoup.connect("https://sites.google.com/view/eldesfibrilador/fdt/instagram").userAgent("Mozilla/5.0").timeout(30000).get()
        val videos = mutableListOf<String>()
        for (section in doc.select("section")) {
            videos.addAll(videosIn(section))
            for (embed in section.select("[data-code]")) {
                videos.addAll(videosIn(Jsoup.parseBodyFragment(embed.attr("data-code"), doc.baseUri()).body()))
            }
        }
        val unique = videos.distinct().ifEmpty { videosIn(doc.body()) }
        check(unique.isNotEmpty()) { "No se encontraron vídeos de Instagram" }
        return JSONArray(unique.mapIndexed { i, video -> JSONObject().put("id", video.substringAfter("v=")).put("title", youtubeTitle(video) ?: "Vídeo ${i + 1}") })
    }

    fun readMarco(): JSONArray {
        val doc = Jsoup.connect("https://sites.google.com/view/eldesfibrilador/el-rincon-de-marco").userAgent("Mozilla/5.0").timeout(30000).get()
        val result = JSONArray()
        var name = ""
        var shield = ""
        var pendingShield = ""
        val photos = mutableListOf<String>()
        fun flush() {
            if (name.isNotBlank() && photos.isNotEmpty()) result.put(JSONObject().put("name", name).put("shield", shield).put("photos", JSONArray(photos.distinct())))
            photos.clear()
        }
        val sections = doc.select("section").filter { it.select("section").size <= 1 }
        for ((index, section) in sections.withIndex()) {
            val images = section.select("img[src]").map { it.absUrl("src") }.filter { it.startsWith("https://") }.distinct()
            val heading = section.select("p,h2,h3,h4,[role=heading],[role=paragraph]").map { it.text().trim() }.firstOrNull { it.length in 2..100 && !it.contains("RINCÓN", true) && !it.contains("RINCON", true) && !it.contains("TEMPORADA", true) }
            if (heading != null) {
                flush()
                name = heading
                shield = pendingShield
                pendingShield = ""
                photos.addAll(images)
            } else if (images.isNotEmpty()) {
                val next = sections.getOrNull(index + 1)
                val nextHeading = next?.select("p,h2,h3,h4,[role=heading],[role=paragraph]")?.any { it.text().trim().length in 2..100 } == true
                if (images.size == 1 && nextHeading) pendingShield = images.first()
                else if (name.isNotBlank()) photos.addAll(images)
            }
        }
        flush()
        check(result.length() > 0) { "No se encontraron álbumes en El rincón de Marco" }
        return result
    }

    private fun youtubeTitle(video: String): String? = try {
        val response = Jsoup.connect("https://www.youtube.com/oembed").data("url", video).data("format", "json")
            .ignoreContentType(true).timeout(5000).execute().body()
        JSONObject(response).optString("title").takeIf { it.isNotBlank() }
    } catch (_: Exception) { null }
}
