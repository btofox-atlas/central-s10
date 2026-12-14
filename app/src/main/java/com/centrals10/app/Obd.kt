package com.centrals10.app

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * OBD no rádio: conecta no vLinker (ELM327 pelo BLE), lê os dados ao vivo e, quando pedido, os códigos.
 * SÓ LEITURA: nunca manda o comando 04 (apagar códigos) nem nada que mude o carro.
 * Roda numa thread própria, iniciada pelo RadioService.
 */
@SuppressLint("MissingPermission")
object Obd {
    private const val TAG = "CentralS10"

    // ----- Estado para as telas -----
    @Volatile var estado = "Desligado"; private set
    @Volatile var conectado = false; private set          // adaptador conectado
    @Volatile var carroResponde = false; private set      // central do motor respondendo
    @Volatile var protocolo = ""; private set
    @Volatile var ultimoDado = 0L; private set
    val valores = ConcurrentHashMap<String, Double>()
    private val historico = HashMap<String, ArrayDeque<Float>>()
    private const val MAX_HIST = 300

    fun hist(chave: String): FloatArray = synchronized(historico) { historico[chave]?.toFloatArray() ?: FloatArray(0) }

    /** Valor atual, se for recente (menos de 10 s). */
    fun valor(chave: String): Double? =
        if (System.currentTimeMillis() - ultimoDado < 35_000) valores[chave] else null

    data class Codigo(val modulo: String, val codigo: String, val tipo: String)

    // ----- Thread de trabalho -----
    private var thread: Thread? = null
    @Volatile private var rodando = false
    private val pedidos = LinkedBlockingQueue<() -> Unit>()
    private lateinit var app: Context

    fun iniciar(c: Context) {
        app = c.applicationContext
        if (thread?.isAlive == true) return
        rodando = true
        thread = Thread({ laçoPrincipal() }, "obd").apply { isDaemon = true; start() }
    }

    fun parar() {
        rodando = false
        thread?.interrupt()
    }

    /** Para e liga de novo (trocou o carro: BLE x Bluetooth clássico). */
    fun reiniciar(c: Context) {
        val antiga = thread
        parar()
        Thread { try { antiga?.join(8000) } catch (_: Exception) {}; fechar(); iniciar(c) }.start()
    }

    /** Lê os códigos de defeito (modos 03, 07 e 0A). Resposta na thread principal. */
    fun lerCodigos(fim: (List<Codigo>?, String?) -> Unit) {
        val principal = Handler(Looper.getMainLooper())
        if (!carroResponde) { fim(null, "O carro não está respondendo. Ligue a chave e espere conectar."); return }
        pedidos.offer {
            var lista: List<Codigo>? = null
            var erro: String? = null
            try { lista = lerCodigosAgora(true) } catch (e: Exception) { erro = "Falhou: ${e.message}" }
            principal.post { fim(lista, erro) }
        }
    }

    private fun lerCodigosAgora(permanentes: Boolean): List<Codigo> {
        val lista = ArrayList<Codigo>()
        val modos = mutableListOf(3 to "gravado", 7 to "pendente")
        if (permanentes) modos += 0x0A to "permanente"
        for ((modo, tipo) in modos) {
            val r = enviar("%02X".format(modo), 6000)
            for ((cab, bytes) in ObdElm.mensagens(r)) {
                ObdElm.codigos(bytes, modo, protocoloCan).forEach { lista += Codigo(ObdElm.nomeModulo(cab), it, tipo) }
            }
        }
        if (permanentes) Vigia.codigos(app, lista.filter { it.tipo != "permanente" })
        return lista
    }

    private fun laçoPrincipal() {
        while (rodando) {
            try {
                if (Prefs.modo(app) != Prefs.MODO_RADIO || !Prefs.obdAuto(app)) { estado = "Desligado nos ajustes"; dormir(10_000); continue }
                val dev = procurar() ?: run { dormir(4_000); null } ?: continue
                if (Prefs.obdClassico(app)) conectarClassico(dev) else conectar(dev)
                iniciarElm()
                lerSempre()
            } catch (e: InterruptedException) {
                break
            } catch (e: Exception) {
                Log.w(TAG, "OBD: $e")
                estado = "⚠️ ${e.message ?: e.toString()}"
                ultimoErro = "${java.text.SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())}: ${e.message ?: e}"
            } finally {
                if (caiu && System.currentTimeMillis() - rpmHora < 3000) Vigia.adaptadorCaiu(app, valores["rpm"])
                fechar()
            }
            dormir(5_000)
        }
        estado = "Desligado"
    }

    private fun dormir(ms: Long) { try { Thread.sleep(ms) } catch (_: InterruptedException) { rodando = false } }

    // ================= Bluetooth (BLE) =================
    private fun adaptador(): BluetoothAdapter? = (app.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    /** Procura o adaptador pelo nome (o vLinker MC+ muda de endereço a cada vez que liga). */
    private fun procurar(): BluetoothDevice? {
        val ad = adaptador() ?: run { estado = "Este aparelho não tem Bluetooth para apps"; return null }
        if (!ad.isEnabled) {
            // O rádio às vezes desliga o Bluetooth do Android ao desligar a chave. No Android 10 o app pode religar.
            estado = "Ligando o Bluetooth do Android…"
            @Suppress("DEPRECATION")
            val pediu = try { ad.enable() } catch (_: Exception) { false }
            var n = 0
            while (pediu && !ad.isEnabled && n++ < 20) Thread.sleep(500)
            if (!ad.isEnabled) { estado = "Bluetooth do Android desligado (ligue nos ajustes)"; return null }
            Thread.sleep(1500)
        }
        if (android.os.Build.VERSION.SDK_INT >= 31 &&
            app.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            estado = "Falta a permissão de Bluetooth (abra a tela inicial e permita)"; return null
        }
        if (Prefs.obdClassico(app)) return procurarClassico(ad)
        if (android.os.Build.VERSION.SDK_INT >= 31 &&
            app.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) {
            estado = "Falta a permissão de Bluetooth (abra a tela inicial e permita)"; return null
        }
        if (app.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            estado = "Falta a permissão de localização (abra a tela inicial)"; return null
        }
        val nome = Prefs.obdNome(app).lowercase()
        tentativas++
        estado = "Procurando o adaptador \"${Prefs.obdNome(app)}\"… (tentativa $tentativas)"
        val achou = CountDownLatch(1)
        var dev: BluetoothDevice? = null
        val vistos = HashSet<String>()
        var falha = 0
        val cb = object : ScanCallback() {
            override fun onScanResult(t: Int, r: ScanResult) {
                vistos += r.device.address
                val n = (r.scanRecord?.deviceName ?: r.device.name ?: "").lowercase()
                // Pelo nome, ou pelo serviço de dados dos adaptadores Vgate/vLinker (18F0).
                val servicoObd = r.scanRecord?.serviceUuids?.any { it.uuid == u16(0x18F0) } == true
                if (dev == null && (n.contains(nome) || servicoObd)) { dev = r.device; achou.countDown() }
            }
            override fun onScanFailed(codigo: Int) { falha = codigo; achou.countDown() }
        }
        val scanner = ad.bluetoothLeScanner ?: run { estado = "Busca BLE indisponível"; return null }
        val ajustes = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        try {
            scanner.startScan(null, ajustes, cb)
            achou.await(20, TimeUnit.SECONDS)
        } finally {
            try { scanner.stopScan(cb) } catch (_: Exception) {}
        }
        if (dev == null) estado = when {
            falha != 0 -> "A busca Bluetooth falhou (código $falha). Tentativa $tentativas. Desligue e ligue o Bluetooth do rádio."
            vistos.isEmpty() -> "Não viu nenhum aparelho Bluetooth (tentativa $tentativas). Localização do rádio ligada?"
            else -> "Viu ${vistos.size} aparelhos, mas nenhum \"${Prefs.obdNome(app)}\" (tentativa $tentativas). Chave ligada? vLinker na tomada?"
        }
        return dev
    }

    // ================= Bluetooth clássico (ELM327 "mini" azul e parecidos) =================
    private val SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private var sock: BluetoothSocket? = null
    private val nomesObd = listOf("obd", "elm", "v-link", "vlink", "car scan", "scan")

    /** Senhas mais comuns dos ELM327 chineses (o app responde sozinho quando o adaptador pede). */
    private val senhas = listOf("1234", "0000", "6789", "1111", "8888")
    @Volatile private var senhaVez = 0
    @Volatile var senhaUsada: String? = null; private set

    /**
     * Acha o ELM327 clássico: primeiro entre os pareados; se não tiver, procura em volta (10 s) pelo nome.
     * Não precisa parear nos ajustes: o app conecta direto e, se o adaptador pedir senha, responde sozinho.
     */
    private fun procurarClassico(ad: BluetoothAdapter): BluetoothDevice? {
        tentativas++
        val nome = Prefs.obdNome(app).lowercase()
        fun nomeDe(d: BluetoothDevice) = (try { d.name } catch (_: Exception) { null } ?: "").lowercase()
        fun serve(d: BluetoothDevice) = nomeDe(d).let { n -> n.contains(nome) || nomesObd.any { n.contains(it) } }
        val pareados = try { ad.bondedDevices.toList() } catch (_: Exception) { emptyList() }
        pareados.firstOrNull { nomeDe(it).contains(nome) }?.let { return it }
        pareados.firstOrNull { serve(it) }?.let { return it }
        if (android.os.Build.VERSION.SDK_INT >= 31 &&
            app.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) {
            estado = "Falta a permissão de Bluetooth (dispositivos próximos)"; return null
        }
        estado = "Procurando o adaptador \"${Prefs.obdNome(app)}\" em volta… (tentativa $tentativas)"
        val achou = CountDownLatch(1)
        var dev: BluetoothDevice? = null
        var vistos = 0
        val rec = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context, i: android.content.Intent) {
                if (i.action != BluetoothDevice.ACTION_FOUND) return
                @Suppress("DEPRECATION")
                val d = i.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return
                vistos++
                val n = i.getStringExtra(BluetoothDevice.EXTRA_NAME)?.lowercase() ?: nomeDe(d)
                if (dev == null && (n.contains(nome) || nomesObd.any { n.contains(it) })) { dev = d; achou.countDown() }
            }
        }
        val filtro = android.content.IntentFilter(BluetoothDevice.ACTION_FOUND)
        if (android.os.Build.VERSION.SDK_INT >= 33) app.registerReceiver(rec, filtro, Context.RECEIVER_EXPORTED) else app.registerReceiver(rec, filtro)
        try {
            ad.cancelDiscovery(); ad.startDiscovery()
            achou.await(12, TimeUnit.SECONDS)
        } finally {
            try { ad.cancelDiscovery() } catch (_: Exception) {}
            try { app.unregisterReceiver(rec) } catch (_: Exception) {}
        }
        if (dev == null) estado = "Não achei o adaptador (vi $vistos aparelhos; tentativa $tentativas). Chave ligada e ELM327 na tomada?"
        return dev
    }

    /** O adaptador pediu senha: responde com a da vez (sem precisar digitar nos ajustes). */
    private val pedidoSenha = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context, i: android.content.Intent) {
            if (i.action != BluetoothDevice.ACTION_PAIRING_REQUEST) return
            @Suppress("DEPRECATION")
            val d = i.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return
            val tipo = i.getIntExtra(BluetoothDevice.EXTRA_PAIRING_VARIANT, -1)
            if (tipo != BluetoothDevice.PAIRING_VARIANT_PIN) return
            val senha = senhas[senhaVez % senhas.size]
            try {
                if (d.setPin(senha.toByteArray())) { senhaUsada = senha; try { abortBroadcast() } catch (_: Exception) {} }
            } catch (e: Exception) { Log.w(TAG, "senha: $e") }
        }
    }

    private fun conectarClassico(dev: BluetoothDevice) {
        val pareado = dev.bondState == BluetoothDevice.BOND_BONDED
        estado = "Conectando em ${dev.name ?: "adaptador"}" + (if (pareado) "…" else " (sem parear; senha ${senhas[senhaVez % senhas.size]} se pedir)…")
        caiu = false
        try { adaptador()?.cancelDiscovery() } catch (_: Exception) {}
        val filtro = android.content.IntentFilter(BluetoothDevice.ACTION_PAIRING_REQUEST).apply { priority = 1000 }
        if (android.os.Build.VERSION.SDK_INT >= 33) app.registerReceiver(pedidoSenha, filtro, Context.RECEIVER_EXPORTED) else app.registerReceiver(pedidoSenha, filtro)
        // Jeitos de abrir o canal serial: os clones do ELM327 nem sempre aceitam o primeiro.
        // Sem parear, começa pelo "inseguro" (muitos clones aceitam sem senha nenhuma).
        val seguro = { dev.createRfcommSocketToServiceRecord(SPP) }
        val inseguro = { dev.createInsecureRfcommSocketToServiceRecord(SPP) }
        val canal1 = { dev.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType).invoke(dev, 1) as BluetoothSocket }
        val canal1Inseguro = { dev.javaClass.getMethod("createInsecureRfcommSocket", Int::class.javaPrimitiveType).invoke(dev, 1) as BluetoothSocket }
        val jeitos = if (pareado) listOf(seguro, inseguro, canal1) else listOf(inseguro, canal1Inseguro, seguro, canal1)
        var erro: Exception? = null
        var s: BluetoothSocket? = null
        try {
            for (j in jeitos) {
                val t = try { j() } catch (e: Exception) { erro = e; continue }
                try { t.connect(); s = t; break } catch (e: Exception) { erro = e; try { t.close() } catch (_: Exception) {} }
                Thread.sleep(700)
            }
        } finally {
            try { app.unregisterReceiver(pedidoSenha) } catch (_: Exception) {}
        }
        if (s == null) {
            if (!pareado) senhaVez++     // próxima tentativa usa a próxima senha da lista
            throw Exception("o adaptador não aceitou a conexão (${erro?.message ?: "?"}). Ele está na tomada OBD?")
        }
        sock = s
        val sk = s
        Thread({
            val b = ByteArray(512)
            try {
                val ent = sk.inputStream
                while (true) {
                    val n = ent.read(b)
                    if (n < 0) break
                    synchronized(trava) { buffer.append(String(b, 0, n, Charsets.ISO_8859_1)); trava.notifyAll() }
                }
            } catch (_: Exception) {}
            if (sock === sk) {
                caiu = true; conectado = false; carroResponde = false
                synchronized(trava) { trava.notifyAll() }
            }
        }, "obd-leitor").apply { isDaemon = true; start() }
        conectado = true
        estado = "Adaptador conectado"
    }

    @Volatile var tentativas = 0; private set
    /** Último erro de conexão (fica na tela para ajudar a achar o problema). */
    @Volatile var ultimoErro: String? = null; private set

    private var gatt: BluetoothGatt? = null
    private var chNotif: BluetoothGattCharacteristic? = null
    private var chEscrita: BluetoothGattCharacteristic? = null
    private val buffer = StringBuilder()
    private val trava = Object()
    @Volatile private var caiu = false
    @Volatile var mtuAtual = 23; private set
    private var esperaConexao = CountDownLatch(1)
    private var esperaServicos = CountDownLatch(1)
    private var esperaEscrita = CountDownLatch(1)

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, novo: Int) {
            if (novo == BluetoothProfile.STATE_CONNECTED) esperaConexao.countDown()
            else if (novo == BluetoothProfile.STATE_DISCONNECTED) {
                caiu = true; conectado = false; carroResponde = false
                esperaConexao.countDown(); esperaServicos.countDown(); esperaEscrita.countDown()
                synchronized(trava) { trava.notifyAll() }
            }
        }
        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) { esperaServicos.countDown() }
        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) { esperaEscrita.countDown() }
        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) { esperaEscrita.countDown() }
        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) { mtuAtual = mtu; esperaEscrita.countDown() }
        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            val v = c.value ?: return
            synchronized(trava) { buffer.append(String(v, Charsets.ISO_8859_1)); trava.notifyAll() }
        }
    }

    private fun u16(x: Int) = UUID.fromString("0000%04x-0000-1000-8000-00805f9b34fb".format(x))
    private val CCCD = u16(0x2902)
    // Mesmos perfis do obdtool: serviço, notificação, escrita.
    private val perfis = listOf(
        Triple(u16(0x18F0), u16(0x2AF0), u16(0x2AF1)),     // Vgate / vLinker
        Triple(u16(0xFFF0), u16(0xFFF1), u16(0xFFF2)),
        Triple(u16(0xFFE0), u16(0xFFE1), u16(0xFFE1)),
        Triple(UUID.fromString("49535343-fe7d-4ae5-8fa9-9fafd205e455"),
            UUID.fromString("49535343-1e4d-4bd9-ba61-23c647249616"),
            UUID.fromString("49535343-8841-43f4-a8d4-ecbe34729bb3")),
        Triple(UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e"),
            UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e"),
            UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")),
    )
    private val padrao = setOf(u16(0x1800), u16(0x1801), u16(0x180A), u16(0x180F))

    private fun podeNotificar(c: BluetoothGattCharacteristic) =
        c.properties and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
    private fun podeEscrever(c: BluetoothGattCharacteristic) =
        c.properties and (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0

    @Suppress("DEPRECATION")
    private fun conectar(dev: BluetoothDevice) {
        estado = "Conectando em ${dev.name ?: "adaptador"}…"
        caiu = false
        esperaConexao = CountDownLatch(1); esperaServicos = CountDownLatch(1)
        val g = dev.connectGatt(app, false, callback, BluetoothDevice.TRANSPORT_LE) ?: throw Exception("não conectou")
        gatt = g
        if (!esperaConexao.await(15, TimeUnit.SECONDS) || caiu) throw Exception("o adaptador não aceitou a conexão")
        Thread.sleep(300)
        g.discoverServices()
        if (!esperaServicos.await(15, TimeUnit.SECONDS) || caiu) throw Exception("não achou os serviços do adaptador")
        // Pacotes maiores e conexão rápida: sem isso o rádio perde mensagens no modo escuta.
        esperaEscrita = CountDownLatch(1)
        if (g.requestMtu(247)) esperaEscrita.await(3, TimeUnit.SECONDS)
        try { g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH) } catch (_: Exception) {}

        var n: BluetoothGattCharacteristic? = null; var w: BluetoothGattCharacteristic? = null
        for ((s, cn, cw) in perfis) {
            val serv = g.getService(s) ?: continue
            val a = serv.getCharacteristic(cn); val b = serv.getCharacteristic(cw)
            if (a != null && b != null && podeNotificar(a) && podeEscrever(b)) { n = a; w = b; break }
        }
        if (n == null) for (serv in g.services) {
            if (serv.uuid in padrao) continue
            val a = serv.characteristics.firstOrNull { podeNotificar(it) }
            val b = serv.characteristics.firstOrNull { podeEscrever(it) }
            if (a != null && b != null) { n = a; w = b; break }
        }
        if (n == null || w == null) throw Exception("adaptador sem canal de dados conhecido")
        chNotif = n; chEscrita = w

        g.setCharacteristicNotification(n, true)
        n.getDescriptor(CCCD)?.let { d ->
            d.value = if (n.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0)
                BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE else BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
            esperaEscrita = CountDownLatch(1)
            g.writeDescriptor(d)
            esperaEscrita.await(5, TimeUnit.SECONDS)
        }
        conectado = true
        estado = "Adaptador conectado"
    }

    private fun fechar() {
        conectado = false; carroResponde = false
        try { gatt?.disconnect(); gatt?.close() } catch (_: Exception) {}
        gatt = null
        val s = sock; sock = null
        try { s?.close() } catch (_: Exception) {}
    }

    /** Manda um comando ao ELM e devolve a resposta (até o ">"). */
    @Suppress("DEPRECATION")
    private fun enviar(cmd: String, tempoMs: Long = 2500): String {
        // Se o comando anterior não terminou (sem ">"), espera ele acabar: mandar agora interromperia
        // o adaptador e ESTE comando seria engolido (foi assim que a troca de rede falhava).
        if (pendente) esperarPrompt(3000)
        synchronized(trava) { buffer.setLength(0) }
        escrever(cmd + "\r")
        val r = esperarPrompt(tempoMs)
        pendente = synchronized(trava) { !buffer.contains('>') }
        return r
    }
    @Volatile private var pendente = false

    /** Troca para a rede da carroceria e confere se trocou mesmo. */
    private fun trocarParaCarroceria(proto: String): Boolean {
        repeat(3) {
            enviar("STP $proto")
            if (enviar("STPRS").uppercase().contains(if (proto == "31") "HS CAN" else "SW CAN")) return true
            Thread.sleep(300)
        }
        return false
    }

    private fun esperarPrompt(tempoMs: Long): String {
        val limite = System.currentTimeMillis() + tempoMs
        synchronized(trava) {
            while (!buffer.contains('>')) {
                if (caiu) throw Exception("o adaptador desconectou")
                val falta = limite - System.currentTimeMillis()
                if (falta <= 0) break
                trava.wait(falta)
            }
            return buffer.toString().substringBefore('>').trim()
        }
    }

    /** Só escreve no adaptador, sem esperar resposta. */
    @Suppress("DEPRECATION")
    private fun escrever(texto: String) {
        sock?.let { s ->
            try { s.outputStream.write(texto.toByteArray(Charsets.ISO_8859_1)); s.outputStream.flush() }
            catch (e: Exception) { caiu = true; throw Exception("o adaptador desconectou") }
            return
        }
        val g = gatt ?: throw Exception("desconectado")
        val w = chEscrita ?: throw Exception("desconectado")
        val dados = texto.toByteArray(Charsets.ISO_8859_1)
        w.writeType = if (w.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0)
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        var i = 0
        while (i < dados.size) {
            val pedaco = dados.copyOfRange(i, minOf(i + 20, dados.size)); i += 20
            esperaEscrita = CountDownLatch(1)
            w.value = pedaco
            if (!g.writeCharacteristic(w)) { Thread.sleep(50); if (!g.writeCharacteristic(w)) throw Exception("falha ao escrever") }
            esperaEscrita.await(2, TimeUnit.SECONDS)
        }
    }

    // ================= ELM327 e leituras =================
    private var suportados: Set<Int> = emptySet()
    @Volatile private var protocoloCan = true

    private fun respostaRuim(r: String) = r.isBlank() || listOf("NO DATA", "UNABLE", "ERROR", "STOPPED", "?").any { r.uppercase().contains(it) }

    private fun iniciarElm() {
        estado = "Iniciando o adaptador…"
        enviar("ATZ", 4000); Thread.sleep(500)
        for (c in listOf("ATE0", "ATL0", "ATS1", "ATH1", "ATAT1")) enviar(c)
        lerTensao()
        // Tenta o último protocolo que funcionou (S10: 6 = CAN 11 bits 500k). Se não responder, deixa o adaptador procurar.
        val ult = Prefs.obdProto(app)
        enviar("ATSP$ult")
        var r = enviar("0100", 6000)
        if (respostaRuim(r)) { enviar("ATSP0"); r = enviar("0100", 20000) }
        if (respostaRuim(r)) {
            carroResponde = false
            estado = "Adaptador conectado; o carro não responde (chave desligada?)"
            return
        }
        protocolo = enviar("ATDPN").trim().removePrefix("A")
        if (protocolo.length == 1 && protocolo[0] in "123456789ABC") Prefs.setObdProto(app, protocolo)
        // Carros antigos (K-line / J1850, protocolos 1 a 5): sem cabeçalho (o leitor das respostas é feito para o CAN).
        protocoloCan = protocolo.isEmpty() || protocolo[0] !in "12345"
        if (!protocoloCan) { enviar("ATH0"); r = enviar("0100", 6000) }
        descobrirPids(r)
        carroResponde = true
        estado = "Conectado ao carro"
    }

    private fun descobrirPids(r0100: String) {
        val s = HashSet<Int>()
        s += ObdElm.pidsSuportados(0x00, ObdElm.doMotor(ObdElm.mensagens(r0100)))
        for (base in listOf(0x20, 0x40, 0x60, 0x80, 0xA0)) {
            if (base !in s) break
            s += ObdElm.pidsSuportados(base, ObdElm.doMotor(ObdElm.mensagens(enviar("01%02X".format(base)))))
        }
        suportados = s
        escalaMap = 255.0
        if (0x4F in s) ObdElm.mapMaximo(ObdElm.doMotor(ObdElm.mensagens(enviar("014F"))))?.let { escalaMap = it }
        fonteTurbo = when { 0x70 in s -> "PID 70 (pressão do turbo)"; 0x87 in s -> "PID 87"; 0x0B in s -> "PID 0B (coletor)"; else -> "o carro não informa" }
        lerStatus()
    }

    private fun lerTensao(): Double? {
        val r = enviar("ATRV")
        val v = Regex("""(\d{1,2}\.\d)""").find(r)?.value?.toDouble() ?: return null
        guardar("v", v)
        synchronized(amostrasV) {
            amostrasV.addLast(System.currentTimeMillis() to v)
            while (amostrasV.size > 60) amostrasV.removeFirst()
        }
        return v
    }

    private val amostrasV = ArrayDeque<Pair<Long, Double>>()
    @Volatile private var rpmHora = 0L
    @Volatile private var ultimaChecagem = 0L

    @Volatile var fonteTurbo = ""; private set
    @Volatile var luzInjecao: Boolean? = null; private set
    @Volatile var qtdCodigos = 0; private set
    val pidsSuportados get() = suportados

    /** Luz de injeção, km com ela acesa e km desde que os códigos foram apagados. */
    private fun lerStatus() {
        if (0x01 in suportados) {
            val r = enviar("0101")
            if (!respostaRuim(r)) ObdElm.statusMil(ObdElm.doMotor(ObdElm.mensagens(r)))?.let { luzInjecao = it.first; qtdCodigos = it.second }
        }
        lerPid(0x21, "km_luz"); lerPid(0x31, "km_limpo"); lerPid(0x4D, "min_luz"); lerPid(0x4E, "min_limpo")
    }

    /** Pressão no coletor (kPa absoluto) pela melhor fonte que o carro tiver. */
    private fun lerPressao() {
        when {
            0x70 in suportados -> lerPid(0x70, "map")
            0x87 in suportados -> lerPid(0x87, "map")
            else -> {
                // O PID 0B vai de 0 a escalaMap (PID 4F), não de 0 a 255
                if (!lerPid(0x0B, "map")) return
                valores["map"]?.let { valores["map"] = it * escalaMap / 255.0 }
            }
        }
        val map = valores["map"] ?: return
        // Sem o PID 33 (pressão atmosférica): com o motor parado, a pressão no coletor é a atmosférica.
        if (0x33 !in suportados && (valores["rpm"] ?: 0.0) < 100) valores["baro"] = map
        val baro = valores["baro"] ?: 92.0
        val turbo = ((map - baro) / 100.0).coerceAtLeast(0.0)
        guardar("turbo", turbo)
        // Pico dos últimos 6 s: a acelerada dura pouco e pode cair entre duas leituras
        val agora = System.currentTimeMillis()
        synchronized(picos) {
            picos.addLast(agora to turbo)
            while (picos.isNotEmpty() && agora - picos.first().first > 6000) picos.removeFirst()
            valores["turbo_pico"] = picos.maxOf { it.second }
        }
    }
    private val picos = ArrayDeque<Pair<Long, Double>>()
    /** Teto do PID 0B em kPa (PID 4F); 255 se a central não informa. */
    @Volatile var escalaMap = 255.0; private set

    /** Acelerador: o sensor não vai a 0 e 100; calibra pelo menor e maior valor já vistos. */
    private fun lerPedal() {
        val antes = valores["pedal_cru"]
        if (0x49 in suportados) lerPid(0x49, "pedal_cru") else lerPid(0x11, "pedal_cru")
        val cru = valores["pedal_cru"] ?: return
        if (antes == null && cru == 0.0) return
        val min = minOf(Prefs.pedalMin(app), cru.toFloat()); val max = maxOf(Prefs.pedalMax(app), cru.toFloat())
        Prefs.setPedal(app, min, max)
        val faixa = maxOf(max - min, 30f)
        guardar("pedal", ((cru - min) / faixa * 100).coerceIn(0.0, 100.0))
    }

    private fun lerPid(pid: Int, chave: String): Boolean {
        if (pid !in suportados) return false
        val r = enviar("01%02X".format(pid))
        if (respostaRuim(r)) return false
        val v = ObdElm.valorPid(pid, ObdElm.doMotor(ObdElm.mensagens(r))) ?: return false
        guardar(chave, v)
        return true
    }

    private fun guardar(chave: String, v: Double) {
        valores[chave] = v
        ultimoDado = System.currentTimeMillis()
        synchronized(historico) {
            val h = historico.getOrPut(chave) { ArrayDeque() }
            h.addLast(v.toFloat()); while (h.size > MAX_HIST) h.removeFirst()
        }
    }

    private fun lerSempre() {
        var volta = 0
        var ultimoLog = 0L
        rpmHora = System.currentTimeMillis()
        while (rodando && !caiu) {
            pedidos.poll()?.invoke()
            if (!carroResponde) {
                // Chave desligada: só a tensão, e tenta o carro de novo de tempos em tempos.
                lerTensao()
                if (volta % 5 == 0) {
                    val r = enviar("0100", 8000)
                    if (!respostaRuim(r)) { descobrirPids(r); carroResponde = true; estado = "Conectado ao carro"; rpmHora = System.currentTimeMillis() }
                }
                registrar()
                volta++; Thread.sleep(2000); continue
            }
            Vigia.iniciou()
            val rpmAntes = valores["rpm"]
            val antesHora = rpmHora
            val rpm = if (lerPid(0x0C, "rpm")) valores["rpm"] else null
            if (rpm != null) rpmHora = System.currentTimeMillis()
            lerPid(0x0D, "vel")
            // Carro parado com os avisos ligados: fica quase sempre na carroceria (portas, travas) e no motor
            // só lê rotação, velocidade e tensão; o resto (temperatura, turbo...) a cada 20 s.
            val rapido = carroceriaAtiva() && (valores["vel"] ?: 0.0) < 5
            val completa = !rapido || System.currentTimeMillis() - ultimaCompleta > 30_000
            if (completa) ultimaCompleta = System.currentTimeMillis()
            if (rapido) valores.remove("turbo_pico") else lerPressao()   // andando: toda volta (a temperatura/tensão vêm da carroceria)
            val parado = (rpm ?: 0.0) < 400
            if (parado || rapido || volta % 5 == 0) {
                // Motor parado: lê a tensão toda volta, para pegar a queda na hora da partida.
                val vAnt = valores["v"]
                val v = lerTensao()
                if (v != null && rpm != null && rpm < 50) Vigia.tensaoRepouso(v)
                Vigia.amostra(app, v, vAnt, rpm)
            }
            // Partida: rotação passou de parado para funcionando. Pega a menor tensão dos últimos 8 s.
            // (Se estava espiando a carroceria na hora da partida, não tem as tensões: não avalia.)
            if (rpm != null && rpm > 400 && (rpmAntes ?: 0.0) < 100 && System.currentTimeMillis() - antesHora < 10_000 &&
                System.currentTimeMillis() - espiadaFim > 8000) {
                val limite = System.currentTimeMillis() - 8000
                val minimo = synchronized(amostrasV) { amostrasV.filter { it.first >= limite }.minOfOrNull { it.second } }
                // Só vale se pegou a tensão caindo de verdade (abaixo do repouso). Se o menor valor já é o do
                // alternador (~14 V), a partida aconteceu entre duas leituras: não avalia.
                if (minimo != null && minimo < 12.3) Vigia.partida(app, minimo)
            }
            // Motor desligou (chave ainda ligada): confere se ficaram luzes acesas.
            if (rpm != null && rpm < 100 && (rpmAntes ?: 0.0) > 400) Vigia.motorDesligou(app)
            // Avisos do carro: espia a rede da carroceria de tempos em tempos (portas, setas, luzes).
            espiarSePrecisar(rpm)
            // A cada 2 minutos, procura códigos novos (gravados e pendentes).
            if (System.currentTimeMillis() - ultimaChecagem > (if (rapido) 600_000 else 120_000)) {
                ultimaChecagem = System.currentTimeMillis()
                try { Vigia.codigos(app, lerCodigosAgora(false)) } catch (_: Exception) {}
            }
            if (completa && (rapido || volta % 5 == 0)) {
                lerPid(0x05, "motor"); lerPid(0x0F, "adm"); lerPid(0x04, "carga")
                lerPedal(); lerPid(0x2F, "comb"); lerPid(0x10, "maf")
            }
            if (volta % 60 == 0) { lerPid(0x33, "baro"); lerStatus() }
            // Se a central parar de responder várias vezes, volta para o modo "chave desligada".
            if (System.currentTimeMillis() - rpmHora > 8000 && rpmHora != 0L) {
                carroResponde = false; estado = "O carro parou de responder"
                // Só é alarme se o alternador ainda estava carregando (motor ligado), não quando desligam a chave.
                val v = try { lerTensao() } catch (_: Exception) { null }
                if (v != null && v > 13.3) Vigia.perdeuCarro(app, valores["rpm"])
            }
            if (System.currentTimeMillis() - ultimoLog > 2000) { registrar(); ultimoLog = System.currentTimeMillis() }
            volta++
        }
    }

    // ================= Espiada na carroceria (alterna com o motor) =================
    @Volatile private var espiadaFim = 0L

    @Volatile private var ultimaCompleta = 0L
    private fun carroceriaAtiva() = Prefs.swcanProto(app).isNotEmpty() && Prefs.avisosCarro(app) && !escutando

    @Suppress("UNUSED_PARAMETER")
    private fun espiarSePrecisar(rpm: Double?) {
        if (!carroceriaAtiva()) return
        val proto = Prefs.swcanProto(app)
        val vel = valores["vel"] ?: 0.0
        // (intervalo no motor, tempo na carroceria)
        val ligado = (rpm ?: 0.0) > 400
        val offroad = System.currentTimeMillis() < offroadAte
        val pneusTela = System.currentTimeMillis() < pneusAte
        val foco = System.currentTimeMillis() < carroceriaAte
        val (cada, dur) = if (offroad) 0L to 2500L                // tela Offroad aberta: carroceria + inclinação
                          else if (foco) 0L to 45_000L            // perto do portão: só a carroceria (não perder a piscada do farol)
                          else if (pneusTela) 0L to 20_000L      // tela Pneus aberta: quase só a carroceria (a mensagem dos pneus é rara)
                          else if (vel < 5 && !ligado) 0L to 20_000L  // desligado: quase sempre na carroceria
                          else if (vel < 5) 0L to 7000L          // ligado parado: motor atualiza a cada ~8 s
                          else 4000L to 8000L                    // andando: rotação/velocidade vêm da carroceria também
        if (System.currentTimeMillis() - espiadaFim < cada) return
        try {
            pararPedido = false
            if (!trocarParaCarroceria(proto)) { ultimoErro = "não consegui trocar para a rede da carroceria"; return }
            for (c in listOf("ATS0", "ATCAF0", "ATCSM1")) enviar(c)
            monitorar(dur) { t, l -> Escuta.quadro(l)?.let { q ->
                Carroceria.aplicar(Carroceria.estado, q.first, q.second, t)
                // Rotação e velocidade também passam na carroceria: mantém os cards vivos durante a espiada
                val e = Carroceria.estado
                if (q.first == "10210040" || q.first == "102CA040") {
                    e.velCan?.let { valores["vel"] = it }; e.rpmCan?.let { valores["rpm"] = it }
                    ultimoDado = System.currentTimeMillis()
                }
                // Temperatura do motor, admissão e tensão também passam na carroceria (gravação de 14/12/2026)
                if (q.first == "102E0040") { e.motorCan?.let { valores["motor"] = it }; e.admCan?.let { valores["adm"] = it } }
                if (q.first == "10248040") e.tensaoCan?.let { valores["v"] = it }
            } }
            if (offroad) espiarInclinacao(2500)
        } finally {
            if (!caiu) {
                // Volta para a rede do motor. Se não responder, reinicia o adaptador.
                enviar("ATSP6"); enviar("ATS1"); enviar("ATCAF1")
                if (respostaRuim(enviar("010C", 4000))) restaurar()
            }
            espiadaFim = System.currentTimeMillis(); rpmHora = espiadaFim
        }
        Vigia.carroceria(app, Carroceria.estado, valores["vel"])
    }

    // ================= Inclinação (rede do motor, HS-CAN, só ouvindo) =================
    /** A tela Offroad renova isto enquanto está aberta. */
    @Volatile var offroadAte = 0L
    /** A tela Pneus renova isto enquanto está aberta: fica ouvindo a carroceria para não perder a mensagem dos pneus. */
    @Volatile var pneusAte = 0L
    /** Perto de um portão (PortaoGps): fica só na carroceria para não perder a piscada dupla do farol alto. */
    @Volatile var carroceriaAte = 0L

    /** Ouve a mensagem 1FC (acelerômetro do controle de estabilidade) com filtro no adaptador. */
    private fun espiarInclinacao(dur: Long) {
        try {
            if (!trocarParaCarroceria("31")) return
            for (c in listOf("ATS0", "ATCAF0", "ATCSM1", "STFCP")) enviar(c)
            if (!enviar("STFAP 1FC,7FF").uppercase().contains("OK")) return
            comFiltro = true
            monitorar(dur) { _, l -> Escuta.quadro(l)?.let { q -> if (q.first == "1FC") Offroad.aplicar(q.second) } }
        } finally {
            comFiltro = false
            if (!caiu) try { enviar("STFCP") } catch (_: Exception) {}
        }
    }

    // ================= Modo escuta (rede da carroceria, SW-CAN/GMLAN) =================
    // SÓ ESCUTA: monitor silencioso (ATCSM1), o adaptador não confirma nem manda nada na rede.
    @Volatile var escutando = false; private set
    @Volatile private var pararPedido = false
    @Volatile private var monitorAtivo = false
    private val marcas = LinkedBlockingQueue<String>()
    @Volatile var qtdQuadros = 0L; private set
    @Volatile var arquivoEscuta: File? = null; private set
    class InfoId { @Volatile var dados = ""; @Volatile var quadros = 0; @Volatile var mudancas = 0; @Volatile var mudouHora = 0L }
    val ids = ConcurrentHashMap<String, InfoId>()

    fun marcar(texto: String) { marcas.offer(texto) }
    fun pararEscuta() { pararPedido = true }

    /** IDs que mudaram há pouco e que não ficam mudando o tempo todo (bons candidatos para porta, luz...). */
    fun mudaramAgora(ms: Long = 2000): List<Pair<String, InfoId>> {
        val agora = System.currentTimeMillis()
        return ids.entries.filter { agora - it.value.mudouHora < ms && it.value.mudancas * 3 < it.value.quadros + 3 }
            .sortedByDescending { it.value.mudouHora }.map { it.key to it.value }
    }

    /** Roda uma tarefa na thread do OBD e espera o resultado (usado pelo acesso do PC). */
    private fun <T> naThread(tempoMs: Long, f: () -> T): T {
        if (!conectado) throw Exception("o adaptador não está conectado")
        val fim = CountDownLatch(1)
        var res: Any? = null; var erro: Exception? = null
        pedidos.offer { try { res = f() } catch (e: Exception) { erro = e } finally { fim.countDown() } }
        if (!fim.await(tempoMs, TimeUnit.MILLISECONDS)) throw Exception("tempo esgotado")
        erro?.let { throw it }
        @Suppress("UNCHECKED_CAST") return res as T
    }

    /** Comandos vindos do PC, separados por ";". Só os da lista de leitura (Escuta.permitido). */
    fun comando(cmds: String): String {
        if (escutando) throw Exception("o modo escuta está ligado")
        val lista = cmds.split(';').map { it.trim() }.filter { it.isNotEmpty() }
        lista.firstOrNull { !Escuta.permitido(it) }?.let { throw Exception("comando não permitido: $it") }
        return naThread(90_000) {
            val s = StringBuilder()
            try { for (c in lista) s.append("> ").append(c).append('\n').append(enviar(c, 8000)).append('\n') }
            finally { if (lista.any { Escuta.mudaAdaptador(it) }) restaurar() }
            s.toString()
        }
    }

    /** Escuta pelo PC: liga o protocolo [proto], ouve [segundos] e devolve o que passou na rede. */
    fun escutaRemota(proto: String, segundos: Int): String {
        if (escutando) throw Exception("o modo escuta já está ligado")
        if (!Escuta.permitido("STP$proto")) throw Exception("protocolo inválido")
        val s = segundos.coerceIn(1, 120)
        return naThread(s * 1000L + 60_000) {
            val saida = StringBuilder()
            escutando = true; pararPedido = false
            try {
                saida.append(prepararEscuta(proto))
                val inicio = System.currentTimeMillis()
                monitorar(s * 1000L) { t, l -> if (saida.length < 400_000) saida.append(t - inicio).append('\t').append(l).append('\n') }
            } finally { escutando = false; restaurar() }
            saida.toString()
        }
    }

    /** Testa os protocolos candidatos da SW-CAN e diz em qual passam mensagens. Resposta na thread principal. */
    fun descobrirRede(progresso: (String) -> Unit, fim: (String?, String) -> Unit) {
        val principal = Handler(Looper.getMainLooper())
        if (!conectado) { fim(null, "O adaptador não está conectado. Ligue a chave e espere o 🟢."); return }
        pedidos.offer {
            val rel = StringBuilder()
            var melhor: String? = null; var maior = 0
            escutando = true; pararPedido = false
            try {
                rel.append("Adaptador: ").append(enviar("STI").ifBlank { "?" }).append(" / ").append(enviar("STDI").ifBlank { "?" }).append('\n')
                for (p in Escuta.CANDIDATOS) {
                    if (pararPedido) break
                    principal.post { progresso("Testando o protocolo $p…") }
                    val r = enviar("STP $p")
                    if (!r.uppercase().contains("OK")) { rel.append("STP $p: não aceito ($r)\n"); continue }
                    val nome = enviar("STPRS")
                    prepararEscuta(null)
                    var n = 0; val vistos = HashSet<String>()
                    monitorar(5000L) { _, l -> Escuta.quadro(l)?.let { n++; vistos += it.first } }
                    rel.append("STP $p ($nome): $n mensagens, ${vistos.size} IDs\n")
                    if (n > maior) { maior = n; melhor = p }
                }
            } catch (e: Exception) {
                rel.append("Erro: ${e.message}\n")
            } finally {
                escutando = false
                try { restaurar() } catch (_: Exception) {}
            }
            try { File(File(app.getExternalFilesDir(null), "obd").apply { mkdirs() }, "rede-carroceria.txt").writeText(rel.toString()) } catch (_: Exception) {}
            val m = melhor
            principal.post { fim(m, rel.toString()) }
        }
    }

    /** Gravação guiada: ouve a rede [proto] até pararEscuta(), gravando tudo e as marcas num arquivo. */
    fun iniciarEscuta(proto: String, fim: (String) -> Unit) {
        val principal = Handler(Looper.getMainLooper())
        if (escutando) return
        ids.clear(); qtdQuadros = 0; marcas.clear(); pararPedido = false
        escutando = true
        estado = "🎧 Esperando o adaptador para escutar…"
        pedidos.offer {
            var msg: String
            val pasta = File(app.getExternalFilesDir(null), "obd").apply { mkdirs() }
            val f = File(pasta, "escuta-" + SimpleDateFormat("yyyy-MM-dd-HHmmss", Locale.US).format(Date()) + ".txt")
            arquivoEscuta = f
            try {
                f.bufferedWriter().use { w ->
                    w.write("# Central S10 - modo escuta (só ouvindo). Protocolo STP $proto\n")
                    w.write("# " + prepararEscuta(proto).replace("\n", " | ") + "\n")
                    val inicio = System.currentTimeMillis()
                    monitorar(null) { t, l ->
                        w.write("${t - inicio}\t$l\n")
                        val q = Escuta.quadro(l) ?: return@monitorar
                        qtdQuadros++
                        val info = ids.getOrPut(q.first) { InfoId() }
                        info.quadros++
                        if (info.dados != q.second) {
                            if (info.dados.isNotEmpty()) { info.mudancas++; info.mudouHora = t }
                            info.dados = q.second
                        }
                    }
                }
                msg = "Gravado: ${f.name} ($qtdQuadros mensagens, ${ids.size} IDs)"
            } catch (e: Exception) {
                msg = "Parou: ${e.message}"
            } finally {
                escutando = false
                try { restaurar() } catch (_: Exception) {}
            }
            val m = msg
            principal.post { fim(m) }
        }
    }

    // Candidatos a aceleração/inclinação, velocidade das rodas e volante (controle de estabilidade).
    @Volatile private var comFiltro = false
    private val REDE_MOTOR_IDS = listOf("0C1", "0C5", "0F1", "1C3", "1C4", "1C6", "1C7", "1C8", "1CC", "1CE",
        "1E5", "1E9", "1F5", "1FC", "214", "2F9", "34A", "348")

    /** Ajusta o adaptador para mostrar as mensagens cruas, em silêncio. */
    private fun prepararEscuta(proto: String?): String {
        val s = StringBuilder()
        if (proto != null) s.append("STP ").append(proto).append(": ").append(if (trocarParaCarroceria(proto)) "OK" else "FALHOU").append('\n')
        try { gatt?.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH) } catch (_: Exception) {}
        for (c in listOf("ATE0", "ATCSM1", "ATH1", "ATS0", "ATD0", "ATCAF0")) enviar(c)
        if (proto == "31") {
            // Rede do motor tem tráfego demais para o Bluetooth: o próprio adaptador deixa passar só estes IDs.
            enviar("STFCP"); comFiltro = true
            val ok = REDE_MOTOR_IDS.count { enviar("STFAP $it,7FF").uppercase().contains("OK") }
            s.append("Filtro: ").append(ok).append('/').append(REDE_MOTOR_IDS.size).append(" IDs\n")
        }
        s.append("MTU: ").append(mtuAtual).append('\n')
        s.append("Protocolo: ").append(enviar("STPRS")).append('\n')
        estado = "🎧 Modo escuta (só ouvindo a rede da carroceria)"
        return s.toString()
    }

    /** Liga o monitor e entrega cada linha. Para em [duracaoMs] ou quando pedirem (pararEscuta). */
    private fun monitorar(duracaoMs: Long?, linha: (Long, String) -> Unit) {
        var comando = if (comFiltro) "STM" else "STMA"
        var reinicios = 0
        synchronized(trava) { buffer.setLength(0) }
        escrever("$comando\r"); monitorAtivo = true
        val inicio = System.currentTimeMillis()
        var resto = ""
        var vistas = 0
        var ultimoDado = System.currentTimeMillis()
        try {
            while (!pararPedido && rodando && (duracaoMs == null || System.currentTimeMillis() - inicio < duracaoMs)) {
                if (caiu) throw Exception("o adaptador desconectou")
                val pedaco = synchronized(trava) {
                    if (buffer.isEmpty()) trava.wait(200)
                    val t = buffer.toString(); buffer.setLength(0); t
                }
                val agora = System.currentTimeMillis()
                while (true) { val m = marcas.poll() ?: break; linha(agora, "## $m") }
                if (pedaco.isNotEmpty()) ultimoDado = agora
                else if (agora - ultimoDado > 4000) {
                    // Travou sem avisar (Bluetooth entupido): para e liga o monitor de novo.
                    if (++reinicios > 50) { linha(agora, "## monitor parou muitas vezes"); break }
                    linha(agora, "## monitor travado, religando")
                    try { escrever("x"); esperarPrompt(3000) } catch (_: Exception) {}
                    synchronized(trava) { buffer.setLength(0) }
                    resto = ""; escrever("$comando\r"); ultimoDado = System.currentTimeMillis()
                }
                if (pedaco.isEmpty()) continue
                val partes = (resto + pedaco).split('\r', '\n')
                resto = partes.last()
                for (p in partes.dropLast(1)) {
                    val l = p.trim().trimStart('>')
                    if (l.isEmpty()) continue
                    if (Escuta.quadro(l) != null) vistas++
                    linha(agora, l)
                    // STMA desconhecido: usa o ATMA do ELM.
                    if (l == "?" && vistas == 0 && comando.startsWith("STM")) comando = "ATMA"
                }
                if (resto.contains('>')) {
                    // O monitor parou sozinho (buffer cheio ou comando recusado): liga de novo.
                    monitorAtivo = false; resto = ""
                    if (++reinicios > 50) { linha(agora, "## monitor parou muitas vezes"); break }
                    synchronized(trava) { buffer.setLength(0) }
                    escrever("$comando\r"); monitorAtivo = true
                }
            }
        } finally {
            if (monitorAtivo && !caiu) {
                // Qualquer tecla para o monitor (sem "\r", que repetiria o último comando).
                // Não joga fora o que ainda estava chegando: uma porta fechando pode estar ali.
                try {
                    escrever("x")
                    val sobra = resto + esperarPrompt(10_000)
                    val agora = System.currentTimeMillis()
                    for (p in sobra.split('\r', '\n')) { val l = p.trim().trimStart('>'); if (l.isNotEmpty()) linha(agora, l) }
                } catch (_: Exception) {}
                monitorAtivo = false
                esvaziar()
            }
        }
    }

    /** Espera o adaptador ficar quieto (sem mandar nada por meio segundo) e limpa o que sobrou. */
    private fun esvaziar() {
        val limite = System.currentTimeMillis() + 8000
        while (System.currentTimeMillis() < limite) {
            val tinha = synchronized(trava) { val n = buffer.length; buffer.setLength(0); n }
            Thread.sleep(500)
            if (tinha == 0 && synchronized(trava) { buffer.isEmpty() }) break
        }
    }

    /** Volta o adaptador ao normal (rede do motor) depois da escuta. */
    private fun restaurar() {
        comFiltro = false; try { enviar("STFCP") } catch (_: Exception) {}
        iniciarElm()
        rpmHora = System.currentTimeMillis()
    }

    // ================= Registro em arquivo (para investigar o painel apagando) =================
    private val fmtDia = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val fmtHora = SimpleDateFormat("HH:mm:ss", Locale.US)

    private fun registrar() {
        try {
            val pasta = File(app.getExternalFilesDir(null), "obd").apply { mkdirs() }
            val agora = Date()
            val f = File(pasta, "obd-${fmtDia.format(agora)}.csv")
            val novo = !f.exists()
            f.appendText(buildString {
                if (novo) append("hora,tensao_v,rpm,vel_kmh,motor_c,admissao_c,turbo_bar,carga_pct,carro_responde\n")
                fun v(k: String) = valores[k]?.let { "%.1f".format(Locale.US, it) } ?: ""
                append("${fmtHora.format(agora)},${v("v")},${v("rpm")},${v("vel")},${v("motor")},${v("adm")},${v("turbo")},${v("carga")},${if (carroResponde) 1 else 0}\n")
            })
            // Guarda só os últimos 30 dias.
            pasta.listFiles()?.sortedBy { it.name }?.dropLast(30)?.forEach { it.delete() }
        } catch (_: Exception) {}
    }
}
