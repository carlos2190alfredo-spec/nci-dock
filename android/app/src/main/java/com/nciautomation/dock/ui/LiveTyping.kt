package com.nciautomation.dock.ui

/** Cambio entre dos versiones del campo de texto: cuántas teclas «borrar» y qué texto nuevo enviar al Mac. */
internal data class TypingEdit(val deletes: Int, val insert: String)

internal object LiveTyping {
    const val MAX_DELETES = 100
    const val MAX_INSERT = 500
    const val MAX_MIRROR = 200

    /** Lo común al principio se conserva; lo que sobra del texto viejo se borra y lo nuevo se escribe. */
    fun diff(old: String, new: String): TypingEdit {
        var p = 0
        val m = minOf(old.length, new.length)
        while (p < m && old[p] == new[p]) p++
        return TypingEdit((old.length - p).coerceAtMost(MAX_DELETES), new.substring(p).take(MAX_INSERT))
    }

    /** El campo solo refleja lo escrito: se acota para no crecer sin fin. */
    fun mirror(text: String) = if (text.length > MAX_MIRROR) text.takeLast(MAX_MIRROR) else text
}
