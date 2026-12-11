package com.centrals10.app

import org.junit.Assert.assertEquals
import org.junit.Test

class EloTest {
    @Test fun pedacosJuntamComAcentos() {
        val txt = """{"titulo":"Canção do João ♫","artista":"Zé"}"""
        for (tam in listOf(20, 7, 244)) {
            val buf = java.io.ByteArrayOutputStream()
            val linhas = Elo.pedacos(txt, tam).flatMap { Elo.juntar(buf, it) }
            assertEquals(listOf(txt), linhas)
        }
    }

    @Test fun duasLinhasSeguidas() {
        val buf = java.io.ByteArrayOutputStream()
        val l = Elo.juntar(buf, "a\nb".toByteArray()) + Elo.juntar(buf, "c\n".toByteArray())
        assertEquals(listOf("a", "bc"), l)
    }
}
