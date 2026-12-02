package com.nciautomation.dock

import com.nciautomation.dock.data.Translations
import org.junit.Assert.assertEquals
import org.junit.Test

class I18nTest {
    private val available = setOf("en", "pt")

    @Test fun eligeIdioma() {
        assertEquals("pt", Translations.resolve("", "pt", available))
        assertEquals("es", Translations.resolve("", "es", available))
        assertEquals("en", Translations.resolve("", "ja", available))       // sin traducción: inglés
        assertEquals("es", Translations.resolve("es", "en", available))     // la elección manda
        assertEquals("pt", Translations.resolve("fr", "pt", available))     // elección que ya no existe
        assertEquals("es", Translations.resolve("", "ja", emptySet()))
    }

    @Test fun intercalaDatosEnCualquierOrden() {
        assertEquals("5 of Ana", Translations.format("{1} of {0}", arrayOf("Ana", 5)))
        assertEquals("100% {2}", Translations.format("{0}% {2}", arrayOf(100)))
        assertEquals("\$1 {x}", Translations.format("{0} {x}", arrayOf("\$1")))
        assertEquals("sin datos {0}", Translations.format("sin datos {0}", emptyArray()))
    }

    @Test fun leeCatalogo() {
        assertEquals(mapOf("_name" to "English", "Inicio" to "Home"), Translations.parse("""{"_name":"English","Inicio":"Home"}"""))
    }
}
