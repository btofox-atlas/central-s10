package com.centrals10.app

import android.annotation.SuppressLint
import android.content.Context
import android.location.LocationManager
import android.os.Handler
import android.os.HandlerThread
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * "Onde está a S10?" (17/12/2026): o celular pede a posição pelo Apps Script do diário (mesmo endereço secreto);
 * o rádio, com a chave ligada e internet (Wi-Fi ou 4G do chip), pergunta ao script a cada 1 min se tem pedido
 * (resposta de poucos bytes) e só então manda posição, velocidade e temperatura do motor.
 * Ao desligar a chave manda a última posição uma vez (fica no celular como "estacionada aqui").
 * Nada é mandado o tempo todo.
 */
object Localizar {
    private const val INTERVALO = 60_000L
    private var app: Context? = null
    private val linhaH by lazy { HandlerThread("localizar").apply { start() } }
    private val h by lazy { Handler(linhaH.looper) }

    fun iniciar(c: Context) {
        if (app != null) return
        app = c.applicationContext
        h.postDelayed(ciclo, 20_000L)
    }

    private val ciclo = object : Runnable {
        override fun run() {
            try { conferir() } catch (_: Exception) { }
            h.postDelayed(this, INTERVALO)
        }
    }

    private fun conferir() {
        val c = app ?: return
        val url = Prefs.diarioUrl(c) ?: return
        if (!Prefs.ehS10(c) || AcordarReceiver.desligando(c) || !InternetBt.temInternet(c)) return
        if (pegar("$url?a=ver").trim() != "pedido") return
        val ok = mandar(c, url, resposta = true)
        Diario.anotar("localizar: pedido do celular, posição ${if (ok) "mandada" else "NÃO mandada"}")
    }

    /** Chave desligada: manda a última posição uma vez (sem marcar como resposta). */
    fun aoDesligar() {
        val c = app ?: return
        val url = Prefs.diarioUrl(c) ?: return
        if (!Prefs.ehS10(c)) return
        h.post { try { mandar(c, url, resposta = false) } catch (_: Exception) { } }
    }

    private fun mandar(c: Context, url: String, resposta: Boolean): Boolean {
        val j = dados(c).put("resposta", resposta)
        return try { DiarioNuvem.postar(url, "LOCAL $j").trim().startsWith("ok") } catch (_: Exception) { false }
    }

    @SuppressLint("MissingPermission")
    fun dados(c: Context): JSONObject {
        val j = JSONObject().put("t", System.currentTimeMillis()).put("versao", BuildConfig.VERSION_NAME)
        try {
            val lm = c.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .mapNotNull { try { lm.getLastKnownLocation(it) } catch (_: Exception) { null } }
                .maxByOrNull { it.time }?.let { l ->
                    j.put("lat", l.latitude).put("lon", l.longitude).put("tPos", l.time)
                    if (l.hasAccuracy()) j.put("prec", l.accuracy.toDouble())
                    if (l.hasSpeed()) j.put("velGps", l.speed * 3.6)
                }
        } catch (_: Exception) { }
        Obd.valor("vel")?.let { j.put("vel", it) }
        Obd.valor("motor")?.let { j.put("motor", it) }
        Obd.valor("v")?.let { j.put("bateria", it) }
        Obd.valor("comb")?.let { j.put("comb", it) }
        j.put("ligada", !AcordarReceiver.desligando(c))
        return j
    }

    /** GET que segue o redirecionamento do Apps Script. */
    fun pegar(url: String): String {
        var u = url
        repeat(3) {
            val con = URL(u).openConnection() as HttpURLConnection
            con.instanceFollowRedirects = false
            con.connectTimeout = 15_000; con.readTimeout = 20_000
            val cod = con.responseCode
            if (cod in 300..399) { u = con.getHeaderField("Location") ?: return ""; con.disconnect(); return@repeat }
            return try { con.inputStream.bufferedReader().readText() } finally { con.disconnect() }
        }
        return ""
    }

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
}
