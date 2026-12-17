package com.centrals10.app

import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress

/**
 * Rádio: recebe a posição do GPS do celular (pacotes UDP, 1 por segundo) e entrega para o Waze/Maps
 * como "local fictício" do Android. Se o celular parar de mandar por 5 s, devolve o GPS do próprio rádio.
 * Precisa que o Central S10 esteja escolhido em Opções do desenvolvedor > "Selecionar app de local fictício".
 */
object GpsRadio {
    const val PORTA_GPS = 47821
    private const val TAG = "CentralS10"
    private val provedores = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)

    @Volatile var ultimoMs = 0L; private set
    @Volatile var ultimaPrecisao = 0f; private set
    @Volatile var erro: String? = null; private set
    @Volatile private var ativo = false
    private var socket: DatagramSocket? = null
    private var lmGuardado: LocationManager? = null
    private val hPrincipal = Handler(Looper.getMainLooper())

    /** Posição que chegou pelo Bluetooth (EloRadio), igual à do UDP. */
    fun receber(j: JSONObject) { val lm = lmGuardado ?: return; hPrincipal.post { aplicar(lm, j) } }

    val recebendo get() = System.currentTimeMillis() - ultimoMs < 5000

    fun iniciar(c: Context) {
        if (socket != null) return
        val lm = c.applicationContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        lmGuardado = lm
        val app = c.applicationContext
        val h = Handler(Looper.getMainLooper())
        val ds = try {
            DatagramSocket(null).apply { reuseAddress = true; bind(InetSocketAddress(PORTA_GPS)) }
        } catch (e: Exception) { Log.w(TAG, "GPS: porta ocupada $e"); return }
        socket = ds
        Thread {
            val buf = ByteArray(2048)
            while (!ds.isClosed) {
                try {
                    val p = DatagramPacket(buf, buf.size)
                    ds.receive(p)
                    val j = JSONObject(String(p.data, 0, p.length, Charsets.UTF_8))
                    // Só o GPS do celular do próprio carro (Vinculo).
                    if (j.optString("tipo") == "gps" && Vinculo.recusa(Prefs.carro(app), Vinculo.idRadio(app), j) == null) h.post { aplicar(lm, j) }
                } catch (e: Exception) {
                    if (ds.isClosed) break
                }
            }
        }.start()
        // Vigia: celular sumiu -> volta para o GPS do rádio
        h.postDelayed(object : Runnable {
            override fun run() {
                if (ativo && !recebendo) desligar(lm)
                h.postDelayed(this, 2000)
            }
        }, 2000)
    }

    @Suppress("DEPRECATION")
    private fun aplicar(lm: LocationManager, j: JSONObject) {
        try {
            if (!ativo) {
                for (p in provedores) {
                    try { lm.removeTestProvider(p) } catch (_: Exception) {}
                    lm.addTestProvider(p, false, false, false, false, true, true, true,
                        android.location.Criteria.POWER_LOW, android.location.Criteria.ACCURACY_FINE)
                    lm.setTestProviderEnabled(p, true)
                }
                ativo = true
                Log.i(TAG, "GPS: usando o do celular")
            }
            val agora = System.currentTimeMillis()
            for (p in provedores) {
                val l = Location(p).apply {
                    latitude = j.getDouble("lat")
                    longitude = j.getDouble("lon")
                    accuracy = j.optDouble("prec", 5.0).toFloat()
                    if (j.has("alt")) altitude = j.getDouble("alt")
                    if (j.has("vel")) speed = j.getDouble("vel").toFloat()
                    if (j.has("rumo")) bearing = j.getDouble("rumo").toFloat()
                    time = agora
                    elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
                }
                lm.setTestProviderLocation(p, l)
            }
            ultimoMs = agora
            ultimaPrecisao = j.optDouble("prec", 0.0).toFloat()
            erro = null
        } catch (e: SecurityException) {
            erro = "Falta escolher o Central S10 como \"app de local fictício\""
            ativo = false
        } catch (e: Exception) {
            erro = "GPS do celular: ${e.message}"
            Log.w(TAG, "GPS: $e")
        }
    }

    private fun desligar(lm: LocationManager) {
        for (p in provedores) {
            try { lm.setTestProviderEnabled(p, false) } catch (_: Exception) {}
            try { lm.removeTestProvider(p) } catch (_: Exception) {}
        }
        ativo = false
        Log.i(TAG, "GPS: voltou para o do rádio")
    }
}
