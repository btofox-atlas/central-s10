package com.centrals10.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnvioTest {
    @Test fun pedacoTerminaEmLinha() {
        assertEquals("aaa\nbbb\n", Envio.pedaco("aaa\nbbb\nccc\n", 10))
        assertEquals("curto", Envio.pedaco("curto", 10))
    }

    @Test fun tiraOMandadoNormal() {
        assertEquals("c\n", Envio.semOMandado("a\nb\nc\n", "a\nb\n"))
    }

    @Test fun tiraOMandadoDepoisDoCorte() {
        val linhas = (1..200).joinToString("") { "linha $it ....................\n" }
        val mandado = Envio.pedaco(linhas, 3000)
        val cortado = linhas.substring(1000) + "nova\n"   // o começo foi cortado e chegou linha nova
        val r = Envio.semOMandado(cortado, mandado)
        assertTrue(r.endsWith("nova\n"))
        assertFalse(r.contains(mandado.lines().filter { it.isNotEmpty() }.last() + "\n" + mandado.lines().filter { it.isNotEmpty() }.last()))
        assertEquals(linhas.substring(mandado.length) + "nova\n", r)
    }

    @Test fun ruidoFiltrado() {
        assertTrue(LogSistema.RUIDO.containsMatchIn("12-16 08:31:49.767   854   885 W BroadcastQueue: Background execution"))
        assertFalse(LogSistema.RUIDO.containsMatchIn("12-16 08:31:49.767   854   885 I bt_stack: btm_sec"))
    }
}
