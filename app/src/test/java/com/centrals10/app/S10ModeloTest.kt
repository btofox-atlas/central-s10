package com.centrals10.app

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Exporta a S10 projetada (polígonos) para conferir o visual no PC (pasta build/s10-preview). */
class S10ModeloTest {
    private fun exportar(e: S10Modelo.Cena, nome: String) {
        val w = 760f; val h = 420f
        val q = S10Modelo.projetar(e, w, h)
        val s = StringBuilder()
        for (p in q.poligonos) {
            s.append("P ").append(Integer.toHexString(p.cor and 0xFFFFFF)).append(' ').append(if (p.contorno == 0) "-" else Integer.toHexString(p.contorno and 0xFFFFFF))
            for (i in p.xs.indices) s.append(' ').append(p.xs[i]).append(',').append(p.ys[i])
            s.append('\n')
        }
        for (b in q.brilhos) s.append("B ").append(Integer.toHexString(b.cor and 0xFFFFFF)).append(' ').append(b.x).append(',').append(b.y).append(',').append(b.raio).append('\n')
        val pasta = File("build/s10-preview").apply { mkdirs() }
        File(pasta, "$nome.txt").writeText(s.toString())
    }

    @Test fun previas() {
        assertTrue(S10Modelo.faces.size in 300..900)
        exportar(S10Modelo.Cena().apply { yaw = -0.75 }, "1-normal")
        exportar(S10Modelo.Cena().apply { yaw = 2.5; lanterna = true; freio = true; setaE = true }, "2-traseira-freio")
        exportar(S10Modelo.Cena().apply { yaw = 0.9; portas[0] = 1.0; portas[2] = 1.0; luzInterna = 1.0; lanterna = true }, "3-portas-abertas")
        exportar(S10Modelo.Cena().apply { yaw = -0.7; farolAlto = true; setaD = true; portas[1] = 1.0 }, "4-lado-direito")
        exportar(S10Modelo.Cena().apply { yaw = 1.57; pitch = 0.25; portas[0] = 1.0 }, "5-tras-porta-motorista")
        exportar(S10Modelo.Cena().apply { yaw = 3.4; re = true; lanterna = true }, "6-re")
    }
}
