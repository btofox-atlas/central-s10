package com.centrals10.app

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Atualização pela internet: olha a última versão publicada no GitHub (Releases),
 * baixa o APK e pede ao Android para instalar. No Android 10 aparece só um "Instalar" para tocar.
 */
object Atualizador {
    private const val TAG = "CentralS10"

    data class Versao(val codigo: Int, val nome: String, val urlApk: String, val notas: String)

    val configurado get() = BuildConfig.REPO_GITHUB.contains("/")

    /**
     * Devolve a versão nova, se houver. Faz acesso à internet: não chamar na tela principal.
     * Canal estável: só a "latest" do GitHub. Canal de teste: também as pré-versões (a maior de todas).
     */
    fun verificar(c: Context? = null): Versao? {
        if (!configurado) return null
        val teste = c != null && Prefs.canalTeste(c)
        val url = "https://api.github.com/repos/${BuildConfig.REPO_GITHUB}/releases" + if (teste) "?per_page=15" else "/latest"
        val con = URL(url).openConnection() as HttpURLConnection
        con.connectTimeout = 8000; con.readTimeout = 8000
        con.setRequestProperty("Accept", "application/vnd.github+json")
        con.setRequestProperty("User-Agent", "CentralS10")
        try {
            // 403 = limite da API do GitHub (60 por hora por endereço de internet, somado entre rádio, celular e TR4).
            if (con.responseCode != 200) return verificarPelaPagina(teste)
            val texto = con.inputStream.bufferedReader().readText()
            val lista = if (teste) org.json.JSONArray(texto).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
                        else listOf(JSONObject(texto))
            // A etiqueta da versão é "v<número>", ex.: v7
            var melhor: Versao? = null
            for (j in lista) {
                if (j.optBoolean("draft")) continue
                val codigo = j.optString("tag_name").trimStart('v', 'V').toIntOrNull() ?: continue
                if (codigo <= BuildConfig.VERSION_CODE || codigo <= (melhor?.codigo ?: 0)) continue
                val arquivos = j.optJSONArray("assets") ?: continue
                for (i in 0 until arquivos.length()) {
                    val a = arquivos.getJSONObject(i)
                    if (a.optString("name").endsWith(".apk")) {
                        melhor = Versao(codigo, j.optString("name", "v$codigo"), a.getString("browser_download_url"), j.optString("body", ""))
                        break
                    }
                }
            }
            return melhor
        } finally { con.disconnect() }
    }

    /**
     * Reserva sem a API (não tem o limite de 60/hora): canal de teste lê o feed releases.atom (todas, com pré-versões);
     * estável segue o redirecionamento de releases/latest. O .apk sempre se chama central-s10.apk.
     */
    private fun verificarPelaPagina(teste: Boolean): Versao? {
        val base = "https://github.com/${BuildConfig.REPO_GITHUB}"
        fun abrir(u: String) = (URL(u).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000; readTimeout = 8000; setRequestProperty("User-Agent", "CentralS10")
        }
        val codigo: Int
        var nome = ""
        if (teste) {
            val con = abrir("$base/releases.atom")
            val texto = try { if (con.responseCode != 200) return null; con.inputStream.bufferedReader().readText() } finally { con.disconnect() }
            val achados = Regex("""tag/v(\d+)[\s\S]*?<title>([^<]*)</title>""").findAll(texto)
                .map { (it.groupValues[1].toIntOrNull() ?: 0) to it.groupValues[2] }.toList()
            val m = achados.maxByOrNull { it.first } ?: return null
            codigo = m.first; nome = m.second
        } else {
            val con = abrir("$base/releases/latest").apply { instanceFollowRedirects = false }
            val loc = try { con.responseCode; con.getHeaderField("Location") ?: return null } finally { con.disconnect() }
            codigo = Regex("""tag/v(\d+)""").find(loc)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        }
        if (codigo <= BuildConfig.VERSION_CODE) return null
        return Versao(codigo, nome.ifBlank { "v$codigo" }, "$base/releases/download/v$codigo/central-s10.apk", "")
    }

    /** Pode instalar atualizações? (permissão "instalar apps desconhecidos" para este app) */
    fun podeInstalar(c: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || c.packageManager.canRequestPackageInstalls()

    fun telaPermissao(c: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + c.packageName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Um download por vez: a busca automática, o botão dos Ajustes e o "Instalar agora" da pílula
     *  baixavam juntos para o mesmo arquivo e o Android recebia um APK misturado (INSTALL_PARSE_FAILED, 14/12). */
    private val baixando = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Baixa e instala. Faz acesso à internet: não chamar na tela principal. */
    fun baixarEInstalar(c: Context, v: Versao) {
        if (!baixando.compareAndSet(false, true)) {
            Diario.anotar("atualização: já está baixando, pedido ignorado")
            throw IllegalStateException("A atualização já está sendo baixada, aguarde")
        }
        try {
            val apk = File(c.cacheDir, "atualizacao.apk")
            val parcial = File(c.cacheDir, "atualizacao.apk.parcial")
            // 16/12/2026: com o Wi-Fi do rádio quase parado o download ficou preso por minutos (chegava um pouco de cada vez,
            // então o tempo de leitura nunca estourava) e prendia o botão. Agora: no máximo 2 min por tentativa, 2 tentativas.
            var tentativa = 1
            while (true) {
                try { baixar(v.urlApk, parcial); break } catch (e: Exception) {
                    Diario.anotar("atualização: tentativa $tentativa falhou ($e) · ${InternetBt.sinalWifi(c)}")
                    if (tentativa >= 2) throw e
                    tentativa++
                    Thread.sleep(10_000L)
                }
            }
            apk.delete()
            if (!parcial.renameTo(apk)) throw java.io.IOException("não consegui preparar o arquivo da atualização")
            Diario.anotar("atualização: baixada ${v.nome} (${apk.length()} bytes), instalando")
            instalar(c, apk)
        } catch (e: Exception) {
            Diario.anotar("atualização: falhou ao baixar ${v.nome} ($e)")
            throw e
        } finally {
            baixando.set(false)
        }
    }

    private const val LIMITE_DOWNLOAD_MS = 120_000L

    private fun baixar(url: String, parcial: File) {
        val inicio = System.currentTimeMillis()
        val con = URL(url).openConnection() as HttpURLConnection
        // Vigia: passou do limite, corta a conexão (a leitura parada recebe erro na hora).
        val estourou = java.util.concurrent.atomic.AtomicBoolean(false)
        val vigia = Thread { try { Thread.sleep(LIMITE_DOWNLOAD_MS); estourou.set(true); con.disconnect() } catch (_: InterruptedException) {} }
        vigia.isDaemon = true; vigia.start()
        try {
            con.connectTimeout = 15000; con.readTimeout = 30000
            con.setRequestProperty("User-Agent", "CentralS10")
            if (con.responseCode != 200) throw java.io.IOException("download: HTTP ${con.responseCode}")
            val esperado = con.contentLengthLong
            try {
                con.inputStream.use { ent -> parcial.outputStream().use { ent.copyTo(it) } }
            } catch (e: Exception) {
                if (estourou.get()) throw java.io.IOException("download passou de ${LIMITE_DOWNLOAD_MS / 1000} s (${parcial.length()} de $esperado bytes)")
                throw e
            }
            // Só instala se chegou inteiro (a internet do Starlink/Bluetooth cai no meio).
            if (esperado > 0 && parcial.length() != esperado)
                throw java.io.IOException("download incompleto: ${parcial.length()} de $esperado bytes")
            Diario.anotar("atualização: download em ${(System.currentTimeMillis() - inicio) / 1000} s")
        } finally { vigia.interrupt(); con.disconnect() }
    }

    const val PKG_ASSISTENTE = "com.centrals10.assistente"

    fun assistenteInstalado(c: Context) = versaoAssistente(c) > 0
    /** Versão do Assistente S10 instalada (0 = não instalado). */
    @Suppress("DEPRECATION")
    fun versaoAssistente(c: Context): Int = try { c.packageManager.getPackageInfo(PKG_ASSISTENTE, 0).versionCode } catch (_: Exception) { 0 }
    fun assistenteDesatualizado(c: Context) = versaoAssistente(c) in 1 until BuildConfig.ASSISTENTE_VERSAO

    /** Instala o app "Assistente S10" que vem dentro da Central (assets), sem internet. */
    fun instalarAssistente(c: Context) = Thread {
        try {
            val apk = File(c.cacheDir, "assistente-s10.apk")
            c.assets.open("assistente-s10.apk").use { ent -> apk.outputStream().use { ent.copyTo(it) } }
            Diario.anotar("instalando o Assistente S10 (${apk.length()} bytes)")
            instalar(c, apk)
        } catch (e: Exception) { Diario.anotar("assistente: falha ao instalar ($e)") }
    }.start()

    /** Ajustes de fábrica do rádio (DoFun), onde se escolhe a "Aplicação Navi". */
    fun abrirAjustesRadio(c: Context) {
        val i = c.packageManager.getLaunchIntentForPackage("com.dofun.carsetting")
        if (i != null) c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        else android.widget.Toast.makeText(c, "Ajustes do rádio não encontrados", android.widget.Toast.LENGTH_LONG).show()
    }

    private fun instalar(c: Context, apk: File) {
        val pi = c.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        if (Build.VERSION.SDK_INT >= 31) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            s.openWrite(apk.name, 0, apk.length()).use { saida ->
                apk.inputStream().use { it.copyTo(saida) }
                s.fsync(saida)
            }
            var flags = PendingIntent.FLAG_UPDATE_CURRENT
            if (Build.VERSION.SDK_INT >= 31) flags = flags or PendingIntent.FLAG_MUTABLE
            val pend = PendingIntent.getBroadcast(c, id, Intent(c, InstalarReceiver::class.java), flags)
            s.commit(pend.intentSender)
        }
    }

    /** Usado pelo rádio a cada 6 h e pelo celular depois de enviar um destino. */
    fun verificarEmSegundoPlano(c: Context, instalarSozinho: Boolean = true) {
        Thread {
            try {
                val v = verificar(c) ?: return@Thread
                Log.i(TAG, "versão nova: ${v.codigo}")
                if (instalarSozinho && podeInstalar(c)) baixarEInstalar(c, v) else avisar(c, v)
            } catch (e: Exception) {
                Log.w(TAG, "atualização: $e")
            }
        }.start()
    }

    private fun avisar(c: Context, v: Versao) {
        RadioService.criarCanal(c)
        val toque = PendingIntent.getActivity(
            c, 4, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = RadioService.construtor(c)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Central ${Prefs.nomeCarro(c)}: atualização disponível")
            .setContentText("Toque para atualizar para ${v.nome}")
            .setContentIntent(toque)
            .setAutoCancel(true)
            .build()
        try { (c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(5, n) } catch (_: Exception) {}
        if (Prefs.modo(c) == Prefs.MODO_RADIO) Pilulas.mostrar(c, Pilulas.Aviso("Atualização disponível", "Central ${Prefs.nomeCarro(c)} versão ${v.nome}",
            Pilulas.Nivel.OK, "baixar", fixo = true, grupo = "atualizacao",
            acoes = listOf(Pilulas.Acao("Instalar agora", true) { Thread { try { baixarEInstalar(c, v) } catch (_: Exception) {} }.start() }, Pilulas.Acao("Depois") {})))
    }
}

/** Recebe o resultado da instalação. Quando o Android pede confirmação, abre a tela de "Instalar". */
class InstalarReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -999)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirmar = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                confirmar.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try { c.startActivity(confirmar) } catch (e: Exception) { Log.w("CentralS10", "confirmação: $e") }
            }
            PackageInstaller.STATUS_SUCCESS -> Log.i("CentralS10", "atualizado")
            else -> { val m = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                Log.w("CentralS10", "falha ao instalar: $m"); Diario.anotar("instalação falhou: $m") }
        }
    }
}
