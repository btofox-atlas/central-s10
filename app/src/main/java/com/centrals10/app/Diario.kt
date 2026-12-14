package com.centrals10.app

import android.content.Context
import android.os.SystemClock
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Diário curto do sistema do rádio (ligar, acordar, música, tela inicial). O PC lê em /diario. */
object Diario {
    private var arquivo: File? = null
    private val fmt = SimpleDateFormat("dd/MM HH:mm:ss", Locale.US)

    fun iniciar(c: Context) { arquivo = File(c.filesDir, "diario.txt"); DiarioNuvem.iniciar(c) }

    @Synchronized fun anotar(texto: String) {
        val f = arquivo ?: return
        try {
            val linha = "${fmt.format(Date())} [${SystemClock.elapsedRealtime() / 1000}s] $texto\n"
            f.appendText(linha)
            DiarioNuvem.guardar(linha)
            if (f.length() > 60_000) f.writeText(f.readText().takeLast(40_000))
        } catch (_: Exception) {}
    }

    fun texto(): String = try { arquivo?.takeIf { it.isFile }?.readText() ?: "(vazio)" } catch (e: Exception) { "erro: ${e.message}" }
}
