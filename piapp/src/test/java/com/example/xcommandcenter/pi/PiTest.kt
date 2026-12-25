package com.example.xcommandcenter.pi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PiTest {
    @Test
    fun codesAreThreeGroupsOfFourWithoutLookAlikes() {
        repeat(50) {
            val c = PiSettings.newCode()
            assertTrue(c, Regex("[a-z2-9]{4}-[a-z2-9]{4}-[a-z2-9]{4}").matches(c))
            assertTrue(c, c.none { it in "ilo01" })
        }
    }

    @Test
    fun theWebsiteKeyIsSixGroups() {
        val k = PiSettings.newCode(groups = 6)
        assertTrue(k, Regex("([a-z2-9]{4}-){5}[a-z2-9]{4}").matches(k))
    }

    @Test
    fun theInstallScriptPointsAtThePhoneWithTheCode() {
        val s = CodeServer.bootstrap("SRC=\"__SOURCE__\"\nexport ME_CODE=\"__CODE__\"", "http://192.168.1.5:8767", "abcd-efgh-jkmn")
        assertEquals("SRC=\"http://192.168.1.5:8767\"\nexport ME_CODE=\"abcd-efgh-jkmn\"", s)
    }

    @Test
    fun nothingElseGetsIntoTheScript() {
        val s = CodeServer.bootstrap("\"__SOURCE__\" \"__CODE__\"", "http://x\"; rm -rf /", "ab\$(reboot)cd")
        assertEquals("\"http://xrmrf/\" \"abrebootcd\"", s)
    }
}

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35])
class CodeServerTest {
    @Test
    fun servesTheScriptAndTheBundle() = kotlinx.coroutines.runBlocking {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val server = CodeServer(context, "abcd-efgh-jkmn", port = 18767)
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO)
        server.start(scope) {}
        try {
            val script = java.net.URL("http://127.0.0.1:18767/get").readText()
            assertTrue(script, script.contains("SRC=\"http://127.0.0.1:18767\""))
            assertTrue(script, script.contains("ME_CODE=\"abcd-efgh-jkmn\""))
            val c = java.net.URL("http://127.0.0.1:18767/manage-everything-pi.tgz").openConnection() as java.net.HttpURLConnection
            val n = c.inputStream.use { it.readBytes().size }
            assertEquals(c.contentLength, n)
            assertTrue(n > 1_000_000)
        } finally {
            server.stop()
        }
    }
}

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
class SiteUploadTest {
    @Test
    fun picturesAreReadFromTheCopy() {
        val json = """{"format":1,"level":"PUBLIC","images":[[["IDEA",3],["idea-3-ab12cd.jpg","idea-3-ef34ab.jpg"]],[["PERSON",1],["person-1-0a0b0c.jpg"]]]}"""
        assertEquals(setOf("idea-3-ab12cd.jpg", "idea-3-ef34ab.jpg", "person-1-0a0b0c.jpg"), SiteUpload.pictureNames(json))
        assertEquals(emptySet<String>(), SiteUpload.pictureNames("""{"format":1}"""))
    }
}
