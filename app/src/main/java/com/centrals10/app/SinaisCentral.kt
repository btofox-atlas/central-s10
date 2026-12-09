package com.centrals10.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.provider.Settings
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Descobrir como a central sabe que a lanterna do carro acendeu (fio "ILL": acende os botões e escurece a tela).
 * Grava em files/obd/sinais.txt toda mudança nos ajustes do Android (System, Global, Secure) e no modo noite.
 * Só observa: não muda nada. Depois de achar o sinal, ele vira a luz da TR4 na tela inicial.
 */
object SinaisCentral {
    private var iniciado = false
    private lateinit var app: Context
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    fun arquivo(c: Context) = File(File(c.getExternalFilesDir(null), "obd").apply { mkdirs() }, "sinais.txt")

    private fun gravar(t: String) {
        try {
            val f = arquivo(app)
            if (f.length() > 2_000_000) f.delete()
            f.appendText("${fmt.format(Date())}\t$t\n")
        } catch (_: Exception) {}
    }

    fun iniciar(c: Context) {
        if (iniciado) return
        iniciado = true
        app = c.applicationContext
        val t = HandlerThread("sinais").apply { start() }
        val h = Handler(t.looper)
        gravar("== começou (versão ${BuildConfig.VERSION_NAME})")
        val tabelas = listOf(Settings.System.CONTENT_URI, Settings.Global.CONTENT_URI, Settings.Secure.CONTENT_URI)
        for (u in tabelas) {
            try {
                app.contentResolver.registerContentObserver(u, true, object : ContentObserver(h) {
                    override fun onChange(self: Boolean, uri: Uri?) {
                        val chave = uri?.lastPathSegment ?: return
                        gravar("${u.lastPathSegment}/$chave = ${ler(u, chave)}")
                    }
                })
            } catch (e: Exception) { gravar("não deu para observar $u: $e") }
        }
        // Modo noite / configuração (algumas centrais trocam para "noite" com a lanterna)
        val rec = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val cfg = c.resources.configuration
                gravar("${i.action} uiMode=${cfg.uiMode and Configuration.UI_MODE_NIGHT_MASK}")
            }
        }
        try {
            app.registerReceiver(rec, IntentFilter(Intent.ACTION_CONFIGURATION_CHANGED), null, h)
        } catch (_: Exception) {}
    }

    private fun ler(u: Uri, chave: String): String = try {
        when (u) {
            Settings.System.CONTENT_URI -> Settings.System.getString(app.contentResolver, chave)
            Settings.Global.CONTENT_URI -> Settings.Global.getString(app.contentResolver, chave)
            else -> Settings.Secure.getString(app.contentResolver, chave)
        } ?: "null"
    } catch (e: Exception) { "?($e)" }

    /**
     * Lanterna do carro acesa? A central (com "farol" ligado nos ajustes) troca o brilho da tela para o noturno
     * quando o fio da lanterna (ILL) recebe 12 V. null = não dá para saber (brilho de dia = de noite).
     */
    fun lanternaAcesa(c: Context): Boolean? {
        val r = c.contentResolver
        fun n(k: String) = try { Settings.System.getString(r, k)?.toIntOrNull() } catch (_: Exception) { null }
        val atual = n("screen_brightness") ?: return null
        val dia = n("day_screen_brightness") ?: return null
        val noite = n("night_screen_brightness") ?: return null
        if (dia == noite) return null
        return atual == noite
    }

    /** Foto de todos os ajustes agora (para comparar lanterna apagada x acesa). */
    fun foto(c: Context): String = buildString {
        for (u in listOf(Settings.System.CONTENT_URI, Settings.Global.CONTENT_URI, Settings.Secure.CONTENT_URI)) {
            try {
                c.contentResolver.query(u, arrayOf("name", "value"), null, null, null)?.use { cur ->
                    while (cur.moveToNext()) append(u.lastPathSegment).append('/').append(cur.getString(0)).append(" = ").append(cur.getString(1)).append('\n')
                }
            } catch (e: Exception) { append("${u.lastPathSegment}: $e\n") }
        }
        append("uiMode = ").append(c.resources.configuration.uiMode).append('\n')
    }
}
