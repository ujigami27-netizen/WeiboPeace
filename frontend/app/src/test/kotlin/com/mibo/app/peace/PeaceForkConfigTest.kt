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
    fun miuixUnifiedSurfacesHaveOfficialBlurAndZeroJellyBloat() {
        assertEquals(0.dp, AppBarGlassExtraHeight)
        assertFalse("Liquid glass must remain disabled", liquidGlassActive(null))

        val blurKt = File(appRoot(), "src/main/kotlin/com/mibo/app/ui/Blur.kt").readText()
        assertTrue("Blur.kt must enable official Miuix blur engine", blurKt.contains("fun blurEffectsEnabled(): Boolean = true"))
        assertTrue("AppBarSurface must use official progressiveTextureBlur", blurKt.contains("progressiveTextureBlur("))
        assertTrue("AppBarSurface must use official ProgressiveBlur.Top", blurKt.contains("ProgressiveBlur.Top"))
        assertTrue("AppBarSurface must use official GlassTopAppBarDefaults.BandOverhang", blurKt.contains("GlassTopAppBarDefaults.BandOverhang"))
        assertTrue("AppBarSurface must use official GlassTopAppBarDefaults.bandBrush fallback", blurKt.contains("GlassTopAppBarDefaults.bandBrush"))
        assertFalse("Blur.kt must not apply 0.5x HyperChanger blur hack", blurKt.contains("blurRadius * 0.5f"))

        val shellKt = File(appRoot(), "src/main/kotlin/com/mibo/app/ui/Shell.kt").readText()
        assertFalse("Top/bottom indicator pills must not use colored 1.5dp borders", shellKt.contains("primary.copy(alpha = 0.55f)"))
        assertFalse("FloatingTabItem must not use 1.18f jelly press bloat", shellKt.contains("1.18f"))
        assertFalse("FloatingBottomBar must not use manual Euler frame loop", shellKt.contains("1500f * (target - pos)"))
        assertTrue("FloatingBottomBar must use official GlassMotion.edgeSpring", shellKt.contains("GlassMotion.edgeSpring"))
        assertTrue("FloatingBottomBar must use official GlassMotion.navDragFollow", shellKt.contains("GlassMotion.navDragFollow"))
        assertTrue("FloatingBottomBar must use official GlassNavigationBarDefaults", shellKt.contains("GlassNavigationBarDefaults"))

        val commonKt = File(appRoot(), "src/main/kotlin/com/mibo/app/ui/components/Common.kt").readText()
        assertFalse("TopBarTextButton must not use 1.06x press bloat", commonKt.contains("1f + 0.06f * pressProgress"))
        val detailKt = File(appRoot(), "src/main/kotlin/com/mibo/app/screen/DetailScreen.kt").readText()
        assertFalse("Detail bottom toolbar must not use 1.04x press bloat", detailKt.contains("1f + 0.04f * pressProgress"))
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

    @Test
    fun searchHotDiscoveryAndStatusBarBlurAndReadOnlyConsistencyGuards() {
        val shellKt = File(appRoot(), "src/main/kotlin/com/mibo/app/ui/Shell.kt").readText()
        assertFalse("FeedTitleRow must not use auto-focusing InputField over Hot Search", Regex("""^\s*InputField\(""", RegexOption.MULTILINE).containsMatchIn(shellKt))
        assertTrue("Shell must mount stationary StatusBarProgressiveBlurBand when top bar hides", shellKt.contains("StatusBarProgressiveBlurBand("))
        assertTrue("barsHideFraction must use official GlassMotion.navShowHide()", shellKt.contains("GlassMotion.navShowHide()"))

        val blurKt = File(appRoot(), "src/main/kotlin/com/mibo/app/ui/Blur.kt").readText()
        assertTrue("Blur.kt must define StatusBarProgressiveBlurBand", blurKt.contains("fun StatusBarProgressiveBlurBand("))
        assertTrue("listScrollAlpha must use official GlassTopAppBarDefaults.RampDistance", blurKt.contains("GlassTopAppBarDefaults.RampDistance"))

        val statusCardKt = File(appRoot(), "src/main/kotlin/com/mibo/app/ui/components/StatusCard.kt").readText()
        assertTrue("StatusCard must allow own-post delete while locked", statusCardKt.contains("onDelete = if (canDelete)"))
        assertTrue("StatusCard must allow own-post visibility change while locked", statusCardKt.contains("onModifyVisible = handleModifyVisible"))

        val notifKt = File(appRoot(), "src/main/kotlin/com/mibo/app/screen/NotificationsScreen.kt").readText()
        assertTrue("NotificationsScreen must gate reply action with PeacePolicy.isWritable()", notifKt.contains("PeacePolicy.isWritable()"))

        val toolBtnKt = File(appRoot(), "src/main/kotlin/com/mibo/app/ui/components/ComposerToolButton.kt").readText()
        assertFalse("ComposerToolButton must not use 0.35f jelly spring", toolBtnKt.contains("dampingRatio = 0.35f"))
        val composerKt = File(appRoot(), "src/main/kotlin/com/mibo/app/ui/components/ComposerBottomSheet.kt").readText()
        assertFalse("ComposerBottomSheet must not use 0.35f jelly spring", composerKt.contains("dampingRatio = 0.35f"))
    }

    @Test
    fun unifiedPredictiveBackAndDefenseInDepthMediaUploadGuards() {
        val shellKt = File(appRoot(), "src/main/kotlin/com/mibo/app/ui/Shell.kt").readText()
        assertTrue("HomeSearchOverlay must support PredictiveBackHandler", shellKt.contains("PredictiveBackHandler(enabled = searchBackEnabled)"))
        assertFalse("Shell must not register duplicate MiboPredictiveBackHandler", shellKt.contains("MiboPredictiveBackHandler(nav)"))

        val commentOverlayKt = File(appRoot(), "src/main/kotlin/com/mibo/app/screen/CommentDetailOverlay.kt").readText()
        assertTrue("CommentDetailOverlay must support PredictiveBackHandler", commentOverlayKt.contains("PredictiveBackHandler(enabled = root != null)"))

        val webScreensKt = File(appRoot(), "src/main/kotlin/com/mibo/app/screen/WebScreens.kt").readText()
        assertFalse("WebScreens must not unconditionally intercept back when !canGoBack", webScreensKt.contains("BackHandler {"))
        assertFalse("LoginWebScreen must not intercept nav.stack.size > 1 over predictive back", webScreensKt.contains("BackHandler(enabled = canGoBack || nav.stack.size > 1)"))

        PeacePolicy.resetForTest()
        assertTrue(PeaceNetworkInterceptor.matchBlocked("POST", "https://upload.api.weibo.com/2/mss/media_upload.json") != null)
        assertTrue(PeaceNetworkInterceptor.matchBlocked("POST", "https://api.weibo.com/webim/2/direct_messages/upload_pic.json") != null)
        assertTrue(PeaceNetworkInterceptor.matchBlocked("POST", "https://m.weibo.cn/api/chat/upload") != null)
    }

    @Test
    fun darkModeContrastMotionStopLossAndUpstreamSyncInvariants() {
        val followBadge = File(repoRoot, "frontend/app/src/main/kotlin/com/mibo/app/ui/components/FollowBadge.kt").readText()
        assertTrue("FollowBadge must adapt to dark theme", followBadge.contains("isDarkTheme()"))

        val detail = File(repoRoot, "frontend/app/src/main/kotlin/com/mibo/app/screen/DetailScreen.kt").readText()
        assertTrue("DetailScreen fanTier badge must adapt to dark theme", detail.contains("com.mibo.app.ui.isDarkTheme()"))

        val messages = File(repoRoot, "frontend/app/src/main/kotlin/com/mibo/app/screen/MessagesScreen.kt").readText()
        assertFalse("MessagesScreen must use MiuixTheme.colorScheme.error instead of hardcoded iOS red", messages.contains("Color(0xFFFF3B30)"))

        val notifications = File(repoRoot, "frontend/app/src/main/kotlin/com/mibo/app/screen/NotificationsScreen.kt").readText()
        assertFalse("NotificationsScreen tab indicator must not use LinearEasing", notifications.contains("tween(200, easing = LinearEasing)"))
        assertTrue("NotificationsScreen tab indicator must use GlassMotion.default()", notifications.contains("GlassMotion.default()"))

        val library = File(repoRoot, "frontend/app/src/main/kotlin/com/mibo/app/screen/LibraryScreens.kt").readText()
        assertTrue("HistoryScreen must handle Back when filterOpen", library.contains("BackHandler(enabled = filterOpen)"))

        val repo = File(repoRoot, "frontend/app/src/main/kotlin/com/mibo/app/data/Repo.kt").readText()
        assertTrue("Repo.modifyVisible must block expanding visibility to Public when locked", repo.contains("if (visibility == WeiboVisibility.Public)"))

        val upstreamSync = File(repoRoot, ".upstream-sync")
        assertTrue(".upstream-sync baseline must exist", upstreamSync.exists() && upstreamSync.readText().trim().isNotEmpty())
    }
}
