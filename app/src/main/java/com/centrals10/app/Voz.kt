package com.centrals10.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/** Fala em português (uma voz só para o app todo). [depois] roda quando termina de falar. */
object Voz {
    private val h = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var pronto = false
    private val fila = ArrayList<Triple<String, (() -> Unit)?, Long>>()
    private val depois = HashMap<String, () -> Unit>()
    private var n = 0

    /** O aparelho tem um programa de fala (motor de voz)? O rádio veio sem nenhum: aí nada é falado. */
    fun temMotor(c: Context): Boolean = try {
        c.packageManager.queryIntentServices(android.content.Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0).isNotEmpty()
    } catch (_: Exception) { true }
    private var avisouSemMotor = false

    private var app: Context? = null

    /** Volume da voz em relação à música (Prefs.vozVolume / 10). */
    fun parametros(c: Context?): android.os.Bundle = android.os.Bundle().apply {
        val v = c?.let { Prefs.vozVolume(it) } ?: 10
        putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, v / 10f)
    }

    /**
     * Liga o motor de fala logo que a Central abre (22/12/2026: a 1ª frase de cada viagem saía bem atrasada porque o
     * rádio fecha os apps ao desligar e a voz só era ligada na hora de falar). Não abre tela nenhuma: não atrapalha o PPA ON.
     */
    fun aquecer(c: Context, renovar: Boolean = false) = h.post {
        app = c.applicationContext
        // Ao acordar (renovar): o rádio fecha o motor de fala ao desligar a chave mesmo com a Central viva
        // (22/12 11:11: voz ligou só na hora da pergunta, 15 s). Recria já, se não estiver falando nada.
        if (renovar && tts != null && fila.isEmpty() && depois.isEmpty()) {
            try { tts?.shutdown() } catch (_: Exception) {}
            tts = null; pronto = false
        }
        if (tts == null) { ligadoEm = android.os.SystemClock.elapsedRealtime(); criar(c.applicationContext) }
    }
    private var ligadoEm = 0L
    /** Hora em que cada frase foi pedida (para anotar no diário quanto demorou para começar). */
    private val pedidoEm = HashMap<String, Pair<Long, String>>()

    fun falar(c: Context, frase: String, depoisDe: (() -> Unit)? = null) {
        val pedido = android.os.SystemClock.elapsedRealtime()
        h.post { falarJa(c, frase, depoisDe, pedido) }
    }

    private fun falarJa(c: Context, frase: String, depoisDe: (() -> Unit)?, pedido: Long) {
        app = c.applicationContext
        val t = tts
        if (t != null && pronto) { dizer(frase, depoisDe, pedido); return }
        fila += Triple(frase, depoisDe, pedido)
        if (t == null) { ligadoEm = android.os.SystemClock.elapsedRealtime(); criar(c.applicationContext) }
    }

    private fun criar(c: Context) {
        tts = TextToSpeech(c) { st ->
                h.post {
                    pronto = st == TextToSpeech.SUCCESS
                    if (!pronto) {
                        if (!avisouSemMotor) { avisouSemMotor = true; Diario.anotar("voz: não falou (status $st, motor de fala instalado: ${app?.let { temMotor(it) }})") }
                        fila.forEach { it.second?.invoke() }; fila.clear(); tts = null; return@post
                    }
                    tts?.language = Locale("pt", "BR")
                    escolherVozInstalada()
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(id: String?) {
                            val (t0, f) = synchronized(pedidoEm) { id?.let { pedidoEm.remove(it) } } ?: return
                            val ms = android.os.SystemClock.elapsedRealtime() - t0
                            Diario.anotar("voz: começou em ${"%.1f".format(ms / 1000.0).replace('.', ',')} s \"${f.take(40)}\"")
                        }
                        override fun onDone(id: String?) {
                            if (id == AQUECER) { Diario.anotar("voz: aquecida em ${"%.1f".format((android.os.SystemClock.elapsedRealtime() - ligadoEm) / 1000.0).replace('.', ',')} s"); return }
                            id?.let { k -> synchronized(pedidoEm) { pedidoEm.remove(k) }; h.post { depois.remove(k)?.invoke() } }
                        }
                        @Deprecated("") override fun onError(id: String?) { onDone(id) }
                    })
                    if (fila.isEmpty()) aquecerModelo()
                    fila.forEach { dizer(it.first, it.second, it.third) }; fila.clear()
                }
            }
    }

    /**
     * Sempre a voz em português INSTALADA no rádio (sem internet): a voz "de rede" do Google atrasa no 4G
     * e não fala sem internet. Escolhe a de melhor qualidade entre as instaladas; anota no diário qual ficou.
     */
    private fun escolherVozInstalada() {
        val t = tts ?: return
        try {
            val todas = t.voices.orEmpty().filter { it.locale.language == "pt" }
            val instaladas = todas.filter {
                !it.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
            }
            val v = instaladas.sortedWith(compareBy<android.speech.tts.Voice>({ it.locale.country != "BR" }, { -it.quality }, { it.latency })).firstOrNull()
            if (v != null) t.voice = v
            Diario.anotar("voz: pronta em ${"%.1f".format((android.os.SystemClock.elapsedRealtime() - ligadoEm) / 1000.0).replace('.', ',')} s, " +
                (if (v != null) "voz instalada ${v.name}" else "NENHUMA voz pt instalada (${todas.size} pela internet)"))
        } catch (e: Exception) { Diario.anotar("voz: não consegui escolher a voz ($e)") }
    }

    private fun dizer(frase: String, depoisDe: (() -> Unit)?, pedido: Long) {
        val id = "v" + (++n)
        synchronized(pedidoEm) { pedidoEm[id] = pedido to frase }
        if (depoisDe != null) depois[id] = depoisDe
        tts?.speak(frase, TextToSpeech.QUEUE_ADD, parametros(app), id)
    }

    fun calar() = h.post { tts?.stop(); depois.clear() }

    private const val AQUECER = "aquecer"
    /**
     * 22/12/2026: mesmo com a voz pronta, a 1ª frase depois de ligar começou 10 s depois (o modelo da voz só carrega na
     * 1ª fala, junto com o PPA ON e o Spotify abrindo). Gera uma palavra para um arquivo, SEM tocar som, para carregar antes.
     */
    private fun aquecerModelo() {
        val c = app ?: return
        try {
            val f = java.io.File(c.cacheDir, "voz-aquecer.wav")
            tts?.synthesizeToFile("Olá", android.os.Bundle(), f, AQUECER)
        } catch (_: Exception) {}
    }
}
