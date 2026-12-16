package com.centrals10.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.HandlerThread
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Registro do sistema do rádio (logcat) no diário do Drive (v1.13). SÓ LEITURA.
 *
 * Precisa da permissão READ_LOGS, que só se dá uma vez pelo ADB:
 *   adb shell pm grant com.centrals10.app android.permission.READ_LOGS
 * Sem ela, nada muda. Com ela, a cada 1 min lê só o que veio depois da última leitura (logcat -d -T)
 * e guarda em "logsis-envio.txt"; o DiarioNuvem manda junto com o diário e apaga o que foi mandado.
 *
 * Na 1ª vez que a permissão aparece: [BRUTO_MIN] min do registro INTEIRO (para descobrir os nomes do Bluetooth
 * do fabricante). Depois, só as linhas que batem com [FILTRO]. O PC pode pedir mais bruto: /logsis?bruto=MIN.
 * Também anota se o rádio tem root (só olha se o arquivo "su" existe; NUNCA executa).
 */
object LogSistema {
    private const val INTERVALO = 60_000L
    private const val BRUTO_MIN = 10
    private const val MAX = 400_000L
    private const val MAX_LINHAS_BRUTO = 1500
    private const val MAX_LINHAS_FILTRO = 400

    /** Tela de fábrica / quem abre o quê / pedido de Início padrão / Bluetooth e PAN. */
    val FILTRO = Regex(
        "START u0|Displayed |am_focused_stack|am_resume_activity|am_create_activity|am_proc_died|am_kill|am_crash|" +
            "ResolverActivity|ChooserActivity|com\\.dofun\\.variety|" +
            "Bluetooth|bluetooth|bt_|bta_|btm_|btif|smp|SMP|[Bb]ond|[Pp]airing|[Ll]ink ?[Kk]ey|\\bPAN\\b|[Pp]an[A-Z_ ]|bnep|BNEP|Toparea|GENKO|hcn"
    )

    /** Ruído que bate no filtro e não ajuda (1.14: medido 16/12, ~60% das linhas filtradas). */
    val RUIDO = Regex(" (BroadcastQueue|Telecom|PhoneStatusBarPolicy|ContextImpl|NearbyDiscovery|BluetoothPhonePolicy)\\s*: ")

    private var app: Context? = null
    private var pendente: File? = null
    private val linhaH by lazy { HandlerThread("logsis").apply { start() } }
    private val h by lazy { Handler(linhaH.looper) }
    private val fmtT = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)
    private val fmtHora = SimpleDateFormat("dd/MM HH:mm:ss", Locale.US)

    @Volatile var ultimaLeitura = 0L; private set
    @Volatile var ultimoErro: String? = null; private set
    @Volatile private var avisouPermissao: Boolean? = null

    fun iniciar(c: Context) {
        if (app != null) return
        app = c.applicationContext
        pendente = File(c.filesDir, "logsis-envio.txt")
        h.postDelayed({ Diario.anotar("root: " + root()) }, 5_000L)
        h.postDelayed(ciclo, 15_000L)
    }

    fun temPermissao(c: Context) =
        c.checkSelfPermission(Manifest.permission.READ_LOGS) == PackageManager.PERMISSION_GRANTED

    /** Só procura o arquivo "su" (não executa: em alguns rádios abre janela ou trava). */
    fun root(): String {
        val lugares = mutableListOf("/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su", "/system/sbin/su", "/vendor/bin/su")
        System.getenv("PATH")?.split(':')?.forEach { if (it.isNotBlank()) lugares += "$it/su" }
        val achou = lugares.distinct().filter { try { File(it).exists() } catch (_: Exception) { false } }
        return if (achou.isEmpty()) "sem su (procurado em ${lugares.distinct().size} lugares)" else "su encontrado em ${achou.joinToString()}"
    }

    private val ciclo = object : Runnable {
        override fun run() {
            try { ler() } catch (e: Exception) { ultimoErro = "${e.javaClass.simpleName}: ${e.message}" }
            h.postDelayed(this, INTERVALO)
        }
    }

    private fun sp(c: Context) = c.getSharedPreferences("logsis", Context.MODE_PRIVATE)

    /** Pedido do PC: registro inteiro por [min] minutos a partir de agora. */
    fun pedirBruto(min: Int) {
        val c = app ?: return
        sp(c).edit().putLong("bruto_ate", System.currentTimeMillis() + min.coerceIn(1, 30) * 60_000L).apply()
        Diario.anotar("registro do sistema: inteiro por $min min (pedido do PC)")
        h.post { try { ler() } catch (_: Exception) {} }
    }

    private fun ler() {
        val c = app ?: return
        val ok = temPermissao(c)
        if (avisouPermissao != ok) {
            avisouPermissao = ok
            if (ok) Diario.anotar("registro do sistema: permissão OK (lendo o logcat)")
        }
        if (!ok) return
        val p = sp(c)
        val agora = System.currentTimeMillis()
        if (!p.getBoolean("amostra_feita", false)) {
            p.edit().putBoolean("amostra_feita", true).putLong("bruto_ate", agora + BRUTO_MIN * 60_000L).apply()
            Diario.anotar("registro do sistema: 1ª vez, registro inteiro por $BRUTO_MIN min (desligue e ligue a chave nesse tempo)")
        }
        val bruto = agora < p.getLong("bruto_ate", 0L)
        val desde = p.getLong("ultimo_ms", 0L).takeIf { it > agora - 3_600_000L && it <= agora } ?: (agora - 5 * 60_000L)
        val ultimaLinha = p.getString("ultima_linha", null)

        val proc = ProcessBuilder("logcat", "-d", "-v", "threadtime", "-b", "main,system,events", "-T", fmtT.format(Date(desde)))
            .redirectErrorStream(true).start()
        val linhas = proc.inputStream.bufferedReader().use { it.readLines() }
        proc.waitFor()

        // Pula até depois da última linha já lida (o -T repete as linhas do mesmo milissegundo).
        val ini = ultimaLinha?.let { u -> linhas.lastIndexOf(u).takeIf { it >= 0 }?.plus(1) } ?: 0
        val novas = linhas.subList(ini, linhas.size).filter { it.isNotBlank() && !it.startsWith("-----") }
        ultimaLeitura = agora; ultimoErro = null
        if (novas.isEmpty()) return

        val limite = if (bruto) MAX_LINHAS_BRUTO else MAX_LINHAS_FILTRO
        val escolhidas = (if (bruto) novas else novas.filter { FILTRO.containsMatchIn(it) && !RUIDO.containsMatchIn(it) })
        val cortadas = escolhidas.size - limite
        val texto = buildString {
            append("## ${fmtHora.format(Date(agora))} ${if (bruto) "INTEIRO" else "filtrado"} ${escolhidas.size}/${novas.size} linhas")
            if (cortadas > 0) append(" (cortei as $cortadas mais velhas)")
            append('\n')
            escolhidas.takeLast(limite).forEach { append(it).append('\n') }
        }
        guardar(texto)
        // Próxima leitura começa no horário da última linha lida.
        val ult = novas.last()
        val ms = horaDaLinha(ult, agora) ?: agora
        p.edit().putLong("ultimo_ms", ms).putString("ultima_linha", ult).apply()
    }

    /** "12-15 09:14:22.123 ..." -> ms (ano atual; se ficar no futuro, ano anterior). */
    fun horaDaLinha(l: String, agora: Long): Long? = try {
        val ano = SimpleDateFormat("yyyy", Locale.US).format(Date(agora))
        val d = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).parse("$ano-${l.substring(0, 18)}")!!.time
        if (d > agora + 86_400_000L) d - 365L * 86_400_000L else d
    } catch (_: Exception) { null }

    private fun guardar(t: String) {
        val f = pendente ?: return
        synchronized(this) {
            try {
                f.appendText(t)
                if (f.length() > MAX) f.writeText(f.readText().takeLast((MAX * 3 / 4).toInt()))
            } catch (_: Exception) {}
        }
    }

    /** Para o DiarioNuvem: pedaço a mandar. */
    fun pedaco(max: Int): String = synchronized(this) {
        val f = pendente ?: return ""
        if (!f.isFile) "" else Envio.pedaco(f.readText(), max)
    }

    /** Depois de mandado: tira só o pedaço que foi. */
    fun mandado(parte: String) = synchronized(this) {
        val f = pendente ?: return
        try {
            val atual = if (f.isFile) f.readText() else ""
            f.writeText(Envio.semOMandado(atual, parte))
        } catch (_: Exception) {}
    }

    fun texto(c: Context): String = buildString {
        append("permissão READ_LOGS: ${if (temPermissao(c)) "SIM" else "não (adb shell pm grant com.centrals10.app android.permission.READ_LOGS)"}\n")
        append("root: ${root()}\n")
        val p = sp(c)
        val ate = p.getLong("bruto_ate", 0L)
        append("modo: ${if (System.currentTimeMillis() < ate) "INTEIRO até ${fmtHora.format(Date(ate))}" else "filtrado"}\n")
        append("última leitura: ${if (ultimaLeitura == 0L) "-" else fmtHora.format(Date(ultimaLeitura))}\n")
        append("último erro: ${ultimoErro ?: "-"}\n")
        append("pendente: ${pendente?.takeIf { it.isFile }?.length() ?: 0} bytes\n")
    }
}
