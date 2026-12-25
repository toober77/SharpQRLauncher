package com.github.toober77.sharpqrlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {
    @Test fun stripsLeadingV() {
        assertEquals("1.1.0", UpdateChecker.stripV("v1.1.0"))
        assertEquals("1.1.0", UpdateChecker.stripV("V1.1.0"))
        assertEquals("1.1.0", UpdateChecker.stripV(" 1.1.0 "))
    }

    @Test fun comparesNumerically() {
        assertTrue(UpdateChecker.compare("v1.0.10", "1.0.9") > 0)
        assertTrue(UpdateChecker.compare("1.1.0", "v1.0.3") > 0)
        assertTrue(UpdateChecker.compare("2.0", "1.9.9") > 0)
        assertEquals(0, UpdateChecker.compare("v1.1", "1.1.0"))
        assertTrue(UpdateChecker.compare("1.0.3", "1.1.0") < 0)
    }

    @Test fun invalidVersionsAreNotNewer() {
        assertNull(UpdateChecker.parseVersion("abc"))
        assertNull(UpdateChecker.parseVersion(""))
        assertNull(UpdateChecker.parseVersion(null))
        assertFalse(UpdateChecker.isNewer("latest", "1.0.3"))
        assertFalse(UpdateChecker.isNewer("1.1.0", "1.1.0"))
        assertTrue(UpdateChecker.isNewer("v1.1.0", "1.0.3"))
    }

    @Test fun parsesReleaseJson() {
        val json = """
        {"tag_name":"v1.1.0","body":"更新說明\n第二行","html_url":"https://github.com/toober77/SharpQRLauncher/releases/tag/v1.1.0",
         "assets":[
           {"name":"notes.txt","browser_download_url":"https://example.com/notes.txt","size":10},
           {"name":"SharpQRLauncher-v1.1.0.apk","browser_download_url":"https://github.com/toober77/SharpQRLauncher/releases/download/v1.1.0/SharpQRLauncher-v1.1.0.apk","size":12345}
         ]}
        """.trimIndent()
        val r = UpdateChecker.parseRelease(json)!!
        assertEquals("v1.1.0", r.tag)
        assertEquals("v1.1.0", r.display)
        assertEquals("更新說明\n第二行", r.notes)
        assertTrue(r.apkUrl!!.endsWith("SharpQRLauncher-v1.1.0.apk"))
        assertEquals(12345L, r.apkSize)
    }

    @Test fun handlesMissingAssetsAndBadJson() {
        val r = UpdateChecker.parseRelease("""{"tag_name":"v1.2.0","body":null,"assets":[]}""")!!
        assertNull(r.apkUrl)
        assertEquals("", r.notes)
        assertNull(UpdateChecker.parseRelease("not json"))
        assertNull(UpdateChecker.parseRelease("""{"message":"Not Found"}"""))
    }
}
