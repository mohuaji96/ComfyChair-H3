package sh.hnet.comfychair.ui.navigation

import androidx.compose.animation.core.animate
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.ExperimentalMaterial3Api
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.Flow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.navigation.NavController
import sh.hnet.comfychair.R
import sh.hnet.comfychair.navigation.MainRoute
import sh.hnet.comfychair.navigation.SettingsRoute
import sh.hnet.comfychair.viewmodel.ImageToImageViewModel
import sh.hnet.comfychair.viewmodel.ImageToVideoViewModel
import sh.hnet.comfychair.viewmodel.TextToImageViewModel
import sh.hnet.comfychair.viewmodel.TextToVideoViewModel
import sh.hnet.comfychair.viewmodel.VideoToVideoViewModel

/**
 * Navigation by what is made: an Image tab and a Video tab, each holding the screens for its sources. The screens stay
 * separate routes with their own state; a tab only groups them, and the source switch picks one.
 */
enum class OutputTab { IMAGE, VIDEO }

/** One source of a tab: its label on the source switch and the screen it shows. */
class ScreenSource(val labelRes: Int, val route: MainRoute)

val OutputTab.sources: List<ScreenSource>
    get() = when (this) {
        OutputTab.IMAGE -> listOf(
            ScreenSource(R.string.label_source_text, MainRoute.TextToImage),
            ScreenSource(R.string.label_source_image, MainRoute.ImageToImage)
        )
        OutputTab.VIDEO -> listOf(
            ScreenSource(R.string.label_source_text, MainRoute.TextToVideo),
            ScreenSource(R.string.label_source_image, MainRoute.ImageToVideo),
            ScreenSource(R.string.label_source_video, MainRoute.VideoToVideo)
        )
    }

/** The tab a generation screen belongs to; null for other routes. */
val MainRoute.outputTab: OutputTab?
    get() = OutputTab.entries.firstOrNull { tab -> tab.sources.any { it.route == this } }

fun mainRouteOf(route: String?): MainRoute? = when (route) {
    MainRoute.TextToImage.route -> MainRoute.TextToImage
    MainRoute.ImageToImage.route -> MainRoute.ImageToImage
    MainRoute.TextToVideo.route -> MainRoute.TextToVideo
    MainRoute.ImageToVideo.route -> MainRoute.ImageToVideo
    MainRoute.VideoToVideo.route -> MainRoute.VideoToVideo
    MainRoute.H3Workspace.route -> MainRoute.H3Workspace
    MainRoute.TagComposer.route -> MainRoute.TagComposer
    MainRoute.StoryComposer.route -> MainRoute.StoryComposer
    MainRoute.Gallery.route -> MainRoute.Gallery
    MainRoute.Settings.route -> MainRoute.Settings
    else -> null
}

/** The screen that submitted a job (its owner id), e.g. to show its result. */
fun routeForOwner(ownerId: String?): MainRoute? = when (ownerId) {
    TextToImageViewModel.OWNER_ID -> MainRoute.TextToImage
    ImageToImageViewModel.OWNER_ID -> MainRoute.ImageToImage
    TextToVideoViewModel.OWNER_ID -> MainRoute.TextToVideo
    ImageToVideoViewModel.OWNER_ID -> MainRoute.ImageToVideo
    VideoToVideoViewModel.OWNER_ID -> MainRoute.VideoToVideo
    else -> null
}

/** The Settings tab: its list and the pages opened from it. */
fun isSettingsRoute(route: String?): Boolean =
    route == MainRoute.Settings.route || SettingsRoute.all.any { it.route == route }

/**
 * Whether back at [route] is the last one there is: the screen the main screen was opened at ([startRoute]), with
 * nothing on top of it. That back sends the whole app to the background instead of closing it.
 */
fun isLastBack(route: String?, startRoute: String): Boolean = route != null && route == startRoute

/**
 * 切到某个页签的页面：点底栏换页签、页内换来源、结果提示条的「查看」、用作素材，都走这里。
 *
 * 这类切换不算历史的一步。栈底永远是打开主界面时停的那一页（[startRoute]），当前页签的页面压在它上面；
 * 所以任何页签的根页按返回，都回起始页签；起始页签的根页再按返回，就离开主界面（回到桌面，不经过登录页）。
 * 被换下的页面连同它的状态（滚动位置、图库分类、打开的文件夹）一起记着，切回来时原样放回。
 *
 * 设置列表和它的子页压在页签上面，却不属于任何页签的历史：换页签前先退掉它们，而且不留存档——
 * 留了的话设置页会被记在页签下面，从新页签按返回先退回设置（来回复弹），切回这个页签时还会被一起放回来。
 */
fun NavController.switchToScreen(route: MainRoute, startRoute: String) {
    if (dropsSettingsOnTabSwitch(currentDestination?.route)) {
        popBackStack(MainRoute.Settings.route, inclusive = true, saveState = false)
        // Whatever was stored for the tab before this fix may hold a Settings page too; drop it once.
        clearBackStack(route.route)
    }
    when (tabSwitchPlan(currentDestination?.route, route.route, startRoute)) {
        TabSwitchPlan.NONE -> return
        TabSwitchPlan.REVEAL_START -> {
            // 起始页一直压在栈底：把上面的页签收起（连同状态一起记着）就露出它了。不能走下面的 navigate：
            // 带着 restoreState 打开起始页时，刚弹出的页签会被记在起始页名下并当成它的历史再恢复出来，
            // 于是点「图像」反而回到刚离开的那个页签（例如 H3），再也回不到起始页。
            if (popBackStack(startRoute, inclusive = false, saveState = true)) return
            navigate(route.route) {
                popUpTo(startRoute) { inclusive = true }
                launchSingleTop = true
            }
            return
        }
        TabSwitchPlan.OPEN -> Unit
    }
    navigate(route.route) {
        popUpTo(startRoute) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/** 退出设置后，点一下底栏需要做的事（见 [switchToScreen]）。 */
enum class TabSwitchPlan {
    /** 点的正是压在最上面的那一页：不动，连页面都不重新加载。 */
    NONE,
    /** 点的是打开主界面时停的那一页（起始页）：它就在栈底，收起上面的页签露出来即可。 */
    REVEAL_START,
    /** 别的页签：打开它，有上次留下的状态就放回。 */
    OPEN
}

/**
 * 底栏换页签的计划。起始页不能再「打开」一次：带恢复状态去打开它会被刚弹出的页签顶替，
 * 从其他页签进过设置后尤其会串回原页签。
 */
fun tabSwitchPlan(currentRoute: String?, targetRoute: String, startRoute: String): TabSwitchPlan = when {
    currentRoute == targetRoute -> TabSwitchPlan.NONE
    targetRoute == startRoute -> TabSwitchPlan.REVEAL_START
    else -> TabSwitchPlan.OPEN
}

/** 换页签时当前是否站在设置页（列表或它的任一子页）上，需要先把设置退出历史且不留存档。 */
fun dropsSettingsOnTabSwitch(route: String?): Boolean = isSettingsRoute(route)

/** 打开设置列表：压在当前的页签上面，返回回到原来那一页。 */
fun NavController.openSettings() {
    navigate(MainRoute.Settings.route) { launchSingleTop = true }
}

/**
 * 剧情页的返回（左上角箭头、系统返回、底栏重选都走它）：上一页是词库就退一层；
 * 不是（比如切页签直接切过来的）就把剧情页换成词库。词库之前若留着状态，一并放回。
 */
fun NavController.backFromStory() {
    when (storyBackStep(previousBackStackEntry?.destination?.route)) {
        StoryBackStep.POP_BACK -> popBackStack()
        StoryBackStep.SHOW_TAG_COMPOSER -> navigate(MainRoute.TagComposer.route) {
            popUpTo(MainRoute.StoryComposer.route) { inclusive = true }
            launchSingleTop = true
            restoreState = true
        }
    }
}

/**
 * Show [route] as when it was first opened, as tapping its selected tab does: it leaves the history with the pages
 * opened from it (the Settings pages) and comes back fresh, at its top.
 */
fun NavController.reopenScreen(route: MainRoute) {
    // Settings' pages leave first: they may lie on another screen without the list under them (What's new opened
    // from the update notice)
    while (route == MainRoute.Settings && currentDestination?.route.let { isSettingsRoute(it) && it != MainRoute.Settings.route }) {
        if (!popBackStack()) break
    }
    navigate(route.route) {
        popUpTo(route.route) { inclusive = true }
        launchSingleTop = true
    }
}

/**
 * Tabs tapped again while their own screen (not one of its pages) is shown: the screen scrolls back to its top, with
 * its top app bar expanded, as when first opened. Provided by the main navigation host.
 */
val LocalTabReselects = staticCompositionLocalOf<Flow<MainRoute>> { emptyFlow() }

/** A collapsing top app bar opened out again, as a page shows it at its top (a scroll by code doesn't reach it). */
@OptIn(ExperimentalMaterial3Api::class)
suspend fun TopAppBarScrollBehavior.expandAnimated() {
    animate(state.heightOffset, 0f) { value, _ -> state.heightOffset = value }
    state.contentOffset = 0f
}

/** Shows another generation screen; provided by the main navigation host for the source switch. */
val LocalScreenNavigator = staticCompositionLocalOf<(MainRoute) -> Unit> { {} }
