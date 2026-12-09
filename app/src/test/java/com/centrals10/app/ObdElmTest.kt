package com.centrals10.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ObdElmTest {
    private val cr = "\r"

    @Test fun rotacaoComCabecalho() {
        val m = ObdElm.mensagens("7E8 04 41 0C 1A F8 $cr$cr")
        assertEquals(1726.0, ObdElm.valorPid(0x0C, ObdElm.doMotor(m))!!, 0.01)
    }

    @Test fun temperaturaDoMotor() {
        val m = ObdElm.mensagens("SEARCHING...${cr}7E8 03 41 05 7B$cr")
        assertEquals(83.0, ObdElm.valorPid(0x05, ObdElm.doMotor(m))!!, 0.01)
    }

    @Test fun doisModulosEscolheOMotor() {
        val m = ObdElm.mensagens("7E9 03 41 0D 10${cr}7E8 03 41 0D 3C$cr")
        assertEquals(60.0, ObdElm.valorPid(0x0D, ObdElm.doMotor(m))!!, 0.01)
    }

    @Test fun pidsSuportados() {
        val m = ObdElm.mensagens("7E8 06 41 00 98 3B 80 13")
        val s = ObdElm.pidsSuportados(0, ObdElm.doMotor(m))
        assertTrue(0x01 in s && 0x04 in s && 0x05 in s && 0x0B in s && 0x0C in s && 0x0D in s && 0x20 in s)
        assertTrue(0x02 !in s)
    }

    @Test fun codigosUmQuadro() {
        val m = ObdElm.mensagens("7E8 06 43 02 04 01 C1 55")
        assertEquals(listOf("P0401", "U0155"), ObdElm.codigos(m["7E8"], 3))
    }

    @Test fun codigosVariosQuadros() {
        // 5 códigos = 12 bytes: quadro inicial + 1 seguinte
        val r = "7E8 10 0C 43 05 00 87 02 99${cr}7E8 21 24 63 C0 73 05 62 00$cr"
        assertEquals(listOf("P0087", "P0299", "P2463", "U0073", "P0562"), ObdElm.codigos(ObdElm.mensagens(r)["7E8"], 3))
    }

    @Test fun semCodigos() {
        assertEquals(emptyList<String>(), ObdElm.codigos(ObdElm.doMotor(ObdElm.mensagens("7E8 02 43 00")), 3))
    }

    @Test fun descricoes() {
        assertTrue(ObdDescricao.descricao("U0155").contains("PAINEL"))
        assertTrue(ObdDescricao.daAnulacao("P2463"))
        assertTrue(ObdDescricao.descricao("P1234").contains("fabricante"))
    }

    @Test fun pressaoDoTurboPid70() {
        // suporte A=03 (comandada e real), comandada 0x0FA0/32=125 kPa, real 0x1068/32=131.25 kPa
        val m = ObdElm.mensagens("7E8 0A 41 70 03 0F A0 10 68 00 00 00")
        assertEquals(131.25, ObdElm.valorPid(0x70, ObdElm.doMotor(m))!!, 0.01)
    }

    @Test fun pressaoPid87() {
        val m = ObdElm.mensagens("7E8 07 41 87 01 0B B8 00 00")
        assertEquals(93.75, ObdElm.valorPid(0x87, ObdElm.doMotor(m))!!, 0.01)
    }

    @Test fun luzDeInjecao() {
        val acesa = ObdElm.statusMil(ObdElm.doMotor(ObdElm.mensagens("7E8 06 41 01 82 07 E5 00")))!!
        assertTrue(acesa.first); assertEquals(2, acesa.second)
        val apagada = ObdElm.statusMil(ObdElm.doMotor(ObdElm.mensagens("7E8 06 41 01 00 07 E5 00")))!!
        assertTrue(!apagada.first)
    }

    @Test fun avaliacaoDaBateria() {
        assertEquals("bateria boa", Vigia.avaliarPartida(10.4).first)
        assertEquals("bateria no limite", Vigia.avaliarPartida(9.8).first)
        assertTrue(Vigia.avaliarPartida(9.1).second)
        assertEquals("baixa", Vigia.avaliarRepouso(11.8))
        assertEquals("boa", Vigia.avaliarRepouso(12.6))
    }

    // TR4 2010 (K-line, cabeçalho desligado com ATH0): "41 0C 1A F8" e códigos em blocos de 7 bytes
    @Test fun kLineSemCabecalho() {
        val m = ObdElm.mensagens("41 0C 1A F8 $cr$cr")
        assertEquals(1726.0, ObdElm.valorPid(0x0C, ObdElm.doMotor(m))!!, 0.01)
        val c = ObdElm.doMotor(ObdElm.mensagens("43 01 33 00 00 00 00${cr}43 01 71 03 00 00 00$cr"))
        assertEquals(listOf("P0133", "P0171", "P0300"), ObdElm.codigos(c, 3, can = false))
        assertEquals(emptyList<String>(), ObdElm.codigos(ObdElm.doMotor(ObdElm.mensagens("43 00 00 00 00 00 00")), 3, can = false))
    }
}
