package com.nciautomation.dock.data

import android.content.res.AssetManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Locale

/**
 * Idiomas. El texto en español del código es la clave; cada idioma es un archivo `i18n/lang/<código>.json`
 * compartido con las apps de computadora. Si a un idioma le falta un texto, se muestra en español.
 */
object Translations {
    const val SOURCE = "es"
    const val FALLBACK = "en"

    fun parse(json: String): Map<String, String> =
        Json.parseToJsonElement(json).jsonObject.mapValues { it.value.jsonPrimitive.content }

    /** [chosen] vacío = automático. Idioma del equipo si existe; si no, inglés; si no, español. */
    fun resolve(chosen: String, system: String, available: Set<String>): String =
        listOf(chosen, system.lowercase(), FALLBACK).firstOrNull { it == SOURCE || it in available } ?: SOURCE

    fun format(template: String, args: Array<out Any?>): String =
        if (args.isEmpty()) template
        else Regex("\\{(\\d)\\}").replace(template) { m -> args.getOrNull(m.groupValues[1].toInt())?.toString() ?: m.value }
}

/** Idioma activo. Leerlo desde Compose hace que la pantalla se redibuje al cambiarlo. */
object I18n {
    private data class Active(val code: String, val table: Map<String, String>)
    private var active by mutableStateOf(Active(Translations.SOURCE, emptyMap()))
    private var catalogs: Map<String, Map<String, String>> = emptyMap()

    val code: String get() = active.code
    val locale: Locale get() = Locale.forLanguageTag(active.code)

    /** Código y nombre de cada idioma disponible, para el selector. */
    val choices: List<Pair<String, String>>
        get() = listOf(Translations.SOURCE to "Español") + catalogs.entries.map { it.key to (it.value["_name"] ?: it.key) }.sortedBy { it.second }

    fun init(assets: AssetManager, chosen: String) {
        catalogs = (assets.list("lang") ?: emptyArray()).filter { it.endsWith(".json") }.mapNotNull { file ->
            // Un archivo mal escrito por quien traduce no debe impedir que la app abra.
            runCatching { file.removeSuffix(".json") to Translations.parse(assets.open("lang/$file").bufferedReader().use { it.readText() }) }.getOrNull()
        }.toMap()
        select(chosen)
    }

    fun select(chosen: String, system: String = Locale.getDefault().language) {
        val c = Translations.resolve(chosen, system, catalogs.keys)
        active = Active(c, catalogs[c].orEmpty())
    }

    fun text(source: String): String = active.table[source] ?: source
}

/** Texto visible en el idioma activo. Los datos van como {0}, {1}… */
fun tr(source: String, vararg args: Any?): String = Translations.format(I18n.text(source), args)

/** Marca un texto que se traducirá más tarde con `tr` (listas fijas o textos que llegan del Mac). */
fun trMark(source: String): String = source
