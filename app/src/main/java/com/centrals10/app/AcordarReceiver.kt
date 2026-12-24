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
        marcar(c, i.action)
        if (Prefs.modo(c) == Prefs.MODO_RADIO && ehLigar(i.action)) RadioService.iniciar(c)
    }

    companion object {
        private const val P = "com.unisound.intent.action."
        val ACOES = listOf(P + "DO_WAKEUP", P + "DO_WAKEUP_DOFUN", P + "ACC_ON", P + "ACC_OFF", P + "DO_SLEEP", P + "DO_SHUTDOWN")
        /** Hora (elapsedRealtime) do último "chave ligada": o rádio reabre o app pelo ícone uns segundos depois. */
        @Volatile var ligouEm = 0L
        /** Partidas do carro (ver [Partidas]). */
        val partidas = Partidas()
        /** Hora do último "chave desligada"/"tela apagou": enquanto for depois de [ligouEm], o rádio está desligado. */
        @Volatile var desligouEm = 0L
        /** Logo depois de ligar a chave (ou de o app subir): o ícone aberto agora foi o rádio, não a pessoa. */
        fun recemLigado(): Boolean {
            val agora = android.os.SystemClock.elapsedRealtime()
            return agora - maxOf(android.os.Process.getStartElapsedRealtime(), ligouEm) < 20_000L
        }
        /**
         * Guarda a hora de ligar/desligar a chave também em arquivo: ao desligar, o rádio fecha a Central e ela é
         * recriada uns segundos depois (diário 15/12: "serviço criado" logo após ACC_OFF), já sem as horas na memória.
         */
        fun marcar(c: Context, a: String?) {
            val agora = android.os.SystemClock.elapsedRealtime()
            if (ehLigar(a) || a == Intent.ACTION_SCREEN_ON) {
                partidas.ligou()
                if (ehLigar(a)) ligouEm = agora
                c.getSharedPreferences("chave", 0).edit().putLong("ligou", agora).apply()
            }
            if (ehDesligar(a)) {
                desligouEm = agora
                if (a != Intent.ACTION_SCREEN_OFF) partidas.desligou()
                if (a != Intent.ACTION_SCREEN_OFF) c.getSharedPreferences("chave", 0).edit().putLong("desligou", agora).apply()
                if (a != Intent.ACTION_SCREEN_OFF) Assistente.aoDesligar(c)   // desligou com "Fechar o portão?" na tela = não fecha
            }
        }

        /**
         * O rádio está desligando (chave desligada há pouco, ou tela apagada): a Central não abre nem acorda nada.
         * Antes ela tentava retomar o Spotify e trazer telas para a frente durante o desligamento (16/12/2026).
         */
        fun desligando(c: Context): Boolean {
            val pm = c.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
            if (!pm.isInteractive) return true
            val agora = android.os.SystemClock.elapsedRealtime()
            val p = c.getSharedPreferences("chave", 0)
            val off = p.getLong("desligou", 0L)
            val on = maxOf(p.getLong("ligou", 0L), ligouEm)
            // Depois do ACC_OFF a Central é recriada em 3-12 s e a tela apaga em ~13 s (diário 15/12). 20 s cobre isso
            // sem atrapalhar quem desliga e liga a chave rápido (o aviso de ligar nem sempre chega ao app recriado).
            // off > agora = o rádio reiniciou ("ligado há" zerou): valor velho, não vale.
            return off in 1..agora && off > on && agora - off < 20_000L
        }

        fun ehDesligar(a: String?) = a == Intent.ACTION_SCREEN_OFF || a == P + "ACC_OFF" || a == P + "DO_SLEEP" || a == P + "DO_SHUTDOWN"
        fun ehLigar(a: String?) = a == P + "DO_WAKEUP" || a == P + "DO_WAKEUP_DOFUN" || a == P + "ACC_ON"
    }
}

/**
 * Conta as partidas do carro. Ao ligar a chave o rádio manda até 3 avisos em ~20 s (DO_WAKEUP, ACC_ON, DO_WAKEUP_DOFUN):
 * é UMA partida só. Só conta outra se a chave foi desligada no meio (24/12/2026: cada aviso repetia a pergunta do
 * portão, e o portão de casa foi acionado 2 vezes em 18 s).
 */
class Partidas {
    @Volatile var numero = 0; private set
    private var desligada = false
    @Synchronized fun ligou() { if (desligada) { desligada = false; numero++ } }
    @Synchronized fun desligou() { desligada = true }
}
