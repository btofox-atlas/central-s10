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

    fun iniciar(c: Context) {
        arquivo = File(c.filesDir, "diario.txt"); DiarioNuvem.iniciar(c)
        // Se a Central travar (erro), anota no diário antes de fechar: assim dá para saber se o app caiu ou foi fechado.
        if (!pegaErro) {
            pegaErro = true
            val antes = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { t, e ->
                try { anotar("ERRO (o app caiu) em ${t.name}: $e\n    " + e.stackTrace.take(8).joinToString("\n    ")) } catch (_: Throwable) {}
                antes?.uncaughtException(t, e)
            }
        }
    }
    private var pegaErro = false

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
