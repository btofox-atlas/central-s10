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
    private val fila = ArrayList<Pair<String, (() -> Unit)?>>()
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

    fun falar(c: Context, frase: String, depoisDe: (() -> Unit)? = null) = h.post {
        app = c.applicationContext
        val t = tts
        if (t != null && pronto) { dizer(frase, depoisDe); return@post }
        fila += frase to depoisDe
        if (t == null) {
            tts = TextToSpeech(c.applicationContext) { st ->
                h.post {
                    pronto = st == TextToSpeech.SUCCESS
                    if (!pronto) {
                        if (!avisouSemMotor) { avisouSemMotor = true; Diario.anotar("voz: não falou (status $st, motor de fala instalado: ${app?.let { temMotor(it) }})") }
                        fila.forEach { it.second?.invoke() }; fila.clear(); tts = null; return@post
                    }
                    tts?.language = Locale("pt", "BR")
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(id: String?) {}
                        override fun onDone(id: String?) { id?.let { k -> h.post { depois.remove(k)?.invoke() } } }
                        @Deprecated("") override fun onError(id: String?) { onDone(id) }
                    })
                    fila.forEach { dizer(it.first, it.second) }; fila.clear()
                }
            }
        }
    }

    private fun dizer(frase: String, depoisDe: (() -> Unit)?) {
        val id = "v" + (++n)
        if (depoisDe != null) depois[id] = depoisDe
        tts?.speak(frase, TextToSpeech.QUEUE_ADD, parametros(app), id)
    }

    fun calar() = h.post { tts?.stop(); depois.clear() }
}
