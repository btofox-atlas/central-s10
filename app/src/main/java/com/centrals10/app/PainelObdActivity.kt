package com.centrals10.app

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Painel OBD no rádio: mostradores ao vivo, gráfico e leitura dos códigos (só leitura). */
class PainelObdActivity : Activity() {
    private val h = Handler(Looper.getMainLooper())
    private var u = 1f
    private val neon = Color.rgb(0, 190, 255)
    private val claro = Color.rgb(230, 238, 245)
    private val apagado = Color.rgb(130, 145, 160)
    private val cartao = Color.rgb(16, 24, 38)

    /** chave, nome, unidade, casas decimais, mínimo e máximo da barra, limite de alerta (ou null) */
    data class Medida(val chave: String, val nome: String, val unid: String, val casas: Int,
                      val min: Double, val max: Double, val alerta: Double? = null)

    private val medidas = listOf(
        Medida("vel", "Velocidade", "km/h", 0, 0.0, 160.0),
        Medida("rpm", "Rotação", "rpm", 0, 0.0, 4500.0, 4000.0),
        Medida("motor", "Motor", "°C", 0, 40.0, 120.0, 105.0),
        Medida("turbo", "Turbo", "bar", 2, 0.0, 2.0),
        Medida("v", "Bateria", "V", 1, 11.0, 15.0),
        Medida("adm", "Admissão", "°C", 0, 0.0, 80.0, 60.0),
        Medida("carga", "Carga", "%", 0, 0.0, 100.0),
        Medida("pedal", "Acelerador", "%", 0, 0.0, 100.0),
        Medida("comb", "Combustível", "%", 0, 0.0, 100.0),
        Medida("maf", "Ar (MAF)", "g/s", 0, 0.0, 250.0),
        Medida("map", "Pressão no coletor", "kPa", 0, 80.0, 300.0),
    )

    private lateinit var tEstado: TextView
    private lateinit var conteudo: FrameLayout
    private val atualizar = ArrayList<() -> Unit>()
    private var grafico: Medida = medidas[1]

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val m = resources.displayMetrics
        u = minOf(m.widthPixels / 768f, m.heightPixels / 1024f).coerceAtLeast(0.5f)
        val raiz = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(24f), px(20f), px(24f), px(16f))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.rgb(10, 22, 40), Color.rgb(8, 12, 20), Color.rgb(4, 6, 10)))
        }
        val topo = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        topo.addView(txt("Painel OBD", 44f, claro, true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        topo.addView(txt("✕", 52f, neon).apply { setPadding(px(24f), 0, px(8f), 0); setOnClickListener { finish() } })
        raiz.addView(topo)
        tEstado = txt("", 22f, apagado)
        raiz.addView(tEstado)

        val abas = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun aba(t: String, acao: () -> Unit) = abas.addView(txt(t, 22f, claro, true).apply {
            gravity = Gravity.CENTER; setPadding(0, px(14f), 0, px(14f)); background = caixa()
            setOnClickListener { acao() }
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(px(4f), px(12f), px(4f), px(12f)) })
        aba("📊 Painel") { mostrarPainel() }
        aba("📈 Gráfico") { mostrarGrafico() }
        aba("🔍 Códigos") { mostrarCodigos() }
        aba("🛡 Vigia") { mostrarVigia() }
        raiz.addView(abas)

        conteudo = FrameLayout(this)
        raiz.addView(conteudo, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        setContentView(Barras.afastar(raiz))
        when (intent?.getStringExtra("aba")) { "vigia" -> mostrarVigia(); "codigos" -> mostrarCodigos(); else -> mostrarPainel() }
    }

    private val laco = object : Runnable {
        override fun run() {
            tEstado.text = textoEstado()
            atualizar.forEach { it() }
            h.postDelayed(this, 500)
        }
    }

    override fun onResume() { super.onResume(); h.post(laco) }
    override fun onPause() { h.removeCallbacks(laco); super.onPause() }

    private fun textoEstado(): String {
        val ponto = if (Obd.carroResponde) "🟢" else if (Obd.conectado) "🟡" else "⚪"
        return "$ponto ${Obd.estado}" +
            (if (Obd.carroResponde && Obd.protocolo.isNotBlank()) "  ·  protocolo ${Obd.protocolo}" else "") +
            (if (!Obd.carroResponde && Obd.ultimoErro != null) "\nÚltimo erro: ${Obd.ultimoErro}" else "")
    }

    // ================= Painel =================
    private fun mostrarPainel() {
        conteudo.removeAllViews(); atualizar.clear()
        val grade = GridLayout(this).apply { columnCount = 2 }
        for (md in medidas) {
            val c = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; background = caixa()
                setPadding(px(18f), px(12f), px(18f), px(14f))
                setOnClickListener { grafico = md; mostrarGrafico() }
            }
            val valor = txt("--", 56f, claro, true)
            val linha = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM }
            linha.addView(valor)
            linha.addView(txt(" " + md.unid, 24f, apagado).apply { setPadding(0, 0, 0, px(10f)) })
            c.addView(txt(md.nome, 22f, apagado))
            c.addView(linha)
            val barra = Barra(this)
            c.addView(barra, LinearLayout.LayoutParams(MATCH_PARENT, px(10f)).apply { topMargin = px(6f) })
            grade.addView(c, GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply {
                width = 0; setMargins(px(6f), px(6f), px(6f), px(6f))
            })
            atualizar += {
                val v = Obd.valor(md.chave)
                valor.text = if (v == null) "--" else "%.${md.casas}f".format(v)
                val alerta = v != null && md.alerta != null && v >= md.alerta ||
                    md.chave == "v" && v != null && v < 12.0
                valor.setTextColor(if (alerta) Color.rgb(255, 90, 80) else claro)
                barra.fracao = if (v == null) 0f else ((v - md.min) / (md.max - md.min)).toFloat().coerceIn(0f, 1f)
                barra.cor = if (alerta) Color.rgb(255, 90, 80) else neon
                barra.invalidate()
            }
        }
        conteudo.addView(ScrollView(this).apply { addView(grade) })
        conteudo.addView(txt("Toque num quadro para ver o gráfico dele. \"--\" = o carro não informa esse dado.", 18f, apagado).apply {
            gravity = Gravity.CENTER
        }, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
    }

    // ================= Gráfico =================
    private fun mostrarGrafico() {
        conteudo.removeAllViews(); atualizar.clear()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val titulo = txt("", 30f, claro, true)
        col.addView(titulo)
        val g = Grafico(this)
        col.addView(g, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = px(10f) })
        val info = txt("", 22f, apagado)
        col.addView(info)
        val escolha = GridLayout(this).apply { columnCount = 5 }
        for (md in medidas) {
            escolha.addView(txt(md.nome, 18f, claro).apply {
                gravity = Gravity.CENTER; background = caixa(); setPadding(0, px(12f), 0, px(12f)); maxLines = 1
                setOnClickListener { grafico = md }
            }, GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply {
                width = 0; setMargins(px(3f), px(3f), px(3f), px(3f))
            })
        }
        col.addView(escolha)
        conteudo.addView(col)
        atualizar += {
            val md = grafico
            val dados = Obd.hist(md.chave)
            titulo.text = "${md.nome} (${md.unid})"
            g.dados = dados; g.min = md.min.toFloat(); g.max = md.max.toFloat(); g.invalidate()
            info.text = if (dados.isEmpty()) "Ainda sem dados." else
                "Agora %.${md.casas}f · mínimo %.${md.casas}f · máximo %.${md.casas}f  (últimas %d leituras)"
                    .format(dados.last(), dados.min(), dados.max(), dados.size)
        }
    }

    // ================= Códigos =================
    private fun mostrarCodigos() {
        conteudo.removeAllViews(); atualizar.clear()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(txt("Lê os códigos de defeito da central do motor. Só lê: este app não apaga códigos.", 22f, apagado))
        val status = txt("", 24f, claro)
        col.addView(status, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(10f) })
        atualizar += { status.text = textoStatus() }
        val lista = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(txt("🔍  Ler códigos agora", 30f, claro, true).apply {
            gravity = Gravity.CENTER; background = caixa(Color.rgb(14, 40, 64)); setPadding(0, px(22f), 0, px(22f))
            setOnClickListener {
                lista.removeAllViews()
                lista.addView(txt("Lendo…", 24f, claro))
                Obd.lerCodigos { codigos, erro -> mostrarLista(lista, codigos, erro) }
            }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(0, px(12f), 0, px(12f)) })
        col.addView(lista)
        conteudo.addView(ScrollView(this).apply { addView(col) })
    }

    // ================= Vigia =================
    private fun mostrarVigia() {
        conteudo.removeAllViews(); atualizar.clear()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(txt("O vigia observa o carro enquanto você dirige e avisa na tela se algo fugir do normal: " +
            "central do motor parando de responder, tensão estranha ou código novo. Só observa.", 20f, apagado))

        val bateria = txt("", 26f, claro)
        col.addView(txt("BATERIA", 18f, Color.rgb(61, 220, 132), true).apply { setPadding(0, px(18f), 0, px(4f)) })
        col.addView(bateria)

        col.addView(txt("O QUE ACONTECEU", 18f, Color.rgb(61, 220, 132), true).apply { setPadding(0, px(18f), 0, px(4f)) })
        val lista = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(lista)
        col.addView(txt("Limpar a lista", 20f, apagado).apply {
            gravity = Gravity.CENTER; setPadding(0, px(18f), 0, px(18f))
            setOnClickListener { Vigia.limpar(this@PainelObdActivity); preencherEventos(lista) }
        })
        conteudo.addView(ScrollView(this).apply { addView(col) })
        preencherEventos(lista)

        var ultimaQtd = -1
        atualizar += {
            bateria.text = textoBateria()
            val qtd = Vigia.lista(this).size
            if (qtd != ultimaQtd) { ultimaQtd = qtd; preencherEventos(lista) }
        }
    }

    private fun textoBateria(): String {
        val sb = StringBuilder()
        val agora = Obd.valor("v")
        val rpm = Obd.valor("rpm") ?: 0.0
        if (agora != null) sb.append("Agora: %.1f V".format(agora) + when {
            rpm > 500 && agora >= 13.5 -> " (alternador carregando ✔)"
            rpm > 500 -> " (motor ligado, mas carga baixa)"
            else -> ""
        })
        Vigia.repouso?.let { sb.append("\nMotor desligado: %.1f V (%s)".format(it, Vigia.avaliarRepouso(it))) }
        Vigia.partidaMin?.let {
            val quando = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale("pt", "BR")).format(java.util.Date(Vigia.partidaHora))
            sb.append("\nÚltima partida ($quando): caiu até %.1f V (%s)".format(it, Vigia.avaliarPartida(it).first))
        } ?: sb.append("\nPartida: ainda não medida. Ligue a chave, espere o OBD conectar (🟢) e dê a partida.")
        sb.append("\n\nReferência: desligado ≥ 12,5 V é bom. Na partida, acima de 10 V é bom; abaixo de 9,6 V a bateria está fraca.")
        return sb.toString()
    }

    private fun preencherEventos(lista: LinearLayout) {
        lista.removeAllViews()
        val evs = Vigia.lista(this)
        if (evs.isEmpty()) { lista.addView(txt("✅ Nada de estranho registrado.", 24f, Color.rgb(61, 220, 132))); return }
        val fmt = java.text.SimpleDateFormat("dd/MM HH:mm:ss", java.util.Locale("pt", "BR"))
        for (e in evs.take(60)) {
            lista.addView(txt("${if (e.alerta) "⚠️" else "•"} ${fmt.format(java.util.Date(e.hora))}  ${e.texto}", 21f,
                if (e.alerta) Color.rgb(255, 190, 60) else claro).apply { setPadding(0, px(6f), 0, px(6f)) })
        }
    }

    private fun textoStatus(): String {
        if (!Obd.carroResponde) return ""
        val sb = StringBuilder()
        sb.append(when (Obd.luzInjecao) {
            true -> "🔶 A central do motor está mandando a LUZ DE INJEÇÃO ACESA (${Obd.qtdCodigos} código(s))"
            false -> "✅ A central do motor NÃO está pedindo a luz de injeção"
            null -> "A central não informou a luz de injeção"
        })
        Obd.valor("km_limpo")?.let { sb.append("\n• ${"%.0f".format(it)} km desde que os códigos foram apagados") }
        Obd.valor("min_limpo")?.let { sb.append(" (${"%.0f".format(it / 60)} h de motor)") }
        Obd.valor("km_luz")?.let { if (it > 0) sb.append("\n• ${"%.0f".format(it)} km rodados com a luz acesa") }
        sb.append("\n• Turbo lido pelo ${Obd.fonteTurbo}")
        sb.append("\n• O carro informa ${Obd.pidsSuportados.size} tipos de dado")
        return sb.toString()
    }

    private fun mostrarLista(lista: LinearLayout, codigos: List<Obd.Codigo>?, erro: String?) {
        lista.removeAllViews()
        if (codigos == null) { lista.addView(txt("⚠️ " + (erro ?: "Não conseguiu ler"), 24f, claro)); return }
        if (codigos.isEmpty()) {
            lista.addView(txt("✅ Nenhum código na central do motor.", 28f, Color.rgb(61, 220, 132), true))
        }
        for (c in codigos) {
            val cx = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; background = caixa(); setPadding(px(18f), px(14f), px(18f), px(14f))
            }
            val cor = when {
                ObdDescricao.daRede(c.codigo) -> Color.rgb(255, 190, 60)
                ObdDescricao.daAnulacao(c.codigo) -> apagado
                else -> Color.rgb(255, 110, 90)
            }
            cx.addView(txt("${c.codigo}   ·   ${c.modulo}, ${c.tipo}", 30f, cor, true))
            cx.addView(txt(ObdDescricao.descricao(c.codigo), 24f, claro))
            if (ObdDescricao.daAnulacao(c.codigo))
                cx.addView(txt("Ligado ao DPF/EGR: pode ser resto da anulação. O caminho é voltar ao preparador.", 20f, apagado))
            if (ObdDescricao.daRede(c.codigo))
                cx.addView(txt("Comunicação/tensão: pode ter a ver com o painel apagando. Anote a data e o que aconteceu.", 20f, apagado))
            lista.addView(cx, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(8f) })
        }
        lista.addView(txt("\nObs.: os códigos do painel e do BCM ficam em outra rede (SW-CAN) e podem não aparecer aqui.", 20f, apagado))
    }

    // ================= Pecinhas =================
    private fun px(v: Float) = (v * u).toInt()
    private fun txt(t: String, tam: Float, cor: Int, negrito: Boolean = false) = TextView(this).apply {
        text = t; setTextSize(TypedValue.COMPLEX_UNIT_PX, tam * u); setTextColor(cor)
        if (negrito) typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    }
    private fun caixa(cor: Int = cartao) = GradientDrawable().apply {
        setColor(cor); cornerRadius = px(20f).toFloat(); setStroke(px(2f).coerceAtLeast(1), Color.argb(70, 0, 190, 255))
    }

    class Barra(c: Context) : View(c) {
        var fracao = 0f
        var cor = Color.rgb(0, 190, 255)
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(cv: Canvas) {
            val r = height / 2f
            p.color = Color.rgb(30, 40, 55); cv.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, p)
            p.color = cor; cv.drawRoundRect(0f, 0f, width * fracao, height.toFloat(), r, r, p)
        }
    }

    class Grafico(c: Context) : View(c) {
        var dados = FloatArray(0)
        var min = 0f
        var max = 1f
        private val linha = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(0, 190, 255); strokeWidth = 4f; style = Paint.Style.STROKE }
        private val grade = Paint().apply { color = Color.rgb(30, 45, 65); strokeWidth = 1f }
        private val fundo = Paint().apply { color = Color.rgb(12, 18, 30) }
        override fun onDraw(cv: Canvas) {
            cv.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fundo)
            for (i in 1..3) { val y = height * i / 4f; cv.drawLine(0f, y, width.toFloat(), y, grade) }
            if (dados.size < 2) return
            val lo = minOf(min, dados.min()); val hi = maxOf(max, dados.max()).let { if (it - lo < 0.001f) lo + 1f else it }
            val path = Path()
            dados.forEachIndexed { i, v ->
                val x = width * i / (dados.size - 1f)
                val y = height - (v - lo) / (hi - lo) * height
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            cv.drawPath(path, linha)
        }
    }
}
