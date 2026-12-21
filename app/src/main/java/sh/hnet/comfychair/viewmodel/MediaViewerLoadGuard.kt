package sh.hnet.comfychair.viewmodel

/**
 * Decides whether an asynchronous load may write back onto the viewer. A fast swipe starts the
 * next page's load while the previous one is still in flight; the older answer must be dropped
 * instead of overwriting the page the user is on now.
 */
object MediaViewerLoadGuard {

    fun keyOf(item: MediaViewerItem): String = "${item.promptId}_${item.filename}"

    fun keyAt(items: List<MediaViewerItem>, index: Int): String? =
        items.getOrNull(index)?.let { keyOf(it) }

    /** Same page (index and entry) as when [requestedIndex] was asked for. */
    fun isCurrent(
        requestedIndex: Int,
        requestedKey: String,
        currentIndex: Int,
        currentKey: String?
    ): Boolean = requestedIndex == currentIndex && requestedKey == currentKey
}
