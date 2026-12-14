package com.centrals10.app

import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import kotlin.math.cos
import kotlin.math.hypot

/**
 * Rádio (S10): chegando perto de um lugar guardado que tem portão (casa, barracão), pergunta "Abrir o portão?".
 * Só abre se a pessoa disser "sim" (ou tocar em Abrir). Nunca abre sozinho.
 *
 * Para não perguntar à toa: o lugar só fica "armado" depois que o carro esteve a mais de [LONGE] m dele
 * (sair de casa não pergunta; ligar o carro já em casa não pergunta). Pergunta uma vez ao entrar no raio de [PERTO] m
 * andando, e só arma de novo quando se afastar.
 */
object PortaoGps {
    const val PERTO = 300.0
    const val LONGE = 600.0
    const val FOCO = 900.0
    /** Lugares guardados que têm portão no PPA ON (nome igual ao do Comandos.Portao). */
    val COM_PORTAO = listOf("casa", "barracao")

    private var app: Context? = null
    private val armado = HashMap<String, Boolean>()

    fun iniciar(c: Context) {
        if (app != null) return
        app = c.applicationContext
        Carroceria.aoPiscarDuplo = { Assistente.piscouFarol(c.applicationContext) }
        try {
            val lm = c.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            @Suppress("MissingPermission")
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, ouvinte, Looper.getMainLooper())
        } catch (_: Exception) {}
    }

    private val ouvinte = object : LocationListener {
        override fun onLocationChanged(l: Location) { try { novaPosicao(l) } catch (_: Exception) {} }
        @Deprecated("API antiga") override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
        override fun onProviderEnabled(p: String) {}
        override fun onProviderDisabled(p: String) {}
    }

    fun metros(aLat: Double, aLon: Double, bLat: Double, bLon: Double) =
        hypot((aLon - bLon) * 111320.0 * cos(Math.toRadians(aLat)), (aLat - bLat) * 110540.0)

    /**
     * Decide (puro, testável): devolve true quando deve perguntar. Atualiza o "armado" do lugar.
     * armadoAntes = null: ainda não se sabe (acabou de ligar) -> só arma se estiver longe.
     */
    fun decidir(armadoAntes: Boolean?, distancia: Double, kmh: Double): Pair<Boolean, Boolean> {
        var arm = armadoAntes ?: false
        if (distancia > LONGE) arm = true
        if (arm && distancia < PERTO && kmh >= 3) return true to false
        return false to arm
    }

    private fun novaPosicao(l: Location) {
        val c = app ?: return
        if (!Prefs.ehS10(c) || !Prefs.portaoGps(c) || Prefs.portaoWidget(c) == 0) return
        if (l.hasAccuracy() && l.accuracy > 50f) return
        val kmh = Obd.valor("vel") ?: if (l.hasSpeed()) l.speed * 3.6 else 0.0
        for (nome in COM_PORTAO) {
            val d = Prefs.lugar(c, nome) ?: continue
            val la = d.lat ?: continue; val lo = d.lon ?: continue
            val dist = metros(l.latitude, l.longitude, la, lo)
            val (perguntar, arm) = decidir(armado[nome], dist, kmh)
            armado[nome] = arm
            // Chegando (veio de longe): fica só na carroceria para não perder a piscada do farol alto.
            if ((arm && dist < FOCO) || perguntar) {
                Obd.carroceriaAte = System.currentTimeMillis() + 60_000L
                if (Portoes.precisaAcordar()) Portoes.acordar(c, "chegando perto de $nome")
            }
            if (perguntar) {
                Diario.anotar("portão pelo GPS: perto de $nome (${dist.toInt()} m, ${kmh.toInt()} km/h), perguntando")
                Assistente.perguntarPortao(c, nome)
                return
            }
        }
    }
}
