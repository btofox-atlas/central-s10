package com.centrals10.app

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Modo escuta: ouve a rede da carroceria (SW-CAN) enquanto a pessoa abre portas, acende luzes etc.
 * Grava tudo com marcas ("pedido: abra a porta…" / "feito: …") para depois descobrir qual mensagem é o quê.
 * SÓ ESCUTA: não manda nada para o carro.
 */
class EscutaActivity : Activity() {
    private val h = Handler(Looper.getMainLooper())
    private var u = 1f
    private val neon = Color.rgb(0, 190, 255)
    private val claro = Color.rgb(230, 238, 245)
    private val apagado = Color.rgb(130, 145, 160)

    private lateinit var tEstado: TextView
    private lateinit var tRede: TextView
    private lateinit var tPasso: TextView
    private lateinit var tVivo: TextView
    private lateinit var bAchar: Button
    private lateinit var bComecar: Button
    private lateinit var bFeito: Button
    private lateinit var bPular: Button
    private lateinit var bParar: Button
    private var passo = -1
    private var livre = false

    // Gravação andando: marca a velocidade do GPS a cada segundo (para achar velocidade/rotação na rede)
    private val gps = object : android.location.LocationListener {
        override fun onLocationChanged(l: android.location.Location) {
            if (livre && Obd.escutando)
                Obd.marcar("gps vel=%.1f rumo=%.0f".format(java.util.Locale.US, if (l.hasSpeed()) l.speed * 3.6f else -1f, l.bearing))
        }
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
        override fun onProviderEnabled(p: String) {}
        override fun onProviderDisabled(p: String) {}
    }
    private fun lm() = getSystemService(LOCATION_SERVICE) as android.location.LocationManager
    private lateinit var bLivre: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val m = resources.displayMetrics
        u = minOf(m.widthPixels / 768f, m.heightPixels / 1024f).coerceAtLeast(0.5f)
        val raiz = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(28), px(24), px(28), px(24))
            setBackgroundColor(Color.rgb(8, 12, 20))
        }
        val topo = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        topo.addView(tv("🎧 Modo escuta", 34f, claro, true), LinearLayout.LayoutParams(0, -2, 1f))
        topo.addView(tv("✕", 34f, neon, false).apply { setPadding(px(16), 0, px(8), 0); setOnClickListener { finish() } })
        raiz.addView(topo)
        raiz.addView(tv("Ouve a rede da carroceria (portas, luzes, pneus) sem mandar nada para o carro. " +
            "Ligue a chave (motor desligado), espere o 🟢 e siga os passos.", 17f, apagado, false).apply { setPadding(0, px(6), 0, px(10)) })
        tEstado = tv("", 18f, claro, false); raiz.addView(tEstado)

        bAchar = botao("1. Achar a rede da carroceria") { acharRede() }
        raiz.addView(bAchar)
        tRede = tv(textoRede(), 15f, apagado, false); raiz.addView(tRede)

        bComecar = botao("2. Começar a gravação guiada") { Escuta.passosAtuais = Escuta.PASSOS; comecar() }
        raiz.addView(bComecar)
        bLivre = botao("3. Gravar andando (pneus)") { comecarLivre() }
        raiz.addView(bLivre)
        raiz.addView(botao("4. Gravar o seletor 4x4 (2H / 4H / 4L)") { Escuta.passosAtuais = Escuta.PASSOS_4X4; comecar() })
        raiz.addView(botao("5. Gravar inclinação (rampas, frear, curva)") { Escuta.passosAtuais = Escuta.PASSOS_INCLINA; comecar() })
        // STP 31 = rede do motor (HS-CAN 500k 11 bits), onde ficam freio ABS/estabilidade. Só ouvindo.
        raiz.addView(botao("6. Gravar inclinação na rede do MOTOR") { Escuta.passosAtuais = Escuta.PASSOS_INCLINA; comecar("31") })
        tPasso = tv("", 30f, Color.rgb(255, 210, 90), true).apply { setPadding(0, px(14), 0, px(14)); gravity = Gravity.CENTER }
        raiz.addView(tPasso)
        val linha = LinearLayout(this)
        bFeito = botao("✓ Feito") { feito() }
        bPular = botao("Pular") { avancar("pulou") }
        bParar = botao("⏹ Parar") { Obd.pararEscuta(); tPasso.text = "Parando…" }
        for (b in listOf(bFeito, bPular, bParar)) linha.addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(px(4), 0, px(4), 0) })
        raiz.addView(linha)
        tVivo = tv("", 16f, claro, false).apply { typeface = Typeface.MONOSPACE; setPadding(0, px(12), 0, 0) }
        raiz.addView(tVivo)
        setContentView(Barras.afastar(ScrollView(this).apply { addView(raiz); setBackgroundColor(Color.rgb(8, 12, 20)) }))
        h.post(tique)
    }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        try { lm().removeUpdates(gps) } catch (_: Exception) {}
        if (Obd.escutando) Obd.pararEscuta()
        super.onDestroy()
    }

    private val tique = object : Runnable {
        override fun run() {
            tEstado.text = (if (Obd.carroResponde) "🟢 " else if (Obd.conectado) "🟡 " else "⚪ ") + Obd.estado
            val gravando = Obd.escutando && passo >= 0
            bFeito.isEnabled = gravando; bPular.isEnabled = gravando; bParar.isEnabled = Obd.escutando
            bAchar.isEnabled = !Obd.escutando; bComecar.isEnabled = !Obd.escutando; bLivre.isEnabled = !Obd.escutando
            if (Obd.escutando && (passo >= 0 || livre)) {
                val mud = Obd.mudaramAgora().take(8)
                tVivo.text = buildString {
                    append("${Obd.qtdQuadros} mensagens · ${Obd.ids.size} IDs\n\n")
                    if (mud.isEmpty()) append("Nada mudou agora.")
                    else { append("Mudou agora:\n"); mud.forEach { (id, i) -> append("$id  ${i.dados}\n") } }
                }
            }
            h.postDelayed(this, 500)
        }
    }

    private fun textoRede(): String {
        val p = Prefs.swcanProto(this)
        return if (p.isEmpty()) "Rede ainda não encontrada." else "Rede da carroceria: protocolo STP $p ✓"
    }

    private fun acharRede() {
        tRede.text = "Procurando… (uns 30 segundos)"
        Obd.descobrirRede({ tRede.text = it }) { melhor, rel ->
            if (melhor != null) Prefs.setSwcanProto(this, melhor)
            tRede.text = (if (melhor != null) "✓ Achei: protocolo STP $melhor\n\n" else "❌ Não passou nada em nenhum protocolo.\n\n") + rel.lines().joinToString("\n") { it.take(90) }
        }
    }

    /** Gravação livre: só ouve, sem passos. Para pegar o que só aparece andando (pressão dos pneus). */
    private fun comecarLivre() {
        val p = Prefs.swcanProto(this).ifEmpty { tRede.text = "Faça o passo 1 primeiro (achar a rede)."; return }
        livre = true
        Obd.iniciarEscuta(p) { msg ->
            livre = false
            try { lm().removeUpdates(gps) } catch (_: Exception) {}
            tPasso.text = "⏹ $msg"
            tVivo.text = "O arquivo fica no rádio (pasta obd). O Claude consegue baixar pelo PC."
        }
        Obd.marcar("gravação livre (andando)")
        try { lm().requestLocationUpdates(android.location.LocationManager.GPS_PROVIDER, 1000L, 0f, gps, Looper.getMainLooper()) }
        catch (e: SecurityException) { Obd.marcar("sem permissão de GPS") } catch (_: Exception) {}
        tPasso.text = "🔴 Gravando…\nDirija uns 10 minutos: arranque, troque as marchas, passe de 60 km/h e pare algumas vezes.\nDeixe esta tela aberta. Ao chegar em casa, toque em ⏹ Parar."
    }

    private fun comecar(rede: String? = null) {
        val p = rede ?: Prefs.swcanProto(this).ifEmpty { tRede.text = "Faça o passo 1 primeiro (achar a rede)."; return }
        passo = 0
        Obd.iniciarEscuta(p) { msg ->
            passo = -1
            tPasso.text = "⏹ $msg"
            tVivo.text = "O arquivo fica no rádio (pasta obd). O Claude consegue baixar pelo PC."
        }
        mostrarPasso()
    }

    private fun mostrarPasso() {
        if (passo >= Escuta.passosAtuais.size) { tPasso.text = "Terminou! Salvando…"; Obd.pararEscuta(); return }
        val p = Escuta.passosAtuais[passo]
        tPasso.text = "${passo + 1}/${Escuta.passosAtuais.size}\n$p"
        Obd.marcar("pedido: $p")
    }

    private fun feito() { avancar("feito") }

    private fun avancar(como: String) {
        if (passo < 0) return
        Obd.marcar("$como: ${Escuta.passosAtuais[passo]}")
        passo++
        mostrarPasso()
    }

    private fun px(v: Int) = (v * u).toInt()
    private fun tv(t: String, sp: Float, cor: Int, negrito: Boolean) = TextView(this).apply {
        text = t; setTextColor(cor); setTextSize(TypedValue.COMPLEX_UNIT_PX, sp * 1.6f * u * Estilo.fonte(context))
        if (negrito) typeface = Typeface.DEFAULT_BOLD
    }
    private fun botao(t: String, acao: () -> Unit) = Button(this).apply {
        text = t; isAllCaps = false; setTextColor(claro); setTextSize(TypedValue.COMPLEX_UNIT_PX, 20f * 1.6f * u * Estilo.fonte(context))
        background = GradientDrawable().apply { setColor(Color.rgb(16, 24, 38)); setStroke(px(2), neon); cornerRadius = px(14).toFloat() }
        setPadding(px(12), px(14), px(12), px(14))
        setOnClickListener { acao() }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, px(8), 0, px(4)) }
    }
}
