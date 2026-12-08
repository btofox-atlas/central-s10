package com.centrals10.app

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder

/**
 * Um destino para a navegação: coordenadas (quando dá para descobrir) ou um endereço em texto.
 * [consulta] é o que vai para a busca do Waze/Maps quando não há coordenadas.
 */
data class Destino(
    val consulta: String,
    val lat: Double? = null,
    val lon: Double? = null,
    val nome: String? = null,
) {
    val temCoordenadas get() = lat != null && lon != null

    fun descricao(): String = nome?.takeIf { it.isNotBlank() }
        ?: if (temCoordenadas && consulta.isBlank()) "%.5f, %.5f".format(lat, lon) else consulta

    fun paraJson(): JSONObject = JSONObject().apply {
        put("tipo", "destino")
        put("consulta", consulta)
        if (lat != null) put("lat", lat)
        if (lon != null) put("lon", lon)
        if (nome != null) put("nome", nome)
    }

    companion object {
        fun deJson(j: JSONObject) = Destino(
            consulta = j.optString("consulta", ""),
            lat = if (j.has("lat")) j.getDouble("lat") else null,
            lon = if (j.has("lon")) j.getDouble("lon") else null,
            nome = j.optString("nome").takeIf { it.isNotBlank() },
        )
    }
}

/**
 * Entende o que foi compartilhado: link do Google Maps (inclusive maps.app.goo.gl), link do Waze,
 * localização do WhatsApp, geo:, ou só um endereço escrito. Roda fora da tela principal (usa internet
 * para abrir links curtos).
 */
object Interpretador {
    private val reUrl = Regex("""https?://[^\s<>"]+""")
    private val reNum = """(-?\d{1,3}\.\d+)"""

    fun interpretar(textoOriginal: String): Destino {
        val texto = textoOriginal.trim()
        if (texto.startsWith("geo:", ignoreCase = true)) return deGeo(texto)

        val semLinks = reUrl.replace(texto, " ").lines().map { it.trim() }.filter { it.isNotEmpty() }
        val nome = semLinks.firstOrNull()

        for (m in reUrl.findAll(texto)) {
            val url = m.value.trimEnd(')', '.', ',', ';')
            coordenadas(url)?.let { return Destino(semLinks.joinToString(", "), it.first, it.second, nome) }
            wazeGeohash(url)?.let { return Destino(semLinks.joinToString(", "), it.first, it.second, nome) }
            val final = expandir(url) ?: continue
            coordenadas(final)?.let { return Destino(semLinks.joinToString(", "), it.first, it.second, nome) }
            wazeGeohash(final)?.let { return Destino(semLinks.joinToString(", "), it.first, it.second, nome) }
            consultaDaUrl(final)?.let { return Destino(it, null, null, nome ?: it) }
        }

        // Sem link: o próprio texto é o endereço. Coordenadas soltas ("-23.5, -46.6") também valem.
        val tudo = semLinks.joinToString(", ").ifBlank { texto }
        Regex("""^\s*$reNum\s*,\s*$reNum\s*$""").find(tudo)?.let {
            return Destino("", it.groupValues[1].toDouble(), it.groupValues[2].toDouble(), null)
        }
        return Destino(tudo, null, null, null)
    }

    private val reMapa = Regex("""(?i)(maps\.app\.goo\.gl|goo\.gl/maps|google\.[a-z.]+/maps|maps\.google\.|waze\.com)""")
    private val reCoordSolta = Regex("""(-?\d{1,2}\.\d{3,})\s*,\s*(-?\d{1,3}\.\d{3,})""")

    /**
     * Procura um lugar dentro de uma mensagem (WhatsApp etc.): link de mapa ou coordenadas.
     * Devolve null se a mensagem não tem nada de localização. Pode usar a internet (links curtos).
     */
    fun destinoNaMensagem(texto: String): Destino? {
        for (m in reUrl.findAll(texto)) {
            val url = m.value.trimEnd(')', '.', ',', ';')
            if (!reMapa.containsMatchIn(url)) continue
            val d = try { interpretar(url) } catch (_: Exception) { continue }
            if (d.temCoordenadas || d.consulta.isNotBlank() && !d.consulta.startsWith("http")) return d
        }
        reCoordSolta.find(reUrl.replace(texto, " "))?.let {
            val lat = it.groupValues[1].toDouble(); val lon = it.groupValues[2].toDouble()
            if (lat in -90.0..90.0 && lon in -180.0..180.0) return Destino("", lat, lon, null)
        }
        return null
    }

    /** geo:lat,lon  |  geo:0,0?q=lat,lon(Nome)  |  geo:0,0?q=Rua X, 123 */
    fun deGeo(geo: String): Destino {
        val d = decodificar(geo)
        val q = Regex("""[?&]q=([^&]*)""").find(d)?.groupValues?.get(1)?.trim()
        if (!q.isNullOrBlank()) {
            Regex("""^$reNum\s*,\s*$reNum\s*(?:\((.*)\))?""").find(q)?.let {
                return Destino("", it.groupValues[1].toDouble(), it.groupValues[2].toDouble(),
                    it.groupValues[3].takeIf { n -> n.isNotBlank() })
            }
            return Destino(q, null, null, null)
        }
        Regex("""^geo:$reNum,$reNum""", RegexOption.IGNORE_CASE).find(d)?.let {
            val la = it.groupValues[1].toDouble(); val lo = it.groupValues[2].toDouble()
            if (la != 0.0 || lo != 0.0) return Destino("", la, lo, null)
        }
        return Destino(d.removePrefix("geo:"), null, null, null)
    }

    fun coordenadas(url: String): Pair<Double, Double>? {
        val d = decodificar(url)
        val padroes = listOf(
            Regex("""!3d$reNum!4d$reNum"""),                                    // lugar exato no Google Maps
            Regex("""[?&](?:q|ll|query|destination|daddr|center)=(?:loc:)?$reNum\s*,\s*$reNum"""),
            Regex("""/dir/[^/]*/$reNum,\s*$reNum"""),
            Regex("""@$reNum,$reNum"""),                                        // centro do mapa (último recurso)
        )
        for (p in padroes) p.find(d)?.let { return it.groupValues[1].toDouble() to it.groupValues[2].toDouble() }
        return null
    }

    /** Google Maps: /maps/place/Rua+X,+123/  ou  ?q=Rua+X */
    private fun consultaDaUrl(url: String): String? {
        val d = decodificar(url)
        Regex("""/maps/place/([^/@?]+)""").find(d)?.let { return it.groupValues[1].replace('+', ' ').trim() }
        Regex("""[?&](?:q|query|daddr)=([^&]+)""").find(d)?.let { return it.groupValues[1].replace('+', ' ').trim() }
        return null
    }

    /** Links de compartilhar do Waze: https://waze.com/ul/h<geohash> */
    fun wazeGeohash(url: String): Pair<Double, Double>? {
        val m = Regex("""waze\.com/ul/h([0-9b-hjkmnp-z]{5,})""").find(url) ?: return null
        return geohash(m.groupValues[1])
    }

    private fun geohash(h: String): Pair<Double, Double> {
        val base = "0123456789bcdefghjkmnpqrstuvwxyz"
        var latMin = -90.0; var latMax = 90.0; var lonMin = -180.0; var lonMax = 180.0
        var par = true
        for (ch in h) {
            val v = base.indexOf(ch)
            for (bit in 4 downTo 0) {
                val um = (v shr bit) and 1 == 1
                if (par) { val m = (lonMin + lonMax) / 2; if (um) lonMin = m else lonMax = m }
                else { val m = (latMin + latMax) / 2; if (um) latMin = m else latMax = m }
                par = !par
            }
        }
        return (latMin + latMax) / 2 to (lonMin + lonMax) / 2
    }

    /** Segue os redirecionamentos de um link curto e devolve o endereço final. */
    private fun expandir(url: String): String? = try {
        var atual = url
        repeat(8) {
            val c = URL(atual).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 5000; c.readTimeout = 5000
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) CentralS10")
            val codigo = c.responseCode
            val prox = c.getHeaderField("Location")
            c.disconnect()
            if (codigo in 300..399 && prox != null) atual = URL(URL(atual), prox).toString() else return atual
        }
        atual
    } catch (e: Exception) { null }

    private fun decodificar(s: String) = try { URLDecoder.decode(s, "UTF-8") } catch (e: Exception) { s }
}
