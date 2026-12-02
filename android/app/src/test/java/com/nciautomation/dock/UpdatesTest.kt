package com.nciautomation.dock

import com.nciautomation.dock.data.Updates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatesTest {
    private val manifest = "https://github.com/acme/dock/releases/latest/download/update.json"
    private val sha = "a".repeat(64)
    private fun json(version: String = "0.8.0", url: String = "https://github.com/acme/dock/releases/download/v0.8.0/NCI-Dock-0.8.0.apk", hash: String = sha, schema: Int = 1) =
        """{"schema":$schema,"version":"$version","notes":{"es":"Novedades","en":"What's new"},"android":{"sideload":{"url":"$url","sha256":"$hash","versionCode":24}}}"""

    @Test fun versionsCompareNumerically() {
        assertTrue(Updates.isNewer("0.7.10", "0.7.9"))
        assertTrue(Updates.isNewer("0.8.0", "0.7.4-sideload"))
        assertFalse(Updates.isNewer("0.7.4", "0.7.4-sideload"))
        assertFalse(Updates.isNewer("0.7.3", "0.7.4"))
        assertTrue(Updates.isNewer("1.0", "0.9.9"))
    }

    @Test fun parsesValidManifestInTheRightLanguage() {
        val en = Updates.parse(json(), manifest, "sideload", "en")!!
        assertEquals("0.8.0", en.version); assertEquals("What's new", en.notes); assertEquals(24, en.versionCode)
        assertEquals("Novedades", Updates.parse(json(), manifest, "sideload", "es")!!.notes)
        assertEquals("What's new", Updates.parse(json(), manifest, "sideload", "fr")!!.notes)
    }

    @Test fun rejectsBadManifests() {
        assertNull("sin variante", Updates.parse(json(), manifest, "full", "es"))
        assertNull("hash corto", Updates.parse(json(hash = "abc"), manifest, "sideload", "es"))
        assertNull("versión rara", Updates.parse(json(version = "latest"), manifest, "sideload", "es"))
        assertNull("esquema desconocido", Updates.parse(json(schema = 2), manifest, "sideload", "es"))
        assertNull("no es JSON", Updates.parse("<html>", manifest, "sideload", "es"))
        assertNull("otra publicación", Updates.parse(json(url = "https://github.com/evil/dock/releases/download/v1/x.apk"), manifest, "sideload", "es"))
        assertNull("http", Updates.parse(json(url = "http://github.com/acme/dock/releases/download/v0.8.0/x.apk"), manifest, "sideload", "es"))
    }

    @Test fun downloadsMustStayInTheSameRelease() {
        assertTrue(Updates.allowedDownload(manifest, "https://github.com/acme/dock/releases/download/v9/a.apk", false))
        assertFalse(Updates.allowedDownload(manifest, "https://github.com/acme/other/releases/download/v9/a.apk", false))
        assertFalse(Updates.allowedDownload(manifest, "https://github.com/acme/dock/releases/download/../../x", false))
        assertFalse(Updates.allowedDownload("http://10.0.2.2:8765/update.json", "http://10.0.2.2:8765/a.apk", false))
        assertTrue(Updates.allowedDownload("http://10.0.2.2:8765/update.json", "http://10.0.2.2:8765/a.apk", true))
        assertFalse(Updates.allowedDownload("http://10.0.2.2:8765/update.json", "http://10.0.2.3:8765/a.apk", true))
        assertNotNull(Updates.parse(json(url = "https://github.com/acme/dock/releases/download/v0.8.0/a.apk"), manifest, "sideload", "es"))
    }
}
