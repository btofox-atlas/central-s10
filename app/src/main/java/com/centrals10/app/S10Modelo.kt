package com.centrals10.app

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * S10 cabine dupla (2019, LS) em 3D, modelo próprio feito no código, inspirado na foto da caminhonete do usuário:
 * grafite, grade dupla com moldura cromada, faróis alongados, neblina, caixas de roda salientes, pneus de lama.
 * Parte pura (sem Android): monta as faces e projeta. O desenho na tela fica no S10View.
 * Eixos: X para a frente, Y para cima, Z para a ESQUERDA (lado do motorista). Medidas em metros.
 */
object S10Modelo {
    data class V(val x: Double, val y: Double, val z: Double) {
        operator fun plus(o: V) = V(x + o.x, y + o.y, z + o.z)
        operator fun minus(o: V) = V(x - o.x, y - o.y, z - o.z)
        operator fun times(k: Double) = V(x * k, y * k, z * k)
        infix fun dot(o: V) = x * o.x + y * o.y + z * o.z
        fun norm(): V { val l = sqrt(this dot this); return if (l < 1e-9) this else V(x / l, y / l, z / l) }
    }

    // Luzes (id da face)
    const val FAROL_E = 1; const val FAROL_D = 2; const val SETA_FE = 3; const val SETA_FD = 4
    const val LANT_E = 5; const val LANT_D = 6; const val SETA_TE = 7; const val SETA_TD = 8
    const val RE_E = 9; const val RE_D = 10; const val BREAKE_LIGHT = 11

    /**
     * Uma face. parte: 0 carroceria; 1..4 portas (0 motorista, 1 passageiro, 2 traseira esq., 3 traseira dir.);
     * 5..8 "buraco" da porta (só com ela aberta). base: decalque colado numa face (desenha logo depois dela).
     * vies: puxa a face para a frente na ordenação (peças sobrepostas). contorno: cor da linha da borda (0 = sem).
     */
    class Face(val pts: List<V>, val cor: Int, val parte: Int = 0, val luz: Int = 0,
               val duplo: Boolean = false, var base: Int = -1, val brilho: Double = 0.0,
               val vies: Double = 0.0, val contorno: Int = 0) {
        lateinit var normal: V
        val centro: V get() = pts.fold(V(0.0, 0.0, 0.0)) { a, p -> a + p } * (1.0 / pts.size)
    }

    fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    // Cores (tiradas da foto)
    val COR_CORPO = rgb(66, 70, 76)          // grafite
    private val VIDRO = rgb(20, 27, 38)
    private val MOLDURA = rgb(16, 17, 19)    // colunas/molduras pretas
    private val PNEU = rgb(27, 27, 29)
    private val CRAVO = rgb(44, 44, 47)      // blocos do pneu de lama
    private val RODA = rgb(92, 88, 80)       // roda escura/bronze
    private val RAIO = rgb(58, 56, 52)
    private val PRETO = rgb(26, 27, 30)
    private val PLASTICO = rgb(40, 42, 46)
    private val CROMO = rgb(196, 200, 206)
    private val CACAMBA = rgb(34, 35, 38)
    private val INTERIOR = rgb(12, 13, 16)
    private val LENTE = rgb(118, 124, 134)
    private val COSTURA = rgb(18, 19, 22)    // frestas das portas

    // Rodas (pneu de lama grande, caminhonete levantada)
    private const val R_PNEU = 0.44
    private const val Y_RODA = 0.44
    private const val R_ARCO = 0.53
    private const val X_DIANT = 1.62
    private const val X_TRAS = -1.48
    private const val Z_RODA = 0.80

    // Dobradiça de cada porta: x da frente da porta e o lado (+1 esquerda, -1 direita)
    val DOBRADICA_X = doubleArrayOf(1.06, 1.06, 0.08, 0.08)
    val LADO = doubleArrayOf(1.0, -1.0, 1.0, -1.0)
    private const val Z_PORTA = 0.945

    val faces: List<Face> by lazy { montar() }

    // ---------------- montagem ----------------
    private class Construtor {
        val faces = ArrayList<Face>()
        fun add(f: Face, fora: V): Int {
            f.normal = normalDe(f.pts, fora)
            faces += f; return faces.size - 1
        }
        fun addCentro(f: Face, centroParte: V) = add(f, f.centro - centroParte)
        fun decal(f: Face, base: Int, fora: V): Int { f.base = base; return add(f, fora) }
    }

    private fun normalDe(p: List<V>, fora: V): V {
        var nx = 0.0; var ny = 0.0; var nz = 0.0
        for (i in p.indices) {
            val a = p[i]; val b = p[(i + 1) % p.size]
            nx += (a.y - b.y) * (a.z + b.z); ny += (a.z - b.z) * (a.x + b.x); nz += (a.x - b.x) * (a.y + b.y)
        }
        var n = V(nx, ny, nz).norm()
        if ((n dot fora) < 0) n = n * -1.0
        return n
    }

    private fun arco(cx: Double, cy: Double, r: Double, de: Double, ate: Double, n: Int) =
        (0..n).map { val a = (de + (ate - de) * it / n) * PI / 180; (cx + r * cos(a)) to (cy + r * sin(a)) }

    /** Altura de baixo da lateral (sobe nas caixas de roda). */
    private fun yBaixo(x: Double, normal: Double): Double {
        for (cx in listOf(X_DIANT, X_TRAS)) {
            val d = x - cx
            if (kotlin.math.abs(d) < R_ARCO) return max(normal, Y_RODA + sqrt(R_ARCO * R_ARCO - d * d))
        }
        return normal
    }

    /**
     * Seção da carroceria de baixo (capô + cabine) num x: anel de pontos (lado esquerdo de baixo para cima,
     * centro do capô, lado direito de cima para baixo).
     */
    private fun secao(x: Double, yb: Double, yt: Double, w: Double, bojo: Double): List<V> {
        val p2 = min(yb + (yt - yb) * 0.45, yt - 0.14).coerceAtLeast(yb + 0.004)
        val p3 = max(yt - 0.12, p2 + 0.004)
        val meia = listOf(
            (w - 0.34) to yb, (w - 0.02) to yb, (w + 0.015) to p2, w to p3,
            (w - 0.07) to (yt - 0.005), (w * 0.42) to (yt + bojo * 0.55), 0.0 to (yt + bojo))
        val esq = meia.map { (z, y) -> V(x, y, z) }
        val dir = meia.dropLast(1).reversed().map { (z, y) -> V(x, y, -z) }
        return esq + dir
    }

    /** Liga seções em sequência (malha). cor(j) escolhe a cor da faixa j do anel. */
    private fun loft(c: Construtor, secoes: List<List<V>>, cor: (k: Int, j: Int) -> Int, eixoY: Double, brilho: Double): Array<IntArray> {
        val n = secoes[0].size
        val idx = Array(secoes.size - 1) { IntArray(n - 1) }
        for (k in 0 until secoes.size - 1) {
            val a = secoes[k]; val b = secoes[k + 1]
            for (j in 0 until n - 1) {
                val f = Face(listOf(a[j], a[j + 1], b[j + 1], b[j]), cor(k, j), brilho = brilho)
                val ct = f.centro
                idx[k][j] = c.add(f, V(0.0, ct.y - eixoY, ct.z))
            }
        }
        return idx
    }

    private fun caixa(c: Construtor, x0: Double, x1: Double, y0: Double, y1: Double, z0: Double, z1: Double, cor: Int,
                      luz: Int = 0, brilho: Double = 0.0, vies: Double = 0.0) {
        val centro = V((x0 + x1) / 2, (y0 + y1) / 2, (z0 + z1) / 2)
        fun f(vararg p: V) = c.addCentro(Face(p.toList(), cor, 0, luz, brilho = brilho, vies = vies), centro)
        f(V(x0, y0, z0), V(x1, y0, z0), V(x1, y1, z0), V(x0, y1, z0))
        f(V(x0, y0, z1), V(x1, y0, z1), V(x1, y1, z1), V(x0, y1, z1))
        f(V(x0, y0, z0), V(x0, y1, z0), V(x0, y1, z1), V(x0, y0, z1))
        f(V(x1, y0, z0), V(x1, y1, z0), V(x1, y1, z1), V(x1, y0, z1))
        f(V(x0, y1, z0), V(x1, y1, z0), V(x1, y1, z1), V(x0, y1, z1))
        f(V(x0, y0, z0), V(x1, y0, z0), V(x1, y0, z1), V(x0, y0, z1))
    }

    /** Extruda um perfil (x,y) entre z0 e z1 (paredes da caçamba, cabine de cima). */
    private fun prisma(c: Construtor, perfil: List<Pair<Double, Double>>, zIn: (Double) -> Double, zOut: (Double) -> Double,
                       corFora: Int, corFaixa: (Int) -> Int, corDentro: Int, brilho: Double = 0.0): Int {
        val fora = perfil.map { (x, y) -> V(x, y, zOut(y)) }
        val dentro = perfil.map { (x, y) -> V(x, y, zIn(y)) }
        val cx = perfil.sumOf { it.first } / perfil.size; val cy = perfil.sumOf { it.second } / perfil.size
        val centro = V(cx, cy, (zIn(cy) + zOut(cy)) / 2)
        val iFora = c.addCentro(Face(fora, corFora, brilho = brilho), centro)
        c.addCentro(Face(dentro, corDentro, brilho = brilho), centro)
        for (i in perfil.indices) {
            val j = (i + 1) % perfil.size
            c.addCentro(Face(listOf(fora[i], fora[j], dentro[j], dentro[i]), corFaixa(i), brilho = brilho), centro)
        }
        return iFora
    }

    /** Alargador (saia da caixa de roda), em volta do arco. */
    private fun alargador(c: Construtor, cx: Double, s: Double, w: Double) {
        val n = 9
        val pts = (0..n).map { val a = (172.0 - 164.0 * it / n) * PI / 180; cos(a) to sin(a) }
        for (i in 0 until n) {
            val (c0, s0) = pts[i]; val (c1, s1) = pts[i + 1]
            val r0 = R_ARCO; val r1 = R_ARCO + 0.07
            val zi = s * w; val zo = s * (w + 0.05)
            fun p(r: Double, co: Double, si: Double, z: Double) = V(cx + r * co, Y_RODA + r * si, z)
            // frente do alargador (para fora) e borda de dentro
            c.add(Face(listOf(p(r0, c0, s0, zo), p(r1, c0, s0, zi), p(r1, c1, s1, zi), p(r0, c1, s1, zo)), COR_CORPO, brilho = 0.3, vies = 0.03),
                V(0.0, 0.0, s))
            c.add(Face(listOf(p(r0, c0, s0, zo), p(r0, c1, s1, zo), p(r0, c1, s1, zi), p(r0, c0, s0, zi)), PRETO, vies = 0.03),
                V(-co(c0, c1), -(s0 + s1) / 2, 0.0))
        }
    }
    private fun co(a: Double, b: Double) = (a + b) / 2

    private fun roda(c: Construtor, cx: Double, cz: Double, s: Double) {
        val n = 20
        val zf = cz + s * 0.16; val zd = cz - s * 0.16
        val centro = V(cx, Y_RODA, cz)
        fun anel(r: Double, z: Double, de: Double = 0.0) = (0 until n).map { val a = 2 * PI * (it + de) / n; V(cx + r * cos(a), Y_RODA + r * sin(a), z) }
        val anelF = anel(R_PNEU, zf); val anelD = anel(R_PNEU, zd)
        val fora = V(0.0, 0.0, s)
        val tampa = c.add(Face(anelF, PNEU, vies = 0.02), fora)
        // banda de rodagem com blocos alternados
        for (i in 0 until n) {
            val j = (i + 1) % n
            c.addCentro(Face(listOf(anelF[i], anelF[j], anelD[j], anelD[i]), if (i % 2 == 0) CRAVO else PNEU), centro)
        }
        // cravos na lateral do pneu (de pneu de lama)
        for (i in 0 until n step 2) {
            val a0 = 2 * PI * (i + 0.15) / n; val a1 = 2 * PI * (i + 0.85) / n
            val z = zf + s * 0.004
            fun p(r: Double, a: Double) = V(cx + r * cos(a), Y_RODA + r * sin(a), z)
            c.decal(Face(listOf(p(0.37, a0), p(R_PNEU - 0.005, a0), p(R_PNEU - 0.005, a1), p(0.37, a1)), CRAVO), tampa, fora)
        }
        // roda
        val aro = c.decal(Face(anel(0.26, zf + s * 0.006), RODA, brilho = 0.3), tampa, fora)
        c.decal(Face(anel(0.215, zf + s * 0.008, 0.5), RAIO), aro, fora)
        for (k in 0 until 6) {
            val a = 2 * PI * k / 6 + 0.25
            val z = zf + s * 0.010
            fun p(r: Double, da: Double) = V(cx + r * cos(a + da), Y_RODA + r * sin(a + da), z)
            c.decal(Face(listOf(p(0.06, -0.30), p(0.235, -0.13), p(0.235, 0.13), p(0.06, 0.30)), RODA, brilho = 0.3), aro, fora)
        }
        c.decal(Face(anel(0.055, zf + s * 0.012), rgb(70, 70, 72)), aro, fora)
        // fundo da caixa de roda (escuro, atrás do pneu)
        val zw = s * 0.58
        val fundo = arco(cx, Y_RODA, R_ARCO, 0.0, 180.0, 10).map { (x, y) -> V(x, y, zw) } + V(cx - R_ARCO, Y_RODA - 0.1, zw) + V(cx + R_ARCO, Y_RODA - 0.1, zw)
        c.add(Face(fundo, INTERIOR, vies = -0.4), fora)
    }

    private fun montar(): List<Face> {
        val c = Construtor()
        val W = 0.92

        // ===== Carroceria de baixo: capô + para-lamas + cabine (malha de seções) =====
        fun yTopo(x: Double) = when {
            x >= 2.60 -> 1.11 - (x - 2.60) / 0.24 * 0.10
            x >= 1.28 -> 1.11 + (2.60 - x) / 1.32 * 0.13
            else -> 1.24
        }
        fun bojo(x: Double) = if (x >= 1.28) 0.045 * min(1.0, (x - 1.28) / 0.4) * min(1.0, (2.84 - x) / 0.3) else 0.0
        val xs = ArrayList<Double>()
        xs += listOf(2.84, 2.78, 2.62, 2.30)
        xs += (0..8).map { X_DIANT + R_ARCO * cos((8 + 164.0 * it / 8) * PI / 180) }.filter { it < 2.30 && it > 0.9 }   // caixa de roda
        xs += listOf(1.28, 0.80, 0.10, -0.48)
        val xsOrd = xs.distinct().sortedDescending()
        val secoes = xsOrd.map { x ->
            val nariz = x > 2.70
            val w = when { x >= 2.84 -> 0.80; x >= 2.78 -> 0.87; x >= 2.62 -> 0.91; else -> W }
            val yb = if (nariz) 0.40 else yBaixo(x, 0.47)
            secao(x, yb, yTopo(x), w, bojo(x))
        }
        val corMalha = { _: Int, j: Int -> when (j) { 0, 11 -> PRETO; else -> COR_CORPO } }
        val malha = loft(c, secoes, corMalha, 0.75, 0.35)
        // frente (tampa) e traseira da cabine
        val frente = c.add(Face(secoes.first(), COR_CORPO, brilho = 0.3), V(1.0, 0.0, 0.0))
        c.add(Face(secoes.last(), COR_CORPO), V(-1.0, 0.0, 0.0))
        // índice de uma face da lateral (para decalques): faixa 2 = lateral esq., 10 = lateral dir.
        fun lateral(x: Double, s: Double): Int {
            val k = xsOrd.indexOfFirst { it < x }.coerceIn(1, xsOrd.size - 1) - 1
            return malha[k][if (s > 0) 2 else 9]
        }

        // ===== Cabine de cima: colunas pretas, teto, para-brisa, vidro traseiro =====
        val cima = listOf(1.28 to 1.24, 0.46 to 1.81, -0.30 to 1.83, -0.44 to 1.78, -0.48 to 1.24)
        val zCima = { y: Double -> 0.86 - (y - 1.24) * 0.21 }
        val faixaCima = { i: Int -> when (i) { 0, 3 -> VIDRO; 1, 2 -> COR_CORPO; else -> MOLDURA } }
        val cimaE = prisma(c, cima, { -zCima(it) }, { zCima(it) }, MOLDURA, faixaCima, MOLDURA, brilho = 0.35)
        val cimaD = cimaE + 1
        // reflexo no para-brisa e palhetas
        run {
            fun pb(t: Double, z: Double) = V(1.28 + (0.46 - 1.28) * t + 0.004, 1.24 + (1.81 - 1.24) * t + 0.004, z)
            c.add(Face(listOf(pb(0.10, 0.70), pb(0.10, 0.40), pb(0.85, 0.15), pb(0.85, 0.45)), rgb(42, 54, 70), brilho = 0.6, vies = 0.02), V(1.0, 0.8, 0.0))
            for (z0 in listOf(0.08, -0.62)) c.add(Face(listOf(pb(0.03, z0), pb(0.03, z0 + 0.55), pb(0.06, z0 + 0.55), pb(0.06, z0)), PRETO, vies = 0.03), V(1.0, 0.8, 0.0))
        }

        // ===== Frente: grade dupla, faróis, neblina =====
        val xf = 2.84
        fun fr(z: Double, y: Double, camada: Int) = V(xf + 0.004 * camada, y, z)
        val praFrente = V(1.0, 0.0, 0.0)
        fun dFrente(pts: List<Pair<Double, Double>>, cor: Int, camada: Int, luz: Int = 0, brilho: Double = 0.0) =
            c.decal(Face(pts.map { (z, y) -> fr(z, y, camada) }, cor, luz = luz, brilho = brilho), frente, praFrente)
        // grade de baixo (trapézio com moldura cromada)
        dFrente(listOf(0.60 to 0.88, -0.60 to 0.88, -0.47 to 0.55, 0.47 to 0.55), CROMO, 1, brilho = 0.5)
        dFrente(listOf(0.56 to 0.86, -0.56 to 0.86, -0.44 to 0.58, 0.44 to 0.58), PRETO, 2)
        for (y in listOf(0.64, 0.71, 0.78)) dFrente(listOf(0.54 to y + 0.015, -0.54 to y + 0.015, -0.54 to y, 0.54 to y), PLASTICO, 3)
        // barra cromada do meio e grade de cima
        dFrente(listOf(0.56 to 0.92, -0.56 to 0.92, -0.58 to 0.88, 0.58 to 0.88), CROMO, 1, brilho = 0.5)
        dFrente(listOf(0.50 to 1.00, -0.50 to 1.00, -0.52 to 0.93, 0.52 to 0.93), PRETO, 1)
        dFrente(listOf(0.50 to 1.01, -0.50 to 1.01, -0.50 to 0.995, 0.50 to 0.995), CROMO, 2, brilho = 0.5)
        // faróis (na frente) + parte que entra no para-lama
        for ((s, luz, seta) in listOf(Triple(1.0, FAROL_E, SETA_FE), Triple(-1.0, FAROL_D, SETA_FD))) {
            dFrente(listOf(s * 0.53 to 0.99, s * 0.53 to 0.92, s * 0.78 to 0.89, s * 0.79 to 0.97, s * 0.70 to 1.005), LENTE, 1, luz, 0.6)
            dFrente(listOf(s * 0.70 to 0.915, s * 0.78 to 0.895, s * 0.785 to 0.92, s * 0.70 to 0.935), rgb(110, 82, 34), 2, seta)
            val z = s * 0.925
            c.add(Face(listOf(V(2.80, 0.95, s * 0.86), V(2.50, 1.04, z), V(2.47, 1.09, s * 0.905), V(2.80, 1.00, s * 0.83)), LENTE, luz = luz,
                brilho = 0.6, vies = 0.05), V(0.2, 0.3, s))
            // neblina
            dFrente(listOf(s * 0.62 to 0.64, s * 0.80 to 0.64, s * 0.79 to 0.50, s * 0.62 to 0.50), PRETO, 1)
            val fog = (0 until 8).map { val a = 2 * PI * it / 8; (s * 0.71 + 0.045 * cos(a)) to (0.57 + 0.045 * sin(a)) }
            dFrente(fog, rgb(170, 172, 176), 2, brilho = 0.5)
        }
        // spoiler preto de baixo
        dFrente(listOf(0.78 to 0.47, -0.78 to 0.47, -0.76 to 0.41, 0.76 to 0.41), PRETO, 1)

        // ===== Caçamba =====
        val cac = ArrayList<Pair<Double, Double>>()
        cac += listOf(-0.50 to 1.20, -2.72 to 1.20, -2.72 to 0.47, X_TRAS - R_ARCO to 0.47)
        cac += arco(X_TRAS, Y_RODA, R_ARCO, 180.0, 0.0, 9)
        cac += -0.50 to 0.47
        val cacE = prisma(c, cac, { 0.86 }, { W }, COR_CORPO, { COR_CORPO }, CACAMBA, brilho = 0.35)
        val cacD = prisma(c, cac, { -0.86 }, { -W }, COR_CORPO, { COR_CORPO }, CACAMBA, brilho = 0.35)
        caixa(c, -2.72, -2.64, 0.47, 1.20, -0.86, 0.86, COR_CORPO, brilho = 0.35)        // tampa
        c.add(Face(listOf(V(-2.725, 1.08, 0.12), V(-2.725, 1.08, -0.12), V(-2.725, 1.12, -0.12), V(-2.725, 1.12, 0.12)), PRETO, vies = 0.03), V(-1.0, 0.0, 0.0))
        c.add(Face(listOf(V(-2.725, 0.50, 0.85), V(-2.725, 0.50, -0.85), V(-2.725, 1.195, -0.85), V(-2.725, 1.195, 0.85)), COR_CORPO,
            brilho = 0.35, vies = 0.01, contorno = COSTURA), V(-1.0, 0.0, 0.0))
        caixa(c, -0.56, -0.50, 0.80, 1.20, -0.86, 0.86, CACAMBA)
        c.addCentro(Face(listOf(V(-2.64, 0.80, -0.86), V(-0.56, 0.80, -0.86), V(-0.56, 0.80, 0.86), V(-2.64, 0.80, 0.86)), CACAMBA), V(-1.6, 0.0, 0.0))
        // frisos da caçamba (assoalho)
        for (z in listOf(-0.55, -0.18, 0.18, 0.55))
            c.addCentro(Face(listOf(V(-2.62, 0.805, z - 0.04), V(-0.58, 0.805, z - 0.04), V(-0.58, 0.805, z + 0.04), V(-2.62, 0.805, z + 0.04)), rgb(44, 45, 48), vies = 0.01), V(-1.6, 0.0, z))
        check(cacD == cacE + 2 + cac.size)

        // ===== Para-choque traseiro, chassi, retrovisores, alargadores, soleira =====
        caixa(c, -2.86, -2.66, 0.40, 0.58, -0.90, 0.90, rgb(70, 72, 76), brilho = 0.3)
        caixa(c, -2.90, -2.66, 0.55, 0.58, -0.70, 0.70, PRETO, vies = 0.01)            // degrau
        caixa(c, -2.60, 2.60, 0.26, 0.47, -0.55, 0.55, rgb(20, 20, 22), vies = -0.3)    // chassi
        for (s in listOf(1.0, -1.0)) {
            val z0 = s * 0.88
            caixa(c, 1.00, 1.08, 1.27, 1.33, min(z0, s * 1.00), max(z0, s * 1.00), MOLDURA, vies = 0.04)
            caixa(c, 0.98, 1.16, 1.25, 1.45, min(s * 0.98, s * 1.15), max(s * 0.98, s * 1.15), MOLDURA, brilho = 0.3, vies = 0.05)
            alargador(c, X_DIANT, s, W)
            alargador(c, X_TRAS, s, W)
            // soleira preta
            c.add(Face(listOf(V(1.08, 0.47, s * 0.935), V(-0.48, 0.47, s * 0.935), V(-0.48, 0.55, s * 0.935), V(1.08, 0.55, s * 0.935)), PRETO, vies = 0.03), V(0.0, 0.0, s))
        }

        // ===== Lanternas (vermelho, âmbar, ré) e brake light =====
        for ((s, l, t, r) in listOf(Quad4(1.0, LANT_E, SETA_TE, RE_E), Quad4(-1.0, LANT_D, SETA_TD, RE_D))) {
            val z0 = if (s > 0) 0.78 else -0.94; val z1 = if (s > 0) 0.94 else -0.78
            caixa(c, -2.74, -2.66, 0.96, 1.17, z0, z1, rgb(96, 16, 16), luz = l, brilho = 0.4, vies = 0.02)
            caixa(c, -2.74, -2.66, 0.87, 0.96, z0, z1, rgb(110, 70, 20), luz = t, brilho = 0.4, vies = 0.02)
            caixa(c, -2.74, -2.66, 0.78, 0.87, z0, z1, rgb(124, 124, 128), luz = r, brilho = 0.4, vies = 0.02)
        }
        caixa(c, -0.50, -0.465, 1.76, 1.80, -0.22, 0.22, rgb(70, 14, 14), luz = BREAKE_LIGHT, vies = 0.02)

        // ===== Portas (painel + vidro + maçaneta) e o "buraco" de cada uma =====
        for (p in 0..3) {
            val s = LADO[p]; val dianteira = p < 2
            val xa = if (dianteira) 1.06 else 0.08; val xb = if (dianteira) 0.12 else -0.44
            val z = s * Z_PORTA
            val fora = V(0.0, 0.0, s)
            val baseBaixo = lateral((xa + xb) / 2, s)
            val baseCima = if (s > 0) cimaE else cimaD
            c.decal(Face(listOf(V(xa, 0.55, s * 0.93), V(xb, 0.55, s * 0.93), V(xb, 1.24, s * 0.93), V(xa, 1.24, s * 0.93)),
                INTERIOR, parte = 5 + p), baseBaixo, fora)
            fun zc(y: Double) = s * (zCima(y) + 0.004)
            val janela = if (dianteira) listOf(1.17 to 1.28, 0.14 to 1.28, 0.14 to 1.75, 0.55 to 1.75)
                         else listOf(0.06 to 1.28, -0.40 to 1.28, -0.40 to 1.70, -0.30 to 1.76, 0.06 to 1.76)
            c.decal(Face(janela.map { (x, y) -> V(x, y, zc(y)) }, INTERIOR, parte = 5 + p), baseCima, fora)
            // porta: painel na cor da caminhonete com a fresta desenhada
            c.add(Face(listOf(V(xa, 0.55, z), V(xb, 0.55, z), V(xb, 1.245, z), V(xa, 1.245, z)), COR_CORPO, parte = 1 + p,
                duplo = true, brilho = 0.35, vies = 0.06, contorno = COSTURA), fora)
            c.add(Face(listOf(V(xb + 0.08, 1.06, z + s * 0.006), V(xb + 0.24, 1.06, z + s * 0.006), V(xb + 0.24, 1.10, z + s * 0.006), V(xb + 0.08, 1.10, z + s * 0.006)),
                PRETO, parte = 1 + p, vies = 0.07), fora)
            // vinco da lateral
            c.add(Face(listOf(V(xa, 0.98, z + s * 0.003), V(xb, 0.98, z + s * 0.003), V(xb, 0.995, z + s * 0.003), V(xa, 0.995, z + s * 0.003)),
                rgb(92, 97, 104), parte = 1 + p, vies = 0.065), fora)
            c.decal(Face(janela.map { (x, y) -> V(x, y, zc(y) + s * 0.004) }, VIDRO, parte = 1 + p, duplo = true, brilho = 0.6, contorno = MOLDURA), baseCima, fora)
        }

        // ===== Rodas =====
        for ((x, z) in listOf(X_DIANT to Z_RODA, X_DIANT to -Z_RODA, X_TRAS to Z_RODA, X_TRAS to -Z_RODA)) roda(c, x, z, if (z > 0) 1.0 else -1.0)
        return c.faces
    }
    private data class Quad4(val s: Double, val l: Int, val t: Int, val r: Int)

    // ---------------- cena (estado + projeção) ----------------
    class Cena {
        var yaw = 0.6               // giro (rad)
        var pitch = 0.30            // olhando de cima
        val portas = DoubleArray(4) // 0 fechada .. 1 aberta
        var lanterna = false; var farolAlto = false; var freio = false; var re = false
        var setaE = false; var setaD = false   // acesas AGORA (piscando)
        var luzInterna = 0.0
    }

    class Poligono(val xs: FloatArray, val ys: FloatArray, val cor: Int, val contorno: Int = 0)
    class Brilho(val x: Float, val y: Float, val raio: Float, val cor: Int)
    class Quadro(val poligonos: List<Poligono>, val brilhos: List<Brilho>)

    private val AMBAR = rgb(255, 160, 20)

    /** Cor e brilho de cada luz no estado atual (null = apagada, usa a cor da face). */
    private fun luzCor(luz: Int, e: Cena): Pair<Int, Double>? = when (luz) {
        FAROL_E, FAROL_D -> if (e.farolAlto) rgb(235, 245, 255) to 1.4 else if (e.lanterna) rgb(255, 244, 214) to 0.9 else null
        SETA_FE, SETA_TE -> if (e.setaE) AMBAR to 1.0 else null
        SETA_FD, SETA_TD -> if (e.setaD) AMBAR to 1.0 else null
        LANT_E, LANT_D -> if (e.freio) rgb(255, 30, 30) to 1.2 else if (e.lanterna) rgb(200, 20, 20) to 0.5 else null
        RE_E, RE_D -> if (e.re) rgb(250, 250, 255) to 0.9 else null
        BREAKE_LIGHT -> if (e.freio) rgb(255, 30, 30) to 0.8 else null
        else -> null
    }

    private fun sombrear(cor: Int, k: Double, brilho: Double): Int {
        val add = brilho * 255
        val r = ((cor shr 16 and 255) * k + add).toInt().coerceIn(0, 255)
        val g = ((cor shr 8 and 255) * k + add).toInt().coerceIn(0, 255)
        val b = ((cor and 255) * k + add * 1.04).toInt().coerceIn(0, 255)
        return rgb(r, g, b)
    }

    /** Projeta o modelo numa tela de [w] x [h] pixels. */
    fun projetar(e: Cena, w: Float, h: Float): Quadro {
        val fs = faces
        val cy0 = 0.92
        val cyw = cos(e.yaw); val syw = sin(e.yaw); val cp = cos(e.pitch); val sp = sin(e.pitch)
        val dist = 9.0
        val foco = minOf(w * 1.30, h * 2.25).toDouble()
        val luzDir = V(-0.30, 0.85, 0.45).norm()          // luz de cima, um pouco da frente da tela
        val meio = (luzDir + V(0.0, 0.0, 1.0)).norm()     // para o reflexo (Blinn)

        fun girarPorta(p: V, i: Int): V {
            val a = e.portas[i] * 1.15   // ~66°
            if (a <= 0.0) return p
            val hx = DOBRADICA_X[i]; val hz = LADO[i] * 0.93
            val dx = p.x - hx; val dz = p.z - hz
            val ang = a * LADO[i]
            return V(hx + dx * cos(ang) + dz * sin(ang), p.y, hz - dx * sin(ang) + dz * cos(ang))
        }
        fun vista(p: V): V {
            val x1 = p.x * cyw + p.z * syw
            val z1 = -p.x * syw + p.z * cyw
            val y = p.y - cy0
            return V(x1, y * cp - z1 * sp, y * sp + z1 * cp)
        }
        fun dirVista(n: V): V {
            val x1 = n.x * cyw + n.z * syw; val z1 = -n.x * syw + n.z * cyw
            return V(x1, n.y * cp - z1 * sp, n.y * sp + z1 * cp)
        }
        fun normalPorta(n: V, i: Int): V {
            val a = e.portas[i] * 1.15 * LADO[i]
            return V(n.x * cos(a) + n.z * sin(a), n.y, -n.x * sin(a) + n.z * cos(a))
        }

        class Item(val chave: Double, val ordem: Int, val poli: Poligono)
        val itens = ArrayList<Item>(fs.size)
        val brilhos = ArrayList<Brilho>()
        val chaves = DoubleArray(fs.size) { Double.NaN }
        for ((idx, f) in fs.withIndex()) {
            if (f.parte in 5..8 && e.portas[f.parte - 5] < 0.02) continue
            val porta = if (f.parte in 1..4) f.parte - 1 else -1
            val pts = if (porta >= 0) f.pts.map { girarPorta(it, porta) } else f.pts
            val vs = pts.map { vista(it) }
            var n = dirVista(if (porta >= 0) normalPorta(f.normal, porta) else f.normal)
            val c = vs.fold(V(0.0, 0.0, 0.0)) { a, p -> a + p } * (1.0 / vs.size)
            val olho = V(0.0, 0.0, dist) - c
            if ((n dot olho) < 0) { if (!f.duplo) continue; n = n * -1.0 }
            // chave de profundidade: decalque fica logo acima da face base (se a porta está aberta, usa a própria)
            val portaAberta = porta >= 0 && e.portas[porta] > 0.05
            val chave = if (f.base >= 0 && !portaAberta && !chaves[f.base].isNaN()) chaves[f.base] + 1e-4 * (idx - f.base)
                        else c.z + (if (portaAberta) 0.0 else f.vies)
            chaves[idx] = chave
            val xs = FloatArray(vs.size); val ys = FloatArray(vs.size)
            for (i in vs.indices) {
                val k = foco / (dist - vs[i].z)
                xs[i] = (w / 2 - vs[i].x * k).toFloat(); ys[i] = (h * 0.55 - vs[i].y * k).toFloat()
            }
            val acesa = luzCor(f.luz, e)
            val cor = if (acesa != null) acesa.first else {
                val difusa = max(0.0, n dot luzDir)
                val ceu = 0.10 * max(0.0, n.y)
                val reflexo = if (f.brilho > 0) f.brilho * max(0.0, n dot meio).pow(22.0) * 0.55 else 0.0
                sombrear(f.cor, 0.38 + 0.68 * difusa + ceu, reflexo)
            }
            itens += Item(chave, idx, Poligono(xs, ys, cor, f.contorno))
            if (acesa != null && acesa.second > 0) {
                val k = foco / (dist - c.z)
                brilhos += Brilho((w / 2 - c.x * k).toFloat(), (h * 0.55 - c.y * k).toFloat(), (0.32 * acesa.second * k).toFloat(), acesa.first)
            }
        }
        if (e.luzInterna > 0.01) {
            val c = vista(V(0.4, 1.45, 0.0)); val k = foco / (dist - c.z)
            brilhos += Brilho((w / 2 - c.x * k).toFloat(), (h * 0.55 - c.y * k).toFloat(), (0.45 * k * e.luzInterna).toFloat(), rgb(150, 120, 80))
        }
        itens.sortWith(compareBy<Item> { it.chave }.thenBy { it.ordem })
        return Quadro(itens.map { it.poli }, brilhos)
    }
}
