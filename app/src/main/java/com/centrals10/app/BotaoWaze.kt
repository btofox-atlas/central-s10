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
 * Rádio: botão "Diminuir" por cima do Waze quando ele está em tela cheia (volta para a janela de cima).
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
            if (!TelaDividida.ampliado || !TelaDividida.navAberto(c)) { esconder(); return }
            colocar()
            h.postDelayed(this, 2000)
        }
    }

    private fun colocar() {
        val c = app ?: return
        if (!Settings.canDrawOverlays(c) || !TelaDividida.ampliado) { esconder(); return }
        if (vista != null) return
        val d = c.resources.displayMetrics.density
        val wm = c.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val t = TextView(c).apply {
            text = "⇲ Diminuir"
            textSize = 20f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setPadding((18 * d).toInt(), (12 * d).toInt(), (18 * d).toInt(), (12 * d).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 30 * d; setColor(Color.argb(215, 0, 110, 190)); setStroke((2 * d).toInt(), Color.WHITE)
            }
            setOnClickListener { esconder(); TelaDividida.diminuir(context) }
        }
        // lado direito, no meio da tela (no Waze em tela cheia essa parte costuma ficar livre)
        val p = WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            x = (8 * d).toInt()
        }
        try { wm.addView(t, p); vista = t } catch (_: Exception) { }
    }
}
