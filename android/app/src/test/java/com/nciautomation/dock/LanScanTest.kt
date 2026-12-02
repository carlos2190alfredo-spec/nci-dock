package com.nciautomation.dock

import com.nciautomation.dock.net.LanScan
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket

class LanScanTest {
    @Test fun cubreLaSubredSinLaPropiaDireccion() {
        val h = LanScan.hosts("192.168.50.20")
        assertEquals(253, h.size)
        assertTrue("192.168.50.20" !in h && "192.168.50.1" in h && "192.168.50.254" in h)
        assertEquals("192.168.50.19", h.first())
    }

    @Test fun noExploraRedesPublicasNiTextoInvalido() {
        assertTrue(LanScan.hosts("8.8.8.8").isEmpty())
        assertTrue(LanScan.hosts("172.32.0.5").isEmpty())
        assertTrue(LanScan.hosts("fe80::1").isEmpty())
        assertEquals(253, LanScan.hosts("10.1.2.3").size)
        assertEquals(253, LanScan.hosts("172.20.10.4").size)
    }

    @Test fun encuentraSoloElPuertoAbierto() = runBlocking {
        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { s ->
            assertEquals(listOf("127.0.0.1"), LanScan.open(listOf("127.0.0.1"), s.localPort))
        }
        val closed = ServerSocket(0).use { it.localPort }
        assertTrue(LanScan.open(listOf("127.0.0.1"), closed).isEmpty())
    }
}
