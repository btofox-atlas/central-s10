package com.centrals10.app

import android.content.Context
import org.json.JSONObject
import java.util.UUID

/**
 * Cada celular conversa SÓ com o rádio do seu carro (17/12/2026: as mensagens do WhatsApp do dono da S10
 * apareceram na central da TR4, que fica na mesma rede de casa e também anuncia a "Central" pelo Wi-Fi e pelo Bluetooth).
 *
 * - O rádio tem um número próprio ([idRadio]), sorteado uma vez, e devolve "carro" e "id" em toda resposta.
 * - O celular marca cada mensagem com o carro dele ("deCarro") e, depois de conhecer o seu rádio, com o número dele ("paraRadio").
 *   O rádio recusa (sem mostrar nada) mensagem de outro carro ou para outro rádio.
 * - O celular só manda algo a um endereço novo (IP ou Bluetooth) depois de um "ping" que prove que é o rádio dele.
 */
object Vinculo {
    const val OUTRO = "outro_radio"
    private fun sp(c: Context) = c.getSharedPreferences("vinculo", Context.MODE_PRIVATE)

    /** Rádio: o número deste rádio (fica guardado; só muda se o app for desinstalado). */
    fun idRadio(c: Context): String {
        sp(c).getString("id", null)?.let { return it }
        val novo = UUID.randomUUID().toString()
        sp(c).edit().putString("id", novo).apply()
        return novo
    }

    /** Celular: o número do rádio deste celular (null = ainda não conhece). */
    fun radioDoCelular(c: Context): String? = sp(c).getString("meu_radio", null)

    fun esquecer(c: Context) {
        sp(c).edit().remove("meu_radio").apply()
        Prefs.setIpRadio(c, null)
    }

    /**
     * Celular: o carro deste celular. Antes de 17/12/2026 o celular trocava o próprio carro para o do rádio que
     * respondesse (podia virar "tr4" ao falar com a central da TR4). Uma vez, volta para S10, o carro do dono.
     */
    fun meuCarro(c: Context): String {
        if (!sp(c).getBoolean("carro_conferido", false)) {
            sp(c).edit().putBoolean("carro_conferido", true).apply()
            if (Prefs.modo(c) == Prefs.MODO_CELULAR && Prefs.carro(c) != Prefs.CARRO_S10) Prefs.setCarro(c, Prefs.CARRO_S10)
        }
        return Prefs.carro(c)
    }

    /** Celular: marca a mensagem com o carro deste celular e o rádio dele. */
    fun marcar(c: Context, msg: JSONObject): JSONObject {
        msg.put("deCarro", meuCarro(c))
        radioDoCelular(c)?.let { msg.put("paraRadio", it) }
        return msg
    }

    /** Rádio (puro): motivo para recusar a mensagem, ou null se ela é para este rádio. Celular antigo (sem marcas) passa. */
    fun recusa(meuCarro: String, meuId: String, msg: JSONObject): String? {
        val de = msg.optString("deCarro")
        val para = msg.optString("paraRadio")
        if (de.isNotBlank() && de != meuCarro) return "celular de outro carro ($de)"
        if (para.isNotBlank() && para != meuId) return "mensagem para outro rádio"
        return null
    }

    /** Celular (puro): a resposta veio do rádio deste celular? */
    fun ehMeu(meuCarro: String, meuRadio: String?, r: JSONObject): Boolean {
        if (r.optString("erro") == OUTRO) return false
        val carro = r.optString("carro")
        if (carro.isBlank() || carro != meuCarro) return false
        val id = r.optString("id")
        if (meuRadio != null && id.isNotBlank() && id != meuRadio) return false
        return true
    }

    fun ehMeu(c: Context, r: JSONObject) = ehMeu(meuCarro(c), radioDoCelular(c), r)

    /** Celular (puro): a resposta diz claramente que é OUTRO rádio? (resposta sem carro = erro do rádio, não é outro.) */
    fun deOutro(meuCarro: String, meuRadio: String?, r: JSONObject): Boolean =
        !ehMeu(meuCarro, meuRadio, r) && (r.optString("erro") == OUTRO || r.optString("carro").isNotBlank())

    fun deOutro(c: Context, r: JSONObject) = deOutro(meuCarro(c), radioDoCelular(c), r)

    /** Celular: primeira resposta certa de um rádio com número = esse é o rádio deste celular. */
    fun aprender(c: Context, r: JSONObject) {
        if (radioDoCelular(c) != null) return
        val id = r.optString("id").ifBlank { return }
        sp(c).edit().putString("meu_radio", id).apply()
    }

    /** Rádio: resposta de recusa (não diz nada além de quem é). */
    fun respostaRecusa(c: Context): JSONObject =
        JSONObject().put("ok", false).put("erro", OUTRO).put("carro", Prefs.carro(c)).put("id", idRadio(c))
}
