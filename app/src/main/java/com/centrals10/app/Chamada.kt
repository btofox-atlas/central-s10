package com.centrals10.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.telecom.TelecomManager
import android.telephony.PhoneStateListener
import android.telephony.TelephonyManager

/**
 * Ligação de um número permitido no chip do rádio (pedido do usuário 22/12/2026): pílula com Atender / Recusar,
 * e Desligar depois de atender. O som da ligação é do sistema do rádio (pode não sair no carro: testar).
 */
object Chamada {
    private val h = Handler(Looper.getMainLooper())
    private const val GRUPO = "ligacao_chip"
    private var ouvindo: PhoneStateListener? = null
    private var numero = ""

    /** Só os dígitos; compara pelos últimos 8 (com ou sem 0, DDD, +55). */
    fun digitos(s: String) = s.filter { it.isDigit() }
    fun permitido(numeroQueLiga: String, lista: String): Boolean {
        val n = digitos(numeroQueLiga)
        if (n.length < 8) return false
        return lista.split(',', ';', '\n').map { digitos(it) }.filter { it.length >= 8 }.any { it.takeLast(8) == n.takeLast(8) }
    }

    fun formatar(s: String): String {
        val d = digitos(s).let { if (it.startsWith("55") && it.length >= 12) it.drop(2) else it }.trimStart('0')
        return when (d.length) {
            11 -> "${d.take(2)} ${d.substring(2, 7)}-${d.takeLast(4)}"
            10 -> "${d.take(2)} ${d.substring(2, 6)}-${d.takeLast(4)}"
            else -> s
        }
    }

    fun podeAtender(c: Context) = c.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED

    /** O filtro deixou tocar: mostra a pílula e acompanha a ligação até acabar. */
    fun chegando(c: Context, num: String) = h.post {
        val app = c.applicationContext
        numero = num
        acompanhar(app)
        tocando(app)
    }

    private fun tocando(app: Context) {
        val acoes = if (podeAtender(app)) listOf(
            Pilulas.Acao("Recusar") { desligar(app, "recusou") },
            Pilulas.Acao("Atender", true) { atender(app) })
        else listOf(Pilulas.Acao("Permitir atender") { /* a permissão é pedida nos Ajustes > Permissões */ })
        Pilulas.mostrar(app, Pilulas.Aviso("Ligação de ${formatar(numero)}",
            if (podeAtender(app)) "No chip do rádio" else "Falta a permissão \"atender ligações\" nos Ajustes > Permissões",
            Pilulas.Nivel.OK, icone = "telefone", fixo = true, grupo = GRUPO, acoes = acoes))
    }

    @Suppress("DEPRECATION", "MissingPermission")
    private fun atender(app: Context) {
        try { (app.getSystemService(Context.TELECOM_SERVICE) as TelecomManager).acceptRingingCall(); Diario.anotar("ligação no chip: atendida") }
        catch (e: Exception) { Diario.anotar("ligação no chip: não consegui atender ($e)") }
    }

    @Suppress("DEPRECATION", "MissingPermission")
    private fun desligar(app: Context, motivo: String) {
        try { (app.getSystemService(Context.TELECOM_SERVICE) as TelecomManager).endCall(); Diario.anotar("ligação no chip: $motivo") }
        catch (e: Exception) { Diario.anotar("ligação no chip: não consegui desligar ($e)") }
        Pilulas.tirarGrupo(app, GRUPO)
    }

    /** Estado da ligação (tocando / em ligação / acabou), sem precisar ler o número. */
    @Suppress("DEPRECATION")
    private fun acompanhar(app: Context) {
        if (ouvindo != null) return
        val tm = app.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        val l = object : PhoneStateListener() {
            override fun onCallStateChanged(estado: Int, n: String?) {
                when (estado) {
                    TelephonyManager.CALL_STATE_OFFHOOK -> {
                        Diario.anotar("ligação no chip: em ligação")
                        Pilulas.tirarGrupo(app, GRUPO)
                        h.postDelayed({
                            Pilulas.mostrar(app, Pilulas.Aviso("Em ligação · ${formatar(numero)}", "", Pilulas.Nivel.OK, icone = "telefone",
                                fixo = true, grupo = GRUPO, acoes = listOf(Pilulas.Acao("Desligar", true) { desligar(app, "desligou") })))
                        }, 300)
                    }
                    TelephonyManager.CALL_STATE_IDLE -> {
                        Diario.anotar("ligação no chip: terminou")
                        Pilulas.tirarGrupo(app, GRUPO)
                        try { tm.listen(this, PhoneStateListener.LISTEN_NONE) } catch (_: Exception) {}
                        ouvindo = null
                    }
                }
            }
        }
        ouvindo = l
        try { tm.listen(l, PhoneStateListener.LISTEN_CALL_STATE) } catch (e: Exception) { Diario.anotar("ligação no chip: não acompanho o estado ($e)"); ouvindo = null }
    }
}
