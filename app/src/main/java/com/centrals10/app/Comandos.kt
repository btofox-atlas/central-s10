package com.centrals10.app

import java.text.Normalizer

/**
 * Assistente "S10, ...": transforma a frase reconhecida em um comando. Puro (sem Android), testado em ComandosTest.
 */
object Comandos {
    sealed class Cmd {
        data class Portao(val qual: String?) : Cmd()          // "casa", "barracao" ou null (o único / o primeiro)
        data class Aqui(val nome: String) : Cmd()            // "aqui é o barracão": guarda o lugar com esse nome
        data class Ir(val destino: String) : Cmd()           // lugar guardado (casa, barracao...) ou busca no Waze
        data class Tocar(val busca: String) : Cmd()
        object Continuar : Cmd()
        object Pausar : Cmd()
        object Proxima : Cmd()
        object Anterior : Cmd()
        data class Volume(val passo: Int) : Cmd()
        object Diesel : Cmd()
        object Pneus : Cmd()
        object Bateria : Cmd()
        object Motor : Cmd()
        data class Pagina(val nome: String) : Cmd()         // offroad, viagem, pneus, obd, inicio
        object Cancelar : Cmd()
        data class NaoEntendi(val frase: String) : Cmd()
    }

    /** minúsculas, sem acento, sem pontuação, espaços simples */
    fun simples(t: String): String =
        Normalizer.normalize(t.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
            .replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()

    // "S10" chega de vários jeitos no reconhecimento
    private val chamada = Regex("^(ok |oi |ei |e )?(s ?10|s ?dez|esse ?dez|esse ?10|es ?dez|e dez|s10|central)\\b ?")
    private val cortesia = Regex("^(por favor |pf |me faz um favor )|( por favor)$")

    fun interpretar(frase: String): Cmd {
        var t = simples(frase)
        t = t.replace(chamada, "").replace(cortesia, "").trim()
        if (t.isEmpty()) return Cmd.NaoEntendi(frase)

        if (Regex("^(cancela|cancelar|nada|esquece|deixa|deixa pra la|para de ouvir|fecha|fechar|sair|obrigado)$").containsMatchIn(t)) return Cmd.Cancelar

        // Portão
        if (Regex("\\bport(ao|oes|a o)\\b").containsMatchIn(t)) {
            val qual = when {
                Regex("\\bbarrac(ao|oes|a o)\\b|\\bgalpao\\b").containsMatchIn(t) -> "barracao"
                Regex("\\bcasa\\b").containsMatchIn(t) -> "casa"
                else -> null
            }
            return Cmd.Portao(qual)
        }

        // Lugares guardados ("aqui é minha casa", "aqui é o barracão") e ir até eles
        val aqui = Regex("^(aqui e|aqui eh|aqui fica|esse lugar e|este lugar e|(salvar?|salva|guardar?|guarda|marcar?|marca|grava|gravar)( aqui| esse lugar| este lugar| o lugar)?( como)?) (.+)$")
        aqui.find(t)?.let { m ->
            val nome = lugar(m.groupValues[5])
            if (nome.isNotEmpty() && !Regex("\\b(leva|leve|levar|ir|vai|vamos|rota|navegar|navega)\\b").containsMatchIn(t)) return Cmd.Aqui(nome)
        }
        val ir = Regex("^(me )?(leva|leve|levar|levar me|ir|vai|vamos|va|rota|navegar|navega|navegacao|caminho|dirigir)( me)?( ate| para| pra| pro| pra a| para a| para o| a| ao| no| na)?\\b ?(.*)$")
        ir.find(t)?.let { m ->
            val dest = lugar(m.groupValues[5])
            return if (dest.isEmpty()) Cmd.NaoEntendi(frase) else Cmd.Ir(dest)
        }
        if (Regex("^(minha )?casa$").matches(t)) return Cmd.Ir("casa")

        // Volume
        if (Regex("\\bvolume\\b|\\bmais alto\\b|\\bmais baixo\\b").containsMatchIn(t)) {
            val menos = Regex("\\b(abaixa|abaixar|baixa|baixar|diminui|diminuir|menos|mais baixo)\\b").containsMatchIn(t)
            return Cmd.Volume(if (menos) -2 else 2)
        }

        // Música
        if (Regex("^(pausa|pausar|pause|para a musica|parar a musica|para musica|silencio)\\b").containsMatchIn(t)) return Cmd.Pausar
        if (Regex("^(proxima|pula|pular|passa|avanca|avancar)\\b").containsMatchIn(t)) return Cmd.Proxima
        if (Regex("^(anterior|volta a musica|voltar a musica|musica anterior)\\b").containsMatchIn(t)) return Cmd.Anterior
        Regex("^(tocar|toca|toque|coloca|colocar|bota|botar|poe|por|play|ouvir|escutar)\\b ?(.*)$").find(t)?.let { m ->
            val q = m.groupValues[2].replace(Regex("^(a musica|uma musica|musica|um som|som)\\b ?"), "").trim()
            return if (q.isEmpty() || q == "a" || q == "de novo") Cmd.Continuar else Cmd.Tocar(q)
        }
        if (Regex("^(continua|continuar|volta a tocar|despausa|solta o som)\\b").containsMatchIn(t)) return Cmd.Continuar

        // Telas
        if (Regex("\\b(off ?road|inclinacao|inclinometro|4x4|tracao)\\b").containsMatchIn(t) && Regex("^(abre|abrir|abra|mostra|mostrar|tela)").containsMatchIn(t)) return Cmd.Pagina("offroad")
        if (Regex("^(abre|abrir|abra|mostra|mostrar)\\b.*\\b(viagem|trajeto|consumo)\\b").containsMatchIn(t)) return Cmd.Pagina("viagem")
        if (Regex("^(abre|abrir|abra|mostra|mostrar)\\b.*\\b(obd|painel|codigos?|motor)\\b").containsMatchIn(t)) return Cmd.Pagina("obd")
        if (Regex("^(abre|abrir|abra|mostra|mostrar)\\b.*\\bpneus?\\b").containsMatchIn(t)) return Cmd.Pagina("pneus")
        if (Regex("^(abre|abrir|abra|mostra|mostrar|volta)\\b.*\\b(inicio|tela inicial)\\b").containsMatchIn(t)) return Cmd.Pagina("inicio")

        // Perguntas sobre o carro
        if (Regex("\\b(diesel|combustivel|tanque|autonomia|abastecer)\\b").containsMatchIn(t)) return Cmd.Diesel
        if (Regex("\\b(pneus?|calibragem|calibrado|calibrados)\\b").containsMatchIn(t)) return Cmd.Pneus
        if (Regex("\\b(bateria|tensao|voltagem)\\b").containsMatchIn(t)) return Cmd.Bateria
        if (Regex("\\b(temperatura|motor|aquecido|esquentando)\\b").containsMatchIn(t)) return Cmd.Motor

        return Cmd.NaoEntendi(frase)
    }

    /** Nome do lugar sem artigos/possessivos: "o meu barracão" -> "barracao", "minha casa" -> "casa". */
    fun lugar(t: String): String =
        simples(t).replace(Regex("^((o|a|os|as|um|uma|ate|para|pra|pro)\\s+)*((meu|minha|nosso|nossa)\\s+)?"), "").trim()

    /** "1 psi = 6,895 kPa" */
    fun psi(kpa: Int) = Math.round(kpa / 6.895).toInt()

    /**
     * O reconhecimento devolve várias opções do que ouviu (a 1ª é a mais provável). Com o barulho do motor a 1ª às vezes
     * sai errada e a certa vem em 2º/3º: pega a primeira que faz sentido (sim/não na pergunta do portão; um comando conhecido).
     */
    fun melhor(opcoes: List<String>, pergunta: Boolean): String? {
        val boas = opcoes.filter { it.isNotBlank() }
        if (boas.isEmpty()) return null
        val achou = if (pergunta) boas.firstOrNull { ehSim(it) || Regex("\\b(nao|cancela|deixa)\\b").containsMatchIn(simples(it)) }
                    else boas.firstOrNull { interpretar(it) !is Cmd.NaoEntendi }
        return achou ?: boas.first()
    }

    /** Respostas que valem como "sim" para a pergunta do portão ("não" ganha: "não abre" = não). */
    fun ehSim(t: String?): Boolean {
        val s = Comandos.simples(t ?: return false)
        if (Regex("\\b(nao|cancela|deixa)\\b").containsMatchIn(s)) return false
        return Regex("\\b(sim|abre|abrir|abra|pode|isso|quero|claro|manda|bora|ok)\\b").containsMatchIn(s)
    }
}
