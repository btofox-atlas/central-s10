package com.centrals10.app

import android.content.Context
import android.media.AudioManager
import org.json.JSONArray
import org.json.JSONObject

/**
 * Volumes do Android do rádio (v0.79), pedidos pelo celular (aba Volume).
 * Lidos no rádio em 11/12/2026 (Settings.System): música 14, voz 15, notificação 14, sistema 15, alarme 14, toque 14 (máx. ~15).
 * O volume GERAL do rádio (botão da multimídia) é da própria multimídia: ainda não achado (ver teste em CLAUDE.md).
 */
object Volumes {
    /** id do stream, nome na tela, para que serve. */
    val LISTA = listOf(
        Triple(AudioManager.STREAM_MUSIC, "Música e voz", "Spotify, Waze, voz da Central"),
        Triple(AudioManager.STREAM_NOTIFICATION, "Notificações", "Sons de aviso do Android"),
        Triple(AudioManager.STREAM_RING, "Toque", "Toque de chamada do Android"),
        Triple(AudioManager.STREAM_ALARM, "Alarme", "Alarmes"),
        Triple(AudioManager.STREAM_SYSTEM, "Sistema", "Cliques e sons do sistema"),
        Triple(AudioManager.STREAM_VOICE_CALL, "Chamada (Android)", "Ligações feitas pelo Android do rádio"),
    )

    /** id "falso" para a voz da Central (não é um stream do Android: é o volume do TTS, Prefs.vozVolume). */
    const val VOZ = -100

    fun ler(c: Context): JSONObject {
        val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val a = JSONArray()
        a.put(JSONObject().put("id", VOZ).put("nome", "Voz da Central").put("desc", "Radar, porta aberta, mensagens lidas (em relação à música)")
            .put("vol", Prefs.vozVolume(c)).put("max", 10))
        for ((id, nome, desc) in LISTA) a.put(JSONObject().put("id", id).put("nome", nome).put("desc", desc)
            .put("vol", am.getStreamVolume(id)).put("max", am.getStreamMaxVolume(id)))
        return JSONObject().put("ok", true).put("volumes", a)
    }

    /** valor exato; passo +1/-1 quando valor < 0. Mostra a barra de volume na tela do rádio. */
    fun definir(c: Context, id: Int, valor: Int, passo: Int = 0): JSONObject {
        if (id == VOZ) {
            Prefs.setVozVolume(c, if (valor >= 0) valor else Prefs.vozVolume(c) + passo)
            Voz.falar(c, "Voz da Central")
            return ler(c)
        }
        if (LISTA.none { it.first == id }) return JSONObject().put("ok", false).put("erro", "volume desconhecido")
        val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return try {
            if (valor >= 0) am.setStreamVolume(id, valor.coerceIn(0, am.getStreamMaxVolume(id)), AudioManager.FLAG_SHOW_UI)
            else if (passo != 0) am.adjustStreamVolume(id, if (passo > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            ler(c)
        } catch (e: SecurityException) {
            ler(c).put("ok", false).put("erro", "O Android do rádio não deixou mudar esse volume (modo Não perturbe?).")
        }
    }
}
