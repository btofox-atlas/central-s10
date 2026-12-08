package com.centrals10.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RotaTest {
    @Test fun polyline() {
        // exemplo clássico do Google (precisão 1e5)
        val p = Rota.decodificar("_p~iF~ps|U_ulLnnqC_mqNvxq`@", 1e5)
        assertEquals(3, p.size)
        assertEquals(38.5, p[0].lat, 1e-6); assertEquals(-120.2, p[0].lon, 1e-6)
        assertEquals(43.252, p[2].lat, 1e-6); assertEquals(-126.453, p[2].lon, 1e-6)
    }

    private val osrm = """
        {"code":"Ok","routes":[{"distance":300,"duration":40,"geometry":"GEOM",
         "legs":[{"steps":[
          {"distance":100,"name":"Rua A","maneuver":{"type":"depart","modifier":"","location":[-50.0,-25.0]}},
          {"distance":200,"name":"Rua B","maneuver":{"type":"turn","modifier":"right","location":[-50.0,-24.9991]}},
          {"distance":0,"name":"Rua B","maneuver":{"type":"arrive","location":[-49.998,-24.9991]}}
         ]}]}]}
    """.trimIndent()

    private fun codificar(pts: List<Pair<Double, Double>>): String {
        val sb = StringBuilder(); var pl = 0L; var po = 0L
        fun num(v: Long) { var x = if (v < 0) (v shl 1).inv() else v shl 1
            while (x >= 0x20) { sb.append(((0x20 or (x and 0x1f).toInt()) + 63).toChar()); x = x shr 5 }
            sb.append((x + 63).toInt().toChar()) }
        for ((la, lo) in pts) { val a = Math.round(la * 1e6); val b = Math.round(lo * 1e6); num(a - pl); num(b - po); pl = a; po = b }
        return sb.toString()
    }

    @Test fun progressoEInstrucoes() {
        val g = codificar(listOf(-25.0 to -50.0, -24.9991 to -50.0, -24.9991 to -49.998))
        val r = Rota.deOsrm(osrm.replace("GEOM", g))
        assertEquals(3, r.pontos.size); assertEquals(3, r.passos.size)
        assertEquals("Vire à direita na Rua B", Rota.instrucao(r.passos[1]))
        assertEquals("Siga pela Rua A", Rota.instrucao(r.passos[0]))
        // carro a meio caminho da primeira reta, 5 m para o lado
        val pr = r.progresso(-24.99955, -50.00005)
        assertEquals(1, pr.proximo)
        assertTrue("até a manobra ${pr.ateProximo}", pr.ateProximo in 40.0..60.0)
        assertTrue("fora ${pr.fora}", pr.fora in 3.0..7.0)
        assertTrue(pr.rumoRota < 5 || pr.rumoRota > 355)   // indo para o norte
        val pr2 = r.progresso(-24.9991, -49.999)
        assertEquals(2, pr2.proximo)
        assertTrue(pr2.rumoRota in 85.0..95.0)               // indo para o leste
        assertEquals("Em 300 metros, vire à direita na Rua B", Rota.aviso(r.passos[1], 310.0))
        assertEquals("1,2 km", Rota.distTexto(1234.0))
    }

    @Test fun rotatoria() {
        val p = Rota.Passo(0.0, 0.0, "roundabout", "right", "Av. Brasil", 2, 0.0)
        assertEquals("Na rotatória, pegue a 2ª saída para Av. Brasil", Rota.instrucao(p))
        assertEquals("No fim da via, vire à esquerda", Rota.instrucao(Rota.Passo(0.0, 0.0, "end of road", "left", "", 0, 0.0)))
    }
}
