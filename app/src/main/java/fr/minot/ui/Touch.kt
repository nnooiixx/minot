package fr.minot.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalView

val Haptics = staticCompositionLocalOf { true }

/** Vibrations brèves. Les réglages tactiles d’Android restent prioritaires. */
class Touch(private val view: View, private val on: Boolean) {
    private fun play(kind: Int) { if (on) view.performHapticFeedback(kind) }
    fun tick() = play(HapticFeedbackConstants.CLOCK_TICK)
    fun confirm() = play(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY)
    fun reject() = play(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS)
}
@Composable
fun rememberTouch(): Touch {
    val view = LocalView.current
    val on = Haptics.current
    return remember(view, on) { Touch(view, on) }
}
