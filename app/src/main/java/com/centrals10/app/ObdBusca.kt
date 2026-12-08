package com.centrals10.app

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper

/**
 * Teste: o Android deste aparelho enxerga adaptadores OBD pelo Bluetooth?
 * Procura por 15 s (BLE e Bluetooth clássico) e lista o que achou.
 * Só procura; não conecta nem manda nada para o carro.
 */
object ObdBusca {
    private val reObd = Regex("(?i)(vlink|v-link|vlinker|vgate|obd|elm|icar|veepeak|obdlink|konnwei|carista)")
    private const val TEMPO_MS = 15_000L

    @Suppress("MissingPermission", "DEPRECATION")
    fun procurar(c: Context, saida: (String) -> Unit) {
        val ad = (c.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        if (ad == null) {
            saida("❌ Este aparelho não deixa os apps usarem o Bluetooth.\n" +
                "O Bluetooth do rádio é separado do Android. Para o OBD: o celular lê o adaptador e repassa ao rádio, " +
                "ou um adaptador OBD pelo USB.")
            return
        }
        if (!ad.isEnabled) {
            saida("⚠️ O Bluetooth do Android está desligado. Vou pedir para ligar; depois toque de novo em procurar.")
            try { c.startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
            return
        }

        val achados = LinkedHashMap<String, String>()
        var erroBle: String? = null
        val h = Handler(Looper.getMainLooper())

        fun registrar(dev: BluetoothDevice, nome: String?, tipo: String, rssi: Int?) {
            val n = nome?.takeIf { it.isNotBlank() } ?: dev.name ?: "(sem nome)"
            val marca = if (reObd.containsMatchIn(n)) "⭐ " else "• "
            synchronized(achados) { achados[dev.address] = "$marca$n  [$tipo${if (rssi != null) ", $rssi dBm" else ""}]" }
        }

        val cb = object : ScanCallback() {
            override fun onScanResult(tipo: Int, r: ScanResult) = registrar(r.device, r.scanRecord?.deviceName, "BLE", r.rssi)
            override fun onScanFailed(codigo: Int) { erroBle = "a busca BLE falhou (código $codigo)" }
        }
        val rec = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, i: Intent) {
                val dev = i.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return
                val rssi = i.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE).toInt().takeIf { it != Short.MIN_VALUE.toInt() }
                registrar(dev, i.getStringExtra(BluetoothDevice.EXTRA_NAME), "clássico", rssi)
            }
        }

        val scanner = ad.bluetoothLeScanner
        try { scanner?.startScan(cb) } catch (e: Exception) { erroBle = "BLE: ${e.message}" }
        if (scanner == null) erroBle = "este Android não tem busca BLE"
        try {
            c.applicationContext.registerReceiver(rec, IntentFilter(BluetoothDevice.ACTION_FOUND))
            ad.startDiscovery()
        } catch (_: Exception) {}

        fun relatorio(fim: Boolean): String {
            val lista = synchronized(achados) { achados.values.sortedBy { if (it.startsWith("⭐")) 0 else 1 } }
            val sb = StringBuilder()
            sb.append(if (fim) "Busca terminada. " else "Procurando… ").append("Achou ${lista.size} aparelho(s).\n")
            erroBle?.let { sb.append("⚠️ ").append(it).append('\n') }
            lista.take(25).forEach { sb.append(it).append('\n') }
            if (fim) {
                val pareados = try { ad.bondedDevices.map { it.name ?: it.address } } catch (_: Exception) { emptyList() }
                if (pareados.isNotEmpty()) sb.append("\nPareados: ").append(pareados.joinToString(", ")).append('\n')
                sb.append(when {
                    lista.any { it.startsWith("⭐") } -> "\n✅ Achou adaptador OBD (⭐). O Android deste aparelho enxerga o adaptador!"
                    lista.isEmpty() -> "\n❌ Não achou nada. Provavelmente o Android deste rádio não usa o Bluetooth para apps."
                    else -> "\n⚠️ Achou outros aparelhos, mas nenhum OBD. O adaptador estava ligado no carro, com a chave ligada?"
                })
            }
            return sb.toString()
        }

        val progresso = object : Runnable {
            override fun run() { saida(relatorio(false)); h.postDelayed(this, 2000) }
        }
        h.post(progresso)
        h.postDelayed({
            h.removeCallbacks(progresso)
            try { scanner?.stopScan(cb) } catch (_: Exception) {}
            try { ad.cancelDiscovery() } catch (_: Exception) {}
            try { c.applicationContext.unregisterReceiver(rec) } catch (_: Exception) {}
            saida(relatorio(true))
        }, TEMPO_MS)
    }
}
