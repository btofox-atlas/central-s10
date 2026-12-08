package com.centrals10.app

/**
 * Estado da carroceria da S10 lido da rede SW-CAN/GMLAN (29 bits, STP 62).
 * Mapa descoberto no modo escuta em 08/12/2026 (S10 2019 LS). Quase tudo só é mandado quando MUDA,
 * então o estado vale a partir da primeira mensagem vista (null = ainda não sei).
 */
object Carroceria {
    val NOMES_PORTAS = listOf("do motorista", "do passageiro", "traseira esquerda", "traseira direita")

    class Estado {
        val portas = arrayOfNulls<Boolean>(4)
        @Volatile var travado: Boolean? = null
        @Volatile var luzes: Boolean? = null       // lanterna/farol
        @Volatile var farolAlto: Boolean? = null
        @Volatile var freio: Boolean? = null
        @Volatile var re: Boolean? = null
        @Volatile var setaEsq = false
        @Volatile var setaDir = false
        @Volatile var alerta = false
        @Volatile var piscaHora = 0L      // última vez que vi seta/alerta ligado
        @Volatile var atualizado = 0L     // última mensagem da carroceria entendida
        @Volatile var portaHora = 0L      // última mensagem de porta

        fun portaAberta(): Int? = portas.indices.firstOrNull { portas[it] == true }
        fun conhecido(agora: Long) = atualizado != 0L && agora - atualizado < 30 * 60_000L
    }

    val estado = Estado()

    private fun bytes(dados: String): IntArray {
        val s = dados.replace(" ", "")
        return IntArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16) }
    }

    /** Aplica uma mensagem (ID de 8 dígitos + dados). Devolve true se entendeu. */
    fun aplicar(e: Estado, id: String, dados: String, agora: Long): Boolean {
        val b = try { bytes(dados) } catch (_: Exception) { return false }
        if (b.isEmpty()) return false
        when (id.uppercase()) {
            "0C630040", "0C2F6040", "0C2F8040", "0C2FA040" -> {
                val i = listOf("0C630040", "0C2F6040", "0C2F8040", "0C2FA040").indexOf(id.uppercase())
                e.portas[i] = b[0] and 1 == 1
                e.portaHora = agora
            }
            "0C414040" -> { if (b.size < 2) return false; e.travado = b[1] and 1 == 1 }
            "1020C040" -> {
                if (b.size < 4) return false
                e.setaEsq = b[0] and 0x20 != 0
                e.setaDir = b[0] and 0x40 != 0
                e.alerta = b[0] and 0x04 != 0
                e.freio = b[1] and 0x80 != 0
                e.luzes = b[1] and 0x40 != 0
                e.farolAlto = b[1] and 0x20 != 0
                e.re = b[2] and 0x02 != 0
                if (e.setaEsq || e.setaDir || e.alerta) e.piscaHora = agora
            }
            else -> return false
        }
        e.atualizado = agora
        return true
    }

    /** Frase curta para a tela inicial. */
    fun resumo(e: Estado, agora: Long): String? {
        if (!e.conhecido(agora)) return null
        val partes = ArrayList<String>()
        val abertas = e.portas.indices.filter { e.portas[it] == true }
        partes += when {
            abertas.size > 1 -> "🚪 ${abertas.size} portas abertas"
            abertas.size == 1 -> "🚪 Porta ${NOMES_PORTAS[abertas[0]]} aberta"
            else -> "🚪 Portas fechadas"
        }
        when (e.travado) { true -> partes += "🔒 Travada"; false -> partes += "🔓 Destravada"; null -> {} }
        if (e.luzes == true) partes += if (e.farolAlto == true) "💡 Farol alto" else "💡 Luzes acesas"
        if (e.piscaHora != 0L && agora - e.piscaHora < 3000) partes += if (e.alerta) "⚠️ Pisca-alerta" else if (e.setaEsq) "⬅️ Seta" else "➡️ Seta"
        if (e.re == true) partes += "🔙 Ré"
        return partes.joinToString(" · ")
    }
}
