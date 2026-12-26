package com.cloud123.app.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloud123.app.AppGraph
import com.cloud123.app.auth.AuthState
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 顶栏网盘切换胶囊，置于首页各主 Tab 顶部工具条，支持在「123云盘 / 光鸭云盘」之间一键切换。
 * 两套登录凭据独立保留，切换数据源时不会踢掉另一个网盘的账号。
 */
@Composable
internal fun TopBarProviderSwitcher(
    modifier: Modifier = Modifier,
    onBeforeSwitch: (CloudProvider) -> Unit = {},
) {
    val activeProvider by AppGraph.provider.state.collectAsStateWithLifecycle()
    val auth123 by AppGraph.cloud123Auth.state.collectAsStateWithLifecycle()
    val authGuangya by AppGraph.guangyaAuth.state.collectAsStateWithLifecycle()
    val authPan115 by AppGraph.pan115Auth.state.collectAsStateWithLifecycle()
    val authBaidu by AppGraph.baiduAuth.state.collectAsStateWithLifecycle()
    var expanded by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Box(modifier = modifier) {
        Card(
            colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.secondaryContainer),
            cornerRadius = 18.dp,
            showIndication = true,
            onClick = { expanded = true },
        ) {
            Row(
                modifier = Modifier
                    .height(34.dp)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = MiuixSymbols.cloudFill,
                    contentDescription = "切换网盘",
                    modifier = Modifier.size(15.dp),
                    tint = MiuixTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = activeProvider.shortLabel,
                    fontSize = FontSize.caption,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
                Spacer(Modifier.width(2.dp))
                Icon(
                    imageVector = MiuixSymbols.chevronForward,
                    contentDescription = null,
                    modifier = Modifier
                        .size(13.dp)
                        .rotate(if (expanded) -90f else 90f),
                    tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                )
            }
        }

        AnchoredActionMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            title = "切换网盘数据源",
            width = 240.dp,
        ) {
            CloudProvider.entries.forEach { target ->
                val signedIn = when (target) {
                    CloudProvider.CLOUD123 -> auth123 is AuthState.LoggedIn
                    CloudProvider.GUANGYA -> authGuangya is AuthState.LoggedIn
                    CloudProvider.PAN115 -> authPan115 is AuthState.LoggedIn
                    CloudProvider.BAIDU -> authBaidu is AuthState.LoggedIn
                }
                AnchoredActionMenuItem(
                    text = if (signedIn) target.displayName else "${target.displayName}（未登录）",
                    icon = MiuixSymbols.cloudFill,
                    selected = target == activeProvider,
                    onClick = {
                        expanded = false
                        if (target != activeProvider) {
                            onBeforeSwitch(target)
                            scope.launch { AppGraph.switchProvider(target) }
                        }
                    },
                )
            }
        }
    }
}
