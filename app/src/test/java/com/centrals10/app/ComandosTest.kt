package com.centrals10.app

import com.centrals10.app.Comandos.Cmd
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ComandosTest {
    private fun c(f: String) = Comandos.interpretar(f)

    @Test fun portao() {
        assertEquals(Cmd.Portao(null), c("S10, abra o portão"))
        assertEquals(Cmd.Portao("casa"), c("esse dez abre o portão de casa"))
        assertEquals(Cmd.Portao("barracao"), c("Abrir o portão do barracão"))
        assertEquals(Cmd.Portao("casa"), c("fecha o portão da casa"))
    }

    @Test fun casa() {
        assertEquals(Cmd.Ir("casa"), c("S10, me leve para casa"))
        assertEquals(Cmd.Ir("casa"), c("me leva pra casa"))
        assertEquals(Cmd.Ir("casa"), c("rota para casa"))
        assertEquals(Cmd.Ir("casa"), c("ir para minha casa"))
        assertEquals(Cmd.Aqui("casa"), c("aqui é minha casa"))
        assertEquals(Cmd.Aqui("casa"), c("salvar aqui como casa"))
        assertEquals(Cmd.Aqui("barracao"), c("S10 aqui é o barracão"))
        assertEquals(Cmd.Ir("barracao"), c("me leva pro barracão"))
        assertEquals(Cmd.Aqui("fazenda do joao"), c("guarda aqui como fazenda do João"))
    }

    @Test fun destino() {
        assertEquals(Cmd.Ir("posto ipiranga"), c("me leva para o posto Ipiranga"))
        assertEquals(Cmd.Ir("ponta grossa"), c("navegar até Ponta Grossa"))
        assertEquals(Cmd.Ir("shopping palladium"), c("Ir pro Shopping Palladium"))
    }

    @Test fun musica() {
        assertEquals(Cmd.Tocar("legiao urbana"), c("S10 tocar Legião Urbana"))
        assertEquals(Cmd.Tocar("a playlist viagem"), c("toca a playlist viagem"))
        assertEquals(Cmd.Continuar, c("tocar música"))
        assertEquals(Cmd.Pausar, c("pausa"))
        assertEquals(Cmd.Proxima, c("próxima"))
        assertEquals(Cmd.Anterior, c("música anterior"))
        assertEquals(Cmd.Volume(2), c("aumenta o volume"))
        assertEquals(Cmd.Volume(-2), c("abaixa o volume"))
    }

    @Test fun perguntas() {
        assertEquals(Cmd.Diesel, c("quanto tem de diesel?"))
        assertEquals(Cmd.Pneus, c("como estão os pneus"))
        assertEquals(Cmd.Bateria, c("como está a bateria"))
        assertEquals(Cmd.Motor, c("qual a temperatura do motor"))
        assertEquals(Cmd.Pagina("offroad"), c("abrir o offroad"))
        assertEquals(Cmd.Pagina("pneus"), c("mostra os pneus"))
    }

    @Test fun outros() {
        assertEquals(Cmd.Cancelar, c("cancela"))
        assertEquals(Cmd.NaoEntendi("S10"), c("S10"))
        assertEquals(Cmd.NaoEntendi("qual a capital da frança"), c("qual a capital da frança"))
    }

    @Test fun melhorOpcaoDoReconhecimento() {
        // Pergunta do portão: a 1ª opção veio errada por causa do barulho, a 2ª é o "sim".
        assertEquals("sim", Comandos.melhor(listOf("assim", "sim", "sino"), true))
        assertEquals("não", Comandos.melhor(listOf("mão", "não"), true))
        assertEquals("assim", Comandos.melhor(listOf("assim", "sino"), true))   // nenhuma serve: fica a 1ª
        assertNull(Comandos.melhor(emptyList(), true))
        // Comando: pega a 1ª que é um comando conhecido.
        assertEquals("abre o portão de casa", Comandos.melhor(listOf("abre o porta de casa", "abre o portão de casa"), false))
    }
}
