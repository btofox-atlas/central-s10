package com.centrals10.app

import android.content.Context

/** Configurações guardadas no aparelho. */
object Prefs {
    const val MODO_CELULAR = "celular"
    const val MODO_RADIO = "radio"
    const val NAV_WAZE = "waze"
    const val NAV_MAPS = "maps"

    private fun sp(c: Context) = c.getSharedPreferences("central", Context.MODE_PRIVATE)

    /** Volume da voz da Central, 0..10 (10 = igual à música). Aba Volume do celular. */
    fun vozVolume(c: Context): Int = sp(c).getInt("vozVolume", 10)
    fun setVozVolume(c: Context, v: Int) = sp(c).edit().putInt("vozVolume", v.coerceIn(0, 10)).apply()

    fun modo(c: Context): String? = sp(c).getString("modo", null)
    fun setModo(c: Context, m: String?) = sp(c).edit().putString("modo", m).apply()

    /** Celular: último endereço IP em que o rádio respondeu. */
    fun ipRadio(c: Context): String? = sp(c).getString("ip_radio", null)
    fun setIpRadio(c: Context, ip: String?) = sp(c).edit().putString("ip_radio", ip).apply()

    /** Rádio: app que abre a rota (Waze ou Google Maps). */
    fun appNav(c: Context): String = sp(c).getString("app_nav", NAV_WAZE) ?: NAV_WAZE
    fun setAppNav(c: Context, a: String) = sp(c).edit().putString("app_nav", a).apply()

    /** Celular: Bluetooth do carro (endereço e nome) e se liga o GPS sozinho ao conectar. */
    fun btCarro(c: Context): String? = sp(c).getString("bt_carro", null)
    fun btCarroNome(c: Context): String? = sp(c).getString("bt_carro_nome", null)
    fun setBtCarro(c: Context, endereco: String, nome: String) =
        sp(c).edit().putString("bt_carro", endereco).putString("bt_carro_nome", nome).apply()
    fun gpsAuto(c: Context): Boolean = sp(c).getBoolean("gps_auto", true)
    fun setGpsAuto(c: Context, v: Boolean) = sp(c).edit().putBoolean("gps_auto", v).apply()

    fun ultimoDestino(c: Context): String? = sp(c).getString("ultimo_destino", null)
    fun setUltimoDestino(c: Context, s: String) = sp(c).edit().putString("ultimo_destino", s).apply()

    // ---------- Avisos (notificações do celular no rádio) ----------
    val APPS_PADRAO = setOf("com.whatsapp", "com.whatsapp.w4b")

    /** Celular: de quais apps as notificações vão para o rádio. */
    fun appsAvisos(c: Context): Set<String> = sp(c).getStringSet("apps_avisos", APPS_PADRAO) ?: APPS_PADRAO
    fun setAppsAvisos(c: Context, v: Set<String>) = sp(c).edit().putStringSet("apps_avisos", HashSet(v)).apply()
    fun avisosLigados(c: Context): Boolean = sp(c).getBoolean("avisos_ligados", true)
    fun setAvisosLigados(c: Context, v: Boolean) = sp(c).edit().putBoolean("avisos_ligados", v).apply()
    /** Celular: só manda quando está no carro (Bluetooth do carro conectado). */
    fun somSeparadoFeito(c: Context): Boolean = sp(c).getBoolean("som_separado_feito", false)
    fun setSomSeparadoFeito(c: Context, v: Boolean) = sp(c).edit().putBoolean("som_separado_feito", v).apply()
    fun avisosSoNoCarro(c: Context): Boolean = sp(c).getBoolean("avisos_so_carro", true)
    fun setAvisosSoNoCarro(c: Context, v: Boolean) = sp(c).edit().putBoolean("avisos_so_carro", v).apply()
    /** Celular: está conectado no Bluetooth do carro agora. */
    fun noCarro(c: Context): Boolean = sp(c).getBoolean("no_carro", false)
    fun setNoCarro(c: Context, v: Boolean) = sp(c).edit().putBoolean("no_carro", v).apply()

    /** Rádio: mostra o texto da mensagem (ou só "Mensagem de Fulano"). */
    fun avisoTexto(c: Context): Boolean = sp(c).getBoolean("aviso_texto", true)
    fun setAvisoTexto(c: Context, v: Boolean) = sp(c).edit().putBoolean("aviso_texto", v).apply()
    /** Rádio: lê o aviso em voz alta. */
    fun avisoVoz(c: Context): Boolean = sp(c).getBoolean("aviso_voz", false)
    fun setAvisoVoz(c: Context, v: Boolean) = sp(c).edit().putBoolean("aviso_voz", v).apply()
    /** Mãos livres: lê a mensagem, pergunta "quer responder?" e escuta (padrão desligado). */
    fun maosLivres(c: Context): Boolean = sp(c).getBoolean("maos_livres", false)
    fun setMaosLivres(c: Context, v: Boolean) = sp(c).edit().putBoolean("maos_livres", v).apply()
    fun versaoVista(c: Context): String? = sp(c).getString("versao_vista", null)
    fun setVersaoVista(c: Context, v: String) = sp(c).edit().putString("versao_vista", v).apply()

    /** Rádio: último clima buscado ("☀️ 27°") e quando. */
    fun clima(c: Context): String? = sp(c).getString("clima", null)
    fun climaHora(c: Context): Long = sp(c).getLong("clima_hora", 0L)
    fun setClima(c: Context, t: String) =
        sp(c).edit().putString("clima", t).putLong("clima_hora", System.currentTimeMillis()).apply()

    // ---------- Qual carro (a mesma Central serve para outros carros, só com o OBD do motor) ----------
    const val CARRO_S10 = "s10"
    const val CARRO_TR4 = "tr4"
    /** Rádio: S10 (portas/luzes pela rede da carroceria, vLinker BLE) ou TR4 (só motor, ELM327 Bluetooth clássico, tela deitada). */
    fun carro(c: Context): String = sp(c).getString("carro", CARRO_S10) ?: CARRO_S10
    fun setCarro(c: Context, v: String) { sp(c).edit().putString("carro", v).apply(); ajustarIcone(c) }

    /** Liga o ícone "Central S10" ou "Central TR4" na lista de apps, conforme o carro. */
    fun ajustarIcone(c: Context) {
        val pm = c.packageManager
        val tr4 = !ehS10(c)
        for ((nome, ligar) in listOf("LancadorS10" to !tr4, "LancadorTr4" to tr4)) {
            val comp = android.content.ComponentName(c, "com.centrals10.app.$nome")
            val estado = if (ligar) android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                         else android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            try { if (pm.getComponentEnabledSetting(comp) != estado) pm.setComponentEnabledSetting(comp, estado, android.content.pm.PackageManager.DONT_KILL_APP) }
            catch (_: Exception) {}
        }
    }
    fun ehS10(c: Context) = carro(c) == CARRO_S10
    /** Nome curto do carro para os textos ("S10" / "TR4"). No celular vem do rádio (resposta do ping). */
    fun nomeCarro(c: Context) = if (ehS10(c)) "S10" else "TR4"
    /** ELM327 "mini" e parecidos usam o Bluetooth clássico (pareado nos ajustes do Android); o vLinker usa o BLE. */
    fun obdClassico(c: Context) = !ehS10(c)

    /** Atualizações: versões de teste (só a S10 do dono) ou só as estáveis (outros carros). */
    fun canalTeste(c: Context): Boolean = sp(c).getBoolean("canal_teste", ehS10(c))
    fun setCanalTeste(c: Context, v: Boolean) = sp(c).edit().putBoolean("canal_teste", v).apply()

    /** Celular: usar a cor do sistema (Material You) no lugar do azul da Central. Padrão: não. */
    fun corSistema(c: Context): Boolean = sp(c).getBoolean("cor_sistema", false)
    fun setCorSistema(c: Context, v: Boolean) = sp(c).edit().putBoolean("cor_sistema", v).apply()

    /** Último protocolo OBD que funcionou (número do ATDPN). A S10 é o 6 (CAN 11 bits 500k). */
    fun obdProto(c: Context): String = sp(c).getString("obd_proto", "6") ?: "6"
    fun setObdProto(c: Context, v: String) = sp(c).edit().putString("obd_proto", v).apply()

    /** Rádio: nome (ou parte do nome) do adaptador OBD e se conecta sozinho. */
    fun obdNome(c: Context): String {
        val padrao = if (ehS10(c)) "vLinker" else "OBD"
        return sp(c).getString(if (ehS10(c)) "obd_nome" else "obd_nome_classico", padrao) ?: padrao
    }
    fun setObdNome(c: Context, v: String) = sp(c).edit().putString(if (ehS10(c)) "obd_nome" else "obd_nome_classico", v).apply()
    fun obdAuto(c: Context): Boolean = sp(c).getBoolean("obd_auto", true)
    fun setObdAuto(c: Context, v: Boolean) = sp(c).edit().putBoolean("obd_auto", v).apply()

    /** Rádio: protocolo STN da rede da carroceria (SW-CAN), achado pelo modo escuta. */
    fun swcanProto(c: Context): String = sp(c).getString("swcan_proto", "") ?: ""
    fun setSwcanProto(c: Context, v: String) = sp(c).edit().putString("swcan_proto", v).apply()
    /** Rádio: como mostrar a S10 na tela inicial: "camadas" (imagens do ComfyUI), "gl" (3D do ComfyUI), "3d" (3D simples) ou "foto". */
    /** Página da tela inicial em que o usuário estava (inicio | offroad): volta nela ao ligar. */
    fun paginaInicio(c: Context): String = sp(c).getString("pagina_inicio", "inicio") ?: "inicio"
    fun setPaginaInicio(c: Context, p: String) = sp(c).edit().putString("pagina_inicio", p).apply()

    fun s10Modo(c: Context): String = sp(c).getString("s10_modo", "camadas") ?: "camadas"
    fun setS10Modo(c: Context, v: String) = sp(c).edit().putString("s10_modo", v).apply()
    /** Primeira vez com o 3D novo (ComfyUI): mostra ele uma vez para testar. */
    fun s10GlApresentado(c: Context): Boolean = sp(c).getBoolean("s10_gl_visto2", false)
    fun setS10GlApresentado(c: Context) = sp(c).edit().putBoolean("s10_gl_visto2", true).apply()
    /** Rádio: id do widget do PPA ON no painel dos portões (0 = ainda não escolhido). */
    /** Lugares do assistente ("aqui é o barracão"): nome simples -> lat,lon. */
    fun lugares(c: Context): org.json.JSONObject = try { org.json.JSONObject(sp(c).getString("lugares", "{}") ?: "{}") } catch (_: Exception) { org.json.JSONObject() }
    fun lugar(c: Context, nome: String): Destino? {
        val a = lugares(c).optJSONArray(nome) ?: return null
        val la = a.optDouble(0); val lo = a.optDouble(1)
        return Destino("$la,$lo", la, lo, nome.replaceFirstChar { it.uppercase() })
    }
    fun setLugar(c: Context, nome: String, lat: Double, lon: Double) =
        sp(c).edit().putString("lugares", lugares(c).put(nome, org.json.JSONArray().put(lat).put(lon)).toString()).apply()
    fun portaoWidget(c: Context): Int = sp(c).getInt("portao_widget", 0)
    /** Rádio: chegando perto de casa/barracão (lugares guardados), perguntar "Abrir o portão?". */
    fun portaoGps(c: Context): Boolean = sp(c).getBoolean("portao_gps", true)
    fun setPortaoGps(c: Context, v: Boolean) = sp(c).edit().putBoolean("portao_gps", v).apply()
    /** Rádio (S10): piscar o farol alto 2 vezes abre o assistente (e responde "sim" à pergunta do portão). */
    fun farolAssistente(c: Context): Boolean = sp(c).getBoolean("farol_assistente", true)
    fun setFarolAssistente(c: Context, v: Boolean) = sp(c).edit().putBoolean("farol_assistente", v).apply()
    fun setPortaoWidget(c: Context, v: Int) = sp(c).edit().putInt("portao_widget", v).apply()
    /** Rádio: avisos do carro (porta aberta andando, seta esquecida, luzes acesas), espiando a carroceria. */
    fun avisosCarro(c: Context): Boolean = sp(c).getBoolean("avisos_carro", true)
    fun setAvisosCarro(c: Context, v: Boolean) = sp(c).edit().putBoolean("avisos_carro", v).apply()
    /** Rádio: ao ligar, continuar a música que estava tocando quando o carro desligou. */
    /** Internet do celular pelo Bluetooth quando o Wi-Fi cai (rádio) e o endereço do celular escolhido. */
    fun netBt(c: Context): Boolean = sp(c).getBoolean("net_bt", true)
    fun setNetBt(c: Context, v: Boolean) = sp(c).edit().putBoolean("net_bt", v).apply()
    /** Endereço do Apps Script do usuário que guarda o diário no Drive (segredo: só aqui, posto pelo PC). */
    fun diarioUrl(c: Context): String? = sp(c).getString("diario_url", null)?.takeIf { it.startsWith("https://") }
    fun setDiarioUrl(c: Context, v: String?) = sp(c).edit().putString("diario_url", v).apply()
    fun diarioUsosDesde(c: Context): Long = sp(c).getLong("diario_usos_desde", 0L)
    fun setDiarioUsosDesde(c: Context, v: Long) = sp(c).edit().putLong("diario_usos_desde", v).apply()
    fun netBtAparelho(c: Context): String? = sp(c).getString("net_bt_aparelho", null)
    fun setNetBtAparelho(c: Context, v: String?) = sp(c).edit().putString("net_bt_aparelho", v).apply()
    /** Números que podem ligar no chip do rádio (só no aparelho, nunca no código). Separados por vírgula. */
    /** 22/12: a lista de números permitidos saiu; apaga o que ficou guardado no rádio. */
    fun esquecerNumerosLigar(c: Context) { if (sp(c).contains("numeros_ligar")) sp(c).edit().remove("numeros_ligar").apply() }
    fun continuarMusica(c: Context): Boolean = sp(c).getBoolean("continuar_musica", true)
    /** Volume da música (Android) ao ligar o carro; 0 = não mexer. Pedido do usuário 22/12/2026: 10 (o rádio voltava para 15). */
    /** 23/12/2026: padrão 10 -> 8 (pedido do usuário: com 10 a música ainda passava da voz). Quem estava no 10 vai para 8 uma vez. */
    fun volumeLigar(c: Context): Int {
        val p = sp(c)
        if (!p.getBoolean("volume_ligar_8", false)) {
            val e = p.edit().putBoolean("volume_ligar_8", true)
            if (p.getInt("volume_ligar", 8) == 10) e.putInt("volume_ligar", 8)
            e.apply()
        }
        return p.getInt("volume_ligar", 8)
    }
    fun setVolumeLigar(c: Context, v: Int) = sp(c).edit().putInt("volume_ligar", v.coerceIn(0, 40)).apply()
    fun setContinuarMusica(c: Context, v: Boolean) = sp(c).edit().putBoolean("continuar_musica", v).apply()
    /** Rádio: estava tocando ao desligar? (app da música e se tocava) */
    fun musicaAoDesligar(c: Context): Pair<String?, Boolean> = sp(c).getString("musica_app", null) to sp(c).getBoolean("musica_tocava", false)
    fun setMusicaAoDesligar(c: Context, app: String?, tocava: Boolean) = sp(c).edit().putString("musica_app", app).putBoolean("musica_tocava", tocava).apply()
    /** Rádio: deixar o PC da rede de casa baixar os registros e mandar comandos de leitura (porta 47822). */
    fun acessoPc(c: Context): Boolean = sp(c).getBoolean("acesso_pc", true)
    fun setAcessoPc(c: Context, v: Boolean) = sp(c).edit().putBoolean("acesso_pc", v).apply()

    /** Rádio: calibração do acelerador (menor e maior valor cru já visto). */
    fun pedalMin(c: Context): Float = sp(c).getFloat("pedal_min", 100f)
    fun pedalMax(c: Context): Float = sp(c).getFloat("pedal_max", 0f)
    fun setPedal(c: Context, min: Float, max: Float) =
        sp(c).edit().putFloat("pedal_min", min).putFloat("pedal_max", max).apply()

    /** Rádio: última partida (menor tensão e quando). */
    fun partida(c: Context): Pair<Float, Long>? {
        val h = sp(c).getLong("partida_hora", 0L)
        return if (h == 0L) null else sp(c).getFloat("partida_v", 0f) to h
    }
    fun setPartida(c: Context, v: Float, hora: Long) =
        sp(c).edit().putFloat("partida_v", v).putLong("partida_hora", hora).apply()

    // ---------- Navegação e radares ----------
    const val RADAR_ACIMA = "acima"
    const val RADAR_SEMPRE = "sempre"
    const val RADAR_NAO = "nao"
    /** Rádio: radares do OpenStreetMap: avisar só acima do limite (padrão), sempre, ou desligado. */
    fun radarModo(c: Context): String = sp(c).getString("radar_modo", RADAR_ACIMA) ?: RADAR_ACIMA
    fun setRadarModo(c: Context, v: String) = sp(c).edit().putString("radar_modo", v).apply()
    /** Rádio: últimos destinos (JSON), o mais novo primeiro. */
    fun destinosRecentes(c: Context): List<Destino> = try {
        val a = org.json.JSONArray(sp(c).getString("destinos_recentes", "[]"))
        (0 until a.length()).map { Destino.deJson(a.getJSONObject(it)) }
    } catch (_: Exception) { emptyList() }
    fun addDestinoRecente(c: Context, d: Destino) {
        val lista = (listOf(d) + destinosRecentes(c).filter { it.descricao() != d.descricao() }).take(8)
        val a = org.json.JSONArray(); lista.forEach { a.put(it.paraJson()) }
        sp(c).edit().putString("destinos_recentes", a.toString()).apply()
    }
}
