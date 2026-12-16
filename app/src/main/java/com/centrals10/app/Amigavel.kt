package com.centrals10.app

/**
 * Troca mensagens técnicas de erro (em inglês, do Java/Android) por frases simples em português.
 * Mensagens que a própria Central escreveu (em português) passam como estão.
 */
object Amigavel {
    fun erro(msg: String?): String {
        val m = msg?.trim().orEmpty()
        val t = m.lowercase()
        return when {
            m.isEmpty() -> "Não deu certo agora. Tente de novo."
            "unable to resolve host" in t || "unknownhost" in t || "no address associated" in t ->
                "Sem internet no rádio agora."
            "timed out" in t || "timeout" in t -> "A rede está lenta: demorou demais para responder."
            "ssl" in t || "handshake" in t -> "A conexão segura falhou (rede lenta?). Tente de novo."
            "econnrefused" in t || "connection refused" in t || "failed to connect" in t || "connectexception" in t ||
                "network is unreachable" in t || "enetunreach" in t -> "Não consegui falar com o rádio. Ele está ligado e no Wi-Fi?"
            "connection reset" in t || "broken pipe" in t || "socket closed" in t -> "A conexão caiu no meio. Tente de novo."
            "exception" in t || t.startsWith("java.") || t.startsWith("android.") -> "Não deu certo agora. Tente de novo."
            else -> m
        }
    }
}
