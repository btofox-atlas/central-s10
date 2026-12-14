package com.centrals10.app

/**
 * Estado da carroceria da S10 lido da rede SW-CAN/GMLAN (29 bits, STP 62).
 * Mapa descoberto no modo escuta em 08/12/2026 (S10 2019 LS). Quase tudo só é mandado quando MUDA,
 * então o estado vale a partir da primeira mensagem vista (null = ainda não sei).
 */
object Carroceria {
    /** Piscada dupla do farol alto (puxar a alavanca 2x): chama o assistente ou diz "sim" ao portão. */
    @Volatile var aoPiscarDuplo: (() -> Unit)? = null
    val piscada = PiscadaDupla()

    /**
     * Reconhece 2 piscadas curtas do farol alto (lampejo). Gravação de 14/12/2026: cada piscada fica acesa ~0,2-0,3 s
     * e as duas ficam a ~0,7 s uma da outra. Farol alto ligado de verdade (aceso por mais tempo) não conta.
     */
    class PiscadaDupla(private val maxAceso: Long = 900L, private val maxEntre: Long = 1600L) {
        private var aceso = false
        private var subiu = 0L
        private var ultima = 0L
        /** Recebe o estado do farol alto; devolve true quando completou a piscada dupla. */
        @Synchronized fun alto(ligado: Boolean, t: Long): Boolean {
            if (ligado && !aceso) { aceso = true; subiu = t; return false }
            if (!ligado && aceso) {
                aceso = false
                if (t - subiu > maxAceso) { ultima = 0L; return false }
                if (ultima != 0L && t - ultima <= maxEntre) { ultima = 0L; return true }
                ultima = t
            }
            return false
        }
    }

    val NOMES_PORTAS = listOf("do motorista", "do passageiro", "traseira esquerda", "traseira direita")

    class Estado {
        val portas = arrayOfNulls<Boolean>(4)
        @Volatile var travado: Boolean? = null
        @Volatile var luzes: Boolean? = null       // lanterna/farol
        @Volatile var farolAlto: Boolean? = null
        @Volatile var farolBaixo: Boolean? = null  // luz baixa (a lanterna sozinha é "luzes" sem farolBaixo)
        @Volatile var freioMao: Boolean? = null
        @Volatile var cinto: Boolean? = null       // cinto do motorista afivelado
        @Volatile var velCan: Double? = null       // km/h (calibrado pelo GPS)
        @Volatile var rpmCan: Double? = null
        @Volatile var motorCan: Double? = null     // °C (102E0040 b7 - 40), conferido com o OBD 34-48 °C
        @Volatile var admCan: Double? = null       // °C (102E0040 b6 - 40)
        @Volatile var tensaoCan: Double? = null    // V (10248040 b2 / 8): 9,0 V na partida, 14,1-14,4 V carregando
        @Volatile var motorCanHora = 0L
        @Volatile var pneus: IntArray? = null      // kPa, ordem a confirmar (DE, DD, TE, TD?)
        @Volatile var pneusHora = 0L
        @Volatile var odometro: Double? = null     // km (106C0040 b1-3 / 64; conferido com o painel 133.278 km em 10/12/2026)
        @Volatile var tracao: Int? = null          // 0 = 2H, 1 = 4H, 2 = 4L (10264040 b6)
        @Volatile var tracaoTrocando = false       // luz do 4x4 piscando (10780040 b5)
        @Volatile var tracaoHora = 0L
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
                if (piscada.alto(e.farolAlto == true, agora)) try { aoPiscarDuplo?.invoke() } catch (_: Exception) {}
                e.re = b[2] and 0x02 != 0
                e.farolBaixo = b[3] and 0xC0 == 0xC0
                if (e.setaEsq || e.setaDir || e.alerta) e.piscaHora = agora
            }
            // Gravação de 09/12/2026 (gravacoes\mapa-gmlan.md)
            "103B4040" -> e.freioMao = b[0] and 0x04 != 0              // 84 puxado, 80 solto
            "10330058" -> e.cinto = b[0] and 0x80 == 0                 // B3 sem cinto, 73 com cinto
            "10210040" -> { if (b.size < 2) return false               // velocidade: valor / 59,09 = km/h (GPS)
                e.velCan = ((b[0] shl 8) or b[1]) / 59.09; e.motorCanHora = agora; return true }
            "102E0040" -> { if (b.size < 8) return false
                e.motorCan = b[7] - 40.0; e.admCan = b[6] - 40.0; return true }
            "10248040" -> { if (b.size < 3 || b[2] == 0) return false
                e.tensaoCan = b[2] / 8.0; return true }
            "102CA040" -> { if (b.size < 4) return false               // rotação: bytes 2-3 / 4
                e.rpmCan = ((b[2] shl 8) or b[3]) / 4.0; e.motorCanHora = agora; return true }
            "103D4040" -> { if (b.size < 6) return false               // pneus? 4 valores x 4 kPa (a confirmar)
                e.pneus = intArrayOf(b[2] * 4, b[3] * 4, b[4] * 4, b[5] * 4); e.pneusHora = agora }
            // Seletor 4x4 (gravação de 10/12/2026): b6 00 = 2H, 10 = 4H, 20 = 4L. Passa o tempo todo.
            "10264040" -> { if (b.size < 7) return false
                e.tracao = when (b[6] and 0x30) { 0x10 -> 1; 0x20 -> 2; else -> 0 }; e.tracaoHora = agora; return true }
            "106C0040" -> { if (b.size < 4) return false
                e.odometro = ((b[1] shl 16) or (b[2] shl 8) or b[3]) / 64.0; return true }
            "10780040" -> { if (b.size < 6) return false; e.tracaoTrocando = b[5] != 0; return true }  // 06 = trocando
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
