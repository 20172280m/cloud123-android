package com.cloud123.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import top.yukonga.miuix.kmp.basic.Snackbar
import top.yukonga.miuix.kmp.basic.SnackbarData
import top.yukonga.miuix.kmp.basic.SnackbarDuration
import top.yukonga.miuix.kmp.basic.SnackbarVisuals

/** The screen owns the message lifetime. No second timer or queue is needed. */
@Composable
internal fun PageMessage(
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val currentAction = rememberUpdatedState(onAction)
    val data = remember(message, actionLabel) {
        object : SnackbarData {
            override val visuals = SnackbarVisuals(
                message = message,
                actionLabel = actionLabel,
                withDismissAction = false,
                duration = SnackbarDuration.Indefinite,
            )
            override suspend fun dismiss() = Unit
            override suspend fun performAction() { currentAction.value?.invoke() }
        }
    }
    Snackbar(data = data, modifier = modifier)
}
