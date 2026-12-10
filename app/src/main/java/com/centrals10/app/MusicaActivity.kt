package com.centrals10.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast

/** Rádio: tela de música (Spotify pela conta oficial). Sem login: mostra o botão de entrar. */
class MusicaActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val v = MusicaView(this, { m -> Spotify.comando(this, m) }, { cb -> Fala.pedir(this, cb) }, remoto = false)
        val p = Estilo.dp(this, 20f)
        val raiz = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(p, p, p, p)
            addView(v)
            addView(Estilo.botao(this@MusicaActivity, "Abrir o app do Spotify") {
                packageManager.getLaunchIntentForPackage("com.spotify.music")?.let { startActivity(it) }
                    ?: Toast.makeText(this@MusicaActivity, "Spotify não está instalado", Toast.LENGTH_SHORT).show()
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = p })
        }
        setContentView(Barras.afastar(ScrollView(this).apply { setBackgroundColor(Estilo.FUNDO); addView(raiz) }))
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (!Fala.resultado(requestCode, resultCode, data)) super.onActivityResult(requestCode, resultCode, data)
    }
}

/** Reconhecimento de voz pela tela do Google (rádio e celular). */
object Fala {
    const val PEDIDO = 4791
    private var cb: ((String) -> Unit)? = null

    fun pedir(a: Activity, f: (String) -> Unit) {
        cb = f
        try {
            a.startActivityForResult(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
                .putExtra(RecognizerIntent.EXTRA_PROMPT, "O que quer ouvir?"), PEDIDO)
        } catch (_: Exception) {
            cb = null; Toast.makeText(a, "Reconhecimento de voz não disponível", Toast.LENGTH_SHORT).show()
        }
    }

    fun resultado(codigo: Int, res: Int, data: Intent?): Boolean {
        if (codigo != PEDIDO) return false
        val t = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (res == Activity.RESULT_OK && !t.isNullOrBlank()) cb?.invoke(t)
        cb = null
        return true
    }
}
