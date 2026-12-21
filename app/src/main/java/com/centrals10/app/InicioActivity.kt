package com.centrals10.app

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Tela inicial do rádio (launcher): relógio, velocidade, clima, a S10, cards do carro,
 * player de música e atalhos grandes. Feita para a tela em pé (768x1024), mas se ajusta.
 */
class InicioActivity : Activity() {
    private val h = Handler(Looper.getMainLooper())
    /** Aperto do portão (assistente/GPS/farol): handler PRÓPRIO, que o onPause NÃO limpa. Com o h, uma pausa no meio
     *  (ex.: a Central voltando para a frente depois de acordar o PPA ON, 18/12 08:43:28) cancelava o aperto e o fim,
     *  o painel ficava aberto (transparente) e no pedido seguinte aparecia de verdade (o painel branco). */
    private val hPortao = Handler(Looper.getMainLooper())
    /** Como o painel estava antes do 1º pedido automático em andamento (null = nenhum em andamento). */
    private var painelAntes: Int? = null
    private var u = 1f   // pixels por "ponto" de desenho (tela de 768 de largura = 1)

    private lateinit var tHora: TextView
    private lateinit var tData: TextView
    private lateinit var tClima: TextView
    private lateinit var tVel: TextView
    private lateinit var tFonteVel: TextView
    private lateinit var tRumo: TextView
    private lateinit var tObd: TextView
    private lateinit var tCarro: TextView
    private var fotoLuzes: FotoLuzesView? = null
    private var luzesPainel: LuzesPainelView? = null
    private lateinit var tBateria: TextView
    private lateinit var tMotor: TextView
    private lateinit var tRpm: TextView
    private lateinit var tMusica: TextView
    private lateinit var tArtista: TextView
    private lateinit var bPlay: BotaoIcone
    private lateinit var barraM: android.widget.SeekBar
    private lateinit var linhaTempoM: View
    private lateinit var linhaBotoesM: LinearLayout
    private lateinit var tPosM: TextView
    private lateinit var tDurM: TextView
    private lateinit var bAleatM: BotaoIcone
    private lateinit var bRepetM: BotaoIcone
    private lateinit var bCurtirM: BotaoIcone
    private var arrastandoM = false
    private var aleatorioM = false
    private var repetirM = "off"
    private var curtidaM = false
    private var uriM: String? = null
    private lateinit var gaveta: View
    private lateinit var gradeApps: GridLayout
    private lateinit var col: LinearLayout
    private lateinit var foto: View
    private lateinit var topo: LinearLayout
    private lateinit var esq: View
    private lateinit var linhaWaze: LinearLayout
    private lateinit var dockWaze: LinearLayout
    private lateinit var tMsgsWaze: TextView
    private lateinit var painelPortoes: FrameLayout
    private lateinit var areaWidget: FrameLayout
    private val hostWidget by lazy { android.appwidget.AppWidgetHost(applicationContext, 4782) }
    private var widgetPendente = 0
    private lateinit var dock: View
    private lateinit var avisoWaze: View
    private val iconesDock = ArrayList<View>()
    private lateinit var faixa: LinearLayout
    private lateinit var gradeDock: GridLayout
    private val blocosNormais = ArrayList<View>()   // somem no modo Waze
    private var modoWaze = false
    private var ultimaTrazida = 0L
    private var ultimaChecagemWaze = 0L
    private lateinit var painelMsgs: View
    private lateinit var listaMsgs: LinearLayout
    private lateinit var tMsgs: TextView
    private var mostrar3dAgora: (() -> Unit)? = null
    private var s10Gl: S10GlView? = null
    private var estaNaFrente = false
    private var fotoArea: FrameLayout? = null
    private lateinit var tituloRumo: TextView
    private var s10 = true          // S10 (portas, luzes, 3D) ou outro carro (só motor, foto)
    private var deitada = false     // tela deitada (1280x720): S10/carro à esquerda, cards e botões à direita

    private var ultimaPos: Location? = null

    // ---------- Cores (as do painel de instrumentos: Estilo) ----------
    private val fundo = Estilo.FUNDO
    private val neon = Estilo.AZUL
    private val cartao = Estilo.CARTAO
    private val textoClaro = Estilo.TEXTO
    private val textoApagado = Estilo.TEXTO2

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val m = resources.displayMetrics
        u = minOf(m.widthPixels / 768f, m.heightPixels / 1024f).coerceAtLeast(0.5f)
        deitada = m.widthPixels > m.heightPixels
        if (deitada) u = minOf(m.widthPixels / 1024f, m.heightPixels / 768f) * 0.85f
        s10 = Prefs.ehS10(this)
        abertas.add(this)
        montar()
        Barras.aoVoltar(this) { voltarInicio() }
        if (Prefs.modo(this) == Prefs.MODO_RADIO) RadioService.iniciar(this)
        pedirPermissoes()
        // Estava no Offroad quando desligou: volta nele.
        if (s10 && savedInstanceState == null) Paginas.abrirAte(this, Prefs.paginaInicio(this))
        pedidoPortao(intent)
    }

    // ================= Portão pelo assistente =================
    private fun pedidoPortao(i: Intent?) {
        val qual = i?.getStringExtra(EXTRA_PORTAO) ?: return
        i.removeExtra(EXTRA_PORTAO)
        if (!s10) return
        // O painel precisa estar montado para o widget criar os botões, mas fica transparente (não aparece na tela).
        val estava = painelAntes ?: painelPortoes.visibility.also { painelAntes = it }
        painelPortoes.alpha = 0f
        abrirPortoes()
        // PPA ON fechado ou parado há muito tempo: acorda ele antes (senão o portão pode estar "offline" para ele)
        val acordar = Portoes.precisaAcordar()
        if (acordar) { Portoes.acordar(this, "antes de apertar o portão"); Pilulas.info(this, "Conectando o PPA ON…") }
        // Acordado há pouco (ex.: na pergunta chegando perto): espera completar os 9 s de carregamento.
        val espera = if (acordar) 9000L else maxOf(900L, Portoes.acordadoEm + 9000L - System.currentTimeMillis())
        hPortao.removeCallbacksAndMessages(null)   // pedido novo substitui um que ainda esperava
        hPortao.postDelayed({ apertarPortao(qual, 0) { painelPortoes.visibility = estava; painelPortoes.alpha = 1f; painelAntes = null } }, espera)
    }

    /** Procura no widget do PPA ON o botão com o nome do portão (ou o primeiro com "portão") e aperta. */
    private fun apertarPortao(qual: String, tentativa: Int, fim: () -> Unit) {
        val textos = ArrayList<TextView>()
        fun juntar(v: View) {
            if (v is TextView && !v.text.isNullOrBlank()) textos += v
            if (v is ViewGroup) for (k in 0 until v.childCount) juntar(v.getChildAt(k))
        }
        juntar(areaWidget)
        val nomes = textos.map { Comandos.simples(it.text.toString()) }
        val idx = nomes.indexOfFirst { n -> n.contains("port") && (qual.isEmpty() || n.contains(qual.take(5))) }
            .takeIf { it >= 0 } ?: if (qual.isEmpty()) -1 else nomes.indexOfFirst { it.contains(qual.take(5)) }
        if (idx < 0) {
            // Logo depois de ligar o carro o PPA ON ainda está carregando ("nenhum cenário disponível"): espera até ~20 s.
            if (tentativa == 8) Voz.falar(this, "O PPA ON ainda está carregando, espere um pouco")
            if (tentativa == 8) Pilulas.info(this, "PPA ON carregando as cenas…")
            if (tentativa < 33) { hPortao.postDelayed({ apertarPortao(qual, tentativa + 1, fim) }, 600); return }
            Diario.anotar("portão pelo assistente: não achei \"$qual\" em $nomes")
            fim(); painelPortoes.visibility = View.VISIBLE
            Voz.falar(this, "Não achei o botão desse portão no painel. Toque nele na tela.")
            return
        }
        // Se as cenas acabaram de aparecer, o PPA ON ainda está se conectando: dá um tempo antes de apertar.
        val espera = if (tentativa > 0) 2500L else 0L
        Diario.anotar("portão pelo assistente: apertando \"${textos[idx].text}\"" + if (espera > 0) " (cenas acabaram de carregar, esperando ${espera / 1000.0} s)" else "")
        val alvo = textos[idx]
        hPortao.postDelayed({
            clicar(alvo)
            Diario.anotar("portão pelo assistente: apertou" + if (!InternetBt.firme(this)) " (rede ainda mudando)" else "")
            hPortao.postDelayed(fim, 400)
        }, espera)
    }

    /** Aperta a view (ou o primeiro pai clicável); dentro de lista/grade do widget usa o clique do item. */
    private fun clicar(v: View) {
        var atual: View? = v
        while (atual != null && atual !== areaWidget) {
            val pai = atual.parent as? View
            if (pai is android.widget.AdapterView<*>) {
                val pos = pai.getPositionForView(atual)
                pai.performItemClick(atual, pos, pai.getItemIdAtPosition(pos)); return
            }
            if (atual.isClickable) { atual.performClick(); return }
            atual = pai
        }
        v.performClick()
    }

    /** Localização (GPS/clima), Bluetooth (adaptador OBD, Android 12+) e notificações (Android 13+). */
    /**
     * Antes do pedido do Android, explica para que serve cada permissão. Se o Android já não mostra mais o pedido
     * (recusado 2 vezes), só avisa com o atalho para os ajustes. "Agora não" espera 1 dia para perguntar de novo.
     */
    private fun pedirPermissoes() {
        val faltam = permissoesQueFaltam()
        if (faltam.isEmpty()) return
        val p = getSharedPreferences("permissoes", MODE_PRIVATE)
        if (System.currentTimeMillis() - p.getLong("adiado", 0L) < 24 * 3600_000L) return
        if (p.getBoolean("pediu", false) && faltam.none { shouldShowRequestPermissionRationale(it) }) {
            p.edit().putLong("adiado", System.currentTimeMillis()).apply()   // avisa no máximo 1 vez por dia
            avisarSemPermissao(); return
        }
        val linhas = ArrayList<String>()
        if (faltam.any { "LOCATION" in it }) linhas += "• Localização: velocidade, clima e o portão quando chega perto"
        if (faltam.any { "BLUETOOTH" in it }) linhas += "• Dispositivos próximos: conversar com o adaptador OBD"
        if (faltam.any { "NOTIFICATIONS" in it }) linhas += "• Notificações: avisos do carro e da Central"
        android.app.AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("A Central precisa de ${if (linhas.size == 1) "uma permissão" else "${linhas.size} permissões"}")
            .setMessage(linhas.joinToString("\n") + "\n\nNa próxima tela, toque em Permitir.")
            .setPositiveButton("Continuar") { _, _ ->
                p.edit().putBoolean("pediu", true).apply()
                requestPermissions(faltam.toTypedArray(), 1)
            }
            .setNegativeButton("Agora não") { _, _ -> p.edit().putLong("adiado", System.currentTimeMillis()).apply(); avisarSemPermissao() }
            .setCancelable(false)
            .show()
    }

    /** Alguma permissão faltando: pílula com o atalho para os ajustes do app (as funções que dependem dela ficam paradas). */
    private fun avisarSemPermissao() {
        if (permissoesQueFaltam().isEmpty()) return
        Pilulas.mostrar(this, Pilulas.Aviso("Falta permissão para a Central", "Velocidade, clima, OBD ou avisos podem ficar parados",
            Pilulas.Nivel.ATENCAO, icone = "alerta", grupo = "permissao", segundos = 20,
            acoes = listOf(Pilulas.Acao("Abrir ajustes", true) { Ditado.abrirAjusteApp(this) })))
    }

    private fun permissoesQueFaltam(): List<String> {
        val faltam = ArrayList<String>()
        fun falta(p: String) = checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED
        if (falta(Manifest.permission.ACCESS_FINE_LOCATION)) {
            faltam += Manifest.permission.ACCESS_FINE_LOCATION; faltam += Manifest.permission.ACCESS_COARSE_LOCATION
            // No Android 11+ a localização "o tempo todo" não pode ser pedida junto (o pedido inteiro seria ignorado).
            if (android.os.Build.VERSION.SDK_INT < 30) faltam += Manifest.permission.ACCESS_BACKGROUND_LOCATION
        }
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            if (falta(Manifest.permission.BLUETOOTH_CONNECT)) faltam += Manifest.permission.BLUETOOTH_CONNECT
            if (falta(Manifest.permission.BLUETOOTH_SCAN)) faltam += Manifest.permission.BLUETOOTH_SCAN
        }
        if (android.os.Build.VERSION.SDK_INT >= 33 && falta("android.permission.POST_NOTIFICATIONS")) faltam += "android.permission.POST_NOTIFICATIONS"
        return faltam
    }

    // ---------- Páginas: deslizar para a esquerda abre o Offroad (só S10, fora do modo Waze) ----------
    private var areaCarro: View? = null
    private var gestoNoCarro = false
    private val gestos by lazy {
        android.view.GestureDetector(this, object : android.view.GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: android.view.MotionEvent): Boolean {
                // Arrastar em cima da S10 gira o 3D: não conta como trocar de página.
                gestoNoCarro = areaCarro?.let { v ->
                    val l = IntArray(2); v.getLocationOnScreen(l)
                    v.visibility == View.VISIBLE && e.rawX >= l[0] && e.rawX <= l[0] + v.width && e.rawY >= l[1] && e.rawY <= l[1] + v.height
                } ?: false
                return false
            }
            override fun onFling(e1: android.view.MotionEvent?, e2: android.view.MotionEvent, vx: Float, vy: Float): Boolean {
                val dx = e2.x - (e1?.x ?: return false); val dy = e2.y - e1.y
                if (!s10 || gestoNoCarro) return false
                if (dx < -px(90f) && Math.abs(dx) > Math.abs(dy) * 1.5f && Math.abs(vx) > 600) { abrirOffroad(true); return true }
                return false
            }
        })
    }
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean { gestos.onTouchEvent(ev); return super.dispatchTouchEvent(ev) }
    private fun abrirOffroad(animar: Boolean) {
        startActivity(Intent(this, OffroadActivity::class.java))   // tela cheia: o Waze fica por trás e volta com trazerWaze
        if (animar) overridePendingTransition(R.anim.entra_direita, R.anim.sai_esquerda) else overridePendingTransition(0, 0)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        pedidoPortao(intent)
        gaveta.visibility = View.GONE   // tocar em "Início" fecha a lista de apps
        painelMsgs.visibility = View.GONE
        checarWaze(true)
        trazerWaze()
    }

    // Voltou de outra tela (Painel OBD, Ajustes...): o Waze pode ter ficado para trás
    override fun onRestart() {
        super.onRestart()
        checarWaze(true)
        trazerWaze()
    }

    /** Botão "Fechar" do modo Waze: esconde a janela do Waze (como o botão Início), tenta fechar o Waze e volta a tela inteira da S10. */
    private fun fecharWaze() {
        TelaDividida.dispensado = true
        aplicarModoWaze(false)
        try {
            startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        } catch (_: Exception) { }
        h.postDelayed({
            try { (getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager).killBackgroundProcesses(TelaDividida.PKG_WAZE) } catch (_: Exception) { }
        }, 1500)
    }

    /** Se o Waze está aberto, traz a janela dele de volta para cima (ao voltar para a tela da S10 ela fica por trás). */
    private fun trazerWaze() {
        if (!modoWaze) return
        val t = System.currentTimeMillis()
        if (t - ultimaTrazida < 3000) return
        ultimaTrazida = t
        h.postDelayed({ if (modoWaze) TelaDividida.abrirWaze(this) }, 300)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = voltarInicio()

    /** Voltar fecha o painel aberto (gaveta, mensagens, portões). Sendo a tela inicial, "voltar" não sai dela. */
    private fun voltarInicio() {
        if (gaveta.visibility == View.VISIBLE) gaveta.visibility = View.GONE
        if (painelMsgs.visibility == View.VISIBLE) painelMsgs.visibility = View.GONE
        if (painelPortoes.visibility == View.VISIBLE) painelPortoes.visibility = View.GONE
    }

    /** Investigação: anota no diário as teclas que chegam (botões do volante, voz). Não muda o que a tecla faz. */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0)
            Diario.anotar("tecla: ${android.view.KeyEvent.keyCodeToString(event.keyCode)} (${event.keyCode}) scan=${event.scanCode}")
        return super.dispatchKeyEvent(event)
    }

    override fun onDestroy() { hPortao.removeCallbacksAndMessages(null); abertas.remove(this); super.onDestroy() }

    override fun onResume() {
        estaNaFrente = true
        super.onResume()
        if (Prefs.ehS10(this) != s10) { recreate(); return }   // trocaram o carro nos ajustes
        h.post(relogio)
        ligarGps()
        ligarMusica()
        h.post(clima)
        Mensagens.ouvir(ouvMsgs)
        Pilulas.topoWaze = { if (modoWaze) TelaDividida.alturaWaze(this) else null }
        checarWaze(true); atualizarMsgs()
        s10Gl?.onResume()
    }

    override fun onPause() {
        estaNaFrente = false
        h.removeCallbacksAndMessages(null)
        desligarGps()
        desligarMusica()
        Mensagens.pararDeOuvir(ouvMsgs)
        Pilulas.topoWaze = null
        s10Gl?.onPause()
        super.onPause()
    }

    override fun onMultiWindowModeChanged(dividida: Boolean) {
        super.onMultiWindowModeChanged(dividida)
        if (dividida) {
            TelaDividida.resultado = "✅ Funcionou: Waze em cima e a S10 embaixo"
            aviso("✅ Tela dividida funcionou")
        }
    }

    override fun onRequestPermissionsResult(codigo: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(codigo, p, r)
        ligarGps()
        if (r.any { it != PackageManager.PERMISSION_GRANTED }) avisarSemPermissao()
    }

    // ================= Tela =================
    private fun px(v: Float) = (v * u).toInt()
    private fun TextView.tam(v: Float) = setTextSize(TypedValue.COMPLEX_UNIT_PX, v * u * Estilo.fonte(context))

    private fun txt(t: String, tamanho: Float, cor: Int = textoClaro, negrito: Boolean = false) = TextView(this).apply {
        text = t; tam(tamanho); setTextColor(cor)
        if (negrito) typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    }

    private fun caixa(cor: Int = cartao, borda: Int = Estilo.BORDA) = GradientDrawable().apply {
        setColor(cor); cornerRadius = px(22f).toFloat(); setStroke(px(1.5f).coerceAtLeast(1), borda)
    }

    private fun montar() {
        val raiz = FrameLayout(this)
        raiz.setBackgroundColor(fundo)

        col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(28f), px(24f), px(28f), px(20f))
        }
        raiz.addView(col, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        // Área do Waze (fica atrás da janela dele; só aparece se o Waze fechar)
        avisoWaze = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            background = caixa(); visibility = View.GONE
            addView(ImageView(this@InicioActivity).apply { setImageDrawable(IconeDrawable("waze", neon)) },
                LinearLayout.LayoutParams(px(72f), px(72f)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = px(8f) })
            addView(txt("Aqui fica o Waze", 30f, textoClaro, true).apply { gravity = Gravity.CENTER })
            addView(txt("Toque aqui para abrir o Waze", 26f, neon, true).apply { gravity = Gravity.CENTER; setPadding(0, px(12f), 0, 0) })
            addView(txt("✕  Não quero o Waze agora: mostrar a S10", 22f, textoApagado).apply {
                gravity = Gravity.CENTER; setPadding(px(20f), px(28f), px(20f), px(12f))
                setOnClickListener { TelaDividida.dispensado = true; checarWaze(true) }
            })
            setOnClickListener { TelaDividida.abrirWaze(this@InicioActivity) }
        }
        raiz.addView(avisoWaze, FrameLayout.LayoutParams(MATCH_PARENT, TelaDividida.alturaWaze(this) - px(16f)).apply {
            gravity = Gravity.TOP; setMargins(px(16f), TelaDividida.barraStatus(this@InicioActivity) + px(8f), px(16f), 0)
        })

        // --- Topo: hora, data, clima e OBD à esquerda; velocidade à direita ---
        val topo = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val esq = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        this.topo = topo; this.esq = esq
        linhaWaze = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tHora = txt("--:--", 84f, textoClaro, true).apply { includeFontPadding = false }
        tData = txt("", 24f, textoApagado)
        tClima = txt("", 34f, textoClaro).apply { setPadding(0, px(6f), 0, 0) }
        tObd = txt("", 22f, textoApagado).apply {
            setPadding(0, px(6f), 0, 0)
            setOnClickListener { startActivity(Intent(this@InicioActivity, PainelObdActivity::class.java)) }
        }
        tCarro = txt("", 22f, textoApagado).apply { setPadding(0, px(4f), 0, 0); visibility = View.GONE }
        esq.addView(tHora); esq.addView(tData); esq.addView(tClima); esq.addView(tObd); esq.addView(tCarro)
        topo.addView(esq, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        val vel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END }
        tVel = txt("--", 150f, textoClaro, true).apply { includeFontPadding = false; gravity = Gravity.END }
        val unid = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END or Gravity.BOTTOM }
        unid.addView(txt("km/h  ", 30f, textoApagado))
        tFonteVel = txt("GPS", 20f, neon)
        unid.addView(tFonteVel)
        vel.addView(tVel); vel.addView(unid)
        topo.addView(vel)
        // Faixa de avisos (só no modo Waze, logo abaixo da janela dele)
        faixa = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; visibility = View.GONE
            background = caixa(Estilo.AZUL_FUNDO, neon); setPadding(px(16f), px(8f), px(8f), px(8f))
        }
        col.addView(faixa, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = px(8f) })
        col.addView(topo)
        if (s10) {
            luzesPainel = LuzesPainelView(this)
            col.addView(luzesPainel, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(10f); bottomMargin = px(4f) })
            luzesPainel!!.setOnClickListener { startActivity(Intent(this, PainelObdActivity::class.java)) }
        }

        // --- A S10 ---
        val foto = FrameLayout(this); fotoArea = foto
        areaCarro = foto
        this.foto = foto
        foto.addView(View(this).apply {
            background = GradientDrawable().apply {
                gradientType = GradientDrawable.RADIAL_GRADIENT
                colors = intArrayOf(Color.argb(55, 46, 166, 255), Color.TRANSPARENT)
                gradientRadius = px(330f).toFloat()
            }
            // o brilho some antes da borda (senão vira um quadrado azul quando a área é pequena)
            addOnLayoutChangeListener { v, l, t, r, b, _, _, _, _ ->
                val raio = minOf(r - l, b - t) * 0.5f
                if (raio > 0) (v.background as GradientDrawable).gradientRadius = raio
            }
        }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        if (!s10) {
            // Outro carro: só a foto (leve para centrais fracas; sem 3D)
            // Faróis da foto (frações da imagem 760x548): o da frente e o do canto esquerdo
            fotoLuzes = FotoLuzesView(this, listOf(floatArrayOf(0.40f, 0.515f, 0.17f), floatArrayOf(0.03f, 0.48f, 0.07f))).apply {
                setImageResource(R.drawable.carro_tr4); scaleType = ImageView.ScaleType.FIT_CENTER
            }
            foto.addView(fotoLuzes, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT).apply { setMargins(px(10f), px(6f), px(10f), px(6f)) })
            mostrar3dAgora = {}
        } else {
        // S10: camadas do ComfyUI, 3D ou foto (segure o dedo em cima para trocar)
        val imagem = ImageView(this).apply {
            setImageResource(R.drawable.s10); scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
        }
        val s10 = S10View(this)
        val camadas = S10CamadasView(this)
        val gl = S10GlView(this); s10Gl = gl
        fun mostrarModo(modo: String) {
            camadas.visibility = if (modo == "camadas") View.VISIBLE else View.GONE
            gl.visibility = if (modo == "gl") View.VISIBLE else View.GONE
            s10.visibility = if (modo == "3d") View.VISIBLE else View.GONE
            imagem.visibility = if (modo == "foto") View.VISIBLE else View.GONE
        }
        // Segurar o dedo abre a lista; só troca se tocar numa opção (antes trocava sozinho num toque demorado).
        fun proximoModo() {
            val modos = arrayOf("camadas", "gl", "3d", "foto")
            val nomes = arrayOf("Imagem (fotos com luzes)", "3D novo", "3D simples", "Foto")
            val atual = modos.indexOf(Prefs.s10Modo(this)).coerceAtLeast(0)
            android.app.AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Como mostrar a S10")
                .setSingleChoiceItems(nomes, atual) { d, i -> Prefs.setS10Modo(this, modos[i]); mostrarModo(modos[i]); d.dismiss() }
                .setNegativeButton("Cancelar", null)
                .show()
        }
        camadas.aoSegurar = { proximoModo() }
        gl.aoSegurar = { proximoModo() }
        if (!Prefs.s10GlApresentado(this)) { Prefs.setS10GlApresentado(this); Prefs.setS10Modo(this, "gl") }
        s10.aoSegurar = { proximoModo() }
        imagem.setOnLongClickListener { proximoModo(); true }
        mostrarModo(Prefs.s10Modo(this))
        mostrar3dAgora = { mostrarModo(Prefs.s10Modo(this)) }
        foto.addView(imagem, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT).apply { setMargins(px(10f), px(6f), px(10f), px(6f)) })
        foto.addView(s10, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        foto.addView(camadas, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        foto.addView(gl, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        col.addView(foto, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        // --- Cards do carro ---
        val cards = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        var ultimoTitulo: TextView? = null
        fun card(titulo: String, valor: String): TextView {
            val c = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                background = caixa(); setPadding(px(6f), px(5f), px(6f), px(5f))
            }
            val v = txt(valor, 28f, textoClaro, true).apply { gravity = Gravity.CENTER }
            c.addView(v); c.addView(txt(titulo, 16f, textoApagado).apply { gravity = Gravity.CENTER; ultimoTitulo = this })
            cards.addView(c, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(px(5f), 0, px(5f), 0) })
            return v
        }
        tBateria = card("Bateria", "-- V"); tMotor = card("Motor", "-- °C"); tRpm = card("Rotação", "--")
        tRumo = if (s10) card("Turbo", "-- bar") else card("Carga do motor", "-- %")
        tituloRumo = ultimoTitulo!!
        cards.setOnClickListener { startActivity(Intent(this, PainelObdActivity::class.java)) }
        for (i in 0 until cards.childCount) cards.getChildAt(i).setOnClickListener {
            startActivity(Intent(this, PainelObdActivity::class.java))
        }
        col.addView(cards, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(8f) })

        // --- Player (igual ao "tocando agora" da tela Música: barra de tempo, aleatório, repetir, curtir) ---
        val player = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = caixa(); setPadding(px(20f), px(10f), px(12f), px(4f))
        }
        val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        tMusica = txt("Nenhuma música tocando", 26f, textoClaro, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        tArtista = txt("", 20f, textoApagado).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        info.addView(tMusica); info.addView(tArtista)
        info.setOnClickListener { abrirMusica() }
        player.addView(info)
        val tempos = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        tPosM = txt("0:00", 17f, textoApagado)
        tDurM = txt("0:00", 17f, textoApagado)
        barraM = android.widget.SeekBar(this).apply {
            max = 1000
            progressTintList = android.content.res.ColorStateList.valueOf(neon)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Estilo.LINHA)
            thumbTintList = android.content.res.ColorStateList.valueOf(textoClaro)
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: android.widget.SeekBar, p: Int, u: Boolean) {}
                override fun onStartTrackingTouch(s: android.widget.SeekBar) { arrastandoM = true }
                override fun onStopTrackingTouch(s: android.widget.SeekBar) {
                    arrastandoM = false
                    val d = Midia.duracao; if (d > 0) Midia.controle?.transportControls?.seekTo(d * s.progress / 1000)
                }
            })
        }
        tempos.addView(tPosM); tempos.addView(barraM, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)); tempos.addView(tDurM)
        player.addView(tempos); linhaTempoM = tempos
        val botoes = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        linhaBotoesM = botoes
        fun botaoMidia(icone: String, fundoBotao: Int? = null, acao: () -> Unit) =
            BotaoIcone(this, icone, if (fundoBotao != null) fundo else textoClaro, fundoBotao, if (fundoBotao != null) 0.24f else 0.18f).apply {
                setOnClickListener { acao() }
            }.also { botoes.addView(it, LinearLayout.LayoutParams(0, px(64f), 1f)) }
        bAleatM = botaoMidia("alea") { spotify("aleatorio", org.json.JSONObject().put("ligar", !aleatorioM)) }
        botaoMidia("ant") { Midia.acao("anterior") }
        bPlay = botaoMidia("play", textoClaro) { Midia.acao("play") }
        botaoMidia("prox") { Midia.acao("proxima") }
        bRepetM = botaoMidia("rep") {
            spotify("repetir", org.json.JSONObject().put("modo", when (repetirM) { "off" -> "context"; "context" -> "track"; else -> "off" }))
        }
        bCurtirM = botaoMidia("cor") { uriM?.let { spotify("curtir", org.json.JSONObject().put("uri", it).put("sim", !curtidaM)) } }
        player.addView(botoes, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(2f); bottomMargin = px(6f) })
        col.addView(player, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(12f) })

        // --- Atalhos ---
        val dock = GridLayout(this).apply { columnCount = 4 }
        this.dock = dock; gradeDock = dock
        fun atalho(icone: String, nome: String, acao: () -> Unit): TextView {
            val b = LinearLayout(this).apply {
                // 17/12/2026: botões na metade da altura (ícone ao lado do nome) para sobrar espaço para a S10.
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
                background = caixa(); setPadding(px(4f), px(10f), px(4f), px(10f))
                setOnClickListener { acao() }
            }
            b.addView(ImageView(this).apply { setImageDrawable(IconeDrawable(icone, neon)) }.also { iconesDock += it },
                LinearLayout.LayoutParams(px(30f), px(30f)).apply { rightMargin = px(7f) })
            val tn = txt(nome, 18f, textoClaro).apply { gravity = Gravity.CENTER; maxLines = 1 }
            b.addView(tn)
            dock.addView(b, GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply {
                width = 0; setMargins(px(5f), px(4f), px(5f), px(4f))
            })
            return tn
        }
        atalho("destino", "Destino") { escolherDestino() }
        atalho("waze", if (Navegar.instalado(this, "com.waze")) "Waze" else "Mapa") { Navegar.abrirMapa(this) }
        if (s10) atalho("portao", "Portões") { abrirPortoes() }
        atalho("musica", "Música") { abrirMusica() }
        atalho("obd", "Painel OBD") { startActivity(Intent(this, PainelObdActivity::class.java)) }
        atalho("apps", "Apps") { abrirGaveta() }
        atalho(if (s10) "central" else "ajustes", if (s10) "Central S10" else "Ajustes") { startActivity(Intent(this, MainActivity::class.java)) }.also { blocosNormais += it.parent as View }
        tMsgs = atalho("msg", "Mensagens") { abrirMensagens() }
        col.addView(dock, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(8f) })
        // Modo Waze: uma fileira só, botões baixos
        dockWaze = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; visibility = View.GONE }
        fun botaoWaze(icone: String, t: String, acao: () -> Unit) = txt(t, 18f, textoClaro).apply {
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.CENTER; maxLines = 1
            background = caixa(); setPadding(px(2f), px(10f), px(2f), px(8f))
            Icones.emCima(this, icone, neon, px(30f))
            setOnClickListener { acao() }
        }.also { dockWaze.addView(it, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(px(3f), 0, px(3f), 0) }) }
        botaoWaze("fechar", "Fechar") { fecharWaze() }
        botaoWaze("destino", "Destino") { escolherDestino() }
        botaoWaze("portao", "Portões") { abrirPortoes() }
        tMsgsWaze = botaoWaze("msg", "Msgs") { abrirMensagens() }
        botaoWaze("obd", "OBD") { startActivity(Intent(this, PainelObdActivity::class.java)) }
        botaoWaze("central", "S10") { startActivity(Intent(this, MainActivity::class.java)) }
        botaoWaze("apps", "Apps") { abrirGaveta() }
        col.addView(dockWaze, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(8f) })
        // Bolinhas de página (Início · Offroad): deslizar para a esquerda abre o Offroad
        if (s10) col.addView(PontosPagina(this, Paginas.ORDEM.size, 0, centro = true), LinearLayout.LayoutParams(MATCH_PARENT, px(12f)).apply { topMargin = px(10f) })

        // --- Gaveta com todos os apps (por cima de tudo) ---
        gradeApps = GridLayout(this).apply { columnCount = 4; setPadding(px(16f), px(16f), px(16f), px(16f)) }
        val rolagem = ScrollView(this).apply { addView(gradeApps) }
        val g = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.argb(245, 6, 10, 18))
            visibility = View.GONE; isClickable = true
        }
        val cab = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(px(28f), px(24f), px(20f), 0); gravity = Gravity.CENTER_VERTICAL }
        cab.addView(txt("Todos os apps", 40f, textoClaro, true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        cab.addView(txt("✕", 48f, neon).apply { setPadding(px(20f), 0, px(20f), 0); setOnClickListener { g.visibility = View.GONE } })
        g.addView(cab)
        g.addView(rolagem, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        gaveta = g
        raiz.addView(g, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        // --- Painel de mensagens (por cima de tudo) ---
        listaMsgs = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(20f), px(10f), px(20f), px(20f)) }
        val pm = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.argb(245, 6, 10, 18))
            visibility = View.GONE; isClickable = true
        }
        val cabM = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(px(28f), px(24f), px(20f), 0); gravity = Gravity.CENTER_VERTICAL }
        cabM.addView(txt("Mensagens", 40f, textoClaro, true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        cabM.addView(txt("✕", 48f, neon).apply { setPadding(px(20f), 0, px(20f), 0); setOnClickListener { pm.visibility = View.GONE } })
        pm.addView(cabM)
        pm.addView(ScrollView(this).apply { addView(listaMsgs) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        painelMsgs = pm
        raiz.addView(pm, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        // --- Portões: widget do PPA ON (por cima, encostado embaixo para não ficar atrás do Waze) ---
        painelPortoes = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(170, 0, 0, 0)); visibility = View.GONE
            setOnClickListener { visibility = View.GONE }   // tocar fora fecha
        }
        val cartaoP = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = caixa()
            setPadding(px(20f), px(16f), px(20f), px(16f)); isClickable = true
        }
        val cabP = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        cabP.addView(txt("Portões", 34f, textoClaro, true).apply { Icones.antes(this, "portao", neon) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        cabP.addView(txt("✕", 44f, neon).apply { setPadding(px(20f), 0, px(8f), 0); setOnClickListener { painelPortoes.visibility = View.GONE } })
        cartaoP.addView(cabP)
        areaWidget = FrameLayout(this)
        cartaoP.addView(areaWidget, LinearLayout.LayoutParams(MATCH_PARENT, px(400f)).apply { topMargin = px(10f); bottomMargin = px(10f) })
        val rodP = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        rodP.addView(txt("Abrir o PPA ON", 22f, neon).apply {
            gravity = Gravity.CENTER; setPadding(0, px(12f), 0, px(12f)); background = caixa()
            setOnClickListener { painelPortoes.visibility = View.GONE; abrirPpa() }
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { rightMargin = px(6f) })
        rodP.addView(txt("Trocar o widget", 22f, textoApagado).apply {
            gravity = Gravity.CENTER; setPadding(0, px(12f), 0, px(12f)); background = caixa()
            setOnClickListener { escolherWidget() }
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { leftMargin = px(6f) })
        cartaoP.addView(rodP)
        painelPortoes.addView(cartaoP, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            gravity = Gravity.BOTTOM; setMargins(px(16f), 0, px(16f), px(16f))
        })
        raiz.addView(painelPortoes, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        // O 3D novo (GLSurfaceView por cima da janela) aparecia na frente dos painéis: some enquanto um painel está aberto.
        raiz.viewTreeObserver.addOnGlobalLayoutListener {
            val gl = s10Gl ?: return@addOnGlobalLayoutListener
            val coberto = listOf(gaveta, painelMsgs, painelPortoes).any { it.visibility == View.VISIBLE && it.alpha > 0f }
            val quer = if (Prefs.s10Modo(this) == "gl" && !coberto) View.VISIBLE else View.GONE
            if (gl.visibility != quer) gl.visibility = quer
        }

        if (deitada) {
            // Tela deitada: à esquerda hora/velocidade e o carro; à direita cards, música e botões.
            for (v in listOf(topo, foto, cards, player, dock)) col.removeView(v)
            val linha = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val ladoEsq = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            ladoEsq.addView(topo)
            ladoEsq.addView(foto, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            val ladoDir = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL }
            ladoDir.addView(cards, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            ladoDir.addView(player, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(14f) })
            ladoDir.addView(dock, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(10f) })
            linha.addView(ladoEsq, LinearLayout.LayoutParams(0, MATCH_PARENT, 1.1f))
            linha.addView(ladoDir, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply { leftMargin = px(18f) })
            col.addView(linha, col.indexOfChild(faixa) + 1, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }
        setContentView(Barras.afastar(raiz))
    }

    // ================= Relógio e velocidade =================
    private val fmtHora = SimpleDateFormat("HH:mm", Locale("pt", "BR"))
    private val fmtData = SimpleDateFormat("EEEE, d 'de' MMMM", Locale("pt", "BR"))

    private val relogio = object : Runnable {
        override fun run() {
            val agora = Date()
            tHora.text = fmtHora.format(agora)
            tData.text = fmtData.format(agora).replaceFirstChar { it.uppercase() } +
                (if (modoWaze && tClima.text.isNotBlank()) "  ·  " + tClima.text else "")
            atualizarObd()
            val p = ultimaPos
            val velObd = Obd.valor("vel")
            if (velObd != null) {
                tVel.text = "%.0f".format(velObd); tFonteVel.text = "OBD"
            } else if (p == null || System.currentTimeMillis() - p.time > 6000) {
                tVel.text = "--"; tFonteVel.text = "sem GPS"
            } else {
                val kmh = if (p.hasSpeed()) p.speed * 3.6f else 0f
                tVel.text = if (kmh < 5f) "0" else "%.0f".format(kmh)   // parado o GPS oscila uns 2-4 km/h
                tFonteVel.text = if (GpsRadio.recebendo) "GPS do celular" else "GPS"
            }
            checarWaze(false)
            h.postDelayed(this, 1000)
        }
    }

    private fun atualizarObd() {
        val avisos = Vigia.avisosRecentes(this)
        tObd.text = when {
            avisos > 0 -> "Vigia: $avisos aviso(s) nas últimas 24 h"
            Obd.carroResponde -> "OBD conectado · vigia ligado"
            Obd.conectado -> "OBD: adaptador ok, carro desligado"
            else -> "OBD desconectado"
        }
        val (icObd, corObd) = when {
            avisos > 0 -> "alerta" to Estilo.AMBAR
            Obd.carroResponde -> "ponto" to Estilo.VERDE
            Obd.conectado -> "ponto" to neon
            else -> "ponto" to Estilo.APAGADO
        }
        if (tObd.tag != icObd + corObd) { tObd.tag = icObd + corObd; Icones.antes(tObd, icObd, corObd) }
        tObd.setTextColor(textoApagado)
        val lanterna = if (s10) null else SinaisCentral.lanternaAcesa(this)
        fotoLuzes?.aceso = lanterna == true
        val agora = System.currentTimeMillis()
        val v = Obd.valor("v"); val t = Obd.valor("motor"); val r = Obd.valor("rpm"); val comb = Obd.valor("comb")
        val bateriaRuim = v != null && (v > 15.3 || if ((r ?: 0.0) > 500) v < 12.4 else v < 11.8)
        val quente = t != null && t >= 105
        luzesPainel?.let { lp ->
            val e = Carroceria.estado
            val ok = e.conhecido(agora)
            val piscando = e.piscaHora != 0L && agora - e.piscaHora < 12_000
            lp.estado = LuzesPainelView.Estado(
                setaEsq = ok && piscando && (e.setaEsq || e.alerta), setaDir = ok && piscando && (e.setaDir || e.alerta),
                luzes = ok && e.luzes == true, alto = ok && e.farolAlto == true, porta = if (ok) e.portaAberta() else null,
                travado = ok && e.travado == true, re = ok && e.re == true,
                baixo = ok && e.farolBaixo == true, freioMao = ok && e.freioMao == true,
                semCinto = ok && e.cinto == false && (Obd.valor("vel") ?: 0.0) > 10,
                bateria = bateriaRuim, temperatura = quente, injecao = Obd.luzInjecao == true,
                combustivel = comb != null && comb < 15)
        }
        val carro = if (s10) pneusTexto(agora) else if (lanterna == true) "Lanterna acesa" else null
        tCarro.visibility = if (carro == null) View.GONE else View.VISIBLE
        tCarro.text = carro ?: ""
        if (!s10 && tCarro.tag != lanterna) { tCarro.tag = lanterna; Icones.antes(tCarro, if (lanterna == true) "lampada" else null, Estilo.VERDE) }
        tCarro.setTextColor(textoApagado)
        if (s10) {
            val tb = Obd.valor("turbo")
            tRumo.text = if (tb == null) "-- bar" else Estilo.f("%.1f bar", tb)
            val pico = Obd.valor("turbo_pico")
            tituloRumo.text = if (tb != null && pico != null && pico >= 0.2 && pico - tb >= 0.1) Estilo.f("Turbo · pico %.1f", pico) else "Turbo"
        } else {
            // Sem turbo: nível do tanque (se a central informar) ou a carga do motor
            val comb = Obd.valor("comb"); val carga = Obd.valor("carga")
            tituloRumo.text = if (comb != null) "Tanque" else "Carga do motor"
            val x = comb ?: carga
            tRumo.text = if (x == null) "-- %" else "%.0f %%".format(x)
        }
        tBateria.text = if (v == null) "-- V" else Estilo.f("%.1f V", v)
        tBateria.setTextColor(when {
            v == null -> textoClaro
            bateriaRuim || v < 11.8 -> Estilo.VERMELHO
            v < 12.2 -> Estilo.AMBAR
            else -> textoClaro
        })
        tMotor.text = if (t == null) "-- °C" else "%.0f °C".format(t)
        tMotor.setTextColor(if (quente) Estilo.VERMELHO else textoClaro)
        tRpm.text = if (r == null) "--" else "%.0f".format(r)
    }

    /** Pneus em PSI (rede da carroceria, 103D4040; os sensores só transmitem andando). DD sem sinal no painel = "--". */
    private fun pneusTexto(agora: Long): String? {
        val e = Carroceria.estado
        val p = e.pneus ?: return null
        if (agora - e.pneusHora > 12 * 3600_000L) return null
        fun psi(kpa: Int) = "%.0f".format(kpa / 6.895)
        // Ordem conferida com o painel em 09/12/2026: b2 = DE, b3 = TE, b5 = TD. O DD está sem sinal no painel.
        return "Pneus (psi)  DE ${psi(p[0])} · DD -- · TE ${psi(p[1])} · TD ${psi(p[3])}"
    }

    private fun rumo(graus: Float): String {
        val nomes = arrayOf("N", "NE", "L", "SE", "S", "SO", "O", "NO")
        return nomes[(((graus % 360) + 360 + 22.5f) / 45f).toInt() % 8]
    }

    private val ouvinteGps = object : LocationListener {
        override fun onLocationChanged(l: Location) { ultimaPos = l }
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
        override fun onProviderEnabled(p: String) {}
        override fun onProviderDisabled(p: String) {}
    }

    @Suppress("MissingPermission")
    private fun ligarGps() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
        val lm = getSystemService(LOCATION_SERVICE) as LocationManager
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, ouvinteGps, Looper.getMainLooper())
            if (ultimaPos == null) ultimaPos = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
        } catch (_: Exception) {}
    }

    private fun desligarGps() {
        try { (getSystemService(LOCATION_SERVICE) as LocationManager).removeUpdates(ouvinteGps) } catch (_: Exception) {}
    }

    // ================= Clima (Open-Meteo, grátis, sem cadastro) =================
    private val clima = object : Runnable {
        override fun run() {
            val salvo = Prefs.clima(this@InicioActivity)
            if (salvo != null) mostrarClima(salvo)
            val p = ultimaPos ?: ultimaPosicaoConhecida()
            val velho = System.currentTimeMillis() - Prefs.climaHora(this@InicioActivity) > 30 * 60 * 1000L
            if (p != null && (velho || salvo == null)) {
                val lat = p.latitude; val lon = p.longitude
                Thread {
                    val t = buscarClima(lat, lon) ?: return@Thread
                    Prefs.setClima(this@InicioActivity, t)
                    runOnUiThread { mostrarClima(t) }
                }.start()
            }
            h.postDelayed(this, if (p == null) 60_000L else 10 * 60 * 1000L)
        }
    }

    @Suppress("MissingPermission")
    private fun ultimaPosicaoConhecida(): Location? = try {
        val lm = getSystemService(LOCATION_SERVICE) as LocationManager
        lm.getLastKnownLocation(LocationManager.GPS_PROVIDER) ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
    } catch (_: Exception) { null }

    private fun buscarClima(lat: Double, lon: Double): String? = try {
        val url = URL("https://api.open-meteo.com/v1/forecast?latitude=%.3f&longitude=%.3f&current=temperature_2m,weather_code,is_day&timezone=auto"
            .format(Locale.US, lat, lon))
        val c = url.openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        val j = JSONObject(c.inputStream.bufferedReader().readText()).getJSONObject("current")
        val temp = j.getDouble("temperature_2m")
        "%s %.0f°".format(iconeClima(j.getInt("weather_code"), j.optInt("is_day", 1) == 1), temp)
    } catch (_: Exception) { null }

    private fun iconeClima(cod: Int, dia: Boolean) = when (cod) {
        0 -> if (dia) "sol" else "lua"
        1, 2 -> if (dia) "solNuvem" else "nuvem"
        3 -> "nuvem"
        45, 48 -> "nevoa"
        in 51..67, in 80..82 -> "chuva"
        in 71..77, 85, 86 -> "neve"
        in 95..99 -> "raio"
        else -> "nuvem"
    }

    /** "nuvem 22°" -> ícone desenhado + "22°" (aceita também o formato antigo com emoji). */
    private fun mostrarClima(t: String) {
        val partes = t.split(" ", limit = 2)
        val antigos = mapOf("☀️" to "sol", "🌙" to "lua", "🌤" to "solNuvem", "☁️" to "nuvem", "🌫" to "nevoa",
            "🌧" to "chuva", "❄️" to "neve", "⛈" to "raio", "🌡" to "nuvem")
        val nome = partes[0].let { antigos[it] ?: it }
        // Sem internet fica o último clima salvo: passando de 2 h, diz de quando é (e fica mais apagado).
        val horas = (System.currentTimeMillis() - Prefs.climaHora(this)) / 3600_000L
        val idade = if (horas >= 2) " · há ${if (horas >= 48) "${horas / 24} dias" else "$horas h"}" else ""
        tClima.alpha = if (idade.isEmpty()) 1f else 0.6f
        if (partes.size == 2 && Icones.todos.containsKey(nome)) {
            tClima.text = partes[1] + idade; Icones.antes(tClima, nome, textoApagado, 1.1f)
        } else tClima.text = t + idade
    }

    // ================= Música =================
    private val ouvMidia: () -> Unit = { mostrarMusica() }

    private fun ligarMusica() {
        if (!AvisosService.permitido(this)) {
            tMusica.text = "Toque para permitir o controle da música"
            tArtista.text = "Ative o Central S10 em \"Acesso às notificações\""
            tMusica.setOnClickListener { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            return
        }
        tMusica.setOnClickListener { abrirMusica() }
        Midia.iniciar(this)
        Midia.ouvir(ouvMidia)
        mostrarMusica()
        tMusica.removeCallbacks(relogioM); tMusica.post(relogioM)
        estadoSpotify(true)
    }

    private fun desligarMusica() { Midia.pararDeOuvir(ouvMidia); tMusica.removeCallbacks(relogioM) }

    // Barra de tempo: vem do próprio Spotify do rádio (sem internet), atualizada a cada segundo.
    private val relogioM = object : Runnable {
        override fun run() {
            val d = Midia.duracao
            if (!arrastandoM) {
                val p = Midia.posicao
                barraM.progress = if (d > 0) (p * 1000 / d).toInt() else 0
                tPosM.text = tempoM(p); tDurM.text = tempoM(d)
            }
            tMusica.postDelayed(this, 1000)
        }
    }
    private fun tempoM(ms: Long): String { val s = ms / 1000; return "${s / 60}:${"%02d".format(s % 60)}" }

    // Aleatório / repetir / curtir: pela conta do Spotify (só quando muda a música ou ao tocar num botão).
    private var estadoSpotifyHora = 0L
    private fun estadoSpotify(forcar: Boolean = false) {
        if (!Spotify.logado(this)) { bAleatM.alpha = 0.25f; bRepetM.alpha = 0.25f; bCurtirM.alpha = 0.25f; return }
        if (!forcar && System.currentTimeMillis() - estadoSpotifyHora < 3000) return
        estadoSpotifyHora = System.currentTimeMillis()
        Thread {
            val r = try { Spotify.comando(this, org.json.JSONObject().put("acao", "estado")) } catch (_: Exception) { null } ?: return@Thread
            runOnUiThread {
                aleatorioM = r.optBoolean("aleatorio"); repetirM = r.optString("repetir", "off"); curtidaM = r.optBoolean("curtida")
                uriM = r.optJSONObject("musica")?.optString("uri")
                bAleatM.alpha = 1f; bAleatM.cor = if (aleatorioM) neon else textoClaro
                bRepetM.nome = if (repetirM == "track") "rep1" else "rep"; bRepetM.alpha = 1f
                bRepetM.cor = if (repetirM == "off") textoClaro else neon
                bCurtirM.nome = if (curtidaM) "corCheio" else "cor"; bCurtirM.alpha = 1f
                bCurtirM.cor = if (curtidaM) neon else textoClaro
            }
        }.start()
    }

    private fun spotify(acao: String, m: org.json.JSONObject) {
        if (!Spotify.logado(this)) { startActivity(Intent(this, SpotifyLoginActivity::class.java)); return }
        Thread {
            val erro = try { Spotify.comando(this, m.put("acao", acao)); null } catch (e: Exception) { e.message }
            runOnUiThread { if (erro != null) aviso(erro) else tMusica.postDelayed({ estadoSpotify(true) }, 500) }
        }.start()
    }

    private fun mostrarMusica() {
        val c = Midia.controle
        val titulo = Midia.titulo
        if (c == null || titulo.isNullOrBlank()) {
            tMusica.text = "Nenhuma música tocando"; tArtista.text = "Toque para abrir o Spotify"; bPlay.nome = "play"
            return
        }
        tMusica.text = titulo
        tArtista.text = Midia.artista ?: nomeDoApp(c.packageName)
        bPlay.nome = if (Midia.tocando) "pausa" else "play"
        if (c.packageName == "com.spotify.music") estadoSpotify()
    }

    private fun abrirMusica() {
        // Tela de música do Central (Spotify pela conta). Outro app tocando (rádio FM, YouTube…): abre ele.
        val pkg = Midia.controle?.packageName
        // Sem a conta do Spotify conectada (ex.: TR4), abre o próprio app em vez da tela de entrar.
        if (Spotify.logado(this) && (pkg == null || pkg == "com.spotify.music")) { startActivity(Intent(this, MusicaActivity::class.java)); return }
        pkg?.let { if (abrirApp(it) != null) return }
        abrirApp("com.spotify.music") ?: aviso("Spotify não está instalado")
    }

    // ================= Apps =================
    private fun abrirApp(pkg: String): Unit? {
        val i = packageManager.getLaunchIntentForPackage(pkg) ?: return null
        return try { Portoes.abrirCheio(this, i) } catch (_: Exception) { null }
    }

    private fun nomeDoApp(pkg: String) = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) { "" }

    @Suppress("DEPRECATION")
    private fun abrirGaveta() {
        gradeApps.removeAllViews()
        val apps = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .sortedBy { it.loadLabel(packageManager).toString().lowercase() }
        for (a in apps) {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                setPadding(px(6f), px(14f), px(6f), px(14f))
                setOnClickListener {
                    try {
                        Portoes.abrirCheio(this@InicioActivity, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                            .setClassName(a.activityInfo.packageName, a.activityInfo.name))
                        gaveta.visibility = View.GONE
                    } catch (_: Exception) { aviso("Não abriu") }
                }
            }
            item.addView(ImageView(this).apply { setImageDrawable(a.loadIcon(packageManager)) },
                LinearLayout.LayoutParams(px(96f), px(96f)))
            item.addView(txt(a.loadLabel(packageManager).toString(), 20f, textoClaro).apply {
                gravity = Gravity.CENTER; maxLines = 2
            })
            gradeApps.addView(item, GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply { width = 0 })
        }
        gaveta.visibility = View.VISIBLE
    }

    private fun aviso(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    // ================= Navegação =================
    /** Waze aberto na janela de cima? Então a tela da S10 se junta embaixo ("modo Waze"). */
    private fun checarWaze(agora: Boolean) {
        val t = System.currentTimeMillis()
        if (!agora && t - ultimaChecagemWaze < 2000) return
        ultimaChecagemWaze = t
        val aberto = !deitada && Prefs.modo(this) == Prefs.MODO_RADIO && TelaDividida.flutuantePossivel(this) && TelaDividida.navAberto(this)
        if (aberto != modoWaze) aplicarModoWaze(aberto)
    }

    private fun aplicarModoWaze(on: Boolean) {
        // Saindo do modo Waze: remontar a tela do zero (mover as peças de volta deixava a parte de cima preta no rádio)
        if (!on && modoWaze) { modoWaze = false; h.post { if (!isFinishing) recreate() }; return }
        modoWaze = on
        // Waze nos 40% de cima; o painel inteiro da S10 embaixo (a S10 3D ocupa o espaço que sobrar)
        col.setPadding(px(24f), if (on) TelaDividida.fundoWaze(this) + px(10f) else px(24f), px(24f), px(if (on) 12f else 20f))
        avisoWaze.visibility = if (on) View.VISIBLE else View.GONE
        tHora.tam(if (on) 56f else 84f)
        tVel.tam(if (on) 92f else 150f)
        for (v in listOf(tData, tObd, tCarro)) v.tam(if (on) 20f else 22f)
        tClima.visibility = if (on) View.GONE else View.VISIBLE        // no modo Waze o clima vai junto da data
        // botões: no modo Waze uma fileira só, baixa
        dock.visibility = if (on) View.GONE else View.VISIBLE
        dockWaze.visibility = if (on) View.VISIBLE else View.GONE
        // Música compacta no modo Waze (sobra só 60% da tela): sem artista e sem barra de tempo, botões mais baixos
        tArtista.visibility = if (on) View.GONE else View.VISIBLE
        linhaTempoM.visibility = if (on) View.GONE else View.VISIBLE
        tMusica.tam(if (on) 22f else 26f)
        for (k in 0 until linhaBotoesM.childCount) linhaBotoesM.getChildAt(k).layoutParams =
            LinearLayout.LayoutParams(0, px(if (on) 50f else 64f), 1f)
        // A S10 vai para o lado da hora/velocidade (assim fica grande); fora do modo Waze volta para baixo do topo
        (topo.parent as? ViewGroup)?.removeView(topo)
        (foto.parent as? ViewGroup)?.removeView(foto)
        (linhaWaze.parent as? ViewGroup)?.removeView(linhaWaze)
        val i = col.indexOfChild(faixa) + 1
        if (on) {
            topo.orientation = LinearLayout.VERTICAL
            topo.gravity = Gravity.CENTER
            esq.layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
            linhaWaze.addView(foto, LinearLayout.LayoutParams(0, MATCH_PARENT, 1.4f))
            linhaWaze.addView(topo, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            col.addView(linhaWaze, i, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            luzesPainel?.let { l -> (l.parent as? ViewGroup)?.removeView(l)
                col.addView(l, i + 1, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(6f) }) }
        } else {
            topo.orientation = LinearLayout.HORIZONTAL
            topo.gravity = Gravity.CENTER_VERTICAL
            esq.layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
            col.addView(topo, i)
            var j = i + 1
            luzesPainel?.let { l -> (l.parent as? ViewGroup)?.removeView(l)
                col.addView(l, j++, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(10f); bottomMargin = px(4f) }) }
            col.addView(foto, j, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }
        if (!on) faixa.visibility = View.GONE
        atualizarObd()
    }

    /** Aviso (mensagem, radar, carro) na faixa embaixo do Waze, em vez do cartão por cima dele. */
    private fun mostrarFaixa(msg: JSONObject, m: Mensagens.Msg?) {
        faixa.removeAllViews()
        val app = msg.optString("appNome", "Celular")
        val titulo = msg.optString("titulo")
        val texto = if (Prefs.avisoTexto(this) || msg.optBoolean("falar")) msg.optString("texto") else "Mensagem nova"
        val icone = when { app == "Radar" -> "camera"; app.contains("Vigia") -> "alerta"; else -> "msg" }
        faixa.addView(txt("$titulo: $texto".replace(": :", ":"), 24f, textoClaro).apply {
            maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
            Icones.antes(this, icone, if (icone == "alerta") Estilo.AMBAR else neon)
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        fun bot(t: String, f: () -> Unit) = faixa.addView(txt(t, 22f, neon).apply {
            background = caixa(); gravity = Gravity.CENTER; maxLines = 1
            setPadding(px(14f), px(10f), px(14f), px(10f)); setOnClickListener { f() }
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = px(6f) })
        if (m != null && m.podeResponder) {
            bot("Dirigindo") { Mensagens.responder(m, Mensagens.sugestoes()[0]); faixa.visibility = View.GONE }
            bot("👍") { Mensagens.responder(m, "👍"); faixa.visibility = View.GONE }
        }
        msg.optJSONObject("destino")?.let { j -> bot("Ir") { faixa.visibility = View.GONE; Navegar.abrir(this, Destino.deJson(j)) } }
        bot("✕") { faixa.visibility = View.GONE }
        faixa.visibility = View.VISIBLE
        val minha = faixa.getChildAt(0)
        h.postDelayed({ if (faixa.getChildAt(0) === minha) faixa.visibility = View.GONE }, if (m?.podeResponder == true) 30_000L else 15_000L)
    }

    /** Escolher destino no próprio rádio: digitar ou tocar num recente. */
    private fun escolherDestino() {
        val caixa = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(24f), px(10f), px(24f), 0) }
        val campo = android.widget.EditText(this).apply {
            hint = "Endereço, cidade ou lugar"; tam(30f); setSingleLine()
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_GO
        }
        caixa.addView(campo)
        var dialogo: android.app.AlertDialog? = null
        fun ir(d: Destino) { dialogo?.dismiss(); Navegar.abrir(this, d) }
        campo.setOnEditorActionListener { _, _, _ ->
            val t = campo.text.toString().trim()
            if (t.isBlank()) campo.error = "Digite um endereço, cidade ou lugar" else ir(Destino(t)); true }
        val recentes = Prefs.destinosRecentes(this)
        if (recentes.isNotEmpty()) caixa.addView(txt("Recentes", 22f, textoApagado).apply { setPadding(0, px(16f), 0, px(4f)) })
        for (d in recentes) caixa.addView(txt(d.descricao(), 28f, textoClaro).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            Icones.antes(this, "destino", neon)
            setPadding(0, px(12f), 0, px(12f)); setOnClickListener { ir(d) }
        })
        val b = android.app.AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Para onde?")
            .setView(ScrollView(this).apply { addView(caixa) })
            .setPositiveButton("Ir", null)
            .setNeutralButton("Só abrir o mapa") { _, _ -> Navegar.abrirMapa(this) }
            .setNegativeButton("Cancelar", null)
        dialogo = b.show()
        // Campo vazio: avisa no próprio campo e deixa a janela aberta (antes fechava sem fazer nada).
        dialogo.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val t = campo.text.toString().trim()
            if (t.isBlank()) { campo.error = "Digite um endereço, cidade ou lugar"; campo.requestFocus() } else ir(Destino(t))
        }
    }

    // ================= Mensagens =================
    private val ouvMsgs: () -> Unit = { atualizarMsgs() }

    private fun atualizarMsgs() {
        val n = Mensagens.naoLidas
        tMsgs.text = if (n > 0) "Mensagens ($n)" else "Mensagens"
        tMsgs.setTextColor(if (n > 0) neon else textoClaro)
        tMsgsWaze.text = if (n > 0) "Msgs ($n)" else "Msgs"
        tMsgsWaze.setTextColor(if (n > 0) neon else textoClaro)
        if (painelMsgs.visibility == View.VISIBLE) montarMsgs()
    }

    // ================= Portões (widget do PPA ON) =================
    private val PEDE_LIGAR = 41
    private val PEDE_CONFIGURAR = 42

    override fun onStart() {
        super.onStart()
        try { hostWidget.startListening() } catch (_: Exception) { }
    }

    override fun onStop() {
        super.onStop()
        try { hostWidget.stopListening() } catch (_: Exception) { }
    }

    private fun abrirPpa() {
        val pkg = Portoes.pacotePpa(this)
        val i = pkg?.let { packageManager.getLaunchIntentForPackage(it) }
        if (i != null) Portoes.abrirCheio(this, i)
        else android.widget.Toast.makeText(this, "PPA ON não está instalado neste aparelho", android.widget.Toast.LENGTH_LONG).show()
    }

    private fun abrirPortoes() {
        val id = Prefs.portaoWidget(this)
        val am = android.appwidget.AppWidgetManager.getInstance(this)
        if (id == 0 || am.getAppWidgetInfo(id) == null) { escolherWidget(); return }
        mostrarWidget(id)
        painelPortoes.visibility = View.VISIBLE
    }

    private fun mostrarWidget(id: Int) {
        val am = android.appwidget.AppWidgetManager.getInstance(this)
        val info = am.getAppWidgetInfo(id) ?: return
        areaWidget.removeAllViews()
        val v = hostWidget.createView(applicationContext, id, info)
        // tamanho em dp que o widget vai ocupar (largura da tela x 400 px)
        val d = resources.displayMetrics.density
        val wDp = (resources.displayMetrics.widthPixels / d).toInt() - 80
        val hDp = (px(400f) / d).toInt()
        try { v.updateAppWidgetSize(null, wDp, hDp, wDp, hDp) } catch (_: Exception) { }
        areaWidget.addView(v, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    /** Lista os widgets (os do PPA ON primeiro) para escolher qual vai no painel dos portões. */
    private fun escolherWidget() {
        val am = android.appwidget.AppWidgetManager.getInstance(this)
        val todos = am.installedProviders
        val ppa = Portoes.pacotePpa(this)
        val lista = todos.filter { it.provider.packageName == ppa }.ifEmpty { todos }
            .sortedBy { it.provider.packageName }
        if (lista.isEmpty()) {
            android.widget.Toast.makeText(this, "Nenhum widget encontrado. Instale o PPA ON no rádio.", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        val nomes = lista.map { p ->
            val app = try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(p.provider.packageName, 0)) } catch (_: Exception) { p.provider.packageName }
            "$app: ${p.loadLabel(packageManager)}"
        }.toTypedArray()
        android.app.AlertDialog.Builder(this)
            .setTitle(if (lista.first().provider.packageName == ppa) "Qual widget do PPA ON?" else "PPA ON não achado. Escolha o widget:")
            .setItems(nomes) { _, n -> ligarWidget(lista[n]) }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun ligarWidget(p: android.appwidget.AppWidgetProviderInfo) {
        val am = android.appwidget.AppWidgetManager.getInstance(this)
        val antigo = Prefs.portaoWidget(this)
        val id = hostWidget.allocateAppWidgetId()
        widgetPendente = id
        if (antigo != 0 && antigo != id) try { hostWidget.deleteAppWidgetId(antigo) } catch (_: Exception) { }
        Prefs.setPortaoWidget(this, 0)
        if (am.bindAppWidgetIdIfAllowed(id, p.provider)) configurarWidget(id)
        else {
            // o Android pergunta uma vez se a Central S10 pode mostrar widgets
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(android.appwidget.AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, p.provider), PEDE_LIGAR)
        }
    }

    private fun configurarWidget(id: Int) {
        val info = android.appwidget.AppWidgetManager.getInstance(this).getAppWidgetInfo(id)
        if (info?.configure != null) {
            try { hostWidget.startAppWidgetConfigureActivityForResult(this, id, 0, PEDE_CONFIGURAR, null); return }
            catch (e: Exception) { android.util.Log.w("Inicio", "configurar widget: $e") }
        }
        widgetPronto(id)
    }

    private fun widgetPronto(id: Int) {
        Prefs.setPortaoWidget(this, id)
        widgetPendente = 0
        mostrarWidget(id)
        painelPortoes.visibility = View.VISIBLE
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val id = widgetPendente
        if (id == 0 || (requestCode != PEDE_LIGAR && requestCode != PEDE_CONFIGURAR)) return
        if (resultCode != RESULT_OK) {
            try { hostWidget.deleteAppWidgetId(id) } catch (_: Exception) { }
            widgetPendente = 0
            android.widget.Toast.makeText(this, "Widget não foi colocado", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        if (requestCode == PEDE_LIGAR) configurarWidget(id) else widgetPronto(id)
    }

    private fun abrirMensagens() {
        Mensagens.naoLidas = 0
        painelMsgs.visibility = View.VISIBLE
        atualizarMsgs()
    }

    private val fmtMsg = SimpleDateFormat("HH:mm", Locale("pt", "BR"))

    private fun montarMsgs() {
        listaMsgs.removeAllViews()
        val todas = Mensagens.todas()
        if (todas.isEmpty()) listaMsgs.addView(txt("Nenhuma mensagem ainda. As do WhatsApp aparecem aqui quando o celular está no carro.", 26f, textoApagado))
        if (!Mensagens.celularPerto) listaMsgs.addView(txt("Celular não conectado: respostas só funcionam com ele no carro (Bluetooth) e no Wi-Fi.", 22f, Estilo.AMBAR).apply { setPadding(0, 0, 0, px(10f)); Icones.antes(this, "alerta", Estilo.AMBAR) })
        for (m in todas) {
            val c = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; background = caixa(); setPadding(px(20f), px(14f), px(20f), px(14f))
            }
            c.addView(txt("${fmtMsg.format(Date(m.hora))} · ${m.app} · ${m.titulo}", 22f, neon, true))
            c.addView(txt(m.texto, 28f, textoClaro).apply { setPadding(0, px(6f), 0, px(6f)) })
            if (m.resposta != null) c.addView(txt("↩ ${m.resposta}  ${m.situacao}", 22f, textoApagado))
            val linhaB = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            fun bot(t: String, f: () -> Unit) = linhaB.addView(txt(t, 22f, neon).apply {
                background = caixa(); gravity = Gravity.CENTER; maxLines = 2
                setPadding(px(12f), px(12f), px(12f), px(12f)); setOnClickListener { f() }
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(px(4f), px(6f), px(4f), 0) })
            if (m.podeResponder) for (t in Mensagens.sugestoes().take(3)) bot(t) { Mensagens.responder(m, t) }
            m.destino?.let { d -> bot("Ir para lá") { painelMsgs.visibility = View.GONE; Navegar.abrir(this, d) } }
            if (linhaB.childCount > 0) c.addView(linhaB)
            listaMsgs.addView(c, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = px(12f) })
        }
    }

    companion object {
        /** Diagnóstico pelo PC (/tela3d): telas iniciais vivas e o que cada uma mostra no lugar da S10. */
        val abertas = java.util.Collections.synchronizedSet(HashSet<InicioActivity>())
        fun diagnostico3d(): String = buildString {
            appendLine("telas iniciais abertas: ${abertas.size}")
            appendLine("vistas 3D: criadas=${S10GlView.criadas} na janela=${S10GlView.vivas.size} superfícies=${S10GlView.superficies}")
            for (a in abertas.toList()) {
                appendLine("- ${Integer.toHexString(System.identityHashCode(a))} resumida=${a.estaNaFrente} modoWaze=${a.modoWaze} modo=${Prefs.s10Modo(a)}")
                val f = a.fotoArea ?: continue
                appendLine("  área da S10: ${f.width}x${f.height} em y=${IntArray(2).also { f.getLocationOnScreen(it) }[1]}")
                for (i in 0 until f.childCount) {
                    val v = f.getChildAt(i)
                    val vis = when (v.visibility) { android.view.View.VISIBLE -> "VISÍVEL"; android.view.View.GONE -> "gone"; else -> "invisível" }
                    appendLine("  ${v.javaClass.simpleName}: $vis ${v.width}x${v.height} alpha=${v.alpha}")
                }
            }
        }

        const val EXTRA_PORTAO = "portao"
        /** Quem o Android abre no botão Início: "com.pacote/.Activity" (ResolverActivity = ninguém escolhido). */
        fun inicioPadrao(c: Context): String = try {
            val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            c.packageManager.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.let { "${it.packageName}/${it.name}" } ?: "?"
        } catch (e: Exception) { "erro: ${e.message}" }

        /** Liga a opção "tela inicial" só no rádio (no celular ela fica desligada). */
        fun ajustarLauncher(c: Context) {
            Prefs.ajustarIcone(c)
            val ligar = Prefs.modo(c) == Prefs.MODO_RADIO
            val estado = if (ligar) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            val comp = ComponentName(c, "com.centrals10.app.InicioHome")
            try {
                if (c.packageManager.getComponentEnabledSetting(comp) != estado)
                    c.packageManager.setComponentEnabledSetting(comp, estado, PackageManager.DONT_KILL_APP)
            } catch (_: Exception) {}
        }
    }
}
