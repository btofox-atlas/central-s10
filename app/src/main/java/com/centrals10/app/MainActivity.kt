package com.centrals10.app

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject

/** Tela principal: escolhe o modo (celular ou rádio) e mostra os controles de cada um. */
class MainActivity : Activity() {
    private lateinit var raiz: LinearLayout
    private var versaoNova: Atualizador.Versao? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        raiz = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(40))
        }
        setContentView(ScrollView(this).apply { setBackgroundColor(Color.rgb(18, 24, 30)); addView(raiz) })
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        tratarIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        tratarIntent(intent)
    }

    private fun tratarIntent(i: Intent?) {
        if (i?.getBooleanExtra(EXTRA_ABRIR_ULTIMO, false) == true) abrirUltimo()
    }

    override fun onResume() {
        super.onResume()
        montar()
        procurarAtualizacao(silencioso = true)
    }

    private fun montar() {
        raiz.removeAllViews()
        when (Prefs.modo(this)) {
            Prefs.MODO_RADIO -> { RadioService.iniciar(this); telaRadio() }
            Prefs.MODO_CELULAR -> telaCelular()
            else -> telaEscolha()
        }
    }

    // ---------- Primeira vez ----------
    private fun telaEscolha() {
        titulo("Central S10")
        texto("Em qual aparelho este app está instalado?")
        botao("📱  Este é o CELULAR") { Prefs.setModo(this, Prefs.MODO_CELULAR); montar() }
        botao("🚗  Este é o RÁDIO da S10") { Prefs.setModo(this, Prefs.MODO_RADIO); montar() }
    }

    // ---------- Rádio ----------
    private fun telaRadio() {
        titulo("Central S10 · Rádio")
        val ip = Rede.meuIp()
        texto(if (ip != null) "✅ Esperando destinos do celular\nIP deste rádio: $ip" else "⚠️ Sem Wi-Fi: conecte o rádio no Starlink")

        secao("Abrir a rota no")
        val nav = Prefs.appNav(this)
        linha(
            botaoPequeno((if (nav == Prefs.NAV_WAZE) "● " else "○ ") + "Waze") { Prefs.setAppNav(this, Prefs.NAV_WAZE); montar() },
            botaoPequeno((if (nav == Prefs.NAV_MAPS) "● " else "○ ") + "Google Maps") { Prefs.setAppNav(this, Prefs.NAV_MAPS); montar() },
        )
        if (Prefs.ultimoDestino(this) != null) botao("↩  Abrir o último destino de novo") { abrirUltimo() }

        secao("Permissões (uma vez só)")
        val sobrepor = Settings.canDrawOverlays(this)
        botao((if (sobrepor) "✓ " else "1. ") + "Deixar abrir o mapa sozinho") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        val instalar = Atualizador.podeInstalar(this)
        botao((if (instalar) "✓ " else "2. ") + "Deixar o app se atualizar") { startActivity(Atualizador.telaPermissao(this)) }

        rodape()
    }

    // ---------- Celular ----------
    private fun telaCelular() {
        titulo("Central S10 · Celular")
        texto("Em qualquer app (WhatsApp, Google Maps, Instagram…) toque em Compartilhar › \"Enviar p/ S10\". Ou digite aqui:")
        val campo = EditText(this).apply {
            hint = "Para onde? (endereço, link ou coordenadas)"
            setTextColor(Color.WHITE); setHintTextColor(Color.GRAY); textSize = 18f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        raiz.addView(campo, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val status = texto("")
        botao("🚗  Enviar para a S10") {
            val t = campo.text.toString()
            if (t.isBlank()) return@botao
            status.text = "Enviando…"
            emSegundoPlano({
                val d = Interpretador.interpretar(t)
                val r = Rede.enviar(this, d.paraJson())
                if (r.optBoolean("ok")) "Enviado ✓  ${d.descricao()}" else "Recusado: ${r.optString("erro")}"
            }) { status.text = it; if (it.startsWith("Enviado")) campo.setText("") }
        }

        secao("Rádio")
        val ipSalvo = Prefs.ipRadio(this)
        val info = texto(if (ipSalvo != null) "Último rádio encontrado: $ipSalvo" else "Rádio ainda não encontrado")
        botao("🔎  Testar conexão com o rádio") {
            info.text = "Procurando o rádio na rede…"
            emSegundoPlano({
                val r = Rede.enviar(this, JSONObject().put("tipo", "ping"))
                "✅ Rádio respondeu (${Prefs.ipRadio(this)}, versão ${r.optString("versao")})"
            }) { info.text = it }
        }
        val campoIp = EditText(this).apply {
            hint = "IP do rádio (só se não achar sozinho)"
            setText(ipSalvo ?: ""); setTextColor(Color.WHITE); setHintTextColor(Color.GRAY)
            inputType = InputType.TYPE_CLASS_PHONE
        }
        raiz.addView(campoIp)
        botaoPequeno("Salvar IP") { Prefs.setIpRadio(this, campoIp.text.toString().trim().ifBlank { null }); montar() }
            .also { raiz.addView(it) }

        secao("Permissões (uma vez só)")
        val instalar = Atualizador.podeInstalar(this)
        botao((if (instalar) "✓ " else "") + "Deixar o app se atualizar") { startActivity(Atualizador.telaPermissao(this)) }

        rodape()
    }

    // ---------- Comum ----------
    private fun rodape() {
        secao("App")
        val v = versaoNova
        if (v != null) {
            botao("⬇  Atualizar para ${v.nome}") { atualizar(v) }
        }
        val st = texto("Versão ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})" +
            if (!Atualizador.configurado) "\nAtualização automática ainda não configurada" else "")
        botao("Procurar atualização agora") { st.text = "Procurando…"; procurarAtualizacao(silencioso = false, status = st) }
        botaoPequeno("Trocar modo (celular/rádio)") { Prefs.setModo(this, null); montar() }.also { raiz.addView(it) }
    }

    private fun procurarAtualizacao(silencioso: Boolean, status: TextView? = null) {
        emSegundoPlano({
            val v = Atualizador.verificar()
            versaoNova = v
            if (v != null) "Versão nova: ${v.nome}" else "Você está na versão mais nova"
        }) { msg ->
            if (!silencioso) status?.text = msg
            if (versaoNova != null) montar()
        }
    }

    private fun atualizar(v: Atualizador.Versao) {
        if (!Atualizador.podeInstalar(this)) { startActivity(Atualizador.telaPermissao(this)); return }
        val st = texto("Baixando ${v.nome}…")
        emSegundoPlano({ Atualizador.baixarEInstalar(this, v); "Toque em Instalar na janela do Android" }) { st.text = it }
    }

    private fun abrirUltimo() {
        val s = Prefs.ultimoDestino(this) ?: return
        try { Navegar.abrir(this, Destino.deJson(JSONObject(s))) } catch (_: Exception) {}
    }

    private fun emSegundoPlano(trabalho: () -> String, fim: (String) -> Unit) {
        Thread {
            val r = try { trabalho() } catch (e: Exception) { "⚠️ " + (e.message ?: e.toString()) }
            runOnUiThread { if (!isFinishing) fim(r) }
        }.start()
    }

    // ---------- Pecinhas da tela ----------
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun titulo(t: String) = TextView(this).apply {
        text = t; textSize = 26f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
        setPadding(0, 0, 0, dp(12))
    }.also { raiz.addView(it) }

    private fun secao(t: String) = TextView(this).apply {
        text = t.uppercase(); textSize = 13f; setTextColor(Color.rgb(61, 220, 132)); typeface = Typeface.DEFAULT_BOLD
        setPadding(0, dp(22), 0, dp(6))
    }.also { raiz.addView(it) }

    private fun texto(t: String) = TextView(this).apply {
        text = t; textSize = 17f; setTextColor(Color.rgb(220, 225, 230)); setPadding(0, dp(4), 0, dp(8))
    }.also { raiz.addView(it) }

    private fun botao(t: String, acao: () -> Unit) = Button(this).apply {
        text = t; textSize = 18f; isAllCaps = false; gravity = Gravity.START or Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(14))
        setOnClickListener { acao() }
    }.also {
        raiz.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(6) })
    }

    private fun botaoPequeno(t: String, acao: () -> Unit) = Button(this).apply {
        text = t; textSize = 16f; isAllCaps = false
        setOnClickListener { acao() }
    }

    private fun linha(vararg vs: View) {
        val l = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        vs.forEach { l.addView(it, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)) }
        raiz.addView(l)
    }

    companion object {
        const val EXTRA_ABRIR_ULTIMO = "abrir_ultimo"
    }
}
