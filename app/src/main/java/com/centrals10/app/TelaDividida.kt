package com.centrals10.app

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * Rádio: abre o Waze na metade de cima da tela (tela dividida do Android) e a tela da S10 embaixo.
 * O Android não tem um jeito "oficial" para um app comum pedir isso; usa as mesmas opções que a tela de
 * apps recentes usa (modo de janela 3 = tela dividida, parte principal). Se o rádio não aceitar,
 * o Waze só abre em tela cheia, como sempre.
 */
object TelaDividida {
    private const val TAG = "CentralS10"
    private const val MODO_DIVIDIDA_PRINCIPAL = 3   // WINDOWING_MODE_SPLIT_SCREEN_PRIMARY (Android 9-11)
    const val PKG_WAZE = "com.waze"

    /** Último resultado do teste, para mostrar na tela. */
    @Volatile var resultado = ""

    /** Opções "abrir em tela dividida, em cima". Null se o Android não deixar. */
    private fun opcoesDividida(): Bundle? = try {
        val o = ActivityOptions.makeBasic()
        // reflexão "por dentro" (o Android 10 bloqueia o acesso direto a funções escondidas)
        val getDeclared = Class::class.java.getMethod("getDeclaredMethod", String::class.java, arrayOf<Class<*>>()::class.java)
        val m1 = getDeclared.invoke(ActivityOptions::class.java, "setLaunchWindowingMode", arrayOf<Class<*>>(Int::class.javaPrimitiveType!!)) as java.lang.reflect.Method
        m1.isAccessible = true
        m1.invoke(o, MODO_DIVIDIDA_PRINCIPAL)
        try {
            val m2 = getDeclared.invoke(ActivityOptions::class.java, "setSplitScreenCreateMode", arrayOf<Class<*>>(Int::class.javaPrimitiveType!!)) as java.lang.reflect.Method
            m2.isAccessible = true
            m2.invoke(o, 0)   // em cima / à esquerda
        } catch (_: Exception) { }
        o.toBundle()
    } catch (e: Exception) {
        Log.w(TAG, "tela dividida: $e")
        null
    }

    /**
     * Abre [intentWaze] (ou o Waze normal) em cima e, logo depois, a tela inicial da S10 embaixo.
     * Devolve false se nem deu para pedir a tela dividida.
     */
    fun abrirWaze(c: Context, intentWaze: Intent? = null): Boolean {
        val i = (intentWaze ?: c.packageManager.getLaunchIntentForPackage(PKG_WAZE) ?: run {
            resultado = "⚠️ Waze não está instalado"; return false
        }).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val op = opcoesDividida()
        return try {
            if (op == null) { c.startActivity(i); resultado = "⚠️ O Android do rádio não deixou pedir a tela dividida"; return false }
            c.startActivity(i, op)
            resultado = "Pedido enviado… veja se o Waze ficou em cima"
            // a S10 na outra metade
            Handler(Looper.getMainLooper()).postDelayed({
                try {
                    c.startActivity(Intent(c, InicioActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT))
                } catch (_: Exception) { }
            }, 1500)
            true
        } catch (e: Exception) {
            Log.w(TAG, "tela dividida: $e")
            resultado = "⚠️ Não aceitou: ${e.message}"
            try { c.startActivity(i) } catch (_: Exception) { }
            false
        }
    }
}
