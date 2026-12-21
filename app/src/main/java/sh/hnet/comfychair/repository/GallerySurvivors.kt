package sh.hnet.comfychair.repository

import sh.hnet.comfychair.viewmodel.GalleryItem

private val PROMPT_ID = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
private val VIDEO_EXTS = setOf("mp4", "webm", "mov", "m4v", "gif")

/**
 * Which records of the gallery's own list stay when the server no longer lists them: ComfyUI keeps its history in
 * memory, so a restart empties it while the files stay where they were. The rule is pure so it can be tested without
 * a device.
 */
object GallerySurvivors {

    /**
     * The cached records the server's history ([listed]) doesn't have, in their order, that the user hasn't deleted
     * ([deleted]) and that aren't [tombstoned], marked local-only.
     *
     * Whether the phone still holds a copy of the file does not decide this. The record is the only thing that says
     * the picture exists; a file the cache dropped or never fetched loads from the server again when the entry is
     * opened, and one the server lost as well shows as missing and can be deleted. Dropping the record instead loses
     * it for good as soon as the list is written back, which is what happened when a local copy was required.
     */
    fun keep(
        cached: List<GalleryItem>,
        listed: Set<String>,
        deleted: Set<String>,
        tombstoned: (String) -> Boolean
    ): List<GalleryItem> = cached
        .filter { it.promptId !in listed && it.promptId !in deleted }
        .filter { !tombstoned(it.toCacheKey().keyString) }
        .map { if (it.localOnly) it else it.copy(localOnly = true) }

    /**
     * Records for the files the cache still holds but the list no longer has a record of, as after the list was once
     * written without them. Cache files are named by prompt id and file name (`<promptId>_<filename>.<ext>`); the
     * prompt id is a UUID, so both parts come back from the name. Files that don't have that shape, whose record is
     * already there ([recorded]), that the user deleted ([deleted]) or that are [tombstoned] are left out.
     */
    fun rebuilt(
        cachedFiles: List<String>,
        recorded: Set<String>,
        deleted: Set<String>,
        tombstoned: (String) -> Boolean
    ): List<GalleryItem> = cachedFiles.mapNotNull { name ->
        val base = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.', "").lowercase()
        if (base.length < 38 || base[36] != '_') return@mapNotNull null
        val promptId = base.substring(0, 36)
        val filename = base.substring(37)
        if (!PROMPT_ID.matches(promptId) || filename.isEmpty()) return@mapNotNull null
        val key = "${promptId}_$filename"
        if (key in recorded || promptId in deleted || tombstoned(key)) return@mapNotNull null
        GalleryItem(
            promptId = promptId,
            filename = filename,
            subfolder = "",
            type = "output",
            isVideo = ext in VIDEO_EXTS,
            localOnly = true,
            cachedCopy = true,
            // The cache file name has no room for the server subfolder; record that "" is a guess.
            subfolderUnknown = true
        )
    }
}
