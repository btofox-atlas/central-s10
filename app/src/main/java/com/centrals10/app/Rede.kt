package com.centrals10.app

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import org.json.JSONObject
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Conversa entre o celular e o rádio pela rede Wi-Fi (os dois no Starlink).
 * O rádio se anuncia na rede como "_centrals10._tcp"; o celular acha sozinho e guarda o IP.
 * Mensagem: uma linha JSON; resposta: uma linha JSON {"ok":true,...}.
 */
object Rede {
    const val PORTA = 47820
    const val TIPO_NSD = "_centrals10._tcp."

    class SemRadio(msg: String) : Exception(msg)

    /** Envia e devolve a resposta do rádio. Tenta o IP guardado, depois procura na rede. */
    @Volatile private var carroDoRadio: String? = null

    fun enviar(c: Context, msg: JSONObject): JSONObject = enviarSo(c, msg).also { lembrarCarro(c) }

    /** O celular passa a usar o nome do carro do rádio (S10 / TR4) nos textos. */
    private fun lembrarCarro(c: Context) {
        val carro = carroDoRadio ?: return
        if (Prefs.modo(c) == Prefs.MODO_CELULAR && carro != Prefs.carro(c)) Prefs.setCarro(c, carro)
    }

    /**
     * Ordem: IP guardado (Wi-Fi) > Bluetooth (EloCelular, v0.75) > procurar o rádio na rede.
     * Se o Bluetooth respondeu, procura o IP novo em segundo plano para a próxima vez.
     */
    private fun enviarSo(c: Context, msg: JSONObject): JSONObject {
        Prefs.ipRadio(c)?.let { ip ->
            try { return mandar(ip, msg) } catch (_: Exception) { }
        }
        if (Prefs.modo(c) == Prefs.MODO_CELULAR) {
            EloCelular.pedir(c, msg, 15_000L)?.let { r ->
                carroDoRadio = r.optString("carro").ifBlank { null } ?: carroDoRadio
                procurarDepois(c)
                return r
            }
        }
        val ip = descobrir(c, 6000)
            ?: throw SemRadio("Rádio não encontrado: nem pelo Wi-Fi nem pelo Bluetooth. O rádio está ligado e perto?")
        val r = mandar(ip, msg)
        Prefs.setIpRadio(c, ip)
        return r
    }

    @Volatile private var procurando = 0L
    private fun procurarDepois(c: Context) {
        val agora = System.currentTimeMillis()
        if (agora - procurando < 60_000L) return
        procurando = agora
        Thread { try { descobrir(c, 6000)?.let { Prefs.setIpRadio(c, it) } } catch (_: Exception) { } }.start()
    }

    fun mandar(ip: String, msg: JSONObject): JSONObject {
        Socket().use { s ->
            s.connect(InetSocketAddress(ip, PORTA), 2500)
            s.soTimeout = 15000
            val saida = s.getOutputStream().bufferedWriter(Charsets.UTF_8)
            saida.write(msg.toString()); saida.write("\n"); saida.flush()
            val linha = s.getInputStream().bufferedReader(Charsets.UTF_8).readLine()
                ?: throw SemRadio("O rádio não respondeu.")
            return JSONObject(linha).also { r -> carroDoRadio = r.optString("carro").ifBlank { null } ?: carroDoRadio }
        }
    }

    /** Procura o rádio na rede local (mDNS). Devolve o IP ou null. */
    @Suppress("DEPRECATION")
    fun descobrir(c: Context, tempoMs: Long): String? {
        val nsd = c.getSystemService(Context.NSD_SERVICE) as NsdManager
        val wifi = c.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val trava = wifi.createMulticastLock("central-s10").apply { setReferenceCounted(false); acquire() }
        val achou = CountDownLatch(1)
        var ip: String? = null
        val ouvinte = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) {
                if (!info.serviceType.startsWith("_centrals10")) return
                nsd.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(i: NsdServiceInfo, erro: Int) {}
                    override fun onServiceResolved(i: NsdServiceInfo) {
                        val h = i.host
                        if (h is Inet4Address && ip == null) { ip = h.hostAddress; achou.countDown() }
                    }
                })
            }
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onServiceLost(info: NsdServiceInfo) {}
            override fun onStartDiscoveryFailed(t: String, e: Int) { achou.countDown() }
            override fun onStopDiscoveryFailed(t: String, e: Int) {}
        }
        try {
            nsd.discoverServices(TIPO_NSD, NsdManager.PROTOCOL_DNS_SD, ouvinte)
            achou.await(tempoMs, TimeUnit.MILLISECONDS)
        } finally {
            try { nsd.stopServiceDiscovery(ouvinte) } catch (_: Exception) {}
            trava.release()
        }
        return ip
    }

    /** IP deste aparelho na rede Wi-Fi (para mostrar na tela do rádio). */
    fun meuIp(): String? = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .map { it.hostAddress }
            .firstOrNull { it != null && (it.startsWith("192.168.") || it.startsWith("10.") || it.startsWith("172.")) }
    } catch (_: Exception) { null }
}
