package com.centrals10.app

/**
 * Partes "puras" do OBD (sem Android), para dar para testar no PC:
 * leitura das respostas do ELM327 (com cabeçalhos, ATH1), fórmulas dos PIDs e códigos de defeito.
 */
object ObdElm {

    /**
     * Transforma a resposta do ELM (várias linhas, com cabeçalho CAN) em mensagens por módulo.
     * Junta mensagens grandes (ISO-TP: quadro inicial 1x + quadros seguintes 2x).
     * Devolve cabeçalho (ex.: "7E8") -> bytes da resposta (ex.: 41 0C 1A F8).
     */
    fun mensagens(resposta: String): Map<String, ByteArray> {
        val partes = LinkedHashMap<String, MutableList<Int>>()
        val tamanho = HashMap<String, Int>()
        for (bruta in resposta.split('\r', '\n')) {
            val linha = bruta.trim()
            if (linha.isEmpty() || !linha.first().isLetterOrDigit()) continue
            val tok = linha.split(' ').filter { it.isNotEmpty() }
            if (tok.size < 2 || tok.any { !it.all { ch -> ch.isDigit() || ch in 'A'..'F' || ch in 'a'..'f' } }) continue
            val (cab, dados) = when {
                tok[0].length == 3 -> tok[0].uppercase() to tok.drop(1)                    // CAN 11 bits
                tok.size > 4 && tok.take(4).all { it.length == 2 } && tok[0].uppercase() == "18" ->
                    tok.take(4).joinToString("").uppercase() to tok.drop(4)                 // CAN 29 bits
                else -> "?" to tok                                                          // sem cabeçalho
            }
            val b = dados.map { it.toInt(16) }
            if (b.isEmpty()) continue
            val lista = partes.getOrPut(cab) { mutableListOf() }
            if (cab == "?") { lista.addAll(b); continue }
            val pci = b[0] shr 4
            when (pci) {
                0 -> { lista.clear(); lista.addAll(b.drop(1).take(b[0] and 0x0F)); tamanho[cab] = b[0] and 0x0F }
                1 -> { lista.clear(); tamanho[cab] = ((b[0] and 0x0F) shl 8) or b.getOrElse(1) { 0 }; lista.addAll(b.drop(2)) }
                2 -> lista.addAll(b.drop(1))
                else -> lista.addAll(b)
            }
        }
        return partes.mapValues { (cab, l) ->
            val n = tamanho[cab] ?: l.size
            l.take(n).map { it.toByte() }.toByteArray()
        }
    }

    /** Escolhe a resposta do motor (7E8) ou, se não tiver, a primeira. */
    fun doMotor(m: Map<String, ByteArray>): ByteArray? = m["7E8"] ?: m.values.firstOrNull()

    /** Valor de um PID do modo 01 já convertido, ou null se a resposta não serve. */
    fun valorPid(pid: Int, r: ByteArray?): Double? {
        if (r == null || r.size < 3) return null
        if ((r[0].toInt() and 0xFF) != 0x41 || (r[1].toInt() and 0xFF) != pid) return null
        val a = r[2].toInt() and 0xFF
        val b = if (r.size > 3) r[3].toInt() and 0xFF else 0
        fun byte(i: Int) = if (r.size > i) r[i].toInt() and 0xFF else -1
        return when (pid) {
            // Pressão do turbo (real, sensor A), em kPa absoluto: [A=suporte, B-C comandada, D-E real]
            0x70 -> if (a and 0x02 != 0 && byte(6) >= 0) (byte(5) * 256 + byte(6)) / 32.0 else null
            // Pressão absoluta do coletor (estendida), sensor A: [A=suporte, B-C]
            0x87 -> if (a and 0x01 != 0 && byte(4) >= 0) (byte(3) * 256 + byte(4)) / 32.0 else null
            0x04, 0x11, 0x2F, 0x45, 0x49, 0x4A, 0x4C -> a * 100.0 / 255
            0x05, 0x0F, 0x46, 0x5C -> a - 40.0
            0x0B, 0x33, 0x0D -> a.toDouble()
            0x0C -> (a * 256 + b) / 4.0
            0x10 -> (a * 256 + b) / 100.0
            0x1F, 0x21, 0x31, 0x4D, 0x4E -> (a * 256 + b).toDouble()
            0x42 -> (a * 256 + b) / 1000.0
            0x5E -> (a * 256 + b) / 20.0
            else -> a.toDouble()
        }
    }

    /** PID 01: luz de injeção acesa pela central e quantos códigos. */
    fun statusMil(r: ByteArray?): Pair<Boolean, Int>? {
        if (r == null || r.size < 3 || (r[0].toInt() and 0xFF) != 0x41 || (r[1].toInt() and 0xFF) != 0x01) return null
        val a = r[2].toInt() and 0xFF
        return (a and 0x80 != 0) to (a and 0x7F)
    }

    /** PIDs que o carro diz que tem (respostas de 0100, 0120, 0140…). */
    /**
     * PID 4F, byte D = pressão máxima do coletor em 10 kPa. Quando existe, o PID 0B vai de 0 a esse valor
     * (não de 0 a 255): S10 responde D = 0x1E = 300 kPa (14/12/2026; marcha lenta 0B = 75 -> 88 kPa = pressão de fora).
     */
    fun mapMaximo(r: ByteArray?): Double? {
        if (r == null || r.size < 6 || (r[0].toInt() and 0xFF) != 0x41 || (r[1].toInt() and 0xFF) != 0x4F) return null
        val d = r[5].toInt() and 0xFF
        return if (d in 26..255) d * 10.0 else null   // menor que 260 kPa não faz sentido como teto
    }

    fun pidsSuportados(base: Int, r: ByteArray?): Set<Int> {
        if (r == null || r.size < 6 || (r[0].toInt() and 0xFF) != 0x41 || (r[1].toInt() and 0xFF) != base) return emptySet()
        val s = HashSet<Int>()
        for (i in 0 until 32) {
            val byte = r[2 + i / 8].toInt() and 0xFF
            if (byte and (0x80 shr (i % 8)) != 0) s += base + i + 1
        }
        return s
    }

    /**
     * Códigos de uma resposta do modo 03/07/0A.
     * CAN: [43, quantidade, b1, b2, …]. K-line/J1850 (sem cabeçalho, linhas emendadas): blocos de 7 bytes [43, 3 códigos].
     */
    fun codigos(r: ByteArray?, modo: Int, can: Boolean = true): List<String> {
        if (r == null || r.isEmpty() || (r[0].toInt() and 0xFF) != 0x40 + modo) return emptyList()
        val corpo = if (can) r.drop(2).map { it.toInt() and 0xFF }
            else r.map { it.toInt() and 0xFF }.chunked(7).filter { it.first() == 0x40 + modo }.flatMap { it.drop(1) }
        val lista = ArrayList<String>()
        var i = 0
        while (i + 1 < corpo.size) {
            val a = corpo[i]; val b = corpo[i + 1]; i += 2
            if (a == 0 && b == 0) continue
            val letra = "PCBU"[a shr 6]
            lista += "%c%d%X%02X".format(letra, (a shr 4) and 0x3, a and 0xF, b)
        }
        return lista.distinct()
    }

    /** Nome do módulo pelo cabeçalho da resposta. */
    fun nomeModulo(cab: String) = when (cab) {
        "7E8" -> "Motor"
        "7E9" -> "Câmbio/outro"
        "7EA" -> "Módulo 7EA"
        "?" -> "Motor"
        else -> "Módulo $cab"
    }
}
