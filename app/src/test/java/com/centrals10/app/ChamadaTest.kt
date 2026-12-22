package com.centrals10.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChamadaTest {
    // Números de exemplo (não são de ninguém).
    @Test fun permiteComOuSemDdd() {
        val lista = "11 98765-4321, 21 3333-4444"
        assertTrue(Chamada.permitido("+5511987654321", lista))
        assertTrue(Chamada.permitido("011987654321", lista))
        assertTrue(Chamada.permitido("987654321", lista))
        assertTrue(Chamada.permitido("2133334444", lista))
        assertFalse(Chamada.permitido("11912345678", lista))
        assertFalse(Chamada.permitido("", lista))
        assertFalse(Chamada.permitido("11987654321", ""))
    }

    @Test fun formata() {
        assertEquals("11 98765-4321", Chamada.formatar("+5511987654321"))
        assertEquals("21 3333-4444", Chamada.formatar("02133334444"))
    }
}
