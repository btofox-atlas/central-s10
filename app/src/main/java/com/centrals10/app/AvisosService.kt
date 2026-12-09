package com.centrals10.app

import android.app.Notification
import android.app.Person
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import org.json.JSONObject

/**
 * Celular: lê as notificações dos apps escolhidos (WhatsApp…) e manda para o rádio mostrar.
 * Se a mensagem tiver um link de mapa ou coordenadas, manda junto o destino ("Ir para lá").
 */
class AvisosService : NotificationListenerService() {
    private lateinit var trabalho: Handler
    private val ultimos = HashMap<String, String>()   // chave da notificação -> último texto enviado

    override fun onCreate() {
        super.onCreate()
        trabalho = Handler(HandlerThread("avisos").apply { start() }.looper)
    }

    override fun onDestroy() {
        trabalho.looper.quitSafely()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        try { tratar(sbn) } catch (e: Exception) { Log.w(TAG, "aviso: $e") }
    }

    private fun tratar(sbn: StatusBarNotification) {
        if (Prefs.modo(this) != Prefs.MODO_CELULAR || !Prefs.avisosLigados(this)) return
        if (sbn.packageName !in Prefs.appsAvisos(this)) return
        if (Prefs.avisosSoNoCarro(this) && !(Prefs.noCarro(this) || GpsCelularService.ativo)) return
        val n = sbn.notification
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        if (n.flags and Notification.FLAG_ONGOING_EVENT != 0) return
        if (n.category == Notification.CATEGORY_PROGRESS || n.category == Notification.CATEGORY_CALL) return

        val ex = n.extras
        val nomeApp = nomeDoApp(sbn.packageName)
        var titulo = (ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)
            ?: ex.getCharSequence(Notification.EXTRA_TITLE))?.toString()?.trim() ?: ""
        var texto = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim() ?: ""

        // Conversas (MessagingStyle): pega só a última mensagem e quem mandou.
        @Suppress("DEPRECATION")
        val msgs = ex.getParcelableArray(Notification.EXTRA_MESSAGES)
        (msgs?.lastOrNull() as? Bundle)?.let { ultima ->
            ultima.getCharSequence("text")?.let { texto = it.toString().trim() }
            @Suppress("DEPRECATION")
            val quem = ultima.getCharSequence("sender")?.toString()
                ?: (if (Build.VERSION.SDK_INT >= 28) (ultima.getParcelable<Person>("sender_person"))?.name?.toString() else null)
            if (!quem.isNullOrBlank() && quem != titulo) titulo = if (titulo.isBlank()) quem else "$titulo · $quem"
        }

        if (texto.isBlank() || titulo.equals(nomeApp, ignoreCase = true)) return
        // O WhatsApp republica a mesma notificação várias vezes: manda só o que é novo.
        synchronized(ultimos) {
            if (ultimos[sbn.key] == texto) return
            ultimos[sbn.key] = texto
            if (ultimos.size > 200) ultimos.clear()
        }

        val app = sbn.packageName
        // foto do contato (ícone grande da notificação) e o ícone do app, pequenos, para a pílula do rádio
        val foto = try {
            @Suppress("DEPRECATION")
            val quem = (msgs?.lastOrNull() as? Bundle)?.let { if (Build.VERSION.SDK_INT >= 28) it.getParcelable<Person>("sender_person")?.icon else null }
            (quem ?: n.getLargeIcon())?.loadDrawable(this)?.let { png64(it, 96) }
        } catch (_: Exception) { null }
        val selo = synchronized(selos) { selos.getOrPut(app) { try { png64(packageManager.getApplicationIcon(app), 64) } catch (_: Exception) { "" } } }
        // botão "Responder" do WhatsApp (com campo de texto): guarda para responder pelo rádio
        val resp = n.actions?.firstOrNull { a -> a.remoteInputs?.any { it.allowFreeFormInput } == true }
        val chave = synchronized(acoes) {
            val k = "m" + (++contador)
            if (resp != null) { acoes[k] = resp; while (acoes.size > 60) acoes.remove(acoes.keys.first()) }
            k
        }
        trabalho.post {
            val msg = JSONObject()
                .put("tipo", "aviso")
                .put("chave", chave)
                .put("responder", resp != null)
                .put("app", app)
                .put("appNome", nomeApp)
                .put("titulo", titulo)
                .put("texto", texto)
            if (foto != null) msg.put("foto", foto)
            if (selo.isNotBlank()) msg.put("selo", selo)
            try {
                Interpretador.destinoNaMensagem(texto)?.let { msg.put("destino", it.paraJson()) }
            } catch (_: Exception) {}
            try { Rede.enviar(this, msg) } catch (e: Exception) { Log.w(TAG, "aviso não foi: $e") }
        }
    }

    /** Imagem pequena em PNG base64 (uma linha) para mandar junto com o aviso. */
    private fun png64(d: android.graphics.drawable.Drawable, lado: Int): String {
        val b = android.graphics.Bitmap.createBitmap(lado, lado, android.graphics.Bitmap.Config.ARGB_8888)
        val cv = android.graphics.Canvas(b); d.setBounds(0, 0, lado, lado); d.draw(cv)
        val out = java.io.ByteArrayOutputStream()
        b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
        return android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
    }

    private fun nomeDoApp(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) { pkg }

    companion object {
        private const val TAG = "CentralS10"
        private val acoes = LinkedHashMap<String, Notification.Action>()
        private val selos = HashMap<String, String>()
        private var contador = 0L

        /** Responde a mensagem [chave] com [texto] usando o botão "Responder" da notificação. */
        fun responder(c: Context, chave: String, texto: String): String? {
            val a = synchronized(acoes) { acoes[chave] } ?: return "a notificação já sumiu do celular"
            return try {
                val intent = android.content.Intent()
                val dados = Bundle()
                for (ri in a.remoteInputs) dados.putCharSequence(ri.resultKey, texto)
                android.app.RemoteInput.addResultsToIntent(a.remoteInputs, intent, dados)
                a.actionIntent.send(c, 0, intent)
                null
            } catch (e: Exception) { e.message ?: e.toString() }
        }

        /** O usuário já deu a permissão "Acesso às notificações"? */
        fun permitido(c: Context): Boolean {
            val lista = Settings.Secure.getString(c.contentResolver, "enabled_notification_listeners") ?: return false
            val eu = ComponentName(c, AvisosService::class.java).flattenToString()
            return lista.split(':').any { it == eu }
        }
    }
}
