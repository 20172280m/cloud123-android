package com.cloud123.app.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import top.yukonga.miuix.kmp.basic.Surface
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.InputField
import top.yukonga.miuix.kmp.basic.SearchBar
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.basic.TextButton

@Composable
internal fun CloudSearch(
    query: String,
    onQueryChange: (String) -> Unit,
    label: String,
    onSearch: (String) -> Unit = {},
    onOpen: (() -> Unit)? = null,
    onCancel: (() -> Unit)? = null,
    onSearchAction: (() -> Unit)? = null,
    horizontalInset: Dp = 16.dp,
) {
    // 结果和返回操作属于页面。保持 SearchBar 的结果层关闭，InputField 独立处理焦点。
    var editing by remember { mutableStateOf(onCancel != null) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SearchBar(
            modifier = Modifier.weight(1f),
            insideMargin = DpSize(if (onOpen == null) horizontalInset else 0.dp, 8.dp),
            expanded = false,
            onExpandedChange = {},
            inputField = {
                if (onOpen != null) {
                    Surface(onClick = onOpen, color = Color.Transparent) {
                        InputField(
                            query = query,
                            onQueryChange = onQueryChange,
                            label = label,
                            onSearch = onSearch,
                            expanded = false,
                            onExpandedChange = {},
                            enabled = false,
                        )
                    }
                } else {
                    InputField(
                        query = query,
                        onQueryChange = onQueryChange,
                        label = label,
                        onSearch = onSearch,
                        expanded = editing,
                        onExpandedChange = { editing = it },
                    )
                }
            },
        ) {}
        if (onSearchAction != null) {
            IconButton(onClick = onSearchAction) {
                Icon(MiuixSymbols.search, "搜索", tint = MiuixTheme.colorScheme.primary)
            }
        }
        if (onCancel != null) {
            TextButton(text = "取消", onClick = onCancel, modifier = Modifier.padding(end = 12.dp))
        }
    }
}
