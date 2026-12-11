package tech.shaffersoftworks.remotescreens.player.utils

import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider

/**
 * Lets the keyboard open in the dialog this is called from while the tablet is locked behind the player. Standby
 * locks the panel, and the player shows over the lock screen; on Android 8 the keyboard is hidden unless the window
 * it types into says it may show over the lock screen too, and a dialog's own window does not.
 */
@Composable
fun DialogOverLockScreen() {
    val view = LocalView.current

    DisposableEffect(view) {
        @Suppress("DEPRECATION")
        (view.parent as? DialogWindowProvider)?.window?.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)

        onDispose {}
    }
}
