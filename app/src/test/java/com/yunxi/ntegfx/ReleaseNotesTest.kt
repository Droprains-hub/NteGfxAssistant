package com.yunxi.ntegfx

import com.yunxi.ntegfx.ui.shouldShowReleaseNotes
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class ReleaseNotesTest {
    @Test fun firstRunDistinguishesUpgradeFromFreshInstall() {
        assertTrue(shouldShowReleaseNotes(210, null) { true })
        assertFalse(shouldShowReleaseNotes(210, null) { false })
    }

    @Test fun changedVersionsPromptAgain() {
        assertTrue(shouldShowReleaseNotes(211, 210) { false })
        assertFalse(shouldShowReleaseNotes(210, 210) { true })
        assertTrue(shouldShowReleaseNotes(209, 210) { true })
        assertFalse(shouldShowReleaseNotes(209, 209) { true })
    }

    @Test fun packagedNotesMatchProjectMarkdown() {
        val lines = File("../RELEASE_NOTES.md").readLines()
        assertEquals(lines.joinToString("\n") { it.removeSuffix("\\") }, BuildConfig.RELEASE_NOTES)
        assertTrue(BuildConfig.RELEASE_NOTES.isNotBlank())
    }
}
