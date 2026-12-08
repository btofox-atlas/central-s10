package com.centrals10.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EscutaTest {
    @Test fun leituraPermitida() {
        for (c in listOf("ATI", "AT RV", "STI", "STDI", "STPRS", "STP 61", "ATSP6", "ATSH7E0", "0100", "010C", "03", "07", "0A", "0902", "22F190", "1902FF", "ATCSM1", "STMA", "ATMA"))
            assertTrue(c, Escuta.permitido(c))
    }

    @Test fun nadaQueMudeOCarro() {
        for (c in listOf("04", "14FFFFFF", "1003", "1101", "2701", "2EF190AA", "2F0001", "3101FF00", "3B00", "340000", "85", "1914", "ATCSM0", "ATWM8110F101", "ATPP0CSV0A", "STSAVE", "", "rm -rf"))
            assertFalse(c, Escuta.permitido(c))
    }

    @Test fun quadro11e29Bits() {
        assertEquals("7E8" to "03 41 0C 1A", Escuta.quadro("7E8 03 41 0C 1A"))
        assertEquals("10242040" to "01 02", Escuta.quadro("10 24 20 40 01 02"))
        assertEquals("10240040" to "80 00 88 01 15 84 00 00", Escuta.quadro("102400408000880115840000"))
        assertEquals("7E8" to "03 41 0C 1A", Escuta.quadro("7E803410C1A"))
        assertNull(Escuta.quadro("13FFE040RTR"))
        assertNull(Escuta.quadro("BUFFER FULL"))
        assertNull(Escuta.quadro("?"))
    }

    @Test fun mudaAdaptador() {
        assertTrue(Escuta.mudaAdaptador("STP 61"))
        assertFalse(Escuta.mudaAdaptador("STPRS"))
        assertFalse(Escuta.mudaAdaptador("010C"))
    }
}
