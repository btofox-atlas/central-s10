package com.centrals10.app

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject

/**
 * Rádio: últimas mensagens que vieram do celular e as respostas rápidas esperando o celular buscar.
 * O celular pergunta a cada 2 s ({tipo:"sync"}): leva as respostas e devolve se deu certo.
 */
object Mensagens {
    class Msg(val id: Long, val chave: String, val app: String, val titulo: String, val texto: String,
              val hora: Long, val podeResponder: Boolean, val destino: Destino?) {
        var resposta: String? = null
        var situacao = ""          // "", "enviando…", "✓ enviada", "⚠️ não foi"
    }

    private val h = Handler(Looper.getMainLooper())
    private val lista = ArrayList<Msg>()
    private val pendentes = ArrayList<Msg>()
    private var proximo = 1L
    @Volatile var naoLidas = 0
    @Volatile var ultimoSync = 0L; private set
    private val ouvintes = ArrayList<() -> Unit>()

    fun ouvir(f: () -> Unit) { ouvintes += f }
    fun pararDeOuvir(f: () -> Unit) { ouvintes -= f }
    private fun avisar() { h.post { ouvintes.toList().forEach { it() } } }

    /** O celular está buscando as respostas (sincronizou nos últimos 10 s). */
    val celularPerto get() = System.currentTimeMillis() - ultimoSync < 10_000

    fun adicionar(msg: JSONObject): Msg {
        val m = Msg(proximo++, msg.optString("chave"), msg.optString("appNome", "Celular"), msg.optString("titulo"),
            msg.optString("texto"), System.currentTimeMillis(), msg.optBoolean("responder") && msg.optString("chave").isNotBlank(),
            msg.optJSONObject("destino")?.let { Destino.deJson(it) })
        synchronized(lista) { lista.add(0, m); while (lista.size > 30) lista.removeAt(lista.size - 1) }
        naoLidas++
        avisar()
        return m
    }

    fun todas(): List<Msg> = synchronized(lista) { lista.toList() }

    fun responder(m: Msg, texto: String) {
        m.resposta = texto; m.situacao = "enviando pelo celular…"
        synchronized(pendentes) { pendentes += m }
        avisar()
        // se o celular não buscar em 20 s, avisa
        h.postDelayed({ if (m.situacao.startsWith("enviando")) { m.situacao = "⚠️ celular não respondeu"; synchronized(pendentes) { pendentes -= m }; avisar() } }, 20_000L)
    }

    /** Respostas rápidas para uma mensagem. */
    fun sugestoes(): List<String> {
        val l = ArrayList<String>()
        Navegador.minutosParaChegar()?.let { l += "Chego em uns $it min 🚗" }
        l += "Estou dirigindo, respondo assim que parar 🚗"
        l += "👍"
        l += "Já estou a caminho"
        return l
    }

    /** Chamado quando o celular sincroniza: devolve as respostas e anota os resultados anteriores. */
    fun sync(pedido: JSONObject): JSONArray {
        ultimoSync = System.currentTimeMillis()
        pedido.optJSONArray("resultados")?.let { r ->
            for (i in 0 until r.length()) {
                val o = r.getJSONObject(i)
                val id = o.optLong("id")
                todas().firstOrNull { it.id == id }?.situacao = if (o.optBoolean("ok")) "✓ enviada" else "⚠️ não foi (${o.optString("erro")})"
            }
            if (r.length() > 0) avisar()
        }
        val a = JSONArray()
        synchronized(pendentes) {
            for (m in pendentes) {
                a.put(JSONObject().put("id", m.id).put("chave", m.chave).put("texto", m.resposta))
                m.situacao = "o celular está enviando…"
            }
            pendentes.clear()
        }
        return a
    }
}
