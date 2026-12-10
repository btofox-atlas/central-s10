package com.centrals10.app

import android.content.Context
import android.graphics.Canvas
import android.view.View

/**
 * Fileira de luzes de painel (S10): carroceria à esquerda (setas, luzes, farol alto, porta, trava, ré)
 * e alertas à direita (freio de mão, cinto, bateria, temperatura, injeção, diesel). Ícones próprios (Icones.kt).
 * Como no painel: apagada não aparece; acesa na cor da luz; cada luz sempre no mesmo lugar; setas piscam.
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

    private val d = resources.displayMetrics.density

    private fun luzes(): Pair<List<Pair<String, Int?>>, List<Pair<String, Int?>>> {
        val e = estado
        val pisca = (System.currentTimeMillis() / 400) % 2 == 0L
        fun se(v: Boolean, cor: Int) = if (v) cor else null
        val carroceria = listOf(
            "setaE" to se(e.setaEsq && pisca, Estilo.VERDE),
            "baixo" to se(e.luzes || e.baixo, Estilo.VERDE),
            "alto" to se(e.alto, Estilo.AZUL),
            "porta" to se(e.porta != null, Estilo.VERMELHO),
            "trava" to se(e.travado, Estilo.TEXTO),
            "re" to se(e.re, Estilo.TEXTO),
            "setaD" to se(e.setaDir && pisca, Estilo.VERDE),
        )
        val alertas = listOf(
            "freio" to se(e.freioMao, Estilo.VERMELHO),
            "cinto" to se(e.semCinto, Estilo.VERMELHO),
            "bateria" to se(e.bateria, Estilo.VERMELHO),
            "temp" to se(e.temperatura, Estilo.VERMELHO),
            "injecao" to se(e.injecao, Estilo.AMBAR),
            "diesel" to se(e.combustivel, Estilo.AMBAR),
        )
        return carroceria to alertas
    }

    private fun medidas(w: Float): Pair<Float, Float> {
        val separador = w * 0.03f
        val passo = (w - separador) / 13f
        return passo to minOf(passo * 0.8f, 46 * d)
    }

    override fun onMeasure(w: Int, h: Int) {
        val largura = MeasureSpec.getSize(w)
        val icone = medidas(largura.toFloat()).second
        setMeasuredDimension(largura, (icone * 1.3f).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val (passo, icone) = medidas(w)
        val (a, b) = luzes()
        var x = 0f
        fun desenhar(l: Pair<String, Int?>) {
            l.second?.let { Icones.desenhar(canvas, l.first, x + (passo - icone) / 2, (h - icone) / 2, icone, it) }
            x += passo
        }
        a.forEach { desenhar(it) }
        x += w * 0.03f
        b.forEach { desenhar(it) }
        if (estado.setaEsq || estado.setaDir) postInvalidateDelayed(200)
    }
}
