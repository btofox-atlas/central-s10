package com.centrals10.app

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter

/**
 * Diagnóstico do pareamento rádio x celular (15/12/2026): o pareamento some dos DOIS lados quando a Central
 * pede a internet do celular. Este ouvinte anota, no rádio e no celular, cada mudança de pareamento COM O MOTIVO
 * que o Android dá, a conexão física (ACL) e o estado da internet pelo Bluetooth (PAN). Só ouve: não muda nada.
 */
object BtDiag {
    private const val EXTRA_MOTIVO = "android.bluetooth.device.extra.REASON"
    private const val PAN_MUDOU = "android.bluetooth.pan.profile.action.CONNECTION_STATE_CHANGED"

    /** Motivos do Android (BluetoothDevice.UNBOND_REASON_*, escondidos na API). */
    fun motivo(m: Int): String = when (m) {
        -1 -> "sem motivo"
        0 -> "ok"
        1 -> "1 falha de autenticação (chave não bate)"
        2 -> "2 autenticação recusada"
        3 -> "3 autenticação cancelada"
        4 -> "4 aparelho fora de alcance"
        5 -> "5 busca em andamento"
        6 -> "6 tempo esgotado"
        7 -> "7 tentativas repetidas"
        8 -> "8 cancelado pelo outro aparelho"
        9 -> "9 removido (apagado na lista)"
        else -> "$m"
    }

    private fun estadoPan(s: Int) = when (s) { 0 -> "desconectado"; 1 -> "conectando"; 2 -> "CONECTADO"; 3 -> "desconectando"; else -> "$s" }

    /**
     * Liga o ouvinte. [interessa] filtra o aparelho (no rádio: o celular escolhido; no celular: o rádio "Toparea").
     * [anotar] recebe a linha pronta.
     */
    fun ouvir(c: Context, interessa: (BluetoothDevice) -> Boolean, anotar: (String) -> Unit) {
        val f = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothDevice.ACTION_PAIRING_REQUEST)
            addAction(PAN_MUDOU)
        }
        try {
            c.applicationContext.registerReceiver(object : BroadcastReceiver() {
                override fun onReceive(x: Context, i: Intent) {
                    try {
                        val d = i.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return
                        if (!interessa(d)) return
                        val nome = try { d.name } catch (_: SecurityException) { null } ?: d.address
                        val t = when (i.action) {
                            BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                                val st = when (i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1)) {
                                    BluetoothDevice.BOND_BONDED -> "pareado"; BluetoothDevice.BOND_BONDING -> "pareando"
                                    BluetoothDevice.BOND_NONE -> "DESPAREADO"; else -> "?"
                                }
                                val antes = when (i.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, -1)) {
                                    BluetoothDevice.BOND_BONDED -> "pareado"; BluetoothDevice.BOND_BONDING -> "pareando"
                                    BluetoothDevice.BOND_NONE -> "sem"; else -> "?"
                                }
                                "$nome $st (antes $antes, motivo ${motivo(i.getIntExtra(EXTRA_MOTIVO, -1))})"
                            }
                            BluetoothDevice.ACTION_ACL_CONNECTED -> "$nome ligação física aberta"
                            BluetoothDevice.ACTION_ACL_DISCONNECTED -> "$nome ligação física fechada"
                            BluetoothDevice.ACTION_PAIRING_REQUEST ->
                                "$nome PEDIU PAREAMENTO (tipo ${i.getIntExtra(BluetoothDevice.EXTRA_PAIRING_VARIANT, -1)})"
                            PAN_MUDOU -> "$nome internet BT ${estadoPan(i.getIntExtra("android.bluetooth.profile.extra.STATE", -1))}" +
                                " (antes ${estadoPan(i.getIntExtra("android.bluetooth.profile.extra.PREVIOUS_STATE", -1))})"
                            else -> return
                        }
                        anotar("bluetooth: $t")
                    } catch (_: Exception) {}
                }
            }, f)
        } catch (_: Exception) {}
    }
}
