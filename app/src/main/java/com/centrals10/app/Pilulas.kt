package com.centrals10.app

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.min

/**
 * Rádio: as notificações em "pílula" (projeto de 09/12/2026, esboços em ..\esbocos).
 * Mensagens dos apps do celular, alertas do Vigia e avisos do próprio app. Ficam por cima de tudo
 * (embaixo do Waze no modo Waze). Tocar abre os botões (ou já faz a ação, se só tiver uma);
 * segurar liga/desliga a leitura em voz alta. Perigo não some sozinho.
 */
object Pilulas {
    enum class Nivel { OK, ATENCAO, PERIGO }
    class Acao(val rotulo: String, val principal: Boolean = false, val f: () -> Unit)
    class Aviso(
        val titulo: String, val texto: String,
        val nivel: Nivel = Nivel.OK,
        val icone: String? = null,             // desenho das luzinhas (porta, bateria…); null = foto/inicial
        val foto: Bitmap? = null, val selo: Bitmap? = null,
        val acoes: List<Acao> = emptyList(),
        val fixo: Boolean = nivel == Nivel.PERIGO,
        val grupo: String? = null,             // mesmo grupo = junta na mesma pílula (contador)
        val segundos: Int = 15,
    )

    private val h = Handler(Looper.getMainLooper())
    private var janela: LinearLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private val grupos = HashMap<String, Pilula>()
    /** Tela inicial em modo Waze: devolve a altura do Waze (a pílula vai logo abaixo). */
    @Volatile var topoWaze: (() -> Int?)? = null

    val VERDE = Color.rgb(61, 220, 132); val AMBAR = Color.rgb(245, 184, 61); val VERMELHO = Color.rgb(255, 90, 79)
    private val FUNDO = Color.rgb(43, 49, 56); private val BOTAO = Color.rgb(58, 66, 75)
    private val TEXTO = Color.rgb(236, 239, 242); private val TEXTO2 = Color.rgb(164, 173, 182)
    fun cor(n: Nivel) = when (n) { Nivel.OK -> VERDE; Nivel.ATENCAO -> AMBAR; Nivel.PERIGO -> VERMELHO }

    fun mostrar(c: Context, a: Aviso) = h.post { mostrarJa(c.applicationContext, a) }

    fun fecharTudo(c: Context) = h.post {
        val j = janela ?: return@post
        try { (c.getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(j) } catch (_: Exception) {}
        janela = null; grupos.clear()
    }

    private fun dp(c: Context, v: Float) = (v * c.resources.displayMetrics.density).toInt()

    private fun mostrarJa(c: Context, a: Aviso) {
        if (!Settings.canDrawOverlays(c)) return
        a.grupo?.let { g -> grupos[g]?.let { p -> if (p.isAttachedToWindow) { p.juntar(a); return } } }
        val j = janela ?: criarJanela(c) ?: return
        val p = Pilula(c, a)
        a.grupo?.let { grupos[it] = p }
        j.addView(p, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(c, 10f) })
        while (j.childCount > 3) j.removeViewAt(0)        // no máximo 3 na tela
        posicionar(c)
    }

    private fun criarJanela(c: Context): LinearLayout? {
        val wm = c.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val j = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        @Suppress("DEPRECATION")
        val tipo = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        val dm = c.resources.displayMetrics
        val largura = min((dm.widthPixels * 0.94f).toInt(), dp(c, 620f))
        val p = WindowManager.LayoutParams(largura, WRAP_CONTENT, tipo,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL }
        return try { wm.addView(j, p); janela = j; params = p; j } catch (_: Exception) { null }
    }

    private fun posicionar(c: Context) {
        val j = janela ?: return; val p = params ?: return
        val y = (try { topoWaze?.invoke() } catch (_: Exception) { null })?.let { it + dp(c, 6f) } ?: dp(c, 26f)
        if (p.y != y) { p.y = y; try { (c.getSystemService(Context.WINDOW_SERVICE) as WindowManager).updateViewLayout(j, p) } catch (_: Exception) {} }
    }

    private fun tirar(c: Context, v: View) {
        val j = janela ?: return
        j.removeView(v)
        grupos.entries.removeAll { it.value === v }
        if (j.childCount == 0) fecharTudo(c)
    }

    /** Aviso curtinho (ex.: "🔇 Leitura desligada"). */
    fun info(c: Context, t: String) = mostrar(c, Aviso(t, "", Nivel.OK, icone = "info", segundos = 3, grupo = "info"))

    // ======================= a pílula =======================
    @SuppressLint("ViewConstructor")
    private class Pilula(val c: Context, var a: Aviso) : FrameLayout(c) {
        private fun dp(v: Float) = (v * c.resources.displayMetrics.density).toInt()
        private var qtd = 1
        private val avatar = Avatar(c)
        private val tTitulo = TextView(c).apply { textSize = 20f; setTextColor(TEXTO); typeface = Typeface.DEFAULT_BOLD; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        private val tQtd = TextView(c).apply {
            textSize = 13f; setTextColor(Color.rgb(11, 46, 26)); typeface = Typeface.DEFAULT_BOLD; visibility = GONE
            setPadding(dp(8f), 0, dp(8f), 0); background = GradientDrawable().apply { setColor(VERDE); cornerRadius = dp(10f).toFloat() }
        }
        private val tTexto = TextView(c).apply { textSize = 17f; setTextColor(Color.rgb(211, 217, 222)); maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
        private val botoes = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; visibility = GONE }
        private val canto = TextView(c).apply { textSize = 14f; setTextColor(TEXTO2) }
        private val barra = View(c)
        private var anim: ValueAnimator? = null
        private var aberta = false

        init {
            val fundo = GradientDrawable().apply { setColor(FUNDO); cornerRadius = dp(40f).toFloat() }
            if (a.nivel == Nivel.PERIGO) fundo.setStroke(dp(2f), Color.argb(150, 255, 90, 79))
            background = fundo
            if (Build.VERSION.SDK_INT >= 21) { elevation = dp(8f).toFloat(); clipToOutline = true }
            val linha = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10f), dp(10f), dp(18f), dp(12f)) }
            linha.addView(avatar, LinearLayout.LayoutParams(dp(60f), dp(60f)).apply { rightMargin = dp(14f) })
            val meio = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
            val cima = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            cima.addView(tTitulo, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { weight = 0f; width = WRAP_CONTENT })
            cima.addView(tQtd, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = dp(8f) })
            cima.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f))
            cima.addView(canto)
            meio.addView(cima)
            meio.addView(tTexto)
            meio.addView(HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; addView(botoes) },
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10f) })
            linha.addView(meio, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(linha, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(barra, LayoutParams(MATCH_PARENT, dp(3f), Gravity.BOTTOM).apply { leftMargin = dp(40f); rightMargin = dp(40f) })
            setOnClickListener { tocar() }
            setOnLongClickListener {
                val liga = !Prefs.avisoVoz(c); Prefs.setAvisoVoz(c, liga)
                if (!liga) { Prefs.setMaosLivres(c, false); Voz.calar() }
                info(c, if (liga) "🔊 Leitura ligada" else "🔇 Leitura desligada"); true
            }
            preencher()
        }

        private fun preencher() {
            avatar.a = a; avatar.invalidate()
            tTitulo.text = a.titulo
            tTexto.text = a.texto; tTexto.visibility = if (a.texto.isBlank()) GONE else VISIBLE
            tQtd.text = qtd.toString(); tQtd.visibility = if (qtd > 1) VISIBLE else GONE
            canto.text = if (a.fixo) "✕" else "agora"
            canto.textSize = if (a.fixo) 20f else 14f
            canto.setPadding(dp(8f), 0, 0, 0)
            canto.setOnClickListener(if (a.fixo) View.OnClickListener { fechar() } else null)
            barra.setBackgroundColor(cor(a.nivel))
            botoes.removeAllViews()
            for (ac in a.acoes + Acao("✕") { }) botoes.addView(botao(ac))
            if (aberta) botoes.visibility = VISIBLE
            contar()
        }

        private fun botao(ac: Acao) = TextView(c).apply {
            text = ac.rotulo; textSize = 16f; setTextColor(if (ac.principal) Color.rgb(11, 46, 26) else TEXTO)
            if (ac.principal) typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(16f), dp(10f), dp(16f), dp(10f))
            background = GradientDrawable().apply { setColor(if (ac.principal) VERDE else BOTAO); cornerRadius = dp(22f).toFloat() }
            layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { rightMargin = dp(8f) }
            setOnClickListener { fechar(); try { ac.f() } catch (_: Exception) {} }
        }

        /** Barrinha que diminui; quando acaba, some (perigo e aberta não somem). */
        private fun contar() {
            anim?.cancel()
            if (a.fixo || aberta) { barra.visibility = GONE; return }
            barra.visibility = VISIBLE; barra.pivotX = 0f
            anim = ValueAnimator.ofFloat(1f, 0f).apply {
                duration = a.segundos * 1000L; interpolator = LinearInterpolator()
                addUpdateListener { barra.scaleX = it.animatedValue as Float }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    var cancelado = false
                    override fun onAnimationCancel(x: android.animation.Animator) { cancelado = true }
                    override fun onAnimationEnd(x: android.animation.Animator) { if (!cancelado) fechar() }
                })
                start()
            }
        }

        private fun tocar() {
            if (a.acoes.size == 1 && !aberta) { fechar(); try { a.acoes[0].f() } catch (_: Exception) {}; return }
            aberta = !aberta || a.acoes.isEmpty()
            if (a.acoes.isEmpty()) { fechar(); return }
            botoes.visibility = if (aberta) VISIBLE else GONE
            contar()
        }

        fun juntar(novo: Aviso) { qtd++; a = novo; preencher() }
        fun fechar() { anim?.cancel(); tirar(c, this) }
    }

    /** Foto redonda (ou inicial colorida, ou ícone no círculo da cor do nível) + selo do app. */
    @SuppressLint("ViewConstructor")
    private class Avatar(c: Context) : View(c) {
        var a: Aviso? = null
        private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val path = Path()
        private val desenhos = LuzesPainelView(c)

        override fun onDraw(cv: Canvas) {
            val a = a ?: return
            val r = min(width, height) / 2f; val cx = r; val cy = r
            p.shader = null; p.style = Paint.Style.FILL
            val foto = a.foto
            if (foto != null) {
                p.shader = BitmapShader(foto, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                    val s = 2 * r / min(foto.width, foto.height)
                    setLocalMatrix(Matrix().apply { setScale(s, s); postTranslate(cx - foto.width * s / 2, cy - foto.height * s / 2) })
                }
                cv.drawCircle(cx, cy, r, p); p.shader = null
            } else if (a.icone == null) {
                val tons = intArrayOf(0xFFC0587E.toInt(), 0xFF4F8FD6.toInt(), 0xFF7E9F45.toInt(), 0xFFB8743A.toInt(), 0xFF8A5BC4.toInt(), 0xFF3F9E95.toInt())
                p.color = tons[abs(a.titulo.hashCode()) % tons.size]; cv.drawCircle(cx, cy, r, p)
                p.color = Color.WHITE; p.textSize = r * 0.95f; p.textAlign = Paint.Align.CENTER; p.typeface = Typeface.DEFAULT_BOLD
                cv.drawText(a.titulo.trim().take(1).uppercase(), cx, cy + r * 0.34f, p)
            } else {
                p.color = cor(a.nivel); cv.drawCircle(cx, cy, r, p)
                p.color = Color.rgb(30, 22, 10); p.strokeWidth = 2.2f; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND
                cv.save(); val s = r * 1.15f / 24f
                cv.translate(cx - 12 * s, cy - 12 * s); cv.scale(s, s)
                icone(cv, a.icone); cv.restore()
            }
            a.selo?.let { s ->
                val l = r * 0.95f; val x = width - l + r * 0.08f; val y = height - l + r * 0.08f
                p.color = FUNDO; cv.drawRoundRect(RectF(x - 3, y - 3, x + l + 3, y + l + 3), l * 0.3f, l * 0.3f, p)
                cv.save(); path.reset(); path.addRoundRect(RectF(x, y, x + l, y + l), l * 0.25f, l * 0.25f, Path.Direction.CW)
                cv.clipPath(path); cv.drawBitmap(s, null, RectF(x, y, x + l, y + l), p); cv.restore()
            }
        }

        private fun icone(cv: Canvas, nome: String) {
            val d = desenhos; path.reset()
            when (nome) {
                "porta" -> d.porta(cv, p, path); "bateria" -> d.bateria(cv, p, path); "motor" -> d.motor(cv, p, path)
                "seta" -> d.setaEsq(cv, p, path); "farol" -> d.farolBaixo(cv, p, path); "cadeado" -> d.cadeado(cv, p, path)
                "termometro" -> d.termometro(cv, p, path); "bomba" -> d.bomba(cv, p, path)
                "baixar" -> { path.moveTo(12f, 4f); path.lineTo(12f, 15f); path.moveTo(7f, 10f); path.lineTo(12f, 15f); path.lineTo(17f, 10f); path.moveTo(5f, 20f); path.lineTo(19f, 20f); d.traco(cv, p, path) }
                "ok" -> { p.strokeWidth = 2.8f; path.moveTo(5f, 12.5f); path.lineTo(9.5f, 17f); path.lineTo(19f, 7f); d.traco(cv, p, path) }
                "bluetooth" -> { path.moveTo(7f, 7f); path.lineTo(17f, 17f); path.lineTo(12f, 21f); path.lineTo(12f, 3f); path.lineTo(17f, 7f); path.lineTo(7f, 17f); d.traco(cv, p, path) }
                "radar" -> { path.addRoundRect(RectF(3f, 8f, 17f, 18f), 2f, 2f, Path.Direction.CW); path.addCircle(10f, 13f, 3f, Path.Direction.CW); path.moveTo(17f, 11f); path.lineTo(21f, 9f); path.lineTo(21f, 17f); path.lineTo(17f, 15f); d.traco(cv, p, path) }
                "microfone" -> { path.addRoundRect(RectF(9f, 3f, 15f, 14f), 3f, 3f, Path.Direction.CW); path.moveTo(6f, 11f); path.quadTo(6f, 18f, 12f, 18f); path.quadTo(18f, 18f, 18f, 11f); path.moveTo(12f, 18f); path.lineTo(12f, 21f); d.traco(cv, p, path) }
                else -> { path.addCircle(12f, 12f, 8f, Path.Direction.CW); path.moveTo(12f, 11f); path.lineTo(12f, 16f); d.traco(cv, p, path); cv.drawCircle(12f, 8f, 1.2f, p.apply { style = Paint.Style.FILL }) }
            }
        }
    }
}
