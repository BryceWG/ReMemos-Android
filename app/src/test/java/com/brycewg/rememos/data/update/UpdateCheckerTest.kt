package com.brycewg.rememos.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {
    @Test
    fun comparesSemanticVersionsLikeDesktop() {
        assertEquals(1, compareVersions("0.6.0", "0.5.9"))
        assertEquals(1, compareVersions("v0.6.0", "0.5.0"))
        assertEquals(0, compareVersions("0.6.0", "v0.6.0"))
        assertEquals(0, compareVersions("0.6.0-beta.1", "0.6.0"))
        assertEquals(-1, compareVersions("0.5.9", "0.6.0"))
        assertEquals(-1, compareVersions("0.5", "0.5.1"))
        assertEquals(1, compareVersions("1", "0.99.99"))
        assertEquals(0, compareVersions("", "0"))
    }

    @Test
    fun parsesReleaseInfoAndEvaluatesUpdate() {
        val info = parseReleaseInfo(
            """{"version":" 0.7.0 ","releaseDate":"2026-12-30","notes":"新功能","downloadUrl":"https://example.com/releases"}""",
        )
        assertEquals("0.7.0", info.version)
        assertEquals("新功能", info.notes)
        val result = evaluateUpdate("0.6.0", info)
        assertTrue(result.hasUpdate)
        assertEquals("0.6.0", result.currentVersion)
        val same = evaluateUpdate("v0.7.0", info)
        assertFalse(same.hasUpdate)
        try {
            parseReleaseInfo("""{"notes":"no version"}""")
            error("expected failure")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }

    @Test
    fun effectiveUrlUsesDefaultWhenCustomBlank() {
        assertEquals(DEFAULT_UPDATE_URL, effectiveUpdateUrl("   "))
        assertEquals("https://updates.example.com/version.json", effectiveUpdateUrl(" https://updates.example.com/version.json "))
        assertEquals("0.6.0", normalizeVersion("v0.6.0+build.1"))
    }
}
