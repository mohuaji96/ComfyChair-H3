package sh.hnet.comfychair.ui.components.shared

import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp

/**
 * How many form pages are on screen, counted by [sh.hnet.comfychair.ui.components.dialogs.FormPage]: while any is, the
 * snackbar host of the activity that provides it stands [FORM_PAGE_SNACKBAR_LIFT] higher, above the page's button instead
 * of over it. A count rather than a flag: two pages are on screen together during a transition.
 */
val LocalFormPages = staticCompositionLocalOf<MutableIntState?> { null }

/** A form page's button: 16 dp under it, its 56 dp, and 16 dp more between it and a snackbar. */
val FORM_PAGE_SNACKBAR_LIFT = 88.dp

/** The height a showing snackbar takes at the bottom of the main screens; a page's floating button rises by it. */
val LocalSnackbarLift = compositionLocalOf { 0.dp }
