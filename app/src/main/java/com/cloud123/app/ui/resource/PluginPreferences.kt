package com.cloud123.app.ui.resource

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.cloud123.app.core.ResourceSourcePrefs
import com.cloud123.app.ui.theme.MiuixSymbols as S
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

// Host-owned identity and actions. Signed modules supply only their own preferences.
internal class PluginControls(val info: ResourcePackage, val disable: () -> Unit, val more: () -> Unit)
internal val LocalPluginControls = staticCompositionLocalOf<PluginControls?> { null }
private val colors @Composable get() = MiuixTheme.colorScheme
private val ink @Composable get() = colors.onSurface
private val muted @Composable get() = colors.onSurfaceVariantSummary
private val cardShape = RoundedCornerShape(19.dp)

@Composable
internal fun PluginLogo(id: String, size: Int = 46) {
    val (icon, tint) = when (id) {
        "catalog" -> S.movie to Color(0xffe24778)
        "hgeme" -> S.tv to Color(0xff3978ee)
        "lumen" -> S.visionSpark to Color(0xff8b5fe6)
        "mikan" -> S.photos to Color(0xfff98f24)
        "magnet" -> S.search to Color(0xff00a786)
        else -> S.appData to colors.primary
    }
    val fill = Brush.linearGradient(listOf(lerp(tint, Color.White, .28f), tint))
    Box(Modifier.size(size.dp).background(fill, RoundedCornerShape(32)), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size((size * .55f).dp), tint = Color.White)
    }
}

@Composable
internal fun PluginAction(icon: ImageVector, label: String, enabled: Boolean = true, flip: Boolean = false, click: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = click),
        contentAlignment = Alignment.Center) {
        Icon(icon, label, Modifier.size(21.dp).graphicsLayer { rotationZ = if (flip) 180f else 0f },
            tint = if (enabled) ink else ink.copy(.28f))
    }
}

@Composable
internal fun PluginSurface(title: String, back: () -> Unit, bottom: Dp = 0.dp,
    action: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    PluginSurfaceContent(title, back, rememberScrollState(), bottom, action, content)
}

@Composable
private fun PluginSurfaceContent(title: String, back: () -> Unit, scroll: ScrollState, bottom: Dp,
    action: @Composable RowScope.() -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().background(colors.surface).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 61.dp).padding(start = 5.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            PluginAction(S.chevronBackward, "返回", click = back)
            Text(title, fontSize = 22.sp, color = ink, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            action()
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)
            .padding(horizontal = 17.dp).padding(bottom = bottom + 28.dp), content = content)
    }
}

@Composable
internal fun PluginGroup(title: String = "", action: String = "", onAction: () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    if (title.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(start = 11.dp, top = 8.dp, end = 5.dp).heightIn(min = 37.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = 13.sp, color = muted, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        if (action.isNotEmpty()) Text(action, fontSize = 14.sp, color = colors.primary,
            modifier = Modifier.clickable(onClick = onAction).padding(horizontal = 6.dp, vertical = 9.dp))
    }
    val background = if (colors.surface.luminance() < .45f) lerp(colors.surface, Color.White, .075f) else Color.White
    Column(Modifier.fillMaxWidth().clip(cardShape).background(background), content = content)
}

@Composable
internal fun PluginDivider(indent: Int = 51) {
    Box(Modifier.fillMaxWidth().padding(start = indent.dp, end = 16.dp).height(1.dp).background(ink.copy(.052f)))
}

@Composable
internal fun PluginNote(text: String, error: Boolean = false) {
    Text(text, color = if (error) colors.error else muted, fontSize = 12.sp, lineHeight = 19.sp,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp))
}

@Composable
internal fun PluginLine(icon: ImageVector?, name: String, value: String = "", hint: String = "",
    checked: Boolean? = null, selected: Boolean? = null, enabled: Boolean = true,
    onToggle: ((Boolean) -> Unit)? = null, hit: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = if (hint.isEmpty()) 56.dp else 71.dp)
        .clickable(enabled = enabled, onClick = hit).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(21.dp), tint = ink.copy(.70f))
            Spacer(Modifier.width(13.dp))
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = when {
                    !enabled -> muted
                    selected == true -> colors.primary
                    else -> ink
                }, modifier = Modifier.weight(1f, fill = false), maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (onToggle != null) Icon(S.chevronForward, null, Modifier.padding(start = 5.dp).size(12.dp), tint = muted)
            }
            if (hint.isNotEmpty()) Text(hint, modifier = Modifier.padding(top = 4.dp), fontSize = 12.sp,
                color = muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (value.isNotEmpty()) Text(value, modifier = Modifier.padding(horizontal = 6.dp).widthIn(max = 138.dp),
            maxLines = 1, overflow = TextOverflow.Ellipsis, color = muted, fontSize = 14.sp)
        when {
            checked != null -> Switch(checked = checked, onCheckedChange = onToggle ?: { hit() },
                modifier = Modifier.semantics { contentDescription = name })
            selected != null -> Box(Modifier.padding(start = 8.dp).size(21.dp).then(
                if (selected) Modifier.background(colors.primary, CircleShape) else Modifier.border(1.5.dp, ink.copy(.36f), CircleShape)),
                contentAlignment = Alignment.Center) {
                if (selected) Icon(S.ok, "已选", Modifier.size(15.dp), tint = colors.onPrimary)
            }
            enabled -> Icon(S.chevronForward, null, Modifier.size(15.dp), tint = ink.copy(.36f))
        }
    }
}

@Composable
internal fun PluginPreferences(close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val controls = LocalPluginControls.current
    // 磁力页临时替换设置内容，父页的滚动位置应保留到本次设置退出。
    val settingsScroll = rememberScrollState()
    var magnet by remember { mutableStateOf(false) }
    val context = LocalContext.current
    BackHandler { close() }
    if (magnet) {
        MagnetSettingsScreen(false, { magnet = false }) {
            magnet = false
            android.widget.Toast.makeText(context, "磁力设置已保存", android.widget.Toast.LENGTH_SHORT).show()
        }
        return
    }
    PluginSurfaceContent("插件设置", close, settingsScroll, 0.dp, action = {
        if (controls != null) PluginAction(S.more, "更多", click = controls.more)
    }) {
        if (controls != null) {
            val info = controls.info
            Row(Modifier.fillMaxWidth().heightIn(min = 86.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                PluginLogo(info.id, 56)
                Column(Modifier.weight(1f).padding(horizontal = 15.dp)) {
                    Text(info.displayName, color = ink, fontSize = 23.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("v" + info.version, color = muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                }
                Switch(checked = true, onCheckedChange = { if (!it) controls.disable() },
                    modifier = Modifier.semantics { contentDescription = "启用" + info.displayName })
            }
        }
        content()
        PluginGroup("通用设置") {
            PluginLine(S.link, "磁力播放与离线目录", ResourceSourcePrefs.loadMagnetPlan()?.mode?.label ?: "未设置") { magnet = true }
        }
    }
}
