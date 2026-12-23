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
    private lateinit var nav: LinearLayout
    private var versaoNova: Atualizador.Versao? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (irParaInicioSeORadioAbriu(intent, savedInstanceState != null)) return
        Estilo.aplicarCorSistema(this)
        raiz = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(40))
        }
        nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setBackgroundColor(Estilo.CARTAO); visibility = View.GONE
        }
        val tudo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(Estilo.FUNDO)
            addView(ScrollView(this@MainActivity).apply { addView(raiz) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(nav, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        setContentView(Barras.afastar(tudo))
        pedirNotificacoes()
        tratarIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (irParaInicioSeORadioAbriu(intent)) return
        tratarIntent(intent)
    }

    /**
     * Rádio: ao ligar a chave o sistema reabre o app pelo ícone (que cai nos ajustes) uns segundos depois.
     * Até 20 s depois do app subir OU da chave ligar, o ícone leva para a tela inicial (15/12/2026: o app subiu
     * com a chave ainda desligada e o rádio reabriu o ícone 28 s depois: ficava nos ajustes).
     */
    private fun irParaInicioSeORadioAbriu(i: Intent?, restaurada: Boolean = false): Boolean {
        if (Prefs.modo(this) != Prefs.MODO_RADIO) return false
        // Pelo ícone = categoria LAUNCHER ou o atalho LancadorS10/LancadorTr4 (o rádio pode abrir o atalho sem a categoria,
        // ou restaurar a tela antiga: 15/12 o "ícone ao ligar" nunca apareceu no diário). Os botões da Central abrem a
        // MainActivity direto, sem isso.
        val doIcone = i?.hasCategory(Intent.CATEGORY_LAUNCHER) == true || i?.component?.className?.contains("Lancador") == true
        Diario.anotar("ajustes abertos: ícone=$doIcone restaurada=$restaurada recém-ligado=${AcordarReceiver.recemLigado()} " +
            "(${i?.component?.className?.substringAfterLast('.')}, ${i?.categories}, ${i?.action?.substringAfterLast('.')})")
        if (!doIcone || !AcordarReceiver.recemLigado()) return false
        Diario.anotar("ícone ao ligar: indo para a tela inicial")
        startActivity(Intent(this, InicioActivity::class.java))
        finish()
        return true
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
        // Na aba Música não remonta (a tela de voz do Google volta para cá e a busca continua na mesma tela).
        if (!(aba == "musica" && raiz.childCount > 0 && Prefs.modo(this) == Prefs.MODO_CELULAR)) montar()
        if (voltandoDoSom) {
            voltandoDoSom = false
            AlertDialog.Builder(this)
                .setTitle("Configurou o som separado?")
                .setMessage("O WhatsApp ficou com o dispositivo de áudio \"Telefone\"?")
                .setPositiveButton("Sim, configurei") { _, _ -> Prefs.setSomSeparadoFeito(this, true); montar() }
                .setNegativeButton("Ainda não", null)
                .show()
        }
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
        raiz.setPadding(dp(20), dp(20), dp(20), dp(40))
        nav.visibility = View.GONE
        statusGps = null
        when (Prefs.modo(this)) {
            Prefs.MODO_RADIO -> { RadioService.iniciar(this); InicioActivity.ajustarLauncher(this); telaRadio() }
            Prefs.MODO_CELULAR -> { InicioActivity.ajustarLauncher(this); telaCelular() }
            else -> telaEscolha()
        }
    }

    // ---------- Primeira vez ----------
    private fun telaEscolha() {
        titulo("Central")
        texto("Em qual aparelho este app está instalado?")
        botao("Este é o CELULAR") { Prefs.setModo(this, Prefs.MODO_CELULAR); montar() }
        botao("Este é o RÁDIO (multimídia do carro)") { Prefs.setModo(this, Prefs.MODO_RADIO); montar() }
    }

    // ---------- Rádio ----------
    /** Seção aberta nos ajustes do rádio (null = lista de seções). */
    private var paginaRadio: String? = null

    /** Android 13+: explica antes de pedir a permissão de notificações, e só se ela ainda faltar. */
    private fun pedirNotificacoes() {
        val perm = "android.permission.POST_NOTIFICATIONS"
        if (Build.VERSION.SDK_INT < 33 || checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED) return
        if (pediuNotificacoes) return
        pediuNotificacoes = true
        AlertDialog.Builder(this)
            .setTitle("Permitir notificações?")
            .setMessage(if (Prefs.modo(this) == Prefs.MODO_RADIO) "Para mostrar os avisos do carro e o aviso fixo da Central (que abre os ajustes)."
                else "Para mostrar o controle de música e o aviso de \"GPS para o rádio\" enquanto está no carro.")
            .setPositiveButton("Continuar") { _, _ -> requestPermissions(arrayOf(perm), 1) }
            .setNegativeButton("Agora não", null)
            .show()
    }

    private fun abrirPagina(p: String?) {
        paginaRadio = p; montar()
        (raiz.parent as? ScrollView)?.scrollTo(0, 0)
        Barras.tirarVoltar(this, registroVoltar)
        registroVoltar = if (p != null) Barras.aoVoltar(this) { abrirPagina(null) } else null
    }
    private var registroVoltar: Any? = null
    private var pediuNotificacoes = false

    @Deprecated("")
    override fun onBackPressed() {
        if (Prefs.modo(this) == Prefs.MODO_RADIO && paginaRadio != null) abrirPagina(null)
        else @Suppress("DEPRECATION") super.onBackPressed()
    }

    /** Linha do menu: ícone, nome, como está agora e "›". */
    private fun itemMenu(icone: String, nome: String, resumo: String, pagina: String) {
        val l = Estilo.linha(this, nome, resumo) { abrirPagina(pagina) }
        ((l.getChildAt(0) as? LinearLayout)?.getChildAt(0) as? TextView)?.let { Icones.antes(it, icone, Estilo.AZUL) }
        l.background = Estilo.fundoCartao(this, Estilo.CARTAO, 12f)
        l.setPadding(dp(16), dp(10), dp(16), dp(10))
        raiz.addView(l, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
    }

    private fun telaRadio() {
        val s10 = Prefs.ehS10(this)
        val p = paginaRadio
        if (p == null) { menuRadio(s10); return }
        val nomes = mapOf("carro" to "Carro e tela inicial", "waze" to "Waze, rota e radares", "gps" to "GPS do celular",
            "obd" to "OBD (adaptador do carro)", "internet" to "Internet do celular pelo Bluetooth", "avisos" to "Avisos do celular (WhatsApp)",
            "musica" to "Música e voz", "permissoes" to "Permissões", "app" to "Atualização e app")
        botaoPequeno("‹  Voltar") { abrirPagina(null) }.also {
            raiz.addView(it, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        }
        titulo(nomes[p] ?: "Ajustes")
        when (p) {
            "carro" -> paginaCarro(s10)
            "waze" -> paginaWaze(s10)
            "gps" -> paginaGps()
            "obd" -> paginaObd(s10)
            "internet" -> paginaInternet()
            "avisos" -> paginaAvisos()
            "musica" -> paginaMusica(s10)
            "permissoes" -> paginaPermissoes()
            "app" -> rodape()
        }
    }

    private fun menuRadio(s10: Boolean) {
        titulo("Central ${Prefs.nomeCarro(this)} · Ajustes")
        val ip = Rede.meuIp()
        texto(if (ip != null) "Rádio no Wi-Fi · IP $ip" else "Sem Wi-Fi: conecte o rádio na internet")
        versaoNova?.let { v -> botao("Atualizar para ${v.nome}") { atualizar(v) } }

        val sobrepor = Settings.canDrawOverlays(this); val instalar = Atualizador.podeInstalar(this)
        val faltam = listOf(sobrepor, instalar).count { !it }
        itemMenu("central", "Carro e tela inicial", (if (s10) "S10" else "TR4 / outro") + " · escolher a tela inicial", "carro")
        itemMenu("waze", "Waze, rota e radares", "Rota no " + (if (Prefs.appNav(this) == Prefs.NAV_MAPS) "Google Maps" else "Waze") +
            " · radares: " + when (Prefs.radarModo(this)) { Prefs.RADAR_SEMPRE -> "todos"; Prefs.RADAR_NAO -> "desligado"; else -> "só acima do limite" }, "waze")
        itemMenu("destino", "GPS do celular", textoGpsRadio(), "gps")
        itemMenu("obd", "OBD (adaptador do carro)", Obd.estado, "obd")
        itemMenu("bluetooth", "Internet do celular pelo Bluetooth", InternetBt.estado, "internet")
        itemMenu("msg", "Avisos do celular (WhatsApp)", "Ler em voz alta: " + (if (Prefs.avisoVoz(this)) "SIM" else "NÃO") +
            " · mãos livres: " + (if (Prefs.maosLivres(this)) "SIM" else "NÃO"), "avisos")
        itemMenu("musica", "Música e voz", "Spotify " + (if (Spotify.logado(this)) "conectado" else "não conectado") +
            (if (s10) " · assistente NAVI" else ""), "musica")
        itemMenu("ok", "Permissões", if (faltam == 0) "Tudo certo" else "Falta $faltam", "permissoes")
        itemMenu("baixar", "Atualização e app", "Versão ${BuildConfig.VERSION_NAME}" + (versaoNova?.let { " · nova: ${it.nome}" } ?: ""), "app")
    }

    private fun paginaCarro(s10: Boolean) {
        secao("Qual é o carro")
        linha(
            botaoPequeno((if (s10) "● " else "○ ") + "S10") { trocarCarro(Prefs.CARRO_S10) },
            botaoPequeno((if (!s10) "● " else "○ ") + "TR4 / outro") { trocarCarro(Prefs.CARRO_TR4) },
        )
        texto(if (s10) "S10: portas, luzes e setas pela rede da carroceria (vLinker MC+)."
              else "Outro carro: só os dados do motor pelo OBD (ELM327 Bluetooth). Sem portas, luzes e turbo.")

        if (s10) {
            secao("Portão pelo GPS")
            val pg = Prefs.portaoGps(this)
            botao("Perguntar \"Abrir o portão?\" ao chegar: " + if (pg) "SIM" else "NÃO") { Prefs.setPortaoGps(this, !pg); montar() }
            val lugares = PortaoGps.COM_PORTAO.filter { Prefs.lugar(this, it) != null }
            texto(when {
                Prefs.portaoWidget(this) == 0 -> "Falta ligar o painel de portões na tela inicial (botão Portões)."
                lugares.isEmpty() -> "Nenhum lugar guardado. Parado em frente ao portão, aperte NAVI e diga \"aqui é minha casa\" ou \"aqui é o barracão\"."
                else -> "Lugares guardados: " + lugares.joinToString(", ") { if (it == "barracao") "barracão" else it } +
                    ". Pergunta uma vez (casa a ${PortaoGps.PERTO_CASA.toInt()} m, barracão a ${PortaoGps.PERTO.toInt()} m); só abre se você disser \"sim\" ou tocar em Abrir."
            })
        }

        secao("Tela inicial")
        botao("Abrir a tela inicial da ${Prefs.nomeCarro(this)}") { startActivity(Intent(this, InicioActivity::class.java)) }
        botao("Usar como tela inicial do rádio") {
            try { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
            catch (_: Exception) { startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)) }
        }
        texto("Na lista, escolha \"Central Início\" e \"Sempre\". O botão Início do rádio passa a abrir ela. " +
            "Para voltar à tela de fábrica, é só escolher a outra nessa mesma lista.")
        val musica = AvisosService.permitido(this)
        botao((if (musica) "✓ " else "") + "Deixar a tela inicial controlar a música") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
    }

    /** Vai para a tela inicial e abre o Waze pequeno por cima dela (voltar para a tela inicial depois escondia o Waze). */
    private fun testarWazePequeno(escondido: Boolean) {
        val app = applicationContext
        startActivity(Intent(this, InicioActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ TelaDividida.abrirWazePequeno(app, escondido) }, 800)
    }

    private fun paginaWaze(s10: Boolean) {
        secao("Abrir a rota no")
        val nav = Prefs.appNav(this)
        linha(
            botaoPequeno((if (nav == Prefs.NAV_WAZE) "● " else "○ ") + "Waze") { Prefs.setAppNav(this, Prefs.NAV_WAZE); montar() },
            botaoPequeno((if (nav == Prefs.NAV_MAPS) "● " else "○ ") + "Google Maps") { Prefs.setAppNav(this, Prefs.NAV_MAPS); montar() },
        )
        if (Prefs.ultimoDestino(this) != null) botao("↩  Abrir o último destino de novo") { abrirUltimo() }

        if (s10) {
            secao("Waze em cima, S10 embaixo")
            texto("Os destinos (do celular, das mensagens ou do botão Destino) abrem o Waze na metade de cima da tela. " +
                "A tela inicial da S10 se ajusta embaixo. Para fechar o Waze: botão de apps recentes e arrastar o Waze para o lado.")
            botao("Abrir o Waze em cima agora") { TelaDividida.abrirWaze(this) }
            secao("Teste: Waze pequeno (sem rota)")
            texto("Abre o Waze numa janelinha só para avisar radar e polícia. Depois mande um destino e veja se ele " +
                "cresce para cima, fica pequeno ou fecha. Conte o que viu: o diário anota a hora de cada passo.")
            linha(
                botaoPequeno("Quadrado no canto") { testarWazePequeno(false) },
                botaoPequeno("Tirinha na borda") { testarWazePequeno(true) },
            )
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
                botao("Abrir as opções do desenvolvedor") {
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
    }

    private fun paginaGps() {
        statusGps = texto(textoGpsRadio())
        botao((if (GpsRadio.recebendo) "✓ " else "") + "Escolher o Central S10 como \"app de local fictício\"") {
            try { startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
            catch (_: Exception) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }
        texto("Na tela que abrir, toque em \"Selecionar app de local fictício\" e escolha Central S10. " +
            "Assim o Waze usa o GPS do celular quando ele está no carro, e o do rádio quando não está.")
    }

    private fun paginaObd(s10: Boolean) {
        texto(Obd.estado)
        botao("Abrir o painel OBD") { startActivity(Intent(this, PainelObdActivity::class.java)) }
        val obdAuto = Prefs.obdAuto(this)
        botao("Conectar sozinho no adaptador: " + if (obdAuto) "SIM" else "NÃO") { Prefs.setObdAuto(this, !obdAuto); montar() }
        if (s10) {
            val avisosCarro = Prefs.avisosCarro(this)
            botao("Avisos do carro (porta aberta andando, seta esquecida, luzes acesas): " + if (avisosCarro) "SIM" else "NÃO") {
                Prefs.setAvisosCarro(this, !avisosCarro); montar()
            }
            botao("Modo escuta (portas, luzes, pneus)") { startActivity(Intent(this, EscutaActivity::class.java)) }
        } else {
            texto("Ligue a chave com o ELM327 na tomada OBD: o app procura o \"OBDII\" e conecta sozinho, sem precisar parear " +
                "(se o adaptador pedir senha, o app tenta 1234, 0000, 6789, 1111 e 8888).")
            botao("Abrir os ajustes de Bluetooth (só se precisar)") {
                try { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) } catch (_: Exception) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
            }
            pedirBluetooth()
        }

        secao("Nome do adaptador")
        val campoObd = EditText(this).apply {
            hint = "Nome do adaptador"; setText(Prefs.obdNome(this@MainActivity))
            setTextColor(Color.WHITE); setHintTextColor(Color.GRAY)
        }
        raiz.addView(campoObd)
        botaoPequeno("Salvar nome do adaptador") {
            Prefs.setObdNome(this, campoObd.text.toString().trim().ifBlank { if (s10) "vLinker" else "OBD" }); montar()
        }.also { raiz.addView(it) }

        if (s10) {
            secao("Procurar o adaptador (teste)")
            texto("Ligue o vLinker na tomada OBD com a chave ligada e toque abaixo. " +
                "Mostra se o Android do rádio enxerga o adaptador (só procura, não mexe no carro).")
            obdSaida = texto(obdTexto)
            botao("Procurar adaptador OBD (15 s)") { buscarObd() }
        }
        texto("Os dados ficam registrados no rádio (pasta Android/data/com.centrals10.app/files/obd).")
    }

    private fun paginaInternet() {
        texto(InternetBt.estado)
        val netBt = Prefs.netBt(this)
        botao("Usar a internet do celular quando o Wi-Fi cair: " + if (netBt) "SIM" else "NÃO") { Prefs.setNetBt(this, !netBt); montar() }
        botao("Testar agora (liga por 1 minuto)") {
            InternetBt.testar(this, 60)
            android.widget.Toast.makeText(this, "Ligando a internet do celular por 1 minuto…", android.widget.Toast.LENGTH_LONG).show()
        }
        secao("Preparar (uma vez só)")
        botao("1. Parear o celular no Bluetooth do rádio") {
            try { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) } catch (_: Exception) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }
        texto("Na tela que abrir, toque em parear um novo aparelho e escolha o celular. No celular, aceite o pareamento.")
        botao("2. Celular: " + (InternetBt.celular(this)?.name ?: "escolher")) {
            val lista = InternetBt.pareados()
            if (lista.isEmpty()) { android.widget.Toast.makeText(this, "Nenhum aparelho pareado ainda (passo 1)", android.widget.Toast.LENGTH_LONG).show(); return@botao }
            AlertDialog.Builder(this).setTitle("Qual é o celular?")
                .setItems(lista.map { (it.name ?: "?") + "  " + it.address }.toTypedArray()) { _, i -> Prefs.setNetBtAparelho(this, lista[i].address); montar() }
                .show()
        }
        texto("3. No celular: Configurações > Conexões > Roteador Wi-Fi e ancoragem > Ancoragem Bluetooth: ligar (e deixar ligada).")
    }

    private fun paginaAvisos() {
        texto("As mensagens aparecem numa pílula em cima da tela (embaixo do Waze no modo Waze). Tocar abre as respostas; segurar o dedo liga/desliga a leitura em voz alta" +
            if (Settings.canDrawOverlays(this)) "." else " (precisa da permissão \"Deixar abrir o mapa sozinho\", em Permissões).")
        val mostrarTexto = Prefs.avisoTexto(this)
        botao("Mostrar o texto da mensagem: " + if (mostrarTexto) "SIM" else "NÃO (só quem mandou)") {
            Prefs.setAvisoTexto(this, !mostrarTexto); montar()
        }
        val voz = Prefs.avisoVoz(this)
        botao("Ler as mensagens em voz alta: " + if (voz) "SIM" else "NÃO") {
            Prefs.setAvisoVoz(this, !voz); if (voz) Prefs.setMaosLivres(this, false); montar() }
        val maos = Prefs.maosLivres(this)
        botao("Mãos livres (lê, pergunta \"quer responder?\" e escuta): " + if (maos) "SIM" else "NÃO") {
            Prefs.setMaosLivres(this, !maos); if (!maos) Prefs.setAvisoVoz(this, true)
            if (!maos && !Ditado.temMicrofone(this)) requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 32)
            montar() }
        if (!Ditado.temMicrofone(this)) botaoPequeno("Permitir o microfone (para responder falando)") {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 32) }.also { raiz.addView(it) }
        botaoPequeno("Mostrar avisos de teste") {
            val m = Mensagens.adicionar(JSONObject().put("app", "teste").put("appNome", "Teste").put("chave", "teste").put("responder", true).put("titulo", "Maria")
                .put("texto", "Assim aparecem as mensagens do celular. Toque para ver as respostas."))
            AvisoTela.mostrar(this, JSONObject().put("appNome", "Teste").put("titulo", "Maria")
                .put("texto", "Assim aparecem as mensagens do celular. Toque para ver as respostas."), m)
            Pilulas.mostrar(this, Pilulas.Aviso("Seta ligada", "Exemplo de alerta do Vigia (atenção)", Pilulas.Nivel.ATENCAO, "seta"))
            Pilulas.mostrar(this, Pilulas.Aviso("Porta aberta andando", "Exemplo de perigo: só some no ✕", Pilulas.Nivel.PERIGO, "porta"))
        }.also { raiz.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(6) }) }
    }

    private fun paginaMusica(s10: Boolean) {
        botao(if (Spotify.logado(this)) "Spotify conectado (entrar de novo)" else "Entrar no Spotify") {
            startActivity(Intent(this, SpotifyLoginActivity::class.java))
        }
        val continuar = Prefs.continuarMusica(this)
        botao("Continuar a música ao ligar o carro: " + if (continuar) "SIM" else "NÃO") {
            Prefs.setContinuarMusica(this, !continuar); montar()
        }
        val volLigar = Prefs.volumeLigar(this)
        val volMax = (getSystemService(AUDIO_SERVICE) as android.media.AudioManager).getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
        texto("Volume da música ao ligar o carro: " + if (volLigar <= 0) "não mexer" else "${volLigar.coerceAtMost(volMax)} de $volMax")
        linha(
            botaoPequeno("−") { Prefs.setVolumeLigar(this, (volLigar.coerceAtMost(volMax) - 1).coerceAtLeast(0)); montar() },
            botaoPequeno("+") { Prefs.setVolumeLigar(this, (volLigar + 1).coerceAtMost(volMax)); montar() },
            botaoPequeno("Não mexer") { Prefs.setVolumeLigar(this, 0); montar() },
        )
        if (s10) {
            secao("Assistente de voz (botão NAVI)")
            val fa = Prefs.farolAssistente(this)
            botao("Piscar o farol alto 2 vezes chama o assistente: " + if (fa) "SIM" else "NÃO") { Prefs.setFarolAssistente(this, !fa); montar() }
            val tem = Atualizador.assistenteInstalado(this) && !Atualizador.assistenteDesatualizado(this)
            botao(if (tem) "Assistente S10 instalado ✓ · escolher nos ajustes do rádio"
                  else if (Atualizador.assistenteInstalado(this)) "Atualizar o Assistente S10"
                  else "Instalar o Assistente S10 (botão NAVI chama o assistente de voz)") {
                if (tem) Atualizador.abrirAjustesRadio(this)
                else if (!Atualizador.podeInstalar(this)) startActivity(Atualizador.telaPermissao(this))
                else { Atualizador.instalarAssistente(this); android.widget.Toast.makeText(this, "Instalando… toque em Instalar se o Android pedir", android.widget.Toast.LENGTH_LONG).show() }
            }
            botao("Teste: microfone, voz e Spotify") { startActivity(Intent(this, TesteMidiaActivity::class.java)) }
        }
    }

    private fun paginaPermissoes() {
        val sobrepor = Settings.canDrawOverlays(this)
        botao((if (sobrepor) "✓ " else "") + "Deixar abrir o mapa sozinho (e mostrar as pílulas)") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        val instalar = Atualizador.podeInstalar(this)
        botao((if (instalar) "✓ " else "") + "Deixar o app se atualizar") { startActivity(Atualizador.telaPermissao(this)) }

        // 22/12/2026: o chip do rádio é só para a internet; ligações que chegam nele são recusadas em silêncio.
        secao("Ligações no chip do rádio")
        val filtro = FiltroChamadas.ativo(this)
        botao(if (filtro) "✓ Recusando ligações do chip (tocar para mudar)" else "Recusar ligações do chip") {
            val i = if (filtro) null else FiltroChamadas.pedido(this)
            if (i != null) try { startActivityForResult(i, PEDIDO_FILTRO) } catch (_: Exception) { texto("Este rádio não deixou.") }
            else try { startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) } catch (_: Exception) {}
        }
        texto(if (filtro) "Toda ligação que chega no chip é recusada sem tocar (o rádio não passa o som da ligação do chip)." +
                " As do celular pelo Bluetooth continuam normais." +
                " Para desligar: Apps padrão > App de identificação de chamadas > Nenhum."
              else "O rádio vai perguntar se a Central pode ser o app de identificação de chamadas: toque em permitir.")
    }

    private fun textoGpsRadio(): String = when {
        GpsRadio.erro != null -> "" + GpsRadio.erro
        GpsRadio.recebendo -> "Usando o GPS do celular (precisão %.0f m)".format(GpsRadio.ultimaPrecisao)
        else -> "Usando o GPS do próprio rádio (celular não está mandando)"
    }

    // ---------- Celular ----------
    // ================= Celular =================
    private var aba = "inicio"
    private fun E(v: Float) = Estilo.dp(this, v)
    private fun add(v: View) = v.also { raiz.addView(it, Estilo.lpCartao(this)) }

    private fun telaCelular() {
        raiz.setPadding(E(16f), E(20f), E(16f), E(24f))
        nav.visibility = View.VISIBLE
        montarNav()
        when (aba) { "ajustes" -> ajustesCelular(); "musica" -> musicaCelular(); "volume" -> volumeCelular(); else -> inicioCelular() }
    }

    private fun montarNav() {
        nav.removeAllViews()
        fun item(id: String, icone: String, nome: String) = Estilo.texto(this, nome, 13f,
            if (aba == id) Estilo.AZUL else Estilo.TEXTO2, aba == id).apply {
            gravity = Gravity.CENTER; setPadding(0, E(8f), 0, E(8f)); minHeight = E(56f)
            Icones.emCima(this, icone, if (aba == id) Estilo.AZUL else Estilo.TEXTO2, E(26f))
            setOnClickListener { if (aba != id) { aba = id; montar() } }
        }.also { nav.addView(it, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)) }
        item("inicio", "casa", "Início")
        item("musica", "musica", "Música")
        item("volume", "volMais", "Volume")
        item("ajustes", "ajustes", "Ajustes")
    }

    private fun passosFaltando(): List<Pair<String, () -> Unit>> {
        val r = ArrayList<Pair<String, () -> Unit>>()
        if (Prefs.btCarroNome(this) == null) r += "Escolher o Bluetooth do carro" to { escolherCarro() }
        val temLoc = tem(Manifest.permission.ACCESS_FINE_LOCATION)
        val temFundo = Build.VERSION.SDK_INT < 29 || tem(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        if (!temLoc || !temFundo) r += "Localização: \"Permitir o tempo todo\"" to {
            if (!temLoc) requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 2)
            else requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 3)
        }
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        if (!pm.isIgnoringBatteryOptimizations(packageName)) r += "Bateria: sem restrição para este app" to {
            @Suppress("BatteryLife")
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        }
        if (!AvisosService.permitido(this)) r += "Permitir ler as notificações" to {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        if (!Atualizador.podeInstalar(this)) r += "Deixar o app se atualizar" to { startActivity(Atualizador.telaPermissao(this)) }
        if (ehSamsung() && !Prefs.somSeparadoFeito(this)) r += "Áudio do WhatsApp no celular (Samsung)" to { explicarSomSeparado() }
        return r
    }

    private fun inicioCelular() {
        raiz.addView(Estilo.texto(this, "Central ${Prefs.nomeCarro(this)}", Estilo.T_TITULO, Estilo.TEXTO, true).apply { setPadding(0, 0, 0, E(12f)) })

        versaoNova?.let { v ->
            add(Estilo.cartao(this, borda = Estilo.AZUL).apply {
                addView(Estilo.linha(this@MainActivity, "Versão nova: ${v.nome}", "Toque para atualizar", "›", Estilo.AZUL) { atualizar(v) })
            })
        }

        // --- Estado (sempre à vista) ---
        val st = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val cartaoSt = Estilo.cartao(this).apply { addView(st) }
        fun lp() = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        val stRadio = FrameLayoutBox()
        st.addView(stRadio, lp())
        stRadio.mostrar(Estilo.status(this, "Rádio", "Buscando", Estilo.TEXTO2))
        val gps = GpsCelularService.ativo
        st.addView(Estilo.status(this, "GPS", if (gps) "Enviando" else if (Prefs.btCarroNome(this) != null) "No carro" else "Configurar",
            if (gps) Estilo.VERDE else if (Prefs.btCarroNome(this) != null) Estilo.TEXTO2 else Estilo.AMBAR), lp())
        val avisosOk = AvisosService.permitido(this) && Prefs.avisosLigados(this)
        st.addView(Estilo.status(this, "Avisos", if (avisosOk) "Ligados" else "Desligados",
            if (avisosOk) Estilo.VERDE else Estilo.AMBAR), lp())
        add(cartaoSt)
        emSegundoPlano({
            val r = Rede.enviar(this, JSONObject().put("tipo", "ping"))
            if (Localizacao.url(this) == null) try {
                Rede.enviar(this, JSONObject().put("tipo", "nuvem")).optString("url").ifBlank { null }?.let { Localizacao.setUrl(this, it) }
            } catch (_: Exception) { }
            "ok:" + r.optString("versao")
        }) { res ->
            stRadio.mostrar(if (res.startsWith("ok:")) Estilo.status(this, "Rádio", "Conectado", Estilo.VERDE)
                else Estilo.status(this, "Rádio", "Desligado", Estilo.TEXTO2))
        }

        // --- Para onde? (ação principal) ---
        val c = Estilo.cartao(this, "Para onde?")
        val campo = EditText(this).apply {
            hint = "Endereço, link ou coordenadas"
            setTextColor(Estilo.TEXTO); setHintTextColor(Estilo.TEXTO2); textSize = Estilo.T_CORPO
            background = Estilo.fundoCartao(this@MainActivity, Estilo.CAMPO, 10f, Estilo.CAMPO)
            setPadding(E(14f), E(12f), E(14f), E(12f)); minHeight = E(48f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        c.addView(campo, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = E(10f) })
        val status = Estilo.retorno(this)
        fun enviar(d: Destino) {
            status.text = "Enviando…"; status.setTextColor(Estilo.TEXTO2)
            emSegundoPlano({
                val r = Rede.enviar(this, d.paraJson())
                if (r.optBoolean("ok")) { Prefs.addDestinoRecente(this, d); "✓ Enviado: ${d.descricao()}" } else "O rádio recusou: ${r.optString("erro")}"
            }) { status.text = it; status.setTextColor(if (it.startsWith("✓")) Estilo.VERDE else Estilo.VERMELHO)
                if (it.startsWith("✓")) campo.setText("") }
        }
        c.addView(Estilo.botaoPrincipal(this, "Enviar para a ${Prefs.nomeCarro(this)}") {
            val t = campo.text.toString()
            if (t.isBlank()) { status.text = "Digite um endereço ou cole um link."; status.setTextColor(Estilo.AMBAR); return@botaoPrincipal }
            enviar(Interpretador.interpretar(t))
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        c.addView(status.apply { setPadding(0, E(6f), 0, 0) })
        val recentes = Prefs.destinosRecentes(this).take(6)
        if (recentes.isNotEmpty()) {
            c.addView(Estilo.texto(this, "Recentes", Estilo.T_LEGENDA, Estilo.TEXTO2).apply { setPadding(0, E(8f), 0, E(6f)) })
            val fila = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            recentes.forEach { d -> fila.addView(Estilo.chip(this, d.descricao()) { enviar(d) },
                LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { rightMargin = E(8f) }) }
            c.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(fila) })
        }
        c.addView(Estilo.texto(this, "Ou, em qualquer app: Compartilhar › Enviar p/ o carro", Estilo.T_LEGENDA, Estilo.TEXTO2).apply { setPadding(0, E(10f), 0, 0) })
        add(c)

        // --- Onde está a S10? (pela internet do rádio, só quando pedir) ---
        if (Prefs.ehS10(this)) add(Localizacao.cartao(this))

        // --- Música do rádio ---
        val m = Estilo.cartao(this)
        val linhaM = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val tTit = Estilo.texto(this, "Música do rádio", Estilo.T_CORPO, Estilo.TEXTO, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        val tArt = Estilo.texto(this, "…", Estilo.T_LEGENDA, Estilo.TEXTO2).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        info.addView(tTit); info.addView(tArt)
        linhaM.addView(info, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        fun midia(acao: String) {
            emSegundoPlano({
                val j = Rede.enviar(this, JSONObject().put("tipo", "midia").put("acao", acao)).optJSONObject("midia")
                    ?: return@emSegundoPlano "|Atualize o rádio"
                j.optString("titulo").ifBlank { "Nada tocando" } + "|" +
                    (if (j.optBoolean("tocando")) "Tocando" else "Pausado") + j.optString("artista").let { if (it.isBlank()) "" else " · $it" }
            }) { r -> tTit.text = r.substringBefore('|').ifBlank { "Música do rádio" }; tArt.text = r.substringAfter('|') }
        }
        fun icone(nome: String, acao: String, fundoBotao: Int? = null) =
            BotaoIcone(this, nome, if (fundoBotao != null) Estilo.FUNDO else Estilo.TEXTO, fundoBotao, if (fundoBotao != null) 0.26f else 0.22f).apply {
                setOnClickListener { midia(acao) }
            }.also { linhaM.addView(it, LinearLayout.LayoutParams(E(50f), E(50f))) }
        icone("ant", "anterior"); icone("play", "play", Estilo.TEXTO); icone("prox", "proxima")
        m.addView(linhaM)
        add(m)
        midia("estado")

        // --- Primeiros passos (some quando estiver tudo pronto) ---
        val faltam = passosFaltando()
        if (faltam.isNotEmpty()) {
            val total = 5 + (if (ehSamsung() && !Prefs.somSeparadoFeito(this)) 1 else 0) + (if (ehSamsung() && Prefs.somSeparadoFeito(this)) 1 else 0)
            val p = Estilo.cartao(this, borda = Estilo.AMBAR)
            val cab = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            cab.addView(Estilo.texto(this, "Primeiros passos", Estilo.T_SUB, Estilo.TEXTO, true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            cab.addView(Estilo.texto(this, "${total - faltam.size} de $total", Estilo.T_CORPO, Estilo.AMBAR))
            p.addView(cab)
            faltam.forEachIndexed { i, (nome, acao) ->
                if (i > 0) p.addView(Estilo.divisor(this), Estilo.lpDivisor(this))
                p.addView(Estilo.linha(this, nome, null, "›", Estilo.AMBAR, acao))
            }
            if (!AvisosService.permitido(this)) p.addView(Estilo.texto(this,
                "Se o Central S10 aparecer apagado na lista: Configurações › Aplicativos › Central S10 › ⋮ › \"Permitir configurações restritas\".",
                Estilo.T_LEGENDA, Estilo.TEXTO2).apply { setPadding(0, E(6f), 0, 0) })
            add(p)
        }
    }

    /** Aba Música do celular: a mesma tela do rádio, pedindo ao rádio pelo Wi-Fi. */
    private fun musicaCelular() {
        raiz.addView(MusicaView(this, { m ->
            val r = Rede.enviar(this, JSONObject().put("tipo", "spotify").put("cmd", m))
            if (!r.optBoolean("ok")) {
                val e = r.optString("erro")
                throw Exception(if (e.contains("desconhecido")) "Atualize o Central no rádio para usar a música daqui." else e.ifBlank { "O rádio não respondeu." })
            }
            r.optJSONObject("r") ?: JSONObject()
        }, { cb -> Fala.pedir(this, cb) }, remoto = true))
    }

    /** Aba Volume (v0.79): todos os volumes do Android do rádio. Ver Volumes.kt. */
    private fun volumeCelular() {
        raiz.addView(Estilo.texto(this, "Volume do rádio", Estilo.T_TITULO, Estilo.TEXTO, true).apply { setPadding(0, 0, 0, E(12f)) })
        val status = Estilo.texto(this, "Perguntando ao rádio…", Estilo.T_CORPO, Estilo.TEXTO2).apply { setPadding(E(4f), 0, 0, E(10f)) }
        raiz.addView(status)
        val cartoes = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        raiz.addView(cartoes)
        raiz.addView(Estilo.texto(this, "Esses são os volumes do Android do rádio. O volume geral (botão da multimídia) é " +
            "controlado pela própria multimídia e ainda não foi encontrado.", Estilo.T_LEGENDA, Estilo.TEXTO2).apply { setPadding(E(4f), E(4f), E(4f), 0) })
        val barras = HashMap<Int, Pair<android.widget.SeekBar, TextView>>()

        fun pedir(msg: JSONObject) {
            Thread {
                val (r, e) = try { Rede.enviar(this, msg) to null } catch (x: Exception) { null to (x.message ?: x.toString()) }
                runOnUiThread {
                    if (aba != "volume") return@runOnUiThread
                    if (r == null || !r.has("volumes")) {
                        status.text = e ?: if (r?.optString("erro")?.contains("desconhecido") == true) "Atualize o Central no rádio." else (r?.optString("erro") ?: "O rádio não respondeu.")
                        status.setTextColor(Estilo.AMBAR); return@runOnUiThread
                    }
                    status.text = if (r.optBoolean("ok", true)) "Mexa nas barras ou toque em − / +." else r.optString("erro")
                    status.setTextColor(if (r.optBoolean("ok", true)) Estilo.TEXTO2 else Estilo.AMBAR)
                    val l = r.getJSONArray("volumes")
                    for (i in 0 until l.length()) {
                        val v = l.getJSONObject(i)
                        val id = v.getInt("id")
                        val existente = barras[id]
                        if (existente != null) {
                            existente.first.max = v.getInt("max"); existente.first.progress = v.getInt("vol")
                            existente.second.text = "${v.getInt("vol")} / ${v.getInt("max")}"
                            continue
                        }
                        val c = Estilo.cartao(this)
                        val topo = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                        val nomes = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                        nomes.addView(Estilo.texto(this, v.getString("nome"), Estilo.T_SUB, Estilo.TEXTO, true))
                        nomes.addView(Estilo.texto(this, v.getString("desc"), Estilo.T_LEGENDA, Estilo.TEXTO2))
                        topo.addView(nomes, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                        val valor = Estilo.texto(this, "${v.getInt("vol")} / ${v.getInt("max")}", Estilo.T_SUB, Estilo.AZUL, true)
                        topo.addView(valor)
                        c.addView(topo)
                        val linha = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                        val barra = android.widget.SeekBar(this).apply {
                            max = v.getInt("max"); progress = v.getInt("vol")
                            progressTintList = android.content.res.ColorStateList.valueOf(Estilo.AZUL)
                            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Estilo.LINHA)
                            thumbTintList = android.content.res.ColorStateList.valueOf(Estilo.TEXTO)
                            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                                override fun onProgressChanged(s: android.widget.SeekBar, p: Int, u: Boolean) { if (u) valor.text = "$p / ${s.max}" }
                                override fun onStartTrackingTouch(s: android.widget.SeekBar) {}
                                override fun onStopTrackingTouch(s: android.widget.SeekBar) {
                                    pedir(JSONObject().put("tipo", "volumeDef").put("id", id).put("valor", s.progress))
                                }
                            })
                        }
                        linha.addView(BotaoIcone(this, "volMenos", Estilo.TEXTO).apply {
                            setOnClickListener { pedir(JSONObject().put("tipo", "volumeDef").put("id", id).put("passo", -1)) } },
                            LinearLayout.LayoutParams(E(52f), E(52f)))
                        linha.addView(barra, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                        linha.addView(BotaoIcone(this, "volMais", Estilo.TEXTO).apply {
                            setOnClickListener { pedir(JSONObject().put("tipo", "volumeDef").put("id", id).put("passo", 1)) } },
                            LinearLayout.LayoutParams(E(52f), E(52f)))
                        c.addView(linha)
                        cartoes.addView(c, Estilo.lpCartao(this))
                        barras[id] = barra to valor
                    }
                }
            }.start()
        }
        pedir(JSONObject().put("tipo", "volumes"))
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == PEDIDO_FILTRO) { Diario.anotar("filtro de chamadas: " + if (FiltroChamadas.ativo(this)) "ligado" else "não autorizado"); montar(); return }
        if (!Fala.resultado(requestCode, resultCode, data)) super.onActivityResult(requestCode, resultCode, data)
    }

    private fun ajustesCelular() {
        raiz.addView(Estilo.texto(this, "Ajustes", Estilo.T_TITULO, Estilo.TEXTO, true).apply { setPadding(0, 0, 0, E(12f)) })
        fun grupo(titulo: String, vararg vs: View) {
            raiz.addView(Estilo.texto(this, titulo, Estilo.T_LEGENDA, Estilo.TEXTO2, true).apply { setPadding(E(4f), E(8f), 0, E(6f)) })
            val c = Estilo.cartao(this)
            vs.forEachIndexed { i, v -> if (i > 0 && v.tag != "retorno") c.addView(Estilo.divisor(this), Estilo.lpDivisor(this)); c.addView(v) }
            add(c)
        }

        // Avisos
        val apps = Prefs.appsAvisos(this)
        val stAviso = Estilo.retorno(this)
        grupo("AVISOS NO RÁDIO",
            Estilo.chave(this, "Mandar avisos para o rádio", "Mensagens aparecem na tela do rádio; link de mapa vira \"Ir para lá\"",
                Prefs.avisosLigados(this)) { Prefs.setAvisosLigados(this, it) },
            Estilo.linha(this, "Apps", apps.joinToString(", ") { nomeApp(it) }.ifBlank { "nenhum" }) { escolherApps() },
            Estilo.chave(this, "Só quando estiver no carro", "Conectado no Bluetooth do carro", Prefs.avisosSoNoCarro(this)) {
                Prefs.setAvisosSoNoCarro(this, it) },
            Estilo.linha(this, "Mandar um aviso de teste", null, "›") {
                stAviso.text = "Enviando…"
                emSegundoPlano({
                    val r = Rede.enviar(this, JSONObject().put("tipo", "aviso").put("appNome", "Teste")
                        .put("titulo", "Celular").put("texto", "Se apareceu no rádio, os avisos funcionam ✓"))
                    if (r.optBoolean("ok")) "✓ Enviado. Apareceu no rádio?" else "O rádio recusou o aviso"
                }) { stAviso.text = it }
            },
            stAviso,
        )

        // GPS
        val nomeCarro = Prefs.btCarroNome(this)
        val gps = GpsCelularService.ativo
        grupo("GPS DO CELULAR NO RÁDIO",
            Estilo.linha(this, "Bluetooth do carro", nomeCarro ?: "Escolher", "›") { escolherCarro() },
            Estilo.chave(this, "Mandar o GPS agora", if (gps) "Enviando para o rádio" else "Liga sozinho quando conecta no carro", gps) {
                if (it) GpsCelularService.ligar(this) else GpsCelularService.desligar(this)
                raiz.postDelayed({ montar() }, 800)
            },
        )

        // Som separado (Samsung)
        if (ehSamsung()) grupo("SOM NO CARRO",
            Estilo.linha(this, "Áudio do WhatsApp no celular", "Samsung: \"Som separado por app\". O resto do som vai para o carro.", "›") { explicarSomSeparado() },
        )

        // Rádio
        val ipSalvo = Prefs.ipRadio(this)
        val meuRadio = Vinculo.radioDoCelular(this)
        val info = Estilo.retorno(this).apply {
            text = (if (meuRadio != null) "Ligado ao rádio da ${Prefs.nomeCarro(this@MainActivity)} (nº ${meuRadio.take(6)}). Só ele recebe as suas mensagens e o GPS.\n"
                else "Ainda não conhece o rádio deste celular: o primeiro rádio da ${Prefs.nomeCarro(this@MainActivity)} que responder fica sendo o dele.\n") +
                (if (ipSalvo != null) "Último endereço: $ipSalvo" else "Rádio ainda não encontrado")
        }
        val campoIp = EditText(this).apply {
            hint = "IP do rádio (só se não achar sozinho)"; setText(ipSalvo ?: "")
            setTextColor(Estilo.TEXTO); setHintTextColor(Estilo.TEXTO2); textSize = Estilo.T_CORPO
            background = Estilo.fundoCartao(this@MainActivity, Estilo.CAMPO, 10f, Estilo.CAMPO)
            setPadding(E(14f), E(10f), E(14f), E(10f)); inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            keyListener = android.text.method.DigitsKeyListener.getInstance("0123456789.")
        }
        val avancado = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; visibility = View.GONE; setPadding(0, E(4f), 0, E(8f))
            addView(campoIp, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = E(8f) })
            addView(Estilo.botao(this@MainActivity, "Salvar IP") {
                val t = campoIp.text.toString().trim()
                // Confere antes de salvar; o que foi digitado fica no campo para corrigir.
                if (t.isNotEmpty() && !android.util.Patterns.IP_ADDRESS.matcher(t).matches()) {
                    campoIp.error = "IP inválido. Exemplo: 192.168.1.168"; return@botao }
                Prefs.setIpRadio(this@MainActivity, t.ifBlank { null }); montar() })
        }
        grupo("RÁDIO",
            Estilo.linha(this, "Testar conexão com o rádio", null, "›") {
                info.text = "Procurando o rádio na rede…"
                emSegundoPlano({
                    val r = Rede.enviar(this, JSONObject().put("tipo", "ping"))
                    "✓ Rádio respondeu (${Prefs.ipRadio(this)}, versão ${r.optString("versao")})"
                }) { info.text = it }
            },
            info,
            Estilo.linha(this, "Testar Bluetooth com o rádio", "Teste: o controle de música funcionaria sem Wi-Fi?", "›") { testarBluetooth() },
            Estilo.linha(this, "Esquecer o rádio deste celular", "Use só se trocar o rádio ou reinstalar a Central nele", "›") {
                android.app.AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                    .setTitle("Esquecer o rádio?")
                    .setMessage("O celular vai procurar o rádio da ${Prefs.nomeCarro(this)} de novo. Faça isso perto da caminhonete, longe de outras centrais.")
                    .setPositiveButton("Esquecer") { _, _ -> Vinculo.esquecer(this); Rede.recomecar(); montar() }
                    .setNegativeButton("Cancelar", null).show()
            },
            Estilo.linha(this, "Avançado", "IP do rádio manual", "▾") { avancado.visibility = if (avancado.visibility == View.GONE) View.VISIBLE else View.GONE },
            avancado,
        )

        // Permissões que faltam
        val faltam = passosFaltando()
        if (faltam.isNotEmpty()) grupo("FALTA CONFIGURAR", *faltam.map { (n, a) -> Estilo.linha(this, n, null, "›", Estilo.AMBAR, a) }.toTypedArray())

        // App
        val stApp = Estilo.retorno(this).apply { text = "Versão ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})" }
        val v = versaoNova
        grupo("APP",
            *listOfNotNull(
                v?.let { Estilo.linha(this, "Atualizar para ${it.nome}", null, "›", Estilo.AZUL) { atualizar(it) } },
                Estilo.linha(this, "Procurar atualização", null, "›") { stApp.text = "Procurando…"; procurarAtualizacao(false, stApp) },
                stApp,
                Estilo.chave(this, "Receber versões de teste", "Versões novas antes de serem liberadas para todos", Prefs.canalTeste(this)) {
                    Prefs.setCanalTeste(this, it) },
                if (Build.VERSION.SDK_INT >= 31) Estilo.chave(this, "Cor do sistema", "Usar a cor de destaque do celular (Material You) no lugar do azul",
                    Prefs.corSistema(this)) { Prefs.setCorSistema(this, it); Estilo.aplicarCorSistema(this); montar() } else null,
                Estilo.linha(this, "Trocar modo (celular/rádio)", null, "›") { Prefs.setModo(this, null); aba = "inicio"; montar() },
            ).toTypedArray()
        )
    }

    private fun ehSamsung() = Build.MANUFACTURER.equals("samsung", ignoreCase = true)

    /** Passo a passo do "Som separado por app" da Samsung + atalho para a tela de som. */
    private fun explicarSomSeparado() {
        AlertDialog.Builder(this)
            .setTitle("Áudio do WhatsApp no celular")
            .setMessage("O Android não deixa um app mudar o som de outro; a Samsung tem isso pronto:\n\n" +
                "1. Toque em \"Abrir os ajustes de som\" e procure \"Som separado por app\".\n" +
                "2. Ligue a chave \"Ativar agora\".\n" +
                "3. Em \"App\", escolha o WhatsApp.\n" +
                "4. Em \"Dispositivo de áudio\", escolha \"Telefone\".\n\n" +
                "Pronto: os áudios do WhatsApp tocam no celular e música, YouTube etc. vão para o rádio.\n" +
                "Não funciona com Android Auto ou CarPlay sem fio (só com o Bluetooth comum do rádio).")
            .setPositiveButton("Abrir os ajustes de som") { _, _ -> abrirSomSeparado() }
            .setNeutralButton("Já configurei") { _, _ -> Prefs.setSomSeparadoFeito(this, true); montar() }
            .setNegativeButton("Fechar", null)
            .show()
    }

    private var voltandoDoSom = false
    private fun abrirSomSeparado() {
        voltandoDoSom = true
        val tentativas = listOf(
            Intent().setClassName("com.android.settings", "com.android.settings.Settings\$SeparateAppSoundSettingsActivity"),
            Intent("com.samsung.android.settings.SEPARATE_APP_SOUND"),
            Intent(Settings.ACTION_SOUND_SETTINGS),
        )
        for (i in tentativas) {
            try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (_: Exception) {}
        }
    }

    /** Caixinha para trocar o conteúdo depois (estado do rádio que chega da rede). */
    private inner class FrameLayoutBox : android.widget.FrameLayout(this@MainActivity) {
        fun mostrar(v: View) { removeAllViews(); addView(v) }
    }

    /** Teste v0.73: celular e rádio se acham pelo Bluetooth (BLE)? Ver BtTeste. */
    private fun testarBluetooth() {
        if (Build.VERSION.SDK_INT >= 31) {
            val faltam = listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_ADVERTISE).filterNot { tem(it) }
            if (faltam.isNotEmpty()) { requestPermissions(faltam.toTypedArray(), 7); return }
        }
        val tx = TextView(this).apply { setTextColor(Estilo.TEXTO); textSize = 13f; setPadding(E(18f), E(12f), E(18f), E(12f)) }
        val rolar = android.widget.ScrollView(this).apply { addView(tx) }
        var radioLog = ""
        var celLog = "Começando…"
        fun mostrar() { tx.text = celLog + if (radioLog.isNotBlank()) "\n\n--- NO RÁDIO ---\n$radioLog" else ""; rolar.post { rolar.fullScroll(View.FOCUS_DOWN) } }
        BtTeste.aoMudar = { celLog = it; mostrar() }
        val dlg = android.app.AlertDialog.Builder(this).setTitle("Teste Bluetooth (90 s)").setView(rolar)
            .setPositiveButton("Fechar", null).create()
        dlg.setOnDismissListener { BtTeste.aoMudar = null; BtTeste.parar(this, "fechado") }
        dlg.show()
        Thread {
            val avisou = try { Rede.enviar(this, JSONObject().put("tipo", "btteste").put("s", 90)).optBoolean("ok") } catch (_: Exception) { false }
            runOnUiThread {
                if (!avisou) { radioLog = "Não consegui avisar o rádio pelo Wi-Fi: o teste no rádio não começou."; mostrar() }
                BtTeste.iniciar(this, false, 80)
            }
            if (avisou) for (i in 1..9) {
                Thread.sleep(10_000)
                try { radioLog = Rede.enviar(this, JSONObject().put("tipo", "btteste-log")).optString("log"); runOnUiThread { mostrar() } } catch (_: Exception) { }
            }
        }.start()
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
            .setTitle("Qual é o Bluetooth do rádio da ${Prefs.nomeCarro(this)}?")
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
            codigo == 5 -> obdTexto = "Sem a permissão de localização/Bluetooth o Android não deixa procurar."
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
            botao("Atualizar para ${v.nome}") { atualizar(v) }
        }
        val st = texto("Versão ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})" +
            if (!Atualizador.configurado) "\nAtualização automática ainda não configurada" else "")
        botao("Procurar atualização agora") { st.text = "Procurando…"; procurarAtualizacao(silencioso = false, status = st) }
        val teste = Prefs.canalTeste(this)
        botaoPequeno("Receber versões de teste: " + if (teste) "SIM" else "NÃO (só as já testadas)") {
            Prefs.setCanalTeste(this, !teste); montar()
        }.also { raiz.addView(it) }
        if (Prefs.modo(this) == Prefs.MODO_RADIO) {
            val acessoPc = Prefs.acessoPc(this)
            botao("Acesso pelo PC na rede de casa: " + if (acessoPc) "SIM" else "NÃO") { Prefs.setAcessoPc(this, !acessoPc); montar() }
            texto(DiarioNuvem.resumo(this))
        }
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
            val r = try { trabalho() } catch (e: Exception) { "" + (e.message ?: e.toString()) }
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
        text = t.uppercase(); textSize = 13f; setTextColor(Estilo.TEXTO2); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setPadding(0, dp(22), 0, dp(6))
    }.also { raiz.addView(it) }

    private fun texto(t: String) = TextView(this).apply {
        text = t; textSize = 17f; setTextColor(Estilo.TEXTO); setPadding(0, dp(4), 0, dp(8))
    }.also { raiz.addView(it) }

    private fun botao(t: String, acao: () -> Unit) = Button(this).apply {
        text = t; textSize = 18f; isAllCaps = false; gravity = Gravity.START or Gravity.CENTER_VERTICAL
        setTextColor(Estilo.TEXTO); stateListAnimator = null
        background = Estilo.fundoCartao(this@MainActivity, Estilo.CARTAO, 12f)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        setOnClickListener { acao() }
    }.also {
        raiz.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(6) })
    }

    private fun botaoPequeno(t: String, acao: () -> Unit) = Button(this).apply {
        text = t; textSize = 16f; isAllCaps = false; setTextColor(Estilo.TEXTO); stateListAnimator = null
        background = Estilo.fundoCartao(this@MainActivity, Estilo.CAMPO, 10f)
        setOnClickListener { acao() }
    }

    private fun linha(vararg vs: View) {
        val l = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        vs.forEach { l.addView(it, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)) }
        raiz.addView(l)
    }

    companion object {
        const val EXTRA_AJUSTES = "ajustes"
        private const val PEDIDO_FILTRO = 4790
        const val EXTRA_ABRIR_ULTIMO = "abrir_ultimo"
        const val EXTRA_DESTINO = "destino"
    }
}
