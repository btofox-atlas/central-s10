package com.centrals10.app

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView

/**
 * Rádio: botãozinho redondo por cima do Waze. ⤢ amplia o Waze para a tela cheia; ⤡ volta para a janela de cima.
 * Some sozinho quando o Waze fecha. Usa a permissão de sobrepor (a mesma dos cartões de aviso).
 */
object BotaoWaze {
    private val h = Handler(Looper.getMainLooper())
    private var vista: TextView? = null
    private var app: Context? = null

    fun mostrar(c: Context) {
        app = c.applicationContext
        h.removeCallbacks(vigia)
        h.post { colocar(); h.postDelayed(vigia, 3000) }
    }

    fun esconder() {
        h.removeCallbacks(vigia)
        val v = vista ?: return
        vista = null
        try { (v.context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(v) } catch (_: Exception) {}
    }

    /** Confere de tempos em tempos se o Waze ainda está aberto; senão, tira o botão. */
    private val vigia = object : Runnable {
        override fun run() {
            val c = app ?: return
            if (!TelaDividida.navAberto(c)) { esconder(); return }
            colocar()
            h.postDelayed(this, 2000)
        }
    }

    private fun colocar() {
        val c = app ?: return
        if (!Settings.canDrawOverlays(c)) return
        val d = c.resources.displayMetrics.density
        val tam = (64 * d).toInt()
        val wm = c.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val grande = TelaDividida.ampliado
        // janela: lado direito, no meio da altura do Waze; tela cheia: lado direito, no meio da tela
        val y = if (grande) (c.resources.displayMetrics.heightPixels * 0.45).toInt() else TelaDividida.alturaWaze(c) / 2 - tam / 2
        val v = vista
        if (v != null) {
            v.text = if (grande) "⤡" else "⤢"
            val p = v.layoutParams as WindowManager.LayoutParams
            if (p.y != y) { p.y = y; try { wm.updateViewLayout(v, p) } catch (_: Exception) {} }
            return
        }
        val t = TextView(c).apply {
            text = if (grande) "⤡" else "⤢"
            textSize = 30f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(Color.argb(200, 0, 120, 200)); setStroke((2 * d).toInt(), Color.WHITE)
            }
            setOnClickListener {
                if (TelaDividida.ampliado) TelaDividida.diminuir(context) else TelaDividida.ampliar(context)
                h.postDelayed({ colocar() }, 600)
            }
        }
        val p = WindowManager.LayoutParams(tam, tam, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.END
            x = (10 * d).toInt(); this.y = y
        }
        try { wm.addView(t, p); vista = t } catch (_: Exception) { }
    }
}
