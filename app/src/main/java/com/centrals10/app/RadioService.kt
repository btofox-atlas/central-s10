package com.centrals10.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import org.json.JSONObject
import java.net.ServerSocket
import java.net.Socket

/**
 * Roda no rádio o tempo todo: recebe destinos do celular e abre o Waze/Maps,
 * e de tempos em tempos procura atualização do app no GitHub.
 */
class RadioService : Service() {
    private var servidor: ServerSocket? = null
    private var nsdRegistro: NsdManager.RegistrationListener? = null
    private val principal = Handler(Looper.getMainLooper())

    private val verificarAtualizacao = object : Runnable {
        override fun run() {
            Atualizador.verificarEmSegundoPlano(this@RadioService)
            principal.postDelayed(this, 6 * 60 * 60 * 1000L)   // a cada 6 horas
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Diario.iniciar(this)
        Diario.anotar("serviço criado (versão ${BuildConfig.VERSION_NAME}, ligado há ${android.os.SystemClock.elapsedRealtime() / 1000} s)")
        criarCanal(this)
        comecarPrimeiroPlano()
        iniciarServidor()
        GpsRadio.iniciar(this)
        Midia.iniciar(this)
        Midia.voltarParaCentral = { voltarParaCentral(forcar = true) }
        Midia.retomar(this)
        // 22/12/2026: a voz fica pronta já ao abrir (sem tela: não cobre o PPA ON). Desligando a chave não liga.
        if (!AcordarReceiver.desligando(this)) { Voz.aquecer(this); Midia.volumeAoLigar(this) }
        // O rádio "dorme" quando desliga a chave: ao acordar, a tela liga de novo.
        try { registerReceiver(acordou, android.content.IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SHUTDOWN)
            AcordarReceiver.ACOES.forEach { addAction(it) } }) } catch (_: Exception) {}
        application.registerActivityLifecycleCallbacks(contarTelas)
        principal.postDelayed({ voltarParaCentral() }, 2_500L)   // rádio acabou de ligar (ou o app reiniciou)
        principal.postDelayed({ voltarParaCentral() }, 6_000L)
        Radares.iniciar(this)
        PortaoGps.iniciar(this)
        Obd.iniciar(this)
        Viagem.iniciar(this)
        EloRadio.iniciar(this) { processar(it) }
        InternetBt.iniciar(this)
        ServidorPc.iniciar(this)
        try { SinaisCentral.iniciar(this) } catch (_: Exception) {}
        principal.postDelayed(verificarAtualizacao, 60_000L)    // 1 min depois de ligar
        Mensagens.aoTerminar = { m, ok, erro ->
            Pilulas.mostrar(this, if (ok) Pilulas.Aviso("Enviado para ${m.titulo}", "“${m.resposta}”", Pilulas.Nivel.OK, "ok", segundos = 5)
                else Pilulas.Aviso("Resposta não foi", "Para ${m.titulo}: $erro", Pilulas.Nivel.ATENCAO, "info",
                    acoes = listOf(Pilulas.Acao("Tentar de novo", true) { m.resposta?.let { Mensagens.responder(m, it) } })))
        }
        principal.postDelayed(avisosDoSistema, 25_000L)
    }

    /** Android 14+: o tipo "localização" só vale com a permissão já dada; senão o Android derruba o app. */
    private fun comecarPrimeiroPlano() {
        if (Build.VERSION.SDK_INT < 34) { startForeground(1, notificacaoFixa()); return }
        val especial = android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        val loc = checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
        try {
            startForeground(1, notificacaoFixa(), if (loc) especial or android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else especial)
        } catch (e: Exception) {
            Log.w(TAG, "primeiro plano com localização falhou: $e")
            startForeground(1, notificacaoFixa(), especial)
        }
    }

    /** Avisos do próprio app em pílula: atualização instalada, permissão faltando, OBD sem conectar. */
    private var obdAvisado = false
    private val avisosDoSistema = object : Runnable {
        override fun run() {
            val c = this@RadioService
            val v = BuildConfig.VERSION_NAME
            if (Prefs.versaoVista(c) != v) {
                if (Prefs.versaoVista(c) != null) Pilulas.mostrar(c, Pilulas.Aviso("Atualização instalada", "Central ${Prefs.nomeCarro(c)} versão $v", Pilulas.Nivel.OK, "baixar", segundos = 10))
                Prefs.setVersaoVista(c, v)
            }
            if (!AvisosService.permitido(c)) Pilulas.mostrar(c, Pilulas.Aviso("Falta uma permissão", "Acesso às notificações (música e mensagens)",
                Pilulas.Nivel.ATENCAO, "cadeado", fixo = true, grupo = "perm_notif",
                acoes = listOf(Pilulas.Acao("Abrir o ajuste", true) { abrirTela(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")) })))
            if (Atualizador.assistenteDesatualizado(c)) Pilulas.mostrar(c, Pilulas.Aviso("Atualizar o Assistente S10",
                "O botão NAVI precisa da versão nova", Pilulas.Nivel.ATENCAO, "mic", grupo = "assistente",
                acoes = listOf(Pilulas.Acao("Atualizar", true) { Atualizador.instalarAssistente(c) })))
            principal.postDelayed(obdSemConectar, 120_000L)
        }
    }
    private val obdSemConectar = object : Runnable {
        override fun run() {
            val c = this@RadioService
            if (Obd.conectado) { obdAvisado = false; principal.postDelayed(this, 60_000L); return }
            if (!obdAvisado) {
                obdAvisado = true
                Pilulas.mostrar(c, Pilulas.Aviso("OBD não conecta", Obd.estado, Pilulas.Nivel.PERIGO, "bluetooth", grupo = "obd",
                    acoes = listOf(Pilulas.Acao("Tentar de novo", true) { Obd.reiniciar(c) },
                        Pilulas.Acao("Ajustes do OBD") { abrirTela(Intent(c, MainActivity::class.java)) })))
            }
            principal.postDelayed(this, 60_000L)
        }
    }
    private fun abrirTela(i: Intent) = try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    private val acordou = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            Diario.anotar("sistema: ${i.action?.substringAfterLast('.')}")
            if (i.action?.endsWith("ACC_OFF") == true || i.action?.endsWith("DO_SHUTDOWN") == true) { DiarioNuvem.enviarJa(); Localizar.aoDesligar() }
            AcordarReceiver.marcar(c, i.action)
            if (i.action != Intent.ACTION_SCREEN_ON && !AcordarReceiver.ehLigar(i.action)) return
            // 22/12/2026: a voz fica pronta também ao acordar (a Central às vezes já estava aberta e não preparava). Sem tela.
            if (i.action == Intent.ACTION_SCREEN_ON && !AcordarReceiver.desligando(c)) { Voz.aquecer(c, renovar = true); Midia.volumeAoLigar(c) }
            Midia.retomar(c)
            // O sistema do rádio abre a tela de fábrica ao acordar (e mostra "defina a inicialização padrão"),
            // mesmo com a Central escolhida como Início. Então a Central volta para a frente sozinha.
            principal.postDelayed({ voltarParaCentral() }, 3_000L)
        }
    }

    private fun voltarParaCentral(forcar: Boolean = false) {
        if (Prefs.modo(this) != Prefs.MODO_RADIO) return
        if (AcordarReceiver.desligando(this)) { Diario.anotar("voltar para a Central: rádio desligando, não abre"); return }
        // Janelinha do PPA ON carregando o portão: não cobre ela (o PPA ON perdia a conexão e o portão não abria).
        // No fim da janelinha o próprio Portoes traz a Central de volta.
        if (Portoes.ocupado()) { Diario.anotar("voltar para a Central: PPA ON carregando, depois"); return }
        Diario.anotar("voltar para a Central: telas na frente=$telasNaFrente início=${InicioActivity.inicioPadrao(this).substringAfterLast('.')}")
        if (telasNaFrente > 0 && !forcar) return  // já tem uma tela da Central na frente
        abrirTela(Intent(this, InicioActivity::class.java))
    }

    @Volatile private var telasNaFrente = 0
    private val contarTelas = object : android.app.Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(a: android.app.Activity) { telasNaFrente++; Diario.anotar("tela: ${a.javaClass.simpleName}") }
        override fun onActivityPaused(a: android.app.Activity) { if (telasNaFrente > 0) telasNaFrente-- }
        override fun onActivityCreated(a: android.app.Activity, b: android.os.Bundle?) {}
        override fun onActivityStarted(a: android.app.Activity) {}
        override fun onActivityStopped(a: android.app.Activity) {}
        override fun onActivitySaveInstanceState(a: android.app.Activity, b: android.os.Bundle) {}
        override fun onActivityDestroyed(a: android.app.Activity) {}
    }

    override fun onDestroy() {
        try { unregisterReceiver(acordou) } catch (_: Exception) {}
        application.unregisterActivityLifecycleCallbacks(contarTelas)
        principal.removeCallbacksAndMessages(null)
        Obd.parar()
        ServidorPc.parar()
        try { servidor?.close() } catch (_: Exception) {}
        nsdRegistro?.let { try { (getSystemService(NSD_SERVICE) as NsdManager).unregisterService(it) } catch (_: Exception) {} }
        super.onDestroy()
    }

    private fun iniciarServidor() {
        Thread {
            try {
                val ss = ServerSocket().apply { reuseAddress = true; bind(java.net.InetSocketAddress(Rede.PORTA)) }
                servidor = ss
                anunciarNaRede()
                while (!ss.isClosed) {
                    val cliente = ss.accept()
                    Thread { atender(cliente) }.start()
                }
            } catch (e: Exception) {
                Log.w(TAG, "servidor parou: $e")
            }
        }.start()
    }

    private fun atender(s: Socket) {
        s.use {
            it.soTimeout = 5000
            val linha = try { it.getInputStream().bufferedReader(Charsets.UTF_8).readLine() } catch (_: Exception) { null } ?: return
            val resposta = try { processar(JSONObject(linha)) }
                catch (e: Exception) { JSONObject().put("ok", false).put("erro", e.toString()) }
            val saida = it.getOutputStream().bufferedWriter(Charsets.UTF_8)
            saida.write(resposta.toString()); saida.write("\n"); saida.flush()
        }
    }

    /** Um pedido do celular (pelo Wi-Fi, porta 47820, ou pelo Bluetooth, EloRadio). */
    @Volatile private var recusaAnotada = 0L

    fun processar(msg: JSONObject): JSONObject {
            // Só atende o celular do próprio carro (17/12/2026: WhatsApp da S10 aparecia na central da TR4).
            Vinculo.recusa(Prefs.carro(this), Vinculo.idRadio(this), msg)?.let { motivo ->
                val agora = System.currentTimeMillis()
                if (agora - recusaAnotada > 60_000L) { recusaAnotada = agora; Diario.anotar("recusado: $motivo (${msg.optString("tipo")})") }
                return Vinculo.respostaRecusa(this)
            }
            val resposta = JSONObject()
            try {
                when (msg.optString("tipo")) {
                    "ping" -> resposta.put("ok", true)
                    // "Onde está a S10?": o endereço secreto do script só vai para o celular marcado deste carro (Vinculo).
                    "nuvem" -> if (msg.optString("deCarro") == Prefs.carro(this) && msg.optString("paraRadio") == Vinculo.idRadio(this))
                        resposta.put("ok", true).put("url", Prefs.diarioUrl(this) ?: "") else resposta.put("ok", false)
                    "gps" -> { GpsRadio.receber(msg); resposta.put("ok", true) }
                    "volumes" -> return Volumes.ler(this).put("versao", BuildConfig.VERSION_NAME).put("carro", Prefs.carro(this)).put("id", Vinculo.idRadio(this))
                    "volumeDef" -> return Volumes.definir(this, msg.optInt("id"), msg.optInt("valor", -1), msg.optInt("passo"))
                        .put("versao", BuildConfig.VERSION_NAME).put("carro", Prefs.carro(this)).put("id", Vinculo.idRadio(this))
                    "btteste" -> { BtTeste.iniciar(this, true, msg.optInt("s", 90)); resposta.put("ok", true) }
                    "btteste-log" -> resposta.put("ok", true).put("log", BtTeste.texto())
                    "destino" -> {
                        val d = Destino.deJson(msg)
                        Prefs.setUltimoDestino(this, d.paraJson().toString())
                        principal.post { abrirDestino(d) }
                        resposta.put("ok", true)
                    }
                    "aviso" -> {
                        principal.post {
                            val m = if (msg.has("app")) Mensagens.adicionar(msg) else null
                            AvisoTela.mostrar(this, msg, m)
                        }
                        resposta.put("ok", true)
                    }
                    "midia" -> {
                        val a = msg.optString("acao")
                        if (a.isNotBlank() && a != "estado") { Midia.acao(a); Thread.sleep(400) }
                        resposta.put("ok", true).put("midia", Midia.estado())
                    }
                    "spotify" -> {
                        // Celular pedindo algo do Spotify: o rádio faz e devolve.
                        try { resposta.put("ok", true).put("r", Spotify.comando(this, msg.getJSONObject("cmd"))) }
                        catch (e: Exception) { resposta.put("ok", false).put("erro", e.message ?: e.toString()) }
                    }
                    "sync" -> {
                        // Diagnóstico do Bluetooth anotado no celular (pareamento com o rádio, motivo...).
                        msg.optJSONArray("notas")?.let { n -> for (k in 0 until n.length()) Diario.anotar("celular: " + n.optString(k)) }
                        resposta.put("ok", true).put("midia", Midia.estado()).put("respostas", Mensagens.sync(msg))
                    }
                    else -> resposta.put("ok", false).put("erro", "tipo desconhecido")
                }
                resposta.put("versao", BuildConfig.VERSION_NAME).put("carro", Prefs.carro(this)).put("id", Vinculo.idRadio(this))
            } catch (e: Exception) {
                // Também com erro diz quem é: sem "carro" o celular achava que era outro rádio.
                resposta.put("ok", false).put("erro", e.toString())
                    .put("versao", BuildConfig.VERSION_NAME).put("carro", Prefs.carro(this)).put("id", Vinculo.idRadio(this))
                Diario.anotar("pedido do celular deu erro (${msg.optString("tipo")}): $e")
            }
            return resposta
    }

    private fun abrirDestino(d: Destino) {
        try {
            Navegar.abrir(this, d)
        } catch (e: Exception) {
            Log.w(TAG, "não abriu direto: $e")
        }
        // Aviso também na barra de notificações, caso o Android não deixe abrir o mapa sozinho.
        val toque = PendingIntent.getActivity(
            this, 2,
            Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_ABRIR_ULTIMO, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = construtor(this)
            .setSmallIcon(android.R.drawable.ic_dialog_map)
            .setContentTitle("Destino recebido")
            .setContentText(d.descricao())
            .setContentIntent(toque)
            .setAutoCancel(true)
            .build()
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(3, n)
    }

    private fun anunciarNaRede() {
        val nsd = getSystemService(NSD_SERVICE) as NsdManager
        val info = NsdServiceInfo().apply {
            serviceName = "Central S10"
            serviceType = Rede.TIPO_NSD
            port = Rede.PORTA
        }
        val reg = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(i: NsdServiceInfo) { Log.i(TAG, "anunciado: ${i.serviceName}") }
            override fun onRegistrationFailed(i: NsdServiceInfo, e: Int) { Log.w(TAG, "anúncio falhou $e") }
            override fun onServiceUnregistered(i: NsdServiceInfo) {}
            override fun onUnregistrationFailed(i: NsdServiceInfo, e: Int) {}
        }
        nsdRegistro = reg
        principal.post { try { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, reg) } catch (e: Exception) { Log.w(TAG, "$e") } }
    }

    private fun notificacaoFixa(): Notification {
        val abrir = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return construtor(this)
            .setSmallIcon(android.R.drawable.ic_dialog_map)
            .setContentTitle("Central ${Prefs.nomeCarro(this)} ligada")
            .setContentText("Esperando destinos do celular")
            .setContentIntent(abrir)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val TAG = "CentralS10"
        const val CANAL = "central"

        fun iniciar(c: Context) {
            val i = Intent(c, RadioService::class.java)
            try { if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i) }
            catch (e: Exception) { Log.w(TAG, "não iniciou o serviço: $e") }
        }

        fun criarCanal(c: Context) {
            if (Build.VERSION.SDK_INT >= 26) {
                val nm = c.getSystemService(NOTIFICATION_SERVICE) as NotificationManager
                nm.createNotificationChannel(NotificationChannel(CANAL, "Central S10", NotificationManager.IMPORTANCE_DEFAULT))
            }
        }

        @Suppress("DEPRECATION")
        fun construtor(c: Context): Notification.Builder =
            if (Build.VERSION.SDK_INT >= 26) Notification.Builder(c, CANAL) else Notification.Builder(c)
    }
}
