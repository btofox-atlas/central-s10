package com.centrals10.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ViagemTest {
    @Test fun hodometro() {
        val e = Carroceria.Estado()
        Carroceria.aplicar(e, "106C0040", "008227A300", 1000)   // gravado em 10/12/2026, painel 133278 km
        assertEquals(133278.5, e.odometro!!, 0.1)
    }

    @Test fun distanciaEMedia() {
        val t = Trecho()
        repeat(3600) { t.passo(1.0, 60.0, 1800.0) }   // 1 h a 60 km/h
        assertEquals(60.0, t.km, 0.01)
        assertEquals(60.0, t.media!!, 0.01)
        repeat(600) { t.passo(1.0, 0.0, 800.0) }      // 10 min parado ligado
        assertEquals(600.0, t.sLigadoParado, 0.01)
        t.passo(1.0, 300.0, 2000.0)                    // leitura absurda não vira máxima
        assertEquals(60.0, t.velMax, 0.01)
    }

    @Test fun tanqueContaQuedasEIgnoraAbastecimento() {
        val t = Trecho()
        t.tanque(50.0, 76.0)
        t.tanque(49.6, 76.0)               // ruído: não conta
        assertEquals(0.0, t.litros, 0.001)
        t.tanque(45.0, 76.0)               // 5 % de 76 L = 3,8 L
        assertEquals(3.8, t.litros, 0.001)
        t.tanque(90.0, 76.0)               // abasteceu: só muda a referência
        t.tanque(88.0, 76.0)
        assertEquals(3.8 + 1.52, t.litros, 0.001)
        assertNull(Trecho().kmPorLitro)
    }
}
