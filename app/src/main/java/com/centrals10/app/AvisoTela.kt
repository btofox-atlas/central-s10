package com.centrals10.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
import java.util.Locale

/**
 * Rádio: mostra o aviso que veio do celular como um cartão em cima de tudo (até do Waze),
 * deixa uma notificação na barra e, se escolhido, lê em voz alta.
 */
object AvisoTela {
    private const val CANAL_AVISOS = "avisos"
    private val principal = Handler(Looper.getMainLooper())
    private var vista: View? = null
    private var tts: TextToSpeech? = null
    private var ttsPronto = false
    private var proximoId = 100
    /** Tela inicial em "modo Waze": recebe o aviso na faixa embaixo do Waze (devolve true = já mostrou). */
    @Volatile var faixa: ((JSONObject, Mensagens.Msg?) -> Boolean)? = null

    fun mostrar(c: Context, msg: JSONObject, m: Mensagens.Msg? = null) {
        val app = msg.optString("appNome", "Celular")
        val titulo = msg.optString("titulo")
        val texto = if (Prefs.avisoTexto(c)) msg.optString("texto") else "Mensagem nova"
        val destino = msg.optJSONObject("destino")?.let { Destino.deJson(it) }

        notificar(c, app, titulo, texto, destino)
        // Mãos livres (mensagem que dá para responder): lê, pergunta e escuta. Senão, lê se a leitura estiver ligada.
        val maos = m != null && m.podeResponder && Prefs.maosLivres(c) && Prefs.avisoVoz(c)
        if (msg.optBoolean("falar")) Voz.falar(c, msg.optString("texto"))
        else if (!maos && Prefs.avisoVoz(c)) Voz.falar(c, "$app. $titulo. $texto")

        val acoes = ArrayList<Pilulas.Acao>()
        if (m != null && m.podeResponder) {
            acoes += Pilulas.Acao("🎤 Responder", true) { Ditado.abrir(c, m) }
        }
        if (destino != null) acoes += Pilulas.Acao("📍 Ir para lá") {
            Prefs.setUltimoDestino(c, destino.paraJson().toString())
            try { Navegar.abrir(c, destino) } catch (_: Exception) {}
        }
        if (m != null && m.podeResponder) for ((rot, t) in Mensagens.prontas()) acoes += Pilulas.Acao(rot) { Mensagens.responder(m, t) }
        Pilulas.mostrar(c, Pilulas.Aviso(
            titulo = titulo.ifBlank { app }, texto = texto,
            foto = m?.foto, selo = m?.selo,
            acoes = acoes, grupo = "msg:$app:$titulo", fixo = false,
            segundos = if (acoes.isEmpty()) 12 else 15))
        if (maos && m != null) Ditado.maosLivres(c, m)
    }

    private fun cartao(c: Context, app: String, titulo: String, texto: String, destino: Destino?, m: Mensagens.Msg?) {
        fechar(c)
        val d = c.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val wm = c.getSystemService(Context.WINDOW_SERVICE) as WindowManager

        val caixa = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.argb(240, 22, 30, 38)); cornerRadius = dp(16).toFloat()
                setStroke(dp(2), Color.rgb(61, 220, 132))
            }
        }
        caixa.addView(TextView(c).apply {
            text = "$app · $titulo"; textSize = 20f; setTextColor(Color.rgb(61, 220, 132))
            typeface = Typeface.DEFAULT_BOLD; maxLines = 2
        })
        caixa.addView(TextView(c).apply {
            text = texto; textSize = 24f; setTextColor(Color.WHITE); maxLines = 5
            setPadding(0, dp(6), 0, dp(6))
        })
        if (m != null && m.podeResponder) {
            // respostas rápidas (o celular manda pelo WhatsApp)
            val resp = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
            val st = TextView(c).apply { textSize = 16f; setTextColor(Color.rgb(255, 200, 80)) }
            for (t in Mensagens.sugestoes().take(3)) {
                resp.addView(Button(c).apply {
                    text = t; textSize = 15f; isAllCaps = false; maxLines = 2
                    setOnClickListener {
                        Mensagens.responder(m, t)
                        st.text = "Resposta: \"$t\" (o celular envia)"
                        principal.postDelayed({ fechar(c) }, 2500)
                    }
                }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            }
            caixa.addView(resp)
            caixa.addView(st)
        }
        val botoes = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
        if (destino != null) {
            botoes.addView(Button(c).apply {
                text = "🧭  Ir para lá"; textSize = 20f; isAllCaps = false
                setOnClickListener {
                    fechar(c)
                    Prefs.setUltimoDestino(c, destino.paraJson().toString())
                    try { Navegar.abrir(c, destino) } catch (_: Exception) {}
                }
            })
        }
        botoes.addView(Button(c).apply {
            text = "✕  Fechar"; textSize = 20f; isAllCaps = false
            setOnClickListener { fechar(c) }
        })
        caixa.addView(botoes)

        @Suppress("DEPRECATION")
        val tipo = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                   else WindowManager.LayoutParams.TYPE_PHONE
        val p = WindowManager.LayoutParams(
            MATCH_PARENT, WRAP_CONTENT, tipo,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            // Waze em tela cheia: o cartão vai para baixo, para não cobrir a instrução da rota
            gravity = Gravity.TOP
            horizontalMargin = 0.03f
            y = dp(30)
        }
        try {
            wm.addView(caixa, p)
            vista = caixa
            principal.postDelayed({ if (vista === caixa) fechar(c) }, if (destino != null || m?.podeResponder == true) 30_000L else 12_000L)
        } catch (_: Exception) { }
    }

    fun fechar(c: Context) {
        val v = vista ?: return
        vista = null
        try { (c.getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(v) } catch (_: Exception) {}
    }

    private fun notificar(c: Context, app: String, titulo: String, texto: String, destino: Destino?) {
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel(CANAL_AVISOS, "Avisos do celular", NotificationManager.IMPORTANCE_HIGH))
        }
        @Suppress("DEPRECATION")
        val b = if (Build.VERSION.SDK_INT >= 26) android.app.Notification.Builder(c, CANAL_AVISOS)
                else android.app.Notification.Builder(c)
        val id = proximoId++
        b.setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle("$app · $titulo")
            .setContentText(texto)
            .setStyle(android.app.Notification.BigTextStyle().bigText(texto))
            .setAutoCancel(true)
        if (destino != null) {
            val ir = PendingIntent.getActivity(
                c, id,
                Intent(c, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_DESTINO, destino.paraJson().toString())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            b.setContentIntent(ir)
            @Suppress("DEPRECATION")
            b.addAction(android.R.drawable.ic_dialog_map, "Ir para lá", ir)
        }
        nm.notify(id, b.build())
        if (proximoId > 150) proximoId = 100
    }

    private fun falar(c: Context, frase: String) {
        val t = tts
        if (t != null && ttsPronto) { t.speak(frase, TextToSpeech.QUEUE_ADD, null, "aviso"); return }
        if (t == null) {
            tts = TextToSpeech(c.applicationContext) { status ->
                ttsPronto = status == TextToSpeech.SUCCESS
                if (ttsPronto) {
                    tts?.language = Locale("pt", "BR")
                    tts?.speak(frase, TextToSpeech.QUEUE_ADD, null, "aviso")
                }
            }
        }
    }
}
