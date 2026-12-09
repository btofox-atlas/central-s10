package com.centrals10.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast

/**
 * Aparece em "Compartilhar" como "Enviar p/ S10" e quando se toca num endereço (geo:).
 * No celular: manda o destino para o rádio. No rádio: abre a rota direto.
 */
class ShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val texto = when (intent?.action) {
            Intent.ACTION_SEND -> listOfNotNull(
                intent.getStringExtra(Intent.EXTRA_SUBJECT),
                intent.getStringExtra(Intent.EXTRA_TEXT)
            ).joinToString("\n")
            Intent.ACTION_VIEW -> intent.dataString
            else -> null
        }
        if (texto.isNullOrBlank()) { finish(); return }

        Toast.makeText(this, "Enviando para a ${Prefs.nomeCarro(this)}…", Toast.LENGTH_SHORT).show()
        val app = applicationContext
        Thread {
            val resultado = try {
                val d = Interpretador.interpretar(texto)
                if (Prefs.modo(app) == Prefs.MODO_RADIO) {
                    runOnUiThread { Navegar.abrir(app, d) }
                    "Abrindo: ${d.descricao()}"
                } else {
                    val r = Rede.enviar(app, d.paraJson())
                    if (r.optBoolean("ok")) "Enviado para a ${Prefs.nomeCarro(app)} ✓\n${d.descricao()}"
                    else "O rádio recusou: ${r.optString("erro")}"
                }
            } catch (e: Rede.SemRadio) {
                e.message ?: "Rádio não encontrado"
            } catch (e: Exception) {
                "Não deu para enviar: ${e.message}"
            }
            runOnUiThread {
                Toast.makeText(app, resultado, Toast.LENGTH_LONG).show()
                finish()
            }
            Atualizador.verificarEmSegundoPlano(app, instalarSozinho = false)
        }.start()
    }
}
