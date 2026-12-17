package com.centrals10.app

import android.content.Context
import android.util.Log
import java.io.File
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder

/**
 * Acesso pelo PC na rede de casa (porta 47822): baixar os registros do OBD e da escuta,
 * ver o estado e mandar comandos de LEITURA para o adaptador (lista fechada em Escuta.permitido).
 * Nada aqui apaga código ou muda o carro.
 */
object ServidorPc {
    const val PORTA = 47822
    private var socket: ServerSocket? = null
    private lateinit var app: Context

    fun iniciar(c: Context) {
        app = c.applicationContext
        if (socket != null) return
        Thread({
            try {
                val s = ServerSocket(PORTA); socket = s
                while (!s.isClosed) {
                    val cli = s.accept()
                    Thread({ atender(cli) }, "pc").apply { isDaemon = true; start() }
                }
            } catch (e: Exception) { Log.w("CentralS10", "ServidorPc: $e") }
            socket = null
        }, "servidor-pc").apply { isDaemon = true; start() }
    }

    fun parar() { try { socket?.close() } catch (_: Exception) {}; socket = null }

    private fun pasta() = File(app.getExternalFilesDir(null), "obd")

    private fun atender(cli: Socket) {
        cli.use { s ->
            try {
                s.soTimeout = 15_000
                val ent = s.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                val pedido = ent.readLine() ?: return
                while (true) { val h = ent.readLine() ?: break; if (h.isEmpty()) break }
                val alvo = pedido.split(' ').getOrNull(1) ?: "/"
                val caminho = alvo.substringBefore('?')
                val q = alvo.substringAfter('?', "").split('&').filter { it.contains('=') }
                    .associate { URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
                val saida = s.getOutputStream()
                fun texto(cod: Int, t: String) {
                    val b = t.toByteArray(Charsets.UTF_8)
                    saida.write("HTTP/1.0 $cod OK\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    saida.write(b); saida.flush()
                }
                if (!Prefs.acessoPc(app)) { texto(403, "Acesso pelo PC desligado no app Central S10."); return }
                try {
                    when (caminho) {
                        "/estado" -> texto(200, buildString {
                            append("estado: ").append(Obd.estado).append('\n')
                            append("conectado: ").append(Obd.conectado).append("  carro: ").append(Obd.carroResponde)
                                .append("  protocolo: ").append(Obd.protocolo).append("  escutando: ").append(Obd.escutando).append('\n')
                            append("ultimo erro: ").append(Obd.ultimoErro ?: "-").append('\n')
                            append("versao: ").append(BuildConfig.VERSION_NAME).append('\n')
                            append("inicio padrao: ").append(InicioActivity.inicioPadrao(app)).append('\n')
                            append("carro: ").append(Prefs.carro(app)).append("  adaptador: ").append(Prefs.obdNome(app))
                                .append("  senha usada: ").append(Obd.senhaUsada ?: "-").append("  android: ").append(android.os.Build.VERSION.SDK_INT).append('\n')
                            val e = Carroceria.estado
                            append("carroceria: ").append(Carroceria.resumo(e, System.currentTimeMillis()) ?: "?")
                                .append("  portas=").append(e.portas.joinToString(",")).append('\n')
                            append("rede: vel=").append(e.velCan?.let { "%.1f".format(it) }).append(" rpm=").append(e.rpmCan?.toInt())
                                .append(" freio_mao=").append(e.freioMao).append(" cinto=").append(e.cinto).append(" baixo=").append(e.farolBaixo)
                                .append(" pneus_kPa=").append(e.pneus?.joinToString(",")).append('\n')
                            Obd.valores.toSortedMap().forEach { (k, v) -> append(k).append(" = ").append(v).append('\n') }
                        })
                        "/arquivos" -> texto(200, (pasta().listFiles() ?: emptyArray()).sortedBy { it.name }
                            .joinToString("\n") { "${it.name}\t${it.length()}" })
                        "/arquivo" -> {
                            val nome = q["n"] ?: ""
                            val f = File(pasta(), nome)
                            if (!Regex("^[\\w.-]+$").matches(nome) || !f.isFile) { texto(404, "não achei"); return }
                            saida.write("HTTP/1.0 200 OK\r\nContent-Type: application/octet-stream\r\nContent-Length: ${f.length()}\r\nConnection: close\r\n\r\n".toByteArray())
                            f.inputStream().use { it.copyTo(saida) }; saida.flush()
                        }
                        "/cmd" -> texto(200, Obd.comando(q["c"] ?: ""))
                        "/sinais" -> texto(200, SinaisCentral.arquivo(app).let { if (it.isFile) it.readText().takeLast(60_000) else "(vazio)" })
                        "/ajustes" -> texto(200, SinaisCentral.foto(app))
                        "/btteste" -> { BtTeste.iniciar(app, true, (q["s"] ?: "90").toIntOrNull() ?: 90); texto(200, "teste Bluetooth ligado") }
                        "/btlog" -> texto(200, BtTeste.texto())
                        "/internetbt" -> {
                            when (q["acao"]) { "ligar" -> InternetBt.testar(app, (q["s"] ?: "60").toIntOrNull() ?: 60); "desligar" -> InternetBt.parar(app) }
                            texto(200, InternetBt.texto(app))
                        }
                        "/diario" -> texto(200, Diario.texto())
                        "/logsis" -> {
                            q["bruto"]?.toIntOrNull()?.let { LogSistema.pedirBruto(it) }
                            texto(200, LogSistema.texto(app))
                        }
                        "/nuvem" -> {
                            q["url"]?.let { Prefs.setDiarioUrl(app, it.takeIf { u -> u.startsWith("https://") }) }
                            if (q["enviar"] != null || q["url"] != null) DiarioNuvem.enviarJa()
                            texto(200, DiarioNuvem.texto(app))
                        }
                        "/atualizar" -> { Diario.anotar("atualização: procurada pelo PC"); Atualizador.verificarEmSegundoPlano(app); texto(200, "procurando atualização (veja /diario)") }
                        "/wifi" -> texto(200, InternetBt.sinalWifi(app))
                        "/tela3d" -> texto(200, InicioActivity.diagnostico3d())
                        "/usos" -> texto(200, Investiga.usos(app, (q["h"] ?: "3").toIntOrNull() ?: 3))
                        "/pacotes" -> texto(200, Investiga.pacotes(app))
                        "/apk" -> {
                            val f = Investiga.apk(app, q["p"] ?: "") ?: run { texto(404, "não achei / sem leitura"); return }
                            saida.write("HTTP/1.0 200 OK\r\nContent-Type: application/octet-stream\r\nContent-Length: ${f.length()}\r\nConnection: close\r\n\r\n".toByteArray())
                            f.inputStream().use { it.copyTo(saida) }; saida.flush()
                        }
                        "/escuta" ->texto(200, Obd.escutaRemota(q["p"] ?: "", (q["s"] ?: "10").toIntOrNull() ?: 10))
                        else -> texto(200, "Central S10 - acesso pelo PC (só leitura)\n" +
                            "/estado  /arquivos  /arquivo?n=NOME  /cmd?c=ATI;STI  /escuta?p=61&s=10\n")
                    }
                } catch (e: Exception) { texto(500, "erro: ${e.message}") }
            } catch (_: Exception) {}
        }
    }
}
