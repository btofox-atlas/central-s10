package com.centrals10.app

import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelUuid
import android.util.Log
import org.json.JSONObject
import java.util.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Elo Bluetooth (BLE) entre celular e rádio: reserva do Wi-Fi (v0.74).
 * Mesmo protocolo da porta 47820: uma linha JSON de pedido, uma linha JSON de resposta.
 * O texto vai em pedaços do tamanho do MTU; "\n" marca o fim.
 * Rádio = servidor GATT que se anuncia sempre (EloRadio). Celular = cliente que procura e conecta (EloCelular).
 * Testado na 0.73 (BtTeste): os dois sentidos funcionam junto com o vLinker conectado.
 */
object Elo {
    val SERVICO: UUID = UUID.fromString("6c0f1a10-5310-4c1e-9a77-c3a7a10b5310")
    val CARAC: UUID = UUID.fromString("6c0f1a11-5310-4c1e-9a77-c3a7a10b5310")
    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    const val TAG = "CentralS10"

    /** Junta bytes até o "\n" (por bytes, para não quebrar acentos entre pedaços). Devolve as linhas completas. */
    fun juntar(buf: java.io.ByteArrayOutputStream, v: ByteArray?, limite: Int = 64_000): List<String> {
        if (v != null) buf.write(v)
        if (buf.size() > limite) { buf.reset(); return emptyList() }
        val b = buf.toByteArray()
        val linhas = mutableListOf<String>()
        var ini = 0
        for (i in b.indices) if (b[i] == '\n'.code.toByte()) { linhas.add(String(b, ini, i - ini, Charsets.UTF_8)); ini = i + 1 }
        if (ini > 0) { buf.reset(); buf.write(b, ini, b.size - ini) }
        return linhas
    }

    fun pedacos(texto: String, tam: Int): List<ByteArray> {
        val b = (texto + "\n").toByteArray(Charsets.UTF_8)
        val t = tam.coerceAtLeast(20)
        return (b.indices step t).map { b.copyOfRange(it, minOf(b.size, it + t)) }
    }
}

/** Rádio: servidor GATT sempre anunciando; cada linha recebida vai para [processar] e a resposta volta por notificação. */
@SuppressLint("MissingPermission")
object EloRadio {
    private var app: Context? = null
    private var processar: ((JSONObject) -> JSONObject)? = null
    private lateinit var fio: Handler
    private var servidor: BluetoothGattServer? = null
    private var carac: BluetoothGattCharacteristic? = null
    private var anuncio: AdvertiseCallback? = null
    @Volatile private var anunciando = false
    private val buffers = HashMap<String, java.io.ByteArrayOutputStream>()
    private val mtus = HashMap<String, Int>()
    private val filas = HashMap<String, ArrayDeque<ByteArray>>()
    private val enviando = HashSet<String>()
    @Volatile var conectados = 0; private set
    @Volatile var ultimoPedido = 0L; private set

    fun iniciar(c: Context, proc: (JSONObject) -> JSONObject) {
        if (app != null) return
        app = c.applicationContext
        processar = proc
        fio = Handler(HandlerThread("elo-radio").apply { start() }.looper)
        fio.post(vigia)
    }

    /** Confere a cada 30 s: Bluetooth ligado e anunciando; se o Bluetooth foi desligado/religado, monta de novo. */
    private val vigia = object : Runnable {
        override fun run() {
            try {
                val c = app ?: return
                val bm = c.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
                val ad = bm.adapter
                if (ad == null || !ad.isEnabled) { desmontar(ad) }
                else if (!anunciando) montar(c, bm)
            } catch (e: Exception) { Log.w(Elo.TAG, "Elo rádio: $e") }
            fio.postDelayed(this, 30_000L)
        }
    }

    private fun desmontar(ad: BluetoothAdapter?) {
        try { anuncio?.let { ad?.bluetoothLeAdvertiser?.stopAdvertising(it) } } catch (_: Exception) { }
        try { servidor?.close() } catch (_: Exception) { }
        servidor = null; anuncio = null; anunciando = false; conectados = 0
        synchronized(this) { buffers.clear(); filas.clear(); enviando.clear(); mtus.clear() }
    }

    private fun montar(c: Context, bm: BluetoothManager) {
        desmontar(bm.adapter)
        val adv = bm.adapter.bluetoothLeAdvertiser ?: return
        val ch = BluetoothGattCharacteristic(Elo.CARAC,
            BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            BluetoothGattCharacteristic.PERMISSION_WRITE)
        ch.addDescriptor(BluetoothGattDescriptor(Elo.CCCD, BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE))
        carac = ch
        val srv = bm.openGattServer(c, retorno) ?: return
        servidor = srv
        srv.addService(BluetoothGattService(Elo.SERVICO, BluetoothGattService.SERVICE_TYPE_PRIMARY).apply { addCharacteristic(ch) })
        val cb = object : AdvertiseCallback() {
            override fun onStartSuccess(s: AdvertiseSettings) { anunciando = true }
            override fun onStartFailure(erro: Int) { anunciando = false; Log.w(Elo.TAG, "Elo rádio: anúncio falhou $erro") }
        }
        anuncio = cb
        fio.postDelayed({
            try {
                adv.startAdvertising(
                    AdvertiseSettings.Builder().setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED)
                        .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM).setConnectable(true).setTimeout(0).build(),
                    AdvertiseData.Builder().setIncludeDeviceName(false).addServiceUuid(ParcelUuid(Elo.SERVICO)).build(), cb)
            } catch (e: Exception) { Log.w(Elo.TAG, "Elo rádio: $e") }
        }, 500)
    }

    private val retorno = object : BluetoothGattServerCallback() {
        override fun onConnectionStateChange(d: BluetoothDevice, status: Int, novo: Int) {
            synchronized(this@EloRadio) {
                if (novo == BluetoothProfile.STATE_CONNECTED) conectados++
                else { conectados = (conectados - 1).coerceAtLeast(0); buffers.remove(d.address); filas.remove(d.address); enviando.remove(d.address); mtus.remove(d.address) }
            }
        }
        override fun onMtuChanged(d: BluetoothDevice, mtu: Int) { synchronized(this@EloRadio) { mtus[d.address] = mtu } }
        override fun onDescriptorWriteRequest(d: BluetoothDevice, id: Int, desc: BluetoothGattDescriptor, prep: Boolean,
                                              resp: Boolean, off: Int, v: ByteArray?) {
            if (resp) servidor?.sendResponse(d, id, BluetoothGatt.GATT_SUCCESS, 0, null)
        }
        override fun onCharacteristicWriteRequest(d: BluetoothDevice, id: Int, ch: BluetoothGattCharacteristic, prep: Boolean,
                                                  resp: Boolean, off: Int, v: ByteArray?) {
            if (resp) servidor?.sendResponse(d, id, BluetoothGatt.GATT_SUCCESS, 0, null)
            val linhas = synchronized(this@EloRadio) {
                Elo.juntar(buffers.getOrPut(d.address) { java.io.ByteArrayOutputStream() }, v)
            }
            for (l in linhas) fio.post { atender(d, l) }
        }
        override fun onNotificationSent(d: BluetoothDevice, status: Int) { fio.post { proximo(d) } }
    }

    private fun atender(d: BluetoothDevice, linha: String) {
        ultimoPedido = System.currentTimeMillis()
        val r = try { processar?.invoke(JSONObject(linha)) ?: JSONObject().put("ok", false) }
            catch (e: Exception) { JSONObject().put("ok", false).put("erro", e.toString()) }
        val tam = synchronized(this) { (mtus[d.address] ?: 23) - 3 }
        synchronized(this) {
            filas.getOrPut(d.address) { ArrayDeque() }.addAll(Elo.pedacos(r.toString(), tam))
            if (d.address in enviando) return
            enviando.add(d.address)
        }
        proximo(d)
    }

    @Suppress("DEPRECATION")
    private fun proximo(d: BluetoothDevice) {
        val p = synchronized(this) {
            val f = filas[d.address]
            val x = f?.pollFirst()
            if (x == null) enviando.remove(d.address)
            x
        } ?: return
        val ch = carac ?: return
        ch.value = p
        val ok = try { servidor?.notifyCharacteristicChanged(d, ch, false) ?: false } catch (_: Exception) { false }
        if (!ok) synchronized(this) { filas.remove(d.address); enviando.remove(d.address) }
    }
}

/** Celular: procura o rádio pelo Bluetooth, conecta e faz pedidos (um por vez). */
@SuppressLint("MissingPermission")
object EloCelular {
    private var gatt: BluetoothGatt? = null
    private var carac: BluetoothGattCharacteristic? = null
    @Volatile private var pronto: CountDownLatch? = null
    @Volatile private var escrita: CountDownLatch? = null
    @Volatile private var resposta: CountDownLatch? = null
    @Volatile private var linhaResp: String? = null
    private val buffer = java.io.ByteArrayOutputStream()
    @Volatile private var mtu = 23
    @Volatile var conectado = false; private set
    private val trava = Any()

    private fun temPermissao(c: Context) = Build.VERSION.SDK_INT < 31 ||
        listOf("android.permission.BLUETOOTH_SCAN", "android.permission.BLUETOOTH_CONNECT")
            .all { c.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    /** Aparelhos Bluetooth de OUTRO rádio (ex.: a central da TR4): nunca conectar de novo neste processo. */
    private val evitados = java.util.Collections.synchronizedSet(HashSet<String>())

    /**
     * Pedido pelo Bluetooth. Bloqueia (não chamar na tela). Devolve null se não deu.
     * Só fala com o rádio deste celular: ao conectar, um "ping" confere o carro e o número do rádio (Vinculo);
     * se for outro, desconecta, marca o aparelho e procura de novo (17/12/2026).
     */
    fun pedir(c: Context, msg: JSONObject, tempoMs: Long = 5000): JSONObject? = synchronized(trava) {
        if (!temPermissao(c)) return null
        if (!conectado) {
            var ok = false
            for (tentativa in 0 until 3) {
                if (!conectar(c)) return null
                val p = trocar(Vinculo.marcar(c, JSONObject().put("tipo", "ping")), 4000)
                if (p != null && Vinculo.ehMeu(c, p)) { Vinculo.aprender(c, p); ok = true; break }
                // Só evita o aparelho se ele RESPONDEU e é de outro carro. Ping sem resposta (Bluetooth falhou) não conta:
                // antes, uma falha marcava o próprio rádio e o celular nunca mais falava com ele (18/12/2026: destinos não chegavam).
                if (p != null && Vinculo.deOutro(c, p)) gatt?.device?.address?.let { evitados.add(it) }
                fechar()
            }
            if (!ok) return null
        }
        val r = trocar(Vinculo.marcar(c, JSONObject(msg.toString())), tempoMs) ?: return null
        if (!Vinculo.ehMeu(c, r)) { if (Vinculo.deOutro(c, r)) gatt?.device?.address?.let { evitados.add(it) }; fechar(); return null }
        return r
    }

    private fun trocar(msg: JSONObject, tempoMs: Long): JSONObject? {
        val g = gatt ?: return null
        val ch = carac ?: return null
        val fim = CountDownLatch(1)
        synchronized(buffer) { buffer.reset(); linhaResp = null; resposta = fim }
        for (p in Elo.pedacos(msg.toString(), mtu - 3)) {
            val e = CountDownLatch(1); escrita = e
            @Suppress("DEPRECATION")
            ch.value = p
            ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            @Suppress("DEPRECATION")
            if (!g.writeCharacteristic(ch) || !e.await(2000, TimeUnit.MILLISECONDS)) { fechar(); return null }
        }
        // Espera a resposta; enquanto chegam pedaços (playlist grande), o prazo vai sendo estendido.
        var limite = System.currentTimeMillis() + tempoMs
        var tamAntes = 0
        while (!fim.await(400, TimeUnit.MILLISECONDS)) {
            val agora = System.currentTimeMillis()
            val tam = synchronized(buffer) { buffer.size() }
            if (tam != tamAntes) { tamAntes = tam; limite = maxOf(limite, agora + 3000) }
            if (agora > limite || !conectado) { fechar(); return null }
        }
        return try { JSONObject(linhaResp ?: return null) } catch (_: Exception) { null }
    }

    private fun conectar(c: Context): Boolean {
        fechar()
        val ad = (c.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter ?: return false
        if (!ad.isEnabled) return false
        val sc = ad.bluetoothLeScanner ?: return false
        var achado: BluetoothDevice? = null
        val achou = CountDownLatch(1)
        val cb = object : ScanCallback() {
            override fun onScanResult(t: Int, r: ScanResult) {
                if (achado == null && r.device.address !in evitados) { achado = r.device; achou.countDown() }
            }
            override fun onScanFailed(e: Int) { achou.countDown() }
        }
        try {
            sc.startScan(listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(Elo.SERVICO)).build()),
                ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb)
            achou.await(6000, TimeUnit.MILLISECONDS)
        } catch (_: Exception) { } finally { try { sc.stopScan(cb) } catch (_: Exception) { } }
        val d = achado ?: return false
        val p = CountDownLatch(1); pronto = p
        gatt = d.connectGatt(c, false, retorno, BluetoothDevice.TRANSPORT_LE)
        if (!p.await(8000, TimeUnit.MILLISECONDS) || carac == null) { fechar(); return false }
        conectado = true
        return true
    }

    fun fechar() {
        conectado = false
        try { gatt?.close() } catch (_: Exception) { }
        gatt = null; carac = null; mtu = 23
        pronto?.countDown(); escrita?.countDown(); resposta?.countDown()
    }

    private val retorno = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, novo: Int) {
            if (novo == BluetoothProfile.STATE_CONNECTED) { if (!g.requestMtu(247)) g.discoverServices() }
            else { conectado = false; carac = null; pronto?.countDown(); escrita?.countDown(); resposta?.countDown() }
        }
        override fun onMtuChanged(g: BluetoothGatt, m: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) mtu = m
            try { g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH) } catch (_: Exception) { }
            g.discoverServices()
        }
        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val ch = g.getService(Elo.SERVICO)?.getCharacteristic(Elo.CARAC)
            if (ch == null) { pronto?.countDown(); return }
            g.setCharacteristicNotification(ch, true)
            val desc = ch.getDescriptor(Elo.CCCD)
            @Suppress("DEPRECATION")
            desc.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            @Suppress("DEPRECATION")
            if (!g.writeDescriptor(desc)) pronto?.countDown()
            carac = ch
        }
        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) { pronto?.countDown() }
        override fun onCharacteristicWrite(g: BluetoothGatt, ch: BluetoothGattCharacteristic, status: Int) { escrita?.countDown() }
        @Deprecated("API antiga")
        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            chegou(ch.value)
        }
        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic, v: ByteArray) { chegou(v) }
    }

    private fun chegou(v: ByteArray?) {
        synchronized(buffer) {
            val l = Elo.juntar(buffer, v, 2_000_000).firstOrNull() ?: return
            linhaResp = l; buffer.reset(); resposta?.countDown()
        }
    }
}
