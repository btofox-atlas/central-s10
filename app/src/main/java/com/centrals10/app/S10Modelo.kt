package com.centrals10.app

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * S10 cabine dupla em 3D, modelo próprio feito no código (poucas centenas de faces, leve para o rádio).
 * Parte pura (sem Android): monta as faces e projeta na tela. O desenho fica no S10View.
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

    // Partes: 0 = carroceria; 1..4 = portas (0 motorista, 1 passageiro, 2 traseira esq., 3 traseira dir.)
    // 5..8 = "buraco" da porta i (só aparece com ela aberta)
    class Face(val pts: List<V>, val cor: Int, val parte: Int = 0, val luz: Int = 0,
               val duplo: Boolean = false, var base: Int = -1, val brilho: Double = 0.0) {
        lateinit var normal: V
        val centro: V get() = pts.fold(V(0.0, 0.0, 0.0)) { a, p -> a + p } * (1.0 / pts.size)
    }

    fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    val COR_CORPO = rgb(78, 84, 94)        // grafite (a S10 do usuário é escura)
    private val VIDRO = rgb(22, 30, 42)
    private val PNEU = rgb(24, 24, 26)
    private val RODA = rgb(150, 156, 164)
    private val PRETO = rgb(34, 35, 38)
    private val PLASTICO = rgb(52, 54, 58)
    private val CROMO = rgb(175, 180, 188)
    private val CACAMBA = rgb(40, 41, 44)
    private val INTERIOR = rgb(14, 15, 18)

    // Dobradiça de cada porta: x da frente da porta e o lado (+1 esquerda, -1 direita)
    val DOBRADICA_X = doubleArrayOf(1.20, 1.20, 0.10, 0.10)
    val LADO = doubleArrayOf(1.0, -1.0, 1.0, -1.0)

    val faces: List<Face> by lazy { montar() }

    // ---------------- montagem ----------------
    private class Construtor {
        val faces = ArrayList<Face>()
        fun add(f: Face, centroParte: V): Int {
            f.normal = normalDe(f.pts, f.centro - centroParte)
            faces += f; return faces.size - 1
        }
        /** Decalque: fica colado numa face (desenha logo depois dela). */
        fun decal(f: Face, base: Int, empurra: V): Int {
            f.normal = normalDe(f.pts, empurra)
            f.base = base
            faces += f; return faces.size - 1
        }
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

    /** Extruda um perfil (x,y) entre z0(y) e z1(y) nos dois lados (zLado = +1 ou -1 quando só um lado). */
    private fun prisma(c: Construtor, perfil: List<Pair<Double, Double>>, zIn: (Double) -> Double, zOut: (Double) -> Double,
                       corLado: Int, corFaixa: (Int) -> Int, corDentro: Int = corLado, parte: Int = 0): IntArray {
        val fora = perfil.map { (x, y) -> V(x, y, zOut(y)) }
        val dentro = perfil.map { (x, y) -> V(x, y, zIn(y)) }
        val cx = perfil.sumOf { it.first } / perfil.size; val cy = perfil.sumOf { it.second } / perfil.size
        val cz = (zIn(cy) + zOut(cy)) / 2
        val centro = V(cx, cy, cz)
        val ladoFora = c.add(Face(fora, corLado, parte), centro)
        c.add(Face(dentro, corDentro, parte), centro)
        for (i in perfil.indices) {
            val j = (i + 1) % perfil.size
            c.add(Face(listOf(fora[i], fora[j], dentro[j], dentro[i]), corFaixa(i), parte), centro)
        }
        return intArrayOf(ladoFora)
    }

    private fun caixa(c: Construtor, x0: Double, x1: Double, y0: Double, y1: Double, z0: Double, z1: Double, cor: Int,
                      luz: Int = 0, brilho: Double = 0.0) {
        val centro = V((x0 + x1) / 2, (y0 + y1) / 2, (z0 + z1) / 2)
        fun f(vararg p: V) = c.add(Face(p.toList(), cor, 0, luz, brilho = brilho), centro)
        f(V(x0, y0, z0), V(x1, y0, z0), V(x1, y1, z0), V(x0, y1, z0))
        f(V(x0, y0, z1), V(x1, y0, z1), V(x1, y1, z1), V(x0, y1, z1))
        f(V(x0, y0, z0), V(x0, y1, z0), V(x0, y1, z1), V(x0, y0, z1))
        f(V(x1, y0, z0), V(x1, y1, z0), V(x1, y1, z1), V(x1, y0, z1))
        f(V(x0, y1, z0), V(x1, y1, z0), V(x1, y1, z1), V(x0, y1, z1))
        f(V(x0, y0, z0), V(x1, y0, z0), V(x1, y0, z1), V(x0, y0, z1))
    }

    private fun arco(cx: Double, cy: Double, r: Double, de: Double, ate: Double, n: Int) =
        (0..n).map { val a = (de + (ate - de) * it / n) * PI / 180; (cx + r * cos(a)) to (cy + r * sin(a)) }

    private fun roda(c: Construtor, cx: Double, cz: Double, lado: Double) {
        val r = 0.40; val cy = 0.40; val n = 16
        val zf = cz + lado * 0.14; val zd = cz - lado * 0.14
        val centro = V(cx, cy, cz)
        val anelF = (0 until n).map { val a = 2 * PI * it / n; V(cx + r * cos(a), cy + r * sin(a), zf) }
        val anelD = (0 until n).map { val a = 2 * PI * it / n; V(cx + r * cos(a), cy + r * sin(a), zd) }
        val tampa = c.add(Face(anelF, PNEU), centro)
        for (i in 0 until n) { val j = (i + 1) % n; c.add(Face(listOf(anelF[i], anelF[j], anelD[j], anelD[i]), PNEU), centro) }
        val fora = V(0.0, 0.0, lado)
        val aro = (0 until n).map { val a = 2 * PI * it / n; V(cx + 0.27 * cos(a), cy + 0.27 * sin(a), zf + lado * 0.004) }
        val iAro = c.decal(Face(aro, RODA), tampa, fora)
        // raios (6) e centro
        for (k in 0 until 6) {
            val a = 2 * PI * k / 6 + 0.3
            val p1 = V(cx + 0.07 * cos(a - 0.25), cy + 0.07 * sin(a - 0.25), zf + lado * 0.008)
            val p2 = V(cx + 0.24 * cos(a - 0.12), cy + 0.24 * sin(a - 0.12), zf + lado * 0.008)
            val p3 = V(cx + 0.24 * cos(a + 0.12), cy + 0.24 * sin(a + 0.12), zf + lado * 0.008)
            val p4 = V(cx + 0.07 * cos(a + 0.25), cy + 0.07 * sin(a + 0.25), zf + lado * 0.008)
            c.decal(Face(listOf(p1, p2, p3, p4), rgb(70, 74, 80)), iAro, fora)
        }
    }

    private fun montar(): List<Face> {
        val c = Construtor()
        val W = 0.93

        // --- Parte de baixo: capô + cabine, com caixa de roda dianteira ---
        val baixo = ArrayList<Pair<Double, Double>>()
        baixo += listOf(2.74 to 0.40, 2.80 to 0.66, 2.77 to 1.02, 2.56 to 1.13, 1.30 to 1.24, -0.48 to 1.24, -0.48 to 0.42)
        baixo += 1.17 to 0.42
        baixo += arco(1.65, 0.40, 0.48, 180.0, 0.0, 9)
        baixo += 2.13 to 0.40
        val corFaixaBaixo = { i: Int -> when (i) { 1 -> PRETO; 0 -> PLASTICO; else -> COR_CORPO } }
        val ladoE = prisma(c, baixo, { -W }, { W }, COR_CORPO, corFaixaBaixo)[0]
        val ladoD = ladoE + 1

        // --- Vidros/coluna: cabine de cima (afina para o teto) ---
        val cima = listOf(1.30 to 1.24, 0.45 to 1.80, -0.32 to 1.82, -0.46 to 1.76, -0.48 to 1.24)
        val zCima = { y: Double -> 0.91 - (y - 1.24) * 0.28 }
        val faixaCima = { i: Int -> when (i) { 0, 3 -> VIDRO; else -> COR_CORPO } }
        val cimaE = prisma(c, cima, { -zCima(it) }, { zCima(it) }, COR_CORPO, faixaCima)[0]
        val cimaD = cimaE + 1

        // --- Caçamba: paredes, tampa, assoalho ---
        val cac = ArrayList<Pair<Double, Double>>()
        cac += listOf(-0.50 to 1.16, -2.70 to 1.16, -2.70 to 0.42, -1.93 to 0.42)
        cac += arco(-1.45, 0.40, 0.48, 180.0, 0.0, 9)
        cac += -0.50 to 0.42
        prisma(c, cac, { 0.87 }, { W }, COR_CORPO, { COR_CORPO }, CACAMBA)
        prisma(c, cac, { -0.87 }, { -W }, COR_CORPO, { COR_CORPO }, CACAMBA)
        caixa(c, -2.70, -2.64, 0.42, 1.16, -0.87, 0.87, COR_CORPO)          // tampa
        caixa(c, -0.56, -0.50, 0.78, 1.16, -0.87, 0.87, CACAMBA)            // parede da frente
        c.add(Face(listOf(V(-2.64, 0.78, -0.87), V(-0.56, 0.78, -0.87), V(-0.56, 0.78, 0.87), V(-2.64, 0.78, 0.87)), CACAMBA),
            V(-1.6, 0.0, 0.0))

        // --- Para-choques, retrovisores ---
        caixa(c, 2.70, 2.88, 0.34, 0.62, -0.90, 0.90, PLASTICO)
        caixa(c, -2.82, -2.66, 0.36, 0.54, -0.92, 0.92, PLASTICO)
        for (s in listOf(1.0, -1.0)) caixa(c, 1.05, 1.22, 1.28, 1.44, if (s > 0) 0.92 else -1.10, if (s > 0) 1.10 else -0.92, COR_CORPO)

        // --- Frente: grade, farol, seta ---
        val frenteIdx = ladoE + 2 + 1   // faixa do perfil "baixo" entre (2.80,0.66) e (2.77,1.02)
        fun xFrente(y: Double) = 2.80 + (y - 0.66) / (1.02 - 0.66) * (2.77 - 2.80) + 0.006
        fun quadFrente(z0: Double, z1: Double, y0: Double, y1: Double) =
            listOf(V(xFrente(y0), y0, z0), V(xFrente(y0), y0, z1), V(xFrente(y1), y1, z1), V(xFrente(y1), y1, z0))
        val praFrente = V(1.0, 0.0, 0.0)
        c.decal(Face(quadFrente(-0.48, 0.48, 0.70, 0.98), PRETO), frenteIdx, praFrente)
        c.decal(Face(quadFrente(-0.46, 0.46, 0.84, 0.88).map { it + V(0.003, 0.0, 0.0) }, CROMO), frenteIdx, praFrente)
        c.decal(Face(quadFrente(0.50, 0.88, 0.88, 1.01), rgb(120, 126, 134), luz = FAROL_E), frenteIdx, praFrente)
        c.decal(Face(quadFrente(-0.88, -0.50, 0.88, 1.01), rgb(120, 126, 134), luz = FAROL_D), frenteIdx, praFrente)
        c.decal(Face(quadFrente(0.74, 0.88, 0.80, 0.87), rgb(110, 80, 30), luz = SETA_FE), frenteIdx, praFrente)
        c.decal(Face(quadFrente(-0.88, -0.74, 0.80, 0.87), rgb(110, 80, 30), luz = SETA_FD), frenteIdx, praFrente)
        // farol "dobrando" para o lado
        for ((base, s, luz) in listOf(Triple(ladoE, 1.0, FAROL_E), Triple(ladoD, -1.0, FAROL_D))) {
            val z = s * (W + 0.004)
            c.decal(Face(listOf(V(2.45, 0.96, z), V(2.74, 0.94, z), V(2.74, 1.04, z), V(2.50, 1.09, z)), rgb(120, 126, 134), luz = luz),
                base, V(0.0, 0.0, s))
        }

        // --- Traseira: lanternas (vermelho, âmbar, ré) e brake light ---
        for ((s, l, t, r) in listOf(Quad4(1.0, LANT_E, SETA_TE, RE_E), Quad4(-1.0, LANT_D, SETA_TD, RE_D))) {
            val z0 = if (s > 0) 0.80 else -0.94; val z1 = if (s > 0) 0.94 else -0.80
            caixa(c, -2.72, -2.66, 0.94, 1.13, z0, z1, rgb(90, 18, 18), luz = l)
            caixa(c, -2.72, -2.66, 0.85, 0.94, z0, z1, rgb(110, 70, 20), luz = t)
            caixa(c, -2.72, -2.66, 0.76, 0.85, z0, z1, rgb(120, 120, 124), luz = r)
        }
        caixa(c, -0.50, -0.47, 1.74, 1.79, -0.22, 0.22, rgb(70, 14, 14), luz = BREAKE_LIGHT)

        // --- Portas (painel + vidro + maçaneta) e o "buraco" de cada uma ---
        for (p in 0..3) {
            val s = LADO[p]; val dianteira = p < 2
            val xa = if (dianteira) 1.20 else 0.10; val xb = if (dianteira) 0.12 else -0.42
            val z = s * (W + 0.008)
            val baseBaixo = if (s > 0) ladoE else ladoD
            val baseCima = if (s > 0) cimaE else cimaD
            val fora = V(0.0, 0.0, s)
            // buraco (interior) - só aparece com a porta aberta
            c.decal(Face(listOf(V(xa, 0.48, s * (W + 0.003)), V(xb, 0.48, s * (W + 0.003)), V(xb, 1.24, s * (W + 0.003)), V(xa, 1.24, s * (W + 0.003))),
                INTERIOR, parte = 5 + p), baseBaixo, fora)
            fun zc(y: Double) = s * (zCima(y) + 0.004)
            val janela = if (dianteira) listOf(1.24 to 1.27, 0.12 to 1.27, 0.12 to 1.74, 0.56 to 1.74) else listOf(0.08 to 1.27, -0.42 to 1.27, -0.42 to 1.72, 0.08 to 1.72)
            c.decal(Face(janela.map { (x, y) -> V(x, y, zc(y)) }, INTERIOR, parte = 5 + p), baseCima, fora)
            // porta
            val painel = c.decal(Face(listOf(V(xa, 0.48, z), V(xb, 0.48, z), V(xb, 1.25, z), V(xa, 1.25, z)), COR_CORPO, parte = 1 + p, duplo = true),
                baseBaixo, fora)
            c.decal(Face(listOf(V(xb + 0.10, 1.04, z + s * 0.004), V(xb + 0.26, 1.04, z + s * 0.004), V(xb + 0.26, 1.08, z + s * 0.004), V(xb + 0.10, 1.08, z + s * 0.004)),
                PRETO, parte = 1 + p), painel, fora)
            c.decal(Face(janela.map { (x, y) -> V(x, y, zc(y) + s * 0.004) }, VIDRO, parte = 1 + p, duplo = true, brilho = 0.25), baseCima, fora)
        }

        // --- Rodas ---
        for ((x, z) in listOf(1.65 to 0.80, 1.65 to -0.80, -1.45 to 0.80, -1.45 to -0.80)) roda(c, x, z, if (z > 0) 1.0 else -1.0)
        return c.faces
    }
    private data class Quad4(val s: Double, val l: Int, val t: Int, val r: Int)

    // ---------------- cena (estado + projeção) ----------------
    class Cena {
        var yaw = 0.6               // giro (rad)
        var pitch = 0.32            // olhando de cima
        val portas = DoubleArray(4) // 0 fechada .. 1 aberta
        var lanterna = false; var farolAlto = false; var freio = false; var re = false
        var setaE = false; var setaD = false   // acesas AGORA (piscando)
        var luzInterna = 0.0
    }

    class Poligono(val xs: FloatArray, val ys: FloatArray, val cor: Int)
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

    private fun sombrear(cor: Int, k: Double): Int {
        val r = ((cor shr 16 and 255) * k).toInt().coerceIn(0, 255)
        val g = ((cor shr 8 and 255) * k).toInt().coerceIn(0, 255)
        val b = ((cor and 255) * k).toInt().coerceIn(0, 255)
        return rgb(r, g, b)
    }

    /** Projeta o modelo numa tela de [w] x [h] pixels. */
    fun projetar(e: Cena, w: Float, h: Float): Quadro {
        val fs = faces
        val cy0 = 0.95
        val cyw = cos(e.yaw); val syw = sin(e.yaw); val cp = cos(e.pitch); val sp = sin(e.pitch)
        val dist = 9.0
        val foco = minOf(w * 1.32, h * 2.3).toDouble()
        val luzDir = V(-0.35, 0.85, 0.55).norm()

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
            val chave = if (f.base >= 0 && !portaAberta && !chaves[f.base].isNaN()) chaves[f.base] + 1e-4 * (idx - f.base) else c.z
            chaves[idx] = chave
            val xs = FloatArray(vs.size); val ys = FloatArray(vs.size)
            for (i in vs.indices) {
                val k = foco / (dist - vs[i].z)
                xs[i] = (w / 2 - vs[i].x * k).toFloat(); ys[i] = (h * 0.54 - vs[i].y * k).toFloat()
            }
            val acesa = luzCor(f.luz, e)
            val cor = if (acesa != null) acesa.first else {
                val difusa = max(0.0, n dot luzDir)
                val reflexo = if (f.brilho > 0) f.brilho * Math.pow(max(0.0, n.y * 0.5 + n.z * 0.5), 6.0) else 0.0
                sombrear(f.cor, 0.42 + 0.75 * difusa + reflexo * 2.0)
            }
            itens += Item(chave, idx, Poligono(xs, ys, cor))
            if (acesa != null && acesa.second > 0) {
                val k = foco / (dist - c.z)
                brilhos += Brilho((w / 2 - c.x * k).toFloat(), (h * 0.54 - c.y * k).toFloat(), (0.32 * acesa.second * k).toFloat(), acesa.first)
            }
        }
        if (e.luzInterna > 0.01) {
            val c = vista(V(0.4, 1.45, 0.0)); val k = foco / (dist - c.z)
            brilhos += Brilho((w / 2 - c.x * k).toFloat(), (h * 0.54 - c.y * k).toFloat(), (0.45 * k * e.luzInterna).toFloat(), rgb(150, 120, 80))
        }
        itens.sortWith(compareBy<Item> { it.chave }.thenBy { it.ordem })
        return Quadro(itens.map { it.poli }, brilhos)
    }
}
