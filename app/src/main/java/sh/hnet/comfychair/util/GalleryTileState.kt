package sh.hnet.comfychair.util

/**
 * Whether a grid tile shows the "nowhere to be found" placeholder: a record the server no longer lists
 * (local-only), or one rebuilt from a cache file name whose server subfolder is only a guess, whose
 * picture is neither loaded nor on its way, is not a file the app wrote itself, and was actually looked
 * for while connected. Offline the tile keeps its usual "not cached" face.
 */
fun showsMissingPlaceholder(
    localOnly: Boolean,
    hasBitmap: Boolean,
    isLoading: Boolean,
    hasLocalPath: Boolean,
    connected: Boolean,
    offlineMode: Boolean,
    subfolderUnknown: Boolean = false
): Boolean = (localOnly || subfolderUnknown) && !hasBitmap && !isLoading && !hasLocalPath && connected && !offlineMode
