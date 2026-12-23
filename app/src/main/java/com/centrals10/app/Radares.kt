package com.centrals10.app

import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot

/**
 * Rádio: radares de velocidade do OpenStreetMap (reserva do Waze), em segundo plano.
 * Baixa os radares num raio de ~40 km de onde o carro está (guarda por 7 dias) e avisa com voz e cartão
 * quando um radar está logo à frente. Padrão: só avisa se a velocidade passar do limite do radar.
 */
object Radares {
    private const val TAG = "CentralS10"
    data class Radar(val lat: Double, val lon: Double, val limite: Int?, val direcao: Double?)

    @Volatile var situacao = "Radares: esperando o GPS"; private set
    private var lista: List<Radar> = emptyList()
    private var centroLat = 0.0; private var centroLon = 0.0; private var baixadoEm = 0L
    private var baixando = false
    private val avisados = HashMap<Radar, Long>()
    private var app: Context? = null

    fun iniciar(c: Context) {
        if (app != null) return
        app = c.applicationContext
        carregar(c)
        try {
            val lm = c.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            @Suppress("MissingPermission")
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, ouvinte, Looper.getMainLooper())
        } catch (e: Exception) { situacao = "Radares: sem permissão de localização" }
    }

    private val ouvinte = object : LocationListener {
        override fun onLocationChanged(l: Location) { try { novaPosicao(l) } catch (e: Exception) { Log.w(TAG, "radar: $e") } }
        @Deprecated("API antiga") override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
        override fun onProviderEnabled(p: String) {}
        override fun onProviderDisabled(p: String) {}
    }

    private fun metros(aLat: Double, aLon: Double, bLat: Double, bLon: Double) =
        hypot((aLon - bLon) * 111320.0 * cos(Math.toRadians(aLat)), (aLat - bLat) * 110540.0)

    private fun rumoAte(aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double {
        val r = Math.toDegrees(atan2((bLon - aLon) * cos(Math.toRadians(aLat)), bLat - aLat))
        return (r + 360) % 360
    }

    private fun diferenca(a: Double, b: Double): Double { val d = abs(a - b) % 360; return if (d > 180) 360 - d else d }

    private fun novaPosicao(l: Location) {
        val c = app ?: return
        if (Prefs.radarModo(c) == Prefs.RADAR_NAO) { situacao = "Radares: desligado"; return }
        // dados velhos ou longe de onde estão: baixa de novo
        val longe = baixadoEm == 0L || metros(l.latitude, l.longitude, centroLat, centroLon) > 25_000
        val velho = System.currentTimeMillis() - baixadoEm > 7 * 86400_000L
        if ((longe || velho) && !baixando) baixar(c, l.latitude, l.longitude)

        val velObd = Obd.valor("vel")
        val kmh = velObd ?: if (l.hasSpeed()) l.speed * 3.6 else 0.0
        if (kmh < 20 || !l.hasBearing()) return
        val rumo = l.bearing.toDouble()
        val alcance = maxOf(250.0, kmh / 3.6 * 12)   // ~12 s antes
        val agora = System.currentTimeMillis()
        for (r in lista) {
            val d = metros(l.latitude, l.longitude, r.lat, r.lon)
            if (d > alcance || d < 15) continue
            if (diferenca(rumoAte(l.latitude, l.longitude, r.lat, r.lon), rumo) > 30) continue      // não está à frente
            if (r.direcao != null && diferenca(r.direcao, rumo) > 60) continue                      // radar do outro sentido
            if (agora - (avisados[r] ?: 0L) < 5 * 60_000L) continue
            val acima = r.limite != null && kmh > r.limite + 3
            avisados[r] = agora
            if (Prefs.radarModo(c) == Prefs.RADAR_ACIMA && !acima) {
                // 23/12/2026: em Ponta Grossa "não avisou nenhuma vez" e o diário não dizia nada: anota mesmo sem avisar.
                Diario.anotar("radar a ${d.toInt()} m: limite ${r.limite ?: "?"}, você a ${kmh.toInt()} km/h (dentro do limite: sem aviso)")
                continue
            }
            val texto = when {
                acima -> "Radar à frente! Limite ${r.limite}, você está a ${kmh.toInt()}."
                r.limite != null -> "Radar à frente, limite ${r.limite}."
                else -> "Radar à frente."
            }
            Diario.anotar("radar a ${d.toInt()} m: limite ${r.limite ?: "?"}, você a ${kmh.toInt()} km/h, avisou")
            Voz.falar(c, texto)
            Pilulas.mostrar(c, Pilulas.Aviso("Radar a ${(d / 10).toInt() * 10} m", texto,
                if (acima) Pilulas.Nivel.PERIGO else Pilulas.Nivel.ATENCAO, "radar", fixo = false, grupo = "radar", segundos = 12))
        }
    }

    // ---------------- dados ----------------
    private fun arquivo(c: Context) = File(c.filesDir, "radares.json")

    private fun carregar(c: Context) {
        try {
            val j = JSONObject(arquivo(c).readText())
            centroLat = j.getDouble("lat"); centroLon = j.getDouble("lon"); baixadoEm = j.getLong("hora")
            lista = ler(j.getJSONArray("lista"))
            situacao = "Radares: ${lista.size} na região (lista de ${dias()})"
        } catch (_: Exception) { situacao = "Radares: nenhuma lista guardada ainda" }
        Diario.anotar(situacao.replace("Radares:", "radares:"))
    }

    private fun dias(): String {
        val d = ((System.currentTimeMillis() - baixadoEm) / 86400_000L).toInt()
        return if (d == 0) "hoje" else "$d dia(s) atrás"
    }

    private fun ler(a: JSONArray) = (0 until a.length()).map {
        val o = a.getJSONObject(it)
        Radar(o.getDouble("lat"), o.getDouble("lon"), if (o.has("lim")) o.getInt("lim") else null,
            if (o.has("dir")) o.getDouble("dir") else null)
    }

    /** "60", "60 km/h" -> 60. Outros formatos (ex. "BR:urban") -> null. */
    fun limite(s: String?): Int? = s?.trim()?.let { Regex("""^(\d{2,3})(\s*km/h)?$""").find(it)?.groupValues?.get(1)?.toInt() }

    /** Direção em graus ("90", "NE"); "forward"/"backward" não dá para usar sem a rua -> null. */
    fun direcao(s: String?): Double? {
        val t = s?.trim()?.uppercase() ?: return null
        t.toDoubleOrNull()?.let { return (it + 360) % 360 }
        val nomes = listOf("N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW")
        val i = nomes.indexOf(t)
        return if (i >= 0) i * 22.5 else null
    }

    private fun baixar(c: Context, lat: Double, lon: Double) {
        baixando = true
        situacao = "Radares: baixando a lista da região…"
        Thread {
            try {
                val b = "%.3f,%.3f,%.3f,%.3f".format(Locale.US, lat - 0.4, lon - 0.4, lat + 0.4, lon + 0.4)
                val q = "[out:json][timeout:60];(node[highway=speed_camera]($b);node[enforcement=maxspeed]($b););out;"
                // POST (o GET às vezes dá "502"); até 3 tentativas
                var texto: String? = null
                var erro: Exception? = null
                for (tentativa in 1..3) {
                    try {
                        val con = URL("https://overpass-api.de/api/interpreter").openConnection() as HttpURLConnection
                        con.connectTimeout = 15_000; con.readTimeout = 90_000
                        con.requestMethod = "POST"; con.doOutput = true
                        con.setRequestProperty("User-Agent", "CentralS10/1.0")
                        con.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                        con.outputStream.use { it.write(("data=" + URLEncoder.encode(q, "UTF-8")).toByteArray()) }
                        texto = try { con.inputStream.bufferedReader().readText() } finally { con.disconnect() }
                        break
                    } catch (e: Exception) { erro = e; Thread.sleep(5000L * tentativa) }
                }
                if (texto == null) throw erro ?: IllegalStateException("sem resposta")
                val el = JSONObject(texto).getJSONArray("elements")
                val saida = JSONArray()
                for (i in 0 until el.length()) {
                    val e = el.getJSONObject(i)
                    if (!e.has("lat")) continue
                    val t = e.optJSONObject("tags") ?: JSONObject()
                    val o = JSONObject().put("lat", e.getDouble("lat")).put("lon", e.getDouble("lon"))
                    limite(t.optString("maxspeed").ifBlank { null })?.let { o.put("lim", it) }
                    direcao(t.optString("direction").ifBlank { null })?.let { o.put("dir", it) }
                    saida.put(o)
                }
                val j = JSONObject().put("lat", lat).put("lon", lon).put("hora", System.currentTimeMillis()).put("lista", saida)
                arquivo(c).writeText(j.toString())
                lista = ler(saida); centroLat = lat; centroLon = lon; baixadoEm = System.currentTimeMillis()
                situacao = "Radares: ${lista.size} na região (lista de hoje)"
                Diario.anotar("radares: lista baixada, ${lista.size} na região")
            } catch (e: Exception) {
                Log.w(TAG, "radares: $e")
                situacao = "Radares: não consegui baixar (${e.message}). Tento de novo depois."
                Diario.anotar("radares: não consegui baixar a lista (${e.message}); guardados: ${lista.size}")
                if (lista.isEmpty()) { centroLat = lat; centroLon = lon }
                baixadoEm = if (lista.isEmpty()) System.currentTimeMillis() - 7 * 86400_000L + 10 * 60_000L else baixadoEm
            } finally { baixando = false }
        }.start()
    }
}
