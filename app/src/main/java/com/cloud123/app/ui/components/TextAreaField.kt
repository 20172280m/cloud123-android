package com.cloud123.app.ui.components

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 占满剩余高度的多行文本域（识别词、备注）。
 * Miuix 的 TextField 把内容放在 CenterStart 容器里，被 weight(1f) 拉高后文字会悬浮在输入框中间；
 * 这里用 BasicTextField 顶对齐，外观沿用 Miuix TextField 的填充色、圆角与内边距。
 */
@Composable
internal fun TextAreaField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    focusRequester: FocusRequester? = null,
) {
    val textStyle = textAreaStyle()
    TextAreaFrame(modifier, placeholder, value.text.isEmpty()) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxSize()
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                .semantics { contentDescription = label },
            textStyle = textStyle,
            cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
        )
    }
}

@Composable
internal fun TextAreaField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String = "",
) {
    val textStyle = textAreaStyle()
    TextAreaFrame(modifier, placeholder, value.isEmpty()) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxSize().semantics { contentDescription = label },
            textStyle = textStyle,
            cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
        )
    }
}

@Composable
private fun textAreaStyle(): TextStyle = TextStyle(
    fontSize = FontSize.body,
    lineHeight = 26.sp,
    color = MiuixTheme.colorScheme.onSurface,
)

@Composable
private fun TextAreaFrame(
    modifier: Modifier,
    placeholder: String,
    empty: Boolean,
    field: @Composable () -> Unit,
) {
    Box(
        modifier
            .clip(RoundedCornerShape(Radius.xs))
            .background(MiuixTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 16.dp, vertical = 16.dp),
    ) {
        if (empty && placeholder.isNotEmpty()) {
            Text(
                text = placeholder,
                modifier = Modifier.clearAndSetSemantics { },
                fontSize = FontSize.body,
                lineHeight = 26.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        field()
    }
}
