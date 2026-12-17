package com.mibo.app.ui

import androidx.compose.ui.graphics.Color
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ThemeAccentTest {

    @Test
    fun withAccentOverridesPrimaryWhileKeepingSurfaces() {
        val baseLight = lightColorScheme(background = Color(0xFFF0F1F2))
        assertEquals(baseLight, baseLight.withAccent(0, dark = false))

        val orange = 0xFFFF8200.toInt()
        val themedLight = baseLight.withAccent(orange, dark = false)
        assertEquals(Color(orange), themedLight.primary)
        assertEquals(baseLight.background, themedLight.background)
        assertEquals(baseLight.surfaceContainer, themedLight.surfaceContainer)

        val baseDark = darkColorScheme()
        val deepBlue = 0xFF050A30.toInt()
        val themedDark = baseDark.withAccent(deepBlue, dark = true)
        assertNotEquals(Color(deepBlue), themedDark.primary)
        assertEquals(baseDark.background, themedDark.background)
    }
}
