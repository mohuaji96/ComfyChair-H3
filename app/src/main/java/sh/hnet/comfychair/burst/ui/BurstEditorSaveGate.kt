package sh.hnet.comfychair.burst.ui

/** What a Back press (or the arrow, or closing the window) means in the burst editor. */
enum class EditorExitDecision { IGNORE, LEAVE, SAVE_THEN_LEAVE }

/**
 * 连拍编辑器那一条退出路：每次改动编一个号，存盘成功确认它写下的那个号。
 * 还有没确认的改动就先存再走，没改动直接走；正在保存退出时再按一次不理（双击只退一层）；
 * 保存失败留在原地，下一次按返回或箭头会再试。
 */
class BurstEditorSaveGate {
    private var edits = 0
    private var confirmed = 0

    /** 一次「存好再走」或「直接走」已经开始了。 */
    var exiting: Boolean = false
        private set

    /** 还有改动没被存盘确认。 */
    val dirty: Boolean get() = edits > confirmed

    /** 最近一次改动的编号。 */
    val latestRevision: Int get() = edits

    /** 记一次改动，返回它的编号；存盘成功后用这个号来确认。 */
    fun onEdited(): Int {
        edits += 1
        return edits
    }

    /** 写下编号 [revision] 那次改动的存盘成功了；旧的确认不会把进度往回拨。 */
    fun onSaved(revision: Int) {
        if (revision > confirmed) confirmed = minOf(revision, edits)
    }

    fun onExitRequest(): EditorExitDecision = when {
        exiting -> EditorExitDecision.IGNORE
        dirty -> {
            exiting = true
            EditorExitDecision.SAVE_THEN_LEAVE
        }
        else -> {
            exiting = true
            EditorExitDecision.LEAVE
        }
    }

    /** 退出前那次保存失败了：留在原地，下一次按返回或箭头可以重试。 */
    fun onExitSaveFailed() {
        exiting = false
    }
}
