package com.centrals10.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RadaresTest {
    @Test fun limites() {
        assertEquals(60, Radares.limite("60"))
        assertEquals(80, Radares.limite("80 km/h"))
        assertNull(Radares.limite("BR:urban"))
        assertNull(Radares.limite(null))
    }

    @Test fun direcoes() {
        assertEquals(90.0, Radares.direcao("90")!!, 0.01)
        assertEquals(45.0, Radares.direcao("NE")!!, 0.01)
        assertNull(Radares.direcao("forward"))
    }
}
