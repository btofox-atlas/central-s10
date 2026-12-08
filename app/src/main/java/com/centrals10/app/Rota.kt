package com.centrals10.app

import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Rota de navegação (parte pura, sem Android): lê a resposta do OSRM, monta as instruções em português
 * e calcula onde o carro está na rota (distância até a próxima manobra, quanto falta, se saiu da rota).
 */
class Rota(val pontos: List<P>, val passos: List<Passo>, val distTotal: Double, val tempoTotal: Double) {
    data class P(val lat: Double, val lon: Double)

    /** Uma manobra. tipo/mod como o OSRM (turn/left...). saida: número da saída na rotatória. */
    data class Passo(val lat: Double, val lon: Double, val tipo: String, val mod: String, val nome: String,
                     val saida: Int, val dist: Double) {
        var noTrajeto = 0.0   // metros desde o começo da rota até esta manobra
    }

    /** Onde o carro está: metros já andados, fora da rota (m), próximo passo e distância até ele. */
    data class Progresso(val andado: Double, val fora: Double, val proximo: Int, val ateProximo: Double,
                         val falta: Double, val tempoFalta: Double, val indice: Int, val rumoRota: Double)

    private val acum = DoubleArray(pontos.size)
    private val lat0 = pontos.firstOrNull()?.lat ?: 0.0
    private val kx = 111320.0 * cos(Math.toRadians(lat0))
    private val ky = 110540.0

    init {
        for (i in 1 until pontos.size) acum[i] = acum[i - 1] + metros(pontos[i - 1], pontos[i])
        // posição de cada manobra ao longo da linha
        var j = 0
        for (p in passos) {
            var melhor = j; var md = Double.MAX_VALUE
            for (k in j until pontos.size) {
                val d = metros(pontos[k], P(p.lat, p.lon))
                if (d < md) { md = d; melhor = k }
                if (md < 1.0) break
            }
            p.noTrajeto = acum[melhor]; j = melhor
        }
    }

    val comprimento get() = if (acum.isEmpty()) 0.0 else acum.last()

    fun metros(a: P, b: P) = hypot((a.lon - b.lon) * kx, (a.lat - b.lat) * ky)

    /** Acha a posição na rota, procurando perto do último índice (dica). */
    fun progresso(lat: Double, lon: Double, dica: Int = 0): Progresso {
        val x = lon * kx; val y = lat * ky
        var melhorD = Double.MAX_VALUE; var melhorI = 0; var melhorT = 0.0
        val de = if (dica > 0) (dica - 10).coerceAtLeast(0) else 0
        val ate = if (dica > 0) (dica + 400).coerceAtMost(pontos.size - 1) else pontos.size - 1
        for (i in de until ate) {
            val ax = pontos[i].lon * kx; val ay = pontos[i].lat * ky
            val bx = pontos[i + 1].lon * kx; val by = pontos[i + 1].lat * ky
            val dx = bx - ax; val dy = by - ay
            val l2 = dx * dx + dy * dy
            val t = if (l2 < 1e-9) 0.0 else (((x - ax) * dx + (y - ay) * dy) / l2).coerceIn(0.0, 1.0)
            val d = hypot(ax + dx * t - x, ay + dy * t - y)
            if (d < melhorD) { melhorD = d; melhorI = i; melhorT = t }
        }
        if (pontos.size < 2) return Progresso(0.0, 0.0, passos.size - 1, 0.0, 0.0, 0.0, 0, 0.0)
        val andado = acum[melhorI] + (acum[melhorI + 1] - acum[melhorI]) * melhorT
        var prox = passos.indexOfFirst { it.noTrajeto > andado + 3 }
        if (prox < 0) prox = passos.size - 1
        val ate2 = (passos.getOrNull(prox)?.noTrajeto ?: comprimento) - andado
        val falta = (comprimento - andado).coerceAtLeast(0.0)
        val tempo = if (comprimento > 0) tempoTotal * falta / comprimento else 0.0
        val a = pontos[melhorI]; val b = pontos[melhorI + 1]
        val rumo = Math.toDegrees(atan2((b.lon - a.lon) * kx, (b.lat - a.lat) * ky))
        return Progresso(andado, melhorD, prox, ate2.coerceAtLeast(0.0), falta, tempo, melhorI, (rumo + 360) % 360)
    }

    companion object {
        /** Lê /route/v1/driving/... do OSRM (geometries=polyline6, steps=true). */
        fun deOsrm(texto: String): Rota {
            val j = JSONObject(texto)
            if (j.optString("code") != "Ok") throw IllegalStateException("Rota não encontrada (${j.optString("code")})")
            val r = j.getJSONArray("routes").getJSONObject(0)
            val pontos = decodificar(r.getString("geometry"), 1e6)
            val passos = ArrayList<Passo>()
            val legs = r.getJSONArray("legs")
            for (l in 0 until legs.length()) {
                val steps = legs.getJSONObject(l).getJSONArray("steps")
                for (s in 0 until steps.length()) {
                    val st = steps.getJSONObject(s)
                    val m = st.getJSONObject("maneuver")
                    val loc = m.getJSONArray("location")
                    val nome = st.optString("name").ifBlank { st.optString("ref") }
                    passos += Passo(loc.getDouble(1), loc.getDouble(0), m.optString("type"), m.optString("modifier"),
                        nome, m.optInt("exit", 0), st.optDouble("distance", 0.0))
                }
            }
            return Rota(pontos, passos, r.optDouble("distance"), r.optDouble("duration"))
        }

        /** Polyline do Google/OSRM (precisão 1e5 ou 1e6). */
        fun decodificar(s: String, prec: Double): List<P> {
            val out = ArrayList<P>()
            var i = 0; var lat = 0L; var lon = 0L
            while (i < s.length) {
                for (k in 0..1) {
                    var res = 0L; var shift = 0
                    while (true) {
                        val b = s[i++].code - 63
                        res = res or ((b and 0x1f).toLong() shl shift); shift += 5
                        if (b < 0x20) break
                    }
                    val d = if (res and 1L != 0L) (res shr 1).inv() else res shr 1
                    if (k == 0) lat += d else lon += d
                }
                out += P(lat / prec, lon / prec)
            }
            return out
        }

        private fun lado(mod: String) = when (mod) {
            "right" -> "à direita"; "left" -> "à esquerda"
            "slight right" -> "levemente à direita"; "slight left" -> "levemente à esquerda"
            "sharp right" -> "acentuadamente à direita"; "sharp left" -> "acentuadamente à esquerda"
            else -> ""
        }

        /** Frase da manobra, ex.: "Vire à direita na Rua XV". */
        fun instrucao(p: Passo): String {
            val na = if (p.nome.isNotBlank()) " na ${p.nome}" else ""
            val para = if (p.nome.isNotBlank()) " para ${p.nome}" else ""
            val dir = if (p.mod.contains("right")) "direita" else if (p.mod.contains("left")) "esquerda" else ""
            return when (p.tipo) {
                "depart" -> "Siga" + (if (p.nome.isNotBlank()) " pela ${p.nome}" else " em frente")
                "arrive" -> "Você chegou ao destino"
                "roundabout", "rotary" -> if (p.saida > 0) "Na rotatória, pegue a ${p.saida}ª saída$para" else "Entre na rotatória$para"
                "exit roundabout", "exit rotary" -> "Saia da rotatória$para"
                "fork" -> if (dir.isNotEmpty()) "Na bifurcação, mantenha-se à $dir$para" else "Na bifurcação, siga$para"
                "on ramp" -> "Pegue o acesso" + (if (dir.isNotEmpty()) " à $dir" else "") + para
                "off ramp" -> "Pegue a saída" + (if (dir.isNotEmpty()) " à $dir" else "") + para
                "merge" -> "Entre" + (if (dir.isNotEmpty()) " pela $dir" else "") + na
                "end of road" -> if (dir.isNotEmpty()) "No fim da via, vire à $dir$na" else "No fim da via, siga$na"
                "continue", "new name" -> if (p.mod == "straight" || p.mod.isBlank()) "Continue$na" else "Mantenha-se ${lado(p.mod)}$na"
                else -> when (p.mod) {
                    "uturn" -> "Faça o retorno$na"
                    "straight" -> "Siga em frente$na"
                    "" -> "Siga$na"
                    else -> "Vire ${lado(p.mod)}$na"
                }
            }
        }

        /** "300 m", "1,2 km" (arredondado para falar e mostrar). */
        fun distTexto(m: Double): String = when {
            m < 100 -> "${((m / 10).roundToInt() * 10).coerceAtLeast(10)} m"
            m < 1000 -> "${(m / 50).roundToInt() * 50} m"
            m < 10000 -> "%.1f km".format(m / 1000).replace('.', ',')
            else -> "${(m / 1000).roundToInt()} km"
        }

        /** Para falar: "Em 300 metros, vire à direita na Rua X". */
        fun aviso(p: Passo, dist: Double): String {
            val d = distTexto(dist).replace(" m", " metros").replace(" km", " quilômetros")
            val frase = instrucao(p)
            return "Em $d, " + frase.replaceFirstChar { it.lowercase() }
        }

        /** Ângulo da seta (graus, 0 = em frente, + direita) para desenhar a manobra. */
        fun anguloSeta(p: Passo): Int = when {
            p.tipo == "arrive" -> 999
            p.mod == "uturn" -> 180
            p.mod == "sharp right" -> 135; p.mod == "right" -> 90; p.mod == "slight right" -> 45
            p.mod == "sharp left" -> -135; p.mod == "left" -> -90; p.mod == "slight left" -> -45
            else -> 0
        }

        fun ehRotatoria(p: Passo) = p.tipo == "roundabout" || p.tipo == "rotary"

        @Suppress("unused") private fun quase(a: Double, b: Double) = abs(a - b) < 1e-6
    }
}
