package com.jotty.android.ui.theme

import androidx.compose.ui.graphics.Color
import com.jotty.android.data.api.ServerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerColorSchemeTest {
    private val darkPalette =
        mapOf(
            "--background" to "12 20 53",
            "--foreground" to "243 244 246",
            "--card" to "12 20 53",
            "--primary" to "205 6 157",
            "--primary-foreground" to "243 244 246",
            "--secondary" to "21 14 60",
            "--muted-foreground" to "163 156 175",
            "--border" to "38 47 63",
            "--destructive" to "239 68 68",
        )
    private val lightPalette = mapOf("--background" to "255 255 255", "--foreground" to "10 10 10", "--primary" to "#CD069D")

    @Test
    fun parseServerThemeColor_readsRgbTripletsAndHex() {
        assertEquals(Color(12, 20, 53), parseServerThemeColor("12 20 53"))
        assertEquals(Color(12, 20, 53), parseServerThemeColor(" 12, 20, 53 / 0.5 "))
        assertEquals(Color(0xFFCD069D), parseServerThemeColor("#CD069D"))
        assertNull(parseServerThemeColor("12 20"))
        assertNull(parseServerThemeColor("12 20 300"))
        assertNull(parseServerThemeColor("hsl(1 2% 3%)"))
        assertNull(parseServerThemeColor(null))
    }

    @Test
    fun fixedTheme_ignoresPreferredModeAndUsesItsOwnDarkness() {
        val theme = ServerTheme(mode = "fixed", variables = darkPalette)
        val scheme = assertNotNullScheme(serverColorScheme(theme, preferDark = false))
        assertTrue(scheme.dark)
        assertEquals(Color(12, 20, 53), scheme.scheme.background)
        assertEquals(Color(243, 244, 246), scheme.scheme.onBackground)
        assertEquals(Color(205, 6, 157), scheme.scheme.primary)
        assertEquals(Color(21, 14, 60), scheme.scheme.surfaceContainer)
        assertEquals(Color(239, 68, 68), scheme.scheme.error)
    }

    @Test
    fun systemTheme_followsPreferredMode() {
        val theme = ServerTheme(mode = "system", variables = lightPalette, darkVariables = darkPalette)
        assertFalse(assertNotNullScheme(serverColorScheme(theme, preferDark = false)).dark)
        assertTrue(assertNotNullScheme(serverColorScheme(theme, preferDark = true)).dark)
    }

    @Test
    fun missingThemeOrCoreColours_givesNull() {
        assertNull(serverColorScheme(null, preferDark = true))
        assertNull(serverColorScheme(ServerTheme(variables = mapOf("--background" to "1 2 3")), preferDark = true))
        assertNull(serverColorScheme(ServerTheme(variables = darkPalette + ("--primary" to "nope")), preferDark = true))
    }

    private fun assertNotNullScheme(scheme: ServerColorScheme?): ServerColorScheme = requireNotNull(scheme)
}
