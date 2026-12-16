package com.centrals10.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.GestureDetector
import android.view.MotionEvent
import kotlin.math.abs

/** Páginas da tela inicial da S10, na ordem do deslizar para a esquerda. */
object Paginas {
    val ORDEM = listOf("inicio", "offroad", "viagem", "pneus")

    private fun classe(nome: String): Class<out Activity>? = when (nome) {
        "offroad" -> OffroadActivity::class.java
        "viagem" -> ViagemActivity::class.java
        "pneus" -> PneusActivity::class.java
        else -> null
    }

    fun abrir(a: Activity, nome: String, animar: Boolean = true) {
        val k = classe(nome) ?: return
        a.startActivity(Intent(a, k))
        if (animar) a.overridePendingTransition(R.anim.entra_direita, R.anim.sai_esquerda) else a.overridePendingTransition(0, 0)
    }

    /** Ao ligar o rádio: abre direto na página em que estava, com as de antes por baixo (deslizar volta uma a uma). */
    fun abrirAte(a: Activity, nome: String) {
        val i = ORDEM.indexOf(nome); if (i <= 0) return
        val lista = (1..i).mapNotNull { classe(ORDEM[it]) }.map { Intent(a, it) }
        if (lista.isEmpty()) return
        a.startActivities(lista.toTypedArray()); a.overridePendingTransition(0, 0)
    }
}

/** Base das páginas 2 em diante: deslizar para a esquerda = próxima, para a direita (ou Voltar) = anterior. */
abstract class PaginaActivity(private val nome: String) : Activity() {
    private var saindoPeloUsuario = false
    private val idx get() = Paginas.ORDEM.indexOf(nome)
    protected fun E(v: Float) = Estilo.dp(this, v)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Prefs.setPaginaInicio(this, nome)
        Barras.aoVoltar(this) { voltar() }
    }

    override fun onResume() { super.onResume(); Prefs.setPaginaInicio(this, nome) }

    fun pontos() = PontosPagina(this, Paginas.ORDEM.size, idx)

    private val gestos by lazy {
        GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                val dx = e2.x - (e1?.x ?: return false); val dy = e2.y - e1.y
                if (abs(dx) < E(90f) || abs(dx) < abs(dy) * 1.5f || abs(vx) < 600) return false
                if (dx > 0) voltar() else proxima()
                return true
            }
        })
    }
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean { gestos.onTouchEvent(ev); return super.dispatchTouchEvent(ev) }

    protected fun proxima() {
        val i = idx + 1
        if (i < Paginas.ORDEM.size) Paginas.abrir(this, Paginas.ORDEM[i])
    }

    protected fun voltar() {
        saindoPeloUsuario = true
        Prefs.setPaginaInicio(this, Paginas.ORDEM[(idx - 1).coerceAtLeast(0)])
        finish(); overridePendingTransition(android.R.anim.slide_in_left, android.R.anim.slide_out_right)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { voltar() }

    override fun onDestroy() {
        // Saiu pelo botão Início do rádio: a próxima vez abre na tela inicial. (Desligar o rádio não passa aqui.)
        if (isFinishing && !saindoPeloUsuario) Prefs.setPaginaInicio(this, "inicio")
        super.onDestroy()
    }
}
