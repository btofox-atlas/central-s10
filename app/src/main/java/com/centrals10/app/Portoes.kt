package com.centrals10.app

import android.content.Context
import android.content.Intent

/** Portões: acha o app PPA ON instalado (o nome do pacote não é fixo para nós; procura pelo nome do app). */
object Portoes {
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
