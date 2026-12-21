package com.sudocodyk.buddylist

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v2.0.2: full-bleed Sorcerer Mickey sky behind the status bar / cutout, and bottom bars clear of the Titan's bottom edge. */
class V202CutoutAndBottomBarTest {
    private val ui = File("src/main/java/com/sudocodyk/buddylist/ui").let { if (it.isDirectory) it else File("app/src/main/java/com/sudocodyk/buddylist/ui") }
    private fun read(p: String) = File(ui, p).readText()

    @Test fun appRootNoLongerPadsTheTop() {
        val s = read("AppRoot.kt")
        assertFalse(s.contains("windowInsetsPadding(WindowInsets.safeDrawing)"))
        assertTrue(s.contains("WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom"))
    }

    @Test fun bannerGrowsUpIntoTheStatusBarInset() {
        val s = read("disney/DisneyChrome.kt")
        assertTrue(s.contains("WindowInsets.safeDrawing.getTop(density)"))
        assertTrue(s.contains("(w / 3f).roundToInt() + topInsetPx"))
        assertTrue(s.contains("extendBehindStatusBar: Boolean = false"))
        assertTrue(read("disney/DisneyPanels.kt").contains("extendBehindStatusBar = true"))
        assertTrue(read("disney/ChatWindow.kt").contains("windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))"))
    }

    @Test fun bottomBarsHaveBreathingRoom() {
        assertTrue(read("disney/BuddyListHome.kt").contains("padding(start = 16.dp, end = 16.dp, top = 7.dp, bottom = 14.dp)"))
        assertTrue(read("disney/ChatWindow.kt").contains("padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp)"))
    }
}
