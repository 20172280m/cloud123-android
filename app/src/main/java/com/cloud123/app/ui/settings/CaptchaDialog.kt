package com.cloud123.app.ui.settings

import androidx.compose.runtime.Composable
import com.cloud123.app.ui.components.CaptchaContent
import com.cloud123.app.ui.components.CaptchaProvider
import com.cloud123.app.ui.components.FullScreenLayer

@Composable
fun CaptchaDialog(
    onValidate: (String) -> Unit,
    onError: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    FullScreenLayer(onClose = onDismiss) {
        CaptchaContent(provider = CaptchaProvider.NETEASE, onError = onError) { validate, _ ->
            onValidate(validate)
        }
    }
}
