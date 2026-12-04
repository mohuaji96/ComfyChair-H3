package sh.hnet.comfychair.ui.components

import android.view.View
import android.view.ViewParent
import android.view.Window
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat

/**
 * 全屏 Dialog 铺到状态栏底下时，状态栏图标得由它自己的窗口决定。
 *
 * 主屏那套外观设在 Activity 的窗口上（见 `ComfyChairTheme`），Dialog 是另一个窗口，管不到：
 * 浅色底上会留下白色图标，时间和电量看不见。这里按当前底色重新定一次，口径与主屏一致——
 * 浅底用深色图标，深色模式用白色图标。
 */
@Composable
fun DialogStatusBarIcons() {
    val view = LocalView.current
    if (view.isInEditMode) return
    val darkBackground = MaterialTheme.colorScheme.background.luminance() < 0.5f
    SideEffect {
        val window = view.dialogWindow() ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !darkBackground
            isAppearanceLightNavigationBars = !darkBackground
        }
    }
}

/** Dialog 的 DecorView 实现 [DialogWindowProvider]，它未必就是直接父级，所以往上找。 */
private fun View.dialogWindow(): Window? {
    var node: ViewParent? = parent
    while (node != null) {
        if (node is DialogWindowProvider) return node.window
        node = node.parent
    }
    return null
}
