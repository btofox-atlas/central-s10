package com.centrals10.app

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Página 4: pressão dos pneus (TPMS) vinda da rede da carroceria, 103D4040.
 * Bytes (conferidos com o painel em 09/12/2026): b2 = DE, b3 = TE, b4 = DD, b5 = TD, x4 kPa. Os sensores só transmitem andando.
 */
class PneusActivity : PaginaActivity("pneus") {
    private val SEM_SINAL_DD = 220
    private val h = Handler(Looper.getMainLooper())
    private lateinit var vista: PneusView
    private lateinit var tInfo: TextView
    private lateinit var tIdeal: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val raiz = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Estilo.FUNDO)
            setPadding(E(14f), E(10f), E(14f), E(8f)) }
        val cab = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        cab.addView(Estilo.texto(this, "Pneus", 26f, Estilo.TEXTO, true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        cab.addView(pontos(), LinearLayout.LayoutParams(E(80f), E(14f)).apply { marginEnd = E(18f) })
        tIdeal = Estilo.chip(this, "") { escolherIdeal() }.apply { textSize = 17f; setPadding(E(16f), E(10f), E(18f), E(10f)) }
        cab.addView(tIdeal)
        raiz.addView(cab)

        vista = PneusView(this)
        raiz.addView(vista, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = E(8f) })

        tInfo = Estilo.texto(this, "", 18f, Estilo.TEXTO2).apply { gravity = Gravity.CENTER; setPadding(E(8f), E(10f), E(8f), E(4f)) }
        raiz.addView(tInfo)
        raiz.addView(Estilo.texto(this, "Os sensores mandam a pressão só com o carro andando. Âmbar: 3 psi ou mais abaixo do ideal · " +
            "vermelho: 6 psi ou mais abaixo.", 15f, Estilo.APAGADO).apply { gravity = Gravity.CENTER; setPadding(E(8f), E(4f), E(8f), E(6f)) })
        setContentView(Barras.afastar(raiz))
    }

    private fun sp() = getSharedPreferences("pneus", Context.MODE_PRIVATE)
    private fun ideal() = sp().getInt("ideal", 35)

    private fun escolherIdeal() {
        val op = (26..45).toList()
        AlertDialog.Builder(this).setTitle("Pressão ideal (psi)")
            .setItems(op.map { "$it psi" }.toTypedArray()) { _, i -> sp().edit().putInt("ideal", op[i]).apply(); atualizar() }.show()
    }

    private fun atualizar() {
        val agora = System.currentTimeMillis()
        val e = Carroceria.estado
        var kpa = e.pneus; var hora = e.pneusHora
        if (kpa != null) sp().edit().putString("ultimo", kpa.joinToString(",")).putLong("hora", hora).apply()
        else sp().getString("ultimo", null)?.let { s ->
            kpa = s.split(",").mapNotNull { it.toIntOrNull() }.toIntArray().takeIf { it.size == 4 }; hora = sp().getLong("hora", 0L)
        }
        tIdeal.text = "Ideal: ${ideal()} psi"
        val k = kpa
        // ordem da vista: DE, DD, TE, TD
        // 220 kPa (byte 0x37) parado no DD = sensor sem sinal (o painel mostra "--"; visto em 09 e 10/12/2026)
        vista.valores = if (k == null) null else listOf(k[0], k[2], k[1], k[3]).mapIndexed { i, v ->
            if (v <= 0 || v >= 700 || (i == 1 && v == SEM_SINAL_DD)) null else v }
        vista.ideal = ideal()
        vista.invalidate()
        tInfo.text = when {
            k == null -> "Ainda sem leitura. Ande um pouco com o carro."
            else -> {
                val min = ((agora - hora) / 60_000).toInt()
                "Ouvindo os sensores · última leitura: " + when { min < 1 -> "agora"; min < 60 -> "há $min min"; min < 48 * 60 -> "há ${min / 60} h"; else -> "há ${min / 1440} dias" }
            }
        }
    }

    private val ciclo = object : Runnable { override fun run() { Obd.pneusAte = System.currentTimeMillis() + 6000; atualizar(); h.postDelayed(this, 2000) } }
    override fun onResume() { super.onResume(); h.post(ciclo) }
    override fun onPause() { h.removeCallbacksAndMessages(null); Obd.pneusAte = 0; super.onPause() }
}

/** Caminhonete vista de cima (frente para cima) com os 4 pneus coloridos e a pressão ao lado de cada um. */
class PneusView(c: Context) : View(c) {
    var valores: List<Int?>? = null     // kPa: DE, DD, TE, TD (null = sem sinal)
    var ideal = 35
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private fun d(v: Float) = v * resources.displayMetrics.density

    private fun cor(kpa: Int?): Int {
        if (kpa == null) return Estilo.APAGADO
        val dif = kpa / 6.895 - ideal
        return when { dif <= -6 -> Estilo.VERMELHO; dif <= -3 || dif >= 6 -> Estilo.AMBAR; else -> Estilo.AZUL }
    }

    override fun onDraw(cv: Canvas) {
        val w = width.toFloat(); val hh = height.toFloat()
        // carroceria: retângulo arredondado no meio (proporção de caminhonete)
        val ch = hh * 0.86f; val cw = (ch * 0.42f).coerceAtMost(w * 0.34f)
        val cx = w / 2; val top = (hh - ch) / 2
        val corpo = RectF(cx - cw / 2, top, cx + cw / 2, top + ch)
        p.style = Paint.Style.FILL; p.color = Estilo.CARTAO
        cv.drawRoundRect(corpo, cw * 0.28f, cw * 0.28f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = d(2f); p.color = Estilo.LINHA
        cv.drawRoundRect(corpo, cw * 0.28f, cw * 0.28f, p)
        // para-brisa, cabine e caçamba
        val yPara = top + ch * 0.27f; val yTras = top + ch * 0.55f
        cv.drawLine(corpo.left + cw * 0.12f, yPara, corpo.right - cw * 0.12f, yPara, p)
        cv.drawLine(corpo.left + cw * 0.08f, yTras, corpo.right - cw * 0.08f, yTras, p)
        cv.drawRoundRect(RectF(corpo.left + cw * 0.12f, yTras + ch * 0.04f, corpo.right - cw * 0.12f, corpo.bottom - ch * 0.05f), d(8f), d(8f), p)
        t.color = Estilo.APAGADO; t.textSize = d(15f) * Estilo.fonte(context); t.typeface = Typeface.DEFAULT_BOLD
        cv.drawText("FRENTE", cx, top + ch * 0.13f, t)

        // pneus
        val pw = cw * 0.22f; val ph = ch * 0.17f
        val yF = top + ch * 0.19f; val yT = top + ch * 0.79f
        val pos = listOf(corpo.left to yF, corpo.right to yF, corpo.left to yT, corpo.right to yT)
        val nomes = listOf("Dianteiro esq.", "Dianteiro dir.", "Traseiro esq.", "Traseiro dir.")
        val v = valores
        for (i in 0..3) {
            val (x, y) = pos[i]
            val kpa = v?.get(i)
            val corP = if (v == null) Estilo.LINHA else cor(kpa)
            val r = RectF(x - pw / 2, y - ph / 2, x + pw / 2, y + ph / 2)
            p.style = Paint.Style.FILL; p.color = corP
            cv.drawRoundRect(r, pw * 0.3f, pw * 0.3f, p)
            // texto ao lado, para fora do carro
            val esq = i % 2 == 0
            val tx = if (esq) (corpo.left - pw) / 2 else (corpo.right + pw + w) / 2
            t.textAlign = Paint.Align.CENTER
            t.typeface = Typeface.DEFAULT_BOLD; t.textSize = d(64f)
            t.color = if (kpa == null || v == null) Estilo.APAGADO else if (corP == Estilo.AZUL) Estilo.TEXTO else corP
            cv.drawText(if (v == null) "--" else if (kpa == null) "--" else "%.0f".format(kpa / 6.895), tx, y + d(6f), t)
            t.typeface = Typeface.DEFAULT; t.textSize = d(18f) * Estilo.fonte(context); t.color = Estilo.TEXTO2
            val sub = if (v == null) "psi" else if (kpa == null) "sem sinal" else "psi · $kpa kPa"
            cv.drawText(sub, tx, y + d(34f), t)
            t.textSize = d(16f) * Estilo.fonte(context); t.color = Estilo.APAGADO
            cv.drawText(nomes[i], tx, y - d(52f), t)
        }
    }
}
