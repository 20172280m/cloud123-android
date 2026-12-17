package com.cloud123.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal enum class PublicDisclosureDocument(val title: String, val assetName: String) {
    PRIVACY("隐私说明", "privacy_policy_zh.txt"),
    LICENSES("第三方许可", "third_party_notices_zh.txt"),
}

/** Keep legal and privacy information available without requiring network access. */
@Composable
internal fun PublicDisclosureDialog(
    document: PublicDisclosureDocument,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val body = remember(document) {
        runCatching {
            context.assets.open(document.assetName).bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrElse { "说明文件暂不可用。请查看 GitHub Release 附带的隐私及第三方许可说明。" }
    }
    OverlayDialog(
        show = true,
        title = document.title,
        onDismissRequest = onDismiss,
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 560.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SelectionContainer(modifier = Modifier.weight(1f, fill = false)) {
                Text(
                    text = body,
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            Spacer(Modifier.height(2.dp))
            TextButton(
                text = "知道了",
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.textButtonColorsPrimary(),
                insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}
