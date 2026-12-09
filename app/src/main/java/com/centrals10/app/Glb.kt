package com.centrals10.app

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Leitor simples de arquivo .glb (glTF 2.0 binário), só o que a S10 3D usa:
 * nós com translação e uma malha (POSITION, NORMAL, TEXCOORD_0, índices) e uma imagem embutida.
 * Puro (sem Android) para dar para testar no PC.
 */
object Glb {
    class No(
        val nome: String,
        val translacao: FloatArray,
        /** Triângulos sem índice, 8 floats por vértice: x y z, nx ny nz, u v. */
        val dados: FloatArray,
    ) {
        val vertices get() = dados.size / 8
        /** Centro dos vértices (em coordenadas do modelo, já com a translação). */
        val centro: FloatArray by lazy {
            val c = FloatArray(3); val n = vertices.coerceAtLeast(1)
            for (i in 0 until vertices) for (k in 0..2) c[k] += dados[i * 8 + k]
            FloatArray(3) { c[it] / n + translacao[it] }
        }
        /** Metade do maior lado da caixa em volta. */
        val raio: Float by lazy {
            val mn = FloatArray(3) { Float.MAX_VALUE }; val mx = FloatArray(3) { -Float.MAX_VALUE }
            for (i in 0 until vertices) for (k in 0..2) { val v = dados[i * 8 + k]; if (v < mn[k]) mn[k] = v; if (v > mx[k]) mx[k] = v }
            (0..2).maxOf { mx[it] - mn[it] } / 2
        }
    }

    class Modelo(val nos: List<No>, val imagem: ByteArray?)

    fun ler(b: ByteArray): Modelo {
        val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        require(bb.getInt(0) == 0x46546C67) { "não é um arquivo glb" }
        val jsonTam = bb.getInt(12)
        val json = Json.ler(String(b, 20, jsonTam, Charsets.UTF_8)) as Map<*, *>
        val bin = 20 + jsonTam + 8

        val views = json["bufferViews"] as List<*>
        val acessos = json["accessors"] as List<*>
        val malhas = json["meshes"] as List<*>

        fun num(o: Any?) = (o as Number).toInt()
        fun view(i: Int): Pair<Int, Int> { val v = views[i] as Map<*, *>; return (bin + num(v["byteOffset"] ?: 0)) to num(v["byteLength"]) }

        /** Lê um accessor inteiro como floats (n comps) ou como inteiros (índices). */
        fun floats(i: Int, comps: Int): FloatArray {
            val a = acessos[i] as Map<*, *>
            val (ini, _) = view(num(a["bufferView"]))
            val off = ini + num(a["byteOffset"] ?: 0); val n = num(a["count"])
            val v = views[num(a["bufferView"])] as Map<*, *>
            val passo = (v["byteStride"] as Number?)?.toInt() ?: (comps * 4)
            return FloatArray(n * comps) { bb.getFloat(off + (it / comps) * passo + (it % comps) * 4) }
        }
        fun indices(i: Int): IntArray {
            val a = acessos[i] as Map<*, *>
            val off = view(num(a["bufferView"])).first + num(a["byteOffset"] ?: 0); val n = num(a["count"])
            return when (num(a["componentType"])) {
                5125 -> IntArray(n) { bb.getInt(off + it * 4) }
                5123 -> IntArray(n) { bb.getShort(off + it * 2).toInt() and 0xFFFF }
                else -> IntArray(n) { b[off + it].toInt() and 0xFF }
            }
        }

        val nos = ArrayList<No>()
        for (n in json["nodes"] as List<*>) {
            n as Map<*, *>
            val m = n["mesh"] ?: continue
            val t = (n["translation"] as List<*>?)?.map { (it as Number).toFloat() }?.toFloatArray() ?: FloatArray(3)
            val partes = ArrayList<FloatArray>()
            for (p in (malhas[num(m)] as Map<*, *>)["primitives"] as List<*>) {
                p as Map<*, *>
                val at = p["attributes"] as Map<*, *>
                val pos = floats(num(at["POSITION"]), 3)
                val nor = at["NORMAL"]?.let { floats(num(it), 3) }
                val uv = at["TEXCOORD_0"]?.let { floats(num(it), 2) }
                val idx = p["indices"]?.let { indices(num(it)) } ?: IntArray(pos.size / 3) { it }
                val d = FloatArray(idx.size * 8)
                for ((k, i) in idx.withIndex()) {
                    val o = k * 8
                    d[o] = pos[i * 3]; d[o + 1] = pos[i * 3 + 1]; d[o + 2] = pos[i * 3 + 2]
                    if (nor != null) { d[o + 3] = nor[i * 3]; d[o + 4] = nor[i * 3 + 1]; d[o + 5] = nor[i * 3 + 2] } else d[o + 4] = 1f
                    if (uv != null) { d[o + 6] = uv[i * 2]; d[o + 7] = uv[i * 2 + 1] }
                }
                partes += d
            }
            val tudo = FloatArray(partes.sumOf { it.size }); var o = 0
            for (pt in partes) { pt.copyInto(tudo, o); o += pt.size }
            nos += No(n["name"] as String? ?: "", t, tudo)
        }
        val img = (json["images"] as List<*>?)?.firstOrNull()?.let { im ->
            val (ini, tam) = view(num((im as Map<*, *>)["bufferView"])); b.copyOfRange(ini, ini + tam)
        }
        return Modelo(nos, img)
    }

    /** JSON mínimo (objetos viram Map, listas List, números Double). */
    object Json {
        fun ler(s: String): Any? { val p = intArrayOf(0); return valor(s, p) }
        private fun esp(s: String, p: IntArray) { while (p[0] < s.length && s[p[0]].isWhitespace()) p[0]++ }
        private fun valor(s: String, p: IntArray): Any? {
            esp(s, p)
            return when (s[p[0]]) {
                '{' -> {
                    p[0]++; val m = LinkedHashMap<String, Any?>()
                    while (true) {
                        esp(s, p); if (s[p[0]] == '}') { p[0]++; break }
                        val k = texto(s, p); esp(s, p); p[0]++ // ':'
                        m[k] = valor(s, p); esp(s, p)
                        if (s[p[0]] == ',') p[0]++
                    }
                    m
                }
                '[' -> {
                    p[0]++; val l = ArrayList<Any?>()
                    while (true) {
                        esp(s, p); if (s[p[0]] == ']') { p[0]++; break }
                        l += valor(s, p); esp(s, p)
                        if (s[p[0]] == ',') p[0]++
                    }
                    l
                }
                '"' -> texto(s, p)
                't' -> { p[0] += 4; true }
                'f' -> { p[0] += 5; false }
                'n' -> { p[0] += 4; null }
                else -> {
                    val ini = p[0]
                    while (p[0] < s.length && (s[p[0]].isDigit() || s[p[0]] in "+-.eE")) p[0]++
                    s.substring(ini, p[0]).toDouble()
                }
            }
        }
        private fun texto(s: String, p: IntArray): String {
            p[0]++; val sb = StringBuilder()
            while (s[p[0]] != '"') {
                var c = s[p[0]]
                if (c == '\\') {
                    p[0]++; c = s[p[0]]
                    when (c) {
                        'n' -> c = '\n'; 't' -> c = '\t'; 'r' -> c = '\r'; 'b' -> c = '\b'; 'f' -> c = '\u000c'
                        'u' -> { c = s.substring(p[0] + 1, p[0] + 5).toInt(16).toChar(); p[0] += 4 }
                    }
                }
                sb.append(c); p[0]++
            }
            p[0]++
            return sb.toString()
        }
    }
}
