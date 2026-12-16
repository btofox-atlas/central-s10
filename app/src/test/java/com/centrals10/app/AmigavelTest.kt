package com.centrals10.app

import org.junit.Assert.assertEquals
import org.junit.Test

class AmigavelTest {
    @Test fun semInternet() = assertEquals("Sem internet no rádio agora.",
        Amigavel.erro("java.net.UnknownHostException: Unable to resolve host \"api.spotify.com\": No address associated with hostname"))
    @Test fun lenta() = assertEquals("A rede está lenta: demorou demais para responder.", Amigavel.erro("connect timed out"))
    @Test fun ssl() = assertEquals("A conexão segura falhou (rede lenta?). Tente de novo.", Amigavel.erro("SSL handshake timed out".replace("timed out", "aborted")))
    @Test fun radioDesligado() = assertEquals("Não consegui falar com o rádio. Ele está ligado e no Wi-Fi?",
        Amigavel.erro("failed to connect to /192.168.1.168 (port 47820) after 3000ms: isConnected failed: ECONNREFUSED"))
    @Test fun nossaMensagemPassa() = assertEquals("Entre no Spotify primeiro.", Amigavel.erro("Entre no Spotify primeiro."))
    @Test fun tecnicaDesconhecida() = assertEquals("Não deu certo agora. Tente de novo.", Amigavel.erro("java.lang.IllegalStateException: x"))
    @Test fun vazia() = assertEquals("Não deu certo agora. Tente de novo.", Amigavel.erro(null))
    @Test fun virgula() = assertEquals("12,5 V", Estilo.f("%.1f V", 12.5))
}
