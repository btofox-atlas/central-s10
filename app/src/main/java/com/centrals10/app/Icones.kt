package com.centrals10.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.TextView
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Ícones próprios desenhados em Canvas (no lugar dos emojis, que mudam de cor e forma em cada aparelho).
 * Grade 24 x 24, traço 2, pontas e cantos arredondados. Os desenhos vêm do esboço "cores do painel"
 * (caminhos no formato do SVG, lidos por um leitor próprio, sem biblioteca).
 */
object Icones {
    /** Uma parte do ícone: caminho, se é cheio, e a espessura do traço (na grade de 24). */
    class Parte(val path: Path, val cheio: Boolean = false, val traco: Float = 2f)

    private fun p(d: String, cheio: Boolean = false, traco: Float = 2f) = Parte(Svg.path(d), cheio, traco)
    private fun circ(cx: Float, cy: Float, r: Float, cheio: Boolean = false) =
        Parte(Path().apply { addCircle(cx, cy, r, Path.Direction.CW) }, cheio)
    private fun ret(x: Float, y: Float, w: Float, h: Float, rx: Float) =
        Parte(Path().apply { addRoundRect(RectF(x, y, x + w, y + h), rx, rx, Path.Direction.CW) })

    private val nuvem = "M7 18h10a4 4 0 0 0 .6-8A6 6 0 0 0 6 11a3.5 3.5 0 0 0 1 7z"

    val todos: Map<String, List<Parte>> by lazy { mapOf(
        // luzes do painel
        "setaE" to listOf(p("M10 6 4 12l6 6M4 12h16")),
        "setaD" to listOf(p("M14 6l6 6-6 6M20 12H4")),
        "baixo" to listOf(p("M11 6C7 6 5 8.7 5 12s2 6 6 6z"), p("M14 9l6 1.5M14 13l6 1.5M14 17l6 1.5")),
        "alto" to listOf(p("M11 6C7 6 5 8.7 5 12s2 6 6 6z"), p("M14 8h6M14 12h6M14 16h6")),
        "porta" to listOf(p("M6 21V5a2 2 0 0 1 2-2h7l3 4v14z"), p("M14 13h2")),
        "trava" to listOf(ret(5f, 11f, 14f, 10f, 2f), p("M8 11V8a4 4 0 0 1 8 0v3")),
        "re" to listOf(p("M8 20V4h5a4 4 0 0 1 0 8H8M12 12l5 8")),
        "freio" to listOf(circ(12f, 12f, 6.5f), p("M10 15V9h2.2a1.8 1.8 0 0 1 0 3.6H10"), p("M4.5 6.5a10 10 0 0 0 0 11M19.5 6.5a10 10 0 0 1 0 11")),
        "cinto" to listOf(circ(12f, 4.5f, 2f), p("M8 21v-7a4 4 0 0 1 8 0v7M8 9l8 10")),
        "bateria" to listOf(ret(3f, 7f, 18f, 12f, 2f), p("M7 7V5M17 7V5M6.5 13h3M14.5 13h3M16 11.5v3")),
        "temp" to listOf(p("M12 3v11"), circ(12f, 17f, 3f), p("M12 6h3M12 9h3M4 21c1.5-1 3-1 4.5 0s3 1 4.5 0 3-1 4.5 0")),
        "injecao" to listOf(p("M4 10h3l2-3h6v3h3l2 2v5h-2l-1 2H8l-2-3H4z")),
        "diesel" to listOf(p("M5 21V5a2 2 0 0 1 2-2h6a2 2 0 0 1 2 2v16M3 21h14M7 7h6M15 9l3 2v7a1.5 1.5 0 0 0 3 0V8l-3-3")),
        // atalhos
        "destino" to listOf(p("M12 21s-7-6.2-7-11.5A7 7 0 0 1 19 9.5C19 14.8 12 21 12 21z"), circ(12f, 9.5f, 2.5f)),
        "waze" to listOf(p("M3 6l6-2 6 2 6-2v14l-6 2-6-2-6 2z"), p("M9 4v14M15 6v14")),
        "portao" to listOf(p("M3 21V9l9-6 9 6v12"), p("M7 21v-8h10v8M7 17h10")),
        "musica" to listOf(p("M9 18V5l11-2v13"), circ(6.5f, 18f, 2.5f), circ(17.5f, 16f, 2.5f)),
        "obd" to listOf(p("M4 17a8 8 0 1 1 16 0"), p("M12 17l4-5"), p("M7 13l1 .5M12 9v1M17 13l-1 .5")),
        "apps" to listOf(ret(4f, 4f, 6f, 6f, 1.5f), ret(14f, 4f, 6f, 6f, 1.5f), ret(4f, 14f, 6f, 6f, 1.5f), ret(14f, 14f, 6f, 6f, 1.5f)),
        "central" to listOf(p("M3 15v-3l2-4h9l3 4h3l1 3v2H3z"), circ(7f, 17f, 2f), circ(17f, 17f, 2f)),
        "ajustes" to listOf(circ(12f, 12f, 3f), p("M12 2v3M12 19v3M2 12h3M19 12h3M4.9 4.9l2.1 2.1M17 17l2.1 2.1M4.9 19.1 7 17M17 7l2.1-2.1")),
        "casa" to listOf(p("M4 11l8-7 8 7v9H4z"), p("M10 20v-6h4v6")),
        "volMenos" to listOf(p("M3 9h4l5-4v14l-5-4H3z"), p("M15 12h6")),
        "volMais" to listOf(p("M3 9h4l5-4v14l-5-4H3z"), p("M15 12h6M18 9v6")),
        "msg" to listOf(p("M4 5h16v11H9l-5 4z"), p("M8 10h.01M12 10h.01M16 10h.01")),
        // música
        "alea" to listOf(p("M3 7h3c4 0 6 10 10 10h4M3 17h3c1.6 0 2.8-1.6 4-3.5M14 9.5C15.2 8 16.4 7 18 7h2M17 4l3 3-3 3M17 14l3 3-3 3")),
        "ant" to listOf(p("M19 5v14l-10-7z", cheio = true), p("M6 5v14")),
        "prox" to listOf(p("M5 5v14l10-7z", cheio = true), p("M18 5v14")),
        "pausa" to listOf(p("M8 5v14M16 5v14", traco = 3.5f)),
        "play" to listOf(p("M7 4.5v15L19.5 12z", cheio = true)),
        "rep" to listOf(p("M4 11V9a3 3 0 0 1 3-3h12l-3-3M20 13v2a3 3 0 0 1-3 3H5l3 3")),
        "rep1" to listOf(p("M4 11V9a3 3 0 0 1 3-3h12l-3-3M20 13v2a3 3 0 0 1-3 3H5l3 3"), p("M11 10.5l1.5-1v5.5", traco = 1.8f)),
        "cor" to listOf(p("M12 20s-8-4.8-8-10.5A4.5 4.5 0 0 1 12 7a4.5 4.5 0 0 1 8 2.5C20 15.2 12 20 12 20z")),
        "corCheio" to listOf(p("M12 20s-8-4.8-8-10.5A4.5 4.5 0 0 1 12 7a4.5 4.5 0 0 1 8 2.5C20 15.2 12 20 12 20z", cheio = true)),
        "mic" to listOf(ret(9f, 3f, 6f, 11f, 3f), p("M5 11a7 7 0 0 0 14 0M12 18v3")),
        "busca" to listOf(circ(10.5f, 10.5f, 6.5f), p("M15.5 15.5 21 21")),
        "lista" to listOf(p("M8 6h12M8 12h12M8 18h12M4 6h.01M4 12h.01M4 18h.01")),
        // avisos e outros
        "alerta" to listOf(p("M12 3 2 21h20z"), p("M12 10v5M12 18v.5")),
        "zerar" to listOf(p("M4 12a8 8 0 1 0 2.4-5.7"), p("M4 4v4h4")),
        "fechar" to listOf(p("M6 6l12 12M18 6 6 18")),
        "ponto" to listOf(circ(12f, 12f, 5f, cheio = true)),
        "lampada" to listOf(p("M9 18h6M10 21h4M12 3a6 6 0 0 0-4 10.5c.8.8 1 1.5 1 2.5h6c0-1 .2-1.7 1-2.5A6 6 0 0 0 12 3z")),
        "camera" to listOf(p("M4 8h3l2-3h6l2 3h3v11H4z"), circ(12f, 13f, 3.5f)),
        "ok" to listOf(p("M5 12.5 10 17 19 7")),
        "sinal" to listOf(p("M5 19v-3M10 19v-7M15 19V8M20 19V4")),
        "baixar" to listOf(p("M12 4v11M7 10l5 5 5-5M5 20h14")),
        "bluetooth" to listOf(p("M7 7l10 10-5 4V3l5 4-10 10")),
        "info" to listOf(circ(12f, 12f, 9f), p("M12 11v6M12 7.5v.5")),
        "telefone" to listOf(p("M5 4h4l2 5-2.5 1.5a11 11 0 0 0 5 5L15 13l5 2v4a2 2 0 0 1-2 2A16 16 0 0 1 3 6a2 2 0 0 1 2-2")),
        // clima
        "sol" to listOf(circ(12f, 12f, 4f), p("M12 2v2M12 20v2M2 12h2M20 12h2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4")),
        "lua" to listOf(p("M20 14.5A8 8 0 0 1 9.5 4 8 8 0 1 0 20 14.5z")),
        "solNuvem" to listOf(p("M8 3v1.5M3 8h1.5M4.5 4.5l1 1M12.5 5.5a4 4 0 0 0-6.9 3.6"), p("M9 20h8a3.5 3.5 0 0 0 .5-7A5 5 0 0 0 8 13.5 3.3 3.3 0 0 0 9 20z")),
        "nuvem" to listOf(p(nuvem)),
        "chuva" to listOf(p("M7 15h10a4 4 0 0 0 .6-8A6 6 0 0 0 6 8a3.5 3.5 0 0 0 1 7z"), p("M8 18l-1 3M12 18l-1 3M16 18l-1 3")),
        "neve" to listOf(p("M7 15h10a4 4 0 0 0 .6-8A6 6 0 0 0 6 8a3.5 3.5 0 0 0 1 7z"), p("M8 19h.01M12 19h.01M16 19h.01M10 21.5h.01M14 21.5h.01")),
        "raio" to listOf(p("M7 15h10a4 4 0 0 0 .6-8A6 6 0 0 0 6 8a3.5 3.5 0 0 0 1 7z"), p("M12.5 15 10 19h4l-2.5 4")),
        "nevoa" to listOf(p("M4 9h16M3 13h18M5 17h14M8 21h8")),
    ) }

    private val tinta = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }

    /** Desenha o ícone [nome] num quadrado de [tam] px com o canto em (x, y). */
    fun desenhar(c: Canvas, nome: String, x: Float, y: Float, tam: Float, cor: Int) {
        val partes = todos[nome] ?: return
        c.save(); c.translate(x, y); c.scale(tam / 24f, tam / 24f)
        tinta.color = cor
        for (pt in partes) {
            tinta.style = if (pt.cheio) Paint.Style.FILL else Paint.Style.STROKE
            tinta.strokeWidth = pt.traco
            c.drawPath(pt.path, tinta)
        }
        c.restore()
    }

    /** Ícone com o tamanho do texto, antes dele (clima, Vigia, botões com nome). */
    fun antes(tv: TextView, nome: String?, cor: Int, escala: Float = 1.15f) {
        if (nome == null) { tv.setCompoundDrawables(null, null, null, null); return }
        val t = (tv.textSize * escala).toInt()
        val d = IconeDrawable(nome, cor).apply { setBounds(0, 0, t, t) }
        tv.setCompoundDrawables(d, null, null, null)
        tv.compoundDrawablePadding = (tv.textSize * 0.4f).toInt()
    }

    /** Ícone em cima do texto (atalhos). */
    fun emCima(tv: TextView, nome: String, cor: Int, tamPx: Int) {
        val d = IconeDrawable(nome, cor).apply { setBounds(0, 0, tamPx, tamPx) }
        tv.setCompoundDrawables(null, d, null, null)
        tv.compoundDrawablePadding = tamPx / 6
    }
}

/** Drawable com um ícone próprio (encaixa centralizado e quadrado). [fundo] desenha um círculo atrás. */
class IconeDrawable(var nome: String, var cor: Int, var fundo: Int? = null, var margem: Float = 0f) : Drawable() {
    private val pf = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun draw(c: Canvas) {
        val b = bounds
        val lado = min(b.width(), b.height()).toFloat()
        val cx = b.exactCenterX(); val cy = b.exactCenterY()
        fundo?.let { pf.color = it; c.drawCircle(cx, cy, lado / 2, pf) }
        val t = lado * (1f - 2 * margem)
        Icones.desenhar(c, nome, cx - t / 2, cy - t / 2, t, cor)
    }
    override fun setAlpha(a: Int) {}
    override fun setColorFilter(f: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Botão só com ícone (controles de música). */
class BotaoIcone(c: Context, nome: String, cor: Int, fundo: Int? = null, margem: Float = 0.2f) : View(c) {
    private val d = IconeDrawable(nome, cor, fundo, margem)
    var nome: String get() = d.nome; set(v) { d.nome = v; invalidate() }
    var cor: Int get() = d.cor; set(v) { d.cor = v; invalidate() }
    var fundo: Int? get() = d.fundo; set(v) { d.fundo = v; invalidate() }
    init { isClickable = true }
    override fun onDraw(c: Canvas) {
        val lado = min(width, height)
        d.setBounds((width - lado) / 2, (height - lado) / 2, (width + lado) / 2, (height + lado) / 2); d.draw(c)
    }
}

/** Leitor mínimo de caminhos SVG (M L H V C S Q T A Z, absolutos e relativos). */
object Svg {
    fun path(d: String): Path {
        val p = Path()
        val tk = tokens(d)
        var i = 0
        var cmd = 'M'
        var x = 0f; var y = 0f; var sx = 0f; var sy = 0f
        var cx2 = 0f; var cy2 = 0f   // último ponto de controle (para S/T)
        var ultimo = ' '
        fun num(): Float = (tk[i++] as Float)
        while (i < tk.size) {
            val t = tk[i]
            if (t is Char) { cmd = t; i++ ; if (cmd == 'Z' || cmd == 'z') { p.close(); x = sx; y = sy; ultimo = 'Z'; continue } }
            val rel = cmd.isLowerCase()
            when (cmd.uppercaseChar()) {
                'M' -> { x = num() + if (rel) x else 0f; y = num() + if (rel) y else 0f; p.moveTo(x, y); sx = x; sy = y
                    cmd = if (rel) 'l' else 'L' }
                'L' -> { x = num() + if (rel) x else 0f; y = num() + if (rel) y else 0f; p.lineTo(x, y) }
                'H' -> { x = num() + if (rel) x else 0f; p.lineTo(x, y) }
                'V' -> { y = num() + if (rel) y else 0f; p.lineTo(x, y) }
                'C' -> { val ox = if (rel) x else 0f; val oy = if (rel) y else 0f
                    val a = num() + ox; val b = num() + oy; cx2 = num() + ox; cy2 = num() + oy; x = num() + ox; y = num() + oy
                    p.cubicTo(a, b, cx2, cy2, x, y) }
                'S' -> { val ox = if (rel) x else 0f; val oy = if (rel) y else 0f
                    val a = if (ultimo == 'C' || ultimo == 'S') 2 * x - cx2 else x
                    val b = if (ultimo == 'C' || ultimo == 'S') 2 * y - cy2 else y
                    cx2 = num() + ox; cy2 = num() + oy; x = num() + ox; y = num() + oy
                    p.cubicTo(a, b, cx2, cy2, x, y) }
                'Q' -> { val ox = if (rel) x else 0f; val oy = if (rel) y else 0f
                    cx2 = num() + ox; cy2 = num() + oy; x = num() + ox; y = num() + oy; p.quadTo(cx2, cy2, x, y) }
                'T' -> { val ox = if (rel) x else 0f; val oy = if (rel) y else 0f
                    cx2 = if (ultimo == 'Q' || ultimo == 'T') 2 * x - cx2 else x; cy2 = if (ultimo == 'Q' || ultimo == 'T') 2 * y - cy2 else y
                    x = num() + ox; y = num() + oy; p.quadTo(cx2, cy2, x, y) }
                'A' -> { val rx = num(); val ry = num(); val rot = num(); val grande = num() != 0f; val horario = num() != 0f
                    val nx = num() + if (rel) x else 0f; val ny = num() + if (rel) y else 0f
                    arco(p, x, y, rx, ry, rot, grande, horario, nx, ny); x = nx; y = ny }
            }
            ultimo = cmd.uppercaseChar()
        }
        return p
    }

    private fun tokens(d: String): List<Any> {
        val r = ArrayList<Any>()
        var i = 0
        while (i < d.length) {
            val ch = d[i]
            when {
                ch.isLetter() && ch != 'e' && ch != 'E' -> { r += ch; i++ }
                ch == '-' || ch == '.' || ch.isDigit() -> {
                    val ini = i; i++
                    var ponto = ch == '.'
                    while (i < d.length) {
                        val c = d[i]
                        if (c.isDigit()) i++
                        else if (c == '.' && !ponto) { ponto = true; i++ }
                        else break
                    }
                    r += d.substring(ini, i).toFloat()
                }
                else -> i++
            }
        }
        return r
    }

    /** Arco do SVG (forma de ponta a ponta) convertido em curvas cúbicas. */
    private fun arco(p: Path, x1: Float, y1: Float, rx0: Float, ry0: Float, rotGraus: Float, grande: Boolean, horario: Boolean, x2: Float, y2: Float) {
        if (rx0 == 0f || ry0 == 0f) { p.lineTo(x2, y2); return }
        val phi = Math.toRadians(rotGraus.toDouble())
        val cp = cos(phi); val sp = sin(phi)
        val dx = (x1 - x2) / 2.0; val dy = (y1 - y2) / 2.0
        val x1p = cp * dx + sp * dy; val y1p = -sp * dx + cp * dy
        var rx = abs(rx0.toDouble()); var ry = abs(ry0.toDouble())
        val lam = (x1p * x1p) / (rx * rx) + (y1p * y1p) / (ry * ry)
        if (lam > 1) { rx *= sqrt(lam); ry *= sqrt(lam) }
        val num = rx * rx * ry * ry - rx * rx * y1p * y1p - ry * ry * x1p * x1p
        val den = rx * rx * y1p * y1p + ry * ry * x1p * x1p
        var k = sqrt((num / den).coerceAtLeast(0.0))
        if (grande == horario) k = -k
        val cxp = k * rx * y1p / ry; val cyp = -k * ry * x1p / rx
        val cx = cp * cxp - sp * cyp + (x1 + x2) / 2.0
        val cy = sp * cxp + cp * cyp + (y1 + y2) / 2.0
        fun ang(ux: Double, uy: Double, vx: Double, vy: Double): Double {
            val dot = ux * vx + uy * vy; val len = sqrt(ux * ux + uy * uy) * sqrt(vx * vx + vy * vy)
            var a = acos((dot / len).coerceIn(-1.0, 1.0)); if (ux * vy - uy * vx < 0) a = -a; return a
        }
        val t1 = ang(1.0, 0.0, (x1p - cxp) / rx, (y1p - cyp) / ry)
        var dt = ang((x1p - cxp) / rx, (y1p - cyp) / ry, (-x1p - cxp) / rx, (-y1p - cyp) / ry)
        if (!horario && dt > 0) dt -= 2 * PI else if (horario && dt < 0) dt += 2 * PI
        val n = ceil(abs(dt) / (PI / 2)).toInt().coerceAtLeast(1)
        val seg = dt / n
        val alfa = 4.0 / 3.0 * tan(seg / 4)
        var t = t1
        for (s in 0 until n) {
            val c1 = cos(t); val s1 = sin(t); val c2 = cos(t + seg); val s2 = sin(t + seg)
            fun px(ex: Double, ey: Double) = (cp * rx * ex - sp * ry * ey + cx).toFloat()
            fun py(ex: Double, ey: Double) = (sp * rx * ex + cp * ry * ey + cy).toFloat()
            p.cubicTo(px(c1 - alfa * s1, s1 + alfa * c1), py(c1 - alfa * s1, s1 + alfa * c1),
                px(c2 + alfa * s2, s2 - alfa * c2), py(c2 + alfa * s2, s2 - alfa * c2),
                px(c2, s2), py(c2, s2))
            t += seg
        }
    }
}
