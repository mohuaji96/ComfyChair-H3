package sh.hnet.comfychair

import org.junit.Assert.assertEquals
import org.junit.Test
import sh.hnet.comfychair.navigation.MainRoute
import sh.hnet.comfychair.ui.navigation.TabSwitchPlan
import sh.hnet.comfychair.ui.navigation.tabSwitchPlan

/** Tab taps after leaving Settings: the start page must be revealed, never reopened with state restore. */
class TabSwitchPlanTest {
    private val start = MainRoute.TextToImage.route

    @Test
    fun tappingThePageAlreadyOnTopDoesNothing() {
        assertEquals(
            TabSwitchPlan.NONE,
            tabSwitchPlan(MainRoute.H3Workspace.route, MainRoute.H3Workspace.route, start)
        )
        assertEquals(TabSwitchPlan.NONE, tabSwitchPlan(start, start, start))
    }

    @Test
    fun tappingTheStartTabRevealsItInsteadOfReopeningIt() {
        // 从 H3、视频、词库、图生图点「图像」：起始页就在栈底，只能收起上层页签露出它
        assertEquals(TabSwitchPlan.REVEAL_START, tabSwitchPlan(MainRoute.H3Workspace.route, start, start))
        assertEquals(TabSwitchPlan.REVEAL_START, tabSwitchPlan(MainRoute.TextToVideo.route, start, start))
        assertEquals(TabSwitchPlan.REVEAL_START, tabSwitchPlan(MainRoute.TagComposer.route, start, start))
        assertEquals(TabSwitchPlan.REVEAL_START, tabSwitchPlan(MainRoute.ImageToImage.route, start, start))
    }

    @Test
    fun otherTabsOpenNormally() {
        assertEquals(TabSwitchPlan.OPEN, tabSwitchPlan(start, MainRoute.H3Workspace.route, start))
        assertEquals(TabSwitchPlan.OPEN, tabSwitchPlan(start, MainRoute.TextToVideo.route, start))
        assertEquals(TabSwitchPlan.OPEN, tabSwitchPlan(MainRoute.Gallery.route, MainRoute.TagComposer.route, start))
        assertEquals(TabSwitchPlan.OPEN, tabSwitchPlan(null, MainRoute.Gallery.route, start))
    }
}
