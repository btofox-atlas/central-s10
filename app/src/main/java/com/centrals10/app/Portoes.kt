package com.centrals10.app

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Handler
import android.os.Looper

/** Portões: acha o app PPA ON instalado (o nome do pacote não é fixo para nós; procura pelo nome do app). */
object Portoes {
    private val h = Handler(Looper.getMainLooper())
    /** Última vez que o PPA ON foi aberto para carregar (ele só reconecta os portões com a tela dele aberta). */
    @Volatile var acordadoEm = 0L
    /** Depois disso o PPA ON pode ter voltado a marcar o portão como offline: acorda de novo antes de apertar. */
    const val VALE_MS = 3 * 60_000L
    fun precisaAcordar() = System.currentTimeMillis() - acordadoEm > VALE_MS

    /**
     * Abre o PPA ON para ele carregar e reconectar os portões (14/12/2026: depois de ligar a chave ele marcava o barracão
     * "offline" e o comando se perdia; com a tela dele aberta até carregar, ficou online e funcionou).
     * Numa janela flutuante quase toda FORA da tela (só uma tirinha na borda direita aparece), por [segundos];
     * depois relança em tela cheia e traz a Central para a frente, para ele ficar escondido atrás.
     */
    fun acordar(c: Context, motivo: String, segundos: Long = 15) {
        val app = c.applicationContext
        val pkg = pacotePpa(app) ?: return
        val i = app.packageManager.getLaunchIntentForPackage(pkg)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION) ?: return
        acordadoEm = System.currentTimeMillis()
        val m = app.resources.displayMetrics
        val flutuante = Prefs.ehS10(app) && TelaDividida.flutuantePossivel(app)
        val o = ActivityOptions.makeBasic()
        if (flutuante) {
            val visivel = (36 * m.density).toInt()
            val lado = (240 * m.density).toInt()
            val topo = (m.heightPixels * 0.45f).toInt()
            o.setLaunchBounds(Rect(m.widthPixels - visivel, topo, m.widthPixels - visivel + lado, topo + lado))
            TelaDividida.chamar(o, "setLaunchWindowingMode", 5)
        }
        Diario.anotar("portão: acordando o PPA ON ($motivo, ${if (flutuante) "janelinha" else "tela cheia"} ${segundos} s)")
        try { app.startActivity(i, o.toBundle()) } catch (e: Exception) { Diario.anotar("portão: não abriu o PPA ON ($e)"); return }
        h.postDelayed({ esconder(app, i, flutuante) }, if (flutuante) segundos * 1000 else 4000L)
    }

    private fun esconder(c: Context, i: Intent, flutuante: Boolean) {
        if (flutuante) try {
            val o = ActivityOptions.makeBasic()
            TelaDividida.chamar(o, "setLaunchWindowingMode", 1)   // tela cheia: fica atrás da Central
            c.startActivity(i, o.toBundle())
        } catch (_: Exception) {}
        h.postDelayed({ Diario.anotar("portão: PPA ON carregado, voltando para a Central"); Midia.voltarParaCentral?.invoke() }, 300L)
    }

    @Suppress("DEPRECATION")
    fun pacotePpa(c: Context): String? {
        val pm = c.packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        return apps.firstOrNull {
            val nome = it.loadLabel(pm).toString().lowercase().replace(" ", "")
            nome == "ppaon" || nome.startsWith("ppaon")
        }?.activityInfo?.packageName
    }
}
