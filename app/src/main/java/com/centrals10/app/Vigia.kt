package com.centrals10.app

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Vigia: observa o OBD enquanto o carro anda e registra (e avisa na tela) quando algo foge do normal:
 * central do motor parando de responder, adaptador perdendo energia, tensão estranha, código novo.
 * Também guarda a tensão em repouso e o mínimo na partida (saúde da bateria).
 * Só observa: não mexe em nada no carro.
 */
object Vigia {
    data class Evento(val hora: Long, val tipo: String, val texto: String, val alerta: Boolean)

    private val eventos = ArrayList<Evento>()
    private var carregado = false
    private val principal = Handler(Looper.getMainLooper())
    private val ultimoAviso = HashMap<String, Long>()
    @Volatile var desde = 0L; private set
    private var ligadoDesde = 0L

    // Bateria
    @Volatile var repouso: Double? = null; private set
    @Volatile var repousoHora = 0L; private set
    @Volatile var partidaMin: Double? = null; private set
    @Volatile var partidaHora = 0L; private set

    // Códigos já conhecidos (para avisar só dos novos)
    private var codigosConhecidos: Set<String>? = null

    fun lista(c: Context): List<Evento> { carregar(c); return synchronized(eventos) { eventos.reversed() } }

    fun avisosRecentes(c: Context, horas: Int = 24): Int {
        carregar(c)
        val limite = System.currentTimeMillis() - horas * 3600_000L
        return synchronized(eventos) { eventos.count { it.alerta && it.hora > limite } }
    }

    fun limpar(c: Context) { synchronized(eventos) { eventos.clear() }; salvar(c) }

    fun iniciou() { if (desde == 0L) desde = System.currentTimeMillis() }

    // ---------- Chamados pelo Obd ----------

    /** Uma leitura nova. rpm == null quando o carro não respondeu. */
    fun amostra(c: Context, v: Double?, vAnterior: Double?, rpm: Double?) {
        if (v == null) return
        val ligado = (rpm ?: 0.0) > 500
        val agora = System.currentTimeMillis()
        if (!ligado) ligadoDesde = 0L else if (ligadoDesde == 0L) ligadoDesde = agora
        val firme = ligado && agora - ligadoDesde > 20_000    // 20 s depois da partida, o alternador já carrega
        if (firme && v < 12.4)
            anotar(c, "tensao_baixa", Estilo.f("Tensão baixa com o motor ligado: %.1f V (alternador não está carregando?)", v), true)
        if (v > 15.3)
            anotar(c, "tensao_alta", Estilo.f("Tensão alta: %.1f V (regulador do alternador?)", v), true)
        // Queda brusca: só avisa se a leitura seguinte mostrar o motor ainda ligado
        // (desligar o motor derruba a tensão de ~14,4 para ~12,6 V: isso é normal).
        quedaPendente?.let { q -> if (ligado) anotar(c, "tensao_queda", q, true) }
        quedaPendente = null
        if (firme && vAnterior != null && vAnterior - v > 1.2)
            quedaPendente = Estilo.f("Queda brusca de tensão: %.1f V → %.1f V", vAnterior, v)
    }
    @Volatile private var quedaPendente: String? = null

    fun perdeuCarro(c: Context, rpmAntes: Double?) {
        if ((rpmAntes ?: 0.0) > 300)
            anotar(c, "sem_central", "A central do motor parou de responder com o motor ligado", true)
    }

    fun adaptadorCaiu(c: Context, rpmAntes: Double?) {
        if ((rpmAntes ?: 0.0) > 300)
            anotar(c, "sem_adaptador", "O adaptador OBD desligou com o motor ligado (queda de energia na tomada OBD?)", true)
    }

    /** Códigos lidos agora (gravados + pendentes). Avisa só dos que não existiam. */
    fun codigos(c: Context, atuais: List<Obd.Codigo>) {
        val nomes = atuais.map { it.codigo }.toSet()
        val antes = codigosConhecidos
        codigosConhecidos = nomes
        if (antes == null && nomes.isEmpty()) return
        for (cod in atuais) {
            if (antes != null && cod.codigo in antes) continue
            anotar(c, "codigo_${cod.codigo}",
                "Código ${cod.tipo}: ${cod.codigo} – ${ObdDescricao.descricao(cod.codigo)}", true, intervaloMin = 600)
        }
    }

    fun tensaoRepouso(v: Double) { repouso = v; repousoHora = System.currentTimeMillis() }

    fun partida(c: Context, minimo: Double) {
        partidaMin = minimo; partidaHora = System.currentTimeMillis()
        Prefs.setPartida(c, minimo.toFloat(), partidaHora)
        val (nota, alerta) = avaliarPartida(minimo)
        anotar(c, "partida", Estilo.f("Partida: a tensão caiu até %.1f V (%s)", minimo, nota), alerta, intervaloMin = 0)
    }

    fun avaliarPartida(v: Double): Pair<String, Boolean> = when {
        v >= 10.0 -> "bateria boa" to false
        v >= 9.6 -> "bateria no limite" to false
        else -> "bateria fraca" to true
    }

    fun avaliarRepouso(v: Double): String = when {
        v >= 12.5 -> "boa"
        v >= 12.2 -> "meio descarregada"
        else -> "baixa"
    }

    // ---------- Avisos do carro (rede da carroceria) ----------
    @Volatile private var setaDesde = 0L
    @Volatile private var paradoHora = 0L   // última espiada com o carro parado

    /** Chamado depois de cada espiada na carroceria. */
    fun carroceria(c: Context, e: Carroceria.Estado, vel: Double?) {
        val agora = System.currentTimeMillis()
        val v = vel ?: 0.0
        if (v < 3) paradoHora = agora
        // A porta só manda mensagem quando MUDA. Se o "fechou" chegou enquanto o app lia o motor, ele se perde
        // e a porta fica "aberta" para sempre. Por isso:
        //  - porta que ABRIU com o carro já andando (mensagem depois da última vez parado) = alarme de verdade;
        //  - porta que ficou "aberta" desde quando estava parado e o carro saiu andando = o "fechou" se perdeu:
        //    volta para "não sei" (o painel do carro avisa se ela estiver aberta mesmo).
        if (v > 8) for (p in e.portas.indices) {
            if (e.portas[p] != true) continue
            if (e.portaHora > paradoHora)
                anotar(c, "porta_andando", "Porta ${Carroceria.NOMES_PORTAS[p]} aberta com o carro andando!", true, 1, falar = true)
            else {
                e.portas[p] = null
                anotar(c, "porta_duvida", "Porta ${Carroceria.NOMES_PORTAS[p]} ficou como aberta, mas o carro saiu andando: o aviso de fechada se perdeu", false, 0)
            }
        }
        // Seta piscando sem parar, com o carro andando rápido (o pisca-alerta não conta).
        val piscando = agora - e.piscaHora < 2500 && !e.alerta
        if (!piscando) setaDesde = 0L
        else if (v > 30 && setaDesde == 0L) setaDesde = agora
        if (setaDesde != 0L && agora - setaDesde > 40_000)
            anotar(c, "seta_esquecida", "A seta está ligada há um tempo. Esqueceu ligada?", true, 3, falar = true)
    }

    /** O motor parou (chave ainda ligada). */
    fun motorDesligou(c: Context) {
        val e = Carroceria.estado
        if (e.conhecido(System.currentTimeMillis()) && e.luzes == true)
            anotar(c, "luzes_acesas", "Motor desligado com as luzes acesas. Lembre de apagar.", true, 5, falar = true)
    }

    // ---------- Registro ----------

    private fun anotar(c: Context, tipo: String, texto: String, alerta: Boolean, intervaloMin: Int = 5, falar: Boolean = false) {
        val agora = System.currentTimeMillis()
        if (intervaloMin > 0) {
            val ult = ultimoAviso[tipo] ?: 0L
            if (agora - ult < intervaloMin * 60_000L) return
        }
        ultimoAviso[tipo] = agora
        carregar(c)
        synchronized(eventos) {
            eventos += Evento(agora, tipo, texto, alerta)
            while (eventos.size > 300) eventos.removeAt(0)
        }
        salvar(c)
        if (alerta) principal.post {
            if (falar) Voz.falar(c, texto)
            Pilulas.mostrar(c, pilula(c, tipo, texto))
        }
    }

    /** Alerta do Vigia em pílula: título curto, ícone das luzinhas, cor pela gravidade e o botão que leva à correção. */
    private fun pilula(c: Context, tipo: String, texto: String): Pilulas.Aviso {
        fun abrir(cls: Class<*>, aba: String? = null) = Pilulas.Acao(when (aba) { "vigia" -> "Ver a bateria"; "codigos" -> "Ver o código"; null -> "Ver no painel"; else -> "Abrir" }, true) {
            try { c.startActivity(Intent(c, cls).putExtra("aba", aba).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
        }
        val P = Pilulas.Nivel.PERIGO; val A = Pilulas.Nivel.ATENCAO
        return when {
            tipo == "porta_andando" -> Pilulas.Aviso("Porta aberta andando", texto, P, "porta", acoes = listOf(abrir(InicioActivity::class.java)))
            tipo == "seta_esquecida" -> Pilulas.Aviso("Seta ligada", texto, A, "seta", acoes = listOf(Pilulas.Acao("OK", true) {}))
            tipo == "luzes_acesas" -> Pilulas.Aviso("Luzes acesas", texto, A, "farol", acoes = listOf(Pilulas.Acao("OK", true) {}))
            tipo == "tensao_queda" -> Pilulas.Aviso("Queda de tensão", texto, A, "bateria", acoes = listOf(abrir(PainelObdActivity::class.java, "vigia")))
            tipo == "partida" -> Pilulas.Aviso("Bateria fraca na partida", texto, P, "bateria", acoes = listOf(abrir(PainelObdActivity::class.java, "vigia")))
            tipo.startsWith("tensao") -> Pilulas.Aviso(if (tipo == "tensao_alta") "Tensão alta" else "Tensão baixa", texto, P, "bateria", acoes = listOf(abrir(PainelObdActivity::class.java, "vigia")))
            tipo.startsWith("codigo") -> Pilulas.Aviso("Código de defeito novo", texto, P, "motor", acoes = listOf(abrir(PainelObdActivity::class.java, "codigos")))
            tipo == "sem_central" -> Pilulas.Aviso("Central do motor sem resposta", texto, P, "motor", acoes = listOf(abrir(PainelObdActivity::class.java, "vigia")))
            tipo == "sem_adaptador" -> Pilulas.Aviso("Adaptador OBD desligou", texto, P, "bluetooth", acoes = listOf(abrir(PainelObdActivity::class.java, "vigia")))
            else -> Pilulas.Aviso("Atenção", texto, A, "info")
        }
    }

    private fun arquivo(c: Context) = File(File(c.getExternalFilesDir(null), "obd").apply { mkdirs() }, "eventos.json")

    private fun carregar(c: Context) {
        if (carregado) return
        carregado = true
        try {
            val f = arquivo(c)
            if (!f.exists()) return
            val a = JSONArray(f.readText())
            synchronized(eventos) {
                for (i in 0 until a.length()) {
                    val o = a.getJSONObject(i)
                    eventos += Evento(o.getLong("hora"), o.getString("tipo"), o.getString("texto"), o.optBoolean("alerta"))
                }
            }
        } catch (_: Exception) {}
        Prefs.partida(c)?.let { (v, h) -> partidaMin = v.toDouble(); partidaHora = h }
    }

    private fun salvar(c: Context) {
        try {
            val a = JSONArray()
            synchronized(eventos) {
                eventos.forEach { a.put(JSONObject().put("hora", it.hora).put("tipo", it.tipo).put("texto", it.texto).put("alerta", it.alerta)) }
            }
            arquivo(c).writeText(a.toString())
        } catch (_: Exception) {}
    }
}
