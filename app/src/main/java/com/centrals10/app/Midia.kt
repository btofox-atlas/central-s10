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
        override fun onPlaybackStateChanged(s: PlaybackState?) { avisar() }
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
        // Prefere quem está tocando; senão, o primeiro da lista.
        controle = lista?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: lista?.firstOrNull()
        controle?.registerCallback(cb, h)
        avisar()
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
