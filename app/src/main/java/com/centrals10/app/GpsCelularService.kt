package com.centrals10.app

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.Log
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/**
 * Celular: enquanto está no carro, manda a posição do GPS para o rádio uma vez por segundo.
 * Liga sozinho quando o celular conecta no Bluetooth do carro e desliga quando desconecta.
 */
class GpsCelularService : Service(), LocationListener {
    private var socket: DatagramSocket? = null
    @Volatile private var ipRadio: InetAddress? = null
    private lateinit var fio: HandlerThread
    private lateinit var envio: Handler

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        RadioService.criarCanal(this)
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(10, notificacao(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            else startForeground(10, notificacao())
        } catch (e: Exception) {
            Log.w(TAG, "GPS celular: não pôde ligar ($e)")
            stopSelf(); return
        }
        ativo = true
        instancia = this
        fio = HandlerThread("gps-envio").apply { start() }
        envio = Handler(fio.looper)
        socket = DatagramSocket()
        envio.post(acharRadio)
        envio.postDelayed(sincronizar, 3000)
        try {
            val lm = getSystemService(LOCATION_SERVICE) as LocationManager
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this, mainLooper)
        } catch (e: SecurityException) {
            Log.w(TAG, "GPS celular: sem permissão de localização")
            stopSelf()
        }
    }

    /** Descobre/confirma o IP do rádio; tenta de novo a cada 20 s até achar. */
    private val acharRadio = object : Runnable {
        override fun run() {
            try {
                val r = Rede.enviar(this@GpsCelularService, JSONObject().put("tipo", "ping"))
                if (r.optBoolean("ok")) ipRadio = InetAddress.getByName(Prefs.ipRadio(this@GpsCelularService))
            } catch (_: Exception) { }
            if (ipRadio == null) envio.postDelayed(this, 20_000L)
        }
    }

    // ---------- música e respostas (pergunta ao rádio a cada 2 s) ----------
    private var midiaAntes = ""
    private var falhas = 0
    private var ultimaBusca = 0L

    /**
     * O IP guardado não respondeu: procura o rádio de novo na rede (o IP muda quando o rádio troca de Wi-Fi,
     * ex.: casa x Starlink, ou quando o roteador dá outro endereço). Atualiza também o destino do GPS.
     */
    private fun reacharRadio(msg: JSONObject): JSONObject? {
        val agora = System.currentTimeMillis()
        if (agora - ultimaBusca < 10_000L) return null
        ultimaBusca = agora
        return try {
            Rede.enviar(this, msg).also {
                falhas = 0
                ipRadio = InetAddress.getByName(Prefs.ipRadio(this))
            }
        } catch (_: Exception) { null }
    }
    private var navAntes = ""
    private val resultados = org.json.JSONArray()

    private val sincronizar = object : Runnable {
        override fun run() {
            val ip = Prefs.ipRadio(this@GpsCelularService)
            if (ip != null) try {
                val pedido = JSONObject().put("tipo", "sync")
                synchronized(resultados) {
                    pedido.put("resultados", org.json.JSONArray(resultados.toString()))
                    while (resultados.length() > 0) resultados.remove(0)
                }
                val r = Rede.mandar(ip, pedido)
                falhas = 0
                r.optJSONObject("midia")?.let { mostrarMidia(it, r.optString("nav")) }
                val resp = r.optJSONArray("respostas")
                if (resp != null) for (i in 0 until resp.length()) {
                    val o = resp.getJSONObject(i)
                    val erro = AvisosService.responder(this@GpsCelularService, o.optString("chave"), o.optString("texto"))
                    synchronized(resultados) {
                        resultados.put(JSONObject().put("id", o.optLong("id")).put("ok", erro == null).put("erro", erro ?: ""))
                    }
                }
            } catch (_: Exception) {
                if (++falhas >= 3) reacharRadio(JSONObject().put("tipo", "ping"))
            } else reacharRadio(JSONObject().put("tipo", "ping"))
            envio.postDelayed(this, 2000)
        }
    }

    /** Comando de música vindo dos botões da notificação. */
    fun midia(acao: String) {
        if (!::envio.isInitialized) return
        envio.post {
            val msg = JSONObject().put("tipo", "midia").put("acao", acao)
            val ip = Prefs.ipRadio(this)
            val r = (if (ip != null) try { Rede.mandar(ip, msg) } catch (_: Exception) { null } else null)
                ?: run { ultimaBusca = 0L; reacharRadio(msg) }
            r?.optJSONObject("midia")?.let { mostrarMidia(it, navAntes) }
        }
    }

    private fun mostrarMidia(m: JSONObject, nav: String) {
        val chave = m.toString() + nav
        if (chave == midiaAntes) return
        midiaAntes = chave; navAntes = nav
        val nm = getSystemService(NOTIFICATION_SERVICE) as android.app.NotificationManager
        nm.notify(10, notificacao(m, nav))
    }

    override fun onLocationChanged(l: Location) {
        val ip = ipRadio ?: return
        val j = JSONObject().put("tipo", "gps").put("lat", l.latitude).put("lon", l.longitude)
        if (l.hasAccuracy()) j.put("prec", l.accuracy.toDouble())
        if (l.hasAltitude()) j.put("alt", l.altitude)
        if (l.hasSpeed()) j.put("vel", l.speed.toDouble())
        if (l.hasBearing()) j.put("rumo", l.bearing.toDouble())
        val dados = j.toString().toByteArray(Charsets.UTF_8)
        envio.post {
            try { socket?.send(DatagramPacket(dados, dados.size, ip, GpsRadio.PORTA_GPS)) } catch (_: Exception) { }
        }
    }

    @Deprecated("API antiga") override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
    override fun onProviderEnabled(p: String) {}
    override fun onProviderDisabled(p: String) {}

    override fun onDestroy() {
        ativo = false
        instancia = null
        try { (getSystemService(LOCATION_SERVICE) as LocationManager).removeUpdates(this) } catch (_: Exception) {}
        if (::fio.isInitialized) fio.quitSafely()
        socket?.close()
        super.onDestroy()
    }

    /** Notificação fixa: vira o controle da música do rádio (⏮ ⏯ ⏭) quando o rádio responde. */
    private fun notificacao(m: JSONObject? = null, nav: String = ""): Notification {
        val abrir = PendingIntent.getActivity(this, 11, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val b = RadioService.construtor(this)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentIntent(abrir)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        if (m == null) {
            return b.setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentTitle("Central ${Prefs.nomeCarro(this)} no carro")
                .setContentText("Mandando o GPS para o rádio")
                .build()
        }
        fun botao(icone: Int, rotulo: String, acao: String, cod: Int) = Notification.Action.Builder(
            android.graphics.drawable.Icon.createWithResource(this, icone), rotulo,
            PendingIntent.getBroadcast(this, cod, Intent(this, MidiaReceiver::class.java).setAction(acao),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)).build()
        val tocando = m.optBoolean("tocando")
        val titulo = m.optString("titulo").ifBlank { "Rádio da ${Prefs.nomeCarro(this)}" }
        val sub = listOf(m.optString("artista"), nav).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "Toque ▶ para tocar" }
        return b.setContentTitle(titulo)
            .setContentText(sub)
            .addAction(botao(android.R.drawable.ic_media_previous, "Anterior", "anterior", 21))
            .addAction(botao(if (tocando) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (tocando) "Pausar" else "Tocar", "play", 22))
            .addAction(botao(android.R.drawable.ic_media_next, "Próxima", "proxima", 23))
            .setStyle(Notification.MediaStyle().setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    companion object {
        private const val TAG = "CentralS10"
        @Volatile var ativo = false; private set
        @Volatile var instancia: GpsCelularService? = null; private set

        fun ligar(c: Context) {
            val i = Intent(c, GpsCelularService::class.java)
            try { if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i) }
            catch (e: Exception) { Log.w(TAG, "GPS celular: $e") }
        }

        fun desligar(c: Context) { c.stopService(Intent(c, GpsCelularService::class.java)) }
    }
}

/** Botões de música da notificação do celular. */
class MidiaReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        val a = intent.action ?: return
        val s = GpsCelularService.instancia
        if (s != null) s.midia(a)
        else Thread { try { Rede.enviar(c, JSONObject().put("tipo", "midia").put("acao", a)) } catch (_: Exception) {} }.start()
    }
}

/** Liga/desliga o envio do GPS quando o celular conecta/desconecta do Bluetooth do carro escolhido. */
class CarroBluetoothReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        if (Prefs.modo(c) != Prefs.MODO_CELULAR) return
        @Suppress("DEPRECATION")
        val dev = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return
        if (dev.address != Prefs.btCarro(c)) return
        Prefs.setNoCarro(c, intent.action == BluetoothDevice.ACTION_ACL_CONNECTED)
        if (!Prefs.gpsAuto(c)) return
        when (intent.action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> GpsCelularService.ligar(c)
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> GpsCelularService.desligar(c)
        }
    }
}
