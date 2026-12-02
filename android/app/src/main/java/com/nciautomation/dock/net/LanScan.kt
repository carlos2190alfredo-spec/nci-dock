package com.nciautomation.dock.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Respaldo para redes que filtran Bonjour: busca quién escucha en el puerto de NCI Dock en la
 * subred del teléfono. Un puerto abierto no da confianza: solo el Mac emparejado puede cifrar
 * con la credencial del dispositivo, y la dirección se guarda únicamente después de comprobarlo.
 */
object LanScan {
    /** Direcciones del mismo bloque /24 que [ownIp] (sin la propia). Solo redes privadas. */
    fun hosts(ownIp: String): List<String> {
        val o = ownIp.split('.').mapNotNull { it.toIntOrNull() }
        if (o.size != 4 || o.any { it !in 0..255 }) return emptyList()
        val private = o[0] == 10 || (o[0] == 172 && o[1] in 16..31) || (o[0] == 192 && o[1] == 168)
        if (!private) return emptyList()
        val base = "${o[0]}.${o[1]}.${o[2]}."
        // Primero las direcciones cercanas: el reparto DHCP suele dar números contiguos.
        return (1..254).filter { it != o[3] }.sortedBy { kotlin.math.abs(it - o[3]) }.map { base + it }
    }

    suspend fun open(hosts: List<String>, port: Int, timeoutMs: Int = 500, parallel: Int = 32): List<String> = coroutineScope {
        val gate = Semaphore(parallel)
        hosts.map { h ->
            async(Dispatchers.IO) {
                gate.withPermit {
                    try { Socket().use { it.connect(InetSocketAddress(h, port), timeoutMs) }; h } catch (_: Exception) { null }
                }
            }
        }.awaitAll().filterNotNull()
    }
}
