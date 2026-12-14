package com.centrals10.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Liga o serviço do rádio quando o rádio liga e logo depois de uma atualização do app. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        Diario.iniciar(c)
        if (Prefs.modo(c) == Prefs.MODO_RADIO) RadioService.iniciar(c)
        InicioActivity.ajustarLauncher(c)
        // Depois de atualizar, o rádio põe a tela de fábrica na frente e ela pede "defina a inicialização padrão"
        // em 2-5 s. A Central volta para a frente na hora (antes esperava o serviço, ~5 s).
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED && Prefs.modo(c) == Prefs.MODO_RADIO) {
            Diario.anotar("atualizado: abrindo a tela inicial")
            try { c.startActivity(Intent(c, InicioActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)) }
            catch (e: Exception) { Diario.anotar("atualizado: não abriu (${e.message})") }
        }
    }
}
