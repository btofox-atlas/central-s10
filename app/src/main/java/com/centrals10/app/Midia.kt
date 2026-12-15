package com.centrals10.app

import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import org.json.JSONObject

/**
 * Rádio: quem está tocando música (Spotify, rádio…) e os comandos (anterior, tocar/pausar, próxima).
 * Usado pela tela inicial e pelo celular (que manda {tipo:"midia", acao:"..."}).
 * Precisa do "Acesso às notificações" do Central S10 no rádio.
 */
object Midia {
    private val h = Handler(Looper.getMainLooper())
    @Volatile var controle: MediaController? = null; private set
    private var app: Context? = null
    private var ligado = false
    private val ouvintes = ArrayList<() -> Unit>()

    fun ouvir(f: () -> Unit) { ouvintes += f }
    fun pararDeOuvir(f: () -> Unit) { ouvintes -= f }
    private fun avisar() { h.post { ouvintes.toList().forEach { it() } } }

    private val ouvinteSessoes = MediaSessionManager.OnActiveSessionsChangedListener { escolher(it) }
    private val cb = object : MediaController.Callback() {
        override fun onMetadataChanged(m: MediaMetadata?) { avisar() }
        override fun onPlaybackStateChanged(s: PlaybackState?) { avisar(); guardar() }
        override fun onSessionDestroyed() { controle = null; avisar() }
    }

    /** Liga (no thread principal). Pode chamar de novo depois de dar a permissão. */
    fun iniciar(c: Context) {
        app = c.applicationContext
        if (ligado || !AvisosService.permitido(c)) return
        try {
            val msm = c.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val eu = ComponentName(c, AvisosService::class.java)
            msm.addOnActiveSessionsChangedListener(ouvinteSessoes, eu, h)
            escolher(msm.getActiveSessions(eu))
            ligado = true
        } catch (_: Exception) { }
    }

    private fun escolher(lista: List<MediaController>?) {
        controle?.unregisterCallback(cb)
        // Prefere quem está tocando; senão o app de música guardado (o último que tocou); senão um que não seja
        // o "Bluetooth do celular" da central. Na TR4 a sessão com.android.bluetooth fica sempre ativa e em primeiro:
        // com o Spotify pausado os botões da tela iam para ela e não faziam nada (diário 15/12 17:42).
        val guardado = app?.let { musicaParaRetomar(it).first }   // TR4: sempre o Spotify
        controle = lista?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: lista?.firstOrNull { it.packageName == guardado }
            ?: lista?.firstOrNull { !it.packageName.contains("bluetooth", true) }
            ?: lista?.firstOrNull()
        controle?.registerCallback(cb, h)
        avisar(); guardar()
    }

    // ---------- Continuar a música ao ligar o carro ----------
    // Tocando: guarda na hora. Parou: só guarda "parado" se continuar parado 20 s com a tela ligada
    // (quando o carro desliga a tela apaga junto, então a pausa do desligamento não conta).
    private val guardarParado: Runnable = Runnable {
        val c = app ?: return@Runnable
        val pm = c.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        val ctl = controle ?: return@Runnable            // sem app de música aberto: não sei de nada
        // Logo depois de ligar o carro a música pode parar sozinha (o app ainda subindo): isso não é "você parou".
        // Espera o fim da janela e confere de novo.
        val falta = retomandoAte - SystemClock.elapsedRealtime()
        if (falta > 0) { h.postDelayed(guardarParado, falta + 20_000L); return@Runnable }
        if (!tocando && pm.isInteractive) { Prefs.setMusicaAoDesligar(c, ctl.packageName, false); Diario.anotar("música: parada (guardado)") }
    }
    private var retomandoAte = 0L

    private fun guardar() {
        val c = app ?: return
        h.removeCallbacks(guardarParado)
        if (tocando) {
            if (Prefs.musicaAoDesligar(c) != (controle?.packageName to true)) Diario.anotar("música: tocando ${controle?.packageName} (guardado)")
            Prefs.setMusicaAoDesligar(c, controle?.packageName, true)
        } else h.postDelayed(guardarParado, 20_000L)
    }

    /** Rádio ligou (ou acordou): se a música tocava quando desligou, manda continuar. */
    fun retomar(c: Context) {
        app = c.applicationContext
        h.removeCallbacks(guardarParado)
        val agora = SystemClock.elapsedRealtime()
        retomandoAte = agora + 120_000L   // 2 min sem guardar "parado"
        // Ao ligar a chave chegam juntos: serviço criado, SCREEN_ON e o aviso de ligar do rádio. Cada um agendava
        // mais 5 tentativas e elas rodavam em dobro/triplo (diário 14/12 17:38: três "retomar 0" no mesmo segundo).
        // Uma série por vez: enquanto a anterior não acabou, o pedido novo é ignorado.
        if (agora < serieAte) { Diario.anotar("retomar: já em andamento, pedido repetido ignorado"); return }
        serieAte = agora + 45_000L
        val serie = ++serieAtual
        for ((n, espera) in listOf(6_000L, 14_000L, 22_000L, 30_000L, 40_000L).withIndex())
            h.postDelayed({ if (serie == serieAtual) tentarRetomar(c.applicationContext, n) }, espera)
    }
    private var serieAte = 0L
    private var serieAtual = 0

    /** A Central na frente de novo (o RadioService preenche). */
    var voltarParaCentral: (() -> Unit)? = null
    private var abriuApp = false

    private fun tentarRetomar(c: Context, n: Int) {
        if (!Prefs.continuarMusica(c)) return
        val (pacote, tocava) = musicaParaRetomar(c)
        if (!ligado) iniciar(c)
        if (n == 0) abriuApp = false
        Diario.anotar("retomar $n: guardado=$pacote tocava=$tocava sessão=${controle?.packageName} tocando=$tocando")
        if (!tocava || pacote == null || tocando) {
            if (tocando && abriuApp) { abriuApp = false; voltarParaCentral?.invoke() }
            return
        }
        val ctl = controle
        if (ctl != null && ctl.packageName == pacote) {
            ctl.transportControls.play(); Diario.anotar("retomar: play pela sessão")
            if (abriuApp) h.postDelayed({ abriuApp = false; voltarParaCentral?.invoke() }, 1500L)
            return
        }
        when (n) {
            0 -> {
                // O rádio fecha os apps ao desligar: tenta acordar o app da música sem abrir a tela dele.
                Diario.anotar("retomar: tecla tocar + conectar no serviço de $pacote")
                val t = SystemClock.uptimeMillis()
                for (acao in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) try {
                    c.sendBroadcast(android.content.Intent(android.content.Intent.ACTION_MEDIA_BUTTON).setPackage(pacote)
                        .putExtra(android.content.Intent.EXTRA_KEY_EVENT, KeyEvent(t, t, acao, KeyEvent.KEYCODE_MEDIA_PLAY, 0)))
                } catch (_: Exception) {}
                acordarServico(c, pacote)
            }
            1 -> {
                // Não acordou: abre o app da música; quando a sessão aparecer, manda tocar e volta para a Central.
                val i = c.packageManager.getLaunchIntentForPackage(pacote) ?: return
                Diario.anotar("retomar: abrindo $pacote")
                abriuApp = true
                try { c.startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { Diario.anotar("retomar: não abriu (${e.message})") }
            }
            else -> if (abriuApp && n == 4) { abriuApp = false; voltarParaCentral?.invoke() }
        }
    }

    /**
     * O que voltar a tocar ao ligar. S10: o que tocava ao desligar. TR4 (pedido do usuário 15/12/2026): SEMPRE o Spotify,
     * mesmo que por último tenha tocado a música do celular pelo Bluetooth ou que estivesse pausado.
     */
    private fun musicaParaRetomar(c: Context): Pair<String?, Boolean> {
        if (!Prefs.ehS10(c) && c.packageManager.getLaunchIntentForPackage(SPOTIFY) != null) return SPOTIFY to true
        return Prefs.musicaAoDesligar(c)
    }
    private const val SPOTIFY = "com.spotify.music"

    private fun acordarServico(c: Context, pacote: String) {
        try {
            val srv = c.packageManager.queryIntentServices(android.content.Intent("android.media.browse.MediaBrowserService").setPackage(pacote), 0)
                .firstOrNull()?.serviceInfo ?: return
            var mb: android.media.browse.MediaBrowser? = null
            mb = android.media.browse.MediaBrowser(c, ComponentName(srv.packageName, srv.name), object : android.media.browse.MediaBrowser.ConnectionCallback() {
                override fun onConnected() { Diario.anotar("retomar: serviço conectou"); try { MediaController(c, mb!!.sessionToken).transportControls.play() } catch (_: Exception) {} }
                override fun onConnectionFailed() { Diario.anotar("retomar: serviço recusou") }
            }, null)
            mb.connect()
            h.postDelayed({ try { mb.disconnect() } catch (_: Exception) {} }, 15_000L)
        } catch (e: Exception) { Diario.anotar("retomar: serviço erro ${e.message}") }
    }

    val tocando get() = controle?.playbackState?.state == PlaybackState.STATE_PLAYING
    val titulo get() = controle?.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
    val artista get() = controle?.metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
    val duracao: Long get() = controle?.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
    /** Posição atual da música (o Android dá a última posição + quando foi; aqui soma o tempo passado). */
    val posicao: Long get() {
        val s = controle?.playbackState ?: return 0L
        var p = s.position
        if (s.state == PlaybackState.STATE_PLAYING && s.lastPositionUpdateTime > 0)
            p += ((SystemClock.elapsedRealtime() - s.lastPositionUpdateTime) * s.playbackSpeed).toLong()
        return p.coerceIn(0L, duracao.takeIf { it > 0 } ?: Long.MAX_VALUE)
    }

    fun estado(): JSONObject = JSONObject().apply {
        val c = controle
        put("tocando", tocando)
        titulo?.let { put("titulo", it) }
        artista?.let { put("artista", it) }
        c?.packageName?.let { put("app", it) }
    }

    /** acao: "anterior", "play" (alterna), "proxima". */
    fun acao(a: String) = h.post {
        if (!ligado) app?.let { iniciar(it) }
        val c = controle
        if (c == null) {
            // ninguém tocando: manda a tecla de mídia (o Android entrega ao último app de música)
            val tecla = when (a) { "anterior" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS; "proxima" -> KeyEvent.KEYCODE_MEDIA_NEXT; else -> KeyEvent.KEYCODE_MEDIA_PLAY }
            val am = app?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return@post
            val t = SystemClock.uptimeMillis()
            am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, tecla, 0))
            am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, tecla, 0))
            return@post
        }
        when (a) {
            "anterior" -> c.transportControls.skipToPrevious()
            "proxima" -> c.transportControls.skipToNext()
            else -> if (tocando) c.transportControls.pause() else c.transportControls.play()
        }
    }
}
