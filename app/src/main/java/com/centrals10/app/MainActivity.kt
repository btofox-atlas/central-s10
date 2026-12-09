package com.centrals10.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.PowerManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject

/** Tela principal: escolhe o modo (celular ou rádio) e mostra os controles de cada um. */
class MainActivity : Activity() {
    private lateinit var raiz: LinearLayout
    private var versaoNova: Atualizador.Versao? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        raiz = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(40))
        }
        setContentView(Barras.afastar(ScrollView(this).apply { setBackgroundColor(Color.rgb(18, 24, 30)); addView(raiz) }))
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        tratarIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        tratarIntent(intent)
    }

    private fun tratarIntent(i: Intent?) {
        if (i?.getBooleanExtra(EXTRA_ABRIR_ULTIMO, false) == true) abrirUltimo()
        i?.getStringExtra(EXTRA_DESTINO)?.let { j ->
            i.removeExtra(EXTRA_DESTINO)
            try {
                Prefs.setUltimoDestino(this, j)
                Navegar.abrir(this, Destino.deJson(JSONObject(j)))
            } catch (_: Exception) {}
        }
    }

    private var statusGps: TextView? = null
    private val atualizarStatus = object : Runnable {
        override fun run() {
            if (Prefs.modo(this@MainActivity) == Prefs.MODO_RADIO) statusGps?.text = textoGpsRadio()
            raiz.postDelayed(this, 1000)
        }
    }

    override fun onResume() {
        super.onResume()
        montar()
        if (obdPendente) { obdPendente = false; buscarObd() }
        procurarAtualizacao(silencioso = true)
        raiz.postDelayed(atualizarStatus, 1000)
    }

    override fun onPause() {
        raiz.removeCallbacks(atualizarStatus)
        super.onPause()
    }

    private fun montar() {
        raiz.removeAllViews()
        statusGps = null
        when (Prefs.modo(this)) {
            Prefs.MODO_RADIO -> { RadioService.iniciar(this); InicioActivity.ajustarLauncher(this); telaRadio() }
            Prefs.MODO_CELULAR -> { InicioActivity.ajustarLauncher(this); telaCelular() }
            else -> telaEscolha()
        }
    }

    // ---------- Primeira vez ----------
    private fun telaEscolha() {
        titulo("Central S10")
        texto("Em qual aparelho este app está instalado?")
        botao("📱  Este é o CELULAR") { Prefs.setModo(this, Prefs.MODO_CELULAR); montar() }
        botao("🚗  Este é o RÁDIO (multimídia do carro)") { Prefs.setModo(this, Prefs.MODO_RADIO); montar() }
    }

    // ---------- Rádio ----------
    private fun telaRadio() {
        titulo("Central S10 · Rádio")
        val ip = Rede.meuIp()
        texto(if (ip != null) "✅ Esperando destinos do celular\nIP deste rádio: $ip" else "⚠️ Sem Wi-Fi: conecte o rádio na internet")
        val s10 = Prefs.ehS10(this)

        secao("Qual é o carro")
        linha(
            botaoPequeno((if (s10) "● " else "○ ") + "S10") { trocarCarro(Prefs.CARRO_S10) },
            botaoPequeno((if (!s10) "● " else "○ ") + "TR4 / outro") { trocarCarro(Prefs.CARRO_TR4) },
        )
        texto(if (s10) "S10: portas, luzes e setas pela rede da carroceria (vLinker MC+)."
              else "Outro carro: só os dados do motor pelo OBD (ELM327 Bluetooth). Sem portas, luzes e turbo.")

        secao("Tela inicial")
        botao("🏠  Abrir a tela inicial da S10") { startActivity(Intent(this, InicioActivity::class.java)) }
        botao("Usar como tela inicial do rádio") {
            try { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
            catch (_: Exception) { startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)) }
        }
        texto("Na lista, escolha \"Central S10 Início\" e \"Sempre\". O botão Início do rádio passa a abrir ela. " +
            "Para voltar à tela de fábrica, é só escolher a outra nessa mesma lista.")
        val musica = AvisosService.permitido(this)
        botao((if (musica) "✓ " else "") + "Deixar a tela inicial controlar a música") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }

        if (s10) {
        secao("Waze em cima, S10 embaixo")
        texto("Os destinos (do celular, das mensagens ou do botão 🧭 Destino) abrem o Waze na metade de cima da tela. " +
            "A tela inicial da S10 se ajusta embaixo. Para fechar o Waze: botão de apps recentes e arrastar o Waze para o lado.")
        botao("🧭  Abrir o Waze em cima agora") { TelaDividida.abrirWaze(this) }
        if (TelaDividida.resultado.isNotBlank()) texto("Último teste: " + TelaDividida.resultado)
        val uso = TelaDividida.temAcessoUso(this)
        botao((if (uso) "✓ " else "") + "Deixar a tela inicial saber quando o Waze fecha (Acesso ao uso)") {
            try { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) } catch (_: Exception) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }
        if (!uso) texto("Na lista, escolha Central S10 e ligue. Sem isso, toque em \"Mostrar a S10\" na tela inicial quando fechar o Waze.")
        texto("O que este rádio aceita:\n" + TelaDividida.diagnostico(this))
        if (!TelaDividida.flutuantePossivel(this)) {
            texto("Para tentar a janela flutuante: toque abaixo, procure e LIGUE \"Ativar janelas de forma livre\" " +
                "(ou \"Enable freeform windows\") e \"Forçar atividades a serem redimensionáveis\". Depois DESLIGUE e LIGUE o rádio e teste de novo.")
            botao("⚙  Abrir as opções do desenvolvedor") {
                try { startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
                catch (_: Exception) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
            }
        }

        }

        secao("Radares (reserva do Waze)")
        texto("Lista de radares do OpenStreetMap, baixada para a região onde o carro está. O Waze continua sendo o aviso principal.")
        val rm = Prefs.radarModo(this)
        botao((if (rm == Prefs.RADAR_ACIMA) "● " else "○ ") + "Avisar só se eu estiver acima do limite") { Prefs.setRadarModo(this, Prefs.RADAR_ACIMA); montar() }
        botao((if (rm == Prefs.RADAR_SEMPRE) "● " else "○ ") + "Avisar todo radar (pode repetir o Waze)") { Prefs.setRadarModo(this, Prefs.RADAR_SEMPRE); montar() }
        botao((if (rm == Prefs.RADAR_NAO) "● " else "○ ") + "Desligado") { Prefs.setRadarModo(this, Prefs.RADAR_NAO); montar() }
        texto(Radares.situacao)

        secao("Abrir a rota no")
        val nav = Prefs.appNav(this)
        linha(
            botaoPequeno((if (nav == Prefs.NAV_WAZE) "● " else "○ ") + "Waze") { Prefs.setAppNav(this, Prefs.NAV_WAZE); montar() },
            botaoPequeno((if (nav == Prefs.NAV_MAPS) "● " else "○ ") + "Google Maps") { Prefs.setAppNav(this, Prefs.NAV_MAPS); montar() },
        )
        if (Prefs.ultimoDestino(this) != null) botao("↩  Abrir o último destino de novo") { abrirUltimo() }

        secao("Permissões (uma vez só)")
        val sobrepor = Settings.canDrawOverlays(this)
        botao((if (sobrepor) "✓ " else "1. ") + "Deixar abrir o mapa sozinho") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        val instalar = Atualizador.podeInstalar(this)
        botao((if (instalar) "✓ " else "2. ") + "Deixar o app se atualizar") { startActivity(Atualizador.telaPermissao(this)) }

        secao("GPS do celular")
        statusGps = texto(textoGpsRadio())
        botao((if (GpsRadio.recebendo) "✓ " else "3. ") + "Escolher o Central S10 como \"app de local fictício\"") {
            try { startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
            catch (_: Exception) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }
        texto("Na tela que abrir, toque em \"Selecionar app de local fictício\" e escolha Central S10. " +
            "Assim o Waze usa o GPS do celular quando ele está no carro, e o do rádio quando não está.")

        secao(if (s10) "OBD (vLinker)" else "OBD (ELM327 Bluetooth)")
        texto(if (Obd.carroResponde) "🟢 " + Obd.estado else if (Obd.conectado) "🟡 " + Obd.estado else "⚪ " + Obd.estado)
        botao("📊  Abrir o painel OBD") { startActivity(Intent(this, PainelObdActivity::class.java)) }
        if (s10) {
            botao("🎧  Modo escuta (portas, luzes, pneus)") { startActivity(Intent(this, EscutaActivity::class.java)) }
            val avisosCarro = Prefs.avisosCarro(this)
            botao("Avisos do carro (porta aberta andando, seta esquecida, luzes acesas): " + if (avisosCarro) "SIM" else "NÃO") {
                Prefs.setAvisosCarro(this, !avisosCarro); montar()
            }
        } else {
            texto("Ligue a chave com o ELM327 na tomada OBD: o app procura o \"OBDII\" e conecta sozinho, sem precisar parear " +
                "(se o adaptador pedir senha, o app tenta 1234, 0000, 6789, 1111 e 8888).")
            botao("🔵  Abrir os ajustes de Bluetooth (só se precisar)") {
                try { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) } catch (_: Exception) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
            }
            pedirBluetooth()
        }
        val acessoPc = Prefs.acessoPc(this)
        botao("Acesso pelo PC na rede de casa: " + if (acessoPc) "SIM" else "NÃO") { Prefs.setAcessoPc(this, !acessoPc); montar() }
        val obdAuto = Prefs.obdAuto(this)
        botao("Conectar sozinho no adaptador: " + if (obdAuto) "SIM" else "NÃO") { Prefs.setObdAuto(this, !obdAuto); montar() }
        val campoObd = EditText(this).apply {
            hint = "Nome do adaptador"; setText(Prefs.obdNome(this@MainActivity))
            setTextColor(Color.WHITE); setHintTextColor(Color.GRAY)
        }
        raiz.addView(campoObd)
        botaoPequeno("Salvar nome do adaptador") {
            Prefs.setObdNome(this, campoObd.text.toString().trim().ifBlank { if (s10) "vLinker" else "OBD" }); montar()
        }.also { raiz.addView(it) }
        texto("Os dados ficam registrados no rádio (pasta Android/data/com.centrals10.app/files/obd) para investigar o painel apagando.")

        secao("Avisos do celular (WhatsApp…)")
        texto("As mensagens aparecem num cartão em cima do Waze" +
            if (Settings.canDrawOverlays(this)) "." else " (precisa da permissão 1 acima).")
        val mostrarTexto = Prefs.avisoTexto(this)
        botao("Mostrar o texto da mensagem: " + if (mostrarTexto) "SIM" else "NÃO (só quem mandou)") {
            Prefs.setAvisoTexto(this, !mostrarTexto); montar()
        }
        val voz = Prefs.avisoVoz(this)
        botao("Ler em voz alta: " + if (voz) "SIM" else "NÃO") { Prefs.setAvisoVoz(this, !voz); montar() }
        botaoPequeno("Mostrar um aviso de teste") {
            AvisoTela.mostrar(this, JSONObject().put("appNome", "Teste").put("titulo", "Central S10")
                .put("texto", "Assim aparecem as mensagens do celular.")
                .put("destino", Destino("Carambeí, PR").paraJson()))
        }.also { raiz.addView(it) }

        if (s10) {
        secao("Adaptador OBD (teste)")
        texto("Ligue o vLinker na tomada OBD com a chave ligada e toque abaixo. " +
            "Mostra se o Android do rádio enxerga o adaptador (só procura, não mexe no carro).")
        obdSaida = texto(obdTexto)
        botao("🔎  Procurar adaptador OBD (15 s)") { buscarObd() }
        }

        rodape()
    }

    private fun textoGpsRadio(): String = when {
        GpsRadio.erro != null -> "⚠️ " + GpsRadio.erro
        GpsRadio.recebendo -> "📡 Usando o GPS do celular (precisão %.0f m)".format(GpsRadio.ultimaPrecisao)
        else -> "Usando o GPS do próprio rádio (celular não está mandando)"
    }

    // ---------- Celular ----------
    private fun telaCelular() {
        titulo("Central S10 · Celular")
        texto("Em qualquer app (WhatsApp, Google Maps, Instagram…) toque em Compartilhar › \"Enviar p/ S10\". Ou digite aqui:")
        val campo = EditText(this).apply {
            hint = "Para onde? (endereço, link ou coordenadas)"
            setTextColor(Color.WHITE); setHintTextColor(Color.GRAY); textSize = 18f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        raiz.addView(campo, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val status = texto("")
        botao("🚗  Enviar para a S10") {
            val t = campo.text.toString()
            if (t.isBlank()) return@botao
            status.text = "Enviando…"
            emSegundoPlano({
                val d = Interpretador.interpretar(t)
                val r = Rede.enviar(this, d.paraJson())
                if (r.optBoolean("ok")) "Enviado ✓  ${d.descricao()}" else "Recusado: ${r.optString("erro")}"
            }) { status.text = it; if (it.startsWith("Enviado")) campo.setText("") }
        }

        secao("Música do rádio")
        texto("Controle o Spotify do rádio por aqui. No carro, a notificação do Central S10 também vira o controle (⏮ ⏯ ⏭).")
        val stMidia = texto("")
        fun midia(acao: String) {
            stMidia.text = "…"
            emSegundoPlano({
                val m = Rede.enviar(this, JSONObject().put("tipo", "midia").put("acao", acao)).optJSONObject("midia")
                    ?: return@emSegundoPlano "⚠️ Atualize o rádio"
                (if (m.optBoolean("tocando")) "▶ " else "⏸ ") + m.optString("titulo").ifBlank { "nada tocando" } +
                    m.optString("artista").let { if (it.isBlank()) "" else " · $it" }
            }) { stMidia.text = it }
        }
        linha(botaoPequeno("⏮") { midia("anterior") }, botaoPequeno("⏯") { midia("play") }, botaoPequeno("⏭") { midia("proxima") })
        midia("estado")

        secao("Rádio")
        val ipSalvo = Prefs.ipRadio(this)
        val info = texto(if (ipSalvo != null) "Último rádio encontrado: $ipSalvo" else "Rádio ainda não encontrado")
        botao("🔎  Testar conexão com o rádio") {
            info.text = "Procurando o rádio na rede…"
            emSegundoPlano({
                val r = Rede.enviar(this, JSONObject().put("tipo", "ping"))
                "✅ Rádio respondeu (${Prefs.ipRadio(this)}, versão ${r.optString("versao")})"
            }) { info.text = it }
        }
        val campoIp = EditText(this).apply {
            hint = "IP do rádio (só se não achar sozinho)"
            setText(ipSalvo ?: ""); setTextColor(Color.WHITE); setHintTextColor(Color.GRAY)
            inputType = InputType.TYPE_CLASS_PHONE
        }
        raiz.addView(campoIp)
        botaoPequeno("Salvar IP") { Prefs.setIpRadio(this, campoIp.text.toString().trim().ifBlank { null }); montar() }
            .also { raiz.addView(it) }

        secao("GPS do celular no rádio")
        texto("Quando o celular conecta no Bluetooth do carro, ele manda o GPS dele para o Waze do rádio.")
        val nomeCarro = Prefs.btCarroNome(this)
        botao((if (nomeCarro != null) "✓ Carro: $nomeCarro" else "1. Escolher o Bluetooth do carro")) { escolherCarro() }
        val temLoc = tem(Manifest.permission.ACCESS_FINE_LOCATION)
        val temFundo = Build.VERSION.SDK_INT < 29 || tem(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        botao((if (temLoc && temFundo) "✓ " else "2. ") + "Localização: \"Permitir o tempo todo\"") {
            if (!temLoc) requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 2)
            else if (!temFundo) requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 3)
        }
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        val semRestricao = pm.isIgnoringBatteryOptimizations(packageName)
        botao((if (semRestricao) "✓ " else "3. ") + "Bateria: sem restrição para este app") {
            @Suppress("BatteryLife")
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        }
        statusGps = texto(if (GpsCelularService.ativo) "📡 Mandando o GPS para o rádio agora" else "GPS desligado (liga sozinho no carro)")
        linha(
            botaoPequeno("▶ Mandar agora") { GpsCelularService.ligar(this); raiz.postDelayed({ montar() }, 800) },
            botaoPequeno("⏹ Parar") { GpsCelularService.desligar(this); raiz.postDelayed({ montar() }, 800) },
        )

        secao("Avisos no rádio")
        texto("As mensagens do WhatsApp aparecem na tela do rádio. Se tiver link de mapa, aparece \"Ir para lá\".")
        val leitura = AvisosService.permitido(this)
        botao((if (leitura) "✓ " else "1. ") + "Permitir ler as notificações") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        if (!leitura) texto("Se o Central S10 aparecer apagado: Configurações › Aplicativos › Central S10 › ⋮ (canto de cima) › " +
            "\"Permitir configurações restritas\", e tente de novo.")
        val apps = Prefs.appsAvisos(this)
        botao("Apps: " + apps.joinToString(", ") { nomeApp(it) }.ifBlank { "nenhum" }) { escolherApps() }
        val soCarro = Prefs.avisosSoNoCarro(this)
        botao("Só quando estiver no carro: " + if (soCarro) "SIM" else "NÃO (sempre)") {
            Prefs.setAvisosSoNoCarro(this, !soCarro); montar()
        }
        val ligados = Prefs.avisosLigados(this)
        botao("Avisos: " + if (ligados) "LIGADOS" else "DESLIGADOS") { Prefs.setAvisosLigados(this, !ligados); montar() }
        val stAviso = texto("")
        botaoPequeno("Mandar aviso de teste ao rádio") {
            stAviso.text = "Enviando…"
            emSegundoPlano({
                val r = Rede.enviar(this, JSONObject().put("tipo", "aviso").put("appNome", "Teste")
                    .put("titulo", "Celular").put("texto", "Se apareceu no rádio, os avisos funcionam ✓"))
                if (r.optBoolean("ok")) "✅ Enviado. Apareceu no rádio?" else "⚠️ O rádio recusou (atualize o rádio para a 0.3)"
            }) { stAviso.text = it }
        }.also { raiz.addView(it) }

        secao("Permissões (uma vez só)")
        val instalar = Atualizador.podeInstalar(this)
        botao((if (instalar) "✓ " else "") + "Deixar o app se atualizar") { startActivity(Atualizador.telaPermissao(this)) }

        rodape()
    }

    private fun tem(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun nomeApp(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) { pkg.substringAfterLast('.') }

    @Suppress("DEPRECATION")
    private fun escolherApps() {
        val principais = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val lista = packageManager.queryIntentActivities(principais, 0)
            .map { it.activityInfo.packageName to it.loadLabel(packageManager).toString() }
            .distinctBy { it.first }
            .filter { it.first != packageName }
            .sortedBy { it.second.lowercase() }
        val escolhidos = Prefs.appsAvisos(this).toMutableSet()
        val marcados = lista.map { it.first in escolhidos }.toBooleanArray()
        AlertDialog.Builder(this)
            .setTitle("Quais apps aparecem no rádio?")
            .setMultiChoiceItems(lista.map { it.second }.toTypedArray(), marcados) { _, i, marcado ->
                if (marcado) escolhidos += lista[i].first else escolhidos -= lista[i].first
            }
            .setPositiveButton("Salvar") { _, _ -> Prefs.setAppsAvisos(this, escolhidos); montar() }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private var obdSaida: TextView? = null
    private var obdTexto = ""
    private var obdPendente = false
    private fun buscarObd() {
        val faltam = if (Build.VERSION.SDK_INT >= 31)
            listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT).filterNot { tem(it) }
        else listOf(Manifest.permission.ACCESS_FINE_LOCATION).filterNot { tem(it) }
        if (faltam.isNotEmpty()) { requestPermissions(faltam.toTypedArray(), 5); return }
        ObdBusca.procurar(this) { obdTexto = it; obdSaida?.text = it }
    }

    @Suppress("MissingPermission")
    private fun escolherCarro() {
        if (Build.VERSION.SDK_INT >= 31 && !tem(Manifest.permission.BLUETOOTH_CONNECT)) {
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 4); return
        }
        val bt = (getSystemService(BLUETOOTH_SERVICE) as BluetoothManager).adapter
        val lista = bt?.bondedDevices?.toList()?.sortedBy { it.name ?: "" } ?: emptyList()
        if (lista.isEmpty()) { texto("Nenhum aparelho Bluetooth pareado."); return }
        AlertDialog.Builder(this)
            .setTitle("Qual é o Bluetooth do rádio da S10?")
            .setItems(lista.map { it.name ?: it.address }.toTypedArray()) { _, i ->
                Prefs.setBtCarro(this, lista[i].address, lista[i].name ?: lista[i].address)
                montar()
            }
            .show()
    }

    override fun onRequestPermissionsResult(codigo: Int, permissoes: Array<out String>, resultados: IntArray) {
        super.onRequestPermissionsResult(codigo, permissoes, resultados)
        val ok = resultados.isNotEmpty() && resultados.all { it == PackageManager.PERMISSION_GRANTED }
        when {
            codigo == 4 && ok -> escolherCarro()
            codigo == 5 && ok -> obdPendente = true   // procura depois que a tela voltar (onResume)
            codigo == 5 -> obdTexto = "⚠️ Sem a permissão de localização/Bluetooth o Android não deixa procurar."
            else -> montar()
        }
    }

    private fun trocarCarro(c: String) {
        if (c == Prefs.carro(this)) return
        Prefs.setCarro(this, c)
        Prefs.setCanalTeste(this, c == Prefs.CARRO_S10)
        Obd.reiniciar(this)      // reconecta do jeito certo (BLE x clássico)
        montar()
    }

    /** Android 12+: a permissão "Dispositivos próximos" para usar o adaptador OBD. */
    private fun pedirBluetooth() {
        if (Build.VERSION.SDK_INT < 31) return
        val faltam = listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN).filterNot { tem(it) }
        if (faltam.isNotEmpty()) botao("Permitir o Bluetooth (dispositivos próximos)") { requestPermissions(faltam.toTypedArray(), 6) }
    }

    // ---------- Comum ----------
    private fun rodape() {
        secao("App")
        val v = versaoNova
        if (v != null) {
            botao("⬇  Atualizar para ${v.nome}") { atualizar(v) }
        }
        val st = texto("Versão ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})" +
            if (!Atualizador.configurado) "\nAtualização automática ainda não configurada" else "")
        botao("Procurar atualização agora") { st.text = "Procurando…"; procurarAtualizacao(silencioso = false, status = st) }
        val teste = Prefs.canalTeste(this)
        botaoPequeno("Receber versões de teste: " + if (teste) "SIM" else "NÃO (só as já testadas)") {
            Prefs.setCanalTeste(this, !teste); montar()
        }.also { raiz.addView(it) }
        botaoPequeno("Trocar modo (celular/rádio)") { Prefs.setModo(this, null); montar() }.also { raiz.addView(it) }
    }

    private fun procurarAtualizacao(silencioso: Boolean, status: TextView? = null) {
        emSegundoPlano({
            val v = Atualizador.verificar(this)
            versaoNova = v
            if (v != null) "Versão nova: ${v.nome}" else "Você está na versão mais nova"
        }) { msg ->
            if (!silencioso) status?.text = msg
            if (versaoNova != null) montar()
        }
    }

    private fun atualizar(v: Atualizador.Versao) {
        if (!Atualizador.podeInstalar(this)) { startActivity(Atualizador.telaPermissao(this)); return }
        val st = texto("Baixando ${v.nome}…")
        emSegundoPlano({ Atualizador.baixarEInstalar(this, v); "Toque em Instalar na janela do Android" }) { st.text = it }
    }

    private fun abrirUltimo() {
        val s = Prefs.ultimoDestino(this) ?: return
        try { Navegar.abrir(this, Destino.deJson(JSONObject(s))) } catch (_: Exception) {}
    }

    private fun emSegundoPlano(trabalho: () -> String, fim: (String) -> Unit) {
        Thread {
            val r = try { trabalho() } catch (e: Exception) { "⚠️ " + (e.message ?: e.toString()) }
            runOnUiThread { if (!isFinishing) fim(r) }
        }.start()
    }

    // ---------- Pecinhas da tela ----------
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun titulo(t: String) = TextView(this).apply {
        text = t; textSize = 26f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
        setPadding(0, 0, 0, dp(12))
    }.also { raiz.addView(it) }

    private fun secao(t: String) = TextView(this).apply {
        text = t.uppercase(); textSize = 13f; setTextColor(Color.rgb(61, 220, 132)); typeface = Typeface.DEFAULT_BOLD
        setPadding(0, dp(22), 0, dp(6))
    }.also { raiz.addView(it) }

    private fun texto(t: String) = TextView(this).apply {
        text = t; textSize = 17f; setTextColor(Color.rgb(220, 225, 230)); setPadding(0, dp(4), 0, dp(8))
    }.also { raiz.addView(it) }

    private fun botao(t: String, acao: () -> Unit) = Button(this).apply {
        text = t; textSize = 18f; isAllCaps = false; gravity = Gravity.START or Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(14))
        setOnClickListener { acao() }
    }.also {
        raiz.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(6) })
    }

    private fun botaoPequeno(t: String, acao: () -> Unit) = Button(this).apply {
        text = t; textSize = 16f; isAllCaps = false
        setOnClickListener { acao() }
    }

    private fun linha(vararg vs: View) {
        val l = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        vs.forEach { l.addView(it, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)) }
        raiz.addView(l)
    }

    companion object {
        const val EXTRA_ABRIR_ULTIMO = "abrir_ultimo"
        const val EXTRA_DESTINO = "destino"
    }
}
