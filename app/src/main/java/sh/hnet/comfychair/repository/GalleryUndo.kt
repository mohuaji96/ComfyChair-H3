package sh.hnet.comfychair.repository

import sh.hnet.comfychair.viewmodel.GalleryItem

/**
 * Bookkeeping for an undoable gallery deletion: the entries leave the list now, come back at their
 * old places on Undo, and only reach the server when the Undo time is up.
 *
 * Only the list and the clock live here: no coroutines, no network.
 */
object GalleryUndo {
    /** How long the Undo bar stays up; the same as the viewer's short snackbar, which offers the same Undo. */
    const val WINDOW_MS = 4_000L

    /** The least time the gallery hands out: a bar that is up for a few dozen milliseconds can't be tapped. */
    const val MIN_CARRY_MS = 1_500L

    /** How much Undo time is left for the gallery after the viewer has shown its bar for [elapsedMs]. */
    fun carryOverMs(elapsedMs: Long): Long = (WINDOW_MS - elapsedMs).coerceIn(MIN_CARRY_MS, WINDOW_MS)

    /** The Undo on offer: [id] tells one offer from the next, [count] is how many entries left the list. */
    data class Offer(val id: Long, val count: Int)

    /**
     * Take every entry of [promptIds] out of [items]: the server deletes whole jobs, so a job leaves
     * with all of its outputs. Returns what stays and what left, each with its old place.
     */
    fun hide(
        items: List<GalleryItem>,
        promptIds: Set<String>
    ): Pair<List<GalleryItem>, List<IndexedValue<GalleryItem>>> {
        val removed = items.withIndex().filter { it.value.promptId in promptIds }
        if (removed.isEmpty()) return items to emptyList()
        return items.filter { it.promptId !in promptIds } to removed
    }

    /**
     * Split the entries a deletion took off the list into the phone's own entries and the job ids
     * that still have to be deleted on the server. A requested id with no entry on the list still
     * goes to the server, as it did before the list was shown.
     */
    fun planDeletion(
        removed: List<IndexedValue<GalleryItem>>,
        requested: Set<String>
    ): Pair<List<GalleryItem>, Set<String>> {
        val entries = removed.map { it.value }
        val local = entries.filter { it.localOnly }
        val onList = entries.map { it.promptId }.toSet()
        val remote = entries.filter { !it.localOnly }.map { it.promptId }.toSet() +
            (requested - onList)
        return local to remote
    }

    /**
     * Entries a deletion removed, the phone's own among them: a mixed delete that took its local
     * entries too must not read as "some items failed".
     */
    fun succeededCount(localSucceeded: Int, remoteSucceeded: Int): Int =
        localSucceeded.coerceAtLeast(0) + remoteSucceeded.coerceAtLeast(0)

    /** Put [removed] back where they were; entries that sat next to each other keep their order. */
    fun restore(items: List<GalleryItem>, removed: List<IndexedValue<GalleryItem>>): List<GalleryItem> {
        val out = items.toMutableList()
        removed.sortedBy { it.index }.forEach { entry ->
            out.add(entry.index.coerceIn(0, out.size), entry.value)
        }
        return out
    }
}
