package com.centrals10.app

import android.content.Context
import kotlin.math.abs
import kotlin.math.asin

/**
 * Inclinação da S10 pelo acelerômetro do controle de estabilidade (rede do motor, HS-CAN, mensagem 1FC).
 * Gravação de 10/12/2026: bytes 0-1 = frente/trás, bytes 2-3 = lado (inteiros com sinal, ~mm/s²).
 * Subida dá positivo; passageiro mais alto dá negativo. Parado, ângulo = asin(aceleração / g).
 * Tem um pequeno desvio de fábrica: "Zerar no plano" guarda o valor do plano.
 */
object Offroad {
    // Calibrado com app de nível no celular (10/12/2026, depois de zerar no plano): o carro mostrava
    // 6/8/6 graus quando o celular dava 6,7/9,0/7,5 -> o sensor marca ~15% a menos que mm/s².
    private const val G = 8530.0
    @Volatile private var longF: Double? = null
    @Volatile private var latF: Double? = null
    @Volatile var hora = 0L; private set
    @Volatile var maxFrente = 0.0; private set
    @Volatile var maxLado = 0.0; private set
    private var zeroLong = 0.0
    private var zeroLat = 0.0
    private var zeroLido = false

    fun carregar(c: Context) {
        if (zeroLido) return
        val sp = c.getSharedPreferences("central", Context.MODE_PRIVATE)
        zeroLong = sp.getFloat("offroad_zero_long", 0f).toDouble(); zeroLat = sp.getFloat("offroad_zero_lat", 0f).toDouble()
        zeroLido = true
    }

    /** Uma mensagem 1FC ("FF 92 FE ED ..."). Suaviza para não pular com a trepidação. */
    fun aplicar(dados: String) {
        val s = dados.replace(" ", "")
        if (s.length < 8) return
        val l = s.substring(0, 4).toInt(16).toShort().toDouble()
        val t = s.substring(4, 8).toInt(16).toShort().toDouble()
        longF = longF?.let { it + (l - it) * 0.35 } ?: l
        latF = latF?.let { it + (t - it) * 0.35 } ?: t
        hora = System.currentTimeMillis()
        frente()?.let { if (abs(it) > abs(maxFrente)) maxFrente = it }
        lado()?.let { if (abs(it) > abs(maxLado)) maxLado = it }
    }

    fun valido() = System.currentTimeMillis() - hora < 10_000
    private fun ang(v: Double) = Math.toDegrees(asin((v / G).coerceIn(-1.0, 1.0)))
    /** Graus: + = frente para cima (subindo). */
    fun frente(): Double? = longF?.let { ang(it - zeroLong) }
    /** Graus: + = motorista mais alto, - = passageiro mais alto. */
    fun lado(): Double? = latF?.let { ang(it - zeroLat) }

    fun zerar(c: Context): Boolean {
        val l = longF ?: return false; val t = latF ?: return false
        zeroLong = l; zeroLat = t; maxFrente = 0.0; maxLado = 0.0
        c.getSharedPreferences("central", Context.MODE_PRIVATE).edit()
            .putFloat("offroad_zero_long", l.toFloat()).putFloat("offroad_zero_lat", t.toFloat()).apply()
        return true
    }

    fun zerarMaximos() { maxFrente = 0.0; maxLado = 0.0 }
}
