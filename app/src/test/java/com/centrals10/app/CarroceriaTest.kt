package com.centrals10.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mensagens reais gravadas na S10 em 08/12/2026. */
class CarroceriaTest {
    @Test fun portas() {
        val e = Carroceria.Estado()
        Carroceria.aplicar(e, "0C630040", "81", 1000)
        assertEquals(0, e.portaAberta())
        Carroceria.aplicar(e, "0C630040", "80", 2000)
        Carroceria.aplicar(e, "0C2F8040", "01", 3000)
        assertEquals(2, e.portaAberta())
        Carroceria.aplicar(e, "0C2F8040", "00", 4000)
        assertNull(e.portaAberta())
    }

    @Test fun travas() {
        val e = Carroceria.Estado()
        Carroceria.aplicar(e, "0C414040", "00017A01", 1)
        assertEquals(true, e.travado)
        Carroceria.aplicar(e, "0C414040", "0000FA01", 2)
        assertEquals(false, e.travado)
    }

    @Test fun luzes() {
        val e = Carroceria.Estado()
        Carroceria.aplicar(e, "1020C040", "000000400 1".replace(" ", ""), 1)
        assertEquals(false, e.luzes)
        Carroceria.aplicar(e, "1020C040", "004004C001", 2)
        assertEquals(true, e.luzes); assertEquals(false, e.farolAlto)
        Carroceria.aplicar(e, "1020C040", "006014C002", 3)
        assertEquals(true, e.farolAlto)
        Carroceria.aplicar(e, "1020C040", "00C004C001", 4)
        assertEquals(true, e.freio)
        Carroceria.aplicar(e, "1020C040", "004006C001", 5)
        assertEquals(true, e.re); assertEquals(false, e.freio)
    }

    @Test fun setasEAlerta() {
        val e = Carroceria.Estado()
        Carroceria.aplicar(e, "1020C040", "204004E001", 10)
        assertTrue(e.setaEsq); assertFalse(e.setaDir); assertEquals(10L, e.piscaHora)
        Carroceria.aplicar(e, "1020C040", "404004C201", 20)
        assertTrue(e.setaDir)
        Carroceria.aplicar(e, "1020C040", "044004E201", 30)
        assertTrue(e.alerta)
        Carroceria.aplicar(e, "1020C040", "004004C001", 40)
        assertFalse(e.setaEsq || e.setaDir || e.alerta)
    }

    @Test fun resumo() {
        val e = Carroceria.Estado()
        assertNull(Carroceria.resumo(e, 1000))
        Carroceria.aplicar(e, "0C2F6040", "01", 1000)
        Carroceria.aplicar(e, "0C414040", "0000FA01", 1000)
        assertEquals("🚪 Porta do passageiro aberta · 🔓 Destravada", Carroceria.resumo(e, 1500))
    }

    @Test fun ignoraOutros() {
        assertFalse(Carroceria.aplicar(Carroceria.Estado(), "10240040", "8000880115790000", 1))
    }
}
