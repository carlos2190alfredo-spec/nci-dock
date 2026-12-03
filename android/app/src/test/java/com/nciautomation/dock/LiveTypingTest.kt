package com.nciautomation.dock

import com.nciautomation.dock.ui.LiveTyping
import com.nciautomation.dock.ui.TypingEdit
import org.junit.Assert.assertEquals
import org.junit.Test

class LiveTypingTest {
    @Test fun cadaLetraSeEnviaAlEscribirla() {
        assertEquals(TypingEdit(0, "h"), LiveTyping.diff("", "h"))
        assertEquals(TypingEdit(0, "o"), LiveTyping.diff("h", "ho"))
        assertEquals(TypingEdit(0, "la"), LiveTyping.diff("ho", "hola"))
    }

    @Test fun borrarEnviaUnaTeclaDeBorrarPorLetra() {
        assertEquals(TypingEdit(1, ""), LiveTyping.diff("hola", "hol"))
        assertEquals(TypingEdit(4, ""), LiveTyping.diff("hola", ""))
    }

    @Test fun reemplazarBorraLoViejoYEscribeLoNuevo() {
        // Corrección del teclado: «hlaa» -> «hola» conserva «h», borra «laa» y escribe «ola».
        assertEquals(TypingEdit(3, "ola"), LiveTyping.diff("hlaa", "hola"))
        assertEquals(TypingEdit(0, ""), LiveTyping.diff("igual", "igual"))
    }

    @Test fun losTopesAcotanLoQueSeEnvia() {
        assertEquals(LiveTyping.MAX_DELETES, LiveTyping.diff("x".repeat(300), "").deletes)
        assertEquals(LiveTyping.MAX_INSERT, LiveTyping.diff("", "y".repeat(900)).insert.length)
        assertEquals(LiveTyping.MAX_MIRROR, LiveTyping.mirror("z".repeat(900)).length)
    }
}
