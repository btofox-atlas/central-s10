package com.centrals10.app

import android.os.Build
import android.view.View
import android.view.WindowInsets

/** Android 15 desenha as telas por baixo das barras do sistema: afasta o conteúdo delas (antes do 15 não faz nada). */
object Barras {
    fun afastar(v: View): View {
        if (Build.VERSION.SDK_INT >= 35) v.setOnApplyWindowInsetsListener { vv, ins ->
            val b = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            vv.setPadding(b.left, b.top, b.right, b.bottom); ins
        }
        return v
    }

    /**
     * Voltar do sistema no Android 13+ (voltar preditivo, manifesto enableOnBackInvokedCallback).
     * Abaixo do 13 (rádio = Android 10) continua o onBackPressed de cada tela. Devolve o registro para [tirarVoltar].
     */
    fun aoVoltar(a: android.app.Activity, f: () -> Unit): Any? {
        if (Build.VERSION.SDK_INT < 33) return null
        val cb = android.window.OnBackInvokedCallback { f() }
        a.onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb)
        return cb
    }

    fun tirarVoltar(a: android.app.Activity, cb: Any?) {
        if (Build.VERSION.SDK_INT >= 33 && cb is android.window.OnBackInvokedCallback)
            a.onBackInvokedDispatcher.unregisterOnBackInvokedCallback(cb)
    }
}
