package com.centrals10.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Abre a rota no Waze (ou no Google Maps, se escolhido). No rádio, se a janela flutuante estiver ligada,
 * o Waze abre na metade de cima e a tela da S10 fica embaixo.
 */
object Navegar {
    private const val PKG_WAZE = "com.waze"
    private const val PKG_MAPS = "com.google.android.apps.maps"

    fun instalado(c: Context, pkg: String) = c.packageManager.getLaunchIntentForPackage(pkg) != null
    /** Botão do mapa: Waze se tiver; senão Google Maps. */
    fun abrirMapa(c: Context) {
        if (instalado(c, PKG_WAZE)) { TelaDividida.abrirWaze(c); return }
        c.packageManager.getLaunchIntentForPackage(PKG_MAPS)?.let { c.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    fun abrir(c: Context, d: Destino) {
        if (Prefs.modo(c) == Prefs.MODO_RADIO) Prefs.addDestinoRecente(c, d)
        // Escolheu o Waze mas ele não está instalado (centrais em que a Play Store não oferece o Waze): usa o Maps.
        val usarMaps = Prefs.appNav(c) == Prefs.NAV_MAPS || (!instalado(c, PKG_WAZE) && instalado(c, PKG_MAPS))
        val uri = if (usarMaps) {
            if (d.temCoordenadas) "google.navigation:q=${d.lat},${d.lon}"
            else "google.navigation:q=" + Uri.encode(d.consulta)
        } else {
            if (d.temCoordenadas) "https://waze.com/ul?ll=${d.lat},${d.lon}&navigate=yes"
            else "https://waze.com/ul?q=" + Uri.encode(d.consulta) + "&navigate=yes"
        }
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val comPacote = Intent(i).setPackage(if (usarMaps) PKG_MAPS else PKG_WAZE)
        val instalado = c.packageManager.resolveActivity(comPacote, 0) != null
        if (Prefs.modo(c) == Prefs.MODO_RADIO && instalado && TelaDividida.flutuantePossivel(c)) {
            TelaDividida.abrirWaze(c, comPacote)
            return
        }
        try {
            c.startActivity(comPacote)
        } catch (e: ActivityNotFoundException) {
            // App escolhido não instalado: deixa o Android escolher quem abre.
            c.startActivity(i)
        }
    }
}
