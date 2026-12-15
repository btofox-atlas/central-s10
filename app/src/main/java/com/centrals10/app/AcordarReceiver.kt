package com.centrals10.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * O sistema do rádio (DoFun/TW) fecha todos os apps quando a chave desliga e, ao ligar, avisa os apps com
 * "com.unisound.intent.action.DO_WAKEUP / ACC_ON" (descoberto no manifesto dos apps de fábrica, 14/12/2026).
 * A Central escuta esse aviso para subir logo, em vez de esperar alguém abrir.
 */
class AcordarReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Diario.iniciar(c)
        Diario.anotar("sistema (fábrica): ${i.action?.substringAfterLast('.')}")
        if (ehLigar(i.action)) ligouEm = android.os.SystemClock.elapsedRealtime()
        if (ehDesligar(i.action)) desligouEm = android.os.SystemClock.elapsedRealtime()
        if (Prefs.modo(c) == Prefs.MODO_RADIO && ehLigar(i.action)) RadioService.iniciar(c)
    }

    companion object {
        private const val P = "com.unisound.intent.action."
        val ACOES = listOf(P + "DO_WAKEUP", P + "DO_WAKEUP_DOFUN", P + "ACC_ON", P + "ACC_OFF", P + "DO_SLEEP", P + "DO_SHUTDOWN")
        /** Hora (elapsedRealtime) do último "chave ligada": o rádio reabre o app pelo ícone uns segundos depois. */
        @Volatile var ligouEm = 0L
        /** Hora do último "chave desligada"/"tela apagou": enquanto for depois de [ligouEm], o rádio está desligado. */
        @Volatile var desligouEm = 0L
        /** Logo depois de ligar a chave (ou de o app subir): o ícone aberto agora foi o rádio, não a pessoa. */
        fun recemLigado(): Boolean {
            val agora = android.os.SystemClock.elapsedRealtime()
            return agora - maxOf(android.os.Process.getStartElapsedRealtime(), ligouEm) < 20_000L
        }
        fun ehDesligar(a: String?) = a == Intent.ACTION_SCREEN_OFF || a == P + "ACC_OFF" || a == P + "DO_SLEEP" || a == P + "DO_SHUTDOWN"
        fun ehLigar(a: String?) = a == P + "DO_WAKEUP" || a == P + "DO_WAKEUP_DOFUN" || a == P + "ACC_ON"
    }
}
