package com.mibo.app.peace

import androidx.compose.ui.unit.dp
import com.mibo.app.data.Updater
import com.mibo.app.ui.AppBarGlassExtraHeight
import com.mibo.app.ui.PEACE_WEIBO_RED_DARK
import com.mibo.app.ui.PEACE_WEIBO_RED_LIGHT
import com.mibo.app.ui.liquidGlassActive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 独立 Fork 防回归守卫测试：
 * 保证每次同步上游或发版前，更新源、零莫奈、零分享、零网盘更新、独立包名及纯 Miuix 视觉统一规范均未被污染。
 */
class PeaceForkConfigTest {

    private fun appRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "src/main").exists()) cwd else File(cwd, "app")
    }

    @Test
    fun updaterPointsExclusivelyToWeiboPeaceRepo() {
        assertEquals(
            "https://api.github.com/repos/ujigami27-netizen/WeiboPeace/releases?per_page=100",
            Updater.ReleasesUrl,
        )
        assertFalse(Updater.ReleasesUrl.contains("asoluya"))
    }

    @Test
    fun staticWeiboRedThemeHasNoMonetDependency() {
        assertEquals(0xFFE6162D.toInt(), PEACE_WEIBO_RED_LIGHT)
        assertEquals(0xFFFF5C6C.toInt(), PEACE_WEIBO_RED_DARK)
        val themeKt = File(appRoot(), "src/main/kotlin/com/mibo/app/ui/Theme.kt").readText()
        assertFalse("Theme.kt must not reference system_accent1", themeKt.contains("system_accent1"))
        assertFalse("Theme.kt must not contain monetStyleArgb", themeKt.contains("monetStyleArgb"))
        assertTrue("Theme.kt must use official Miuix lightColorScheme()", themeKt.contains("lightColorScheme()"))
        assertTrue("Theme.kt must use official Miuix darkColorScheme()", themeKt.contains("darkColorScheme()"))

        val pageUtilsKt = File(appRoot(), "src/main/kotlin/com/mibo/app/ui/PageUtils.kt").readText()
        assertFalse("PageUtils.kt must not override Miuix dark OLED black with #303030", pageUtilsKt.contains("0xFF303030"))
    }

    @Test
    fun miuixUnifiedSurfacesHaveZeroLiquidGlassOrLegacyBorders() {
        assertEquals(0.dp, AppBarGlassExtraHeight)
        assertFalse("Liquid glass must remain disabled", liquidGlassActive(null))

        val shellKt = File(appRoot(), "src/main/kotlin/com/mibo/app/ui/Shell.kt").readText()
        assertFalse("Top/bottom indicator pills must not use colored 1.5dp borders", shellKt.contains("primary.copy(alpha = 0.55f)"))
    }

    @Test
    fun launcherIconHasNoMonochromeAndHasDayNightColors() {
        val launcherXml = File(appRoot(), "src/main/res/mipmap-anydpi-v26/ic_launcher.xml").readText()
        assertFalse("Adaptive icon must omit <monochrome> to disable Monet", launcherXml.contains("<monochrome"))
        val lightColors = File(appRoot(), "src/main/res/values/colors.xml").readText()
        val nightColors = File(appRoot(), "src/main/res/values-night/colors.xml").readText()
        assertTrue(lightColors.contains("""name="ic_launcher_background">#FFFFFF"""))
        assertTrue(lightColors.contains("#E6162D"))
        assertTrue(lightColors.contains("#FF8200"))
        assertTrue(nightColors.contains("""name="ic_launcher_background">#1C1C1E"""))
        assertTrue(nightColors.contains("#F22C42"))
        assertTrue(nightColors.contains("#FF951A"))
    }

    @Test
    fun independentApplicationIdAndZeroCloudShareOrActionSend() {
        val gradle = File(appRoot(), "build.gradle.kts").readText()
        assertTrue(gradle.contains("""applicationId = "io.github.ujigami27.weibopeace""""))

        val updateKt = File(appRoot(), "src/main/kotlin/com/mibo/app/data/Update.kt").readText()
        assertFalse(updateKt.contains("yun.139.com"))
        assertFalse(updateKt.contains("pan.quark.cn"))

        val shareCardKt = File(appRoot(), "src/main/kotlin/com/mibo/app/ui/components/ShareCard.kt").readText()
        assertFalse(shareCardKt.contains("ACTION_SEND"))
        assertFalse(shareCardKt.contains("createChooser"))

        val rewardPng = File(appRoot(), "src/main/res/drawable-nodpi/reward_code.png")
        assertFalse("Upstream reward_code.png must be removed", rewardPng.exists())
    }
}
