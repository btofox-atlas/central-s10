package com.centrals10.app

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject

/**
 * Tela de música (Spotify): tocando agora + abas A seguir / Playlists / Buscar.
 * A mesma tela no rádio (fala direto com o Spotify) e no celular (pede ao rádio pelo Wi-Fi).
 * [fazer] executa um comando {acao:...} e devolve a resposta (chamado fora do thread principal).
 * [pedirVoz] abre o reconhecimento de voz do aparelho e devolve o texto.
 */
class MusicaView(
    c: Context,
    private val fazer: (JSONObject) -> JSONObject,
    private val pedirVoz: ((String) -> Unit) -> Unit,
    private val remoto: Boolean,
) : LinearLayout(c) {
    private val h = Handler(Looper.getMainLooper())
    private fun E(v: Float) = Estilo.dp(context, v)

    private val tTitulo = Estilo.texto(c, "…", Estilo.T_TITULO, Estilo.TEXTO, true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
    private val tArtista = Estilo.texto(c, "", Estilo.T_SUB, Estilo.TEXTO2).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
    private val tAparelho = Estilo.texto(c, "", Estilo.T_LEGENDA, Estilo.TEXTO2)
    private val barra = SeekBar(c).apply {
        max = 1000
        progressTintList = android.content.res.ColorStateList.valueOf(Estilo.AZUL)
        progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Estilo.LINHA)
        thumbTintList = android.content.res.ColorStateList.valueOf(Estilo.TEXTO)
    }
    private val tPos = Estilo.texto(c, "0:00", Estilo.T_LEGENDA, Estilo.TEXTO2)
    private val tDur = Estilo.texto(c, "0:00", Estilo.T_LEGENDA, Estilo.TEXTO2)
    private val bPlay = icone("play", Estilo.TEXTO) { if (tocando) cmd("pause") else cmd("play") }
    private val bAleat = icone("alea") { cmd("aleatorio", JSONObject().put("ligar", !aleatorio)) }
    private val bRepet = icone("rep") {
        cmd("repetir", JSONObject().put("modo", when (repetir) { "off" -> "context"; "context" -> "track"; else -> "off" }))
    }
    private val bCurtir = icone("cor") { uriAtual?.let { cmd("curtir", JSONObject().put("uri", it).put("sim", !curtida)) } }
    private val status = Estilo.texto(c, "", Estilo.T_CORPO, Estilo.AMBAR).apply { visibility = GONE }
    private val tVolume = Estilo.texto(c, "Volume", Estilo.T_CORPO, Estilo.TEXTO2).apply { gravity = Gravity.CENTER }
    private fun volume(passo: Int) {
        emFundo(JSONObject().put("acao", "volume").put("passo", passo)) { r, e ->
            if (e != null) mostrarStatus(e, Estilo.AMBAR) else r?.let { mostrarVolume(it) }
        }
    }
    private fun mostrarVolume(r: JSONObject) {
        if (!r.has("vol")) return
        tVolume.text = "Volume ${if (remoto) "do rádio " else ""}${r.optInt("vol")} / ${r.optInt("volMax")}"
    }
    private val abas = LinearLayout(c).apply { orientation = HORIZONTAL }
    private val lista = LinearLayout(c).apply { orientation = VERTICAL }
    private val cartaoTocando = Estilo.cartao(c)
    private val cartaoEntrar = Estilo.cartao(c)

    private var tocando = false
    private var aleatorio = false
    private var repetir = "off"
    private var curtida = false
    private var uriAtual: String? = null
    private var pos = 0L
    private var dur = 0L
    private var posHora = 0L
    private var arrastando = false
    private var aba = "fila"
    private var ativo = false

    init {
        orientation = VERTICAL
        // Cabeçalho com a atribuição ao Spotify
        val cab = LinearLayout(c).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        cab.addView(Estilo.texto(c, "Música", Estilo.T_TITULO, Estilo.TEXTO, true), LayoutParams(0, WRAP_CONTENT, 1f))
        // Logo oficial completo (ícone + nome), exigido pelas regras de design do Spotify. Altura 24 dp.
        cab.addView(android.widget.ImageView(c).apply {
            setImageResource(R.drawable.spotify_logo); adjustViewBounds = true; contentDescription = "Spotify"
        }, LayoutParams(WRAP_CONTENT, E(24f)))
        addView(cab, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = E(12f) })

        // Entrar (aparece quando não está logado)
        cartaoEntrar.addView(Estilo.texto(c, "Conecte o Spotify", Estilo.T_SUB, Estilo.TEXTO, true))
        cartaoEntrar.addView(Estilo.texto(c,
            if (remoto) "O login abre na tela do rádio. Use a mesma conta que toca no rádio."
            else "Uma vez só. Com isso aparecem as playlists, a fila e a busca.", Estilo.T_CORPO, Estilo.TEXTO2).apply { setPadding(0, E(4f), 0, E(10f)) })
        cartaoEntrar.addView(Estilo.botaoPrincipal(c, if (remoto) "Abrir o login no rádio" else "Entrar no Spotify") {
            cmd("entrar"); if (remoto) mostrarStatus("Abri o login na tela do rádio.", Estilo.VERDE)
        })
        cartaoEntrar.visibility = GONE
        addView(cartaoEntrar, Estilo.lpCartao(c))

        // Tocando agora
        cartaoTocando.addView(tTitulo); cartaoTocando.addView(tArtista)
        cartaoTocando.addView(barra, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = E(10f) })
        val tempos = LinearLayout(c).apply { orientation = HORIZONTAL }
        tempos.addView(tPos, LayoutParams(0, WRAP_CONTENT, 1f)); tempos.addView(tDur)
        cartaoTocando.addView(tempos)
        val botoes = LinearLayout(c).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER }
        val lp = { LayoutParams(0, E(60f), 1f) }
        botoes.addView(bAleat, lp()); botoes.addView(icone("ant") { cmd("anterior") }, lp())
        botoes.addView(bPlay, lp()); botoes.addView(icone("prox") { cmd("proxima") }, lp())
        botoes.addView(bRepet, lp()); botoes.addView(bCurtir, lp())
        cartaoTocando.addView(botoes, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = E(4f) })
        val linhaVol = LinearLayout(c).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        linhaVol.addView(icone("volMenos") { volume(-1) }, LayoutParams(E(64f), E(56f)))
        linhaVol.addView(tVolume, LayoutParams(0, WRAP_CONTENT, 1f))
        linhaVol.addView(icone("volMais") { volume(+1) }, LayoutParams(E(64f), E(56f)))
        cartaoTocando.addView(linhaVol, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        cartaoTocando.addView(tAparelho)
        addView(cartaoTocando, Estilo.lpCartao(c))
        barra.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, u: Boolean) { if (u && dur > 0) tPos.text = tempo(dur * p / 1000) }
            override fun onStartTrackingTouch(s: SeekBar) { arrastando = true }
            override fun onStopTrackingTouch(s: SeekBar) {
                arrastando = false
                if (dur > 0) { pos = dur * s.progress / 1000; posHora = System.currentTimeMillis(); cmd("seek", JSONObject().put("ms", pos)) }
            }
        })

        addView(status, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = E(10f) })
        addView(abas, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = E(10f) })
        addView(lista, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        montarAbas()
    }

    // ---------- ciclo ----------
    override fun onAttachedToWindow() { super.onAttachedToWindow(); ativo = true; atualizar(); abrirAba(aba); h.post(relogio) }
    override fun onDetachedFromWindow() { ativo = false; h.removeCallbacksAndMessages(null); super.onDetachedFromWindow() }

    private var ultimoEstado = 0L
    private val relogio = object : Runnable {
        override fun run() {
            if (!ativo) return
            if (tocando && !arrastando && dur > 0) {
                val p = (pos + System.currentTimeMillis() - posHora).coerceAtMost(dur)
                barra.progress = (p * 1000 / dur).toInt(); tPos.text = tempo(p)
                if (p >= dur) atualizar()
            }
            if (System.currentTimeMillis() - ultimoEstado > 4000) atualizar()
            h.postDelayed(this, 1000)
        }
    }

    private fun emFundo(m: JSONObject, fim: (JSONObject?, String?) -> Unit) {
        Thread {
            val (r, e) = try { fazer(m) to null } catch (x: Exception) { null to Amigavel.erro(x.message ?: x.toString()) }
            h.post { if (ativo || e != null) fim(r, e) }
        }.start()
    }

    private fun cmd(acao: String, extra: JSONObject = JSONObject()) {
        extra.put("acao", acao)
        emFundo(extra) { _, e ->
            if (e != null) mostrarStatus(e, Estilo.AMBAR) else esconderStatus()
            h.postDelayed({ atualizar(); if (aba == "fila") abrirAba("fila") }, 600)
        }
    }

    private fun atualizar() {
        ultimoEstado = System.currentTimeMillis()
        emFundo(JSONObject().put("acao", "estado")) { r, e ->
            if (e != null) { mostrarStatus(e, Estilo.AMBAR); return@emFundo }
            mostrar(r ?: return@emFundo)
            mostrarVolume(r)
            val aviso = r.optString("aviso")
            if (aviso.isNotBlank()) mostrarStatus(aviso, Estilo.AMBAR)
        }
    }

    private fun mostrar(r: JSONObject) {
        val logado = r.optBoolean("logado", true)
        cartaoEntrar.visibility = if (logado) GONE else VISIBLE
        cartaoTocando.visibility = if (logado) VISIBLE else GONE
        abas.visibility = cartaoTocando.visibility; lista.visibility = cartaoTocando.visibility
        if (!logado) return
        val m = r.optJSONObject("musica")
        tocando = r.optBoolean("tocando"); aleatorio = r.optBoolean("aleatorio"); repetir = r.optString("repetir", "off")
        curtida = r.optBoolean("curtida")
        uriAtual = m?.optString("uri")
        tTitulo.text = m?.optString("t") ?: if (r.optBoolean("parado")) "Nada tocando" else "…"
        tArtista.text = m?.optString("a") ?: "Escolha uma playlist abaixo"
        dur = m?.optLong("dur") ?: 0; pos = r.optLong("pos"); posHora = System.currentTimeMillis()
        tDur.text = tempo(dur); if (!arrastando) { tPos.text = tempo(pos); barra.progress = if (dur > 0) (pos * 1000 / dur).toInt() else 0 }
        bPlay.nome = if (tocando) "pausa" else "play"
        bAleat.cor = if (aleatorio) Estilo.AZUL else Estilo.TEXTO
        bRepet.nome = if (repetir == "track") "rep1" else "rep"; bRepet.cor = if (repetir == "off") Estilo.TEXTO else Estilo.AZUL
        bCurtir.nome = if (curtida) "corCheio" else "cor"; bCurtir.cor = if (curtida) Estilo.AZUL else Estilo.TEXTO
        tAparelho.text = r.optString("aparelho").let { if (it.isBlank()) "" else "Tocando em: $it" }
    }

    // ---------- abas ----------
    private fun montarAbas() {
        abas.removeAllViews()
        for ((id, nome) in listOf("fila" to "A seguir", "playlists" to "Playlists", "buscar" to "Buscar")) {
            abas.addView(Estilo.texto(context, nome, Estilo.T_CORPO, if (aba == id) Estilo.AZUL_ESCURO else Estilo.TEXTO, true).apply {
                if (id == "buscar") Icones.antes(this, "mic", if (aba == id) Estilo.AZUL_ESCURO else Estilo.TEXTO)
                gravity = Gravity.CENTER; minHeight = E(48f)
                background = Estilo.fundoCartao(context, if (aba == id) Estilo.AZUL else Estilo.LINHA, 24f, Color.TRANSPARENT)
                setOnClickListener { abrirAba(id) }
            }, LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = E(6f) })
        }
    }

    private fun abrirAba(id: String) {
        aba = id; montarAbas(); lista.removeAllViews()
        when (id) {
            "fila" -> carregar(JSONObject().put("acao", "fila")) { r ->
                val l = r.optJSONArray("itens") ?: JSONArray()
                if (l.length() == 0) vazio("A fila está vazia.")
                for (i in 0 until l.length()) l.getJSONObject(i).let { mu -> item(mu.optString("t"), mu.optString("a")) {
                    cmd("tocarDaFila", JSONObject().put("uri", mu.optString("uri"))) } }
            }
            "playlists" -> carregar(JSONObject().put("acao", "playlists")) { r ->
                val l = r.optJSONArray("itens") ?: JSONArray()
                if (l.length() == 0) vazio("Nenhuma playlist.")
                for (i in 0 until l.length()) l.getJSONObject(i).let { p ->
                    item(p.optString("nome"), "${p.optInt("total")} músicas", "›") { abrirPlaylist(p) }
                }
            }
            "buscar" -> montarBusca()
        }
    }

    private fun abrirPlaylist(p: JSONObject) {
        lista.removeAllViews()
        lista.addView(Estilo.texto(context, "‹ Playlists", Estilo.T_CORPO, Estilo.AZUL, true).apply {
            minHeight = E(44f); gravity = Gravity.CENTER_VERTICAL; setOnClickListener { abrirAba("playlists") } })
        lista.addView(Estilo.texto(context, p.optString("nome"), Estilo.T_SUB, Estilo.TEXTO, true))
        val bs = LinearLayout(context).apply { orientation = HORIZONTAL }
        bs.addView(Estilo.botaoPrincipal(context, "Tocar") { cmd("tocar", JSONObject().put("contexto", p.optString("uri")).put("aleatorio", false)) },
            LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = E(8f) })
        bs.addView(Estilo.botao(context, "Aleatório") { cmd("tocar", JSONObject().put("contexto", p.optString("uri")).put("aleatorio", true)) },
            LayoutParams(0, WRAP_CONTENT, 1f))
        lista.addView(bs, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = E(8f); bottomMargin = E(8f) })
        val musicas = LinearLayout(context).apply { orientation = VERTICAL }
        lista.addView(musicas)
        carregar(JSONObject().put("acao", "playlist").put("id", p.optString("id")), musicas) { r ->
            val l = r.optJSONArray("itens") ?: JSONArray()
            for (i in 0 until l.length()) l.getJSONObject(i).let { mu -> item(mu.optString("t"), mu.optString("a"), destino = musicas) {
                cmd("tocar", JSONObject().put("contexto", p.optString("uri")).put("aPartir", mu.optString("uri"))) } }
            if (r.optInt("total") > l.length()) musicas.addView(Estilo.texto(context, "Mostrando ${l.length()} de ${r.optInt("total")}.", Estilo.T_LEGENDA, Estilo.TEXTO2))
        }
    }

    private fun montarBusca() {
        val linha = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val campo = EditText(context).apply {
            hint = "Música, artista ou playlist"; setTextColor(Estilo.TEXTO); setHintTextColor(Estilo.TEXTO2)
            textSize = Estilo.T_SUB; isSingleLine = true; imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = Estilo.fundoCartao(context, Estilo.CAMPO, 24f); setPadding(E(16f), E(12f), E(16f), E(12f))
        }
        val resultados = LinearLayout(context).apply { orientation = VERTICAL }
        fun buscar(q: String) { if (q.isNotBlank()) mostrarResultados(JSONObject().put("acao", "buscar").put("q", q), resultados) }
        campo.setOnEditorActionListener { v, a, e ->
            if (a == EditorInfo.IME_ACTION_SEARCH || e?.keyCode == KeyEvent.KEYCODE_ENTER) { buscar(v.text.toString()); true } else false
        }
        linha.addView(campo, LayoutParams(0, WRAP_CONTENT, 1f))
        linha.addView(icone("mic", fundoBotao = null) {
            pedirVoz { frase -> campo.setText(frase); mostrarResultados(JSONObject().put("acao", "voz").put("q", frase), resultados) }
        })
        lista.addView(linha)
        lista.addView(Estilo.texto(context, "Toque no microfone e fale: \"tocar Legião Urbana\" ou \"tocar a playlist Viagem\".",
            Estilo.T_LEGENDA, Estilo.TEXTO2).apply { setPadding(0, E(6f), 0, E(8f)) })
        lista.addView(resultados)
    }

    private fun mostrarResultados(m: JSONObject, destino: LinearLayout) {
        carregar(m, destino) { r ->
            r.optString("tocou").takeIf { it.isNotBlank() }?.let { mostrarStatus("Tocando: $it", Estilo.AZUL); h.postDelayed({ atualizar() }, 800) }
            fun secao(t: String) = destino.addView(Estilo.texto(context, t, Estilo.T_LEGENDA, Estilo.TEXTO2, true).apply { setPadding(0, E(10f), 0, E(4f)) })
            r.optJSONArray("artistas")?.takeIf { it.length() > 0 }?.let { a ->
                secao("ARTISTAS")
                for (i in 0 until minOf(3, a.length())) a.getJSONObject(i).let { x -> item(x.optString("nome"), "Artista", destino = destino) {
                    cmd("tocar", JSONObject().put("contexto", x.optString("uri"))) } }
            }
            r.optJSONArray("musicas")?.takeIf { it.length() > 0 }?.let { a ->
                secao("MÚSICAS")
                for (i in 0 until a.length()) a.getJSONObject(i).let { x -> item(x.optString("t"), x.optString("a"), destino = destino) {
                    val alb = x.optString("album")
                    cmd("tocar", if (alb.isNotBlank()) JSONObject().put("contexto", alb).put("aPartir", x.optString("uri"))
                                 else JSONObject().put("uris", JSONArray().put(x.optString("uri")))) } }
            }
            r.optJSONArray("playlists")?.takeIf { it.length() > 0 }?.let { a ->
                secao("PLAYLISTS")
                for (i in 0 until a.length()) a.getJSONObject(i).let { x -> item(x.optString("nome"), x.optString("dono"), "›", destino) { abrirPlaylist(x) } }
            }
        }
    }

    // ---------- peças ----------
    private fun carregar(m: JSONObject, destino: LinearLayout = lista, fim: (JSONObject) -> Unit) {
        destino.removeAllViews()
        val esperando = Estilo.texto(context, "Carregando…", Estilo.T_CORPO, Estilo.TEXTO2)
        destino.addView(esperando)
        emFundo(m) { r, e ->
            destino.removeView(esperando)
            if (e != null) {
                destino.addView(Estilo.texto(context, e, Estilo.T_CORPO, Estilo.AMBAR).apply { Icones.antes(this, "alerta", Estilo.AMBAR) })
                destino.addView(Estilo.botao(context, "Tentar de novo") { carregar(m, destino, fim) },
                    LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = E(10f) })
                return@emFundo
            }
            if (r?.optBoolean("logado", true) == false) { mostrar(r); return@emFundo }
            fim(r ?: JSONObject())
        }
    }

    private fun vazio(t: String) = lista.addView(Estilo.texto(context, t, Estilo.T_CORPO, Estilo.TEXTO2).apply { setPadding(0, E(8f), 0, 0) })

    private fun item(titulo: String, legenda: String, direita: String = "›", destino: LinearLayout = lista, acao: () -> Unit) {
        if (destino.childCount > 0 && destino.getChildAt(destino.childCount - 1).tag == "item") destino.addView(Estilo.divisor(context), Estilo.lpDivisor(context))
        destino.addView(Estilo.linha(context, titulo, legenda.ifBlank { null }, direita, Estilo.TEXTO2, acao).apply { tag = "item" })
    }

    /** Botão de ícone; com [fundoBotao] vira círculo cheio (play/pausa branco com ícone escuro). */
    private fun icone(nome: String, fundoBotao: Int? = null, acao: () -> Unit) =
        BotaoIcone(context, nome, if (fundoBotao != null) Estilo.FUNDO else Estilo.TEXTO, fundoBotao, if (fundoBotao != null) 0.24f else 0.2f).apply {
            minimumWidth = E(52f); minimumHeight = E(56f); setOnClickListener { acao() }
            layoutParams = LayoutParams(E(56f), E(56f))
        }

    private fun mostrarStatus(t: String, cor: Int) { status.text = t; status.setTextColor(cor); status.visibility = VISIBLE }
    private fun esconderStatus() { status.visibility = GONE }
    private fun tempo(ms: Long): String { val s = ms / 1000; return "${s / 60}:${"%02d".format(s % 60)}" }
}
