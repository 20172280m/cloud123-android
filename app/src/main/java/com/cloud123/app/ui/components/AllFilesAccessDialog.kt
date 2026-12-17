package com.cloud123.app.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 跳系统「所有文件访问权限」授权页。 */
internal fun requestAllFilesAccess(context: Context) {
    val intent = Intent(
        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
        Uri.parse("package:" + context.packageName),
    )
    runCatching { context.startActivity(intent) }.onFailure {
        runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
    }
}

/**
 * 所有文件权限不强制：默认下载免授权；自选保存目录、上传整个文件夹时才弹。
 * 用户可去授权，也可不授权继续走系统目录选择。
 */
@Composable
internal fun AllFilesAccessDialog(
    reason: String,
    onDismiss: () -> Unit,
    onAuthorize: () -> Unit,
    onContinueWithout: () -> Unit,
) {
    val context = LocalContext.current
    OverlayDialog(
        show = true,
        title = "所有文件访问权限",
        onDismissRequest = onDismiss,
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = "$reason。授权后可直接读写本地目录，不用每次走目录授权；不授权也可以继续，用系统目录选择。",
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            TextButton(
                text = "去授权",
                onClick = { onAuthorize(); onDismiss(); requestAllFilesAccess(context) },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.textButtonColorsPrimary(),
                insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            )
            TextButton(
                text = "不授权，继续选择目录",
                onClick = { onDismiss(); onContinueWithout() },
                modifier = Modifier.fillMaxWidth(),
                insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            )
            TextButton(
                text = "取消",
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}
