package sh.hnet.comfychair.ui.navigation

import sh.hnet.comfychair.navigation.MainRoute

/**
 * 返回键（或页面上自己的返回控件）该走哪一步。这些判断从界面里拆出来，单独成文件，
 * 不依赖界面也能核对顺序对不对。
 */

/** 图库的返回：先退出多选，再退出连拍文件夹，都没有才交给外层（回起始页签或退出）。 */
enum class GalleryBackStep { CLEAR_SELECTION, LEAVE_FOLDER, PASS_TO_HOST }

fun galleryBackStep(inSelection: Boolean, inFolder: Boolean): GalleryBackStep = when {
    inSelection -> GalleryBackStep.CLEAR_SELECTION
    inFolder -> GalleryBackStep.LEAVE_FOLDER
    else -> GalleryBackStep.PASS_TO_HOST
}

/** 剧情页的返回：下面压着词库就退一层，否则把当前位置换成词库。 */
enum class StoryBackStep { POP_BACK, SHOW_TAG_COMPOSER }

fun storyBackStep(previousRoute: String?): StoryBackStep =
    if (previousRoute == MainRoute.TagComposer.route) StoryBackStep.POP_BACK else StoryBackStep.SHOW_TAG_COMPOSER

/** 已在某个页签上又点了一次这个页签（或它的根页）。 */
enum class ReselectStep { SCROLL_TO_TOP, REOPEN, STORY_BACK }

fun reselectStep(current: MainRoute?, target: MainRoute): ReselectStep = when {
    // 剧情页上点「提示词」页签：和剧情页自己的返回一样，先回词库
    target == MainRoute.TagComposer && current == MainRoute.StoryComposer -> ReselectStep.STORY_BACK
    // 就在这一页上：回到顶部
    current == target -> ReselectStep.SCROLL_TO_TOP
    else -> ReselectStep.REOPEN
}

/** 从服务器导入工作流页：返回键和左上角箭头同一条路，下载中先取消下载并留在原地，否则离开。 */
enum class ImportBackStep { CANCEL_DOWNLOAD, LEAVE }

fun importBackStep(downloading: Boolean): ImportBackStep =
    if (downloading) ImportBackStep.CANCEL_DOWNLOAD else ImportBackStep.LEAVE

/** 查看器：正常按返回走下滑关闭的手势；关闭动画（飞回缩略图或淡出）期间返回要吃掉，不能落到下一层。 */
enum class ViewerBackStep { PREDICTIVE_CLOSE, SWALLOW }

fun viewerBackStep(closing: Boolean): ViewerBackStep =
    if (closing) ViewerBackStep.SWALLOW else ViewerBackStep.PREDICTIVE_CLOSE
