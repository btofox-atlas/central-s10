package com.centrals10.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig as EglConfig14
import android.opengl.GLES20.*
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.util.Log
import android.view.MotionEvent
import android.view.TextureView
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.tan

/**
 * A S10 3D feita no ComfyUI (res/raw/s10_3d.glb), desenhada com OpenGL ES 2.0.
 * Portas abrem, rodas giram com a velocidade, luzes acendem com brilho (estado da Carroceria).
 * Arrastar gira; segurar o dedo troca o jeito de mostrar a S10.
 *
 * Desde a 2.8 é uma TextureView com fio próprio de OpenGL (antes GLSurfaceView com setZOrderOnTop).
 * A camada separada do GLSurfaceView às vezes ficava esquecida no rádio: aparecia um 2º carro PARADO
 * por cima do que gira (17/12/2026) e o 3D passava na frente dos painéis. Na TextureView o desenho
 * fica dentro da própria tela, como as outras vistas.
 */
class S10GlView(c: Context) : TextureView(c), TextureView.SurfaceTextureListener {
    override fun onAttachedToWindow() { super.onAttachedToWindow(); vivas.add(this) }
    override fun onDetachedFromWindow() { vivas.remove(this); super.onDetachedFromWindow() }

    /** Segurar o dedo (sem arrastar). */
    var aoSegurar: (() -> Unit)? = null

    @Volatile private var giroDedo = 0.0       // acumulado do arrasto, aplicado no quadro
    @Volatile private var inclinaDedo = 0.0
    @Volatile private var arrastouAte = 0L
    private var xToque = 0f; private var yToque = 0f; private var xInicio = 0f; private var yInicio = 0f

    private val modelo: Glb.Modelo? = try {
        Glb.ler(resources.openRawResource(R.raw.s10_3d).use { it.readBytes() })
    } catch (e: Exception) { Log.e("S10Gl", "modelo", e); null }

    private val desenho = Desenho()
    @Volatile private var pausado = false
    private var fio: Fio? = null

    init {
        isOpaque = false   // fundo transparente por cima do brilho azul
        surfaceTextureListener = this
        criadas++
    }

    fun onPause() { pausado = true }
    fun onResume() { pausado = false }

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
        fio?.parar()
        fio = Fio(st, w, h).also { it.start() }
    }
    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) { fio?.tamanho(w, h) }
    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { fio?.parar(); fio = null; return true }
    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}

    /** Fio de desenho: contexto OpenGL ES 2.0 na SurfaceTexture, ~25 quadros/s (o Desenho dorme entre quadros). */
    private inner class Fio(private val st: SurfaceTexture, @Volatile private var w: Int, @Volatile private var h: Int) : Thread("s10gl") {
        @Volatile private var rodar = true
        @Volatile private var mudou = true
        fun tamanho(nw: Int, nh: Int) { w = nw; h = nh; mudou = true }
        fun parar() { rodar = false; interrupt(); try { join(800) } catch (_: InterruptedException) {} }

        override fun run() {
            val dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            val v = IntArray(2)
            if (!EGL14.eglInitialize(dpy, v, 0, v, 1)) { Log.e("S10Gl", "eglInitialize"); return }
            val attrs = intArrayOf(
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_DEPTH_SIZE, 16, EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT, EGL14.EGL_NONE)
            val cfgs = arrayOfNulls<EglConfig14>(1); val n = IntArray(1)
            if (!EGL14.eglChooseConfig(dpy, attrs, 0, cfgs, 0, 1, n, 0) || n[0] == 0) { Log.e("S10Gl", "eglChooseConfig"); return }
            val ctx = EGL14.eglCreateContext(dpy, cfgs[0], EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
            val sup = EGL14.eglCreateWindowSurface(dpy, cfgs[0], st, intArrayOf(EGL14.EGL_NONE), 0)
            if (ctx == EGL14.EGL_NO_CONTEXT || sup == EGL14.EGL_NO_SURFACE || !EGL14.eglMakeCurrent(dpy, sup, sup, ctx)) {
                Log.e("S10Gl", "egl: contexto/superfície")
                if (sup != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(dpy, sup)
                if (ctx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(dpy, ctx)
                return
            }
            try {
                desenho.onSurfaceCreated(null, null)
                while (rodar) {
                    if (pausado) { try { sleep(150) } catch (_: InterruptedException) {}; continue }
                    if (mudou) { mudou = false; desenho.onSurfaceChanged(null, w, h) }
                    desenho.onDrawFrame(null)
                    if (!rodar) break
                    if (!EGL14.eglSwapBuffers(dpy, sup)) { Log.e("S10Gl", "swap ${EGL14.eglGetError()}"); break }
                }
            } catch (e: Exception) {
                Log.e("S10Gl", "desenho", e)
            } finally {
                EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                EGL14.eglDestroySurface(dpy, sup)
                EGL14.eglDestroyContext(dpy, ctx)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { xToque = ev.x; yToque = ev.y; xInicio = ev.x; yInicio = ev.y; parent?.requestDisallowInterceptTouchEvent(true) }
            MotionEvent.ACTION_MOVE -> {
                giroDedo -= (ev.x - xToque) / width * 3.2
                inclinaDedo += (ev.y - yToque) / height * 1.2
                xToque = ev.x; yToque = ev.y
                arrastouAte = System.currentTimeMillis() + 12_000
            }
            MotionEvent.ACTION_UP -> {
                val parado = abs(ev.x - xInicio) < 12 && abs(ev.y - yInicio) < 12
                if (parado && ev.eventTime - ev.downTime > 1200) aoSegurar?.invoke()
                else if (parado) { arrastouAte = 0; performClick() }
            }
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }

    private inner class Desenho : GLSurfaceView.Renderer {
        private val cena = modelo?.let { Cena3d(it) }
        private var vbos = IntArray(0)
        private var tex = 0
        private var progCarro = 0; private var progHalo = 0; private var progChao = 0
        private var quad = 0
        private var aspecto = 1f
        private var ultimo = 0L
        private var alvoYaw = Cena3d.BASE
        private var focoAte = 0L
        private val portasAntes = arrayOfNulls<Boolean>(4)
        private var reAntes = false
        private val alvoLuz = HashMap<String, Float>()

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            glClearColor(0f, 0f, 0f, 0f)
            val m = modelo ?: return
            progCarro = programa(VS_CARRO, FS_CARRO)
            progHalo = programa(VS_HALO, FS_HALO)
            progChao = programa(VS_CHAO, FS_CHAO)
            vbos = IntArray(m.nos.size); glGenBuffers(vbos.size, vbos, 0)
            for ((i, no) in m.nos.withIndex()) {
                glBindBuffer(GL_ARRAY_BUFFER, vbos[i])
                glBufferData(GL_ARRAY_BUFFER, no.dados.size * 4, floats(no.dados), GL_STATIC_DRAW)
            }
            val q = IntArray(1); glGenBuffers(1, q, 0); quad = q[0]
            glBindBuffer(GL_ARRAY_BUFFER, quad)
            val qd = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
            glBufferData(GL_ARRAY_BUFFER, qd.size * 4, floats(qd), GL_STATIC_DRAW)
            m.imagem?.let { img ->
                val bmp = BitmapFactory.decodeByteArray(img, 0, img.size)
                val t = IntArray(1); glGenTextures(1, t, 0); tex = t[0]
                glBindTexture(GL_TEXTURE_2D, tex)
                GLUtils.texImage2D(GL_TEXTURE_2D, 0, bmp, 0); bmp.recycle()
                glGenerateMipmap(GL_TEXTURE_2D)
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR)
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
            }
        }

        override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
            superficies++
            glViewport(0, 0, w, h); aspecto = w.toFloat() / h.coerceAtLeast(1)
        }

        override fun onDrawFrame(gl: GL10?) {
            // ~25 quadros por segundo (economiza o rádio)
            val agora = System.currentTimeMillis()
            val espera = (40 - (agora - ultimo)).coerceAtMost(40L)   // relógio voltou: não dorme mais que 40 ms
            if (ultimo != 0L && espera > 0) try { Thread.sleep(espera) } catch (_: InterruptedException) {}
            val t = System.currentTimeMillis()
            // O relógio do rádio é acertado logo depois de ligar a chave e pode VOLTAR: dt negativo derrubava o app
            // (diário 15/12 09:18:37 e 09:24:51, coerceIn com faixa vazia). Nunca menos que 0.
            val dt = if (ultimo == 0L) 0.0 else ((t - ultimo) / 1000.0).coerceIn(0.0, 0.2)
            ultimo = t

            glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
            val c = cena ?: return
            val m = modelo ?: return
            atualizar(c, t, dt)
            val vp = c.vistaProj(aspecto)

            // chão: sombra e reflexo das luzes
            glDisable(GL_DEPTH_TEST); glEnable(GL_BLEND); glDepthMask(false)
            glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA)
            chao(vp, 0f, -0.05f, 1.55f, 3.3f, 0f, 0f, 0f, 0.65f)
            glBlendFunc(GL_ONE, GL_ONE)
            val farol = maxOf(c.luz["farol_esq"] ?: 0f, c.luz["farol_dir"] ?: 0f)
            if (farol > 0.01f) chao(vp, 0f, 3.9f, 1.9f, 1.5f, 0.55f * farol, 0.53f * farol, 0.47f * farol, 0f)
            val freio = c.luz["freio_esq"] ?: 0f; val re = c.luz["re_esq"] ?: 0f
            if (freio > 0.01f) chao(vp, 0f, -3.3f, 1.5f, 0.9f, 0.5f * freio, 0f, 0f, 0f)
            if (re > 0.01f) chao(vp, 0f, -3.6f, 1.4f, 1.1f, 0.4f * re, 0.4f * re, 0.4f * re, 0f)

            // carro
            glDisable(GL_BLEND); glEnable(GL_DEPTH_TEST); glDepthMask(true)
            glUseProgram(progCarro)
            val uMvp = glGetUniformLocation(progCarro, "uMvp"); val uM = glGetUniformLocation(progCarro, "uM")
            val uCor = glGetUniformLocation(progCarro, "uCor"); val uAcesa = glGetUniformLocation(progCarro, "uAcesa")
            glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, tex)
            glUniform1i(glGetUniformLocation(progCarro, "uTex"), 0)
            val aP = glGetAttribLocation(progCarro, "aP"); val aN = glGetAttribLocation(progCarro, "aN"); val aT = glGetAttribLocation(progCarro, "aT")
            glEnableVertexAttribArray(aP); glEnableVertexAttribArray(aN); glEnableVertexAttribArray(aT)
            for ((i, no) in m.nos.withIndex()) {
                val mo = c.matrizDo(no)
                glUniformMatrix4fv(uMvp, 1, false, Mat4.vezes(vp, mo), 0)
                glUniformMatrix4fv(uM, 1, false, mo, 0)
                val cor = Cena3d.corLuz(no.nome)
                glUniform3f(uCor, cor[0], cor[1], cor[2])
                glUniform1f(uAcesa, c.luz[no.nome] ?: 0f)
                glBindBuffer(GL_ARRAY_BUFFER, vbos[i])
                glVertexAttribPointer(aP, 3, GL_FLOAT, false, 32, 0)
                glVertexAttribPointer(aN, 3, GL_FLOAT, false, 32, 12)
                glVertexAttribPointer(aT, 2, GL_FLOAT, false, 32, 24)
                glDrawArrays(GL_TRIANGLES, 0, no.vertices)
            }
            glDisableVertexAttribArray(aP); glDisableVertexAttribArray(aN); glDisableVertexAttribArray(aT)

            // brilho em volta das luzes acesas (soma de cor)
            glDisable(GL_DEPTH_TEST); glEnable(GL_BLEND); glBlendFunc(GL_ONE, GL_ONE)
            glUseProgram(progHalo)
            val f = (1 / tan(15.0 * PI / 180)).toFloat()
            for (no in m.nos) {
                val a = c.luz[no.nome] ?: 0f
                if (a <= 0.01f) continue
                val vis = c.viradaParaCamera(no)
                val k = a * (0.2f + 0.8f * vis)
                if (k <= 0.02f) continue
                val p = Mat4.ponto(vp, no.centro[0], no.centro[1], no.centro[2])
                if (p[3] <= 0f) continue
                val r = no.raio * (if (no.nome.startsWith("farol") && (c.luz["alto"] ?: 0f) > 0.5f) 4.2f else 2.8f)
                val sy = r * f / p[3]; val sx = sy / aspecto
                val cor = Cena3d.corLuz(no.nome)
                glUniform4f(glGetUniformLocation(progHalo, "uCentro"), p[0] / p[3], p[1] / p[3], sx, sy)
                glUniform4f(glGetUniformLocation(progHalo, "uCor"), cor[0], cor[1], cor[2], k)
                desenharQuad(progHalo)
            }
            glDisable(GL_BLEND)
        }

        private fun chao(vp: FloatArray, cx: Float, cz: Float, sx: Float, sz: Float, r: Float, g: Float, b: Float, a: Float) {
            glUseProgram(progChao)
            glUniformMatrix4fv(glGetUniformLocation(progChao, "uMvp"), 1, false, vp, 0)
            glUniform4f(glGetUniformLocation(progChao, "uRet"), cx, cz, sx, sz)
            glUniform4f(glGetUniformLocation(progChao, "uCor"), r, g, b, a)
            desenharQuad(progChao)
        }

        private fun desenharQuad(prog: Int) {
            val aC = glGetAttribLocation(prog, "aC")
            glBindBuffer(GL_ARRAY_BUFFER, quad)
            glEnableVertexAttribArray(aC)
            glVertexAttribPointer(aC, 2, GL_FLOAT, false, 8, 0)
            glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
            glDisableVertexAttribArray(aC)
        }

        /** Estado do carro -> portas, luzes, rodas e câmera. */
        private fun atualizar(c: Cena3d, agora: Long, dt: Double) {
            val e = Carroceria.estado
            val ok = e.conhecido(agora)
            for (i in 0..3) {
                if (ok && e.portas[i] != portasAntes[i] && portasAntes[i] != null) {
                    alvoYaw = if (i == 1 || i == 3) Cena3d.LADO_DIREITO else Cena3d.BASE + 0.35; focoAte = agora + 8000
                }
                portasAntes[i] = e.portas[i]
                val alvo = if (ok && e.portas[i] == true) 1.0 else 0.0
                c.portas[i] += (alvo - c.portas[i]).coerceIn(-dt * 2.0, dt * 2.0)
            }
            val luzes = ok && e.luzes == true
            val alto = ok && e.farolAlto == true
            val freio = ok && e.freio == true
            val re = ok && e.re == true
            val pisca = (agora / 380) % 2 == 0L
            val setaRecente = agora - e.piscaHora < 15_000
            val sE = ok && setaRecente && (e.setaEsq || e.alerta) && pisca
            val sD = ok && setaRecente && (e.setaDir || e.alerta) && pisca
            if (re && !reAntes) { alvoYaw = Cena3d.TRASEIRA; focoAte = agora + 6000 }
            if (re) focoAte = maxOf(focoAte, agora + 3000)
            reAntes = re
            // seta da direita: vira um pouco para mostrar o lado do passageiro
            if (ok && setaRecente && e.setaDir && !e.alerta && !re) { alvoYaw = -0.35; focoAte = maxOf(focoAte, agora + 2500) }

            fun l(n: String, v: Float) { alvoLuz[n] = v }
            val f = if (alto) 1f else if (luzes) 0.75f else 0f
            l("farol_esq", f); l("farol_dir", f); l("alto", if (alto) 1f else 0f)
            val lt = if (luzes || alto) 0.6f else 0f
            l("lanterna_esq", lt); l("lanterna_dir", lt)
            val fr = if (freio) 1f else 0f
            l("freio_esq", fr); l("freio_dir", fr); l("freio_3", fr)
            val r = if (re) 1f else 0f
            l("re_esq", r); l("re_dir", r)
            l("seta_esq", if (sE) 1f else 0f); l("seta_tras_esq", if (sE) 1f else 0f)
            l("seta_dir", if (sD) 1f else 0f); l("seta_tras_dir", if (sD) 1f else 0f)
            for ((n, v) in alvoLuz) {
                val atual = c.luz[n] ?: 0f
                val passo = (dt * (if (n.startsWith("seta") || n.startsWith("freio")) 14 else 5)).toFloat()
                c.luz[n] = if (v > atual) minOf(v, atual + passo) else maxOf(v, atual - passo)
            }

            // rodas giram com a velocidade (km/h -> rad/s, raio ~0,4 m)
            val vel = Obd.valor("vel") ?: 0.0
            c.rodaAngulo = (c.rodaAngulo + vel / 3.6 / 0.4 * dt) % (2 * PI)

            // câmera
            val g = giroDedo; giroDedo -= g
            val inc = inclinaDedo; inclinaDedo -= inc
            c.yaw += g; c.pitch = (c.pitch + inc).coerceIn(0.05, 0.75)
            if (agora > arrastouAte) {
                val alvo = if (agora < focoAte) alvoYaw else Cena3d.BASE + 0.35 * sin(agora / 6000.0 * PI)
                var d = alvo - c.yaw
                while (d > PI) d -= 2 * PI
                while (d < -PI) d += 2 * PI
                c.yaw += d * (1 - Math.exp(-dt * 2.0))
                c.pitch += (0.30 - c.pitch) * (1 - Math.exp(-dt * 1.5))
            }
        }

        private fun floats(a: FloatArray) = ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder())
            .asFloatBuffer().apply { put(a); position(0) }

        private fun programa(vs: String, fs: String): Int {
            fun sombreador(tipo: Int, src: String): Int {
                val s = glCreateShader(tipo); glShaderSource(s, src); glCompileShader(s)
                val ok = IntArray(1); glGetShaderiv(s, GL_COMPILE_STATUS, ok, 0)
                if (ok[0] == 0) Log.e("S10Gl", glGetShaderInfoLog(s))
                return s
            }
            val p = glCreateProgram()
            glAttachShader(p, sombreador(GL_VERTEX_SHADER, vs)); glAttachShader(p, sombreador(GL_FRAGMENT_SHADER, fs))
            glLinkProgram(p)
            return p
        }
    }

    companion object {
        /** Diagnóstico (17/12/2026, dois carros 3D na tela): quantas vistas 3D existem e estão na janela agora. */
        val vivas: MutableSet<S10GlView> = java.util.Collections.synchronizedSet(HashSet())
        @Volatile var criadas = 0
        @Volatile var superficies = 0
        private const val VS_CARRO = """
            uniform mat4 uMvp; uniform mat4 uM;
            attribute vec3 aP; attribute vec3 aN; attribute vec2 aT;
            varying vec2 vT; varying float vL;
            void main() {
                gl_Position = uMvp * vec4(aP, 1.0);
                vec3 n = normalize((uM * vec4(aN, 0.0)).xyz);
                vL = 0.80 + 0.32 * max(dot(n, normalize(vec3(0.35, 0.8, 0.5))), 0.0);
                vT = aT;
            }"""
        private const val FS_CARRO = """
            precision mediump float;
            uniform sampler2D uTex; uniform vec3 uCor; uniform float uAcesa;
            varying vec2 vT; varying float vL;
            void main() {
                vec3 c = texture2D(uTex, vT).rgb * vL;
                c = mix(c, uCor * 1.2, uAcesa * 0.85);
                gl_FragColor = vec4(c, 1.0);
            }"""
        private const val VS_HALO = """
            attribute vec2 aC; uniform vec4 uCentro; varying vec2 v;
            void main() { v = aC; gl_Position = vec4(uCentro.xy + aC * uCentro.zw, 0.0, 1.0); }"""
        private const val FS_HALO = """
            precision mediump float;
            uniform vec4 uCor; varying vec2 v;
            void main() { float k = max(0.0, 1.0 - length(v)); k = k * k; gl_FragColor = vec4(uCor.rgb * k * uCor.a, 0.0); }"""
        private const val VS_CHAO = """
            attribute vec2 aC; uniform mat4 uMvp; uniform vec4 uRet; varying vec2 v;
            void main() { v = aC; gl_Position = uMvp * vec4(uRet.x + aC.x * uRet.z, 0.02, uRet.y + aC.y * uRet.w, 1.0); }"""
        private const val FS_CHAO = """
            precision mediump float;
            uniform vec4 uCor; varying vec2 v;
            void main() { float k = max(0.0, 1.0 - length(v)); k = k * k; gl_FragColor = vec4(uCor.rgb * k, uCor.a * k); }"""
    }
}
