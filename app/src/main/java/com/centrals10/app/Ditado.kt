package com.centrals10.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Rádio: responder uma mensagem falando (microfone do rádio + reconhecimento do Google, testado em 09/12/2026).
 * Painel de baixo: ouvindo (texto aparece) → Cancelar / Falar de novo / Enviar. Nada sai sem "Enviar"
 * (no mãos livres, sem um "sim" falado depois de ouvir a resposta lida de volta).
 */
object Ditado {
    private val h = Handler(Looper.getMainLooper())
    private enum class Fase { PERGUNTA, DITANDO, PRONTO, CONFIRMA }

    private var janela: View? = null
    private var rec: SpeechRecognizer? = null
    private var foco: AudioFocusRequest? = null
    private var msg: Mensagens.Msg? = null
    private var fase = Fase.DITANDO
    private var maos = false
    private var texto = ""

    private lateinit var tPara: TextView
    private lateinit var tFalado: TextView
    private lateinit var tDica: TextView
    private lateinit var ondas: Ondas
    private lateinit var mic: TextView
    private lateinit var botoes: LinearLayout

    fun temMicrofone(c: Context) = c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Toque em "🎤 Responder". */
    fun abrir(c: Context, m: Mensagens.Msg) = h.post { comecar(c.applicationContext, m, false) }

    /** Mãos livres: o rádio já leu a mensagem; pergunta se quer responder. */
    fun maosLivres(c: Context, m: Mensagens.Msg) = h.post {
        val app = c.applicationContext
        Voz.falar(app, "Mensagem de ${m.titulo}. ${m.texto}. Quer responder?") { comecar(app, m, true) }
    }

    private fun comecar(c: Context, m: Mensagens.Msg, maosLivres: Boolean) {
        if (!temMicrofone(c)) {
            Pilulas.mostrar(c, Pilulas.Aviso("Falta uma permissão", "Microfone (para responder falando)", Pilulas.Nivel.ATENCAO, icone = "microfone",
                acoes = listOf(Pilulas.Acao("Abrir o ajuste", true) { abrirAjusteApp(c) })))
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(c)) { Pilulas.info(c, "Reconhecimento de voz indisponível"); return }
        fechar(c)
        msg = m; maos = maosLivres; texto = ""
        montar(c, m)
        if (maosLivres) { fase = Fase.PERGUNTA; ouvir(c) } else { fase = Fase.DITANDO; ouvir(c) }
    }

    private fun dp(c: Context, v: Float) = (v * c.resources.displayMetrics.density).toInt()

    private fun montar(c: Context, m: Mensagens.Msg) {
        val wm = c.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val raiz = FrameLayout(c).apply { setBackgroundColor(Color.argb(170, 5, 8, 10)); setOnClickListener { fechar(c) } }
        val painel = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(c, 20f), dp(c, 18f), dp(c, 20f), dp(c, 20f)); isClickable = true
            background = GradientDrawable().apply { setColor(Color.rgb(31, 39, 48)); cornerRadius = dp(c, 26f).toFloat() }
        }
        tPara = TextView(c).apply { textSize = 15f; setTextColor(Color.rgb(164, 173, 182)) }
        tPara.text = "Respondendo para ${m.titulo}"
        ondas = Ondas(c)
        tFalado = TextView(c).apply { textSize = 22f; setTextColor(Color.WHITE); minHeight = dp(c, 56f); setPadding(dp(c, 4f), dp(c, 8f), dp(c, 4f), dp(c, 10f)) }
        mic = TextView(c).apply {
            text = "🎙"; textSize = 30f; gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Pilulas.VERDE) }
            setOnClickListener { if (fase == Fase.DITANDO) rec?.stopListening() else { fase = Fase.DITANDO; ouvir(c) } }
        }
        tDica = TextView(c).apply { textSize = 14f; setTextColor(Color.rgb(164, 173, 182)); gravity = Gravity.CENTER; setPadding(0, dp(c, 10f), 0, 0) }
        botoes = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; visibility = View.GONE }
        fun bot(t: String, principal: Boolean, f: () -> Unit) = botoes.addView(TextView(c).apply {
            text = t; textSize = 17f; gravity = Gravity.CENTER; setPadding(0, dp(c, 14f), 0, dp(c, 14f))
            setTextColor(if (principal) Color.rgb(11, 46, 26) else Color.WHITE); if (principal) typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply { setColor(if (principal) Pilulas.VERDE else Color.rgb(58, 66, 75)); cornerRadius = dp(c, 16f).toFloat() }
            setOnClickListener { f() }
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, if (principal) 1.3f else 1f).apply { rightMargin = dp(c, 8f) })
        bot("Cancelar", false) { fechar(c) }
        bot("🎤 Falar de novo", false) { texto = ""; fase = Fase.DITANDO; ouvir(c) }
        bot("Enviar ✓", true) { enviar(c) }

        painel.addView(tPara)
        painel.addView(ondas, LinearLayout.LayoutParams(MATCH_PARENT, dp(c, 56f)).apply { topMargin = dp(c, 8f) })
        painel.addView(tFalado)
        painel.addView(mic, LinearLayout.LayoutParams(dp(c, 72f), dp(c, 72f)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        painel.addView(tDica)
        painel.addView(botoes, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(c, 8f) })
        val dm = c.resources.displayMetrics
        val larg = minOf((dm.widthPixels * 0.94f).toInt(), dp(c, 620f))
        raiz.addView(painel, FrameLayout.LayoutParams(larg, WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(c, 16f) })

        @Suppress("DEPRECATION")
        val tipo = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        val p = WindowManager.LayoutParams(MATCH_PARENT, MATCH_PARENT, tipo, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT)
        try { wm.addView(raiz, p); janela = raiz } catch (_: Exception) {}
    }

    private fun mostrarFase() {
        when (fase) {
            Fase.PERGUNTA -> { tFalado.text = msg?.texto ?: ""; tDica.text = "Quer responder? Diga \"sim\" ou \"não\""; botoes.visibility = View.GONE; mic.visibility = View.VISIBLE }
            Fase.DITANDO -> { tFalado.text = texto; tDica.text = "Ouvindo… toque no microfone para parar"; botoes.visibility = View.GONE; mic.visibility = View.VISIBLE }
            Fase.PRONTO -> { tDica.text = ""; botoes.visibility = View.VISIBLE; mic.visibility = View.GONE }
            Fase.CONFIRMA -> { tDica.text = "Envio? Diga \"sim\" ou \"não\""; botoes.visibility = View.VISIBLE; mic.visibility = View.GONE }
        }
    }

    private fun ouvir(c: Context) {
        mostrarFase()
        rec?.destroy()
        val r = SpeechRecognizer.createSpeechRecognizer(c); rec = r
        abaixarMusica(c)
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) { if (::ondas.isInitialized) ondas.nivel(v) }
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() { ondas.nivel(0f) }
            override fun onError(e: Int) { voltarMusica(c); entendeu(c, null) }
            override fun onResults(b: Bundle?) { voltarMusica(c); entendeu(c, b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()) }
            override fun onPartialResults(b: Bundle?) {
                val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
                if (fase == Fase.DITANDO) tFalado.text = t
            }
            override fun onEvent(t: Int, b: Bundle?) {}
        })
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true))
    }

    private fun sim(t: String?) = t != null && Regex("\\b(sim|quero|pode|envia|manda|responder|claro|isso)\\b").containsMatchIn(t.lowercase())

    private fun entendeu(c: Context, t: String?) {
        if (janela == null) return
        when (fase) {
            Fase.PERGUNTA -> if (sim(t)) Voz.falar(c, "Pode falar") { fase = Fase.DITANDO; ouvir(c) } else fechar(c)
            Fase.DITANDO -> {
                if (t.isNullOrBlank()) { tFalado.text = "Não entendi. Toque em Falar de novo."; fase = Fase.PRONTO; mostrarFase(); return }
                texto = t; tFalado.text = t
                if (maos) { fase = Fase.CONFIRMA; mostrarFase(); Voz.falar(c, "Vou enviar: $t. Envio?") { ouvir(c) } }
                else { fase = Fase.PRONTO; mostrarFase() }
            }
            Fase.CONFIRMA -> if (sim(t)) enviar(c) else { Voz.falar(c, "Cancelado"); fechar(c) }
            Fase.PRONTO -> {}
        }
    }

    private fun enviar(c: Context) {
        val m = msg ?: return
        if (texto.isBlank()) return
        Mensagens.responder(m, texto)
        if (maos) Voz.falar(c, "Enviando")
        fechar(c)
    }

    fun fechar(c: Context) {
        rec?.destroy(); rec = null
        voltarMusica(c)
        janela?.let { try { (c.getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(it) } catch (_: Exception) {} }
        janela = null
    }

    private fun abaixarMusica(c: Context) {
        if (Build.VERSION.SDK_INT < 26 || foco != null) return
        val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        foco = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).build()).build()
        try { am.requestAudioFocus(foco!!) } catch (_: Exception) {}
    }
    private fun voltarMusica(c: Context) {
        val f = foco ?: return; foco = null
        if (Build.VERSION.SDK_INT >= 26) try { (c.getSystemService(Context.AUDIO_SERVICE) as AudioManager).abandonAudioFocusRequest(f) } catch (_: Exception) {}
    }

    fun abrirAjusteApp(c: Context) = try {
        c.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + c.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {}

    /** Barrinhas que mexem com o volume da voz. */
    private class Ondas(c: Context) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Pilulas.VERDE }
        private val alt = FloatArray(14) { 0.15f }
        fun nivel(rms: Float) {
            val v = ((rms + 2f) / 12f).coerceIn(0.08f, 1f)
            for (i in 0 until alt.size - 1) alt[i] = alt[i + 1]
            alt[alt.size - 1] = v; invalidate()
        }
        override fun onDraw(cv: Canvas) {
            val w = width / (alt.size * 2f); var x = (width - w * (alt.size * 2 - 1)) / 2f
            for (a in alt) { val hh = height * a; cv.drawRoundRect(RectF(x, (height - hh) / 2, x + w, (height + hh) / 2), w / 2, w / 2, p); x += 2 * w }
        }
    }
}
