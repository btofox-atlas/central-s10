package com.centrals10.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PortaoGpsTest {
    @Test fun raioDaSaida() {
        assertEquals(80.0, PortaoGps.raioSaida("barracao"), 0.0)
        assertEquals(PortaoGps.PERTO_CASA, PortaoGps.raioSaida("casa"), 0.0)
        assertEquals(PortaoGps.PERTO, PortaoGps.perto("barracao"), 0.0)   // chegada continua 50 m
    }

    @Test fun saidaSoQuandoComecaASair() {
        assertFalse(PortaoGps.decidirSaida(true, 0.0, false, 3.0))     // ligado e parado (GPS variando)
        assertTrue(PortaoGps.decidirSaida(true, 0.0, true, 0.0))       // engatou a ré
        assertTrue(PortaoGps.decidirSaida(true, 4.0, false, 1.0))      // começou a andar
        assertTrue(PortaoGps.decidirSaida(true, 0.0, false, 12.0))     // andou devagar mais de 10 m
        assertFalse(PortaoGps.decidirSaida(false, 20.0, true, 50.0))   // não ligou perto do lugar
    }

    @Test fun variosAvisosDeLigarSaoUmaPartida() {
        val p = Partidas()
        p.desligou(); p.desligou(); p.desligou()   // DO_SHUTDOWN, ACC_OFF, DO_SLEEP
        p.ligou(); assertEquals(1, p.numero)       // DO_WAKEUP
        p.ligou(); p.ligou(); assertEquals(1, p.numero)   // ACC_ON e DO_WAKEUP_DOFUN: mesma partida
        p.desligou(); p.ligou(); assertEquals(2, p.numero)
    }

    @Test fun ligarSemTerVistoDesligarNaoRecomeca() {
        val p = Partidas()   // app recém-aberto (rádio reiniciou)
        p.ligou(); p.ligou(); assertEquals(0, p.numero)
    }

    @Test fun ligarEmCasaNaoPergunta() {
        // acabou de ligar, já em casa: não sabe se veio de longe -> não pergunta
        assertEquals(false to false, PortaoGps.decidir(null, 20.0, 10.0))
    }

    @Test fun saindoDeCasaNaoPergunta() {
        var arm: Boolean? = null
        for (d in listOf(10.0, 40.0, 100.0, 180.0)) {
            val (p, a) = PortaoGps.decidir(arm, d, 30.0); assertFalse(p); arm = a
        }
        assertEquals(false, arm)
    }

    @Test fun chegandoPerguntaUmaVez() {
        var arm: Boolean? = null
        var perguntas = 0
        for (d in listOf(2000.0, 900.0, 300.0, 120.0, 45.0, 20.0, 10.0, 60.0, 120.0)) {
            val (p, a) = PortaoGps.decidir(arm, d, 25.0); if (p) perguntas++; arm = a
        }
        assertEquals(1, perguntas)
        // afastou de novo e voltou: pergunta outra vez
        for (d in listOf(300.0, 40.0)) { val (p, a) = PortaoGps.decidir(arm, d, 25.0); if (p) perguntas++; arm = a }
        assertEquals(2, perguntas)
    }

    @Test fun paradoNaoPergunta() {
        assertFalse(PortaoGps.decidir(true, 30.0, 0.0).first)
        assertTrue(PortaoGps.decidir(true, 30.0, 5.0).first)
    }

    @Test fun doBarracaoParaCasa() {
        // casa a ~500 m do barracão: saindo do barracão já arma a casa e pergunta só a menos de 50 m dela
        var arm: Boolean? = null
        var perguntas = 0
        for (d in listOf(500.0, 400.0, 200.0, 100.0, 70.0)) { val (p, a) = PortaoGps.decidir(arm, d, 30.0); if (p) perguntas++; arm = a }
        assertEquals(0, perguntas)
        val (p, _) = PortaoGps.decidir(arm, 48.0, 15.0)
        assertTrue(p)
    }

    @Test fun distancia() {
        val d = PortaoGps.metros(-25.0, -50.0, -25.0027, -50.0)   // ~300 m ao sul
        assertTrue(d in 290.0..310.0)
    }

    @Test fun simOuNao() {
        for (t in listOf("sim", "Sim, abre", "pode abrir", "abre aí", "ok", "claro")) assertTrue(t, Comandos.ehSim(t))
        for (t in listOf("não", "não abre", "nao precisa", "deixa", "cancela", "", null, "qualquer coisa")) assertFalse("$t", Comandos.ehSim(t))
    }
}

class PiscadaDuplaTest {
    /** Tempos da gravação de 14/12/2026 (s): liga/desliga do farol alto em cada lampejo. */
    private fun rodar(p: Carroceria.PiscadaDupla, ev: List<Pair<Double, Boolean>>) =
        ev.count { (t, on) -> p.alto(on, (t * 1000).toLong()) }

    @Test fun gravacaoReal() {
        val ev = listOf(0.13 to true, 0.42 to false, 0.81 to true, 1.14 to false,       // dupla
                        7.33 to true, 7.61 to false, 7.82 to true, 8.12 to false,       // dupla
                        33.09 to true, 33.34 to false, 33.51 to true, 33.84 to false)   // dupla
        assertEquals(3, rodar(Carroceria.PiscadaDupla(), ev))
    }

    @Test fun umaPiscadaSoNaoConta() {
        assertEquals(0, rodar(Carroceria.PiscadaDupla(), listOf(1.0 to true, 1.3 to false, 5.0 to true, 5.3 to false)))
    }

    @Test fun farolAltoLigadoDeVerdadeNaoConta() {
        // liga o alto na estrada, desliga 20 s depois, e liga de novo: nada
        assertEquals(0, rodar(Carroceria.PiscadaDupla(), listOf(1.0 to true, 21.0 to false, 21.5 to true, 40.0 to false)))
    }

    @Test fun repeticaoDoMesmoEstadoNaoAtrapalha() {
        assertEquals(1, rodar(Carroceria.PiscadaDupla(), listOf(0.1 to true, 0.15 to true, 0.4 to false, 0.42 to false, 0.8 to true, 1.1 to false)))
    }
}

class MotorPelaCarroceriaTest {
    @Test fun temperaturaTensaoDaGravacao() {
        val e = Carroceria.Estado()
        Carroceria.aplicar(e, "102E0040", "3000B1289D914A50", 1000)   // b6 0x4A = 74 -> 34 °C adm, b7 0x50 = 80 -> 40 °C motor
        assertEquals(40.0, e.motorCan!!, 0.01)
        assertEquals(34.0, e.admCan!!, 0.01)
        Carroceria.aplicar(e, "10248040", "0000737D7FED00", 1000)       // b2 0x73 = 115 -> 14,375 V
        assertEquals(14.375, e.tensaoCan!!, 0.001)
    }

    @Test fun escalaDoColetor() {
        val r = ObdElm.doMotor(ObdElm.mensagens("7E8 06 41 4F 14 00 00 1E\r"))
        assertEquals(300.0, ObdElm.mapMaximo(r)!!, 0.01)
        // marcha lenta: 0B = 0x4B (75) -> 88 kPa, quase a pressão de fora (89)
        assertEquals(88.2, 75 * 300.0 / 255, 0.1)
        assertEquals(null, ObdElm.mapMaximo(ObdElm.doMotor(ObdElm.mensagens("7E8 06 41 4F 14 00 00 00\r"))))
    }

    @Test fun casaPerguntaA100Metros() {
        assertTrue(PortaoGps.decidir(true, 90.0, 40.0, PortaoGps.perto("casa")).first)
        assertFalse(PortaoGps.decidir(true, 90.0, 40.0, PortaoGps.perto("barracao")).first)
        assertTrue(PortaoGps.decidir(true, 45.0, 20.0, PortaoGps.perto("barracao")).first)
    }
}
