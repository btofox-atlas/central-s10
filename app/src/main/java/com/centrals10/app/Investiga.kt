package com.centrals10.app

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Ferramentas de investigação pelo PC (só leitura): quais telas abriram e quando (/usos),
 * quais apps existem e quem se diz "tela inicial" (/pacotes), copiar o APK de um app (/apk) para procurar textos no PC.
 */
object Investiga {
    private val fmt = SimpleDateFormat("dd/MM HH:mm:ss.SSS", Locale.US)

    fun usos(c: Context, horas: Int): String {
        val fim = System.currentTimeMillis()
        return usosDesde(c, fim - horas * 3_600_000L, fim).ifEmpty { "(nenhum evento: falta 'Acesso ao uso' para a Central?)" }
    }

    /** Eventos de uso entre [inicio] e [fim] (vazio se nenhum). */
    fun usosDesde(c: Context, inicio: Long, fim: Long): String = try {
        val us = c.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val ev = us.queryEvents(inicio, fim)
        val e = UsageEvents.Event()
        val sb = StringBuilder()
        var n = 0
        while (ev.hasNextEvent()) {
            ev.getNextEvent(e)
            val tipo = when (e.eventType) {
                1 -> "frente"; 2 -> "fundo"; 23 -> "parou"; 24 -> "destruida"
                5 -> "config"; 7 -> "interacao"; 8 -> "atalho"; 10 -> "notif_vista"; 12 -> "notif"
                15 -> "TELA_LIGOU"; 16 -> "TELA_DESLIGOU"; 17 -> "trava"; 18 -> "destrava"
                19 -> "servico_frente"; 20 -> "servico_fim"; 26 -> "DESLIGANDO"
                else -> "tipo${e.eventType}"
            }
            if (e.eventType == 5 || e.eventType == 7) continue
            sb.append(fmt.format(Date(e.timeStamp))).append("  ").append(tipo).append("  ")
                .append(e.packageName).append(e.className?.let { " / $it" } ?: "").append('\n')
            n++
        }
        sb.toString()
    } catch (e: Exception) { "erro: ${e.message}" }

    fun pacotes(c: Context): String = buildString {
        val pm = c.packageManager
        append("== quem responde a HOME ==\n")
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        pm.queryIntentActivities(home, 0).forEach {
            append(it.activityInfo.packageName).append('/').append(it.activityInfo.name)
                .append("  prioridade=").append(it.priority).append(" preferido=").append(it.preferredOrder)
                .append(" padrao=").append(it.isDefault).append('\n')
        }
        append("resolve HOME: ").append(InicioActivity.inicioPadrao(c)).append('\n')
        append("\n== preferidos (getPreferredActivities) ==\n")
        try {
            val f = ArrayList<IntentFilter>(); val comp = ArrayList<ComponentName>()
            @Suppress("DEPRECATION") pm.getPreferredActivities(f, comp, null)
            comp.forEachIndexed { i, cn ->
                append(cn.flattenToShortString()).append("  ações=")
                val fi = f.getOrNull(i)
                if (fi != null) { for (k in 0 until fi.countActions()) append(fi.getAction(k)).append(' ')
                    append(" cat="); for (k in 0 until fi.countCategories()) append(fi.getCategory(k)).append(' ') }
                append('\n')
            }
            if (comp.isEmpty()) append("(nenhum visível)\n")
        } catch (e: Exception) { append("erro: ${e.message}\n") }
        append("\n== apps ==\n")
        pm.getInstalledApplications(0).sortedBy { it.packageName }.forEach {
            val sis = it.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM != 0
            append(if (sis) "S " else "  ").append(it.packageName).append("  ")
                .append(it.sourceDir).append("  ").append(File(it.sourceDir).length() / 1024).append(" KB\n")
        }
    }

    /** Caminho do APK (base) de um pacote, ou null. */
    fun apk(c: Context, pacote: String): File? = try {
        File(c.packageManager.getApplicationInfo(pacote, 0).sourceDir).takeIf { it.canRead() }
    } catch (_: PackageManager.NameNotFoundException) { null }
}
