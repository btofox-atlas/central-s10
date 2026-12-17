package com.centrals10.app

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Cena da S10 3D feita no ComfyUI (res/raw/s10_3d.glb): câmera, portas, rodas e luzes.
 * Puro (sem Android): o S10GlView desenha com OpenGL e o teste exporta uma prévia para o PC.
 * Eixos do modelo: y para cima, frente em +z, lado do motorista em +x, chão em y = 0.
 */
class Cena3d(val modelo: Glb.Modelo) {
    companion object {
        const val BASE = 0.75             // frente + lado do motorista
        const val LADO_DIREITO = -0.95
        const val TRASEIRA = 2.35
        /** Portas na ordem do Carroceria.estado.portas. */
        val PORTAS = listOf("porta_motorista", "porta_passageiro", "porta_tras_esq", "porta_tras_dir")
        val RODAS = listOf("roda_de", "roda_dd", "roda_te", "roda_td")

        /** Cor de cada luz acesa (pelo começo do nome do nó). */
        fun corLuz(nome: String): FloatArray = when {
            nome.startsWith("farol") || nome.startsWith("neblina") -> floatArrayOf(1f, 0.96f, 0.88f)
            nome.startsWith("seta") -> floatArrayOf(1f, 0.55f, 0.05f)
            nome.startsWith("lanterna") -> floatArrayOf(0.95f, 0.06f, 0.03f)
            nome.startsWith("freio") -> floatArrayOf(1f, 0.02f, 0.02f)
            nome.startsWith("re_") -> floatArrayOf(1f, 1f, 1f)
            else -> floatArrayOf(1f, 1f, 1f)
        }
        fun ehLuz(nome: String) = listOf("farol", "neblina", "seta", "lanterna", "freio", "re_").any { nome.startsWith(it) }
    }

    var yaw = BASE
    var pitch = 0.30
    /** 0 = fechada, 1 = aberta. */
    val portas = DoubleArray(4)
    var rodaAngulo = 0.0
    /** Intensidade (0..1) de cada luz, pelo nome do nó. */
    val luz = HashMap<String, Float>()

    val camera = FloatArray(3)
    private val alvo = floatArrayOf(0f, 0.85f, -0.05f)

    /** Matriz câmera + perspectiva (coluna por coluna, como o OpenGL). */
    fun vistaProj(aspecto: Float): FloatArray {
        val vfov = 30.0 * PI / 180
        val hfov = 2 * kotlin.math.atan(tan(vfov / 2) * aspecto)
        // Folga em volta do carro (metros). 17/12/2026: 3,35/1,95 -> 3,0/1,75; com a área maior (2.5) ficou
        // grande demais e cortava a frente -> 3,6/2,2.
        val dist = max(3.6 / tan(hfov / 2), 2.2 / tan(vfov / 2))
        camera[0] = alvo[0] + (dist * cos(pitch) * sin(yaw)).toFloat()
        camera[1] = alvo[1] + (dist * sin(pitch)).toFloat()
        camera[2] = alvo[2] + (dist * cos(pitch) * cos(yaw)).toFloat()
        // perto/longe justos no carro (+ brilhos no chão): mais precisão no depth de 16 bits (o v3 tem lataria com lado de dentro)
        val p = Mat4.perspectiva(vfov.toFloat(), aspecto, max(1.0, dist - 4.5).toFloat(), (dist + 5).toFloat())
        return Mat4.vezes(p, Mat4.olhar(camera, alvo))
    }

    /** Matriz de um nó: portas giram na dobradiça (eixo y), rodas giram no eixo x. */
    fun matrizDo(no: Glb.No): FloatArray {
        val t = Mat4.translacao(no.translacao[0], no.translacao[1], no.translacao[2])
        val ip = PORTAS.indexOf(no.nome)
        if (ip >= 0) {
            val graus = if (no.translacao[0] > 0) -62.0 else 62.0
            return Mat4.vezes(t, Mat4.rotY((graus * portas[ip] * PI / 180).toFloat()))
        }
        if (no.nome in RODAS) return Mat4.vezes(t, Mat4.rotX(rodaAngulo.toFloat()))
        return t
    }

    /** Para onde a luz aponta (frente ou trás; seta puxa para o lado). */
    fun direcaoLuz(no: Glb.No): FloatArray {
        val z = if (no.centro[2] > 0) 1f else -1f
        val x = if (no.nome.startsWith("seta")) (if (no.centro[0] > 0) 0.55f else -0.55f) else 0f
        val n = sqrt(x * x + z * z)
        return floatArrayOf(x / n, 0f, z / n)
    }

    /** Quanto a luz está virada para a câmera (0..1), para o halo. */
    fun viradaParaCamera(no: Glb.No): Float {
        val d = direcaoLuz(no); val c = no.centro
        var vx = camera[0] - c[0]; var vy = camera[1] - c[1]; var vz = camera[2] - c[2]
        val n = sqrt(vx * vx + vy * vy + vz * vz); vx /= n; vy /= n; vz /= n
        return (d[0] * vx + d[1] * vy + d[2] * vz).coerceIn(0f, 1f)
    }
}

/** Matrizes 4x4 (coluna por coluna, igual ao OpenGL). */
object Mat4 {
    fun identidade() = FloatArray(16).also { it[0] = 1f; it[5] = 1f; it[10] = 1f; it[15] = 1f }
    fun vezes(a: FloatArray, b: FloatArray): FloatArray {
        val r = FloatArray(16)
        for (c in 0..3) for (l in 0..3) {
            var s = 0f
            for (k in 0..3) s += a[k * 4 + l] * b[c * 4 + k]
            r[c * 4 + l] = s
        }
        return r
    }
    fun translacao(x: Float, y: Float, z: Float) = identidade().also { it[12] = x; it[13] = y; it[14] = z }
    fun rotY(a: Float) = identidade().also { val c = cos(a); val s = sin(a); it[0] = c; it[2] = -s; it[8] = s; it[10] = c }
    fun rotX(a: Float) = identidade().also { val c = cos(a); val s = sin(a); it[5] = c; it[6] = s; it[9] = -s; it[10] = c }
    fun perspectiva(fovY: Float, aspecto: Float, perto: Float, longe: Float): FloatArray {
        val f = 1f / tan(fovY / 2); val r = FloatArray(16)
        r[0] = f / aspecto; r[5] = f; r[10] = (longe + perto) / (perto - longe); r[11] = -1f
        r[14] = 2 * longe * perto / (perto - longe)
        return r
    }
    fun olhar(olho: FloatArray, alvo: FloatArray): FloatArray {
        var fx = alvo[0] - olho[0]; var fy = alvo[1] - olho[1]; var fz = alvo[2] - olho[2]
        var n = sqrt(fx * fx + fy * fy + fz * fz); fx /= n; fy /= n; fz /= n
        // lado = f x (0,1,0)
        var sx = -fz; val sy = 0f; var sz = fx
        n = sqrt(sx * sx + sz * sz); sx /= n; sz /= n
        // cima = lado x f
        val ux = sy * fz - sz * fy; val uy = sz * fx - sx * fz; val uz = sx * fy - sy * fx
        val r = identidade()
        r[0] = sx; r[4] = sy; r[8] = sz
        r[1] = ux; r[5] = uy; r[9] = uz
        r[2] = -fx; r[6] = -fy; r[10] = -fz
        r[12] = -(sx * olho[0] + sy * olho[1] + sz * olho[2])
        r[13] = -(ux * olho[0] + uy * olho[1] + uz * olho[2])
        r[14] = fx * olho[0] + fy * olho[1] + fz * olho[2]
        return r
    }
    /** Ponto -> clip (x, y, z, w). */
    fun ponto(m: FloatArray, x: Float, y: Float, z: Float) = FloatArray(4) { m[it] * x + m[4 + it] * y + m[8 + it] * z + m[12 + it] }
}
