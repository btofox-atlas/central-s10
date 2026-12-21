package com.centrals10.app

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Internet do celular pelo Bluetooth (rádio, v0.99), só quando o Wi-Fi cai.
 *
 * O celular fica pareado no Bluetooth do ANDROID do rádio ("Toparea", não o módulo de chamadas) e com
 * "Ancoragem Bluetooth" ligada. Sem Wi-Fi com internet por [ESPERA_SEM_WIFI], a Central conecta o perfil de
 * internet (PAN); com o Wi-Fi de volta e firme por [ESPERA_COM_WIFI], desconecta. Ligado sempre não serve:
 * no Android 10 o Bluetooth "ganha" do Wi-Fi e gastaria os dados do celular à toa.
 * BluetoothPan.connect/disconnect não são públicos: vão por reflexão (liberados no Android 10).
 */
@SuppressLint("MissingPermission")
object InternetBt {
    /** O rádio tem internet de verdade agora? Qualquer rede validada pelo Android conta: Wi-Fi, 4G do chip
     *  ou Bluetooth do celular (pedido do usuário 17/12/2026: não avisar "sem internet" se o 4G tem internet). */
    /** Última vez que a rede em uso mudou (Wi-Fi <-> chip, caiu, validou). */
    @Volatile var redeMudouEm = 0L

    /**
     * A rede acabou de mudar ou o rádio acabou de ligar (o Android ainda está conferindo a internet)?
     * 21/12/2026 08:57: perguntou do portão 8 s depois de ligar, com o chip ainda "sem internet confirmada" e avisou
     * "sem internet" à toa: 2 s depois o Wi-Fi validou.
     */
    fun aindaConferindo(): Boolean {
        val agora = SystemClock.elapsedRealtime()
        return agora - redeMudouEm < 15_000L || agora - AcordarReceiver.ligouEm < 30_000L
    }

    /** Com internet e sem trocar de rede nos últimos [ms] (bom momento para apertar o portão). */
    fun firme(c: Context, ms: Long = 4_000L) = temInternet(c) && SystemClock.elapsedRealtime() - redeMudouEm > ms

    fun temInternet(c: Context): Boolean = try {
        val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        @Suppress("DEPRECATION")
        cm.allNetworks.any { n ->
            cm.getNetworkCapabilities(n)?.let {
                it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            } == true
        }
    } catch (_: Exception) { true }   // na dúvida, não assusta

    /** Os dados móveis (chip no rádio) estão com internet de verdade? Então não precisa da internet do celular. */
    private fun chipOk(c: Context): Boolean = try {
        val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        @Suppress("DEPRECATION")
        cm.allNetworks.any { n ->
            cm.getNetworkCapabilities(n)?.let {
                it.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            } == true
        }
    } catch (_: Exception) { false }

    private const val PAN = 5   // BluetoothProfile.PAN
    private const val ESPERA_SEM_WIFI = 15_000L
    private const val ESPERA_COM_WIFI = 20_000L
    /**
     * Depois de o app subir ou de a chave ligar, não tenta ligar a internet do celular por 60 s.
     * 15/12/2026: tentando 18 s depois de subir (o Bluetooth do rádio ainda acordando), o pareamento com o celular
     * SUMIU 5 s depois; com a função desligada, o pareamento sobreviveu ao desligar/ligar a chave.
     */
    private const val ESPERA_AO_LIGAR = 60_000L
    private var subiuEm = SystemClock.elapsedRealtime()
    private var telaApagada = false
    private var voltouEm = 0L

    private val h = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private var pan: BluetoothProfile? = null
    private var iniciado = false

    @Volatile var wifiOk = true; private set
    private var mudouEm = SystemClock.elapsedRealtime()
    private var ligadoPorMim = false
    private var testeAte = 0L
    @Volatile var estado = "parado"; private set

    /**
     * Força do sinal do Wi-Fi para o diário (16/12/2026: o Wi-Fi do rádio ficava "com internet" mas quase parado,
     * e o download da atualização emperrava). -50 dBm ótimo, -67 bom, -75 fraco, -80 ou menos ruim.
     */
    @Suppress("DEPRECATION")
    fun sinalWifi(c: Context): String = try {
        val w = (c.applicationContext.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager).connectionInfo
        if (w == null || w.networkId == -1) "Wi-Fi desconectado"
        else {
            val r = w.rssi
            val nota = when { r >= -60 -> "ótimo"; r >= -67 -> "bom"; r >= -75 -> "fraco"; else -> "RUIM" }
            "sinal $r dBm ($nota), ${w.linkSpeed} Mbps, ${if (w.frequency > 4000) "5 GHz" else "2,4 GHz"}"
        }
    } catch (e: Exception) { "sinal ? (${e.javaClass.simpleName})" }

    fun iniciar(c: Context) {
        if (iniciado) return
        iniciado = true
        app = c.applicationContext
        subiuEm = SystemClock.elapsedRealtime()
        // Diário: pareamento com o celular (com o motivo do Android), ligação física e internet BT. Só ouve.
        BtDiag.ouvir(c, { it.address == Prefs.netBtAparelho(c) }) { Diario.anotar(it) }
        val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        // Pedir o Wi-Fi (e não só ouvir a rede padrão): assim o Android não derruba o Wi-Fi enquanto o Bluetooth está ligado,
        // e a Central fica sabendo a hora que o Wi-Fi volta a ter internet.
        val pedido = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
        val redes = HashMap<Network, Boolean>()
        fun recalcular() {
            val ok = redes.values.any { it }
            if (ok != wifiOk) { wifiOk = ok; mudouEm = SystemClock.elapsedRealtime(); Diario.anotar("internet bt: Wi-Fi ${if (ok) "com internet" else "sem internet"}") }
        }
        try {
            cm.requestNetwork(pedido, object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(n: Network, nc: NetworkCapabilities) {
                    h.post { redes[n] = nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED); recalcular() }
                }
                override fun onLost(n: Network) { h.post { redes.remove(n); recalcular() } }
                override fun onUnavailable() { h.post { redes.clear(); recalcular() } }
            })
        } catch (e: Exception) { Diario.anotar("internet bt: não consegui vigiar o Wi-Fi ($e)") }
        // Diário: qual rede o rádio está usando de verdade (Wi-Fi, Bluetooth...) e se ela tem internet.
        try {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                private var ultimo: String? = null
                override fun onCapabilitiesChanged(n: Network, nc: NetworkCapabilities) {
                    val tipo = when {
                        nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                        nc.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) -> "Bluetooth do celular"
                        nc.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "dados móveis"
                        nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "cabo/USB"
                        else -> "outra"
                    }
                    val t = "$tipo, " + if (nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) "com internet" else "sem internet confirmada"
                    if (t != ultimo) { ultimo = t; redeMudouEm = SystemClock.elapsedRealtime(); Diario.anotar("rede: $t" + if (tipo == "Wi-Fi") " · " + sinalWifi(c) else "") }
                }
                override fun onLost(n: Network) { ultimo = null; redeMudouEm = SystemClock.elapsedRealtime(); Diario.anotar("rede: nenhuma") }
            })
        } catch (_: Exception) {}
        // Começa achando que não tem Wi-Fi até o Android dizer (se não houver Wi-Fi nenhum, nada chama o callback).
        wifiOk = false; mudouEm = SystemClock.elapsedRealtime()
        h.postDelayed(vigia, 5_000L)
    }

    private fun proxy(c: Context, depois: (BluetoothProfile) -> Unit) {
        pan?.let { depois(it); return }
        val ad = BluetoothAdapter.getDefaultAdapter() ?: return
        try {
            ad.getProfileProxy(c, object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(p: Int, proxy: BluetoothProfile) { pan = proxy; depois(proxy) }
                override fun onServiceDisconnected(p: Int) { pan = null }
            }, PAN)
        } catch (e: Exception) { estado = "sem perfil de internet ($e)" }
    }

    /** Celular escolhido, se ainda está pareado no Bluetooth do Android do rádio. */
    fun celular(c: Context): BluetoothDevice? {
        val end = Prefs.netBtAparelho(c) ?: return null
        return try { BluetoothAdapter.getDefaultAdapter()?.bondedDevices?.firstOrNull { it.address == end } } catch (_: Exception) { null }
    }

    /** Aparelhos pareados no Bluetooth do Android do rádio (para escolher o celular). */
    fun pareados(): List<BluetoothDevice> = try { BluetoothAdapter.getDefaultAdapter()?.bondedDevices?.toList() ?: emptyList() } catch (_: Exception) { emptyList() }

    fun conectado(): Boolean {
        val c = app ?: return false
        val d = celular(c) ?: return false
        return try { pan?.getConnectionState(d) == BluetoothProfile.STATE_CONNECTED } catch (_: Exception) { false }
    }

    private val vigia = object : Runnable {
        override fun run() {
            val c = app ?: return
            try { decidir(c) } catch (e: Exception) { estado = "erro: $e" }
            h.postDelayed(this, 5_000L)
        }
    }

    private fun decidir(c: Context) {
        val d = celular(c)
        when {
            !Prefs.netBt(c) -> { estado = "desligado nos ajustes"; anotarSeMudou(estado); if (ligadoPorMim) trocar(c, d, false, "desligado nos ajustes") }
            d == null -> { estado = if (Prefs.netBtAparelho(c) == null) "celular não escolhido" else "celular não está pareado no Bluetooth do rádio"; anotarSeMudou(estado) }
            else -> {
                val tempo = SystemClock.elapsedRealtime() - mudouEm
                val teste = SystemClock.elapsedRealtime() < testeAte
                val con = conectado()
                // Chave desligada ou tela apagada: o Bluetooth do rádio dorme e acorda junto; pedir a internet do celular
                // nessa hora (ou logo depois) faz o rádio esquecer o pareamento (diário 15/12 09:14 e 10:52).
                // Só conta "ligado" depois de ver a tela acesa de novo, e espera 60 s a partir daí.
                val agora = SystemClock.elapsedRealtime()
                val ligada = (c.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isInteractive &&
                    AcordarReceiver.ligouEm >= AcordarReceiver.desligouEm
                if (!ligada) telaApagada = true else if (telaApagada) { telaApagada = false; voltouEm = agora }
                val recemLigado = !ligada || agora - maxOf(subiuEm, AcordarReceiver.ligouEm, voltouEm) < ESPERA_AO_LIGAR
                val chip = !wifiOk && chipOk(c)
                estado = (if (wifiOk) "Wi-Fi com internet" else if (chip) "sem Wi-Fi, 4G do chip com internet" else "sem Wi-Fi") + " · " + (if (con) "internet do celular LIGADA" else "internet do celular desligada") +
                    (if (teste) " (teste)" else "") + (if (!ligada) " · rádio desligado" else if (recemLigado && !wifiOk && !con) " · esperando 60 s depois de ligar" else "")
                anotarSeMudou(estado)
                when {
                    !teste && recemLigado && !wifiOk && !con -> {}   // esperando o Bluetooth do rádio acordar (estado já diz)
                    !teste && chip && !con -> {}   // o 4G do chip já dá internet: não precisa do celular
                    !teste && chip && con && ligadoPorMim && tempo > ESPERA_COM_WIFI -> trocar(c, d, false, "4G do chip com internet")
                    (teste || (!wifiOk && tempo > ESPERA_SEM_WIFI)) && !con -> trocar(c, d, true, if (teste) "teste" else "Wi-Fi sem internet há ${tempo / 1000} s")
                    !teste && wifiOk && tempo > ESPERA_COM_WIFI && con && ligadoPorMim -> trocar(c, d, false, "Wi-Fi voltou")
                }
            }
        }
    }

    private var estadoAnotado: String? = null
    private fun anotarSeMudou(e: String) { if (e != estadoAnotado) { estadoAnotado = e; Diario.anotar("internet bt: $e") } }

    private var ultimaTentativa = 0L
    private fun trocar(c: Context, d: BluetoothDevice?, ligar: Boolean, motivo: String) {
        if (d == null) return
        if (ligar && SystemClock.elapsedRealtime() - ultimaTentativa < 30_000L) return   // não insistir a cada 5 s
        if (ligar) ultimaTentativa = SystemClock.elapsedRealtime()
        proxy(c) { p ->
            val ok = try {
                p.javaClass.getMethod(if (ligar) "connect" else "disconnect", BluetoothDevice::class.java).invoke(p, d) as? Boolean ?: false
            } catch (e: Exception) { Diario.anotar("internet bt: ${if (ligar) "ligar" else "desligar"} falhou (${e.cause ?: e})"); false }
            if (ok) ligadoPorMim = ligar
            Diario.anotar("internet bt: ${if (ligar) "ligando" else "desligando"} pelo ${d.name ?: d.address} ($motivo) -> ${if (ok) "pedido aceito" else "recusado"}")
            if (ligar) h.postDelayed({
                Diario.anotar("internet bt: depois de 10 s ${if (conectado()) "CONECTADO" else "não conectou (a Ancoragem Bluetooth está ligada no celular?)"}")
            }, 10_000L)
        }
    }

    /** Teste pelo PC ou pelos ajustes: liga a internet do celular agora por [segundos], mesmo com Wi-Fi. */
    fun testar(c: Context, segundos: Int) {
        iniciar(c)
        testeAte = SystemClock.elapsedRealtime() + segundos * 1000L
        ultimaTentativa = 0L
        h.post { try { decidir(c) } catch (_: Exception) {} }
        h.postDelayed({ testeAte = 0L; if (ligadoPorMim && wifiOk) trocar(c, celular(c), false, "fim do teste") }, segundos * 1000L + 500L)
    }

    fun parar(c: Context) { testeAte = 0L; trocar(c, celular(c), false, "pedido pelo PC") }

    fun texto(c: Context): String = buildString {
        append("estado: $estado\n")
        append("ligado nos ajustes: ${Prefs.netBt(c)}\n")
        append("celular escolhido: ${Prefs.netBtAparelho(c) ?: "-"} (${celular(c)?.name ?: "não pareado"})\n")
        append("pareados no Bluetooth do Android: ${pareados().joinToString { "${it.name} ${it.address}" }}\n")
        append("Wi-Fi com internet: $wifiOk (há ${(SystemClock.elapsedRealtime() - mudouEm) / 1000} s)\n")
        append("conectado: ${conectado()}  ligado pela Central: $ligadoPorMim\n")
    }
}
