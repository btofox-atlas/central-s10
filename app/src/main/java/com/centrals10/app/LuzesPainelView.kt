package com.centrals10.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View

/**
 * Fileira de luzes de painel (S10): carroceria à esquerda (setas, luzes, farol alto, porta, trava, ré)
 * e alertas à direita (bateria, temperatura, injeção, combustível). Desenhos próprios, no estilo dos símbolos ISO.
 * Desligada = cinza quase apagado; ligada = cor da luz. Setas piscam.
 */
class LuzesPainelView(c: Context) : View(c) {

    class Estado(
        val setaEsq: Boolean = false, val setaDir: Boolean = false, val luzes: Boolean = false, val alto: Boolean = false,
        val porta: Int? = null, val travado: Boolean = false, val re: Boolean = false,
        val baixo: Boolean = false, val freioMao: Boolean = false, val semCinto: Boolean = false,
        val bateria: Boolean = false, val temperatura: Boolean = false, val injecao: Boolean = false, val combustivel: Boolean = false,
    )

    var estado = Estado()
        set(v) { field = v; invalidate() }

    private val apagado = Color.rgb(46, 54, 62)
    private val verde = Color.rgb(61, 220, 132)
    private val azul = Color.rgb(79, 179, 255)
    private val vermelho = Color.rgb(255, 90, 79)
    private val ambar = Color.rgb(245, 184, 61)
    private val branco = Color.rgb(235, 240, 245)
    private val rotuloCor = Color.rgb(120, 132, 145)
    private val nomesPorta = listOf("Motorista", "Passageiro", "Tras. esq.", "Tras. dir.")

    private val tinta = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val texto = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val fundo = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(22, 27, 33) }
    private val p = Path()

    private class Luz(val nome: String, val cor: Int, val desenho: (Canvas, Paint, Path) -> Unit)

    private fun luzes(): Pair<List<Pair<Luz, Boolean>>, List<Pair<Luz, Boolean>>> {
        val e = estado
        val pisca = (System.currentTimeMillis() / 400) % 2 == 0L
        val carroceria = listOf(
            Luz("Seta", verde, ::setaEsq) to (e.setaEsq && pisca),
            Luz(if (e.baixo) "Baixo" else if (e.luzes) "Lanterna" else "Luzes", verde, ::farolBaixo) to (e.luzes || e.baixo),
            Luz("Alto", azul, ::farolAlto) to e.alto,
            Luz(e.porta?.let { nomesPorta.getOrNull(it) } ?: "Porta", vermelho, ::porta) to (e.porta != null),
            Luz("Trava", branco, ::cadeado) to e.travado,
            Luz("Ré", branco, ::letraR) to e.re,
            Luz("Seta", verde, ::setaDir) to (e.setaDir && pisca),
        )
        val alertas = listOf(
            Luz("Freio", vermelho, ::freioMao) to e.freioMao,
            Luz("Cinto", vermelho, ::cinto) to e.semCinto,
            Luz("Bateria", vermelho, ::bateria) to e.bateria,
            Luz("Motor", vermelho, ::termometro) to e.temperatura,
            Luz("Injeção", ambar, ::motor) to e.injecao,
            Luz("Diesel", ambar, ::bomba) to e.combustivel,
        )
        return carroceria to alertas
    }

    override fun onMeasure(w: Int, h: Int) {
        val largura = MeasureSpec.getSize(w)
        setMeasuredDimension(largura, (largura * 0.13f).toInt().coerceAtLeast(60))
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        canvas.drawRoundRect(RectF(0f, 0f, w, h), h * 0.2f, h * 0.2f, fundo)
        val (a, b) = luzes()
        val total = a.size + b.size
        val separador = w * 0.03f
        val passo = (w - separador - w * 0.02f) / total
        val icone = minOf(passo * 0.62f, h * 0.52f)
        texto.textSize = h * 0.17f
        var x = w * 0.01f
        fun desenhar(l: Luz, aceso: Boolean) {
            val cx = x + passo / 2
            canvas.save()
            canvas.translate(cx - icone / 2, h * 0.1f)
            canvas.scale(icone / 24f, icone / 24f)
            tinta.color = if (aceso) l.cor else apagado
            tinta.strokeWidth = 2f
            l.desenho(canvas, tinta, p)
            canvas.restore()
            texto.color = if (aceso) l.cor else rotuloCor
            canvas.drawText(l.nome, cx, h * 0.88f, texto)
            x += passo
        }
        a.forEach { desenhar(it.first, it.second) }
        tinta.color = Color.rgb(42, 50, 58); tinta.strokeWidth = 2f; tinta.style = Paint.Style.STROKE
        canvas.drawLine(x + separador / 2, h * 0.15f, x + separador / 2, h * 0.85f, tinta)
        x += separador
        b.forEach { desenhar(it.first, it.second) }
        if (estado.setaEsq || estado.setaDir) postInvalidateDelayed(200)
    }

    // ---------- Desenhos (grade 24 x 24) ----------
    private fun traco(c: Canvas, t: Paint, p: Path) { t.style = Paint.Style.STROKE; c.drawPath(p, t) }
    private fun cheio(c: Canvas, t: Paint, p: Path) { t.style = Paint.Style.FILL; c.drawPath(p, t) }

    private fun setaEsq(c: Canvas, t: Paint, p: Path) {
        p.reset(); p.moveTo(3f, 12f); p.lineTo(11f, 5f); p.lineTo(11f, 9f); p.lineTo(20f, 9f); p.lineTo(20f, 15f)
        p.lineTo(11f, 15f); p.lineTo(11f, 19f); p.close(); cheio(c, t, p)
    }
    private fun setaDir(c: Canvas, t: Paint, p: Path) {
        p.reset(); p.moveTo(21f, 12f); p.lineTo(13f, 5f); p.lineTo(13f, 9f); p.lineTo(4f, 9f); p.lineTo(4f, 15f)
        p.lineTo(13f, 15f); p.lineTo(13f, 19f); p.close(); cheio(c, t, p)
    }
    private fun lampada(p: Path) {
        p.moveTo(14f, 5f); p.cubicTo(21f, 5f, 21f, 19f, 14f, 19f); p.cubicTo(12.5f, 19f, 12.5f, 5f, 14f, 5f); p.close()
    }
    private fun farolBaixo(c: Canvas, t: Paint, p: Path) {
        p.reset(); lampada(p)
        p.moveTo(10f, 8f); p.lineTo(4f, 10f); p.moveTo(10f, 12f); p.lineTo(4f, 14f); p.moveTo(10f, 16f); p.lineTo(4f, 18f)
        traco(c, t, p)
    }
    private fun farolAlto(c: Canvas, t: Paint, p: Path) {
        p.reset(); lampada(p)
        p.moveTo(10f, 7f); p.lineTo(3f, 7f); p.moveTo(10f, 12f); p.lineTo(3f, 12f); p.moveTo(10f, 17f); p.lineTo(3f, 17f)
        traco(c, t, p)
    }
    private fun porta(c: Canvas, t: Paint, p: Path) {
        p.reset(); p.addRoundRect(RectF(8f, 3f, 17f, 21f), 3f, 3f, Path.Direction.CW)
        p.moveTo(8f, 9f); p.lineTo(3f, 12.5f); p.moveTo(10f, 7f); p.lineTo(15f, 7f)
        traco(c, t, p)
    }
    private fun cadeado(c: Canvas, t: Paint, p: Path) {
        p.reset(); p.addRoundRect(RectF(5f, 11f, 19f, 21f), 2f, 2f, Path.Direction.CW)
        p.moveTo(8f, 11f); p.lineTo(8f, 7f); p.arcTo(RectF(8f, 3f, 16f, 11f), 180f, 180f); p.lineTo(16f, 11f)
        traco(c, t, p)
    }
    private fun letraR(c: Canvas, t: Paint, p: Path) {
        val s = t.style; t.style = Paint.Style.FILL
        val tt = Paint(t).apply { textSize = 19f; textAlign = Paint.Align.CENTER; isFakeBoldText = true }
        c.drawText("R", 12f, 19f, tt); t.style = s
    }
    private fun freioMao(c: Canvas, t: Paint, p: Path) {
        p.reset(); p.addCircle(12f, 12f, 6.5f, Path.Direction.CW)
        p.addArc(RectF(2.5f, 4f, 10f, 20f), 120f, 120f); p.addArc(RectF(14f, 4f, 21.5f, 20f), -60f, 120f)
        traco(c, t, p)
        val tt = Paint(t).apply { style = Paint.Style.FILL; textSize = 9f; textAlign = Paint.Align.CENTER; isFakeBoldText = true }
        c.drawText("P", 12f, 15.2f, tt)
    }
    private fun cinto(c: Canvas, t: Paint, p: Path) {
        p.reset(); p.addCircle(10f, 4.5f, 2.2f, Path.Direction.CW)
        p.moveTo(7f, 21f); p.lineTo(7f, 12f); p.quadTo(7f, 8.5f, 10f, 8.5f); p.quadTo(13f, 8.5f, 13f, 12f); p.lineTo(13f, 15f); p.lineTo(17f, 15f); p.lineTo(17f, 21f)
        p.moveTo(14.5f, 8f); p.lineTo(6.5f, 17.5f)
        traco(c, t, p)
    }
    private fun bateria(c: Canvas, t: Paint, p: Path) {
        p.reset(); p.addRoundRect(RectF(3f, 7f, 21f, 19f), 1.5f, 1.5f, Path.Direction.CW)
        p.moveTo(7f, 7f); p.lineTo(7f, 5f); p.moveTo(17f, 7f); p.lineTo(17f, 5f)
        p.moveTo(6.5f, 13f); p.lineTo(10f, 13f); p.moveTo(14f, 13f); p.lineTo(17.5f, 13f); p.moveTo(15.75f, 11.25f); p.lineTo(15.75f, 14.75f)
        traco(c, t, p)
    }
    private fun termometro(c: Canvas, t: Paint, p: Path) {
        p.reset(); p.moveTo(12f, 3f); p.lineTo(12f, 14f); p.addCircle(12f, 16.5f, 2.5f, Path.Direction.CW)
        p.moveTo(12f, 6f); p.lineTo(15f, 6f); p.moveTo(12f, 9f); p.lineTo(15f, 9f)
        p.moveTo(3f, 21f); var x = 3f
        repeat(4) { p.quadTo(x + 1.125f, 19.5f, x + 2.25f, 21f); p.quadTo(x + 3.375f, 22.5f, x + 4.5f, 21f); x += 4.5f }
        traco(c, t, p)
    }
    private fun motor(c: Canvas, t: Paint, p: Path) {
        p.reset(); p.moveTo(5f, 9f); p.lineTo(8f, 9f); p.lineTo(8f, 7f); p.lineTo(14f, 7f); p.lineTo(14f, 9f); p.lineTo(17f, 9f)
        p.lineTo(19f, 11f); p.lineTo(21f, 11f); p.lineTo(21f, 16f); p.lineTo(19f, 16f); p.lineTo(17f, 18f); p.lineTo(8f, 18f)
        p.lineTo(5f, 15f); p.close(); p.moveTo(3f, 10f); p.lineTo(3f, 15f)
        traco(c, t, p)
    }
    private fun bomba(c: Canvas, t: Paint, p: Path) {
        p.reset(); p.addRoundRect(RectF(4f, 4f, 14f, 21f), 1f, 1f, Path.Direction.CW)
        p.addRect(RectF(6.5f, 7f, 11.5f, 11f), Path.Direction.CW)
        p.moveTo(14f, 9f); p.lineTo(17f, 9f); p.lineTo(17f, 17f); p.quadTo(18.5f, 19f, 20f, 17f); p.lineTo(20f, 8f); p.lineTo(18f, 6f)
        traco(c, t, p)
    }
}
