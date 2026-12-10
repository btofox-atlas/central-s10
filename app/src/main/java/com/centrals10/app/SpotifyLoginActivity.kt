package com.centrals10.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Entrar no Spotify (uma vez). Duas formas: pelo navegador do aparelho (melhor: já pode estar logado e aceita
 * login pelo Google) ou dentro do app. As duas voltam para http://127.0.0.1:47823/spotify.
 */
class SpotifyLoginActivity : Activity() {
    private lateinit var raiz: LinearLayout
    private lateinit var status: TextView
    private var web: WebView? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        raiz = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(Estilo.FUNDO)
            val p = Estilo.dp(this@SpotifyLoginActivity, 20f); setPadding(p, p, p, p)
        }
        raiz.addView(Estilo.texto(this, "Entrar no Spotify", Estilo.T_TITULO, Estilo.TEXTO, true))
        raiz.addView(Estilo.texto(this,
            "Uma vez só. Depois o Central mostra as playlists e a fila, e o celular também controla a música.\n\n" +
            "Use a mesma conta do Spotify que toca no rádio.", Estilo.T_CORPO, Estilo.TEXTO2).apply { setPadding(0, E(8f), 0, E(16f)) })
        raiz.addView(Estilo.botaoPrincipal(this, "Entrar pelo navegador") { pelo(navegador = true) }, Estilo.lpCartao(this))
        raiz.addView(Estilo.botao(this, "Entrar aqui mesmo (sem navegador)") { pelo(navegador = false) }, Estilo.lpCartao(this))
        status = Estilo.texto(this, if (Spotify.logado(this)) "✓ Já está conectado. Pode entrar de novo se quiser trocar." else "",
            Estilo.T_CORPO, Estilo.VERDE)
        raiz.addView(status)
        setContentView(Barras.afastar(raiz))
    }

    private fun E(v: Float) = Estilo.dp(this, v)

    @SuppressLint("SetJavaScriptEnabled")
    private fun pelo(navegador: Boolean) {
        status.setTextColor(Estilo.TEXTO2); status.text = "Esperando o Spotify…"
        val url = Spotify.comecarLogin(this) { erro -> terminou(erro) }
        if (navegador) {
            try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))); return }
            catch (_: Exception) { status.text = "Não achei navegador: entrando aqui mesmo." }
        }
        web?.let { raiz.removeView(it) }
        web = WebView(this).apply {
            settings.javaScriptEnabled = true; settings.domStorageEnabled = true
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                    val u = r.url.toString()
                    if (!u.startsWith(Spotify.REDIRECT)) return false
                    Thread { Spotify.receber(u) }.start()
                    return true
                }
            }
            loadUrl(url)
        }
        raiz.addView(web, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
    }

    private fun terminou(erro: String?) {
        if (isFinishing) return
        if (erro == null) {
            status.setTextColor(Estilo.VERDE); status.text = "✓ Spotify conectado!"
            web?.let { raiz.removeView(it); it.destroy() }; web = null
            // volta para cá se o login foi pelo navegador
            startActivity(Intent(this, SpotifyLoginActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
            raiz.postDelayed({ finish() }, 1500)
        } else {
            status.setTextColor(Estilo.VERMELHO); status.text = "⚠ $erro"
        }
    }

    override fun onDestroy() { web?.destroy(); super.onDestroy() }
}
