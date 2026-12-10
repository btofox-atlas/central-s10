package com.centrals10.app

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import org.json.JSONObject

/**
 * Contas de uma viagem (puro, testável). Distância pela velocidade (GPS ou OBD) a cada segundo.
 * Diesel gasto pelo nível do tanque (PID 2F): o carro NÃO informa consumo (sem PID 5E), então é aproximado.
 */
class Trecho {
    var km = 0.0
    var sAndando = 0.0          // segundos com velocidade > 3 km/h
    var sLigadoParado = 0.0     // motor ligado e parado (marcha lenta)
    var velMax = 0.0
    var litros = 0.0            // diesel gasto (pelo tanque)
    var refTanque = -1.0        // nível (%) de referência para contar as quedas
    var inicio = 0L

    /** Um passo: dt em segundos, velocidade km/h, rpm (null = sem OBD). */
    fun passo(dt: Double, vel: Double?, rpm: Double?) {
        val d = dt.coerceIn(0.0, 5.0)
        val v = vel ?: 0.0
        if (v > 3) { km += v * d / 3600.0; sAndando += d }
        else if ((rpm ?: 0.0) > 400) sLigadoParado += d
        if (v > velMax && v < 250) velMax = v
    }

    /** Nível do tanque já suavizado (%). Quedas acima de 0,8 % contam como diesel gasto; subida de 4 % = abasteceu. */
    fun tanque(nivel: Double, litrosTanque: Double) {
        if (refTanque < 0) { refTanque = nivel; return }
        if (nivel < refTanque - 0.8) { litros += (refTanque - nivel) * litrosTanque / 100.0; refTanque = nivel }
        else if (nivel > refTanque + 4) refTanque = nivel
    }

    val media get() = if (sAndando > 60) km / (sAndando / 3600.0) else null
    /** km/l só depois de pelo menos 2 litros contados (antes disso o erro do tanque é grande demais). */
    val kmPorLitro get() = if (litros >= 2 && km > 5) km / litros else null

    fun json(): JSONObject = JSONObject().put("km", km).put("sa", sAndando).put("sp", sLigadoParado).put("vm", velMax)
        .put("l", litros).put("rt", refTanque).put("ini", inicio)
    companion object {
        fun de(j: JSONObject?) = Trecho().apply {
            if (j == null) return@apply
            km = j.optDouble("km", 0.0); sAndando = j.optDouble("sa", 0.0); sLigadoParado = j.optDouble("sp", 0.0)
            velMax = j.optDouble("vm", 0.0); litros = j.optDouble("l", 0.0); refTanque = j.optDouble("rt", -1.0); inicio = j.optLong("ini", 0L)
        }
    }
}

/** Roda no RadioService: soma o trajeto atual (desde a partida) e o acumulado (desde que o usuário zerou). */
object Viagem {
    const val TANQUE_L = 76.0                   // S10 2.8 diesel
    private const val NOVO_TRAJETO_MS = 30 * 60_000L   // desligado mais de 30 min = trajeto novo na próxima partida

    @Volatile var atual = Trecho(); private set
    @Volatile var acumulado = Trecho(); private set
    @Volatile var nivelTanque: Double? = null; private set   // % suavizado

    private var ultimoPasso = 0L
    private var ultimoLigado = 0L
    private var ultimoSalvo = 0L
    private var velGps: Double? = null
    private var velGpsHora = 0L
    private var ultimoComb: Double? = null
    private lateinit var app: Context
    private val h = Handler(Looper.getMainLooper())

    private val gps = object : LocationListener {
        override fun onLocationChanged(l: Location) {
            if (l.hasSpeed()) { velGps = l.speed * 3.6; velGpsHora = System.currentTimeMillis() }
        }
        @Deprecated("Deprecated in Java") override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
        override fun onProviderEnabled(p: String) {}
        override fun onProviderDisabled(p: String) {}
    }

    private val ciclo = object : Runnable {
        override fun run() { try { passo() } catch (_: Exception) {}; h.postDelayed(this, 1000) }
    }

    @SuppressLint("MissingPermission")
    fun iniciar(c: Context) {
        app = c.applicationContext
        val sp = app.getSharedPreferences("viagem", Context.MODE_PRIVATE)
        atual = Trecho.de(sp.getString("atual", null)?.let { JSONObject(it) })
        acumulado = Trecho.de(sp.getString("acumulado", null)?.let { JSONObject(it) })
        if (acumulado.inicio == 0L) acumulado.inicio = System.currentTimeMillis()
        ultimoLigado = sp.getLong("ultimo_ligado", 0L)
        try { (app.getSystemService(Context.LOCATION_SERVICE) as LocationManager)
            .requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, gps, Looper.getMainLooper()) } catch (_: Exception) {}
        h.removeCallbacks(ciclo); h.post(ciclo)
    }

    private fun passo() {
        val agora = System.currentTimeMillis()
        val dt = if (ultimoPasso == 0L) 0.0 else (agora - ultimoPasso) / 1000.0
        ultimoPasso = agora
        val rpm = Obd.valor("rpm")
        val ligado = (rpm ?: 0.0) > 400
        if (ligado) {
            if (agora - ultimoLigado > NOVO_TRAJETO_MS) atual = Trecho().apply { inicio = agora }
            ultimoLigado = agora
        }
        // GPS (1 por segundo) é o melhor; sem ele, a velocidade do carro
        val vel = if (agora - velGpsHora < 3000) velGps else Obd.valor("vel")
        if (ligado || (vel ?: 0.0) > 3) { atual.passo(dt, vel, rpm); acumulado.passo(dt, vel, rpm) }
        // Tanque: só lê quando chega um valor novo; suaviza (o diesel balança andando)
        val comb = Obd.valor("comb")
        if (comb != null && comb != ultimoComb) {
            ultimoComb = comb
            val n = nivelTanque?.let { it + (comb - it) * 0.25 } ?: comb
            nivelTanque = n
            if (ligado) { atual.tanque(n, TANQUE_L); acumulado.tanque(n, TANQUE_L) }
        }
        if (agora - ultimoSalvo > 30_000) salvar()
    }

    fun zerarAcumulado() { acumulado = Trecho().apply { inicio = System.currentTimeMillis() }; salvar() }
    fun zerarAtual() { atual = Trecho().apply { inicio = System.currentTimeMillis() }; salvar() }

    private fun salvar() {
        ultimoSalvo = System.currentTimeMillis()
        app.getSharedPreferences("viagem", Context.MODE_PRIVATE).edit()
            .putString("atual", atual.json().toString()).putString("acumulado", acumulado.json().toString())
            .putLong("ultimo_ligado", ultimoLigado).apply()
    }
}
