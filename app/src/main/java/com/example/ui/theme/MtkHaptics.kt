package com.example.ui.theme

import android.view.HapticFeedbackConstants
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalView

/** Compose's TextHandleMove tick is silent on many phones, so use constants that vibrate reliably. */
@Composable
fun rememberMtkHaptics(enabled: Boolean): HapticFeedback {
    val view = LocalView.current
    return remember(view, enabled) {
        object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                view.performHapticFeedback(
                    if (hapticFeedbackType == HapticFeedbackType.LongPress) HapticFeedbackConstants.LONG_PRESS
                    else HapticFeedbackConstants.KEYBOARD_TAP
                )
            }
        }
    }
}
