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

    /** IPs já conferidos (são o rádio deste celular) e IPs de outro rádio (nunca mandar nada). */
    private val confirmados = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val evitados = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** "Esquecer o rádio" nos ajustes do celular: volta a conferir tudo. */
    fun recomecar() { confirmados.clear(); evitados.clear() }

    /** Envia e devolve a resposta do rádio deste celular. Tenta o IP guardado, depois o Bluetooth, depois procura na rede. */
    fun enviar(c: Context, msg: JSONObject): JSONObject = enviarSo(c, msg)

    /**
     * Ordem: IP guardado (Wi-Fi) > Bluetooth (EloCelular, v0.75) > procurar o rádio na rede.
     * Se o Bluetooth respondeu, procura o IP novo em segundo plano para a próxima vez.
     */
    private fun enviarSo(c: Context, msg: JSONObject): JSONObject {
        Prefs.ipRadio(c)?.let { ip ->
            try { return mandar(c, ip, msg) } catch (_: Exception) { }
        }
        if (Prefs.modo(c) == Prefs.MODO_CELULAR) {
            EloCelular.pedir(c, msg, 15_000L)?.let { r ->
                procurarDepois(c)
                return r
            }
        }
        val ip = descobrir(c, 6000)
            ?: throw SemRadio("Rádio não encontrado: nem pelo Wi-Fi nem pelo Bluetooth. O rádio está ligado e perto?")
        val r = mandar(c, ip, msg)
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

    /**
     * Manda ao IP SÓ se for o rádio deste celular. Endereço novo: primeiro um "ping" (não leva nada pessoal);
     * se responder outro carro/outro rádio, o IP fica marcado e nada é mandado (17/12/2026: WhatsApp na central da TR4).
     */
    fun mandar(c: Context, ip: String, msg: JSONObject): JSONObject {
        if (ip in evitados) throw SemRadio("Esse endereço é de outro rádio.")
        val ping = msg.optString("tipo") == "ping"
        if (!ping && ip !in confirmados) {
            val p = trocar(ip, Vinculo.marcar(c, JSONObject().put("tipo", "ping")))
            conferir(c, ip, p)
        }
        val r = trocar(ip, Vinculo.marcar(c, JSONObject(msg.toString())))
        conferir(c, ip, r)
        return r
    }

    private fun conferir(c: Context, ip: String, r: JSONObject) {
        if (!Vinculo.ehMeu(c, r)) {
            if (!Vinculo.deOutro(c, r)) throw SemRadio("O rádio respondeu com erro: ${r.optString("erro").ifBlank { "?" }}")
            evitados.add(ip); confirmados.remove(ip)
            if (Prefs.ipRadio(c) == ip) Prefs.setIpRadio(c, null)
            throw SemRadio("Respondeu um rádio de outro carro (${r.optString("carro").ifBlank { "?" }}); ignorado.")
        }
        confirmados.add(ip)
        Vinculo.aprender(c, r)
    }

    private fun trocar(ip: String, msg: JSONObject): JSONObject {
        Socket().use { s ->
            s.connect(InetSocketAddress(ip, PORTA), 2500)
            s.soTimeout = 15000
            val saida = s.getOutputStream().bufferedWriter(Charsets.UTF_8)
            saida.write(msg.toString()); saida.write("\n"); saida.flush()
            val linha = s.getInputStream().bufferedReader(Charsets.UTF_8).readLine()
                ?: throw SemRadio("O rádio não respondeu.")
            return JSONObject(linha)
        }
    }

    /** Procura o rádio DESTE celular na rede local (mDNS): confere cada um que achar. Devolve o IP ou null. */
    @Suppress("DEPRECATION")
    fun descobrir(c: Context, tempoMs: Long): String? {
        val nsd = c.getSystemService(Context.NSD_SERVICE) as NsdManager
        val wifi = c.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val trava = wifi.createMulticastLock("central-s10").apply { setReferenceCounted(false); acquire() }
        val achados = java.util.concurrent.LinkedBlockingQueue<String>()
        val ouvinte = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) {
                if (!info.serviceType.startsWith("_centrals10")) return
                nsd.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(i: NsdServiceInfo, erro: Int) {}
                    override fun onServiceResolved(i: NsdServiceInfo) {
                        val h = i.host
                        if (h is Inet4Address) achados.offer(h.hostAddress)
                    }
                })
            }
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onServiceLost(info: NsdServiceInfo) {}
            override fun onStartDiscoveryFailed(t: String, e: Int) {}
            override fun onStopDiscoveryFailed(t: String, e: Int) {}
        }
        try {
            nsd.discoverServices(TIPO_NSD, NsdManager.PROTOCOL_DNS_SD, ouvinte)
            val fim = System.currentTimeMillis() + tempoMs
            val vistos = HashSet<String>()
            while (true) {
                val falta = fim - System.currentTimeMillis()
                if (falta <= 0) return null
                val ip = achados.poll(falta, TimeUnit.MILLISECONDS) ?: return null
                if (!vistos.add(ip) || ip in evitados) continue
                try { mandar(c, ip, JSONObject().put("tipo", "ping")); return ip } catch (_: Exception) { }
            }
        } finally {
            try { nsd.stopServiceDiscovery(ouvinte) } catch (_: Exception) {}
            trava.release()
        }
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
