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
}
