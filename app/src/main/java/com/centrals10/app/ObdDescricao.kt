package com.centrals10.app

/**
 * Descrição em português dos códigos de defeito mais comuns (genéricos e da S10 2.8 diesel).
 * Os ligados a DPF/EGR são marcados: podem ser resto da anulação feita no remap.
 * Não esconde nem apaga nada: só explica.
 */
object ObdDescricao {
    private val tabela = mapOf(
        // Ar, turbo, admissão
        "P0100" to "Sensor de fluxo de ar (MAF): circuito",
        "P0101" to "Sensor de fluxo de ar (MAF): leitura fora do esperado",
        "P0102" to "Sensor de fluxo de ar (MAF): sinal baixo",
        "P0103" to "Sensor de fluxo de ar (MAF): sinal alto",
        "P0106" to "Sensor de pressão do coletor (MAP): leitura fora do esperado",
        "P0107" to "Sensor de pressão do coletor (MAP): sinal baixo",
        "P0108" to "Sensor de pressão do coletor (MAP): sinal alto",
        "P0112" to "Sensor de temperatura do ar de admissão: sinal baixo",
        "P0113" to "Sensor de temperatura do ar de admissão: sinal alto",
        "P0117" to "Sensor de temperatura do motor: sinal baixo",
        "P0118" to "Sensor de temperatura do motor: sinal alto",
        "P0128" to "Motor demorando a esquentar (termostato?)",
        "P0234" to "Turbo: pressão acima do limite (sobrepressão)",
        "P0236" to "Sensor de pressão do turbo: leitura fora do esperado",
        "P0237" to "Sensor de pressão do turbo: sinal baixo",
        "P0238" to "Sensor de pressão do turbo: sinal alto",
        "P0299" to "Turbo: pressão abaixo do esperado (falta de pressão)",
        "P0045" to "Atuador da geometria variável do turbo: circuito",
        "P003A" to "Posição da geometria do turbo: fora do esperado",
        "P2262" to "Pressão do turbo não detectada (mecânico)",
        "P2263" to "Turbo: desempenho do sistema",
        // Combustível / diesel
        "P0087" to "Pressão do combustível no rail baixa",
        "P0088" to "Pressão do combustível no rail alta",
        "P0089" to "Regulador de pressão do combustível: desempenho",
        "P0090" to "Regulador de pressão do combustível: circuito",
        "P0093" to "Vazamento grande no sistema de combustível",
        "P0190" to "Sensor de pressão do rail: circuito",
        "P0191" to "Sensor de pressão do rail: leitura fora do esperado",
        "P0192" to "Sensor de pressão do rail: sinal baixo",
        "P0193" to "Sensor de pressão do rail: sinal alto",
        "P0201" to "Bico injetor 1: circuito",
        "P0202" to "Bico injetor 2: circuito",
        "P0203" to "Bico injetor 3: circuito",
        "P0204" to "Bico injetor 4: circuito",
        "P0263" to "Cilindro 1: contribuição/balanço",
        "P0266" to "Cilindro 2: contribuição/balanço",
        "P0269" to "Cilindro 3: contribuição/balanço",
        "P0272" to "Cilindro 4: contribuição/balanço",
        "P0300" to "Falha de combustão em vários cilindros",
        "P0335" to "Sensor de rotação (virabrequim): circuito",
        "P0336" to "Sensor de rotação (virabrequim): sinal fora do esperado",
        "P0340" to "Sensor de fase (comando): circuito",
        "P0016" to "Sincronismo virabrequim x comando fora",
        "P0380" to "Velas aquecedoras: circuito",
        "P0381" to "Luz das velas aquecedoras: circuito",
        "P0670" to "Módulo das velas aquecedoras: circuito",
        "P0671" to "Vela aquecedora 1: circuito",
        "P0672" to "Vela aquecedora 2: circuito",
        "P0673" to "Vela aquecedora 3: circuito",
        "P0674" to "Vela aquecedora 4: circuito",
        "P0683" to "Comunicação módulo das velas x central do motor",
        "P2146" to "Bicos injetores (grupo A): alimentação",
        "P2149" to "Bicos injetores (grupo B): alimentação",
        // Elétrica
        "P0560" to "Tensão do sistema (bateria) fora do normal",
        "P0562" to "Tensão do sistema (bateria) baixa",
        "P0563" to "Tensão do sistema (bateria) alta",
        "P0606" to "Central do motor: falha interna",
        "P0620" to "Alternador: circuito de controle",
        "P0621" to "Luz do alternador: circuito",
        "P0622" to "Alternador: campo/controle",
        "P0641" to "Alimentação de referência A dos sensores (5 V)",
        "P0651" to "Alimentação de referência B dos sensores (5 V)",
        "P0697" to "Alimentação de referência C dos sensores (5 V)",
        // Velocidade, pedal, câmbio
        "P0500" to "Sensor de velocidade do veículo",
        "P0502" to "Sensor de velocidade do veículo: sinal baixo",
        "P0504" to "Interruptor do freio: sinais A/B não batem",
        "P0571" to "Interruptor do freio: circuito",
        "P0704" to "Interruptor da embreagem: circuito",
        "P0833" to "Interruptor da embreagem (fim de curso): circuito",
        "P2122" to "Pedal do acelerador sensor 1: sinal baixo",
        "P2123" to "Pedal do acelerador sensor 1: sinal alto",
        "P2127" to "Pedal do acelerador sensor 2: sinal baixo",
        "P2128" to "Pedal do acelerador sensor 2: sinal alto",
        "P2138" to "Pedal do acelerador: sensores 1 e 2 não batem",
        "P0700" to "Câmbio automático pediu luz de injeção",
        // Arrefecimento / óleo
        "P0217" to "Motor superaquecendo",
        "P0480" to "Eletroventilador 1: circuito",
        "P0520" to "Sensor de pressão do óleo: circuito",
        "P0524" to "Pressão do óleo baixa",
        "P0526" to "Sensor de rotação do ventilador: circuito",
        // EGR (anulada no remap)
        "P0400" to "EGR: fluxo",
        "P0401" to "EGR: fluxo insuficiente",
        "P0402" to "EGR: fluxo excessivo",
        "P0403" to "EGR: circuito da válvula",
        "P0404" to "EGR: desempenho da válvula",
        "P0405" to "EGR: sensor de posição, sinal baixo",
        "P0406" to "EGR: sensor de posição, sinal alto",
        "P0409" to "EGR: sensor, circuito",
        "P042E" to "EGR: válvula travada aberta",
        "P0489" to "EGR: circuito, sinal baixo",
        "P0490" to "EGR: circuito, sinal alto",
        "P046C" to "EGR: sensor de posição, desempenho",
        "P2413" to "EGR: desempenho do sistema",
        "P2457" to "Arrefecedor da EGR: desempenho",
        // DPF / escapamento (anulado no remap)
        "P2002" to "DPF (filtro de partículas): eficiência baixa",
        "P2032" to "Sensor de temperatura do escapamento 2: sinal baixo",
        "P2033" to "Sensor de temperatura do escapamento 2: sinal alto",
        "P0544" to "Sensor de temperatura do escapamento 1: circuito",
        "P0545" to "Sensor de temperatura do escapamento 1: sinal baixo",
        "P0546" to "Sensor de temperatura do escapamento 1: sinal alto",
        "P2452" to "Sensor de pressão diferencial do DPF: circuito",
        "P2453" to "Sensor de pressão diferencial do DPF: desempenho",
        "P2454" to "Sensor de pressão diferencial do DPF: sinal baixo",
        "P2455" to "Sensor de pressão diferencial do DPF: sinal alto",
        "P2458" to "DPF: tempo de regeneração",
        "P2459" to "DPF: regenerações muito frequentes",
        "P2463" to "DPF: acúmulo de fuligem",
        "P244A" to "DPF: pressão diferencial baixa",
        "P244B" to "DPF: pressão diferencial alta",
        "P242F" to "DPF: restrição por cinzas",
        "P1404" to "EGR: válvula não fecha (específico GM)",
        // Comunicação (rede)
        "U0001" to "Rede CAN de alta velocidade: comunicação",
        "U0073" to "Barramento de comunicação desligado (bus off)",
        "U0100" to "Perdeu comunicação com a central do motor",
        "U0101" to "Perdeu comunicação com o câmbio",
        "U0121" to "Perdeu comunicação com o ABS",
        "U0131" to "Perdeu comunicação com a direção elétrica",
        "U0140" to "Perdeu comunicação com o módulo da carroceria (BCM)",
        "U0151" to "Perdeu comunicação com o airbag",
        "U0155" to "Perdeu comunicação com o PAINEL de instrumentos",
        "U0168" to "Perdeu comunicação com o módulo de segurança (imobilizador)",
        "U0184" to "Perdeu comunicação com o rádio",
        "U0401" to "Dados inválidos recebidos da central do motor",
        "U0415" to "Dados inválidos recebidos do ABS",
        "U0422" to "Dados inválidos recebidos do módulo da carroceria",
        "U0423" to "Dados inválidos recebidos do painel de instrumentos",
    )

    private val anulacao = setOf(
        "P0400", "P0401", "P0402", "P0403", "P0404", "P0405", "P0406", "P0409", "P042E", "P0489", "P0490",
        "P046C", "P2413", "P2457", "P1404",
        "P2002", "P2032", "P2033", "P0544", "P0545", "P0546", "P2452", "P2453", "P2454", "P2455",
        "P2458", "P2459", "P2463", "P244A", "P244B", "P242F",
    )

    fun descricao(codigo: String): String = tabela[codigo.uppercase()] ?: generica(codigo.uppercase())

    /** Código que pode ser resto da anulação do DPF/EGR (o caminho é voltar ao preparador). */
    fun daAnulacao(codigo: String) = codigo.uppercase() in anulacao

    /** Ligado ao problema do painel apagando (comunicação / tensão). */
    fun daRede(codigo: String) = codigo.startsWith("U") || codigo in setOf("P0560", "P0562", "P0563")

    private fun generica(c: String): String {
        if (c.length != 5) return "Código desconhecido"
        val sistema = when (c[0]) {
            'P' -> "motor/câmbio"
            'C' -> "chassi (freio, direção, suspensão)"
            'B' -> "carroceria (luzes, travas, painel)"
            'U' -> "comunicação entre módulos (rede)"
            else -> "?"
        }
        val tipo = if (c[1] == '0' || c[1] == '2') "genérico" else "do fabricante"
        val area = if (c[0] == 'P') when (c[2]) {
            '0', '1' -> ": mistura ar/combustível"
            '2' -> ": injeção/combustível"
            '3' -> ": ignição ou falha de combustão"
            '4' -> ": controle de emissões"
            '5' -> ": velocidade, marcha lenta ou entradas"
            '6' -> ": central do motor ou saídas"
            '7', '8', '9' -> ": câmbio"
            else -> ""
        } else ""
        return "Código $tipo de $sistema$area"
    }
}
