package com.centrals10.app

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Página Offroad (desliza para a esquerda na tela inicial): inclinação frente/trás e lateral com a S10 3D v2
 * (imagens paradas), seletor 4x4 (2H/4H/4L, "engatando"), bússola pelo GPS, nível de bolha e máximos.
 * Só mostra: o app NÃO engata nada no carro.
 */
class OffroadActivity : Activity() {
    companion object {
        const val LIM_LADO_ATENCAO = 20.0; const val LIM_LADO_PERIGO = 30.0
        const val LIM_FRENTE_ATENCAO = 25.0; const val LIM_FRENTE_PERIGO = 35.0
        fun cor(a: Double?, atencao: Double, perigo: Double): Int = when {
            a == null -> Estilo.TEXTO2
            abs(a) >= perigo -> Estilo.VERMELHO
            abs(a) >= atencao -> Estilo.AMBAR
            else -> Estilo.TEXTO
        }
    }

    private val h = Handler(Looper.getMainLooper())
    private lateinit var gFrente: InclinometroView
    private lateinit var gLado: InclinometroView
    private lateinit var nFrente: TextView
    private lateinit var nLado: TextView
    private lateinit var lFrente: TextView
    private lateinit var lLado: TextView
    private lateinit var aviso: TextView
    private lateinit var segs: List<TextView>
    private lateinit var tEstado: TextView
    private lateinit var topo: TopoView
    private lateinit var bussola: BussolaView
    private lateinit var nivel: NivelView
    private lateinit var rodape: TextView
    private var rumo: Float? = null
    private var altitude: Double? = null
    private var velGps: Float? = null
    private var falouHora = 0L
    private var saindoPeloUsuario = false

    private fun E(v: Float) = Estilo.dp(this, v)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Offroad.carregar(this)
        Prefs.setPaginaInicio(this, "offroad")
        // Com o Waze aberto: a janela dele pode ir para trás ao abrir esta tela; traz de volta (igual à tela inicial)
        if (intent.getBooleanExtra("waze", false)) window.decorView.postDelayed({ if (!isFinishing) TelaDividida.abrirWaze(this) }, 400)
        val raiz = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Estilo.FUNDO)
            // aberto com o Waze em cima: começa embaixo da janela dele
            setPadding(E(14f), if (intent.getBooleanExtra("waze", false)) TelaDividida.fundoWaze(this@OffroadActivity) + E(6f) else E(10f), E(14f), E(8f)) }

        // Cabeçalho
        val cab = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        cab.addView(Estilo.texto(this, "Offroad", 26f, Estilo.TEXTO, true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        cab.addView(PontosPagina(this, 2, 1), LinearLayout.LayoutParams(E(56f), E(14f)).apply { marginEnd = E(18f) })
        cab.addView(Estilo.chip(this, "Zerar no plano") { perguntarZerar() }.apply {
            textSize = 17f; setTextColor(Color.rgb(207, 232, 255)); Icones.antes(this, "zerar", Color.rgb(207, 232, 255))
            setPadding(E(16f), E(10f), E(18f), E(10f))
        })
        raiz.addView(cab)

        aviso = Estilo.texto(this, "", 20f, Color.WHITE, true).apply {
            visibility = View.GONE; setPadding(E(16f), E(12f), E(16f), E(12f)); gravity = Gravity.CENTER_VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Estilo.VERMELHO_FUNDO); cornerRadius = E(18f).toFloat(); setStroke(E(2f), Estilo.VERMELHO) }
            Icones.antes(this, "alerta", Estilo.VERMELHO, 1.3f)
        }
        raiz.addView(aviso, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = E(8f) })

        // Os dois inclinômetros
        val linha = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun medidor(titulo: String, lateral: Boolean): Triple<InclinometroView, TextView, TextView> {
            val cart = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                background = Estilo.fundoCartao(this@OffroadActivity, Estilo.CARTAO, 20f); setPadding(E(8f), E(10f), E(8f), E(10f))
            }
            cart.addView(Estilo.texto(this, titulo, Estilo.T_CORPO, Estilo.TEXTO2, true))
            val g = InclinometroView(this, lateral)
            cart.addView(g, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            val n = Estilo.texto(this, "--°", 52f, Estilo.TEXTO2, true).apply { gravity = Gravity.CENTER }
            val l = Estilo.texto(this, "", Estilo.T_SUB, Estilo.TEXTO).apply { gravity = Gravity.CENTER }
            cart.addView(n); cart.addView(l)
            linha.addView(cart, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply { marginEnd = if (lateral) 0 else E(10f) })
            return Triple(g, n, l)
        }
        medidor("FRENTE / TRÁS", false).let { (g, n, l) -> gFrente = g; nFrente = n; lFrente = l }
        medidor("LATERAL", true).let { (g, n, l) -> gLado = g; nLado = n; lLado = l }
        raiz.addView(linha, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = E(10f) })

        // Tração
        val tr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = Estilo.fundoCartao(this@OffroadActivity, Estilo.CARTAO, 20f); setPadding(E(16f), E(12f), E(12f), E(12f))
        }
        val trTxt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        trTxt.addView(Estilo.texto(this, "TRAÇÃO", Estilo.T_CORPO, Estilo.TEXTO2, true))
        val seg = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(E(4f), E(4f), E(4f), E(4f))
            background = Estilo.fundoCartao(this@OffroadActivity, Estilo.CAMPO, 18f, Estilo.CAMPO) }
        segs = listOf("2H", "4H", "4L").map { t ->
            Estilo.texto(this, t, 28f, Estilo.APAGADO, true).apply { gravity = Gravity.CENTER; setPadding(0, E(10f), 0, E(10f)) }
                .also { seg.addView(it, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)) }
        }
        trTxt.addView(seg, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = E(8f) })
        tEstado = Estilo.texto(this, "Esperando a rede do carro…", Estilo.T_SUB, Estilo.TEXTO).apply { setPadding(0, E(8f), 0, 0) }
        trTxt.addView(tEstado)
        tr.addView(trTxt, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        topo = TopoView(this)
        tr.addView(topo, LinearLayout.LayoutParams(E(90f), E(130f)).apply { marginStart = E(12f) })
        raiz.addView(tr, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = E(10f) })

        // Bússola + nível
        val baixo = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun cartao(titulo: String, v: View, peso: Float, margem: Int) = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = Estilo.fundoCartao(this@OffroadActivity, Estilo.CARTAO, 20f)
            setPadding(E(14f), E(10f), E(14f), E(10f))
            addView(Estilo.texto(this@OffroadActivity, titulo, Estilo.T_CORPO, Estilo.TEXTO2, true))
            addView(v, LinearLayout.LayoutParams(MATCH_PARENT, E(110f)))
        }.also { baixo.addView(it, LinearLayout.LayoutParams(0, WRAP_CONTENT, peso).apply { marginEnd = margem }) }
        bussola = BussolaView(this); nivel = NivelView(this)
        cartao("BÚSSOLA", bussola, 2f, E(10f)); cartao("NÍVEL", nivel, 1f, 0)
        raiz.addView(baixo, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = E(10f) })

        rodape = Estilo.texto(this, "", 20f, Estilo.TEXTO2).apply { setPadding(E(6f), E(10f), E(6f), 0); gravity = Gravity.CENTER }
        rodape.setOnLongClickListener { Offroad.zerarMaximos(); atualizar(); true }
        raiz.addView(rodape)

        setContentView(Barras.afastar(raiz))
    }

    // ---------- deslizar para voltar ----------
    private val gestos by lazy {
        GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                val dx = e2.x - (e1?.x ?: return false); val dy = e2.y - e1.y
                if (dx > E(90f) && abs(dx) > abs(dy) * 1.5f && abs(vx) > 600) { voltar(); return true }
                return false
            }
        })
    }
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean { gestos.onTouchEvent(ev); return super.dispatchTouchEvent(ev) }
    private fun voltar() {
        saindoPeloUsuario = true
        Prefs.setPaginaInicio(this, "inicio")
        finish(); overridePendingTransition(android.R.anim.slide_in_left, android.R.anim.slide_out_right)
    }
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { voltar() }
    override fun onDestroy() {
        // Saiu pelo botão Início do rádio: a próxima vez abre na tela inicial. (Desligar o rádio não passa aqui.)
        if (isFinishing && !saindoPeloUsuario) Prefs.setPaginaInicio(this, "inicio")
        super.onDestroy()
    }

    // ---------- atualização ----------
    private val ciclo = object : Runnable {
        override fun run() {
            Obd.offroadAte = System.currentTimeMillis() + 6000   // mantém o OBD ouvindo inclinação e 4x4
            atualizar()
            h.postDelayed(this, 250)
        }
    }
    private val gps = object : LocationListener {
        override fun onLocationChanged(l: Location) {
            if (l.hasBearing() && l.speed > 1.5f) rumo = l.bearing
            if (l.hasAltitude()) altitude = l.altitude
            velGps = if (l.hasSpeed()) l.speed * 3.6f else null
        }
        @Deprecated("Deprecated in Java") override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
        override fun onProviderEnabled(p: String) {}
        override fun onProviderDisabled(p: String) {}
    }

    @SuppressLint("MissingPermission")
    override fun onResume() {
        super.onResume()
        h.post(ciclo)
        try { (getSystemService(Context.LOCATION_SERVICE) as LocationManager).requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, gps, Looper.getMainLooper()) }
        catch (_: Exception) {}
    }
    override fun onPause() {
        h.removeCallbacksAndMessages(null)
        Obd.offroadAte = 0
        try { (getSystemService(Context.LOCATION_SERVICE) as LocationManager).removeUpdates(gps) } catch (_: Exception) {}
        super.onPause()
    }

    private fun atualizar() {
        val ok = Offroad.valido()
        val f = if (ok) Offroad.frente() else null
        val l = if (ok) Offroad.lado() else null
        gFrente.angulo = f; gLado.angulo = l
        gFrente.atencao = LIM_FRENTE_ATENCAO; gFrente.perigo = LIM_FRENTE_PERIGO
        gLado.atencao = LIM_LADO_ATENCAO; gLado.perigo = LIM_LADO_PERIGO
        fun numero(t: TextView, a: Double?, at: Double, pe: Double) { t.text = if (a == null) "--°" else "${abs(a).roundToInt()}°"; t.setTextColor(cor(a, at, pe)) }
        numero(nFrente, f, LIM_FRENTE_ATENCAO, LIM_FRENTE_PERIGO); numero(nLado, l, LIM_LADO_ATENCAO, LIM_LADO_PERIGO)
        lFrente.text = when { f == null -> if (Obd.conectado) "Lendo o sensor…" else "OBD desconectado"; abs(f) < 2 -> "No plano"; f > 0 -> "Subindo"; else -> "Descendo" }
        lLado.text = when { l == null -> ""; abs(l) < 2 -> "Nivelado"; l > 0 -> "Motorista mais alto"; else -> "Passageiro mais alto" }
        nivel.frente = f; nivel.lado = l; nivel.invalidate()

        // Alerta (faixa + voz a cada 30 s)
        val perigoLado = l != null && abs(l) >= LIM_LADO_PERIGO
        val perigoFrente = f != null && abs(f) >= LIM_FRENTE_PERIGO
        if (perigoLado || perigoFrente) {
            aviso.text = if (perigoLado) "Inclinação lateral alta: ${abs(l!!).roundToInt()}° — cuidado" else "Inclinação alta: ${abs(f!!).roundToInt()}° — cuidado"
            aviso.visibility = View.VISIBLE
            if (System.currentTimeMillis() - falouHora > 30_000) {
                falouHora = System.currentTimeMillis()
                Voz.falar(this, if (perigoLado) "Atenção, inclinação lateral alta" else "Atenção, inclinação alta")
            }
        } else aviso.visibility = View.GONE

        // Tração
        val e = Carroceria.estado
        val tr = if (System.currentTimeMillis() - e.tracaoHora < 20_000) e.tracao else null
        segs.forEachIndexed { i, t ->
            val on = tr == i
            t.setTextColor(if (on) Estilo.AZUL_ESCURO else Estilo.APAGADO)
            t.background = if (on) Estilo.fundoCartao(this, if (i == 2) Estilo.AMBAR else Estilo.AZUL, 14f, Color.TRANSPARENT) else null
            t.alpha = if (on && e.tracaoTrocando) (if (System.currentTimeMillis() / 400 % 2 == 0L) 1f else 0.45f) else 1f
        }
        tEstado.text = when {
            tr == null -> if (Obd.conectado) "Esperando a rede do carro…" else "OBD desconectado"
            e.tracaoTrocando -> "Engatando ${listOf("2H", "4H", "4L")[tr]}…"
            tr == 0 -> "Tração traseira"
            tr == 1 -> "4x4 alta"
            else -> "4x4 reduzida · até ~40 km/h"
        }
        topo.tracao = tr; topo.invalidate()

        bussola.rumo = rumo; bussola.invalidate()
        val vel = e.velCan?.takeIf { System.currentTimeMillis() - e.motorCanHora < 15_000 } ?: velGps?.toDouble()
        val sb = android.text.SpannableStringBuilder()
        fun par(rot: String, valor: String) {
            if (sb.isNotEmpty()) sb.append("      ")
            if (rot.isNotEmpty()) sb.append("$rot ")
            val i = sb.length; sb.append(valor)
            sb.setSpan(android.text.style.ForegroundColorSpan(Estilo.TEXTO), i, sb.length, 0)
            sb.setSpan(android.text.style.AbsoluteSizeSpan(26, true), i, sb.length, 0)
            sb.setSpan(android.text.style.StyleSpan(Typeface.BOLD), i, sb.length, 0)
        }
        par("Máx.: frente", "${abs(Offroad.maxFrente).roundToInt()}°"); par("lado", "${abs(Offroad.maxLado).roundToInt()}°")
        altitude?.let { par("Altitude", "${it.roundToInt()} m") }; vel?.let { par("", "${it.roundToInt()} km/h") }
        rodape.text = sb
    }

    private fun perguntarZerar() {
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Zerar no plano")
            .setMessage("A S10 está parada num lugar plano? O valor de agora passa a ser o zero.")
            .setPositiveButton("Sim, zerar") { _, _ ->
                Toast.makeText(this, if (Offroad.zerar(this)) "Pronto: zero ajustado" else "Ainda sem leitura do sensor", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancelar", null).show()
    }
}

/** Mostrador redondo: céu, terreno que inclina e a S10 (de lado ou de trás) em cima. */
class InclinometroView(c: Context, private val lateral: Boolean) : View(c) {
    var angulo: Double? = null
        set(v) { if (v != field) { field = v; invalidate() } }
    var atencao = 20.0
    var perigo = 30.0
    private val img: Bitmap = BitmapFactory.decodeResource(resources, if (lateral) R.drawable.s10_pose_tras else R.drawable.s10_pose_lado)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val d = resources.displayMetrics.density
    private val clip = Path()

    override fun onDraw(cv: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val r = min(w, h) / 2 - 3 * d
        val cx = w / 2; val cy = h / 2
        val a = angulo ?: 0.0
        val rot = (if (lateral) a else -a).toFloat()
        // céu
        p.style = Paint.Style.FILL
        p.color = Color.rgb(13, 16, 20)
        cv.drawCircle(cx, cy, r, p)
        // terreno + S10 (giram juntos em volta do ponto do chão)
        val gy = cy + r * 0.30f
        cv.save()
        clip.reset(); clip.addCircle(cx, cy, r - 5 * d, Path.Direction.CW); cv.clipPath(clip)
        cv.rotate(rot, cx, gy)
        p.color = Color.rgb(27, 33, 41)
        cv.drawRect(cx - 2 * r, gy, cx + 2 * r, gy + 2 * r, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 4 * d; p.color = Estilo.AZUL
        cv.drawLine(cx - 2 * r, gy, cx + 2 * r, gy, p)
        p.style = Paint.Style.FILL
        val bw = r * (if (lateral) 1.05f else 1.55f)
        val bh = bw * img.height / img.width
        cv.drawBitmap(img, null, RectF(cx - bw / 2, gy - bh * 0.975f, cx + bw / 2, gy + bh * 0.025f), p)
        cv.restore()
        // linha do plano (fixa)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f * d; p.color = Color.rgb(86, 99, 110)
        p.pathEffect = DashPathEffect(floatArrayOf(6 * d, 5 * d), 0f)
        cv.drawLine(cx - r * 0.92f, gy, cx - r * 0.55f, gy, p); cv.drawLine(cx + r * 0.55f, gy, cx + r * 0.92f, gy, p)
        p.pathEffect = null
        // faixa vermelha a partir do limite
        p.style = Paint.Style.STROKE; p.strokeWidth = 4 * d; p.color = Estilo.VERMELHO; p.strokeCap = Paint.Cap.BUTT
        val arc = RectF(cx - r * 0.955f, cy - r * 0.955f, cx + r * 0.955f, cy + r * 0.955f)
        cv.drawArc(arc, (-90 + perigo).toFloat(), (50 - perigo).toFloat(), false, p)
        cv.drawArc(arc, (-90 - 50).toFloat(), (50 - perigo).toFloat(), false, p)
        // escala de cima: marcas a cada 5°, maiores e azuis a cada 10°, números 10-20-30
        p.textAlign = Paint.Align.CENTER; p.textSize = 12 * d; p.typeface = Typeface.DEFAULT_BOLD; p.strokeCap = Paint.Cap.ROUND
        for (g in -50..50 step 5) {
            val ang = Math.toRadians(g - 90.0)
            val maior = g % 10 == 0
            val r1 = if (maior) r * 0.82f else r * 0.88f
            p.style = Paint.Style.STROKE; p.strokeWidth = (if (maior) 3f else 1.8f) * d
            p.color = if (maior) Estilo.AZUL else Estilo.APAGADO
            cv.drawLine(cx + cos(ang).toFloat() * r1, cy + sin(ang).toFloat() * r1, cx + cos(ang).toFloat() * r * 0.93f, cy + sin(ang).toFloat() * r * 0.93f, p)
            if (g != 0 && maior && abs(g) <= 30) {
                p.style = Paint.Style.FILL; p.color = Estilo.TEXTO
                cv.drawText("${abs(g)}", cx + cos(ang).toFloat() * r * 0.70f, cy + sin(ang).toFloat() * r * 0.70f + 4 * d, p)
            }
        }
        // ponteiro
        if (angulo != null) {
            cv.save(); cv.rotate(rot, cx, cy)
            val t = Path().apply { moveTo(cx, cy - r + 1 * d); lineTo(cx - 8 * d, cy - r + 15 * d); lineTo(cx + 8 * d, cy - r + 15 * d); close() }
            p.style = Paint.Style.FILL; p.color = Estilo.VERMELHO; cv.drawPath(t, p)
            cv.restore()
        }
        // aro
        p.style = Paint.Style.STROKE; p.strokeWidth = 6 * d; p.color = Estilo.FUNDO; cv.drawCircle(cx, cy, r - 2 * d, p)
        p.strokeWidth = 1.5f * d; p.color = Estilo.LINHA; cv.drawCircle(cx, cy, r, p)
    }
}

/** Bússola em fita (pelo GPS: direção do movimento; parado = última). */
class BussolaView(c: Context) : View(c) {
    var rumo: Float? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density
    private val nomes = mapOf(0 to "N", 45 to "NE", 90 to "L", 135 to "SE", 180 to "S", 225 to "SO", 270 to "O", 315 to "NO")
    override fun onDraw(cv: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val cx = w / 2
        val r = rumo
        p.textAlign = Paint.Align.CENTER; p.typeface = Typeface.DEFAULT_BOLD
        if (r == null) {
            p.color = Estilo.TEXTO2; p.textSize = 15 * d; cv.drawText("Ande um pouco para achar a direção", cx, h / 2, p); return
        }
        val ppg = w / 180f
        var g = (Math.ceil((r - 90) / 5.0) * 5).toInt()
        while (g <= r + 90) {
            val x = cx + (g - r) * ppg
            val gg = ((g % 360) + 360) % 360
            val principal = gg % 45 == 0
            p.style = Paint.Style.STROKE; p.strokeWidth = (if (principal) 3f else 1.5f) * d
            p.color = if (principal) Estilo.AZUL else Estilo.APAGADO
            cv.drawLine(x, h * (if (principal) 0.05f else if (gg % 15 == 0) 0.14f else 0.2f), x, h * 0.32f, p)
            if (principal) {
                p.style = Paint.Style.FILL; p.textSize = (if (gg % 90 == 0) 20f else 16f) * d
                p.color = if (gg == 0) Estilo.VERMELHO else Estilo.TEXTO
                cv.drawText(nomes[gg] ?: "", x, h * 0.58f, p)
            }
            g += 5
        }
        p.style = Paint.Style.FILL; p.color = Estilo.VERMELHO
        cv.drawPath(Path().apply { moveTo(cx, h * 0.34f); lineTo(cx - 8 * d, h * 0.46f); lineTo(cx + 8 * d, h * 0.46f); close() }, p)
        p.color = Estilo.TEXTO; p.textSize = 22 * d
        val n = nomes[((Math.round(r / 45f) * 45) % 360)] ?: ""
        cv.drawText("${r.roundToInt()}° $n", cx, h * 0.92f, p)
    }
}

/** Nível de bolha: a bolha vai para o lado mais alto (frente em cima, motorista à esquerda). */
class NivelView(c: Context) : View(c) {
    var frente: Double? = null
    var lado: Double? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density
    override fun onDraw(cv: Canvas) {
        val cx = width / 2f; val cy = height / 2f; val r = min(width, height) / 2f - 2 * d
        p.style = Paint.Style.FILL; p.color = Estilo.CAMPO; cv.drawCircle(cx, cy, r, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f * d; p.color = Color.rgb(58, 66, 75)
        cv.drawCircle(cx, cy, r, p); cv.drawLine(cx - r, cy, cx + r, cy, p); cv.drawLine(cx, cy - r, cx, cy + r, p)
        p.color = Color.rgb(58, 66, 75); p.strokeWidth = 2 * d; cv.drawCircle(cx, cy, r * 0.33f, p)
        val f = frente ?: return; val l = lado ?: return
        val k = r / 35f
        val bx = (-l * k).toFloat().coerceIn(-r * 0.85f, r * 0.85f); val by = (-f * k).toFloat().coerceIn(-r * 0.85f, r * 0.85f)
        p.style = Paint.Style.FILL
        p.color = if (Math.hypot(bx.toDouble(), by.toDouble()) < r * 0.2f) Estilo.AZUL else Estilo.AMBAR
        cv.drawCircle(cx + bx, cy + by, r * 0.2f, p)
    }
}

/** S10 vista de cima: rodas com tração acesas (2H = só as de trás). */
class TopoView(c: Context) : View(c) {
    var tracao: Int? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density
    override fun onDraw(cv: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val cx = w / 2
        val bw = w * 0.5f; val top = h * 0.05f; val bot = h * 0.95f
        p.style = Paint.Style.FILL
        val corpo = RectF(cx - bw / 2, top, cx + bw / 2, bot)
        p.color = Color.rgb(29, 35, 41); cv.drawRoundRect(corpo, 12 * d, 12 * d, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f * d; p.color = Color.rgb(91, 101, 112); cv.drawRoundRect(corpo, 12 * d, 12 * d, p)
        p.style = Paint.Style.FILL
        p.color = Color.rgb(13, 17, 21); cv.drawRoundRect(RectF(cx - bw * 0.38f, h * 0.27f, cx + bw * 0.38f, h * 0.45f), 5 * d, 5 * d, p)
        val t = tracao
        val on = if (t == 2) Estilo.AMBAR else Estilo.AZUL
        val off = Color.rgb(42, 48, 56)
        val rw = w * 0.14f; val rh = h * 0.22f
        for ((x, y, frente) in listOf(Triple(cx - bw / 2 - rw * 0.3f, h * 0.2f, true), Triple(cx + bw / 2 + rw * 0.3f, h * 0.2f, true),
                                      Triple(cx - bw / 2 - rw * 0.3f, h * 0.78f, false), Triple(cx + bw / 2 + rw * 0.3f, h * 0.78f, false))) {
            p.color = when { t == null -> off; frente && t == 0 -> off; else -> on }
            cv.drawRoundRect(RectF(x - rw / 2, y - rh / 2, x + rw / 2, y + rh / 2), 4 * d, 4 * d, p)
        }
        if (t != null && t > 0) { p.color = on; p.strokeWidth = 3 * d; p.style = Paint.Style.STROKE; cv.drawLine(cx, h * 0.2f, cx, h * 0.78f, p) }
    }
}

/** Pontinhos de página (o atual é um traço mais largo e branco). */
class PontosPagina(c: Context, private val total: Int, private val atual: Int, private val centro: Boolean = false) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(cv: Canvas) {
        val h = height.toFloat(); val r = h / 2 * 0.86f
        val larg = FloatArray(total) { if (it == atual) r * 5 else r * 2 }
        val tot = larg.sum() + (total - 1) * r * 1.3f
        var x = if (centro) (width - tot) / 2 else width - tot
        for (i in 0 until total) {
            p.color = if (i == atual) Estilo.TEXTO else Color.rgb(70, 80, 89)
            cv.drawRoundRect(RectF(x, h / 2 - r, x + larg[i], h / 2 + r), r, r, p)
            x += larg[i] + r * 1.3f
        }
    }
}
