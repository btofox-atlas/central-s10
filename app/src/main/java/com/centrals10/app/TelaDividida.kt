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
    val NAVS_PUB get() = NAVS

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
        if (pequeno) return false     // Waze na janelinha do teste: a tela da S10 continua inteira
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
    fun chamar(o: ActivityOptions, nome: String, valor: Int): Boolean = try {
        val getDeclared = Class::class.java.getMethod("getDeclaredMethod", String::class.java, arrayOf<Class<*>>()::class.java)
        val m = getDeclared.invoke(ActivityOptions::class.java, nome, arrayOf<Class<*>>(Int::class.javaPrimitiveType!!)) as java.lang.reflect.Method
        m.isAccessible = true
        m.invoke(o, valor)
        true
    } catch (e: Exception) { Log.w(TAG, "$nome: $e"); false }

    /**
     * TESTE 23/12/2026 (pedido do usuário): Waze sem rota numa janelinha pequena, só para avisar radar/polícia.
     * Dúvidas a responder no carro: 1) o Waze fala os avisos assim? 2) quando chega um destino, a janela cresce
     * para os 40% de cima, fica pequena ou o Waze fecha? (na 0.25 mudar o tamanho do Waze aberto o fechava)
     * [escondido] = só uma tirinha na borda direita (como o PPA ON); senão um quadrado no canto de cima.
     */
    @Volatile var pequeno = false
    fun abrirWazePequeno(c: Context, escondido: Boolean): Boolean {
        val i = c.packageManager.getLaunchIntentForPackage(PKG_WAZE)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) ?: run {
            resultado = "⚠️ Waze não está instalado"; return false
        }
        if (!flutuantePossivel(c)) { resultado = "⚠️ Este rádio não está com a janela flutuante ligada"; return false }
        val m = c.resources.displayMetrics
        val d = m.density
        val lado = (220 * d).toInt()
        val topo = barraStatus(c) + (8 * d).toInt()
        val r = if (escondido) { val vis = (36 * d).toInt(); Rect(m.widthPixels - vis, topo, m.widthPixels - vis + lado, topo + lado) }
                else Rect(m.widthPixels - lado - (8 * d).toInt(), topo, m.widthPixels - (8 * d).toInt(), topo + lado)
        val o = ActivityOptions.makeBasic()
        o.setLaunchBounds(r)
        chamar(o, "setLaunchWindowingMode", MODO_FLUTUANTE)
        val qual = if (escondido) "tirinha na borda" else "quadrado no canto"
        return try {
            c.startActivity(i, o.toBundle())
            pequeno = true
            resultado = "Waze pequeno ($qual). Ande perto de um radar e depois mande um destino."
            Diario.anotar("waze pequeno: aberto ($qual, ${r.width()}x${r.height()} px)")
            true
        } catch (e: Exception) {
            resultado = "⚠️ Não abriu o Waze pequeno: ${e.message}"
            Diario.anotar("waze pequeno: não abriu ($e)")
            false
        }
    }

    /** Abre o Waze numa janela na parte de cima da tela (ou em tela dividida). */
    fun abrirWaze(c: Context, intentWaze: Intent? = null): Boolean {
        if (pequeno) { pequeno = false; Diario.anotar("waze pequeno: chegou ${if (intentWaze != null) "um destino" else "pedido do Waze"}, pedindo a janela de cima (40%)") }
        val i = (intentWaze ?: c.packageManager.getLaunchIntentForPackage(PKG_WAZE) ?: run {
            resultado = "⚠️ Waze não está instalado"; return false
        }).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // Outro carro (tela deitada): Waze em tela cheia, normal.
        if (!Prefs.ehS10(c)) return try { c.startActivity(i); true } catch (_: Exception) { false }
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
            abertoEm = System.currentTimeMillis(); dispensado = false
            resultado = "Pedi $modo. Se o Waze abriu em tela cheia, o rádio não aceitou."
            true
        } catch (e: Exception) {
            Log.w(TAG, "waze dividido: $e")
            resultado = "⚠️ Não aceitou ($modo): ${e.message}"
            try { c.startActivity(i) } catch (_: Exception) { }
            false
        }
    }
}
