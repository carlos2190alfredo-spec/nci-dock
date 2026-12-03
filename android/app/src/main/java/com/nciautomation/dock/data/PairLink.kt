package com.nciautomation.dock.data

import com.nciautomation.dock.net.Base32

/** Enlace de emparejamiento `ncidock://pair?...` (el mismo contenido del QR del Mac), abierto desde cualquier lector. */
data class PairLink(val host: String, val port: Int, val token: ByteArray, val fingerprint: String, val macName: String) {
    companion object {
        private val hostRe = Regex("^([0-9]{1,3}(\\.[0-9]{1,3}){3}|[A-Za-z0-9]([A-Za-z0-9.-]{0,60}[A-Za-z0-9])?)$")
        private val fpRe = Regex("^[0-9A-Fa-f:]{4,95}$")

        /** nil si no es un enlace de emparejamiento válido. Nada se envía hasta que la persona lo confirma. */
        fun parse(scheme: String?, host: String?, query: (String) -> String?): PairLink? {
            if (scheme != "ncidock" || host != "pair") return null
            val h = query("h")?.takeIf { hostRe.matches(it) } ?: return null
            val p = query("p")?.toIntOrNull()?.takeIf { it in 1025..65535 } ?: 47420
            val token = query("t")?.let { Base32.decode(it) }?.takeIf { it.size == 10 } ?: return null
            // La huella es obligatoria: sin ella no se podría comprobar que el equipo es el Mac (el QR del Mac siempre la incluye).
            val f = query("f")?.takeIf { fpRe.matches(it) } ?: return null
            val name = (query("n") ?: "Mac").filter { it.isLetterOrDigit() || it in " ._-’'" }.take(40).ifBlank { "Mac" }
            return PairLink(h, p, token, f, name)
        }
    }
}
