package com.centrals10.app

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.LocationManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
import com.centrals10.app.Comandos.Cmd
import org.json.JSONObject
import kotlin.concurrent.thread

/** Recado do app "Assistente S10" (botão NAVI): abre a janela do assistente sem trocar de tela. */
class AssistenteReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Assistente.abrir(c)
        Assistente.voltarDepois(c)
        resultCode = android.app.Activity.RESULT_OK
    }
}

/** Reserva: o app "Assistente S10" abre esta tela se a Central não respondeu ao recado. */
class AssistenteActivity : android.app.Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Assistente.voltarDepois(this)   // antes de fechar: a tela de fábrica (que fica embaixo do NAVI) não chega a aparecer
        Assistente.abrir(this)
        finish()
        overridePendingTransition(0, 0)
    }
}

/**
 * Assistente de voz: ouve um comando (reconhecimento do Google em pt-BR), mostra o que entendeu, faz e responde falando.
 * Janela por cima de tudo (como o ditado), para funcionar com o Waze aberto.
 */
object Assistente {
    private val h = Handler(Looper.getMainLooper())
    private var janela: View? = null
    private var rec: SpeechRecognizer? = null
    private var foco: AudioFocusRequest? = null
    private lateinit var tFalado: TextView
    private lateinit var tDica: TextView
    private lateinit var mic: TextView
    private lateinit var botoes: LinearLayout
    private lateinit var botoesPergunta: LinearLayout
    /** Portão esperando o "sim" (pergunta do PortaoGps), ou null no uso normal. */
    private var pergunta: String? = null
    /** A pergunta do portão é na saída ("para sair?") e a dica mostrada com ela (com o aviso de sem internet, se for o caso). */
    private var perguntaSaida = false
    /** A pergunta é a de FECHAR (depois de abrir), na mesma janelinha da de abrir (pedido do usuário 21/12/2026). */
    private var perguntaFechar = false
    private lateinit var botSim: TextView
    private var dicaPergunta = DICA_PORTAO

    private const val EXEMPLOS = "Exemplos: \"abre o portão\" · \"me leva para casa\" · \"tocar Legião Urbana\" · " +
        "\"quanto tem de diesel\" · \"como estão os pneus\" · \"aqui é minha casa\" · \"aqui é o barracão\""

    /** Telas que o rádio põe no meio quando o NAVI é apertado (a tela de fábrica, que mostra o "defina a inicialização"). */
    private val NO_MEIO = setOf("com.dofun.variety", "android", "com.android.systemui", Atualizador.PKG_ASSISTENTE)
    
    /**
     * O NAVI passa pela tela de fábrica do rádio: quando o app "Assistente S10" fecha, o rádio fica nela
     * (e ela pede para "definir a inicialização padrão"). Então, logo depois, traz de volta o app que estava na frente.
     */
    fun voltarDepois(c: Context) {
        val app = c.applicationContext
        val pkg = ultimoNaFrente(app, depoisDe = 0L)?.substringBefore('/')
        val i = if (pkg == null || pkg == app.packageName || pkg in TelaDividida.NAVS_PUB) Intent(app, InicioActivity::class.java)
                else app.packageManager.getLaunchIntentForPackage(pkg) ?: Intent(app, InicioActivity::class.java)
        Diario.anotar("assistente: NAVI, mantendo ${i.component?.className ?: pkg} na frente")
        try { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)) } catch (_: Exception) {}
    }

    /** Último app que abriu na tela (pacote/tela), pelo "Acesso ao uso". todos = conta também a tela de fábrica. */
    private fun ultimoNaFrente(c: Context, depoisDe: Long, todos: Boolean = false): String? {
        if (!TelaDividida.temAcessoUso(c)) return null
        return try {
            val us = c.getSystemService(Context.USAGE_STATS_SERVICE) as android.app.usage.UsageStatsManager
            val fim = System.currentTimeMillis()
            val ev = us.queryEvents(maxOf(depoisDe, fim - 3 * 3600_000L), fim)
            val e = android.app.usage.UsageEvents.Event()
            var ultimo: String? = null
            while (ev.hasNextEvent()) {
                ev.getNextEvent(e)
                if (e.eventType != android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED) continue
                if (!todos && (e.packageName in NO_MEIO || e.className?.endsWith("AssistenteActivity") == true)) continue
                ultimo = "${e.packageName}/${e.className}"
            }
            ultimo
        } catch (_: Exception) { null }
    }

    /** Aberto pela piscada dupla do farol alto: sem fala, fecha sozinho (pode ter sido só um sinal para outro carro). */
    private var porFarol = false

    /** Piscada dupla do farol alto: "sim" se o portão está perguntando; senão abre o assistente (se ligado nos ajustes). */
    fun piscouFarol(c: Context) = h.post {
        val app = c.applicationContext
        if (!Prefs.ehS10(app)) return@post
        val fechar = pergunta == null && fecharEsperando()
        Diario.anotar("farol alto: piscada dupla" + when { pergunta != null -> " (sim ao portão)"; fechar -> " (fechar o portão)"; else -> "" })
        if (pergunta != null) { responderPergunta(app, "sim"); return@post }
        if (fechar) { fecharPortao(app); return@post }
        if (janela != null || !Prefs.farolAssistente(app)) return@post
        bipe(true)
        abrir(app, true)
    }

    fun abrir(c: Context, farol: Boolean = false) = h.post {
        val app = c.applicationContext
        if (janela != null) { fechar(app); return@post }   // apertar NAVI de novo fecha
        porFarol = farol
        if (!Ditado.temMicrofone(app)) {
            Pilulas.mostrar(app, Pilulas.Aviso("Falta uma permissão", "Microfone (para o assistente)", Pilulas.Nivel.ATENCAO, icone = "mic",
                acoes = listOf(Pilulas.Acao("Abrir o ajuste", true) { Ditado.abrirAjusteApp(app) })))
            return@post
        }
        if (!SpeechRecognizer.isRecognitionAvailable(app)) { Pilulas.info(app, "Reconhecimento de voz indisponível"); return@post }
        Ditado.fechar(app)
        montar(app)
        ouvir(app)
    }

    private fun dp(c: Context, v: Float) = (v * c.resources.displayMetrics.density).toInt()

    private fun montar(c: Context) {
        val wm = c.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val raiz = FrameLayout(c).apply { setBackgroundColor(Color.argb(150, 5, 8, 10)); setOnClickListener { fechar(c) } }
        val painel = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(c, 20f), dp(c, 18f), dp(c, 20f), dp(c, 20f)); isClickable = true
            background = GradientDrawable().apply { setColor(Estilo.CARTAO); cornerRadius = dp(c, 26f).toFloat(); setStroke(dp(c, 1f), Estilo.LINHA) }
        }
        val titulo = TextView(c).apply { text = "Assistente ${Prefs.nomeCarro(c)}"; textSize = 15f; setTextColor(Estilo.TEXTO2) }
        tFalado = TextView(c).apply { textSize = 24f; setTextColor(Estilo.TEXTO); minHeight = dp(c, 64f); setPadding(dp(c, 4f), dp(c, 10f), dp(c, 4f), dp(c, 10f)) }
        mic = TextView(c).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Estilo.AZUL) }
            Icones.emCima(this, "mic", Color.WHITE, dp(c, 40f))
            setOnClickListener { if (rec != null) rec?.stopListening() else ouvir(c) }
        }
        tDica = TextView(c).apply { textSize = 14f; setTextColor(Estilo.TEXTO2); gravity = Gravity.CENTER; setPadding(0, dp(c, 10f), 0, 0) }
        botoes = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; visibility = View.GONE }
        fun bot(t: String, principal: Boolean, f: () -> Unit) = botoes.addView(TextView(c).apply {
            text = t; textSize = 17f; gravity = Gravity.CENTER; setPadding(0, dp(c, 14f), 0, dp(c, 14f))
            setTextColor(if (principal) Estilo.AZUL_ESCURO else Color.WHITE); if (principal) typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply { setColor(if (principal) Estilo.AZUL else Estilo.LINHA); cornerRadius = dp(c, 16f).toFloat() }
            setOnClickListener { f() }
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { rightMargin = dp(c, 8f) })
        bot("Fechar", false) { fechar(c) }
        bot("Ajustes", false) {
            fechar(c)
            tela(c, MainActivity::class.java) { putExtra(MainActivity.EXTRA_AJUSTES, true) }
        }
        bot("Falar de novo", true) { ouvir(c) }
        botoesPergunta = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; visibility = View.GONE }
        fun botP(t: String, principal: Boolean, f: () -> Unit) = botoesPergunta.addView(TextView(c).apply {
            text = t; textSize = 20f; gravity = Gravity.CENTER; setPadding(0, dp(c, 18f), 0, dp(c, 18f))
            setTextColor(if (principal) Estilo.AZUL_ESCURO else Color.WHITE); if (principal) typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply { setColor(if (principal) Estilo.AZUL else Estilo.LINHA); cornerRadius = dp(c, 16f).toFloat() }
            setOnClickListener { f() }
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { rightMargin = dp(c, 8f) })
        botP("Não", false) { responderPergunta(c, "nao") }
        botP("Abrir", true) { responderPergunta(c, "sim") }
        botSim = botoesPergunta.getChildAt(1) as TextView

        painel.addView(titulo)
        painel.addView(tFalado)
        painel.addView(mic, LinearLayout.LayoutParams(dp(c, 76f), dp(c, 76f)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        painel.addView(tDica)
        painel.addView(botoes, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(c, 10f) })
        painel.addView(botoesPergunta, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(c, 10f) })
        val dm = c.resources.displayMetrics
        val larg = minOf((dm.widthPixels * 0.94f).toInt(), dp(c, 620f))
        raiz.addView(painel, FrameLayout.LayoutParams(larg, WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(c, 16f) })

        @Suppress("DEPRECATION")
        val tipo = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        val p = WindowManager.LayoutParams(MATCH_PARENT, MATCH_PARENT, tipo, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT)
        try { wm.addView(raiz, p); janela = raiz } catch (e: Exception) { Diario.anotar("assistente: sem janela ($e)") }
    }

    /** Erros do reconhecimento que querem dizer "sem internet" (o rádio não tem o pacote de pt-BR offline):
     *  1 tempo da rede, 2 rede, 4 servidor, 11 servidor desconectou, 12/13 idioma indisponível.
     *  Diário 14/12 18:08: três erros 13 seguidos com o Wi-Fi do Starlink sem internet. */
    private val ERROS_REDE = setOf(1, 2, 4, 11, 12, 13)
    private const val SEM_REDE = "Sem internet agora: o reconhecimento de voz precisa de internet."

    private fun ouvir(c: Context, tentativa: Int = 0) {
        if (janela == null) return
        tFalado.text = "Pode falar…"; tFalado.setTextColor(Estilo.TEXTO2); disse = ""
        tFalado.textSize = 24f; tFalado.typeface = Typeface.DEFAULT; tFalado.setCompoundDrawables(null, null, null, null)
        tDica.text = EXEMPLOS; botoes.visibility = View.VISIBLE; mic.visibility = View.VISIBLE
        pergunta?.let { q ->
            tFalado.text = textoPergunta(q, perguntaSaida, perguntaFechar); tFalado.setTextColor(Estilo.TEXTO); tFalado.textSize = 26f; tFalado.typeface = Typeface.DEFAULT_BOLD
            tDica.text = dicaPergunta
            botoes.visibility = View.GONE; botoesPergunta.visibility = View.VISIBLE
        }
        rec?.destroy()
        val r = SpeechRecognizer.createSpeechRecognizer(c); rec = r
        abaixarMusica(c)
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) { mic.alpha = (0.55f + (v + 2f) / 20f).coerceIn(0.55f, 1f) }
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() { mic.alpha = 1f }
            override fun onError(e: Int) {
                if (rec !== r) return   // resposta atrasada de um reconhecedor que já foi trocado: não mexe no atual
                rec = null
                Diario.anotar("assistente: erro do reconhecimento $e" + if (tentativa > 0) " (tentativa ${tentativa + 1})" else "")
                // 8 = ocupado: o anterior (ou o Waze, logo depois de abrir a navegação) ainda não soltou o microfone.
                // Diário 14/12 18:10: três erros 8 seguidos. Espera um pouco e tenta de novo, no máximo 2 vezes.
                if (e == SpeechRecognizer.ERROR_RECOGNIZER_BUSY && tentativa < 2) {
                    try { r.destroy() } catch (_: Exception) {}
                    h.postDelayed({ if (janela != null && rec == null) ouvir(c, tentativa + 1) }, 900L)
                    return
                }
                voltarMusica(c)
                if (e in ERROS_REDE && janela != null) {
                    mic.visibility = View.GONE
                    // Pergunta do portão: mantém os botões Abrir/Não (e a piscada do farol) até responder ou se afastar.
                    if (pergunta != null) { tDica.text = "$SEM_REDE\nToque em ${if (perguntaFechar) "Fechar" else "Abrir"} ou pisque o farol alto 2 vezes."; return }
                    // Antes, aberto pelo farol, fechava calado e parecia que o assistente não funcionava.
                    naoEntendi(c, SEM_REDE)
                    if (porFarol) h.postDelayed({ if (rec == null) fechar(c) }, 5000L)   // não fecha se tocou "Falar de novo"
                    return
                }
                entendeu(c, null)
            }
            override fun onResults(b: Bundle?) {
                if (rec !== r) return
                rec = null; voltarMusica(c)
                val opcoes = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                entendeu(c, Comandos.melhor(opcoes, pergunta != null))
            }
            override fun onPartialResults(b: Bundle?) {
                if (rec !== r) return
                val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
                if (t.isNotBlank()) { tFalado.text = t; tFalado.setTextColor(Estilo.TEXTO) }
            }
            override fun onEvent(t: Int, b: Bundle?) {}
        })
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            // Dá um pouco mais de tempo antes de achar que a pessoa parou de falar (barulho do motor).
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L))
    }

    private fun entendeu(c: Context, frase: String?) {
        if (janela == null) return
        mic.visibility = View.GONE
        if (pergunta != null) { responderPergunta(c, frase); return }
        if (frase.isNullOrBlank() && porFarol) { Diario.anotar("assistente (farol): nada falado, fechando"); fechar(c); return }
        if (frase.isNullOrBlank()) { naoEntendi(c, "Não ouvi nada. Fale perto do rádio."); return }
        tFalado.text = frase; tFalado.setTextColor(Estilo.TEXTO); disse = frase
        val cmd = Comandos.interpretar(frase)
        Diario.anotar("assistente: \"$frase\" -> ${cmd.javaClass.simpleName}")
        executar(c, cmd)
    }

    private var disse = ""
    /** Quantas vezes a pergunta do portão já ouviu de novo sozinha. */
    private var reouvir = 0

    /** Mostra a resposta GRANDE no lugar da frase (cor = deu certo ou não), toca um bipe e fala (se o rádio tiver voz). */
    private fun mostrarResposta(c: Context, resposta: String, ok: Boolean) {
        tFalado.text = resposta
        tFalado.textSize = 26f
        tFalado.typeface = Typeface.DEFAULT_BOLD
        tFalado.setTextColor(if (ok) Estilo.VERDE else Estilo.AMBAR)
        Icones.antes(tFalado, if (ok) "ok" else "info", if (ok) Estilo.VERDE else Estilo.AMBAR)
        bipe(ok)
        Voz.falar(c, resposta)
    }

    private fun bipe(ok: Boolean) = try {
        val t = android.media.ToneGenerator(AudioManager.STREAM_MUSIC, 90)
        t.startTone(if (ok) android.media.ToneGenerator.TONE_PROP_ACK else android.media.ToneGenerator.TONE_PROP_NACK, 300)
        h.postDelayed({ t.release() }, 600)
    } catch (_: Exception) {}

    /** Linha de baixo: o que a pessoa disse (e, sem voz no rádio, como ter a resposta falada). */
    private fun rodape(c: Context): String {
        val falou = if (disse.isNotBlank()) "Você disse: \"$disse\"" else ""
        val semVoz = if (Voz.temMotor(c)) "" else "Para ouvir a resposta falada, instale \"Serviços de fala do Google\" na Play Store do rádio."
        return listOf(falou, semVoz).filter { it.isNotBlank() }.joinToString("\n")
    }

    private fun naoEntendi(c: Context, msg: String) {
        mostrarResposta(c, msg, false)
        tDica.text = listOf(rodape(c), EXEMPLOS).filter { it.isNotBlank() }.joinToString("\n")
        botoes.visibility = View.VISIBLE
    }

    /** Responde (grande, bipe e voz) e fecha a janela depois de dar tempo de ler. */
    private fun feito(c: Context, resposta: String, fecharEm: Long = 2500L) {
        mostrarResposta(c, resposta, true)
        tDica.text = rodape(c)
        h.postDelayed({ fechar(c) }, maxOf(fecharEm, 4000L))
    }

    private fun tela(c: Context, cls: Class<*>, extra: (Intent.() -> Unit)? = null) =
        try { c.startActivity(Intent(c, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).also { extra?.invoke(it) }) } catch (_: Exception) {}

    private fun executar(c: Context, cmd: Cmd) {
        when (cmd) {
            is Cmd.Cancelar -> fechar(c)
            is Cmd.NaoEntendi -> naoEntendi(c, "Não entendi.")
            is Cmd.Portao -> {
                if (Prefs.portaoWidget(c) == 0) { naoEntendi(c, "Primeiro ligue o painel de portões na tela inicial, no botão Portões."); return }
                // Acordando agora, ou acordou há menos de 9 s (na pergunta chegando perto): o aperto sai em alguns segundos.
                val acordar = Portoes.precisaAcordar() || System.currentTimeMillis() - Portoes.acordadoEm < 9000L
                tela(c, InicioActivity::class.java) { putExtra(InicioActivity.EXTRA_PORTAO, cmd.qual ?: "") }
                val nome = "Portão" + when (cmd.qual) { "casa" -> " de casa"; "barracao" -> " do barracão"; else -> "" }
                if (acordar) feito(c, "Conectando o PPA ON. $nome em alguns segundos", 4000)
                else feito(c, "$nome acionado")
            }
            is Cmd.Aqui -> {
                val l = ultimaPosicao(c)
                if (l == null) { naoEntendi(c, "Não consegui a posição do GPS agora. Tente de novo daqui a pouco."); return }
                val novo = Prefs.lugar(c, cmd.nome) == null
                Prefs.setLugar(c, cmd.nome, l.first, l.second)
                Diario.anotar("lugar guardado: ${cmd.nome}")
                feito(c, (if (novo) "Pronto, guardei aqui como " else "Pronto, atualizei ") + falado(cmd.nome), 3500)
            }
            is Cmd.Ir -> {
                val guardado = Prefs.lugar(c, cmd.destino)
                when {
                    guardado != null -> { Navegar.abrir(c, guardado); feito(c, "Indo para " + falado(cmd.destino)) }
                    cmd.destino == "casa" -> naoEntendi(c, "Ainda não sei onde é sua casa. Quando estiver em casa, diga: aqui é minha casa.")
                    else -> { Navegar.abrir(c, Destino(cmd.destino)); feito(c, "Procurando ${cmd.destino}") }
                }
            }
            is Cmd.Tocar -> {
                tDica.text = "Procurando…"
                if (!Spotify.logado(c)) { naoEntendi(c, "Para tocar por nome, entre no Spotify nos ajustes da Central."); return }
                thread {
                    val r = try { Spotify.comando(c, JSONObject().put("acao", "voz").put("q", cmd.busca)) } catch (e: Exception) { JSONObject().put("erro", e.message) }
                    h.post {
                        val tocou = r.optString("tocou")
                        if (tocou.isNotBlank()) feito(c, "Tocando $tocou") else naoEntendi(c, r.optString("erro").ifBlank { "Não achei ${cmd.busca}." })
                    }
                }
            }
            is Cmd.Continuar -> { if (!Midia.tocando) Midia.acao("play"); feito(c, "Tocando", 1200) }
            is Cmd.Pausar -> { if (Midia.tocando) Midia.acao("play"); feito(c, "Pausado", 1200) }
            is Cmd.Proxima -> { Midia.acao("proxima"); fechar(c) }
            is Cmd.Anterior -> { Midia.acao("anterior"); fechar(c) }
            is Cmd.Volume -> {
                val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                repeat(Math.abs(cmd.passo)) {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (cmd.passo > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                }
                fechar(c)
            }
            is Cmd.Diesel -> {
                val n = Obd.valor("comb")
                if (n == null) feito(c, "Ainda não tenho a leitura do tanque", 3500)
                else {
                    val litros = Math.round(n * Viagem.TANQUE_L / 100)
                    feito(c, "Tanque com ${Math.round(n)} por cento, mais ou menos $litros litros", 4000)
                }
            }
            is Cmd.Pneus -> feito(c, pneus(c), 7000)
            is Cmd.Bateria -> {
                val v = Obd.valor("v")
                feito(c, if (v == null) "Ainda não tenho a leitura da bateria" else "Bateria com ${Estilo.f("%.1f", v)} volts", 3500)
            }
            is Cmd.Motor -> {
                val t = Obd.valor("motor")
                feito(c, if (t == null) "Ainda não tenho a temperatura do motor" else "Motor a ${Math.round(t)} graus", 3500)
            }
            is Cmd.Pagina -> {
                when (cmd.nome) {
                    "offroad" -> tela(c, OffroadActivity::class.java)
                    "viagem" -> tela(c, ViagemActivity::class.java)
                    "pneus" -> tela(c, PneusActivity::class.java)
                    "obd" -> tela(c, PainelObdActivity::class.java)
                    else -> tela(c, InicioActivity::class.java)
                }
                fechar(c)
            }
        }
    }

    /** Para falar o nome guardado (sem acento): "barracao" -> "barracão", "casa" -> "sua casa". */
    private fun falado(nome: String) = when (nome) { "casa" -> "sua casa"; else -> nome.replace("barracao", "barracão").replace("galpao", "galpão") }

    /** Pressões em psi, na ordem da rede (DE, TE, DD, TD). DD = 220 kPa parado = sensor sem sinal. */
    private fun pneus(c: Context): String {
        val e = Carroceria.estado
        val k = e.pneus ?: c.getSharedPreferences("pneus", Context.MODE_PRIVATE).getString("ultimo", null)
            ?.split(",")?.mapNotNull { it.toIntOrNull() }?.toIntArray()?.takeIf { it.size == 4 }
            ?: return "Ainda não tenho a leitura dos pneus. Os sensores só mandam com o carro andando."
        fun p(v: Int, dd: Boolean = false) = if (v <= 0 || v >= 700 || (dd && v == 220)) "sem sinal" else "${Comandos.psi(v)}"
        return "Pneus em libras: dianteiro esquerdo ${p(k[0])}, dianteiro direito ${p(k[2], true)}, " +
            "traseiro esquerdo ${p(k[1])}, traseiro direito ${p(k[3])}"
    }

    @Suppress("MissingPermission")
    private fun ultimaPosicao(c: Context): Pair<Double, Double>? = try {
        val lm = c.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .mapNotNull { try { lm.getLastKnownLocation(it) } catch (_: Exception) { null } }
            .filter { System.currentTimeMillis() - it.time < 10 * 60_000L }
            .maxByOrNull { it.time }?.let { it.latitude to it.longitude }
    } catch (_: Exception) { null }

    private const val DICA_PORTAO = "Diga \"sim\" ou pisque o farol alto 2 vezes para abrir. \"Não\" ou silêncio: não abre."
    /** O PPA ON manda o comando pela nuvem: sem internet no rádio o portão não recebe (chegada em casa 16/12 19:43). */
    private const val SEM_INTERNET_PORTAO = "Sem internet no rádio: o portão pode não responder. Se não mexer, use o controle."

    private const val DICA_FECHAR = "Diga \"sim\" ou pisque o farol alto 2 vezes para fechar. \"Não\", desligar o carro ou se afastar: não fecha."

    private fun textoPergunta(q: String, saida: Boolean = false, fechar: Boolean = false) =
        (if (fechar) "Fechar o portão " else "Abrir o portão ") + when (q) { "casa" -> "de casa"; "barracao" -> "do barracão"; else -> q } +
            (if (saida && !fechar) " para sair?" else "?")

    /**
     * PortaoGps chegou perto de casa/barracão: abre a janela perguntando, fala a pergunta e ouve.
     * Só aciona o portão com "sim" (ou o botão Abrir). Silêncio ou "não" = fecha sem fazer nada.
     */
    /** [saida] = ligou o carro perto do lugar e começou a andar (PortaoGps): "Abrir o portão para sair?". */
    fun perguntarPortao(c: Context, qual: String, saida: Boolean = false) = h.post {
        val app = c.applicationContext
        if (janela != null) return@post   // assistente já aberto: não atrapalha
        // Acabou de abrir este portão e ainda vai perguntar se fecha: abrir de novo apertaria a mesma cena (fecharia).
        if (fecharQual == qual) { Diario.anotar("portão pelo GPS: ${nomePortao(qual)} já foi aberto, não pergunta de novo"); return@post }
        if (!Ditado.temMicrofone(app) || !SpeechRecognizer.isRecognitionAvailable(app)) {
            Pilulas.mostrar(app, Pilulas.Aviso(textoPergunta(qual, saida), "", Pilulas.Nivel.OK, icone = "casa", fixo = true, grupo = GRUPO_PERGUNTA,
                acoes = listOf(Pilulas.Acao("Abrir", true) { executarPortao(app, qual); esperarFechar(app, qual) })))
            return@post
        }
        Ditado.fechar(app)
        montar(app)
        if (janela == null) return@post
        pergunta = qual
        perguntaSaida = saida
        perguntaFechar = false
        botSim.text = "Abrir"
        reouvir = 0
        Diario.anotar("portão pelo GPS: perguntando abrir ${nomePortao(qual)}" + (if (saida) " (saída)" else "") + " · " + estadoCarroceria())
        // Rede ainda sendo conferida (acabou de ligar/trocar): não avisa à toa (21/12 08:57).
        val semInternet = !InternetBt.temInternet(app) && !InternetBt.aindaConferindo()
        if (semInternet) Diario.anotar("portão pelo GPS: perguntando SEM internet (avisado)")
        tFalado.text = textoPergunta(qual, saida); tFalado.setTextColor(Estilo.TEXTO); tFalado.textSize = 26f; tFalado.typeface = Typeface.DEFAULT_BOLD
        dicaPergunta = if (semInternet) "⚠ $SEM_INTERNET_PORTAO\n$DICA_PORTAO" else DICA_PORTAO
        tDica.text = dicaPergunta
        if (semInternet) tDica.setTextColor(Estilo.AMBAR)
        mic.visibility = View.GONE; botoes.visibility = View.GONE; botoesPergunta.visibility = View.VISIBLE
        bipe(true)
        val fala = textoPergunta(qual, saida) + if (semInternet) " Atenção: estou sem internet, pode não funcionar." else ""
        Voz.falar(app, fala) { if (pergunta == qual && janela != null && rec == null) ouvir(app) }
        // Sem prazo (pedido do usuário 16/12/2026): a pergunta fica até responder ou até se afastar 200 m (cancelarPergunta).
    }

    /** PortaoGps: o carro se afastou mais de 200 m do lugar sem responder: tira a pergunta. */
    fun cancelarPergunta(c: Context, qual: String) = h.post {
        Pilulas.tirarGrupo(c, GRUPO_PERGUNTA)
        if (pergunta != qual || janela == null || perguntaFechar) return@post
        Diario.anotar("portão pelo GPS: sem resposta, saiu de perto de $qual")
        fechar(c.applicationContext)
    }

    private fun responderPergunta(c: Context, frase: String?) {
        val q = pergunta ?: return
        val nao = frase != null && Regex("\\b(nao|cancela|deixa)\\b").containsMatchIn(Comandos.simples(frase))
        if (!Comandos.ehSim(frase) && !nao) {
            // Silêncio ou fala que não deu para entender: continua perguntando (farol 2x ou botões) até se afastar.
            rec?.destroy(); rec = null
            Diario.anotar("portão pelo GPS: não entendi \"${frase ?: ""}\", continuo esperando" + if (reouvir < 2) " (ouvindo de novo)" else "")
            tFalado.text = textoPergunta(q, perguntaSaida, perguntaFechar)
            tDica.text = "$dicaPergunta\nNão ouvi. Pisque o farol alto 2 vezes ou toque em ${if (perguntaFechar) "Fechar" else "Abrir"}."
            // 21/12/2026: antes parava de ouvir depois da 1ª vez. Agora ouve de novo até 2 vezes (bipe curto antes).
            if (reouvir < 2) {
                reouvir++
                h.postDelayed({ if (pergunta == q && janela != null && rec == null) { bipe(true); h.postDelayed({ if (pergunta == q && janela != null && rec == null) ouvir(c) }, 400L) } }, 700L)
            }
            return
        }
        val eraFechar = perguntaFechar
        Voz.calar()   // respondeu: não fala mais a pergunta que ainda estava na fila (22/12 10:28)
        pergunta = null; perguntaFechar = false
        rec?.destroy(); rec = null
        botoesPergunta.visibility = View.GONE
        Diario.anotar("portão pelo GPS: resposta \"${frase ?: ""}\"" + if (eraFechar) " (fechar)" else "")
        disse = if (frase == "sim" || frase == "nao") "" else frase ?: ""
        when {
            eraFechar && Comandos.ehSim(frase) -> { fecharPortao(c); feito(c, "Fechando o ${nomePortao(q)}") }
            eraFechar -> { cancelarFechar(c, "respondeu não"); feito(c, "Tudo bem, não fechei", 1500) }
            Comandos.ehSim(frase) -> { executarPortao(c, q); esperarFechar(c, q) }
            else -> feito(c, "Tudo bem, não abri", 1500)
        }
    }

    // ---------- depois de abrir: "Fechar o portão?" (pedido do usuário 16/12/2026) ----------
    // Chegando em casa ele abre piscando o farol 2x; para fechar usava o controle. Agora, depois de abrir pela pergunta
    // do GPS, fica uma pílula "Fechar o portão?" esperando: piscar o farol 2x (ou tocar em Fechar) aperta a cena de novo.
    // Vale até responder ou se afastar 200 m do lugar (pedido do usuário 16/12/2026). Handler próprio: o fechar() da janela limpa o handler do assistente.
    private val hFechar = android.os.Handler(android.os.Looper.getMainLooper())
    @Volatile private var fecharQual: String? = null
    @Volatile private var abertoEm = 0L
    /** Piscada logo depois de abrir é a mesma do "sim" (ou repetida): não fecha nos primeiros segundos. */
    private const val FECHAR_ESPERA_MS = 8_000L
    private const val GRUPO_FECHAR = "fechar_portao"
    private const val GRUPO_PERGUNTA = "pergunta_portao"

    private fun nomePortao(q: String) = "portão " + when (q) { "casa" -> "de casa"; "barracao" -> "do barracão"; else -> q }

    fun fecharEsperando(): Boolean {
        val q = fecharQual ?: return false
        val t = System.currentTimeMillis() - abertoEm
        return q.isNotEmpty() && t >= FECHAR_ESPERA_MS
    }

    private fun esperarFechar(c: Context, qual: String) {
        val app = c.applicationContext
        hFechar.removeCallbacksAndMessages(null)
        fecharQual = qual; abertoEm = System.currentTimeMillis()
        Diario.anotar("portão: aberto, esperando para fechar o ${nomePortao(qual)} (farol 2x)")
        hFechar.postDelayed({ perguntarFechar(app, qual) }, FECHAR_ESPERA_MS)
    }

    /** Pergunta de fechar na mesma janelinha da de abrir: Fechar / Não, voz e farol alto 2x. Fica até responder, desligar o carro ou se afastar. */
    private fun perguntarFechar(app: Context, qual: String) {
        if (fecharQual != qual) return
        // Janela ainda ocupada (resposta do "abrir" ou o assistente em uso): tenta de novo daqui a pouco.
        if (janela != null) { hFechar.postDelayed({ perguntarFechar(app, qual) }, 2000L); return }
        val semInternet = !InternetBt.temInternet(app) && !InternetBt.aindaConferindo()
        if (Ditado.temMicrofone(app) && SpeechRecognizer.isRecognitionAvailable(app)) {
            Ditado.fechar(app)
            montar(app)
        }
        if (janela == null) { pilulaFechar(app, qual, semInternet); return }
        pergunta = qual; perguntaSaida = false; perguntaFechar = true; reouvir = 0
        botSim.text = "Fechar"
        Diario.anotar("portão: perguntando fechar o ${nomePortao(qual)} · " + estadoCarroceria())
        tFalado.text = textoPergunta(qual, fechar = true); tFalado.setTextColor(Estilo.TEXTO); tFalado.textSize = 26f; tFalado.typeface = Typeface.DEFAULT_BOLD
        dicaPergunta = if (semInternet) "⚠ Sem internet: pode não fechar.\n$DICA_FECHAR" else DICA_FECHAR
        tDica.text = dicaPergunta
        if (semInternet) tDica.setTextColor(Estilo.AMBAR)
        mic.visibility = View.GONE; botoes.visibility = View.GONE; botoesPergunta.visibility = View.VISIBLE
        bipe(true)
        Voz.falar(app, textoPergunta(qual, fechar = true)) { if (pergunta == qual && perguntaFechar && janela != null && rec == null) ouvir(app) }
    }

    /** Sem microfone/reconhecimento: a pergunta de fechar vai como pílula (como antes). */
    private fun pilulaFechar(app: Context, qual: String, semInternet: Boolean) {
        Pilulas.mostrar(app, Pilulas.Aviso("Fechar o ${nomePortao(qual)}?",
            if (semInternet) "Sem internet: pode não fechar. Pisque o farol alto 2 vezes" else "Pisque o farol alto 2 vezes",
            if (semInternet) Pilulas.Nivel.ATENCAO else Pilulas.Nivel.OK, icone = "casa",
            fixo = true, grupo = GRUPO_FECHAR,
            acoes = listOf(Pilulas.Acao("Não") { cancelarFechar(app, "tocou Não") }, Pilulas.Acao("Fechar", true) { fecharPortao(app) })))
        Voz.falar(app, "Quer fechar o portão? Pisque o farol duas vezes.")
    }

    /** O que a Central sabe da rede da carroceria na hora da pergunta (para entender piscadas do farol perdidas). */
    private fun estadoCarroceria(): String {
        val t = Carroceria.estado.atualizado
        val car = if (t == 0L) "carroceria: sem leitura ainda" else "carroceria: última leitura há ${(System.currentTimeMillis() - t) / 1000} s"
        return (if (Obd.conectado) "vLinker conectado" else "vLinker DESCONECTADO") + ", " + car
    }

    /** Desligou a chave: pergunta de fechar = "não" (pedido do usuário 21/12/2026). */
    fun aoDesligar(c: Context) = h.post {
        val app = c.applicationContext
        if (fecharQual != null) cancelarFechar(app, "desligou o carro")
        if (pergunta != null && janela != null) { Diario.anotar("portão: pergunta fechada (desligou o carro)"); fechar(app) }
    }

    /** Saiu de perto (PortaoGps) ou respondeu "não": para de perguntar. */
    fun cancelarFechar(c: Context, motivo: String, qual: String? = null) {
        val q = fecharQual ?: return
        if (qual != null && qual != q) return
        fecharQual = null
        hFechar.removeCallbacksAndMessages(null)
        Pilulas.tirarGrupo(c, GRUPO_FECHAR)
        Diario.anotar("portão: não vai fechar o ${nomePortao(q)} ($motivo)")
        // A janelinha "Fechar o portão?" ainda aberta (saiu de perto ou desligou): tira.
        h.post { if (perguntaFechar && janela != null) fechar(c.applicationContext) }
    }

    private fun fecharPortao(c: Context) {
        val app = c.applicationContext
        val q = fecharQual ?: return
        fecharQual = null
        hFechar.removeCallbacksAndMessages(null)
        Pilulas.tirarGrupo(app, GRUPO_FECHAR)
        Diario.anotar("portão: fechando o ${nomePortao(q)}")
        if (janela == null) Pilulas.info(app, "Fechando o ${nomePortao(q)}")
        avisarSemInternet(app)
        tela(app, InicioActivity::class.java) { putExtra(InicioActivity.EXTRA_PORTAO, q) }
    }

    /** Apertou o portão sem internet: avisa na tela que talvez não tenha ido (o PPA ON precisa da nuvem). */
    private fun avisarSemInternet(c: Context) {
        if (InternetBt.temInternet(c) || InternetBt.aindaConferindo()) return
        Diario.anotar("portão: apertado SEM internet no rádio (pode não ter ido)")
        Pilulas.mostrar(c, Pilulas.Aviso("Sem internet no rádio", "O portão pode não ter recebido. Se não mexer, use o controle.",
            Pilulas.Nivel.ATENCAO, icone = "alerta", grupo = "portao_sem_internet", segundos = 20))
    }

    private fun executarPortao(c: Context, qual: String) {
        avisarSemInternet(c)
        if (janela == null) { tela(c, InicioActivity::class.java) { putExtra(InicioActivity.EXTRA_PORTAO, qual) }; return }
        executar(c, Cmd.Portao(qual))
    }

    fun fechar(c: Context) {
        h.removeCallbacksAndMessages(null)
        // Tocou fora da janelinha "Fechar o portão?" = não fechar.
        if (perguntaFechar && fecharQual != null) { perguntaFechar = false; cancelarFechar(c, "fechou a pergunta") }
        perguntaFechar = false
        if (pergunta != null) Voz.calar()   // fechou a pergunta sem responder: corta a fala que ficou para trás
        pergunta = null
        porFarol = false
        rec?.destroy(); rec = null
        voltarMusica(c)
        janela?.let { try { (c.getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(it) } catch (_: Exception) {} }
        janela = null
    }

    private fun abaixarMusica(c: Context) {
        if (Build.VERSION.SDK_INT < 26 || foco != null) return
        val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        // 21/12/2026: PAUSA a música enquanto ouve (antes só abaixava): com o motor ligado, música + motor atrapalhavam.
        foco = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).build()).build()
        try { am.requestAudioFocus(foco!!) } catch (_: Exception) {}
    }
    private fun voltarMusica(c: Context) {
        val f = foco ?: return; foco = null
        if (Build.VERSION.SDK_INT >= 26) try { (c.getSystemService(Context.AUDIO_SERVICE) as AudioManager).abandonAudioFocusRequest(f) } catch (_: Exception) {}
    }
}
