package com.centrals10.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VinculoTest {
    private fun j(vararg p: Pair<String, String>) = JSONObject().apply { p.forEach { put(it.first, it.second) } }

    @Test fun radioRecusaCelularDeOutroCarro() {
        // central da TR4 recebendo o WhatsApp do celular da S10
        assertTrue(Vinculo.recusa("tr4", "idTr4", j("tipo" to "aviso", "deCarro" to "s10")) != null)
        assertTrue(Vinculo.recusa("s10", "idS10", j("deCarro" to "s10", "paraRadio" to "outro")) != null)
        assertNull(Vinculo.recusa("s10", "idS10", j("deCarro" to "s10", "paraRadio" to "idS10")))
        assertNull(Vinculo.recusa("s10", "idS10", j("tipo" to "ping")))   // celular antigo, sem marcas
    }

    @Test fun celularSoAceitaORadioDele() {
        assertFalse(Vinculo.ehMeu("s10", null, j("carro" to "tr4", "id" to "x")))
        assertFalse(Vinculo.ehMeu("s10", "idS10", j("carro" to "s10", "id" to "outro")))
        assertFalse(Vinculo.ehMeu("s10", null, j("ok" to "false", "erro" to Vinculo.OUTRO, "carro" to "s10")))
        assertFalse(Vinculo.ehMeu("s10", null, j("ok" to "true")))   // sem dizer o carro: não arrisca
        assertTrue(Vinculo.ehMeu("s10", null, j("carro" to "s10", "id" to "idS10")))
        assertTrue(Vinculo.ehMeu("s10", "idS10", j("carro" to "s10", "id" to "idS10")))
        assertTrue(Vinculo.ehMeu("s10", "idS10", j("carro" to "s10")))   // rádio antigo, sem número
        assertEquals(Vinculo.OUTRO, "outro_radio")
    }

    @Test fun erroDoProprioRadioNaoViraOutroRadio() {
        // 18/12/2026: resposta sem "carro" (erro) marcava o próprio rádio como "outro" e o destino nunca mais chegava
        assertFalse(Vinculo.deOutro("s10", "idS10", j("ok" to "false", "erro" to "java.lang.Exception")))
        assertTrue(Vinculo.deOutro("s10", "idS10", j("carro" to "tr4", "id" to "x")))
        assertTrue(Vinculo.deOutro("s10", null, j("erro" to Vinculo.OUTRO, "carro" to "s10")))
        assertFalse(Vinculo.deOutro("s10", "idS10", j("carro" to "s10", "id" to "idS10")))
    }
}
