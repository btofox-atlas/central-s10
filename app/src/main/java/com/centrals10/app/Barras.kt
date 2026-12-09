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
}
