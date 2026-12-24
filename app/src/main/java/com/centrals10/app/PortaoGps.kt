package com.centrals10.app

import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import kotlin.math.cos
import kotlin.math.hypot

/**
 * Rádio (S10): chegando perto de um lugar guardado que tem portão (casa, barracão), pergunta "Abrir o portão?".
 * Só abre se a pessoa disser "sim" (ou tocar em Abrir). Nunca abre sozinho.
 *
 * Para não perguntar à toa: o lugar só fica "armado" depois que o carro esteve a mais de [LONGE] m dele
 * (sair de casa não pergunta; ligar o carro já em casa não pergunta). Pergunta uma vez ao entrar no raio de [PERTO] m
 * andando, e só arma de novo quando se afastar.
 *
 * Saída (pedido do usuário 16/12/2026): ligou o carro dentro do raio de [perto] do lugar e o carro começou a se mexer
 * (ré engatada, velocidade >= 3 km/h ou andou [MOVEU] m) -> "Abrir o portão para sair?", uma vez por partida.
 * Depois de abrir vem a mesma pergunta de fechar da chegada (farol alto 2x).
 */
object PortaoGps {
    /** Pergunta a 50 m: dá para ver o portão (pedido do usuário 15/12/2026). */
    const val PERTO = 50.0
    /** Casa: chega mais rápido (asfalto), pergunta a 100 m (pedido do usuário 15/12/2026). Barracão fica nos 50 m (estrada ruim). */
    const val PERTO_CASA = 100.0
    fun perto(nome: String) = if (nome == "casa") PERTO_CASA else PERTO
    /** Saída: ligou a menos disso do lugar. Barracão 80 m (o carro fica parado ~62 m do ponto, 17/12/2026); casa igual à chegada. */
    const val SAIDA_BARRACAO = 80.0
    fun raioSaida(nome: String) = if (nome == "barracao") SAIDA_BARRACAO else perto(nome)
    /** Arma quando o carro esteve a mais que isso do lugar (casa e barracão ficam perto um do outro). */
    const val LONGE = 200.0
    /** Chegando (armado e mais perto que isso): fica só na carroceria para não perder a piscada do farol. */
    const val FOCO = 250.0
    /** Precisão mínima do GPS para perguntar (a 50 m, um erro de 50 m perguntaria na hora errada). */
    const val PRECISAO_PERGUNTA = 25f
    /** Lugares guardados que têm portão no PPA ON (nome igual ao do Comandos.Portao). */
    val COM_PORTAO = listOf("casa", "barracao")
    /** Andou isso desde onde estava parado ao ligar = começou a sair (o GPS parado varia uns 2-4 m). */
    const val MOVEU = 10.0

    private var app: Context? = null
    private val armado = HashMap<String, Boolean>()
    /** Lugares onde o PPA ON já foi acordado nesta chegada (uma vez só; volta a valer quando se afastar). */
    private val acordouChegada = HashSet<String>()
    /** Para o diário: o que já foi anotado nesta chegada (perto / no raio), e o motivo de estar desligado. */
    private val anotado = HashMap<String, Int>()
    private var motivoAnotado: String? = null
    /** Saída: lugar onde o carro foi ligado -> posição de partida (lat, lon). Sai da lista ao perguntar ou ao se afastar. */
    private val saida = HashMap<String, Pair<Double, Double>>()
    /** Chave ligada de novo com o processo ainda vivo: recomeça como se tivesse acabado de ligar. */
    private var partidaVista = 0

    fun iniciar(c: Context) {
        if (app != null) return
        app = c.applicationContext
        Carroceria.aoPiscarDuplo = { Assistente.piscouFarol(c.applicationContext) }
        try {
            val lm = c.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            @Suppress("MissingPermission")
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, ouvinte, Looper.getMainLooper())
        } catch (_: Exception) {}
    }

    private val ouvinte = object : LocationListener {
        override fun onLocationChanged(l: Location) { try { novaPosicao(l) } catch (_: Exception) {} }
        @Deprecated("API antiga") override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
        override fun onProviderEnabled(p: String) {}
        override fun onProviderDisabled(p: String) {}
    }

    fun metros(aLat: Double, aLon: Double, bLat: Double, bLon: Double) =
        hypot((aLon - bLon) * 111320.0 * cos(Math.toRadians(aLat)), (aLat - bLat) * 110540.0)

    /**
     * Decide (puro, testável): devolve true quando deve perguntar. Atualiza o "armado" do lugar.
     * armadoAntes = null: ainda não se sabe (acabou de ligar) -> só arma se estiver longe.
     */
    /** Saída (puro, testável): ligou perto do lugar ([candidato]) e o carro começou a se mexer. */
    fun decidirSaida(candidato: Boolean, kmh: Double, re: Boolean, andouM: Double): Boolean =
        candidato && (re || kmh >= 3 || andouM >= MOVEU)

    fun decidir(armadoAntes: Boolean?, distancia: Double, kmh: Double, perto: Double = PERTO): Pair<Boolean, Boolean> {
        var arm = armadoAntes ?: false
        if (distancia > LONGE) arm = true
        if (arm && distancia < perto && kmh >= 3) return true to false
        return false to arm
    }

    /**
     * Ligou o carro em casa/barracão? Pela última posição conhecida (o carro estava parado: vale mesmo antiga).
     * Usado para abrir o PPA ON ANTES da música (pedido do usuário 21/12/2026: o portão é mais importante).
     */
    @android.annotation.SuppressLint("MissingPermission")
    fun lugarAoLigar(c: Context): String? {
        if (!Prefs.ehS10(c) || !Prefs.portaoGps(c) || Prefs.portaoWidget(c) == 0) return null
        // 1º a posição que a Central guardou (o rádio fica parado desligado: ela continua valendo); senão a do Android.
        val pos = posicaoGuardada(c) ?: run {
            val lm = c.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
            try {
                listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                    .mapNotNull { p -> try { lm.getLastKnownLocation(p) } catch (_: Exception) { null } }.maxByOrNull { it.time }
            } catch (_: Exception) { null }?.let { it.latitude to it.longitude }
        }
        if (pos == null) { Diario.anotar("portão: ao ligar, sem posição guardada"); return null }
        return COM_PORTAO.firstOrNull { nome ->
            val d = Prefs.lugar(c, nome) ?: return@firstOrNull false
            val la = d.lat ?: return@firstOrNull false; val lo = d.lon ?: return@firstOrNull false
            metros(pos.first, pos.second, la, lo) < maxOf(raioSaida(nome), 120.0)
        }
    }

    private var guardadaEm = 0L

    /**
     * Guarda a última posição boa (22/12/2026): ao ligar, o GPS leva 7-40 s para achar a posição e o Android do rádio
     * não tem a última posição depois que reinicia. Com ela guardada, ligar em casa/barracão já abre o PPA ON na hora.
     */
    private fun guardarPosicao(c: Context, l: Location) {
        if (l.hasAccuracy() && l.accuracy > 50f) return
        val agora = android.os.SystemClock.elapsedRealtime()
        if (agora - guardadaEm < 20_000L && guardadaEm != 0L) return
        guardadaEm = agora
        c.getSharedPreferences("gps", 0).edit()
            .putString("lat", l.latitude.toString()).putString("lon", l.longitude.toString())
            .putLong("hora", System.currentTimeMillis()).apply()
    }

    /** Última posição guardada (lat, lon), ou null. */
    fun posicaoGuardada(c: Context): Pair<Double, Double>? {
        val p = c.getSharedPreferences("gps", 0)
        val la = p.getString("lat", null)?.toDoubleOrNull() ?: return null
        val lo = p.getString("lon", null)?.toDoubleOrNull() ?: return null
        return la to lo
    }

    private fun novaPosicao(l: Location) {
        val c = app ?: return
        guardarPosicao(c, l)
        val motivo = when {
            !Prefs.ehS10(c) -> "não é a S10"
            !Prefs.portaoGps(c) -> "desligado nos ajustes"
            Prefs.portaoWidget(c) == 0 -> "sem o widget do PPA ON"
            COM_PORTAO.none { Prefs.lugar(c, it)?.lat != null } -> "nenhum lugar guardado (casa/barracão)"
            else -> "ok"
        }
        if (motivo != motivoAnotado) {
            motivoAnotado = motivo
            Diario.anotar("portão pelo GPS: " + if (motivo == "ok") "vigiando " + COM_PORTAO.filter { Prefs.lugar(c, it)?.lat != null } else motivo)
        }
        if (motivo != "ok") return
        if (AcordarReceiver.partidas.numero != partidaVista) {
            // A chave foi desligada e ligada de novo sem o rádio ter fechado o app: nova partida.
            armado.clear(); saida.clear()
            partidaVista = AcordarReceiver.partidas.numero
        }
        if (AcordarReceiver.desligando(c)) return
        val ruim = l.hasAccuracy() && l.accuracy > PRECISAO_PERGUNTA
        val kmh = Obd.valor("vel") ?: if (l.hasSpeed()) l.speed * 3.6 else 0.0
        for (nome in COM_PORTAO) {
            val d = Prefs.lugar(c, nome) ?: continue
            val la = d.lat ?: continue; val lo = d.lon ?: continue
            val dist = metros(l.latitude, l.longitude, la, lo)
            // Diário: entrou no raio de 900 m e no de 300 m (uma vez por chegada), com o porquê se não for perguntar.
            val nivel = when { dist < perto(nome) -> 2; dist < FOCO -> 1; else -> 0 }
            if (nivel == 0 && dist > LONGE) { anotado.remove(nome); acordouChegada.remove(nome); Assistente.cancelarFechar(c, "saiu de perto", nome); Assistente.cancelarPergunta(c, nome) }
            if (nivel > (anotado[nome] ?: 0)) {
                anotado[nome] = nivel
                Diario.anotar("portão pelo GPS: $nome a ${dist.toInt()} m, ${kmh.toInt()} km/h, precisão ${if (l.hasAccuracy()) l.accuracy.toInt() else -1} m, " +
                    "armado=${armado[nome]}" + if (ruim) " (GPS impreciso, ignorando)" else "")
            }
            if (ruim) continue
            // Saída: primeira posição boa depois de ligar, dentro do raio do lugar = candidato a sair por esse portão.
            if (armado[nome] == null && dist < raioSaida(nome) && !saida.containsKey(nome)) {
                saida[nome] = l.latitude to l.longitude
                Diario.anotar("portão pelo GPS: ligou perto de $nome (${dist.toInt()} m): pergunta ao começar a sair")
            }
            if (dist > LONGE && saida.remove(nome) != null) Diario.anotar("portão pelo GPS: saiu de $nome sem perguntar")
            saida[nome]?.let { (la0, lo0) ->
                Obd.carroceriaAte = System.currentTimeMillis() + 60_000L   // ver a ré e a piscada do farol
                val andou = metros(l.latitude, l.longitude, la0, lo0)
                if (decidirSaida(true, kmh, Carroceria.estado.re == true, andou)) {
                    saida.remove(nome)
                    armado[nome] = false   // não pergunta de novo ao chegar enquanto não se afastar
                    if (Portoes.precisaAcordar()) Portoes.acordar(c, "saindo de $nome")
                    Diario.anotar("portão pelo GPS: saindo de $nome (${dist.toInt()} m, ${kmh.toInt()} km/h, ré=${Carroceria.estado.re}, andou ${andou.toInt()} m), perguntando")
                    Assistente.perguntarPortao(c, nome, saida = true)
                    return
                }
            }
            val (perguntar, arm) = decidir(armado[nome], dist, kmh, perto(nome))
            armado[nome] = arm
            // Chegando (veio de longe): fica só na carroceria para não perder a piscada do farol alto.
            if ((arm && dist < FOCO) || perguntar) Obd.carroceriaAte = System.currentTimeMillis() + 60_000L
            // Pedido do usuário (16/12/2026): acorda o PPA ON UMA vez, um pouco antes (a 250 m, vindo de longe e andando),
            // para ele estar pronto quando a pergunta vier. Nada de acordar em outras horas.
            if (arm && dist < FOCO && kmh >= 3 && acordouChegada.add(nome) && Portoes.precisaAcordar())
                Portoes.acordar(c, "chegando perto de $nome (${dist.toInt()} m)")
            if (perguntar) {
                // Normalmente já acordou a 250 m; só acorda de novo se faz mais de 3 min.
                if (Portoes.precisaAcordar()) Portoes.acordar(c, "perguntando do portão de $nome")
                Diario.anotar("portão pelo GPS: perto de $nome (${dist.toInt()} m, ${kmh.toInt()} km/h), perguntando")
                Assistente.perguntarPortao(c, nome)
                return
            }
        }
    }
}
