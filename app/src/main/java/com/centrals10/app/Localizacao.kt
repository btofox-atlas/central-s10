package com.centrals10.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.LinearLayout
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Celular: "Onde está a S10?" (17/12/2026). Pede a posição ao rádio pelo Apps Script (endereço secreto que o
 * próprio rádio passa ao celular dele, perto do carro, uma vez) e espera a resposta (o rádio confere a cada 1 min).
 */
object Localizacao {
    private fun sp(c: Context) = c.getSharedPreferences("localizacao", Context.MODE_PRIVATE)
    fun url(c: Context): String? = sp(c).getString("url", null)?.takeIf { it.startsWith("https://") }
    fun setUrl(c: Context, u: String) = sp(c).edit().putString("url", u).apply()

    private const val ESPERA = 150_000L
    private val hora = SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR"))

    fun cartao(a: Activity): LinearLayout {
        val c = Estilo.cartao(a, "Onde está a ${Prefs.nomeCarro(a)}?")
        val st = Estilo.retorno(a)
        val mapa = Estilo.botao(a, "Abrir no mapa") { }.apply { visibility = View.GONE }
        fun mostrar(j: JSONObject?, extra: String = "") {
            if (j == null || !j.has("lat")) { st.text = extra.ifBlank { "Ainda sem posição recebida." }; return }
            val lat = j.optDouble("lat"); val lon = j.optDouble("lon")
            val tPos = j.optLong("tPos", j.optLong("t"))
            val partes = mutableListOf("Posição de ${hora.format(Date(tPos))}")
            if (!j.optBoolean("resposta")) partes += "(ao desligar a chave)"
            (if (j.has("vel")) j.optDouble("vel") else if (j.has("velGps")) j.optDouble("velGps") else null)?.let { partes += "${Estilo.f("%.0f", it)} km/h" }
            if (j.has("motor")) partes += "motor ${Estilo.f("%.0f", j.optDouble("motor"))} °C"
            if (j.has("prec")) partes += "precisão ~${Estilo.f("%.0f", j.optDouble("prec"))} m"
            st.text = (if (extra.isNotBlank()) "$extra\n" else "") + partes.joinToString(" · ")
            st.setTextColor(Estilo.TEXTO)
            mapa.visibility = View.VISIBLE
            mapa.setOnClickListener {
                try { a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:$lat,$lon?q=$lat,$lon(${Prefs.nomeCarro(a)})"))) } catch (_: Exception) { }
            }
        }
        c.addView(Estilo.botaoPrincipal(a, "Pedir a localização agora") {
            val u = url(a)
            if (u == null) {
                st.text = "Abra este app uma vez perto da caminhonete (rádio ligado) para ele aprender o caminho."
                st.setTextColor(Estilo.AMBAR); return@botaoPrincipal
            }
            st.text = "Pedindo… o rádio responde em até 1 minuto se estiver ligado com internet."
            st.setTextColor(Estilo.TEXTO2)
            Thread {
                val fim = System.currentTimeMillis() + ESPERA
                var ultimo: JSONObject? = null
                val pedido = try { Localizar.pegar("$u?a=pedir").trim() == "ok" } catch (_: Exception) { false }
                if (!pedido) { a.runOnUiThread { st.text = "Sem conexão com o Google agora. Tente de novo."; st.setTextColor(Estilo.AMBAR) }; return@Thread }
                val desde = System.currentTimeMillis() - 5_000L
                while (System.currentTimeMillis() < fim) {
                    Thread.sleep(6_000L)
                    val r = try { JSONObject(Localizar.pegar("$u?a=local")) } catch (_: Exception) { null } ?: continue
                    val l = r.optJSONObject("local")
                    ultimo = l
                    if (l != null && l.optBoolean("resposta") && l.optLong("recebido") >= desde) {
                        a.runOnUiThread { mostrar(l) }; return@Thread
                    }
                }
                val u2 = ultimo
                a.runOnUiThread {
                    mostrar(u2, "O rádio não respondeu em 2 min (chave desligada ou sem internet). Última posição conhecida:")
                    st.setTextColor(Estilo.AMBAR)
                }
            }.start()
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        c.addView(st.apply { setPadding(0, (6 * a.resources.displayMetrics.density).toInt(), 0, 0) })
        c.addView(mapa)
        c.addView(Estilo.texto(a, "Funciona com a chave ligada e o rádio com internet (Wi-Fi ou 4G). Ao desligar a chave, o rádio deixa a última posição.",
            Estilo.T_LEGENDA, Estilo.TEXTO2).apply { setPadding(0, (8 * a.resources.displayMetrics.density).toInt(), 0, 0) })
        return c
    }
}
