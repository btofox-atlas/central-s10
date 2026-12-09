package com.centrals10.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import android.widget.ImageView

/**
 * Foto do carro com os faróis acendendo (TR4: a central sabe que a lanterna ligou porque troca o brilho da tela).
 * Pontos dos faróis em frações da imagem (0..1): x, y, raio.
 */
class FotoLuzesView(c: Context, private val farois: List<FloatArray>) : ImageView(c) {
    var aceso = false
        set(v) { if (field != v) { field = v; alvo = if (v) 1f else 0f; invalidate() } }
    private var alvo = 0f
    private var nivel = 0f
    private val tinta = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD) }
    private val pts = FloatArray(2)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val d = drawable ?: return
        // aparece/some suave
        nivel += (alvo - nivel) * 0.25f
        if (kotlin.math.abs(alvo - nivel) > 0.01f) postInvalidateOnAnimation() else nivel = alvo
        if (nivel <= 0.01f) return
        val w = d.intrinsicWidth.toFloat(); val h = d.intrinsicHeight.toFloat()
        val esc = imageMatrix.mapRadius(1f)
        for (f in farois) {
            pts[0] = f[0] * w; pts[1] = f[1] * h
            imageMatrix.mapPoints(pts)
            val x = pts[0] + paddingLeft; val y = pts[1] + paddingTop
            val r = f[2] * w * esc
            val a = (nivel * 255).toInt()
            tinta.shader = RadialGradient(x, y, r,
                intArrayOf(Color.argb(a, 255, 250, 225), Color.argb(a * 2 / 3, 255, 225, 150), Color.argb(0, 255, 200, 100)),
                floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP)
            canvas.drawCircle(x, y, r, tinta)
        }
    }
}
