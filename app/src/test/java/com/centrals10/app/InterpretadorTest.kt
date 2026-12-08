package com.centrals10.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InterpretadorTest {
    private fun perto(esperado: Double, real: Double?) = assertEquals(esperado, real!!, 0.0005)

    @Test fun lugarDoGoogleMaps() {
        val d = Interpretador.interpretar("Padaria Central\nhttps://www.google.com/maps/place/Padaria/@-23.5600,-46.6500,17z/data=!3m1!4b1!4m6!3m5!1s0x0:0x0!8m2!3d-23.5612345!4d-46.6556789")
        perto(-23.5612, d.lat); perto(-46.6557, d.lon); assertEquals("Padaria Central", d.nome)
    }

    @Test fun localizacaoDoWhatsApp() {
        val d = Interpretador.interpretar("https://maps.google.com/maps?q=-25.4284%2C-49.2733&z=17&hl=pt-BR")
        perto(-25.4284, d.lat); perto(-49.2733, d.lon)
    }

    @Test fun linkDoWaze() {
        val d = Interpretador.interpretar("https://www.waze.com/ul?ll=-23.55052%2C-46.63331&navigate=yes")
        perto(-23.55052, d.lat); perto(-46.63331, d.lon)
    }

    @Test fun geohashDoWaze() {
        val p = Interpretador.wazeGeohash("https://waze.com/ul/h6gyf4bf8m")!!
        assertEquals(-23.55, p.first, 0.01); assertEquals(-46.63, p.second, 0.01)
    }

    @Test fun geoComEndereco() {
        val d = Interpretador.interpretar("geo:0,0?q=Av.%20Paulista%2C%201000%2C%20S%C3%A3o%20Paulo")
        assertNull(d.lat); assertEquals("Av. Paulista, 1000, São Paulo", d.consulta)
    }

    @Test fun geoComCoordenadas() {
        val d = Interpretador.interpretar("geo:-23.5,-46.6?q=-23.5,-46.6(Casa)")
        perto(-23.5, d.lat); assertEquals("Casa", d.nome)
    }

    @Test fun enderecoEscrito() {
        val d = Interpretador.interpretar("Rua das Flores, 123 - Centro, Curitiba")
        assertNull(d.lat); assertEquals("Rua das Flores, 123 - Centro, Curitiba", d.consulta)
    }

    @Test fun coordenadasSoltas() {
        val d = Interpretador.interpretar("-23.5505, -46.6333")
        perto(-23.5505, d.lat); perto(-46.6333, d.lon)
    }

    @Test fun mensagemComLinkDoMaps() {
        val d = Interpretador.destinoNaMensagem("To aqui ó https://www.google.com/maps/place/X/@-24.9,-50.1,17z/data=!3d-24.94417!4d-50.10118 vem")!!
        perto(-24.94417, d.lat); perto(-50.10118, d.lon)
    }

    @Test fun mensagemComCoordenadas() {
        val d = Interpretador.destinoNaMensagem("fica em -24.94417, -50.10118 perto do posto")!!
        perto(-24.94417, d.lat)
    }

    @Test fun mensagemSemLugar() {
        assertNull(Interpretador.destinoNaMensagem("bom dia, chego às 10.30, ok? link https://youtube.com/x"))
    }
}
