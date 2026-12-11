package com.centrals10.app

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Normalizer
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Spotify pela conta oficial (Web API, app "Personal" do usuário). Roda no RÁDIO; o celular pede pelo Wi-Fi
 * ({tipo:"spotify", cmd:{acao:...}}) e o rádio faz.
 * Login: Authorization Code com PKCE (sem senha secreta no app). Retorno em http://127.0.0.1:47823/spotify,
 * recebido por um servidorzinho local que só fica ligado durante o login.
 * Só usa endpoints da especificação Personal (open-api-schema-personal.yaml).
 */
object Spotify {
    const val CLIENT_ID = "08676cb18cbb404e89b0ba92880f2224"
    const val PORTA = 47823
    const val REDIRECT = "http://127.0.0.1:$PORTA/spotify"
    private const val API = "https://api.spotify.com/v1"
    private const val CONTAS = "https://accounts.spotify.com"
    private val ESCOPOS = listOf(
        "user-read-playback-state", "user-modify-playback-state", "user-read-currently-playing",
        "playlist-read-private", "playlist-read-collaborative", "user-library-read", "user-library-modify"
    ).joinToString(" ")

    class Erro(val status: Int, msg: String) : Exception(msg)

    private lateinit var app: Context
    private val h = Handler(Looper.getMainLooper())
    @Volatile private var acesso: String? = null
    @Volatile private var acessoAte = 0L
    @Volatile private var bloqueadoAte = 0L

    fun iniciar(c: Context) { app = c.applicationContext }
    fun logado(c: Context): Boolean { iniciar(c); return lerRefresh() != null }

    // ================= Login =================
    @Volatile private var verificador: String? = null
    @Volatile private var estadoLogin: String? = null
    @Volatile private var servidor: ServerSocket? = null
    private val ouvintesLogin = ArrayList<(String?) -> Unit>()

    /** Começa o login: liga o servidor local e devolve o endereço da tela de login do Spotify. */
    fun comecarLogin(c: Context, fim: (String?) -> Unit): String {
        iniciar(c)
        synchronized(ouvintesLogin) { ouvintesLogin.clear(); ouvintesLogin += fim }
        val v = aleatorio(48)
        verificador = v
        val st = aleatorio(12)
        estadoLogin = st
        val desafio = b64(MessageDigest.getInstance("SHA-256").digest(v.toByteArray(Charsets.US_ASCII)))
        ligarServidor()
        return "$CONTAS/authorize?client_id=$CLIENT_ID&response_type=code" +
            "&redirect_uri=" + enc(REDIRECT) + "&code_challenge_method=S256&code_challenge=$desafio" +
            "&scope=" + enc(ESCOPOS) + "&state=$st"
    }

    private fun ligarServidor() {
        try { servidor?.close() } catch (_: Exception) {}
        Thread {
            try {
                ServerSocket(PORTA, 4, InetAddress.getByName("127.0.0.1")).use { ss ->
                    servidor = ss
                    ss.soTimeout = 10 * 60_000
                    while (!ss.isClosed) {
                        val s = ss.accept()
                        s.use {
                            it.soTimeout = 5000
                            val linha = it.getInputStream().bufferedReader().readLine() ?: return@use
                            val caminho = linha.split(' ').getOrNull(1) ?: ""
                            val erro = if (caminho.startsWith("/spotify")) receber("http://127.0.0.1$caminho") else "ignorado"
                            val html = if (erro == null) "<h2>Pronto! Spotify conectado.</h2><p>Pode voltar para o Central.</p>"
                                       else "<h2>Não deu certo</h2><p>$erro</p>"
                            val corpo = ("<html><head><meta charset='utf-8'><meta name='viewport' content='width=device-width'></head>" +
                                "<body style='font-family:sans-serif;background:#101418;color:#e6eaee;padding:24px'>$html</body></html>").toByteArray()
                            it.getOutputStream().apply {
                                write(("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${corpo.size}\r\nConnection: close\r\n\r\n").toByteArray())
                                write(corpo); flush()
                            }
                            if (erro != "ignorado") ss.close()
                        }
                    }
                }
            } catch (_: Exception) { }
            servidor = null
        }.start()
    }

    /** Trata o endereço de retorno (do servidor local ou da tela de login dentro do app). Devolve o erro ou null. */
    fun receber(url: String): String? {
        val q = url.substringAfter('?', "").split('&').associate {
            URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8")
        }
        val erro = when {
            q["error"] != null -> if (q["error"] == "access_denied") "Você não autorizou." else "Spotify recusou: ${q["error"]}"
            q["state"] != estadoLogin || verificador == null -> "Login vencido. Tente de novo."
            q["code"].isNullOrBlank() -> "Spotify não mandou o código."
            else -> try { trocarCodigo(q["code"]!!); null } catch (e: Exception) { e.message ?: e.toString() }
        }
        val l = synchronized(ouvintesLogin) { ouvintesLogin.toList().also { ouvintesLogin.clear() } }
        h.post { l.forEach { it(erro) } }
        if (erro == null) try { servidor?.close() } catch (_: Exception) {}
        return erro
    }

    private fun trocarCodigo(code: String) {
        val j = token("grant_type=authorization_code&code=" + enc(code) + "&redirect_uri=" + enc(REDIRECT) +
            "&client_id=$CLIENT_ID&code_verifier=" + enc(verificador ?: ""))
        verificador = null; estadoLogin = null
        guardar(j)
    }

    fun sair(c: Context) {
        iniciar(c); acesso = null; acessoAte = 0
        app.getSharedPreferences("spotify", Context.MODE_PRIVATE).edit().clear().apply()
    }

    private fun guardar(j: JSONObject) {
        acesso = j.getString("access_token")
        acessoAte = System.currentTimeMillis() + (j.optLong("expires_in", 3600) - 60) * 1000
        j.optString("refresh_token").takeIf { it.isNotBlank() }?.let { salvarRefresh(it) }
    }

    private fun token(form: String): JSONObject {
        val con = URL("$CONTAS/api/token").openConnection() as HttpURLConnection
        con.requestMethod = "POST"; con.doOutput = true; con.connectTimeout = 8000; con.readTimeout = 10000
        con.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        con.outputStream.use { it.write(form.toByteArray()) }
        val cod = con.responseCode
        val txt = (if (cod in 200..299) con.inputStream else con.errorStream)?.bufferedReader()?.readText() ?: ""
        if (cod !in 200..299) {
            val e = try { JSONObject(txt).optString("error") } catch (_: Exception) { "" }
            throw Erro(cod, if (e == "invalid_grant") "Login do Spotify vencido: entre de novo." else "Spotify recusou o login ($cod $e).")
        }
        return JSONObject(txt)
    }

    @Synchronized private fun tokenValido(): String {
        acesso?.let { if (System.currentTimeMillis() < acessoAte) return it }
        val rt = lerRefresh() ?: throw Erro(401, "Entre no Spotify primeiro.")
        try {
            guardar(token("grant_type=refresh_token&refresh_token=" + enc(rt) + "&client_id=$CLIENT_ID"))
        } catch (e: Erro) {
            if (e.status == 400 || e.status == 401) { sair(app); avisarDesconectado() }
            throw e
        }
        return acesso!!
    }

    private var avisouDesconectado = 0L
    private fun avisarDesconectado() {
        if (System.currentTimeMillis() - avisouDesconectado < 30 * 60_000) return
        avisouDesconectado = System.currentTimeMillis()
        Pilulas.mostrar(app, Pilulas.Aviso("Spotify desconectado", "Entre de novo para ver playlists e a fila.",
            Pilulas.Nivel.ATENCAO, icone = "info", grupo = "spotify",
            acoes = listOf(Pilulas.Acao("Entrar no Spotify", true) { abrirLogin(app) })))
    }

    fun abrirLogin(c: Context) = h.post {
        c.startActivity(Intent(c, SpotifyLoginActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    // Token de renovação guardado cifrado com chave do próprio aparelho (Android Keystore).
    private fun chave(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("spotify", null) as? SecretKey)?.let { return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(KeyGenParameterSpec.Builder("spotify", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return g.generateKey()
    }
    private fun salvarRefresh(rt: String) {
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, chave())
        val dado = Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(c.doFinal(rt.toByteArray()), Base64.NO_WRAP)
        app.getSharedPreferences("spotify", Context.MODE_PRIVATE).edit().putString("rt", dado).apply()
    }
    private fun lerRefresh(): String? = try {
        val d = app.getSharedPreferences("spotify", Context.MODE_PRIVATE).getString("rt", null)
        if (d == null) null else {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, chave(), GCMParameterSpec(128, Base64.decode(d.substringBefore(':'), Base64.NO_WRAP)))
            String(c.doFinal(Base64.decode(d.substringAfter(':'), Base64.NO_WRAP)))
        }
    } catch (_: Exception) { null }

    // ================= Chamadas =================
    /** Chama a Web API. Devolve o JSON, ou null quando não há corpo (204). */
    private fun api(metodo: String, caminho: String, corpo: JSONObject? = null, tentativa: Int = 0): JSONObject? {
        if (System.currentTimeMillis() < bloqueadoAte) throw Erro(429, "Limite diário do Spotify atingido. Tente mais tarde.")
        val con = URL(API + caminho).openConnection() as HttpURLConnection
        con.requestMethod = metodo; con.connectTimeout = 8000; con.readTimeout = 10000
        con.setRequestProperty("Authorization", "Bearer " + tokenValido())
        if (metodo == "PUT" || metodo == "POST") {
            con.doOutput = true
            val b = (corpo?.toString() ?: "").toByteArray()
            con.setRequestProperty("Content-Type", "application/json")
            con.setFixedLengthStreamingMode(b.size)
            con.outputStream.use { it.write(b) }
        }
        val cod = con.responseCode
        val txt = try { (if (cod in 200..299) con.inputStream else con.errorStream)?.bufferedReader()?.readText() ?: "" } catch (_: Exception) { "" }
        if (cod in 200..299) return if (txt.isBlank()) null else try {
            // Lista solta (ex.: /me/library/contains devolve [true]) vem dentro de "lista".
            if (txt.trimStart().startsWith("[")) JSONObject().put("lista", JSONArray(txt)) else JSONObject(txt)
        } catch (_: Exception) { null }
        val j = try { JSONObject(txt) } catch (_: Exception) { JSONObject() }
        val e = j.optJSONObject("error")
        val motivo = e?.optString("reason")?.ifBlank { null } ?: j.optString("reason")
        val msg = e?.optString("message") ?: ""
        when (cod) {
            401 -> if (tentativa == 0) { acesso = null; return api(metodo, caminho, corpo, 1) }
            429 -> {
                if (motivo == "QUOTA_EXCEEDED") { bloqueadoAte = System.currentTimeMillis() + 3600_000; throw Erro(429, "Limite do Spotify atingido. Tente mais tarde.") }
                if (tentativa < 2) {
                    val espera = (con.getHeaderField("Retry-After")?.toLongOrNull() ?: 2).coerceIn(1, 8)
                    Thread.sleep(espera * 1000); return api(metodo, caminho, corpo, tentativa + 1)
                }
            }
        }
        throw Erro(cod, when (cod) {
            400 -> "Pedido inválido para o Spotify ($msg)."
            401 -> "Entre no Spotify de novo."
            403 -> if (motivo == "PREMIUM_REQUIRED") "Precisa do Spotify Premium para controlar a música."
                   else "Spotify recusou (403). Confira se a conta é Premium e está na lista do app."
            404 -> if (motivo == "NO_ACTIVE_DEVICE" || msg.contains("device", true)) "Nenhum aparelho com o Spotify aberto." else "Não encontrado no Spotify."
            429 -> "Spotify pediu para esperar. Tente daqui a pouco."
            in 500..599 -> "O Spotify está com problema agora ($cod)."
            else -> "Erro do Spotify ($cod $msg)."
        })
    }

    private fun get(c: String) = api("GET", c) ?: JSONObject()

    // ================= Aparelho =================
    /** O Spotify do rádio: o ativo; senão o que já foi usado; senão o do próprio aparelho. Abre o app se não achar. */
    private fun aparelho(abrirSeFaltar: Boolean = true): String? {
        fun achar(): String? {
            val l = get("/me/player/devices").optJSONArray("devices") ?: JSONArray()
            val ds = (0 until l.length()).map { l.getJSONObject(it) }.filter { !it.optBoolean("is_restricted") }
            val nome = app.getSharedPreferences("spotify", Context.MODE_PRIVATE).getString("aparelho", null)
            return (ds.firstOrNull { it.optBoolean("is_active") }
                ?: ds.firstOrNull { it.optString("name") == nome }
                ?: ds.firstOrNull { it.optString("name").equals(Build.MODEL, true) }
                ?: ds.singleOrNull())?.optString("id")
        }
        achar()?.let { return it }
        if (!abrirSeFaltar || Prefs.modo(app) != Prefs.MODO_RADIO) return null
        val i = app.packageManager.getLaunchIntentForPackage("com.spotify.music") ?: return null
        h.post { try { app.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {} }
        repeat(4) { Thread.sleep(2000); achar()?.let { return it } }
        return null
    }

    /** Comando de tocar: se não houver aparelho ativo, escolhe o do rádio e tenta de novo. */
    private fun noAparelho(metodo: String, caminho: String, corpo: JSONObject? = null) {
        try { api(metodo, caminho, corpo) }
        catch (e: Erro) {
            if (e.status != 404) throw e
            val id = aparelho() ?: throw Erro(404, "Abra o Spotify no rádio e tente de novo.")
            val sep = if (caminho.contains('?')) "&" else "?"
            api(metodo, "$caminho${sep}device_id=$id", corpo)
        }
        estadoCache = null
    }

    // ================= Comandos (rádio e celular) =================
    @Volatile private var estadoCache: Pair<Long, JSONObject>? = null
    private var curtidas = HashMap<String, Boolean>()
    private var playlistsCache: Pair<Long, JSONObject>? = null

    /** Faz um comando e devolve a resposta em JSON simples. Chamar fora do thread principal. */
    fun comando(c: Context, m: JSONObject): JSONObject {
        iniciar(c)
        val acao = m.optString("acao")
        if (acao == "entrar") { abrirLogin(app); return JSONObject().put("ok", true) }
        if (acao == "sair") { sair(app); return JSONObject().put("ok", true) }
        if (acao == "volume") return volume(m.optInt("passo"))
        if (lerRefresh() == null) return JSONObject().put("logado", false)
        val r = try { comandoWeb(m, acao) } catch (e: java.io.IOException) {
            // Rádio sem internet (Wi-Fi desligado, Starlink caiu): o básico vai pelo controle de mídia do próprio rádio.
            semInternet(acao)
        }
        if (acao == "estado") volumeEm(r)
        return r
    }

    /** Volume da música do aparelho (no rádio = volume do rádio). passo +1/-1; 0 só lê. Mostra a barra na tela do rádio. */
    private fun volume(passo: Int): JSONObject {
        val am = app.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        if (passo != 0) am.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC,
            if (passo > 0) android.media.AudioManager.ADJUST_RAISE else android.media.AudioManager.ADJUST_LOWER,
            android.media.AudioManager.FLAG_SHOW_UI)
        return volumeEm(ok())
    }

    private fun volumeEm(r: JSONObject): JSONObject {
        val am = app.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        return r.put("vol", am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC))
            .put("volMax", am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC))
    }

    const val SEM_INTERNET = "O rádio está sem internet: só tocar, pausar e pular funcionam (pelo próprio rádio)."

    private fun semInternet(acao: String): JSONObject {
        when (acao) {
            "estado" -> {
                val r = JSONObject().put("logado", true).put("tocando", Midia.tocando).put("pos", Midia.posicao).put("aviso", SEM_INTERNET)
                Midia.titulo?.let { r.put("musica", JSONObject().put("t", it).put("a", Midia.artista ?: "").put("dur", Midia.duracao)) }
                if (Midia.titulo == null) r.put("parado", true)
                return r
            }
            "play" -> if (!Midia.tocando) Midia.acao("play")
            "pause" -> if (Midia.tocando) Midia.acao("play")
            "proxima", "anterior" -> Midia.acao(acao)
            else -> throw Erro(503, SEM_INTERNET)
        }
        return ok()
    }

    private fun comandoWeb(m: JSONObject, acao: String): JSONObject {
        return when (acao) {
            "estado" -> estado()
            "play" -> { noAparelho("PUT", "/me/player/play"); ok() }
            "pause" -> { noAparelho("PUT", "/me/player/pause"); ok() }
            "proxima" -> { noAparelho("POST", "/me/player/next"); ok() }
            "anterior" -> { noAparelho("POST", "/me/player/previous"); ok() }
            "seek" -> { noAparelho("PUT", "/me/player/seek?position_ms=" + m.optLong("ms")); ok() }
            "aleatorio" -> { noAparelho("PUT", "/me/player/shuffle?state=" + m.optBoolean("ligar")); ok() }
            "repetir" -> { noAparelho("PUT", "/me/player/repeat?state=" + m.optString("modo", "off")); ok() }
            "curtir" -> {
                val uri = m.getString("uri")
                api(if (m.optBoolean("sim")) "PUT" else "DELETE", "/me/library?uris=" + enc(uri))
                curtidas[uri] = m.optBoolean("sim"); estadoCache = null; ok()
            }
            "fila" -> fila()
            "playlists" -> playlists(m.optBoolean("recarregar"))
            "playlist" -> playlist(m.getString("id"))
            "tocar" -> { tocar(m); ok() }
            "tocarDaFila" -> { tocarDaFila(m.getString("uri")); ok() }
            "buscar" -> buscar(m.getString("q"))
            "voz" -> voz(m.getString("q"))
            else -> throw Erro(400, "Comando desconhecido: $acao")
        }
    }

    private fun ok() = JSONObject().put("ok", true)

    private fun artistas(t: JSONObject) = t.optJSONArray("artists")?.let { a -> (0 until a.length()).joinToString(", ") { a.getJSONObject(it).optString("name") } } ?: ""
    private fun musica(t: JSONObject) = JSONObject().put("t", t.optString("name")).put("a", artistas(t).ifBlank { t.optJSONObject("show")?.optString("name") ?: "" })
        .put("uri", t.optString("uri")).put("dur", t.optLong("duration_ms"))

    private fun estado(): JSONObject {
        estadoCache?.let { if (System.currentTimeMillis() - it.first < 1500) return it.second }
        val j = api("GET", "/me/player?additional_types=episode")
        val r = JSONObject().put("logado", true)
        if (j == null) { r.put("parado", true); estadoCache = System.currentTimeMillis() to r; return r }
        val item = j.optJSONObject("item")
        r.put("tocando", j.optBoolean("is_playing")).put("pos", j.optLong("progress_ms"))
            .put("aleatorio", j.optBoolean("shuffle_state")).put("repetir", j.optString("repeat_state", "off"))
            .put("aparelho", j.optJSONObject("device")?.optString("name") ?: "")
            .put("contexto", j.optJSONObject("context")?.optString("uri") ?: "")
        if (item != null) {
            val mu = musica(item); r.put("musica", mu)
            val uri = mu.optString("uri")
            if (uri.startsWith("spotify:track:")) {
                val cu = curtidas[uri] ?: try {
                    api("GET", "/me/library/contains?uris=" + enc(uri))?.optJSONArray("lista")?.optBoolean(0) ?: false
                } catch (_: Exception) { false }.also { curtidas[uri] = it }
                r.put("curtida", cu)
            }
        }
        // Lembra o nome do Spotify do rádio (quando o rádio é quem está tocando).
        if (Prefs.modo(app) == Prefs.MODO_RADIO && Midia.controle?.packageName == "com.spotify.music" && Midia.tocando && j.optBoolean("is_playing"))
            j.optJSONObject("device")?.optString("name")?.let { app.getSharedPreferences("spotify", Context.MODE_PRIVATE).edit().putString("aparelho", it).apply() }
        estadoCache = System.currentTimeMillis() to r
        return r
    }

    private fun fila(): JSONObject {
        val j = get("/me/player/queue")
        val l = JSONArray()
        j.optJSONArray("queue")?.let { q -> for (i in 0 until q.length()) q.optJSONObject(i)?.let { l.put(musica(it)) } }
        return JSONObject().put("itens", l).put("atual", j.optJSONObject("currently_playing")?.let { musica(it) })
    }

    private fun playlists(recarregar: Boolean): JSONObject {
        playlistsCache?.let { if (!recarregar && System.currentTimeMillis() - it.first < 10 * 60_000) return it.second }
        val l = JSONArray()
        var off = 0
        while (off < 200) {
            val j = get("/me/playlists?limit=50&offset=$off")
            val it = j.optJSONArray("items") ?: break
            for (i in 0 until it.length()) it.optJSONObject(i)?.let { p ->
                l.put(JSONObject().put("nome", p.optString("name")).put("id", p.optString("id")).put("uri", p.optString("uri"))
                    .put("total", (p.optJSONObject("items") ?: p.optJSONObject("tracks"))?.optInt("total") ?: 0)
                    .put("dono", p.optJSONObject("owner")?.optString("display_name") ?: ""))
            }
            if (j.isNull("next") || it.length() == 0) break
            off += 50
        }
        return JSONObject().put("itens", l).also { playlistsCache = System.currentTimeMillis() to it }
    }

    private fun playlist(id: String): JSONObject {
        val j = try { get("/playlists/$id/items?limit=100&additional_types=episode") }
                catch (e: Erro) { if (e.status == 404) throw Erro(404, "Essa playlist é do próprio Spotify: dá para tocar, mas não mostra as músicas.") else throw e }
        val l = JSONArray()
        j.optJSONArray("items")?.let { a -> for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            (o.optJSONObject("item") ?: o.optJSONObject("track"))?.let { t -> if (t.optString("uri").isNotBlank()) l.put(musica(t)) }
        } }
        return JSONObject().put("itens", l).put("total", j.optInt("total"))
    }

    private fun tocar(m: JSONObject) {
        val corpo = JSONObject()
        m.optString("contexto").takeIf { it.isNotBlank() }?.let { corpo.put("context_uri", it) }
        m.optString("aPartir").takeIf { it.isNotBlank() }?.let { corpo.put("offset", JSONObject().put("uri", it)) }
        m.optJSONArray("uris")?.let { corpo.put("uris", it) }
        if (m.has("aleatorio")) try { noAparelho("PUT", "/me/player/shuffle?state=" + m.optBoolean("aleatorio")) } catch (_: Exception) {}
        noAparelho("PUT", "/me/player/play", corpo)
    }

    /** Tocar uma música da fila: dentro da playlist/álbum atual a partir dela; se não der, ela e o resto da fila. */
    private fun tocarDaFila(uri: String) {
        val ctx = (estado().optString("contexto"))
        if (ctx.startsWith("spotify:playlist:") || ctx.startsWith("spotify:album:")) {
            try { noAparelho("PUT", "/me/player/play", JSONObject().put("context_uri", ctx).put("offset", JSONObject().put("uri", uri))); return }
            catch (_: Erro) { }
        }
        val q = fila().optJSONArray("itens") ?: JSONArray()
        val uris = JSONArray()
        var achou = false
        for (i in 0 until q.length()) {
            val u = q.getJSONObject(i).optString("uri")
            if (u == uri) achou = true
            if (achou && uris.length() < 50) uris.put(u)
        }
        if (uris.length() == 0) uris.put(uri)
        noAparelho("PUT", "/me/player/play", JSONObject().put("uris", uris))
    }

    private fun buscar(q: String): JSONObject {
        val j = get("/search?type=track,artist,playlist&limit=6&q=" + enc(q.take(250)))
        fun lista(chave: String, f: (JSONObject) -> JSONObject): JSONArray {
            val a = j.optJSONObject(chave)?.optJSONArray("items") ?: return JSONArray()
            return JSONArray().also { r -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { r.put(f(it)) } }
        }
        return JSONObject()
            .put("musicas", lista("tracks") { musica(it).put("album", it.optJSONObject("album")?.optString("uri") ?: "") })
            .put("artistas", lista("artists") { JSONObject().put("nome", it.optString("name")).put("uri", it.optString("uri")) })
            .put("playlists", lista("playlists") { JSONObject().put("nome", it.optString("name")).put("id", it.optString("id")).put("uri", it.optString("uri"))
                .put("dono", it.optJSONObject("owner")?.optString("display_name") ?: "") })
    }

    /** "Tocar Legião Urbana" / "tocar a playlist Viagem": busca e já toca o melhor resultado. */
    private fun voz(frase: String): JSONObject {
        var q = frase.trim().replace(Regex("^(tocar|toca|toque|coloca|colocar|bota|botar|play)\\s+", RegexOption.IGNORE_CASE), "")
        val querPlaylist = Regex("^(a |uma )?playlist\\s+", RegexOption.IGNORE_CASE).containsMatchIn(q)
        q = q.replace(Regex("^(a |uma )?playlist\\s+", RegexOption.IGNORE_CASE), "").trim()
        val r = buscar(q)
        val alvo = simples(q)
        var tocou = ""
        if (querPlaylist) {
            // primeiro as playlists do próprio usuário
            val minhas = playlists(false).optJSONArray("itens") ?: JSONArray()
            val p = (0 until minhas.length()).map { minhas.getJSONObject(it) }.firstOrNull { simples(it.optString("nome")).contains(alvo) }
                ?: r.optJSONArray("playlists")?.optJSONObject(0)
            if (p != null) { tocar(JSONObject().put("contexto", p.optString("uri"))); tocou = "Playlist " + p.optString("nome") }
        }
        if (tocou.isEmpty()) {
            val art = r.optJSONArray("artistas")?.optJSONObject(0)
            val mu = r.optJSONArray("musicas")?.optJSONObject(0)
            if (art != null && simples(art.optString("nome")) == alvo) {
                tocar(JSONObject().put("contexto", art.optString("uri"))); tocou = art.optString("nome")
            } else if (mu != null) {
                val alb = mu.optString("album")
                if (alb.isNotBlank()) tocar(JSONObject().put("contexto", alb).put("aPartir", mu.optString("uri")))
                else tocar(JSONObject().put("uris", JSONArray().put(mu.optString("uri"))))
                tocou = mu.optString("t") + " · " + mu.optString("a")
            }
        }
        return r.put("tocou", tocou)
    }

    // ================= Utilidades =================
    private fun simples(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").replace(Regex("[^a-z0-9 ]"), "").trim()
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    private fun aleatorio(n: Int) = b64(ByteArray(n).also { SecureRandom().nextBytes(it) })
}
