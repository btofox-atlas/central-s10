package com.centrals10.app

import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

/**
 * TESTE (v0.73): dá para o celular e o rádio conversarem por Bluetooth (BLE), sem Wi-Fi?
 * Os dois aparelhos fazem os dois papéis ao mesmo tempo, cada um com o seu código de serviço:
 *  - "anuncia": anuncia o próprio serviço e responde "pong" a quem escrever nele (servidor GATT);
 *  - "procura": procura o serviço do outro, conecta, escreve "ping" e espera o "pong".
 * Caminho A = rádio anuncia / celular procura. Caminho B = celular anuncia / rádio procura.
 * Só troca textos de teste entre os dois aparelhos; não mexe no vLinker nem no carro.
 * Registro em files/obd/bt-teste.txt (no rádio, o PC lê por /arquivo?n=bt-teste.txt).
 */
@SuppressLint("MissingPermission")
object BtTeste {
    val SERV_RADIO: UUID = UUID.fromString("6c0f1a00-5310-4c1e-9a77-c3a7a10b5310")
    val SERV_CEL: UUID = UUID.fromString("6c0f1a01-5310-4c1e-9a77-c3a7a10b5310")
    val CARAC: UUID = UUID.fromString("6c0f1a02-5310-4c1e-9a77-c3a7a10b5310")
    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    @Volatile var rodando = false; private set
    private val linhas = mutableListOf<String>()
    private val h = Handler(Looper.getMainLooper())
    private var servidor: BluetoothGattServer? = null
    private var anuncio: AdvertiseCallback? = null
    private var busca: ScanCallback? = null
    private var gatt: BluetoothGatt? = null
    private var arquivo: File? = null
    var aoMudar: ((String) -> Unit)? = null

    fun texto(): String = synchronized(linhas) { linhas.joinToString("\n") }

    private fun log(t: String) {
        val l = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date()) + "  " + t
        synchronized(linhas) { linhas.add(l) }
        try { arquivo?.appendText(l + "\n") } catch (_: Exception) { }
        val txt = texto()
        h.post { aoMudar?.invoke(txt) }
    }

    /** Liga o teste por [segundos]. souRadio escolhe qual serviço anuncia e qual procura. */
    fun iniciar(c: Context, souRadio: Boolean, segundos: Int = 90) {
        val app = c.applicationContext
        h.post {
            parar(app, "reiniciado")
            synchronized(linhas) { linhas.clear() }
            arquivo = File(File(app.getExternalFilesDir(null), "obd").apply { mkdirs() }, "bt-teste.txt").apply { writeText("") }
            rodando = true
            val bm = app.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
            val ad = bm.adapter
            log("Teste Bluetooth (${if (souRadio) "rádio" else "celular"}) v${BuildConfig.VERSION_NAME}, Android ${android.os.Build.VERSION.SDK_INT}")
            if (ad == null) { log("ERRO: aparelho sem Bluetooth"); rodando = false; return@post }
            if (!ad.isEnabled) { log("Bluetooth desligado: ligando"); try { @Suppress("DEPRECATION") ad.enable() } catch (e: Exception) { log("não ligou: $e") } }
            log("nome=${ad.name}  anúncio suportado=${ad.isMultipleAdvertisementSupported}  anunciador=${ad.bluetoothLeAdvertiser != null}")
            h.postDelayed({ anunciar(app, bm, if (souRadio) SERV_RADIO else SERV_CEL) }, 1500)
            h.postDelayed({ procurar(app, ad, if (souRadio) SERV_CEL else SERV_RADIO) }, 2500)
            h.postDelayed({ parar(app, "tempo acabou") }, segundos * 1000L)
        }
    }

    fun parar(c: Context, motivo: String) {
        if (!rodando) return
        rodando = false
        val ad = (c.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        try { anuncio?.let { ad?.bluetoothLeAdvertiser?.stopAdvertising(it) } } catch (_: Exception) { }
        try { busca?.let { ad?.bluetoothLeScanner?.stopScan(it) } } catch (_: Exception) { }
        try { gatt?.close() } catch (_: Exception) { }
        try { servidor?.close() } catch (_: Exception) { }
        anuncio = null; busca = null; gatt = null; servidor = null
        log("Fim do teste ($motivo).")
    }

    // ---------- papel "anuncia" (servidor GATT) ----------
    private fun anunciar(c: Context, bm: BluetoothManager, serv: UUID) {
        if (!rodando) return
        val adv = bm.adapter.bluetoothLeAdvertiser
        if (adv == null) { log("ANUNCIAR: este aparelho NÃO consegue anunciar (sem anunciador BLE)"); return }
        val car = BluetoothGattCharacteristic(CARAC,
            BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_WRITE or BluetoothGattCharacteristic.PERMISSION_READ)
        car.addDescriptor(BluetoothGattDescriptor(CCCD, BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE))
        val s = BluetoothGattService(serv, BluetoothGattService.SERVICE_TYPE_PRIMARY).apply { addCharacteristic(car) }
        var srv: BluetoothGattServer? = null
        srv = try {
            bm.openGattServer(c, object : BluetoothGattServerCallback() {
                override fun onConnectionStateChange(d: BluetoothDevice, status: Int, novo: Int) {
                    log("ANUNCIAR: ${if (novo == BluetoothProfile.STATE_CONNECTED) "conectou" else "desconectou"} ${d.address} (status $status)")
                }
                override fun onCharacteristicWriteRequest(d: BluetoothDevice, id: Int, ch: BluetoothGattCharacteristic, prep: Boolean,
                                                          resp: Boolean, off: Int, v: ByteArray?) {
                    if (resp) srv?.sendResponse(d, id, BluetoothGatt.GATT_SUCCESS, 0, null)
                    val t = v?.toString(Charsets.UTF_8) ?: ""
                    log("ANUNCIAR: ✓ recebeu \"$t\" pelo Bluetooth")
                    @Suppress("DEPRECATION")
                    ch.value = "pong $t".toByteArray()
                    @Suppress("DEPRECATION")
                    try { srv?.notifyCharacteristicChanged(d, ch, false) } catch (e: Exception) { log("ANUNCIAR: erro ao responder: $e") }
                }
                override fun onCharacteristicReadRequest(d: BluetoothDevice, id: Int, off: Int, ch: BluetoothGattCharacteristic) {
                    srv?.sendResponse(d, id, BluetoothGatt.GATT_SUCCESS, 0, "ok".toByteArray())
                }
                override fun onDescriptorWriteRequest(d: BluetoothDevice, id: Int, desc: BluetoothGattDescriptor, prep: Boolean,
                                                      resp: Boolean, off: Int, v: ByteArray?) {
                    if (resp) srv?.sendResponse(d, id, BluetoothGatt.GATT_SUCCESS, 0, null)
                }
                override fun onServiceAdded(status: Int, service: BluetoothGattService) {
                    log("ANUNCIAR: serviço criado (status $status)")
                }
            })
        } catch (e: Exception) { log("ANUNCIAR: não abriu o servidor: $e"); null }
        if (srv == null) { log("ANUNCIAR: servidor GATT não disponível"); return }
        servidor = srv
        srv.addService(s)
        val cb = object : AdvertiseCallback() {
            override fun onStartSuccess(st: AdvertiseSettings) { log("ANUNCIAR: anunciando ✓") }
            override fun onStartFailure(erro: Int) { log("ANUNCIAR: falhou ao anunciar (erro $erro)") }
        }
        anuncio = cb
        h.postDelayed({
            if (!rodando) return@postDelayed
            try {
                adv.startAdvertising(
                    AdvertiseSettings.Builder().setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                        .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH).setConnectable(true).setTimeout(0).build(),
                    AdvertiseData.Builder().setIncludeDeviceName(false).addServiceUuid(ParcelUuid(serv)).build(), cb)
            } catch (e: Exception) { log("ANUNCIAR: erro $e") }
        }, 500)
    }

    // ---------- papel "procura" (cliente GATT) ----------
    private fun procurar(c: Context, ad: BluetoothAdapter, serv: UUID) {
        if (!rodando) return
        val sc = ad.bluetoothLeScanner
        if (sc == null) { log("PROCURAR: sem leitor BLE"); return }
        log("PROCURAR: procurando o outro aparelho…")
        val cb = object : ScanCallback() {
            override fun onScanResult(tipo: Int, r: ScanResult) {
                if (busca == null) return
                try { sc.stopScan(this) } catch (_: Exception) { }
                busca = null
                log("PROCURAR: ✓ achou ${r.device.address} (${r.rssi} dBm)")
                conectar(c, r.device, serv)
            }
            override fun onScanFailed(erro: Int) { log("PROCURAR: falhou ao procurar (erro $erro)") }
        }
        busca = cb
        try {
            sc.startScan(listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(serv)).build()),
                ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb)
        } catch (e: Exception) { log("PROCURAR: erro $e"); busca = null }
    }

    private fun conectar(c: Context, d: BluetoothDevice, serv: UUID) {
        val inicio = System.currentTimeMillis()
        gatt = d.connectGatt(c, false, object : BluetoothGattCallback() {
            override fun onConnectionStateChange(g: BluetoothGatt, status: Int, novo: Int) {
                if (novo == BluetoothProfile.STATE_CONNECTED) {
                    log("PROCURAR: conectou em ${System.currentTimeMillis() - inicio} ms")
                    g.discoverServices()
                } else log("PROCURAR: desconectou (status $status)")
            }
            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                val ch = g.getService(serv)?.getCharacteristic(CARAC)
                if (ch == null) { log("PROCURAR: serviço não encontrado (status $status)"); return }
                g.setCharacteristicNotification(ch, true)
                val desc = ch.getDescriptor(CCCD)
                @Suppress("DEPRECATION")
                desc.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                @Suppress("DEPRECATION")
                g.writeDescriptor(desc)
            }
            override fun onDescriptorWrite(g: BluetoothGatt, desc: BluetoothGattDescriptor, status: Int) {
                val ch = desc.characteristic
                @Suppress("DEPRECATION")
                ch.value = "ping ${System.currentTimeMillis() % 100000}".toByteArray()
                ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                @Suppress("DEPRECATION")
                log("PROCURAR: mandou ping (${g.writeCharacteristic(ch)})")
            }
            @Deprecated("API antiga")
            override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic) {
                @Suppress("DEPRECATION")
                chegou(ch.value)
            }
            override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic, v: ByteArray) { chegou(v) }
            private fun chegou(v: ByteArray?) {
                log("PROCURAR: ✓✓ resposta \"${v?.toString(Charsets.UTF_8)}\" em ${System.currentTimeMillis() - inicio} ms. FUNCIONA!")
            }
        }, BluetoothDevice.TRANSPORT_LE)
    }
}
