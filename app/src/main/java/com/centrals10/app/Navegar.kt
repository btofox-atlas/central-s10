package com.centrals10.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

/** Abre a rota no Waze ou no Google Maps do rádio. */
object Navegar {
    private const val PKG_WAZE = "com.waze"
    private const val PKG_MAPS = "com.google.android.apps.maps"

    fun abrir(c: Context, d: Destino) {
        val usarMaps = Prefs.appNav(c) == Prefs.NAV_MAPS
        val uri = if (usarMaps) {
            if (d.temCoordenadas) "google.navigation:q=${d.lat},${d.lon}"
            else "google.navigation:q=" + Uri.encode(d.consulta)
        } else {
            if (d.temCoordenadas) "https://waze.com/ul?ll=${d.lat},${d.lon}&navigate=yes"
            else "https://waze.com/ul?q=" + Uri.encode(d.consulta) + "&navigate=yes"
        }
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            c.startActivity(Intent(i).setPackage(if (usarMaps) PKG_MAPS else PKG_WAZE))
        } catch (e: ActivityNotFoundException) {
            // App escolhido não instalado: deixa o Android escolher quem abre.
            c.startActivity(i)
        }
    }
}
