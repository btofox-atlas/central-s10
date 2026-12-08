package com.centrals10.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Liga o serviço do rádio quando o rádio liga e logo depois de uma atualização do app. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        if (Prefs.modo(c) == Prefs.MODO_RADIO) RadioService.iniciar(c)
        InicioActivity.ajustarLauncher(c)
    }
}
