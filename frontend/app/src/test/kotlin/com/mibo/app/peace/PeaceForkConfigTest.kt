package com.mibo.app.peace

import com.mibo.app.data.Updater
import com.mibo.app.ui.PEACE_WEIBO_RED_DARK
import com.mibo.app.ui.PEACE_WEIBO_RED_LIGHT
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 独立 Fork 防回归守卫测试：
 * 保证每次同步上游或发版前，更新源、零莫奈、零分享、零网盘更新与独立包名均未被污染。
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
    }

    @Test
    fun launcherIconHasNoMonochromeAndHasDayNightColors() {
        val launcherXml = File(appRoot(), "src/main/res/mipmap-anydpi-v26/ic_launcher.xml").readText()
        assertFalse("Adaptive icon must omit <monochrome> to disable Monet", launcherXml.contains("<monochrome"))
        val lightColors = File(appRoot(), "src/main/res/values/colors.xml").readText()
        val nightColors = File(appRoot(), "src/main/res/values-night/colors.xml").readText()
        assertTrue(lightColors.contains("#E6162D"))
        assertTrue(nightColors.contains("#FF5C6C"))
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
