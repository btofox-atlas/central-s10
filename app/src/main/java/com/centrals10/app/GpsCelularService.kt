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
        fio = HandlerThread("gps-envio").apply { start() }
        envio = Handler(fio.looper)
        socket = DatagramSocket()
        envio.post(acharRadio)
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
        try { (getSystemService(LOCATION_SERVICE) as LocationManager).removeUpdates(this) } catch (_: Exception) {}
        if (::fio.isInitialized) fio.quitSafely()
        socket?.close()
        super.onDestroy()
    }

    private fun notificacao(): Notification {
        val abrir = PendingIntent.getActivity(this, 11, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return RadioService.construtor(this)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("GPS do celular → rádio da S10")
            .setContentText("Mandando a localização para o Waze do rádio")
            .setContentIntent(abrir)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val TAG = "CentralS10"
        @Volatile var ativo = false; private set

        fun ligar(c: Context) {
            val i = Intent(c, GpsCelularService::class.java)
            try { if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i) }
            catch (e: Exception) { Log.w(TAG, "GPS celular: $e") }
        }

        fun desligar(c: Context) { c.stopService(Intent(c, GpsCelularService::class.java)) }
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
