package com.centrals10.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * A S10 em 3D na tela inicial: portas abrem, luzes acendem e setas piscam conforme o carro
 * (estado vindo da rede da carroceria, Carroceria.estado). Arraste para girar.
 */
class S10View(c: Context) : View(c) {
    private val cena = S10Modelo.Cena().apply { yaw = BASE }
    private val path = Path()
    private val tinta = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL_AND_STROKE; strokeWidth = 1f }
    private val brilho = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD) }
    private val linha = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val sombra = Paint(Paint.ANTI_ALIAS_FLAG)
    private val texto = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.LEFT }

    private var ultimoQuadro = 0L
    private var alvoYaw = BASE
    private var focoAte = 0L          // até quando mostrar o lado de um evento
    private var arrastouAte = 0L      // pessoa girou com o dedo: não mexe sozinho por um tempo
    private var xToque = 0f
    private var xInicio = 0f
    /** Segurar o dedo (sem arrastar) abre a lista de modos. */
    var aoSegurar: (() -> Unit)? = null
    private val portasAntes = arrayOfNulls<Boolean>(4)
    private var reAntes = false; private var freioAntes = false

    companion object {
        const val BASE = -0.75          // frente + lado do motorista
        private const val LADO_DIREITO = -2.35
        private const val TRASEIRA = 2.45
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { xToque = ev.x; xInicio = ev.x; parent?.requestDisallowInterceptTouchEvent(true) }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.x - xToque; xToque = ev.x
                cena.yaw += dx / width * 3.2
                alvoYaw = cena.yaw
                arrastouAte = System.currentTimeMillis() + 12_000
            }
            MotionEvent.ACTION_UP -> {
                val parado = abs(ev.x - xInicio) < 12
                if (parado && ev.eventTime - ev.downTime > 800) aoSegurar?.invoke()
                else if (parado) performClick()
            }
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick(); arrastouAte = 0; return true }

    private fun atualizar(agora: Long, dt: Double) {
        val e = Carroceria.estado
        val conhecido = e.conhecido(agora)
        // portas (anima abrindo/fechando)
        for (i in 0..3) {
            val aberta = conhecido && e.portas[i] == true
            if (conhecido && e.portas[i] != portasAntes[i] && portasAntes[i] != null) {
                alvoYaw = if (i == 1 || i == 3) LADO_DIREITO else BASE; focoAte = agora + 8000
            }
            portasAntes[i] = e.portas[i]
            val alvo = if (aberta) 1.0 else 0.0
            val d = alvo - cena.portas[i]
            cena.portas[i] += d.coerceIn(-dt * 2.2, dt * 2.2)
        }
        cena.luzInterna += ((if (cena.portas.any { it > 0.1 }) 1.0 else 0.0) - cena.luzInterna).coerceIn(-dt * 2, dt * 2)
        cena.lanterna = conhecido && e.luzes == true
        cena.farolAlto = conhecido && e.farolAlto == true
        cena.freio = conhecido && e.freio == true
        cena.re = conhecido && e.re == true
        if ((cena.re && !reAntes) || (cena.freio && !freioAntes && cena.re)) { alvoYaw = TRASEIRA; focoAte = agora + 6000 }
        reAntes = cena.re; freioAntes = cena.freio
        // setas: piscam enquanto ligadas (a rede só avisa quando liga/desliga)
        val pisca = (agora / 380) % 2 == 0L
        val setaRecente = agora - e.piscaHora < 15_000
        cena.setaE = conhecido && setaRecente && (e.setaEsq || e.alerta) && pisca
        cena.setaD = conhecido && setaRecente && (e.setaDir || e.alerta) && pisca
        // câmera: balança devagar mostrando frente e lado; vai para o lado do que aconteceu
        if (agora > arrastouAte) {
            val alvo = if (agora < focoAte) alvoYaw else BASE + 0.35 * sin(agora / 6000.0 * PI)
            var d = alvo - cena.yaw
            while (d > PI) d -= 2 * PI
            while (d < -PI) d += 2 * PI
            cena.yaw += d * (1 - Math.exp(-dt * 2.0))
        }
    }

    override fun onDraw(canvas: Canvas) {
        val agora = System.currentTimeMillis()
        val dt = if (ultimoQuadro == 0L) 0.0 else ((agora - ultimoQuadro) / 1000.0).coerceIn(0.0, 0.2)   // relógio pode voltar ao ligar
        ultimoQuadro = agora
        atualizar(agora, dt)
        val w = width.toFloat(); val h = height.toFloat()
        if (w < 10 || h < 10) { postInvalidateDelayed(50); return }

        // sombra no chão
        sombra.shader = RadialGradient(w / 2, h * 0.80f, w * 0.42f, Color.argb(130, 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        canvas.save(); canvas.scale(1f, 0.22f, w / 2, h * 0.80f); canvas.drawCircle(w / 2, h * 0.80f, w * 0.42f, sombra); canvas.restore()

        val q = S10Modelo.projetar(cena, w, h)
        for (p in q.poligonos) {
            path.reset(); path.moveTo(p.xs[0], p.ys[0])
            for (i in 1 until p.xs.size) path.lineTo(p.xs[i], p.ys[i])
            path.close()
            tinta.color = p.cor
            canvas.drawPath(path, tinta)
            if (p.contorno != 0) { linha.color = p.contorno; linha.strokeWidth = w / 380f; canvas.drawPath(path, linha) }
        }
        for (b in q.brilhos) {
            if (b.raio < 2f) continue
            val r = Color.red(b.cor); val g = Color.green(b.cor); val bl = Color.blue(b.cor)
            brilho.shader = RadialGradient(b.x, b.y, b.raio, Color.argb(170, r, g, bl), Color.argb(0, r, g, bl), Shader.TileMode.CLAMP)
            canvas.drawCircle(b.x, b.y, b.raio, brilho)
        }
        // trava
        val e = Carroceria.estado
        if (e.conhecido(agora) && e.travado != null) {
            texto.textSize = h * 0.075f
            canvas.drawText(if (e.travado == true) "🔒" else "🔓", w * 0.03f, h * 0.95f, texto)
        }
        // ~25 quadros por segundo
        postInvalidateDelayed(40)
    }
}
