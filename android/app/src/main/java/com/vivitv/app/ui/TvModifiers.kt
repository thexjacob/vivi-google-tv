package com.vivitv.app.ui

import android.view.KeyEvent
import androidx.compose.foundation.clickable
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.key.onPreviewKeyEvent

/**
 * Reliable 10-foot Android TV click + long-press handler for D-pad OK / Enter keys.
 * Standard Compose combinedClickable only handles touch long-presses reliably;
 * TV remotes send hardware KeyEvent repeats (repeatCount > 0) while OK is held.
 */
fun Modifier.tvClickable(
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
): Modifier = composed {
    var longPressTriggered by remember { mutableStateOf(false) }

    this
        .onPreviewKeyEvent { keyEvent ->
            val native = keyEvent.nativeKeyEvent
            val isOk = native.keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                native.keyCode == KeyEvent.KEYCODE_ENTER ||
                native.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER

            if (!isOk) return@onPreviewKeyEvent false

            when (native.action) {
                KeyEvent.ACTION_DOWN -> {
                    if (native.repeatCount == 0) {
                        longPressTriggered = false
                        true
                    } else if (native.repeatCount >= 1 && !longPressTriggered && onLongClick != null) {
                        longPressTriggered = true
                        onLongClick()
                        true
                    } else {
                        true
                    }
                }
                KeyEvent.ACTION_UP -> {
                    if (!longPressTriggered) {
                        onClick()
                    }
                    longPressTriggered = false
                    true
                }
                else -> false
            }
        }
        .clickable(onClick = onClick)
}
