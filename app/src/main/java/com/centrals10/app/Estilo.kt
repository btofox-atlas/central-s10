package com.centrals10.app

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

/**
 * Kit visual comum (rádio, celular e ajustes): cores do painel de instrumentos da S10, 4 tamanhos de texto,
 * grade de 8 dp. Azul = única cor de destaque e ação; âmbar = atenção; vermelho = só perigo;
 * verde = só luz acesa / "está OK". Toque mínimo de 48 dp. Sem laranja.
 */
object Estilo {
    val FUNDO = Color.rgb(10, 12, 15)
    val CARTAO = Color.rgb(20, 24, 29)
    val CAMPO = Color.rgb(13, 16, 20)
    val LINHA = Color.rgb(38, 44, 52)
    val BORDA = Color.argb(18, 255, 255, 255)
    val TEXTO = Color.rgb(243, 245, 247)
    val TEXTO2 = Color.rgb(180, 189, 198)
    val APAGADO = Color.rgb(125, 135, 146)
    /** Única cor de ação. No celular pode virar a cor do sistema (Material You), se ligado nos Ajustes. */
    var AZUL = Color.rgb(46, 166, 255); private set
    val AZUL_ESCURO = Color.rgb(4, 18, 31)
    val AZUL_FUNDO = Color.rgb(22, 34, 46)
    val VERDE = Color.rgb(53, 208, 127)
    val AMBAR = Color.rgb(255, 176, 32)
    val VERMELHO = Color.rgb(255, 46, 46)
    val VERMELHO_FUNDO = Color.rgb(58, 13, 15)

    // Tamanhos de texto (sp): título, subtítulo, corpo, legenda
    const val T_TITULO = 24f
    const val T_SUB = 17f
    const val T_CORPO = 15f
    const val T_LEGENDA = 15f

    fun dp(c: Context, v: Float) = (v * c.resources.displayMetrics.density).toInt()

    /** Números para a tela sempre no jeito brasileiro (vírgula decimal), seja qual for o idioma do aparelho. */
    val BR: java.util.Locale = java.util.Locale("pt", "BR")
    fun f(formato: String, vararg v: Any?): String = String.format(BR, formato, *v)

    /** Tamanho de fonte escolhido no Android (Acessibilidade). Limitado a 1,3x: as telas do rádio têm medida fixa. */
    fun fonte(c: Context) = c.resources.configuration.fontScale.coerceIn(1f, 1.3f)

    /** Celular com Android 12+: usa a cor de destaque do sistema (Material You) no lugar do azul. */
    fun aplicarCorSistema(c: Context) {
        if (android.os.Build.VERSION.SDK_INT >= 31 && Prefs.modo(c) != Prefs.MODO_RADIO && Prefs.corSistema(c))
            AZUL = c.getColor(android.R.color.system_accent1_200)
        else AZUL = Color.rgb(46, 166, 255)
    }

    fun fundoCartao(c: Context, cor: Int = CARTAO, raio: Float = 18f, borda: Int = BORDA) = GradientDrawable().apply {
        setColor(cor); cornerRadius = dp(c, raio).toFloat(); setStroke(dp(c, 1f).coerceAtLeast(1), borda)
    }

    private fun toque(c: Context, base: GradientDrawable, raio: Float) =
        RippleDrawable(ColorStateList.valueOf(Color.argb(40, 255, 255, 255)), base,
            GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(c, raio).toFloat() })

    fun texto(c: Context, t: CharSequence, tam: Float = T_CORPO, cor: Int = TEXTO, negrito: Boolean = false) = TextView(c).apply {
        text = t; textSize = tam; setTextColor(cor)
        if (negrito) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setLineSpacing(0f, 1.15f)
    }

    /** Cartão: coluna com fundo, cantos e espaçamento padrão. */
    fun cartao(c: Context, titulo: String? = null, borda: Int = BORDA): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        background = fundoCartao(c, borda = borda)
        setPadding(dp(c, 16f), dp(c, 14f), dp(c, 16f), dp(c, 14f))
        if (titulo != null) addView(texto(c, titulo, T_SUB, TEXTO, true).apply { setPadding(0, 0, 0, dp(c, 8f)) })
    }

    fun lpCartao(c: Context) = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(c, 12f) }

    /** Botão principal (um por tela): azul cheio. */
    fun botaoPrincipal(c: Context, t: String, acao: () -> Unit) = texto(c, t, T_SUB, AZUL_ESCURO, true).apply {
        gravity = Gravity.CENTER; minHeight = dp(c, 48f)
        setPadding(dp(c, 16f), dp(c, 12f), dp(c, 16f), dp(c, 12f))
        background = toque(c, fundoCartao(c, AZUL, 14f, AZUL), 14f)
        setOnClickListener { acao() }
    }

    /** Botão secundário: contorno discreto. */
    fun botao(c: Context, t: String, acao: () -> Unit) = texto(c, t, T_CORPO, TEXTO).apply {
        gravity = Gravity.CENTER; minHeight = dp(c, 48f)
        setPadding(dp(c, 14f), dp(c, 10f), dp(c, 14f), dp(c, 10f))
        background = toque(c, fundoCartao(c, LINHA, 14f, LINHA), 14f)
        setOnClickListener { acao() }
    }

    /** Linha tocável de lista: título, legenda opcional e seta "›" (ou um valor à direita). */
    fun linha(c: Context, titulo: String, legenda: String? = null, direita: String = "›", corDireita: Int = TEXTO2,
              acao: (() -> Unit)?): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(c, 52f)
        setPadding(0, dp(c, 8f), 0, dp(c, 8f))
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        col.addView(texto(c, titulo, T_CORPO))
        if (!legenda.isNullOrBlank()) col.addView(texto(c, legenda, T_LEGENDA, TEXTO2))
        addView(col, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(texto(c, direita, T_SUB, corDireita).apply { setPadding(dp(c, 12f), 0, 0, 0) })
        if (acao != null) { isClickable = true; setOnClickListener { acao() }
            background = toque(c, GradientDrawable().apply { setColor(Color.TRANSPARENT) }, 8f) }
    }

    /** Liga/desliga com chavinha (em vez de botão "SIM/NÃO"). */
    @Suppress("UseSwitchCompatOrMaterialCode")
    fun chave(c: Context, titulo: String, legenda: String?, ligado: Boolean, mudou: (Boolean) -> Unit): LinearLayout =
        LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(c, 52f)
            setPadding(0, dp(c, 8f), 0, dp(c, 8f))
            val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
            col.addView(texto(c, titulo, T_CORPO))
            if (!legenda.isNullOrBlank()) col.addView(texto(c, legenda, T_LEGENDA, TEXTO2))
            addView(col, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            val s = Switch(c).apply {
                isChecked = ligado
                thumbTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(AZUL, Color.rgb(180, 186, 192)))
                trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Color.argb(110, 46, 166, 255), Color.argb(70, 255, 255, 255)))
                setOnCheckedChangeListener { _, v -> mudou(v) }
            }
            addView(s)
            setOnClickListener { s.toggle() }
        }

    /** Chip pequeno (destinos recentes). */
    fun chip(c: Context, t: String, acao: () -> Unit) = texto(c, t, T_LEGENDA + 0.5f, TEXTO).apply {
        maxLines = 1; ellipsize = TextUtils.TruncateAt.END; maxWidth = dp(c, 200f)
        setPadding(dp(c, 12f), dp(c, 8f), dp(c, 12f), dp(c, 8f))
        background = toque(c, fundoCartao(c, AZUL_FUNDO, 18f, AZUL_FUNDO), 18f)
        setOnClickListener { acao() }
    }

    /** Bolinha de estado + rótulo + valor (cartão de status). */
    fun status(c: Context, rotulo: String, valor: String, cor: Int) = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        addView(texto(c, rotulo, T_LEGENDA, TEXTO2))
        addView(texto(c, "● ", T_CORPO, cor).apply {
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            append(android.text.SpannableString(valor).apply {
                setSpan(android.text.style.ForegroundColorSpan(TEXTO), 0, valor.length, 0) }) })
    }

    /** Texto de retorno (enviando, enviado, erro): fica escondido enquanto estiver vazio. */
    fun retorno(c: Context) = object : TextView(c) {
        override fun setText(t: CharSequence?, type: BufferType?) {
            super.setText(t, type); visibility = if (t.isNullOrEmpty()) View.GONE else View.VISIBLE
        }
    }.apply { textSize = T_LEGENDA; setTextColor(TEXTO2); tag = "retorno"; visibility = View.GONE; setPadding(0, dp(c, 4f), 0, dp(c, 8f)) }

    fun divisor(c: Context) = View(c).apply { setBackgroundColor(BORDA) }
    fun lpDivisor(c: Context) = LinearLayout.LayoutParams(MATCH_PARENT, dp(c, 1f).coerceAtLeast(1))
}
