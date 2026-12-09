package com.centrals10.app

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.browse.MediaBrowser
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/**
 * Teste antes do projeto de mensagens/música (09/12/2026):
 * 1) o microfone chega no Android do rádio?  2) tem reconhecimento de voz?  3) o que o Spotify deixa ver (fila, playlists)?
 * Só roda quando o usuário toca nos botões. Resultado na tela e em files/obd/teste-midia.txt (o PC lê por /arquivo?n=teste-midia.txt).
 */
class TesteMidiaActivity : Activity() {
    private val h = Handler(Looper.getMainLooper())
    private lateinit var saida: TextView
    private var reconhecedor: SpeechRecognizer? = null
    private var navegador: MediaBrowser? = null

    private fun E(v: Float) = Estilo.dp(this, v)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val raiz = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(E(20f), E(20f), E(20f), E(20f)) }
        raiz.addView(Estilo.texto(this, "Teste: microfone, voz e Spotify", Estilo.T_TITULO, Estilo.TEXTO, true))
        raiz.addView(Estilo.texto(this, "Toque em cada botão. O resultado aparece embaixo e fica salvo para o PC ler.",
            Estilo.T_CORPO, Estilo.TEXTO2).apply { setPadding(0, E(6f), 0, E(14f)) })
        fun btn(t: String, a: () -> Unit) = raiz.addView(Estilo.botao(this, t, a),
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = E(10f) })
        btn("1. 🎙  Microfone: gravar 4 s (fale alguma coisa)") { comPermissao { microfone() } }
        btn("2. 🗣  Reconhecimento de voz: falar uma frase") { comPermissao { voz() } }
        btn("3. 🎵  Spotify: fila, comandos e playlists (deixe o Spotify tocando)") { spotify() }
        btn("4. 🧭  Sensores: inclinômetro e bússola (deixe o carro parado)") { sensores() }
        saida = Estilo.texto(this, "", Estilo.T_LEGENDA + 1f, Estilo.TEXTO).apply {
            setTextIsSelectable(true); setPadding(E(12f), E(12f), E(12f), E(12f)); background = Estilo.fundoCartao(this@TesteMidiaActivity)
        }
        raiz.addView(saida)
        setContentView(Barras.afastar(ScrollView(this).apply { setBackgroundColor(Estilo.FUNDO); addView(raiz) }))
        anotar("aparelho: Android ${android.os.Build.VERSION.SDK_INT} ${android.os.Build.MODEL}")
    }

    private fun anotar(s: String) = h.post {
        saida.append(s + "\n")
        try {
            val f = File(File(getExternalFilesDir(null), "obd").apply { mkdirs() }, "teste-midia.txt")
            f.appendText(SimpleDateFormat("dd/MM HH:mm:ss", Locale.US).format(Date()) + "  " + s + "\n")
        } catch (_: Exception) { }
    }

    // ---------- permissão do microfone ----------
    private var depois: (() -> Unit)? = null
    private fun comPermissao(f: () -> Unit) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) f()
        else { depois = f; requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 31) }
    }
    override fun onRequestPermissionsResult(r: Int, p: Array<out String>, g: IntArray) {
        if (r != 31) return
        if (g.firstOrNull() == PackageManager.PERMISSION_GRANTED) depois?.invoke() else anotar("❌ Microfone: permissão negada")
        depois = null
    }

    // ---------- 1. microfone ----------
    private fun microfone() {
        anotar("--- Microfone: gravando 4 s, fale agora…")
        Thread {
            for ((nome, fonte) in listOf("MIC" to MediaRecorder.AudioSource.MIC, "VOICE_RECOGNITION" to MediaRecorder.AudioSource.VOICE_RECOGNITION)) {
                try {
                    val taxa = 16000
                    val tam = max(AudioRecord.getMinBufferSize(taxa, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), 4096)
                    val ar = AudioRecord(fonte, taxa, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, tam)
                    if (ar.state != AudioRecord.STATE_INITIALIZED) { anotar("❌ $nome: não abriu"); ar.release(); continue }
                    val buf = ShortArray(tam / 2); var pico = 0; var soma = 0.0; var n = 0L
                    ar.startRecording()
                    val fim = System.currentTimeMillis() + (if (nome == "MIC") 4000 else 2000)
                    while (System.currentTimeMillis() < fim) {
                        val lidos = ar.read(buf, 0, buf.size)
                        for (i in 0 until max(lidos, 0)) { val v = abs(buf[i].toInt()); pico = max(pico, v); soma += v; n++ }
                    }
                    ar.stop(); ar.release()
                    val media = if (n > 0) soma / n else 0.0
                    val veredito = when { n == 0L -> "❌ não leu nada"; pico < 200 -> "❌ silêncio (microfone não chega no Android?)"
                                          pico < 2000 -> "⚠️ baixo"; else -> "✅ ouviu som" }
                    anotar("$nome: pico $pico, média ${"%.0f".format(media)}  $veredito")
                } catch (e: Exception) { anotar("❌ $nome: $e") }
            }
        }.start()
    }

    // ---------- 2. reconhecimento de voz ----------
    private fun voz() {
        anotar("--- Reconhecimento de voz")
        val disp = SpeechRecognizer.isRecognitionAvailable(this)
        anotar("disponível: " + if (disp) "✅ sim" else "❌ não")
        val servicos = packageManager.queryIntentServices(Intent("android.speech.RecognitionService"), 0).map { it.serviceInfo.packageName }
        anotar("serviços: " + servicos.ifEmpty { listOf("nenhum") }.joinToString())
        val telas = packageManager.queryIntentActivities(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH), 0).map { it.activityInfo.packageName }
        anotar("tela de ditado: " + telas.ifEmpty { listOf("nenhuma") }.joinToString())
        if (!disp) return
        reconhecedor?.destroy()
        val r = SpeechRecognizer.createSpeechRecognizer(this); reconhecedor = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) { anotar("🎙 pode falar…") }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() { anotar("…processando") }
            override fun onError(e: Int) { anotar("❌ erro $e " + when (e) {
                SpeechRecognizer.ERROR_NO_MATCH -> "(não entendeu nada: microfone mudo?)"
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "(não ouviu fala)"
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "(sem internet)"
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "(sem permissão)"
                SpeechRecognizer.ERROR_AUDIO -> "(erro de áudio)"
                else -> "" }) }
            override fun onResults(b: Bundle?) { anotar("✅ entendeu: \"" + (b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: "") + "\"") }
            override fun onPartialResults(b: Bundle?) {}
            override fun onEvent(t: Int, b: Bundle?) {}
        })
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false))
    }

    // ---------- 3. Spotify ----------
    private fun spotify() {
        anotar("--- Spotify / música")
        Midia.iniciar(this)
        val c = Midia.controle
        if (c == null) anotar("❌ nenhum app de música ativo (abra o Spotify e toque algo; precisa do acesso às notificações)")
        else {
            anotar("app: ${c.packageName}  tocando: ${Midia.titulo} - ${Midia.artista}")
            val a = c.playbackState?.actions ?: 0L
            val nomes = listOf(PlaybackState.ACTION_PLAY_FROM_SEARCH to "tocar por busca", PlaybackState.ACTION_PLAY_FROM_MEDIA_ID to "tocar por id",
                PlaybackState.ACTION_PLAY_FROM_URI to "tocar por link", PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM to "pular para item da fila",
                PlaybackState.ACTION_SEEK_TO to "barra de tempo", PlaybackState.ACTION_SET_RATING to "curtir")
            anotar("comandos: " + nomes.joinToString { (bit, n) -> (if (a and bit != 0L) "✅" else "❌") + n })
            val fila = c.queue
            anotar("fila: " + if (fila.isNullOrEmpty()) "❌ vazia/não liberada" else "✅ ${fila.size} músicas (\"${c.queueTitle ?: ""}\"): " +
                fila.take(5).joinToString(" | ") { it.description.title.toString() })
        }
        // Lista de playlists: o Spotify só deixa alguns apps navegarem (Android Auto etc.). Vamos ver se aceita o nosso.
        val pkg = "com.spotify.music"
        val serv = packageManager.queryIntentServices(Intent("android.media.browse.MediaBrowserService"), 0)
            .firstOrNull { it.serviceInfo.packageName == pkg }?.serviceInfo
        if (serv == null) { anotar("navegar: ❌ Spotify sem serviço de navegação (ou não instalado)"); return }
        navegador?.disconnect()
        var mb: MediaBrowser? = null
        mb = MediaBrowser(this, ComponentName(pkg, serv.name), object : MediaBrowser.ConnectionCallback() {
            override fun onConnected() {
                val raizId = mb!!.root
                anotar("navegar: ✅ conectou, raiz \"$raizId\"")
                mb!!.subscribe(raizId, object : MediaBrowser.SubscriptionCallback() {
                    override fun onChildrenLoaded(id: String, itens: MutableList<MediaBrowser.MediaItem>) {
                        anotar("itens: " + if (itens.isEmpty()) "❌ nenhum" else "✅ " + itens.take(10).joinToString(" | ") { it.description.title.toString() })
                    }
                    override fun onError(id: String) { anotar("itens: ❌ erro ao listar") }
                })
            }
            override fun onConnectionFailed() { anotar("navegar: ❌ o Spotify recusou a conexão (playlists só pela conta oficial)") }
            override fun onConnectionSuspended() { anotar("navegar: conexão suspensa") }
        }, null)
        navegador = mb
        try { mb.connect() } catch (e: Exception) { anotar("navegar: ❌ $e") }
        h.postDelayed({ if (navegador === mb && mb.isConnected == false) anotar("navegar: (sem resposta em 8 s)") }, 8000)
    }

    // ---------- 4. sensores (inclinômetro / bússola) ----------
    private var ouvinteSensor: android.hardware.SensorEventListener? = null
    private fun sensores() {
        anotar("--- Sensores do rádio")
        val sm = getSystemService(SENSOR_SERVICE) as android.hardware.SensorManager
        val todos = sm.getSensorList(android.hardware.Sensor.TYPE_ALL)
        anotar("lista (${todos.size}): " + todos.joinToString { it.name + " [" + it.type + "]" }.ifEmpty { "nenhum" })
        val acel = sm.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER)
        val mag = sm.getDefaultSensor(android.hardware.Sensor.TYPE_MAGNETIC_FIELD)
        anotar("acelerômetro (inclinômetro): " + if (acel != null) "✅ ${acel.name}" else "❌ não tem")
        anotar("magnético (bússola parado): " + if (mag != null) "✅ ${mag.name}" else "❌ não tem")
        if (acel == null && mag == null) return
        ouvinteSensor?.let { sm.unregisterListener(it) }
        val g = FloatArray(3); val m = FloatArray(3); var temG = false; var temM = false; var n = 0
        val o = object : android.hardware.SensorEventListener {
            override fun onSensorChanged(e: android.hardware.SensorEvent) {
                if (e.sensor.type == android.hardware.Sensor.TYPE_ACCELEROMETER) { System.arraycopy(e.values, 0, g, 0, 3); temG = true }
                else { System.arraycopy(e.values, 0, m, 0, 3); temM = true }
            }
            override fun onAccuracyChanged(s: android.hardware.Sensor?, a: Int) {}
        }
        ouvinteSensor = o
        acel?.let { sm.registerListener(o, it, android.hardware.SensorManager.SENSOR_DELAY_UI) }
        mag?.let { sm.registerListener(o, it, android.hardware.SensorManager.SENSOR_DELAY_UI) }
        val laco = object : Runnable {
            override fun run() {
                n++
                val sb = StringBuilder()
                if (temG) {
                    val frente = Math.toDegrees(Math.atan2(g[1].toDouble(), g[2].toDouble()))
                    val lado = Math.toDegrees(Math.atan2(g[0].toDouble(), g[2].toDouble()))
                    sb.append("acel x=%.2f y=%.2f z=%.2f → frente %.0f°, lado %.0f°".format(g[0], g[1], g[2], frente, lado))
                } else if (acel != null) sb.append("acelerômetro: sem leitura")
                if (temM) {
                    val r = FloatArray(9); val ori = FloatArray(3)
                    val rumo = if (temG && android.hardware.SensorManager.getRotationMatrix(r, null, g, m)) {
                        android.hardware.SensorManager.getOrientation(r, ori); (Math.toDegrees(ori[0].toDouble()) + 360) % 360 } else null
                    sb.append("  |  mag x=%.0f y=%.0f z=%.0f µT".format(m[0], m[1], m[2])).append(rumo?.let { "  rumo %.0f°".format(it) } ?: "")
                }
                anotar(sb.toString())
                if (n < 5) h.postDelayed(this, 1000) else { sm.unregisterListener(o); ouvinteSensor = null; anotar("(fim: incline/gire o rádio? os números mudaram?)") }
            }
        }
        h.postDelayed(laco, 1000)
    }

    override fun onDestroy() {
        reconhecedor?.destroy(); navegador?.disconnect()
        ouvinteSensor?.let { (getSystemService(SENSOR_SERVICE) as android.hardware.SensorManager).unregisterListener(it) }
        super.onDestroy()
    }
}
