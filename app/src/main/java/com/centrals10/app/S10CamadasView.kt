package com.centrals10.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.min

/**
 * A S10 "de foto" feita no ComfyUI: uma imagem base (frente ou trás) e camadas de brilho por cima,
 * acesas conforme a rede da carroceria (Carroceria.estado). Leve: só desenha bitmaps.
 * Posições das camadas na base de 1000x620 (ver luzes.json no Drive, pasta central-s10-visual).
 */
class S10CamadasView(c: Context) : View(c) {

    private class Camada(val bmp: Bitmap, val x: Int, val y: Int) { var alfa = 0f }

    private fun carregar(id: Int): Bitmap =
        BitmapFactory.decodeResource(resources, id, BitmapFactory.Options().apply { inScaled = false })

    private fun cam(id: Int, x: Int, y: Int) = Camada(carregar(id), x, y)

    private val baseFrente = carregar(R.drawable.s10c_base)
    private val baseTras = carregar(R.drawable.s10c_base_tras)

    // frente
    private val farol = cam(R.drawable.s10c_farol, 76, 183)
    private val farolAlto = cam(R.drawable.s10c_farol_alto, 60, 163)
    private val chao = Camada(esmaecerEsquerda(carregar(R.drawable.s10c_brilho_chao)), 0, 456)
    private val setaEsq = cam(R.drawable.s10c_seta_esq, 265, 196)
    private val setaDir = cam(R.drawable.s10c_seta_dir, 70, 218)
    private val portaMot = cam(R.drawable.s10c_destaque_porta_motorista, 640, 5)
    private val portaTrasEsq = cam(R.drawable.s10c_destaque_porta_tras_esq, 763, 8)
    // trás
    private val lanterna = cam(R.drawable.s10c_lanterna_tras, 509, 178)
    private val freio = cam(R.drawable.s10c_freio, 411, 0)
    private val re = cam(R.drawable.s10c_re, 542, 235)
    private val setaEsqTras = cam(R.drawable.s10c_seta_esq_tras, 538, 277)
    private val setaDirTras = cam(R.drawable.s10c_seta_dir_tras, 918, 211)

    private val frente = listOf(chao, farol, farolAlto, setaEsq, setaDir, portaMot, portaTrasEsq)
    private val tras = listOf(lanterna, freio, re, setaEsqTras, setaDirTras)

    private val pinta = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val texto = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val etiqueta = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(200, 120, 20, 16) }
    private val dst = RectF()

    private var ultimoQuadro = 0L
    private var trasAlfa = 0f          // 0 = vista da frente, 1 = de trás
    private var trasAte = 0L           // segura a vista de trás um pouco depois de soltar o freio / tirar a ré
    private var xInicio = 0f

    /** Segurar o dedo troca o jeito de mostrar a S10. */
    var aoSegurar: (() -> Unit)? = null

    /** O reflexo no chão vem cortado reto na esquerda: esmaece os primeiros 30%. */
    private fun esmaecerEsquerda(b: Bitmap): Bitmap {
        val m = b.copy(Bitmap.Config.ARGB_8888, true)
        val w = m.width; val h = m.height; val faixa = (w * 0.3f).toInt().coerceAtLeast(1)
        val linha = IntArray(w)
        for (y in 0 until h) {
            m.getPixels(linha, 0, w, 0, y, w, 1)
            for (x in 0 until faixa) {
                val p = linha[x]; val f = x.toFloat() / faixa
                linha[x] = (((p ushr 24) * f).toInt() shl 24) or (p and 0xFFFFFF)
            }
            m.setPixels(linha, 0, w, 0, y, w, 1)
        }
        return m
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> xInicio = ev.x
            MotionEvent.ACTION_UP -> {
                val parado = abs(ev.x - xInicio) < 12
                if (parado && ev.eventTime - ev.downTime > 800) aoSegurar?.invoke() else if (parado) performClick()
            }
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }

    private fun ir(c: Camada, acesa: Boolean, dt: Float, rapido: Boolean = false) {
        val v = if (rapido) dt * 14f else dt * 5f
        c.alfa = if (acesa) min(1f, c.alfa + v) else maxOf(0f, c.alfa - v)
    }

    override fun onDraw(canvas: Canvas) {
        val agora = System.currentTimeMillis()
        val dt = if (ultimoQuadro == 0L) 0f else ((agora - ultimoQuadro) / 1000f).coerceIn(0f, 0.2f)   // relógio pode voltar ao ligar
        ultimoQuadro = agora

        val e = Carroceria.estado
        val ok = e.conhecido(agora)
        val luzes = ok && e.luzes == true
        val alto = ok && e.farolAlto == true
        val freando = ok && e.freio == true
        val deRe = ok && e.re == true
        val pisca = (agora / 380) % 2 == 0L
        val setaRecente = agora - e.piscaHora < 15_000
        val sE = ok && setaRecente && (e.setaEsq || e.alerta) && pisca
        val sD = ok && setaRecente && (e.setaDir || e.alerta) && pisca
        val pulso = 0.65f + 0.35f * ((kotlin.math.sin(agora / 300.0) + 1) / 2).toFloat()

        ir(farolAlto, alto, dt); ir(farol, luzes && !alto, dt); ir(chao, luzes || alto, dt)
        ir(setaEsq, sE, dt, true); ir(setaDir, sD, dt, true)
        ir(portaMot, ok && e.portas[0] == true, dt); ir(portaTrasEsq, ok && e.portas[2] == true, dt)
        ir(lanterna, luzes || alto, dt); ir(freio, freando, dt, true); ir(re, deRe, dt)
        ir(setaEsqTras, sE, dt, true); ir(setaDirTras, sD, dt, true)

        // ré ou freio: mostra a traseira (fica 4 s depois)
        if (deRe || freando) trasAte = agora + 4000
        val alvo = if (agora < trasAte) 1f else 0f
        trasAlfa += (alvo - trasAlfa).coerceIn(-dt * 2.5f, dt * 2.5f)

        val w = width.toFloat(); val h = height.toFloat()
        if (w < 10 || h < 10) { postInvalidateDelayed(100); return }
        val s = min(w / 1000f, h / 620f)
        val ox = (w - 1000f * s) / 2; val oy = (h - 620f * s) / 2

        fun vista(base: Bitmap, cams: List<Camada>, alfa: Float) {
            if (alfa <= 0.01f) return
            pinta.alpha = (alfa * 255).toInt()
            dst.set(ox, oy, ox + 1000f * s, oy + 620f * s); canvas.drawBitmap(base, null, dst, pinta)
            for (c in cams) {
                var a = c.alfa
                if (c === portaMot || c === portaTrasEsq) a *= pulso
                if (a <= 0.01f) continue
                pinta.alpha = (a * alfa * 255).toInt()
                dst.set(ox + c.x * s, oy + c.y * s, ox + (c.x + c.bmp.width) * s, oy + (c.y + c.bmp.height) * s)
                canvas.drawBitmap(c.bmp, null, dst, pinta)
            }
        }
        vista(baseFrente, frente, 1f - trasAlfa)
        vista(baseTras, tras, trasAlfa)

        // portas do lado do passageiro não aparecem nas vistas: etiqueta
        val lado = mutableListOf<String>()
        if (ok && e.portas[1] == true) lado += "passageiro"
        if (ok && e.portas[3] == true) lado += "traseira dir."
        texto.textSize = h * 0.065f
        if (lado.isNotEmpty()) {
            val t = "Porta aberta: " + lado.joinToString(" e ")
            val tw = texto.measureText(t); val pad = h * 0.025f
            etiqueta.alpha = (pulso * 220).toInt()
            canvas.drawRoundRect(w - tw - pad * 3, pad, w - pad, pad * 3 + texto.textSize, pad, pad, etiqueta)
            canvas.drawText(t, w - tw - pad * 2, pad * 1.8f + texto.textSize, texto)
        }
        if (ok && e.travado != null) canvas.drawText(if (e.travado == true) "🔒" else "🔓", w * 0.03f, h * 0.95f, texto)

        // anima rápido quando algo muda; parado, só confere o estado 4x por segundo
        val mexendo = sE || sD || e.setaEsq || e.setaDir || e.alerta || lado.isNotEmpty() ||
            (ok && (e.portas[0] == true || e.portas[2] == true)) ||
            (frente + tras).any { it.alfa > 0.01f && it.alfa < 0.99f } || (trasAlfa > 0.01f && trasAlfa < 0.99f)
        postInvalidateDelayed(if (mexendo) 40 else 250)
    }
}
