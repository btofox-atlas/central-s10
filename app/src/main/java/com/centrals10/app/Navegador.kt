package com.centrals10.app

import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.util.Log
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/**
 * Rádio: navegação dentro do próprio app (mapa na tela inicial), sem abrir o Waze.
 * Endereço -> coordenadas: Nominatim (OpenStreetMap). Rota: OSRM. Voz: TextToSpeech.
 * Sem trânsito em tempo real: para isso continua o botão "Abrir no Waze".
 */
object Navegador {
    private const val TAG = "CentralS10"
    private const val UA = "CentralS10/1.0 (app pessoal de navegacao)"
    private val h = Handler(Looper.getMainLooper())

    @Volatile var ativo = false; private set
    @Volatile var destino: Destino? = null; private set
    @Volatile var rota: Rota? = null; private set
    @Volatile var progresso: Rota.Progresso? = null; private set
    @Volatile var situacao = ""; private set          // "Calculando a rota…", erros
    @Volatile var posicao: Location? = null; private set
    @Volatile var rumo = 0f; private set               // para onde o carro aponta (graus)
    @Volatile var chegou = false; private set

    private val ouvintes = ArrayList<() -> Unit>()
    private var app: Context? = null
    private var tts: TextToSpeech? = null
    private var ttsPronto = false
    private var falados = HashSet<String>()
    private var foraContagem = 0
    private var ultimoCalculo = 0L
    private var calculando = false

    fun ouvir(f: () -> Unit) { ouvintes += f }
    fun pararDeOuvir(f: () -> Unit) { ouvintes -= f }
    private fun avisar() { h.post { ouvintes.toList().forEach { it() } } }

    /** Começa a navegar até o destino (busca o endereço se não tiver coordenadas). */
    fun iniciar(c: Context, d: Destino) {
        app = c.applicationContext
        destino = d; rota = null; progresso = null; chegou = false
        falados.clear(); foraContagem = 0
        ativo = true
        situacao = "Calculando a rota…"
        Prefs.addDestinoRecente(c, d)
        ligarGps(c)
        iniciarVoz(c)
        calcular()
        avisar()
    }

    fun encerrar() {
        ativo = false; rota = null; progresso = null; destino = null; situacao = ""
        app?.let { desligarGps(it) }
        avisar()
    }

    private fun calcular() {
        val c = app ?: return
        if (calculando) return
        calculando = true; ultimoCalculo = System.currentTimeMillis()
        Thread {
            try {
                var d = destino ?: return@Thread
                if (!d.temCoordenadas) {
                    situacao = "Procurando o endereço…"; avisar()
                    d = geocodificar(d.consulta, posicao) ?: throw IllegalStateException("Endereço não encontrado: ${d.consulta}")
                    destino = d
                }
                // espera a posição (até 20 s)
                var espera = 0
                while (posicao == null && espera < 40) { situacao = "Esperando o GPS…"; avisar(); Thread.sleep(500); espera++ }
                val p = posicao ?: ultimaConhecida(c) ?: throw IllegalStateException("Sem posição do GPS")
                val caminho = "/driving/%.6f,%.6f;%.6f,%.6f?overview=full&geometries=polyline6&steps=true"
                    .format(Locale.US, p.longitude, p.latitude, d.lon, d.lat)
                // servidor principal do OSRM; se falhar, o do OpenStreetMap da Alemanha
                val r = try { Rota.deOsrm(baixar("https://router.project-osrm.org/route/v1$caminho")) }
                        catch (e: Exception) { Rota.deOsrm(baixar("https://routing.openstreetmap.de/routed-car/route/v1$caminho")) }
                if (!ativo) return@Thread
                rota = r; situacao = ""; foraContagem = 0
                atualizarProgresso()
                if (falados.isEmpty()) {
                    falar("Rota calculada. ${Rota.distTexto(r.distTotal).replace(" km", " quilômetros").replace(" m", " metros")}, " +
                        "cerca de ${minutos(r.tempoTotal)} minutos.")
                    falados += "inicio"
                }
            } catch (e: Exception) {
                Log.w(TAG, "nav: $e")
                situacao = "⚠️ " + (e.message ?: "Sem internet?")
                if (rota == null) h.postDelayed({ if (ativo && rota == null) calcular() }, 15_000L)
            } finally {
                calculando = false
                avisar()
            }
        }.start()
    }

    private fun minutos(s: Double) = Math.round(s / 60).coerceAtLeast(1)

    /** Texto curto da chegada: "14:32 · 12 km · 18 min". */
    fun resumoChegada(): String? {
        val pr = progresso ?: return null
        val chegada = java.text.SimpleDateFormat("HH:mm", Locale("pt", "BR")).format(java.util.Date(System.currentTimeMillis() + (pr.tempoFalta * 1000).toLong()))
        return "Chegada $chegada · ${Rota.distTexto(pr.falta)} · ${minutos(pr.tempoFalta)} min"
    }

    /** Minutos até chegar (para "Chego em X min"), ou null se não está navegando. */
    fun minutosParaChegar(): Long? = progresso?.let { if (ativo) minutos(it.tempoFalta) else null }

    // ---------------- GPS ----------------
    private val ouvinteGps = object : LocationListener {
        override fun onLocationChanged(l: Location) { novaPosicao(l) }
        @Deprecated("API antiga") override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
        override fun onProviderEnabled(p: String) {}
        override fun onProviderDisabled(p: String) {}
    }

    @Suppress("MissingPermission")
    private fun ligarGps(c: Context) {
        try {
            val lm = c.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            lm.removeUpdates(ouvinteGps)
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, ouvinteGps, Looper.getMainLooper())
            if (posicao == null) ultimaConhecida(c)?.takeIf { System.currentTimeMillis() - it.time < 120_000 }?.let { posicao = it }
        } catch (e: Exception) { situacao = "⚠️ Sem permissão de localização" }
    }

    private fun desligarGps(c: Context) {
        try { (c.getSystemService(Context.LOCATION_SERVICE) as LocationManager).removeUpdates(ouvinteGps) } catch (_: Exception) {}
    }

    @Suppress("MissingPermission")
    private fun ultimaConhecida(c: Context): Location? = try {
        val lm = c.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        lm.getLastKnownLocation(LocationManager.GPS_PROVIDER) ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
    } catch (_: Exception) { null }

    private fun novaPosicao(l: Location) {
        posicao = l
        if (l.hasBearing() && l.hasSpeed() && l.speed > 2.0f) rumo = l.bearing
        atualizarProgresso()
        avisar()
    }

    private fun atualizarProgresso() {
        val r = rota ?: return
        val l = posicao ?: return
        val pr = r.progresso(l.latitude, l.longitude, progresso?.indice ?: 0)
        progresso = pr
        val vel = if (l.hasSpeed()) l.speed.toDouble() else 0.0
        if (!(l.hasBearing() && vel > 2.0)) rumo = pr.rumoRota.toFloat()

        // saiu da rota: 3 posições seguidas a mais de 45 m (e precisão boa) -> recalcula
        if (pr.fora > 45 && (!l.hasAccuracy() || l.accuracy < 40)) foraContagem++ else foraContagem = 0
        if (foraContagem >= 3 && System.currentTimeMillis() - ultimoCalculo > 12_000) {
            foraContagem = 0
            situacao = "Recalculando…"
            falar("Recalculando a rota.")
            calcular()
            return
        }
        // chegada
        if (pr.falta < 30 && !chegou) {
            chegou = true
            falar("Você chegou ao destino.")
            h.postDelayed({ if (chegou) encerrar() }, 60_000L)
            return
        }
        // voz: aviso antes (uma vez) e na hora da manobra
        val passo = r.passos.getOrNull(pr.proximo) ?: return
        if (passo.tipo == "arrive") return
        val longe = maxOf(350.0, vel * 22)
        val perto = maxOf(70.0, vel * 6)
        val chave = "${pr.proximo}@${passo.lat}"
        if (pr.ateProximo in perto..longe && "$chave-1" !in falados && pr.ateProximo > 150) {
            falados += "$chave-1"; falar(Rota.aviso(passo, pr.ateProximo))
        } else if (pr.ateProximo < perto && "$chave-2" !in falados) {
            falados += "$chave-1"; falados += "$chave-2"
            val depois = r.passos.getOrNull(pr.proximo + 1)
            val emSeguida = if (depois != null && depois.tipo != "arrive" && depois.noTrajeto - passo.noTrajeto < 120)
                ", e em seguida, " + Rota.instrucao(depois).replaceFirstChar { it.lowercase() } else ""
            falar(Rota.instrucao(passo) + emSeguida)
        }
    }

    // ---------------- voz ----------------
    private fun iniciarVoz(c: Context) {
        if (tts != null) return
        tts = TextToSpeech(c.applicationContext) { st ->
            ttsPronto = st == TextToSpeech.SUCCESS
            if (ttsPronto) tts?.language = Locale("pt", "BR")
        }
    }

    private fun falar(t: String) {
        if (!Prefs.navVoz(app ?: return)) return
        h.post { if (ttsPronto) tts?.speak(t, TextToSpeech.QUEUE_FLUSH, null, "nav") }
    }

    // ---------------- internet ----------------
    private fun baixar(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 15_000
        c.setRequestProperty("User-Agent", UA)
        try {
            if (c.responseCode !in 200..299) throw IllegalStateException("Servidor de rotas respondeu ${c.responseCode}")
            return c.inputStream.bufferedReader().readText()
        } finally { c.disconnect() }
    }

    /** Endereço -> coordenadas (Nominatim, só Brasil, perto de onde o carro está). */
    fun geocodificar(texto: String, perto: Location?): Destino? {
        val q = URLEncoder.encode(texto, "UTF-8")
        var url = "https://nominatim.openstreetmap.org/search?format=jsonv2&limit=1&countrycodes=br&accept-language=pt-BR&q=$q"
        if (perto != null) url += "&viewbox=%.3f,%.3f,%.3f,%.3f".format(Locale.US,
            perto.longitude - 1.5, perto.latitude + 1.5, perto.longitude + 1.5, perto.latitude - 1.5)
        val a = JSONArray(baixar(url))
        if (a.length() == 0) return null
        val o = a.getJSONObject(0)
        val nome = o.optString("name").ifBlank { o.optString("display_name").substringBefore(",") }
        return Destino(texto, o.getString("lat").toDouble(), o.getString("lon").toDouble(), nome.ifBlank { texto })
    }
}
