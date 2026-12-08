package com.centrals10.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.MotionEvent
import android.view.View
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.tan

/**
 * Mapa da navegação, desenhado na tela inicial no lugar da S10: mapa escuro (CARTO/OpenStreetMap),
 * rota em azul, a caminhonete como uma seta, a próxima manobra em cima e a chegada embaixo.
 * O mapa gira junto com o carro (para onde o carro vai fica para cima).
 */
class MapaView(c: Context) : View(c) {
    var aoEncerrar: (() -> Unit)? = null
    var aoAbrirWaze: (() -> Unit)? = null

    private val tinta = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val linha = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val texto = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val forte = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD) }
    private val path = Path()
    private val src = Rect(); private val dst = RectF()

    // posição animada (suaviza entre um ponto de GPS e outro)
    private var latA = 0.0; private var lonA = 0.0; private var rumoA = 0f
    private var latB = 0.0; private var lonB = 0.0; private var rumoB = 0f
    private var tB = 0L; private var temPos = false

    private val botoes = HashMap<String, RectF>()

    private val ouvinte: () -> Unit = { novaPosicao(); invalidate() }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); Navegador.ouvir(ouvinte); Tiles.aoCarregar = { post { invalidate() } } }
    override fun onDetachedFromWindow() { Navegador.pararDeOuvir(ouvinte); super.onDetachedFromWindow() }

    private fun novaPosicao() {
        val p = Navegador.posicao ?: return
        val agora = System.currentTimeMillis()
        if (!temPos) { latA = p.latitude; lonA = p.longitude; rumoA = Navegador.rumo; temPos = true }
        else { val (la, lo, r) = atual(agora); latA = la; lonA = lo; rumoA = r }
        latB = p.latitude; lonB = p.longitude; rumoB = Navegador.rumo; tB = agora
    }

    private fun atual(agora: Long): Triple<Double, Double, Float> {
        val t = ((agora - tB) / 1000.0).coerceIn(0.0, 1.0)
        var dr = rumoB - rumoA
        while (dr > 180) dr -= 360; while (dr < -180) dr += 360
        return Triple(latA + (latB - latA) * t, lonA + (lonB - lonA) * t, rumoA + (dr * t).toFloat())
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val u = w / 768f
        canvas.drawColor(Color.rgb(14, 18, 24))
        val agora = System.currentTimeMillis()
        val rota = Navegador.rota
        val (lat, lon, rumo) = when {
            temPos -> atual(agora)
            rota != null -> Triple(rota.pontos[0].lat, rota.pontos[0].lon, 0f)
            else -> { desenharPainel(canvas, w, h, u); return }
        }
        val vel = Navegador.posicao?.takeIf { it.hasSpeed() }?.speed ?: 0f
        // quadrados de 256 px desenhados com 256*s px (s ~0,75: nítido). z maior = mais perto
        // (o mapa escuro vai só até o zoom 16; mais perto = o 16 ampliado)
        val z = if (vel < 28f) 16 else 15
        val s = if (vel < 15f) w / 640f else w / 1024f
        val cx = w / 2; val cy = h * 0.66f
        val mx = mundoX(lon, z); val my = mundoY(lat, z)

        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(-rumo)
        // quadradinhos do mapa em volta do carro
        val raio = (hypot(w / 2, maxOf(cy, h - cy)) / (256 * s)).toInt() + 1
        val tx0 = floor(mx / 256).toInt(); val ty0 = floor(my / 256).toInt()
        val n = 1 shl z
        for (dy in -raio..raio) for (dx in -raio..raio) {
            val tx = tx0 + dx; val ty = ty0 + dy
            if (ty < 0 || ty >= n) continue
            val x = ((tx * 256 - mx) * s).toFloat(); val y = ((ty * 256 - my) * s).toFloat()
            dst.set(x, y, x + 256 * s, y + 256 * s)
            val b = Tiles.pegar(context, z, ((tx % n) + n) % n, ty)
            if (b != null) { src.set(0, 0, b.width, b.height); canvas.drawBitmap(b, src, dst, tinta); continue }
            // enquanto não chega: pedaço ampliado do quadrado de cima (zoom menor), se já tiver
            val pai = Tiles.doCache(z - 1, (((tx % n) + n) % n) / 2, ty / 2)
            if (pai != null) {
                val meio = pai.width / 2
                src.set((tx and 1) * meio, (ty and 1) * meio, (tx and 1) * meio + meio, (ty and 1) * meio + meio)
                canvas.drawBitmap(pai, src, dst, tinta)
            }
        }
        // rota (o que falta)
        if (rota != null) {
            path.reset()
            val ini = Navegador.progresso?.indice ?: 0
            path.moveTo(0f, 0f)
            for (i in (ini + 1) until rota.pontos.size) {
                val p = rota.pontos[i]
                path.lineTo(((mundoX(p.lon, z) - mx) * s).toFloat(), ((mundoY(p.lat, z) - my) * s).toFloat())
            }
            linha.color = Color.rgb(0, 60, 110); linha.strokeWidth = 22 * u; canvas.drawPath(path, linha)
            linha.color = Color.rgb(0, 190, 255); linha.strokeWidth = 14 * u; canvas.drawPath(path, linha)
            // bandeira no destino
            val f = rota.pontos.last()
            val fx = ((mundoX(f.lon, z) - mx) * s).toFloat(); val fy = ((mundoY(f.lat, z) - my) * s).toFloat()
            tinta.color = Color.WHITE; canvas.drawCircle(fx, fy, 16 * u, tinta)
            tinta.color = Color.rgb(255, 70, 90); canvas.drawCircle(fx, fy, 11 * u, tinta)
        }
        canvas.restore()

        // a caminhonete (seta)
        path.reset()
        val a = 30 * u
        path.moveTo(cx, cy - a); path.lineTo(cx + a * 0.75f, cy + a * 0.8f); path.lineTo(cx, cy + a * 0.4f); path.lineTo(cx - a * 0.75f, cy + a * 0.8f); path.close()
        tinta.color = Color.argb(90, 0, 190, 255); canvas.drawCircle(cx, cy, a * 1.6f, tinta)
        tinta.color = Color.WHITE; canvas.drawPath(path, tinta)
        linha.color = Color.rgb(0, 120, 200); linha.strokeWidth = 4 * u; canvas.drawPath(path, linha)

        texto.textSize = 15 * u; texto.color = Color.argb(150, 255, 255, 255)
        canvas.drawText("Mapa: Esri, HERE, Garmin · © OpenStreetMap", 12 * u, h - 8 * u, texto)
        desenharPainel(canvas, w, h, u)
        if (agora - tB < 1100) postInvalidateDelayed(50)
    }

    /** Banner da manobra (em cima) e chegada + botões (embaixo). */
    private fun desenharPainel(canvas: Canvas, w: Float, h: Float, u: Float) {
        val rota = Navegador.rota; val pr = Navegador.progresso
        val m = 14 * u
        // --- em cima ---
        dst.set(m, m, w - m, m + 150 * u)
        tinta.color = Color.argb(235, 10, 70, 120); canvas.drawRoundRect(dst, 22 * u, 22 * u, tinta)
        val passo = if (rota != null && pr != null) rota.passos.getOrNull(pr.proximo) else null
        if (passo != null && pr != null) {
            desenharSeta(canvas, m + 80 * u, m + 75 * u, 56 * u, passo)
            forte.textSize = 56 * u
            canvas.drawText(if (passo.tipo == "arrive") Rota.distTexto(pr.falta) else Rota.distTexto(pr.ateProximo), m + 165 * u, m + 70 * u, forte)
            texto.textSize = 30 * u; texto.color = Color.WHITE
            desenharCortado(canvas, Rota.instrucao(passo), m + 165 * u, m + 120 * u, w - m - (m + 175 * u), texto)
        } else {
            forte.textSize = 38 * u
            desenharCortado(canvas, Navegador.situacao.ifBlank { "Calculando a rota…" }, m + 30 * u, m + 70 * u, w - 4 * m, forte)
            texto.textSize = 26 * u; texto.color = Color.rgb(190, 220, 240)
            desenharCortado(canvas, Navegador.destino?.descricao() ?: "", m + 30 * u, m + 115 * u, w - 4 * m, texto)
        }
        if (Navegador.situacao.isNotBlank() && passo != null) {
            texto.textSize = 22 * u; texto.color = Color.rgb(255, 200, 80)
            canvas.drawText(Navegador.situacao, m + 20 * u, m + 150 * u + 28 * u, texto)
        }
        // --- embaixo ---
        val alt = 84 * u
        dst.set(m, h - m - alt - 20 * u, w - m, h - m - 20 * u)
        tinta.color = Color.argb(230, 16, 24, 38); canvas.drawRoundRect(dst, 22 * u, 22 * u, tinta)
        val yb = dst.centerY()
        forte.textSize = 30 * u
        canvas.drawText(Navegador.resumoChegada() ?: (Navegador.destino?.descricao() ?: ""), dst.left + 24 * u, yb - 4 * u, forte)
        texto.textSize = 22 * u; texto.color = Color.rgb(150, 165, 180)
        desenharCortado(canvas, Navegador.destino?.descricao() ?: "", dst.left + 24 * u, yb + 28 * u, w * 0.48f, texto)
        // botões
        var x = dst.right - 12 * u
        for ((id, rotulo) in listOf("fim" to "✕", "waze" to "Waze", "voz" to if (Prefs.navVoz(context)) "🔊" else "🔇")) {
            forte.textSize = 30 * u
            val lb = maxOf(70 * u, forte.measureText(rotulo) + 34 * u)
            val r = RectF(x - lb, dst.top + 10 * u, x, dst.bottom - 10 * u)
            tinta.color = if (id == "fim") Color.rgb(150, 40, 50) else Color.rgb(30, 60, 90)
            canvas.drawRoundRect(r, 16 * u, 16 * u, tinta)
            canvas.drawText(rotulo, r.centerX() - forte.measureText(rotulo) / 2, r.centerY() + 11 * u, forte)
            botoes[id] = r
            x -= lb + 10 * u
        }
    }

    private fun desenharCortado(c: Canvas, t: String, x: Float, y: Float, larg: Float, p: Paint) {
        var s = t
        while (s.length > 3 && p.measureText(s) > larg) s = s.dropLast(2)
        if (s != t) s = s.trimEnd() + "…"
        c.drawText(s, x, y, p)
    }

    /** Seta da manobra: haste de baixo para cima que dobra para o lado (ou retorno/rotatória/chegada). */
    private fun desenharSeta(c: Canvas, cx: Float, cy: Float, r: Float, p: Rota.Passo) {
        val ang = Rota.anguloSeta(p)
        linha.color = Color.WHITE; linha.strokeWidth = r * 0.22f
        tinta.color = Color.WHITE
        if (ang == 999) {   // chegada: bandeira
            c.drawLine(cx - r * 0.3f, cy + r * 0.8f, cx - r * 0.3f, cy - r * 0.8f, linha)
            path.reset(); path.moveTo(cx - r * 0.3f, cy - r * 0.8f); path.lineTo(cx + r * 0.6f, cy - r * 0.5f); path.lineTo(cx - r * 0.3f, cy - r * 0.2f); path.close()
            c.drawPath(path, tinta); return
        }
        if (Rota.ehRotatoria(p)) {
            linha.style = Paint.Style.STROKE
            c.drawCircle(cx, cy, r * 0.42f, linha)
        }
        path.reset()
        val base = cy + r * 0.85f; val dobra = cy + r * 0.05f
        if (ang == 180) {
            path.moveTo(cx + r * 0.35f, base); path.lineTo(cx + r * 0.35f, cy - r * 0.2f)
            path.arcTo(RectF(cx - r * 0.35f, cy - r * 0.9f, cx + r * 0.35f, cy - r * 0.2f + r * 0.5f), 0f, -180f)
            path.lineTo(cx - r * 0.35f, cy + r * 0.2f)
            c.drawPath(path, linha)
            ponta(c, cx - r * 0.35f, cy + r * 0.55f, 180.0, r)
            return
        }
        val rad = Math.toRadians(ang.toDouble())
        val fx = cx + (sin(rad) * r * 0.75).toFloat(); val fy = dobra - (cos(rad) * r * 0.75).toFloat()
        path.moveTo(cx, base); path.lineTo(cx, dobra); path.lineTo(fx, fy)
        c.drawPath(path, linha)
        ponta(c, fx, fy, ang.toDouble(), r)
    }

    private fun ponta(c: Canvas, x: Float, y: Float, ang: Double, r: Float) {
        val rad = Math.toRadians(ang)
        val dx = sin(rad).toFloat(); val dy = -cos(rad).toFloat()
        val k = r * 0.38f
        path.reset()
        path.moveTo(x + dx * k, y + dy * k)
        path.lineTo(x - dy * k * 0.8f, y + dx * k * 0.8f)
        path.lineTo(x + dy * k * 0.8f, y - dx * k * 0.8f)
        path.close()
        c.drawPath(path, tinta)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_DOWN) return true
        if (e.action == MotionEvent.ACTION_UP) {
            val id = botoes.entries.firstOrNull { it.value.contains(e.x, e.y) }?.key
            when (id) {
                "fim" -> aoEncerrar?.invoke()
                "waze" -> aoAbrirWaze?.invoke()
                "voz" -> { Prefs.setNavVoz(context, !Prefs.navVoz(context)); invalidate() }
            }
            return true
        }
        return super.onTouchEvent(e)
    }

    companion object {
        fun mundoX(lon: Double, z: Int) = (lon + 180.0) / 360.0 * (1 shl z) * 256
        fun mundoY(lat: Double, z: Int): Double {
            val r = Math.toRadians(lat.coerceIn(-85.0, 85.0))
            return (1 - ln(tan(r) + 1 / cos(r)) / PI) / 2 * (1 shl z) * 256
        }
        @Suppress("unused") private fun quase(a: Float, b: Float) = abs(a - b) < 0.01f
    }
}

/**
 * Quadradinhos do mapa: memória (LRU) + disco (cache do app) + internet.
 * Fundo cinza-escuro da Esri (World Dark Gray) escurecido e azulado + camada com os nomes das ruas.
 */
object Tiles {
    private const val BASE = "https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/World_Dark_Gray_Base/MapServer/tile"
    private const val NOMES = "https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/World_Dark_Gray_Reference/MapServer/tile"
    private val mem = LruCache<String, Bitmap>(220)
    private val pedidos = HashSet<String>()
    private val falhou = HashMap<String, Long>()
    private val fila = Executors.newFixedThreadPool(4)
    private val principal = Handler(Looper.getMainLooper())
    var aoCarregar: (() -> Unit)? = null
    private val escurecer = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix(floatArrayOf(
        0.62f, 0f, 0f, 0f, 0f,
        0f, 0.68f, 0f, 0f, 2f,
        0f, 0f, 0.80f, 0f, 8f,
        0f, 0f, 0f, 1f, 0f)))

    fun doCache(z: Int, x: Int, y: Int): Bitmap? = if (z < 0) null else mem.get("$z/$x/$y")

    private fun baixar(pasta: File, nome: String, url: String): ByteArray? {
        val arq = File(pasta, nome)
        if (arq.exists() && System.currentTimeMillis() - arq.lastModified() < 30L * 86400_000) return arq.readBytes()
        val con = URL(url).openConnection() as HttpURLConnection
        con.connectTimeout = 8000; con.readTimeout = 10_000
        con.setRequestProperty("User-Agent", "CentralS10/1.0")
        return try {
            if (con.responseCode != 200) return null
            val b = con.inputStream.use { it.readBytes() }
            pasta.mkdirs(); arq.writeBytes(b)
            b
        } finally { con.disconnect() }
    }

    fun pegar(c: Context, z: Int, x: Int, y: Int): Bitmap? {
        val k = "$z/$x/$y"
        mem.get(k)?.let { return it }
        synchronized(pedidos) {
            if (k in pedidos) return null
            if (System.currentTimeMillis() - (falhou[k] ?: 0L) < 20_000) return null
            pedidos += k
        }
        val pasta = File(c.cacheDir, "mapa")
        fila.execute {
            try {
                val bb = baixar(pasta, "b$z-$x-$y", "$BASE/$z/$y/$x") ?: throw IllegalStateException("sem fundo")
                val base = BitmapFactory.decodeByteArray(bb, 0, bb.size) ?: throw IllegalStateException("imagem ruim")
                val out = Bitmap.createBitmap(base.width, base.height, Bitmap.Config.RGB_565)
                val cv = Canvas(out)
                cv.drawBitmap(base, 0f, 0f, Paint().apply { colorFilter = escurecer })
                base.recycle()
                try {
                    baixar(pasta, "n$z-$x-$y", "$NOMES/$z/$y/$x")?.let { nb ->
                        BitmapFactory.decodeByteArray(nb, 0, nb.size)?.let { cv.drawBitmap(it, 0f, 0f, null); it.recycle() }
                    }
                } catch (_: Exception) { }
                mem.put(k, out)
                principal.post { aoCarregar?.invoke() }
            } catch (_: Exception) {
                synchronized(pedidos) { falhou[k] = System.currentTimeMillis() }
            } finally {
                synchronized(pedidos) { pedidos -= k }
            }
        }
        return null
    }
}
