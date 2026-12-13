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
