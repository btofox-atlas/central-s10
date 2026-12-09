package com.centrals10.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Lê o s10_3d.glb e exporta a cena projetada (triângulos + halos) para conferir no PC (build/s10gl-preview). */
class S10GlTest {
    private val modelo = Glb.ler(File("src/main/res/raw/s10_3d.glb").readBytes())

    @Test fun le_o_modelo() {
        assertEquals(24, modelo.nos.size)
        val tri = modelo.nos.sumOf { it.vertices } / 3
        assertTrue("triângulos $tri", tri in 10_000..20_000)
        assertTrue(modelo.imagem!!.size > 100_000)
        for (n in Cena3d.PORTAS + Cena3d.RODAS + listOf("carroceria", "farol_esq", "freio_3")) assertTrue(n, modelo.nos.any { it.nome == n })
        // farol esquerdo fica do lado do motorista (+x) e na frente (+z)
        val f = modelo.nos.first { it.nome == "farol_esq" }.centro
        assertTrue(f[0] > 0.5f && f[2] > 2f)
    }

    private fun exportar(c: Cena3d, nome: String, w: Float = 736f, h: Float = 380f) {
        val vp = c.vistaProj(w / h)
        val s = StringBuilder()
        for (no in c.modelo.nos) {
            val m = Mat4.vezes(vp, c.matrizDo(no)); val mo = c.matrizDo(no)
            val acesa = c.luz[no.nome] ?: 0f
            val d = no.dados
            for (t in 0 until no.vertices / 3) {
                s.append("T ")
                var u = 0f; var v = 0f; var zs = 0f; val uvs = StringBuilder()
                for (k in 0..2) {
                    val o = (t * 3 + k) * 8
                    val p = Mat4.ponto(m, d[o], d[o + 1], d[o + 2])
                    s.append((p[0] / p[3] + 1) / 2 * w).append(',').append((1 - p[1] / p[3]) / 2 * h).append(' ')
                    zs += p[3]; u += d[o + 6]; v += d[o + 7]; uvs.append(d[o + 6]).append(',').append(d[o + 7]).append(',').append(p[3]).append(';')
                }
                val o = t * 3 * 8
                // normal no mundo (só rotação)
                val nx = mo[0] * d[o + 3] + mo[4] * d[o + 4] + mo[8] * d[o + 5]
                val ny = mo[1] * d[o + 3] + mo[5] * d[o + 4] + mo[9] * d[o + 5]
                val nz = mo[2] * d[o + 3] + mo[6] * d[o + 4] + mo[10] * d[o + 5]
                s.append(zs / 3).append(' ').append(u / 3).append(',').append(v / 3).append(' ')
                    .append(nx).append(',').append(ny).append(',').append(nz).append(' ').append(acesa).append(' ').append(no.nome).append(' ').append(uvs).append('\n')
            }
        }
        for (no in c.modelo.nos) {
            val a = c.luz[no.nome] ?: 0f
            if (a <= 0f) continue
            val vis = c.viradaParaCamera(no)
            val p = Mat4.ponto(vp, no.centro[0], no.centro[1], no.centro[2])
            val cor = Cena3d.corLuz(no.nome)
            s.append("H ").append((p[0] / p[3] + 1) / 2 * w).append(' ').append((1 - p[1] / p[3]) / 2 * h).append(' ')
                .append(no.raio * 2.6f / p[3] * h / 2 / 0.2679f).append(' ').append(a * (0.25f + 0.75f * vis)).append(' ')
                .append(cor.joinToString(",")).append('\n')
        }
        val pasta = File("build/s10gl-preview").apply { mkdirs() }
        File(pasta, "$nome.txt").writeText(s.toString())
    }

    private fun cena(f: Cena3d.() -> Unit) = Cena3d(modelo).apply(f)

    @Test fun previas() {
        exportar(cena { }, "1-normal")
        exportar(cena { listOf("farol_esq", "farol_dir", "lanterna_esq", "lanterna_dir").forEach { luz[it] = 1f }; luz["seta_esq"] = 1f }, "2-farol-seta")
        exportar(cena { yaw = Cena3d.LADO_DIREITO; luz["seta_dir"] = 1f; luz["seta_tras_dir"] = 1f; portas[1] = 1.0 }, "3-lado-direito")
        exportar(cena { yaw = Cena3d.TRASEIRA; listOf("freio_esq", "freio_dir", "freio_3", "re_esq", "re_dir", "lanterna_esq", "lanterna_dir").forEach { luz[it] = 1f } }, "4-re-freio")
        exportar(cena { portas[0] = 1.0; portas[2] = 1.0; rodaAngulo = 0.8 }, "5-portas")
        exportar(cena { }, "6-waze", 430f, 300f)
    }
}
