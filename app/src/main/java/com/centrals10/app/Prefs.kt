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

    /** Celular: Bluetooth do carro (endereço e nome) e se liga o GPS sozinho ao conectar. */
    fun btCarro(c: Context): String? = sp(c).getString("bt_carro", null)
    fun btCarroNome(c: Context): String? = sp(c).getString("bt_carro_nome", null)
    fun setBtCarro(c: Context, endereco: String, nome: String) =
        sp(c).edit().putString("bt_carro", endereco).putString("bt_carro_nome", nome).apply()
    fun gpsAuto(c: Context): Boolean = sp(c).getBoolean("gps_auto", true)
    fun setGpsAuto(c: Context, v: Boolean) = sp(c).edit().putBoolean("gps_auto", v).apply()

    fun ultimoDestino(c: Context): String? = sp(c).getString("ultimo_destino", null)
    fun setUltimoDestino(c: Context, s: String) = sp(c).edit().putString("ultimo_destino", s).apply()
}
