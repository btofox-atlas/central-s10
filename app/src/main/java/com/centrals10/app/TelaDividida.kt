package com.centrals10.app

import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Bundle
import android.provider.Settings
import android.util.Log

/**
 * Rádio: tenta mostrar o Waze junto com a tela da S10, em vez de tela cheia.
 * 1) janela flutuante (modo "forma livre" do Android): o Waze abre num retângulo na parte de cima;
 * 2) tela dividida (o Android do rádio ignorou no teste da 0.21).
 * O Android não tem um jeito "oficial" para um app comum pedir isso; usa as mesmas opções que a tela de
 * apps recentes usa. Se o rádio não aceitar, o Waze só abre em tela cheia, como sempre.
 */
object TelaDividida {
    private const val TAG = "CentralS10"
    private const val MODO_FLUTUANTE = 5             // WINDOWING_MODE_FREEFORM
    private const val MODO_DIVIDIDA_PRINCIPAL = 3    // WINDOWING_MODE_SPLIT_SCREEN_PRIMARY (Android 9-11)
    const val PKG_WAZE = "com.waze"
    /** Quanto da altura da tela a janela do Waze ocupa (o resto é o painel da S10). */
    const val FRACAO = 0.40
    /** O Waze foi ampliado para a tela cheia pelo botão ⤢. */
    @Volatile var ampliado = false

    /** Altura (px) da janela do Waze. */
    fun alturaWaze(c: Context) = (c.resources.displayMetrics.heightPixels * FRACAO).toInt()

    /** Altura da barra de status do Android (a janela do Waze fica logo abaixo dela). */
    fun barraStatus(c: Context): Int {
        val id = c.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) c.resources.getDimensionPixelSize(id) else 0
    }

    /** Onde termina a janela do Waze (px, de cima da tela). */
    fun fundoWaze(c: Context) = barraStatus(c) + alturaWaze(c)

    /** Último resultado do teste, para mostrar na tela. */
    @Volatile var resultado = ""
    /** Quando o app abriu o Waze na janela (para o modo Waze da tela inicial sem o "acesso ao uso"). */
    @Volatile var abertoEm = 0L
    /** O usuário tocou "mostrar a S10" (sai do modo Waze até abrir de novo). */
    @Volatile var dispensado = false
    private val NAVS = setOf(PKG_WAZE, "com.google.android.apps.maps")

    /** O app tem o "Acesso ao uso" (para saber se o Waze está aberto)? */
    fun temAcessoUso(c: Context): Boolean = try {
        val ao = c.getSystemService(Context.APP_OPS_SERVICE) as android.app.AppOpsManager
        @Suppress("DEPRECATION")
        ao.checkOpNoThrow(android.app.AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), c.packageName) ==
            android.app.AppOpsManager.MODE_ALLOWED
    } catch (_: Exception) { false }

    /**
     * O Waze (ou o Maps) está aberto na tela agora? Pelo "Acesso ao uso" (últimos eventos do app);
     * sem ele, vale "abriu pelo app e não foi dispensado".
     */
    fun navAberto(c: Context): Boolean {
        if (!temAcessoUso(c)) return abertoEm > 0 && !dispensado
        return try {
            val us = c.getSystemService(Context.USAGE_STATS_SERVICE) as android.app.usage.UsageStatsManager
            val agora = System.currentTimeMillis()
            val ev = us.queryEvents(agora - 6 * 3600_000L, agora)
            val e = android.app.usage.UsageEvents.Event()
            var aberto = false
            while (ev.hasNextEvent()) {
                ev.getNextEvent(e)
                if (e.packageName !in NAVS) continue
                when (e.eventType) {
                    android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED -> aberto = true
                    23 /* ACTIVITY_STOPPED */, 24 /* ACTIVITY_DESTROYED */ -> aberto = false
                }
            }
            aberto && !dispensado
        } catch (_: Exception) { false }
    }

    /** O que o Android do rádio diz que aceita (para mostrar embaixo do botão). */
    fun diagnostico(c: Context): String {
        val pm = c.packageManager
        val am = c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        fun sn(b: Boolean) = if (b) "sim" else "não"
        val livreRecurso = pm.hasSystemFeature(PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT)
        val livreAjuste = Settings.Global.getInt(c.contentResolver, "enable_freeform_support", 0) == 1
        val forcar = Settings.Global.getInt(c.contentResolver, "force_resizable_activities", 0) == 1
        return "Janela flutuante: recurso ${sn(livreRecurso)}, ligada nas opções do desenvolvedor ${sn(livreAjuste)}\n" +
            "Forçar apps redimensionáveis: ${sn(forcar)}\n" +
            "Imagem sobre imagem (PiP): ${sn(pm.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE))}\n" +
            "Rádio com pouca memória (sem várias janelas): ${sn(am.isLowRamDevice)}"
    }

    fun flutuantePossivel(c: Context) =
        c.packageManager.hasSystemFeature(PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT) ||
            Settings.Global.getInt(c.contentResolver, "enable_freeform_support", 0) == 1

    /** Chama uma função escondida do ActivityOptions (reflexão "por dentro": o Android 10 bloqueia o acesso direto). */
    private fun chamar(o: ActivityOptions, nome: String, valor: Int): Boolean = try {
        val getDeclared = Class::class.java.getMethod("getDeclaredMethod", String::class.java, arrayOf<Class<*>>()::class.java)
        val m = getDeclared.invoke(ActivityOptions::class.java, nome, arrayOf<Class<*>>(Int::class.javaPrimitiveType!!)) as java.lang.reflect.Method
        m.isAccessible = true
        m.invoke(o, valor)
        true
    } catch (e: Exception) { Log.w(TAG, "$nome: $e"); false }

    /** Abre o Waze numa janela na parte de cima da tela (ou em tela dividida). */
    fun abrirWaze(c: Context, intentWaze: Intent? = null): Boolean {
        val i = (intentWaze ?: c.packageManager.getLaunchIntentForPackage(PKG_WAZE) ?: run {
            resultado = "⚠️ Waze não está instalado"; return false
        }).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val m = c.resources.displayMetrics
        val o = ActivityOptions.makeBasic()
        val modo: String
        if (flutuantePossivel(c)) {
            // metade de cima da tela, deixando a hora/velocidade da S10 aparecendo embaixo
            o.setLaunchBounds(Rect(0, barraStatus(c), m.widthPixels, fundoWaze(c)))
            chamar(o, "setLaunchWindowingMode", MODO_FLUTUANTE)
            modo = "janela flutuante"
        } else {
            chamar(o, "setLaunchWindowingMode", MODO_DIVIDIDA_PRINCIPAL)
            chamar(o, "setSplitScreenCreateMode", 0)
            modo = "tela dividida"
        }
        return try {
            c.startActivity(i, o.toBundle())
            abertoEm = System.currentTimeMillis(); dispensado = false; ampliado = false
            BotaoWaze.esconder()
            resultado = "Pedi $modo. Se o Waze abriu em tela cheia, o rádio não aceitou."
            true
        } catch (e: Exception) {
            Log.w(TAG, "waze dividido: $e")
            resultado = "⚠️ Não aceitou ($modo): ${e.message}"
            try { c.startActivity(i) } catch (_: Exception) { }
            false
        }
    }

    /** ⤢: leva o Waze que já está aberto para a tela cheia (mantém a rota). */
    fun ampliar(c: Context) {
        val i = c.packageManager.getLaunchIntentForPackage(PKG_WAZE)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) ?: return
        val o = ActivityOptions.makeBasic()
        chamar(o, "setLaunchWindowingMode", 1)   // WINDOWING_MODE_FULLSCREEN
        try { c.startActivity(i, o.toBundle()); ampliado = true; BotaoWaze.mostrar(c) } catch (e: Exception) { Log.w(TAG, "ampliar: $e") }
    }

    /** ⤡: volta o Waze para a janela de cima. */
    fun diminuir(c: Context) {
        ampliado = false
        abrirWaze(c)
    }
}
