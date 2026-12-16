package com.centrals10.app

/**
 * Pedaços do arquivo de espera mandados ao Drive (1.14). Puro, testado em EnvioTest.
 *
 * O arquivo de espera é cortado (fica só o fim) quando passa do limite. Na 1.13, se o corte acontecia entre ler e
 * mandar, "começa com o pedaço" falhava e nada era apagado: o mesmo pedaço ia de novo a cada 5 min.
 */
object Envio {
    /** Até [max] caracteres, terminando numa linha inteira (se houver alguma quebra). */
    fun pedaco(texto: String, max: Int): String {
        if (texto.length <= max) return texto
        val p = texto.substring(0, max)
        val q = p.lastIndexOf('\n')
        return if (q > 0) p.substring(0, q + 1) else p
    }

    /** O arquivo atual sem o que já foi mandado, mesmo que o começo tenha sido cortado nesse meio-tempo. */
    fun semOMandado(atual: String, mandado: String): String {
        if (mandado.isEmpty()) return atual
        if (atual.startsWith(mandado)) return atual.substring(mandado.length)
        // Cortado: procura o fim do pedaço mandado e tira tudo até ele.
        val fim = mandado.takeLast(400)
        val i = atual.indexOf(fim)
        if (i >= 0) return atual.substring(i + fim.length)
        // O pedaço inteiro já tinha sido cortado fora (ou o fim não está mais lá): nada a tirar.
        return atual
    }
}
