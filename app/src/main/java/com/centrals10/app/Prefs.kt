package com.centrals10.app

import android.content.Context

/** Configurações guardadas no aparelho. */
object Prefs {
    const val MODO_CELULAR = "celular"
    const val MODO_RADIO = "radio"
    const val NAV_WAZE = "waze"
    const val NAV_MAPS = "maps"

    private fun sp(c: Context) = c.getSharedPreferences("central", Context.MODE_PRIVATE)

    fun modo(c: Context): String? = sp(c).getString("modo", null)
    fun setModo(c: Context, m: String?) = sp(c).edit().putString("modo", m).apply()

    /** Celular: último endereço IP em que o rádio respondeu. */
    fun ipRadio(c: Context): String? = sp(c).getString("ip_radio", null)
    fun setIpRadio(c: Context, ip: String?) = sp(c).edit().putString("ip_radio", ip).apply()

    /** Rádio: app que abre a rota (Waze ou Google Maps). */
    fun appNav(c: Context): String = sp(c).getString("app_nav", NAV_WAZE) ?: NAV_WAZE
    fun setAppNav(c: Context, a: String) = sp(c).edit().putString("app_nav", a).apply()

    fun ultimoDestino(c: Context): String? = sp(c).getString("ultimo_destino", null)
    fun setUltimoDestino(c: Context, s: String) = sp(c).edit().putString("ultimo_destino", s).apply()
}
