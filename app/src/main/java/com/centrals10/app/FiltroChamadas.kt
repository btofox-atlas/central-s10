package com.centrals10.app

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.telecom.Call
import android.telecom.CallScreeningService

/**
 * 22/12/2026 (pedido do usuário): o chip do rádio (só para internet) recebia ligações. Com a Central escolhida como
 * "app de identificação de chamadas" do Android, toda ligação que chega no chip é recusada em silêncio:
 * não toca, não abre tela, sem aviso. Ligações do celular pelo Bluetooth do rádio não passam por aqui.
 * O número não vai para o diário.
 */
class FiltroChamadas : CallScreeningService() {
    override fun onScreenCall(d: Call.Details) {
        val chegando = Build.VERSION.SDK_INT < 29 || d.callDirection == Call.Details.DIRECTION_INCOMING
        if (!chegando) { respondToCall(d, CallResponse.Builder().build()); return }
        val num = d.handle?.schemeSpecificPart ?: ""
        if (Chamada.permitido(num, Prefs.numerosLigar(this))) {
            respondToCall(d, CallResponse.Builder().build())   // deixa tocar
            Diario.anotar("ligação no chip do rádio: número permitido, deixando tocar")
            Chamada.chegando(this, num)
            return
        }
        respondToCall(d, CallResponse.Builder()
            .setDisallowCall(true).setRejectCall(true)
            .setSkipNotification(true).setSkipCallLog(false).build())
        Diario.anotar("ligação no chip do rádio: recusada")
    }

    companion object {
        /** A Central está como filtro de chamadas (Android 10+)? */
        fun ativo(c: Context): Boolean = Build.VERSION.SDK_INT >= 29 && try {
            c.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_CALL_SCREENING)
        } catch (_: Exception) { false }

        /** Pedido para o Android ("Definir a Central como app de identificação de chamadas?"), ou null se não dá. */
        fun pedido(c: Context): Intent? = if (Build.VERSION.SDK_INT < 29) null else try {
            val rm = c.getSystemService(RoleManager::class.java)
            if (rm.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)) rm.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING) else null
        } catch (_: Exception) { null }
    }
}
