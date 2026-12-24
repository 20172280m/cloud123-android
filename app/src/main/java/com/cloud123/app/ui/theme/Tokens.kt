package com.cloud123.app.ui.theme

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 间距与圆角，逐项对应鸿蒙端 common/DesignTokens.ets。 */
object Space {
    val xxxs = 2.dp
    val xxs = 4.dp
    val xs = 8.dp
    val sm = 12.dp
    val md = 16.dp
    val lg = 18.dp
    val xl = 24.dp
    val xxl = 32.dp
    val xxxl = 40.dp
}

object Radius {
    val xs = 8.dp
    val sm = 12.dp
    val md = 16.dp
    val lg = 24.dp
    /** 22vp：按钮统一胶囊圆角（与鸿蒙 Radius.button 一致）。 */
    val button = 22.dp
    val pill = 999.dp
}

object Control {
    val navBarHeight = 56.dp
    val searchHeight = 36.dp
    val topControlSize = 42.dp
    val inputHeight = 48.dp
    val loginControlHeight = 56.dp
    val touch = 44.dp
    val iconMd = 20.dp
    val iconLg = 24.dp
    val iconSm = 16.dp
    val listFileIcon = 44.dp
    val floatingButtonSize = 36.dp

    /** 44vp：文件页新建「+」悬浮圆钮直径。 */
    val createButtonSize = 44.dp

    /** 20vp：浅色玻璃圆钮图标。 */
    val dockNavHeight = 56.dp
    val dockTabIcon = 24.dp
    val avatarSize = 72.dp
    val tabPillWidth = 300.dp
    val buttonHeight = 44.dp
    val hairline = 0.5.dp
    val breadcrumbHeight = 32.dp
    val listRowHeight = 70.dp
    /** 56vp：设置/新建选项卡片最小高度。 */
    val settingRowHeight = 56.dp
    val tileCoverRadius = 12.dp
    val chipHeight = 32.dp
}

object FontSize {
    val display = 26.sp
    /** 22sp：弹层/详情页大标题。 */
    val displaySmall = 22.sp
    /** 24sp：个人页已用空间等大数字。 */
    val metric = 24.sp
    /** 23sp：播放器歌曲标题。 */
    val trackTitle = 23.sp
    val title = 20.sp
    val titleCompact = 17.sp
    val headline = 16.sp
    val body = 16.sp
    val callout = 15.sp
    val sub = 14.sp
    val footnote = 13.sp
    /** 12.5sp：等宽阅读正文。 */
    val code = 12.5.sp
    val caption = 12.sp
    /** 18sp：幻灯片标题、加减号等强调符号。 */
    val heading = 18.sp
    val micro = 11.sp
    val dockLabel = 10.sp
}

object Durations {
    const val ENTER = 420
}
