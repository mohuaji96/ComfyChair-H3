package sh.hnet.comfychair.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Test
import sh.hnet.comfychair.navigation.MainRoute

/**
 * 返回该怎么走：图库先退多选再退文件夹；剧情页回词库；底栏重选在剧情页上先回词库；
 * 导入页下载中先取消下载；查看器关闭动画期间返回被吃掉。
 */
class BackStepsTest {

    @Test
    fun `gallery back leaves selection first even inside a folder`() {
        assertEquals(GalleryBackStep.CLEAR_SELECTION, galleryBackStep(inSelection = true, inFolder = true))
        assertEquals(GalleryBackStep.CLEAR_SELECTION, galleryBackStep(inSelection = true, inFolder = false))
    }

    @Test
    fun `gallery back leaves the folder once nothing is selected`() {
        assertEquals(GalleryBackStep.LEAVE_FOLDER, galleryBackStep(inSelection = false, inFolder = true))
    }

    @Test
    fun `gallery back hands over to the host at the top`() {
        assertEquals(GalleryBackStep.PASS_TO_HOST, galleryBackStep(inSelection = false, inFolder = false))
    }

    @Test
    fun `story back pops to the prompt composer underneath it`() {
        assertEquals(StoryBackStep.POP_BACK, storyBackStep(MainRoute.TagComposer.route))
    }

    @Test
    fun `story back puts the prompt composer in its place when nothing is underneath`() {
        assertEquals(StoryBackStep.SHOW_TAG_COMPOSER, storyBackStep(null))
        assertEquals(StoryBackStep.SHOW_TAG_COMPOSER, storyBackStep(MainRoute.TextToImage.route))
        assertEquals(StoryBackStep.SHOW_TAG_COMPOSER, storyBackStep(MainRoute.Gallery.route))
    }

    @Test
    fun `prompt tab tapped again on the story composer goes back to the composer`() {
        assertEquals(ReselectStep.STORY_BACK, reselectStep(MainRoute.StoryComposer, MainRoute.TagComposer))
    }

    @Test
    fun `tab tapped again on itself scrolls to top and elsewhere reopens`() {
        assertEquals(ReselectStep.SCROLL_TO_TOP, reselectStep(MainRoute.Gallery, MainRoute.Gallery))
        assertEquals(ReselectStep.SCROLL_TO_TOP, reselectStep(MainRoute.TagComposer, MainRoute.TagComposer))
        assertEquals(ReselectStep.REOPEN, reselectStep(null, MainRoute.TagComposer))
        assertEquals(ReselectStep.REOPEN, reselectStep(MainRoute.TextToImage, MainRoute.Gallery))
    }

    @Test
    fun `import page cancels a download before leaving`() {
        assertEquals(ImportBackStep.CANCEL_DOWNLOAD, importBackStep(downloading = true))
        assertEquals(ImportBackStep.LEAVE, importBackStep(downloading = false))
    }

    @Test
    fun `viewer swallows back while it is closing`() {
        assertEquals(ViewerBackStep.SWALLOW, viewerBackStep(closing = true))
        assertEquals(ViewerBackStep.PREDICTIVE_CLOSE, viewerBackStep(closing = false))
    }
}
