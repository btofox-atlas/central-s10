package com.centrals10.app

/**
 * Regras do "modo escuta" (rede da carroceria, SW-CAN/GMLAN) e do acesso pelo PC.
 * Parte pura, sem Android, para dar para testar.
 */
object Escuta {
    /** Números de protocolo STN que devem ser a SW-CAN (33,3 kbps). A confirmar no carro: o "achar a rede" testa um por um. */
    val CANDIDATOS = listOf("61", "62", "63", "64")

    /** Passos da gravação guiada: o que pedir para a pessoa fazer. */
    val PASSOS = listOf(
        "Deixe tudo parado: portas fechadas, luzes apagadas. Espere uns 10 segundos",
        "Abra a porta do MOTORISTA", "Feche a porta do motorista",
        "Abra a porta do PASSAGEIRO", "Feche a porta do passageiro",
        "Abra a porta TRASEIRA ESQUERDA", "Feche a porta traseira esquerda",
        "Abra a porta TRASEIRA DIREITA", "Feche a porta traseira direita",
        "Abra o CAPÔ", "Feche o capô",
        "TRAVE as portas (botão ou controle)", "DESTRAVE as portas",
        "Acenda a LANTERNA", "Apague a lanterna",
        "Acenda o FAROL BAIXO", "Apague o farol baixo",
        "Acenda o FAROL ALTO", "Apague o farol alto",
        "Acenda o FAROL DE NEBLINA (se tiver)", "Apague o farol de neblina",
        "Ligue a SETA ESQUERDA", "Desligue a seta esquerda",
        "Ligue a SETA DIREITA", "Desligue a seta direita",
        "Ligue o PISCA-ALERTA", "Desligue o pisca-alerta",
        "PISE no freio", "SOLTE o freio",
        "PUXE o freio de mão", "SOLTE o freio de mão",
        "Pé na embreagem e ENGATE A RÉ", "Tire a ré (ponto morto)",
        "Abra o VIDRO do motorista até a metade", "Feche o vidro do motorista",
        "Coloque o CINTO do motorista", "Tire o cinto",
        "Ligue a LUZ INTERNA (teto)", "Desligue a luz interna",
        "Fim: deixe tudo parado mais 20 segundos (pressão dos pneus)"
    )

    /** Gravação curta do seletor 4x4 (09/12/2026): o modo engatado aparece na rede da carroceria? */
    val PASSOS_4X4 = listOf(
        "Motor ligado, parado, em 2H. Espere uns 10 segundos",
        "Gire o seletor para 4H (espere a luz do painel parar de piscar)", "Volte para 2H",
        "Pé na embreagem, PONTO MORTO, parado: gire para 4L (espere a luz firmar)", "Volte para 2H (ainda em ponto morto)",
        "Gire para 4H de novo", "Volte para 2H",
        "Fim: deixe parado mais 10 segundos"
    )
    // Procura sensor de aceleração/inclinação do controle de estabilidade (parado em rampas + acelerar/frear/curva).
    val PASSOS_INCLINA = listOf(
        "Parado num lugar PLANO, freio de mão puxado. Espere 10 segundos",
        "Pare numa SUBIDA com a frente para CIMA, freio de mão. Espere 10 segundos",
        "Pare numa DESCIDA com a frente para BAIXO, freio de mão. Espere 10 segundos",
        "Pare com o lado do MOTORISTA mais ALTO (roda no meio-fio ou rua inclinada de lado). Espere 10 segundos",
        "Pare com o lado do PASSAGEIRO mais ALTO. Espere 10 segundos",
        "Numa reta segura: acelere bem até uns 40 km/h e FREIE firme até parar",
        "Faça uma curva fechada devagar para a ESQUERDA e depois para a DIREITA",
        "Fim: parado no plano, espere 10 segundos"
    )
    @Volatile var passosAtuais: List<String> = PASSOS

    private val hex = Regex("^[0-9A-F]+$")

    // Comandos do adaptador que só leem ou ajustam o próprio adaptador (nada que mande mensagem para o carro).
    private val atLivres = Regex(
        "^AT(I|RV|DPN?|Z|WS|E[01]|L[01]|S[01]|H[01]|D[01]|D|AT[0-2]|CAF[01]|CSM1|MA|AR|AL|NL|" +
        "SP[0-9A-C]|TP[0-9A-C]|ST[0-9A-F]{2}|SH[0-9A-F]{3}|SH[0-9A-F]{6}|SH[0-9A-F]{8}|CRA[0-9A-FX]*|" +
        "CF[0-9A-F]{3,8}|CM[0-9A-F]{3,8}|@1|DESC)$")
    private val stLivres = Regex("^ST(I|DI|IX|SN|PRS?|P\\d{1,3}|PBR\\d+|MA|CSWM\\d|FCP|FCB|FCFC|FAP[0-9A-F,X]*|FAB[0-9A-F,X]*)$")

    // Serviços de diagnóstico que só LEEM. Nunca: 04 (apagar), 14, 10, 11, 27, 2E, 2F, 31, 34-37, 3B, 85.
    private val servicosLeitura = setOf("01", "02", "03", "07", "09", "0A", "1A", "21", "22", "19")
    private val sub19Leitura = setOf("01", "02", "03", "04", "06", "0A")

    /** O PC (ou quem estiver na rede) só pode mandar comandos desta lista. */
    fun permitido(cmd: String): Boolean {
        val c = cmd.uppercase().replace(" ", "")
        if (c.isEmpty()) return false
        if (c.startsWith("AT")) return atLivres.matches(c)
        if (c.startsWith("ST")) return stLivres.matches(c)
        if (!hex.matches(c) || c.length % 2 != 0 || c.length > 16) return false
        val servico = c.substring(0, 2)
        if (servico !in servicosLeitura) return false
        if (servico == "19") return c.length >= 4 && c.substring(2, 4) in sub19Leitura
        return true
    }

    /** Comandos que mudam o adaptador: depois deles é preciso voltar o adaptador ao normal. */
    fun mudaAdaptador(cmd: String): Boolean {
        val c = cmd.uppercase().replace(" ", "")
        return (c.startsWith("AT") || c.startsWith("ST")) &&
            c !in setOf("ATI", "ATRV", "ATDP", "ATDPN", "AT@1", "ATDESC", "STI", "STDI", "STIX", "STSN", "STPR", "STPRS")
    }

    /** Separa uma linha do monitor em (ID, dados). "7E8 03 41 0C" ou "10 24 20 40 01 02" (29 bits). */
    fun quadro(linha: String): Pair<String, String>? {
        val compacto = linha.trim().uppercase()
        if (compacto.isNotEmpty() && !compacto.contains(' ') && hex.matches(compacto)) {
            // Sem espaços (ATS0): 29 bits = 8 dígitos de ID (tamanho par); 11 bits = 3 dígitos (tamanho ímpar).
            val n = if (compacto.length % 2 == 0) 8 else 3
            if (compacto.length < n || compacto.length > n + 16) return null
            return compacto.substring(0, n) to compacto.substring(n).chunked(2).joinToString(" ")
        }
        val t = compacto.split(Regex("\\s+"))
        if (t.isEmpty() || t.any { !hex.matches(it) }) return null
        if (t[0].length == 3) return t[0] to t.drop(1).joinToString(" ")
        if (t.size >= 4 && t.take(4).all { it.length == 2 }) return t.take(4).joinToString("") to t.drop(4).joinToString(" ")
        return null
    }
}
