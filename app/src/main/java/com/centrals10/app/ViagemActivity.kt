package com.centrals10.app

import android.app.AlertDialog
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Página 3: viagem. Trajeto atual (desde a partida), acumulado (desde que zerou) e tanque. */
class ViagemActivity : PaginaActivity("viagem") {
    private val h = Handler(Looper.getMainLooper())
    private lateinit var vAtual: List<TextView>
    private lateinit var vAcum: List<TextView>
    private lateinit var tDesde: TextView
    private lateinit var tInicioAtual: TextView
    private lateinit var tTanque: TextView
    private lateinit var barra: BarraTanque
    private lateinit var tAutonomia: TextView
    private lateinit var tOdo: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val raiz = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Estilo.FUNDO)
            setPadding(E(14f), E(10f), E(14f), E(8f)) }

        val cab = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        cab.addView(Estilo.texto(this, "Viagem", 26f, Estilo.TEXTO, true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        cab.addView(pontos(), LinearLayout.LayoutParams(E(80f), E(14f)).apply { marginEnd = E(18f) })
        cab.addView(Estilo.chip(this, "Zerar") { perguntarZerar() }.apply {
            textSize = 17f; Icones.antes(this, "zerar", Estilo.TEXTO); setPadding(E(16f), E(10f), E(18f), E(10f))
        })
        raiz.addView(cab)

        // Trajeto atual: 6 números grandes
        val c1 = cartao()
        val t1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        t1.addView(titulo("ESTE TRAJETO"), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        tInicioAtual = Estilo.texto(this, "", 15f, Estilo.TEXTO2); t1.addView(tInicioAtual)
        c1.addView(t1)
        vAtual = grade(c1, listOf("Distância", "Tempo andando", "Média", "Máxima", "Consumo", "Diesel gasto"), 3, 40f)
        raiz.addView(c1, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = E(10f) })

        // Acumulado
        val c2 = cartao()
        val t2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        t2.addView(titulo("DESDE QUE ZEROU"), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        tDesde = Estilo.texto(this, "", 15f, Estilo.TEXTO2); t2.addView(tDesde)
        c2.addView(t2)
        vAcum = grade(c2, listOf("Distância", "Tempo andando", "Média", "Consumo", "Diesel gasto", "Motor parado ligado"), 3, 30f)
        raiz.addView(c2, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = E(10f) })

        // Tanque
        val c3 = cartao()
        val t3 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        t3.addView(titulo("TANQUE"), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        tOdo = Estilo.texto(this, "", 17f, Estilo.TEXTO2); t3.addView(tOdo)
        c3.addView(t3)
        val lt = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        tTanque = Estilo.texto(this, "--", 34f, Estilo.TEXTO, true)
        lt.addView(tTanque, LinearLayout.LayoutParams(E(150f), WRAP_CONTENT))
        barra = BarraTanque(this)
        lt.addView(barra, LinearLayout.LayoutParams(0, E(22f), 1f))
        c3.addView(lt, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = E(6f) })
        tAutonomia = Estilo.texto(this, "", 18f, Estilo.TEXTO2).apply { setPadding(0, E(8f), 0, 0) }
        c3.addView(tAutonomia)
        raiz.addView(c3, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = E(10f) })

        raiz.addView(Estilo.texto(this, "Consumo calculado pelo nível do tanque (o carro não informa o consumo): é aproximado e só aparece " +
            "depois de uns 2 litros gastos. Distância pelo GPS.", 15f, Estilo.APAGADO).apply {
            setPadding(E(6f), E(12f), E(6f), 0); gravity = Gravity.CENTER })

        setContentView(Barras.afastar(raiz))
    }

    private fun cartao() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; background = Estilo.fundoCartao(this@ViagemActivity, Estilo.CARTAO, 20f)
        setPadding(E(16f), E(12f), E(16f), E(14f))
    }
    private fun titulo(t: String) = Estilo.texto(this, t, Estilo.T_CORPO, Estilo.TEXTO2, true)

    /** Grade de colunas: número grande em cima, nome embaixo. Devolve os campos de número. */
    private fun grade(pai: LinearLayout, nomes: List<String>, colunas: Int, tam: Float): List<TextView> {
        val g = GridLayout(this).apply { columnCount = colunas }
        val campos = nomes.map { n ->
            val cel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, E(10f), 0, E(4f)) }
            val v = Estilo.texto(this, "--", tam, Estilo.TEXTO, true).apply { gravity = Gravity.CENTER; maxLines = 1 }
            cel.addView(v); cel.addView(Estilo.texto(this, n, 15f, Estilo.TEXTO2).apply { gravity = Gravity.CENTER; maxLines = 1 })
            g.addView(cel, GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply { width = 0 })
            v
        }
        pai.addView(g, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        return campos
    }

    /** "123,4 km": número normal, unidade menor e cinza. */
    private fun num(n: String, un: String): CharSequence {
        if (n == "--") return n
        val sb = SpannableStringBuilder(n)
        val i = sb.length
        sb.append(" ").append(un)
        sb.setSpan(AbsoluteSizeSpan(E(17f)), i, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(ForegroundColorSpan(Estilo.TEXTO2), i, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return sb
    }
    private fun km(v: Double) = num(if (v < 100) Estilo.f("%.1f", v) else "%.0f".format(v), "km")
    private fun tempo(s: Double): CharSequence {
        val m = (s / 60).toInt()
        return if (m < 60) num("$m", "min") else num("${m / 60}h%02d".format(m % 60), "")
    }
    private fun vel(v: Double?) = if (v == null || v <= 0) "--" else num("%.0f".format(v), "km/h")
    private fun kml(v: Double?) = if (v == null) "--" else num(Estilo.f("%.1f", v), "km/l")
    private fun litros(v: Double) = if (v < 0.5) "--" else num(Estilo.f("%.1f", v), "L")

    private fun atualizar() {
        val a = Viagem.atual; val z = Viagem.acumulado
        vAtual[0].text = km(a.km); vAtual[1].text = tempo(a.sAndando); vAtual[2].text = vel(a.media)
        vAtual[3].text = vel(a.velMax); vAtual[4].text = kml(a.kmPorLitro); vAtual[5].text = litros(a.litros)
        vAcum[0].text = km(z.km); vAcum[1].text = tempo(z.sAndando); vAcum[2].text = vel(z.media)
        vAcum[3].text = kml(z.kmPorLitro); vAcum[4].text = litros(z.litros); vAcum[5].text = tempo(z.sLigadoParado)
        val fmt = SimpleDateFormat("d/M HH:mm", Locale("pt", "BR"))
        tInicioAtual.text = if (a.inicio > 0) "desde " + fmt.format(Date(a.inicio)) else ""
        tDesde.text = if (z.inicio > 0) "desde " + fmt.format(Date(z.inicio)) else ""
        val odo = Carroceria.estado.odometro ?: getSharedPreferences("viagem", MODE_PRIVATE).getFloat("odo", 0f).toDouble().takeIf { it > 0 }
        Carroceria.estado.odometro?.let { getSharedPreferences("viagem", MODE_PRIVATE).edit().putFloat("odo", it.toFloat()).apply() }
        tOdo.text = if (odo == null) "" else "Hodômetro " + "%,.0f".format(Locale("pt", "BR"), odo) + " km"
        val n = Viagem.nivelTanque ?: Obd.valor("comb")
        if (n == null) { tTanque.text = "--"; barra.nivel = -1f; tAutonomia.text = "Sem leitura do tanque (OBD desligado)" }
        else {
            tTanque.text = num("%.0f".format(n), "%")
            barra.nivel = (n / 100).toFloat()
            val l = n * Viagem.TANQUE_L / 100
            val kml = z.kmPorLitro ?: a.kmPorLitro
            tAutonomia.text = "≈ %.0f litros no tanque".format(l) + (if (kml != null) " · dá uns %.0f km".format(l * kml) else "")
            tTanque.setTextColor(if (n < 15) Estilo.AMBAR else Estilo.TEXTO)
        }
    }

    private fun perguntarZerar() {
        AlertDialog.Builder(this).setTitle("Zerar")
            .setItems(arrayOf("Zerar o acumulado (desde que zerou)", "Começar um trajeto novo agora", "Cancelar")) { _, i ->
                when (i) { 0 -> Viagem.zerarAcumulado(); 1 -> Viagem.zerarAtual() }
                atualizar()
            }.show()
    }

    private val ciclo = object : Runnable { override fun run() { atualizar(); h.postDelayed(this, 1000) } }
    override fun onResume() { super.onResume(); h.post(ciclo) }
    override fun onPause() { h.removeCallbacksAndMessages(null); super.onPause() }
}

/** Barra do tanque: trilho LINHA, nível AZUL (âmbar abaixo de 15 %). */
class BarraTanque(c: android.content.Context) : android.view.View(c) {
    var nivel = -1f; set(v) { field = v; invalidate() }
    private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(cv: android.graphics.Canvas) {
        val r = height / 2f
        p.color = Estilo.LINHA; cv.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, p)
        if (nivel < 0) return
        p.color = if (nivel < 0.15f) Estilo.AMBAR else Estilo.AZUL
        cv.drawRoundRect(0f, 0f, (width * nivel.coerceIn(0f, 1f)).coerceAtLeast(height.toFloat()), height.toFloat(), r, r, p)
    }
}
