package com.centrals10.app

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Cópia do diário no Google Drive do usuário (v1.4), para não perder o que aconteceu longe da rede de casa.
 *
 * Cada linha do diário também vai para "diario-envio.txt" (pendente). A cada 5 min, com internet, a Central manda o
 * pendente + os eventos de uso (Investiga.usosDesde) para um Apps Script do próprio usuário, que grava no Drive.
 * Deu certo = tira do pendente só o que foi mandado. Sem internet = guarda (até [MAX] bytes, descarta o mais velho).
 * O endereço do script é segredo: fica só nas preferências do rádio (posto pelo PC em /nuvem?url=), nunca no código.
 * O acesso pela rede de casa (/diario, /usos) continua igual.
 */
object DiarioNuvem {
    private const val INTERVALO = 5 * 60_000L
    private const val MAX = 800_000L
    private const val MAX_ENVIO = 200_000
    private const val MAX_ENVIO_LOG = 120_000

    private var app: Context? = null
    private var pendente: File? = null
    private val linhaH by lazy { HandlerThread("diario-nuvem").apply { start() } }
    private val h by lazy { Handler(linhaH.looper) }
    private val fmt = SimpleDateFormat("dd/MM HH:mm:ss", Locale.US)

    @Volatile var ultimoOk = 0L; private set
    @Volatile var ultimoErro: String? = null; private set

    fun iniciar(c: Context) {
        if (app != null) return
        app = c.applicationContext
        pendente = File(c.filesDir, "diario-envio.txt")
        h.postDelayed(ciclo, 60_000L)
        LogSistema.iniciar(c)
        Localizar.iniciar(c)
    }

    /** Chamado pelo Diario a cada linha (já dentro do synchronized do Diario). */
    fun guardar(linha: String) {
        val f = pendente ?: return
        try {
            f.appendText(linha)
            if (f.length() > MAX) f.writeText(f.readText().takeLast((MAX * 3 / 4).toInt()))
        } catch (_: Exception) {}
    }

    private val ciclo = object : Runnable {
        override fun run() {
            try { enviar() } catch (_: Exception) {}
            h.postDelayed(this, INTERVALO)
        }
    }

    /** Pedir um envio já (desligando a chave, ou pelo PC). */
    fun enviarJa() { h.post { try { enviar() } catch (_: Exception) {} } }

    private fun enviar(): Boolean {
        val c = app ?: return false
        val url = Prefs.diarioUrl(c) ?: return false
        val f = pendente ?: return false
        val texto = synchronized(Diario) { if (f.isFile) f.readText() else "" }
        val parte = Envio.pedaco(texto, MAX_ENVIO)
        val desde = Prefs.diarioUsosDesde(c).takeIf { it > 0 } ?: (System.currentTimeMillis() - 3_600_000L)
        val agora = System.currentTimeMillis()
        val usos = Investiga.usosDesde(c, desde, agora)
        val parteLog = LogSistema.pedaco(MAX_ENVIO_LOG)
        if (parte.isEmpty() && usos.isBlank() && parteLog.isEmpty()) return true
        val corpo = buildString {
            append("===== ${fmt.format(Date(agora))} · Central ${BuildConfig.VERSION_NAME} · ${Prefs.nomeCarro(c)} =====\n")
            if (parte.isNotEmpty()) append("--- diário ---\n").append(parte)
            if (usos.isNotBlank()) append("--- uso dos apps ---\n").append(usos)
            if (parteLog.isNotEmpty()) append("--- registro do sistema (logcat) ---\n").append(parteLog)
        }
        return try {
            val r = postar(url, corpo)
            if (r.trim().startsWith("ok")) {
                synchronized(Diario) {
                    // Tira só o que foi mandado (linhas novas que chegaram durante o envio ficam).
                    val atual = if (f.isFile) f.readText() else ""
                    f.writeText(Envio.semOMandado(atual, parte))
                }
                Prefs.setDiarioUsosDesde(c, agora)
                if (parteLog.isNotEmpty()) LogSistema.mandado(parteLog)
                ultimoOk = agora; ultimoErro = null
                true
            } else { ultimoErro = "resposta: ${r.take(120)}"; false }
        } catch (e: Exception) { ultimoErro = "${e.javaClass.simpleName}: ${e.message}"; false }
    }

    /** POST de texto. O Apps Script responde 302 para outro endereço onde fica a resposta (GET). */
    fun postar(url: String, corpo: String): String {
        val b = corpo.toByteArray(Charsets.UTF_8)
        val con = URL(url).openConnection() as HttpURLConnection
        con.instanceFollowRedirects = false
        con.connectTimeout = 15_000; con.readTimeout = 30_000
        con.requestMethod = "POST"; con.doOutput = true
        con.setRequestProperty("Content-Type", "text/plain; charset=utf-8")
        con.setFixedLengthStreamingMode(b.size)
        con.outputStream.use { it.write(b) }
        val cod = con.responseCode
        if (cod in 300..399) {
            val dest = con.getHeaderField("Location") ?: return "sem destino ($cod)"
            con.disconnect()
            // O Apps Script só responde o 302 DEPOIS de rodar (já gravou no Drive). Se a 2ª parte falhar (chave desligada,
            // rede caindo), conta como entregue: antes o mesmo pedaço ia de novo no envio seguinte (diário 19/12: linhas
            // de 08:52-08:53 repetidas às 12:17).
            val g = URL(dest).openConnection() as HttpURLConnection
            g.connectTimeout = 15_000; g.readTimeout = 30_000
            return try { g.inputStream.bufferedReader().readText() } catch (_: Exception) { "ok (sem a confirmação)" } finally { g.disconnect() }
        }
        return try {
            (if (cod < 400) con.inputStream else con.errorStream)?.bufferedReader()?.readText() ?: "código $cod"
        } finally { con.disconnect() }
    }

    fun texto(c: Context): String = buildString {
        val url = Prefs.diarioUrl(c)
        append("endereço: ${if (url == null) "não configurado" else url.take(40) + "…"}\n")
        append("pendente: ${pendente?.takeIf { it.isFile }?.length() ?: 0} bytes\n")
        append("último envio ok: ${if (ultimoOk == 0L) "-" else fmt.format(Date(ultimoOk))}\n")
        append("último erro: ${ultimoErro ?: "-"}\n")
    }

    /** Uma linha para os ajustes do rádio. */
    fun resumo(c: Context): String = when {
        Prefs.diarioUrl(c) == null -> "Cópia do diário no Drive: não configurada"
        ultimoErro != null -> "Cópia do diário no Drive: guardando para mandar depois"
        ultimoOk > 0 -> "Cópia do diário no Drive: mandada às ${SimpleDateFormat("HH:mm", Locale.US).format(Date(ultimoOk))}"
        else -> "Cópia do diário no Drive: ligada"
    }
}
