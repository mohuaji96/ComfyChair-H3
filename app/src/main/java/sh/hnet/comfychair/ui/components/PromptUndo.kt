package sh.hnet.comfychair.ui.components

/**
 * 清空提示词后的那一次撤销：原文不跟着当前页面走。
 *
 * 提示条挂在当前页面上，切页签或按返回就断了，那一下「撤销」也就再也点不到。这里记一份清掉的原文，
 * 离开页面不要紧，回到那一格（还是空的）时把「已清空 · 撤销」再摆出来。
 * [tag] 给调用方留一个自己的记号（生图页用它记当时的预设，撤销回来时一并恢复）。
 */
class PromptClearUndoStore(private val windowMs: Long = WINDOW_MS) {

    /** 一次清空留下的记录：哪一格、原文、调用方的记号、什么时候清的。 */
    class Offer(val text: String, val tag: String?, val at: Long)

    private var key: String? = null
    private var offer: Offer? = null

    /** 记下 [key] 这一格刚被清掉的原文；空的不用记。 */
    fun record(key: String, text: String, now: Long, tag: String? = null) {
        if (text.isEmpty()) return
        this.key = key
        this.offer = Offer(text, tag, now)
    }

    /**
     * 回到 [key] 这一格时问一句：还有没有能撤销的原文。
     * 只有记的就是这一格、没过期、这一格现在还是空的才给；打了新字、换了格子都不给。
     */
    fun pending(key: String, currentText: String, now: Long): Offer? {
        val offer = offer ?: return null
        if (this.key != key) return null
        if (now - offer.at > windowMs) {
            clear()
            return null
        }
        if (currentText.isNotEmpty()) {
            clear()
            return null
        }
        return offer
    }

    /** 撤销过了，或者记录作废了。 */
    fun clear() {
        key = null
        offer = null
    }

    /** 用户在 [key] 这一格里打了新字：那次清空的记录就不必再留着了。 */
    fun onTyped(key: String, newText: String) {
        if (newText.isNotEmpty() && this.key == key) clear()
    }

    companion object {
        /** 两分钟：够从别处办点事再回来，又不至于很久以后还冒出一条「已清空」。 */
        const val WINDOW_MS = 2 * 60_000L
    }
}

/** 全进程一份：提示词框自己记，页面走了记录还在。 */
object PromptClearUndo {
    private val store = PromptClearUndoStore()

    fun record(key: String, text: String, now: Long = System.currentTimeMillis(), tag: String? = null) =
        store.record(key, text, now, tag)

    fun pending(key: String, currentText: String, now: Long = System.currentTimeMillis()): PromptClearUndoStore.Offer? =
        store.pending(key, currentText, now)

    fun clear() = store.clear()

    fun onTyped(key: String, newText: String) = store.onTyped(key, newText)
}
