package sh.hnet.comfychair

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import sh.hnet.comfychair.ui.navigation.dropsSettingsOnTabSwitch

/** Leaving Settings by its bottom tabs must drop the Settings pages from the history first. */
class SettingsTabSwitchTest {

    @Test
    fun theSettingsListAndItsPagesCountAsSettings() {
        assertTrue(dropsSettingsOnTabSwitch("settings"))
        assertTrue(dropsSettingsOnTabSwitch("workflows_settings"))
        assertTrue(dropsSettingsOnTabSwitch("appearance_settings"))
        assertTrue(dropsSettingsOnTabSwitch("workflow_detail/{workflowId}"))
    }

    @Test
    fun tabsAndMissingRoutesDoNot() {
        assertFalse(dropsSettingsOnTabSwitch("gallery"))
        assertFalse(dropsSettingsOnTabSwitch("h3_workspace"))
        assertFalse(dropsSettingsOnTabSwitch("text_to_image"))
        assertFalse(dropsSettingsOnTabSwitch(null))
    }
}
