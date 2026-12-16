package com.centrals10.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale

class LogSistemaTest {
    @Test fun horaDaLinha() {
        val f = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
        val agora = f.parse("2026-12-15 10:00:00.000")!!.time
        val l = "12-15 09:14:22.123  1234  1300 I ActivityTaskManager: START u0 {act=android.intent.action.MAIN}"
        assertEquals(f.parse("2026-12-15 09:14:22.123")!!.time, LogSistema.horaDaLinha(l, agora))
        // Virada de ano: linha de 31/12 lida em 01/01
        val jan = f.parse("2027-01-01 00:00:10.000")!!.time
        assertEquals(f.parse("2026-12-31 23:59:59.000")!!.time, LogSistema.horaDaLinha("12-31 23:59:59.000 1 1 I x: y", jan))
    }

    @Test fun filtro() {
        assertTrue(LogSistema.FILTRO.containsMatchIn("I ActivityTaskManager: START u0 {cmp=com.dofun.variety/.Main}"))
        assertTrue(LogSistema.FILTRO.containsMatchIn("I am_focused_stack: [0,1,0,reason]"))
        assertTrue(LogSistema.FILTRO.containsMatchIn("W bt_btm_sec: btm_sec_disconnected"))
        assertTrue(LogSistema.FILTRO.containsMatchIn("I BluetoothBondStateMachine: Bond state changed"))
        assertFalse(LogSistema.FILTRO.containsMatchIn("D OpenGLRenderer: frame"))
    }
}
