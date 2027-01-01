package com.cloud123.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.AddFolder
import top.yukonga.miuix.kmp.icon.symbol.Ai
import top.yukonga.miuix.kmp.icon.symbol.Album1
import top.yukonga.miuix.kmp.icon.symbol.AppData
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.icon.symbol.BackupData
import top.yukonga.miuix.kmp.icon.symbol.Bookmark
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.CinematicEffect
import top.yukonga.miuix.kmp.icon.symbol.Clear
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.CloudFill
import top.yukonga.miuix.kmp.icon.symbol.Compress
import top.yukonga.miuix.kmp.icon.symbol.Computer
import top.yukonga.miuix.kmp.icon.symbol.Community
import top.yukonga.miuix.kmp.icon.symbol.Contacts
import top.yukonga.miuix.kmp.icon.symbol.Copy
import top.yukonga.miuix.kmp.icon.symbol.Cycle
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.DisplayBrightness
import top.yukonga.miuix.kmp.icon.symbol.Document
import top.yukonga.miuix.kmp.icon.symbol.DoodlePen
import top.yukonga.miuix.kmp.icon.symbol.Download
import top.yukonga.miuix.kmp.icon.symbol.Earphones
import top.yukonga.miuix.kmp.icon.symbol.Edit
import top.yukonga.miuix.kmp.icon.symbol.EditSubtitle
import top.yukonga.miuix.kmp.icon.symbol.Error1
import top.yukonga.miuix.kmp.icon.symbol.ExpandLess
import top.yukonga.miuix.kmp.icon.symbol.ExpandMore1
import top.yukonga.miuix.kmp.icon.symbol.Favorites
import top.yukonga.miuix.kmp.icon.symbol.FavoritesFill
import top.yukonga.miuix.kmp.icon.symbol.File
import top.yukonga.miuix.kmp.icon.symbol.Filter
import top.yukonga.miuix.kmp.icon.symbol.FitToScreen
import top.yukonga.miuix.kmp.icon.symbol.Folder
import top.yukonga.miuix.kmp.icon.symbol.FolderFill
import top.yukonga.miuix.kmp.icon.symbol.Forward
import top.yukonga.miuix.kmp.icon.symbol.FullScreen
import top.yukonga.miuix.kmp.icon.symbol.GameConsole
import top.yukonga.miuix.kmp.icon.symbol.GridView
import top.yukonga.miuix.kmp.icon.symbol.Hide
import top.yukonga.miuix.kmp.icon.symbol.HtmlViewer
import top.yukonga.miuix.kmp.icon.symbol.Image
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.JumpNext
import top.yukonga.miuix.kmp.icon.symbol.JumpPrevious
import top.yukonga.miuix.kmp.icon.symbol.Link
import top.yukonga.miuix.kmp.icon.symbol.ListView
import top.yukonga.miuix.kmp.icon.symbol.Lock
import top.yukonga.miuix.kmp.icon.symbol.Menu
import top.yukonga.miuix.kmp.icon.symbol.More
import top.yukonga.miuix.kmp.icon.symbol.MoreConnections
import top.yukonga.miuix.kmp.icon.symbol.MoveFile
import top.yukonga.miuix.kmp.icon.symbol.Movie
import top.yukonga.miuix.kmp.icon.symbol.Music1
import top.yukonga.miuix.kmp.icon.symbol.Music2
import top.yukonga.miuix.kmp.icon.symbol.Notes
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.icon.symbol.Paste
import top.yukonga.miuix.kmp.icon.symbol.Pause
import top.yukonga.miuix.kmp.icon.symbol.Phone
import top.yukonga.miuix.kmp.icon.symbol.Photos
import top.yukonga.miuix.kmp.icon.symbol.Play
import top.yukonga.miuix.kmp.icon.symbol.PlaybackSpeed
import top.yukonga.miuix.kmp.icon.symbol.Playlist
import top.yukonga.miuix.kmp.icon.symbol.Power
import top.yukonga.miuix.kmp.icon.symbol.Profile
import top.yukonga.miuix.kmp.icon.symbol.PrivacySecurity
import top.yukonga.miuix.kmp.icon.symbol.Processor
import top.yukonga.miuix.kmp.icon.symbol.Prohibit
import top.yukonga.miuix.kmp.icon.symbol.QuotationMarks
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Remove1
import top.yukonga.miuix.kmp.icon.symbol.Replace
import top.yukonga.miuix.kmp.icon.symbol.Rocket
import top.yukonga.miuix.kmp.icon.symbol.ScreenSize
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.icon.symbol.Security1
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.icon.symbol.Share
import top.yukonga.miuix.kmp.icon.symbol.Show
import top.yukonga.miuix.kmp.icon.symbol.Sleep
import top.yukonga.miuix.kmp.icon.symbol.Sort1
import top.yukonga.miuix.kmp.icon.symbol.Sort2
import top.yukonga.miuix.kmp.icon.symbol.SubtractSetCircleBottom
import top.yukonga.miuix.kmp.icon.symbol.Tags
import top.yukonga.miuix.kmp.icon.symbol.Tasks
import top.yukonga.miuix.kmp.icon.symbol.Timer
import top.yukonga.miuix.kmp.icon.symbol.Tune
import top.yukonga.miuix.kmp.icon.symbol.Tv
import top.yukonga.miuix.kmp.icon.symbol.Undo
import top.yukonga.miuix.kmp.icon.symbol.Unlock
import top.yukonga.miuix.kmp.icon.symbol.UploadCloud
import top.yukonga.miuix.kmp.icon.symbol.VolumeUp
import top.yukonga.miuix.kmp.symbol.toImageVector

/** Sharing the vector avoids decoding the same symbol for each file row or recomposition. */
internal object MiuixSymbols {
    val pin by lazy {
        ImageVector.Builder("Pin", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.95f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(7f, 3f)
                lineTo(17f, 3f)
                moveTo(8f, 3f)
                lineTo(8f, 10f)
                lineTo(5f, 13f)
                lineTo(5f, 15f)
                lineTo(19f, 15f)
                lineTo(19f, 13f)
                lineTo(16f, 10f)
                lineTo(16f, 3f)
                moveTo(12f, 15f)
                lineTo(12f, 21f)
            }
        }.build()
    }

    val transfer by lazy {
        ImageVector.Builder("Transfer", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(3f, 8f); lineTo(7f, 4f); lineTo(11f, 8f)
                moveTo(7f, 4f); verticalLineTo(19f)
                moveTo(13f, 16f); lineTo(17f, 20f); lineTo(21f, 16f)
                moveTo(17f, 20f); verticalLineTo(5f)
            }
        }.build()
    }
    val previousEpisode by lazy {
        ImageVector.Builder("PreviousEpisode", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) {
                moveTo(6f, 6f)
                verticalLineTo(18f)
            }
            path(fill = SolidColor(Color.Black)) {
                moveTo(18f, 6f)
                lineTo(9.5f, 12f)
                lineTo(18f, 18f)
                close()
            }
        }.build()
    }
    val nextEpisode by lazy {
        ImageVector.Builder("NextEpisode", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(6f, 6f)
                lineTo(14.5f, 12f)
                lineTo(6f, 18f)
                close()
            }
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) {
                moveTo(18f, 6f)
                verticalLineTo(18f)
            }
        }.build()
    }
    val rotateScreen by lazy {
        ImageVector.Builder("RotateScreen", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(7.5f, 9f)
                horizontalLineTo(16.5f)
                verticalLineTo(15f)
                horizontalLineTo(7.5f)
                close()
            }
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(6.5f, 6f)
                quadTo(12f, 2.5f, 17.5f, 6f)
                moveTo(15f, 6.3f)
                lineTo(17.8f, 6.2f)
                lineTo(17.2f, 3.5f)
            }
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(17.5f, 18f)
                quadTo(12f, 21.5f, 6.5f, 18f)
                moveTo(9f, 17.7f)
                lineTo(6.2f, 17.8f)
                lineTo(6.8f, 20.5f)
            }
        }.build()
    }
    val skipBoltCircle by lazy {
        ImageVector.Builder("SkipBoltCircle", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(12f, 3f)
                arcTo(9f, 9f, 0f, isMoreThanHalf = false, isPositiveArc = true, 12f, 21f)
                arcTo(9f, 9f, 0f, isMoreThanHalf = false, isPositiveArc = true, 12f, 3f)
                close()
            }
            path(fill = SolidColor(Color.Black)) {
                moveTo(13.1f, 6.7f)
                lineTo(8.5f, 12.9f)
                horizontalLineTo(11.9f)
                lineTo(10.9f, 17.3f)
                lineTo(15.5f, 11.1f)
                horizontalLineTo(12.1f)
                close()
            }
        }.build()
    }
    val speedGauge by lazy {
        ImageVector.Builder("SpeedGauge", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(12f, 3.5f)
                arcTo(8.5f, 8.5f, 0f, isMoreThanHalf = false, isPositiveArc = true, 12f, 20.5f)
                arcTo(8.5f, 8.5f, 0f, isMoreThanHalf = false, isPositiveArc = true, 12f, 3.5f)
                close()
                moveTo(12f, 3.5f)
                verticalLineTo(5.8f)
                moveTo(8.6f, 8.6f)
                lineTo(12f, 12.2f)
                lineTo(15f, 10.6f)
            }
        }.build()
    }
    val audioWaveCircle by lazy {
        ImageVector.Builder("AudioWaveCircle", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(12f, 3f)
                arcTo(9f, 9f, 0f, isMoreThanHalf = false, isPositiveArc = true, 12f, 21f)
                arcTo(9f, 9f, 0f, isMoreThanHalf = false, isPositiveArc = true, 12f, 3f)
                close()
                moveTo(7.5f, 10.5f); verticalLineTo(13.5f)
                moveTo(9.75f, 8.5f); verticalLineTo(15.5f)
                moveTo(12f, 7f); verticalLineTo(17f)
                moveTo(14.25f, 9f); verticalLineTo(15f)
                moveTo(16.5f, 10.8f); verticalLineTo(13.2f)
            }
        }.build()
    }
    val subtitleCard by lazy {
        ImageVector.Builder("SubtitleCard", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(5f, 5.5f)
                horizontalLineTo(19f)
                arcTo(2f, 2f, 0f, isMoreThanHalf = false, isPositiveArc = true, 21f, 7.5f)
                verticalLineTo(16.5f)
                arcTo(2f, 2f, 0f, isMoreThanHalf = false, isPositiveArc = true, 19f, 18.5f)
                horizontalLineTo(5f)
                arcTo(2f, 2f, 0f, isMoreThanHalf = false, isPositiveArc = true, 3f, 16.5f)
                verticalLineTo(7.5f)
                arcTo(2f, 2f, 0f, isMoreThanHalf = false, isPositiveArc = true, 5f, 5.5f)
                close()
                moveTo(7f, 11.5f); horizontalLineTo(17f)
                moveTo(7f, 14.5f); horizontalLineTo(13.5f)
            }
        }.build()
    }
    val expandDiagonal by lazy {
        ImageVector.Builder("ExpandDiagonal", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(14.5f, 4.5f); horizontalLineTo(19.5f); verticalLineTo(9.5f)
                moveTo(19.5f, 4.5f); lineTo(13.5f, 10.5f)
                moveTo(9.5f, 19.5f); horizontalLineTo(4.5f); verticalLineTo(14.5f)
                moveTo(4.5f, 19.5f); lineTo(10.5f, 13.5f)
            }
        }.build()
    }
    val castScreen by lazy {
        ImageVector.Builder("CastScreen", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(3f, 8.5f)
                verticalLineTo(6.5f)
                arcTo(2f, 2f, 0f, isMoreThanHalf = false, isPositiveArc = true, 5f, 4.5f)
                horizontalLineTo(19f)
                arcTo(2f, 2f, 0f, isMoreThanHalf = false, isPositiveArc = true, 21f, 6.5f)
                verticalLineTo(16.5f)
                arcTo(2f, 2f, 0f, isMoreThanHalf = false, isPositiveArc = true, 19f, 18.5f)
                horizontalLineTo(14f)
                // Cast triangle / stand waves at bottom-left
                moveTo(3f, 12.5f)
                arcTo(6f, 6f, 0f, isMoreThanHalf = false, isPositiveArc = true, 9f, 18.5f)
                moveTo(3f, 15.5f)
                arcTo(3f, 3f, 0f, isMoreThanHalf = false, isPositiveArc = true, 6f, 18.5f)
            }
            path(fill = SolidColor(Color.Black)) {
                moveTo(3f, 18.5f)
                moveToRelative(-1.1f, 0f)
                arcTo(1.1f, 1.1f, 0f, isMoreThanHalf = true, isPositiveArc = false, 4.1f, 18.5f)
                arcTo(1.1f, 1.1f, 0f, isMoreThanHalf = true, isPositiveArc = false, 1.9f, 18.5f)
                close()
            }
        }.build()
    }
    val aspectRatioCircle by lazy {
        ImageVector.Builder("AspectRatioCircle", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(12f, 3f)
                arcTo(9f, 9f, 0f, isMoreThanHalf = true, isPositiveArc = true, 11.99f, 3f)
                close()
                moveTo(8.5f, 8.5f); lineTo(15.5f, 15.5f)
                moveTo(8.5f, 12f); verticalLineTo(8.5f); horizontalLineTo(12f)
                moveTo(15.5f, 12f); verticalLineTo(15.5f); horizontalLineTo(12f)
            }
        }.build()
    }
    val collapseDiagonal by lazy {
        ImageVector.Builder("CollapseDiagonal", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(19.5f, 4.5f); lineTo(14f, 10f)
                moveTo(14f, 5.5f); verticalLineTo(10f); horizontalLineTo(18.5f)
                moveTo(4.5f, 19.5f); lineTo(10f, 14f)
                moveTo(10f, 18.5f); verticalLineTo(14f); horizontalLineTo(5.5f)
            }
        }.build()
    }
    val chevronDown by lazy {
        ImageVector.Builder("ChevronDown", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(6.5f, 9.5f)
                lineTo(12f, 15f)
                lineTo(17.5f, 9.5f)
            }
        }.build()
    }
    val pictureInPicture by lazy {
        ImageVector.Builder("PictureInPicture", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(19f, 5f)
                horizontalLineTo(5f)
                arcTo(2f, 2f, 0f, isMoreThanHalf = false, isPositiveArc = false, 3f, 7f)
                verticalLineTo(17f)
                arcTo(2f, 2f, 0f, isMoreThanHalf = false, isPositiveArc = false, 5f, 19f)
                horizontalLineTo(11.5f)
                moveTo(19f, 5f)
                arcTo(2f, 2f, 0f, isMoreThanHalf = false, isPositiveArc = true, 21f, 7f)
                verticalLineTo(11.5f)
            }
            path(fill = SolidColor(Color.Black)) {
                moveTo(13.5f, 13f)
                horizontalLineTo(20.5f)
                arcTo(1.2f, 1.2f, 0f, isMoreThanHalf = false, isPositiveArc = true, 21.7f, 14.2f)
                verticalLineTo(18.3f)
                arcTo(1.2f, 1.2f, 0f, isMoreThanHalf = false, isPositiveArc = true, 20.5f, 19.5f)
                horizontalLineTo(13.5f)
                arcTo(1.2f, 1.2f, 0f, isMoreThanHalf = false, isPositiveArc = true, 12.3f, 18.3f)
                verticalLineTo(14.2f)
                arcTo(1.2f, 1.2f, 0f, isMoreThanHalf = false, isPositiveArc = true, 13.5f, 13f)
                close()
            }
        }.build()
    }
    val seekBackCircle by lazy {
        ImageVector.Builder("SeekBackCircle", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(9.2f, 4.6f)
                lineTo(12.0f, 2.2f)
                moveTo(9.2f, 4.6f)
                lineTo(12.0f, 7.0f)
            }
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(9.8f, 4.6f)
                arcTo(8.5f, 8.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, 3.6f, 13.0f)
            }
        }.build()
    }
    val seekForwardCircle by lazy {
        ImageVector.Builder("SeekForwardCircle", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(14.8f, 4.6f)
                lineTo(12.0f, 2.2f)
                moveTo(14.8f, 4.6f)
                lineTo(12.0f, 7.0f)
            }
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(14.2f, 4.6f)
                arcTo(8.5f, 8.5f, 0f, isMoreThanHalf = true, isPositiveArc = false, 20.4f, 13.0f)
            }
        }.build()
    }
    val add by lazy { MiuixIcons.Symbol.Add.toImageVector() }
    val addFolder by lazy { MiuixIcons.Symbol.AddFolder.toImageVector() }
    val ai by lazy { MiuixIcons.Symbol.Ai.toImageVector() }
    val album1 by lazy { MiuixIcons.Symbol.Album1.toImageVector() }
    val appData by lazy { MiuixIcons.Symbol.AppData.toImageVector() }
    val back by lazy { MiuixIcons.Symbol.Back.toImageVector() }
    val backupData by lazy { MiuixIcons.Symbol.BackupData.toImageVector() }
    val bookmark by lazy { MiuixIcons.Symbol.Bookmark.toImageVector() }
    val chevronBackward by lazy { MiuixIcons.Symbol.ChevronBackward.toImageVector() }
    val chevronForward by lazy { MiuixIcons.Symbol.ChevronForward.toImageVector() }
    val cinematicEffect by lazy { MiuixIcons.Symbol.CinematicEffect.toImageVector() }
    val clear by lazy { MiuixIcons.Symbol.Clear.toImageVector() }
    val close1 by lazy { MiuixIcons.Symbol.Close1.toImageVector() }
    val cloudFill by lazy { MiuixIcons.Symbol.CloudFill.toImageVector() }
    val compress by lazy { MiuixIcons.Symbol.Compress.toImageVector() }
    val computer by lazy { MiuixIcons.Symbol.Computer.toImageVector() }
    val copy by lazy { MiuixIcons.Symbol.Copy.toImageVector() }
    val cycle by lazy { MiuixIcons.Symbol.Cycle.toImageVector() }
    val delete by lazy { MiuixIcons.Symbol.Delete.toImageVector() }
    val displayBrightness by lazy { MiuixIcons.Symbol.DisplayBrightness.toImageVector() }
    val document by lazy { MiuixIcons.Symbol.Document.toImageVector() }
    val doodlePen by lazy { MiuixIcons.Symbol.DoodlePen.toImageVector() }
    val download by lazy { MiuixIcons.Symbol.Download.toImageVector() }
    val earphones by lazy { MiuixIcons.Symbol.Earphones.toImageVector() }
    val edit by lazy { MiuixIcons.Symbol.Edit.toImageVector() }
    val editSubtitle by lazy { MiuixIcons.Symbol.EditSubtitle.toImageVector() }
    val error1 by lazy { MiuixIcons.Symbol.Error1.toImageVector() }
    val expandLess by lazy { MiuixIcons.Symbol.ExpandLess.toImageVector() }
    val expandMore1 by lazy { MiuixIcons.Symbol.ExpandMore1.toImageVector() }
    val favorites by lazy { MiuixIcons.Symbol.Favorites.toImageVector() }
    val favoritesFill by lazy { MiuixIcons.Symbol.FavoritesFill.toImageVector() }
    val file by lazy { MiuixIcons.Symbol.File.toImageVector() }
    val filter by lazy { MiuixIcons.Symbol.Filter.toImageVector() }
    val fitToScreen by lazy { MiuixIcons.Symbol.FitToScreen.toImageVector() }
    val folder by lazy { MiuixIcons.Symbol.Folder.toImageVector() }
    val folderFill by lazy { MiuixIcons.Symbol.FolderFill.toImageVector() }
    val forward by lazy { MiuixIcons.Symbol.Forward.toImageVector() }
    val fullScreen by lazy { MiuixIcons.Symbol.FullScreen.toImageVector() }
    val gameConsole by lazy { MiuixIcons.Symbol.GameConsole.toImageVector() }
    val gridView by lazy { MiuixIcons.Symbol.GridView.toImageVector() }
    val hide by lazy { MiuixIcons.Symbol.Hide.toImageVector() }
    val htmlViewer by lazy { MiuixIcons.Symbol.HtmlViewer.toImageVector() }
    val image by lazy { MiuixIcons.Symbol.Image.toImageVector() }
    val info by lazy { MiuixIcons.Symbol.Info.toImageVector() }
    // In rc06 these symbols point left and right in the opposite order to their names.
    val jumpNext by lazy { MiuixIcons.Symbol.JumpPrevious.toImageVector() }
    val jumpPrevious by lazy { MiuixIcons.Symbol.JumpNext.toImageVector() }
    val link by lazy { MiuixIcons.Symbol.Link.toImageVector() }
    val listView by lazy { MiuixIcons.Symbol.ListView.toImageVector() }
    val lock by lazy { MiuixIcons.Symbol.Lock.toImageVector() }
    val menu by lazy { MiuixIcons.Symbol.Menu.toImageVector() }
    val more by lazy { MiuixIcons.Symbol.More.toImageVector() }
    val moreConnections by lazy { MiuixIcons.Symbol.MoreConnections.toImageVector() }
    val moveFile by lazy { MiuixIcons.Symbol.MoveFile.toImageVector() }
    val movie by lazy { MiuixIcons.Symbol.Movie.toImageVector() }
    val music1 by lazy { MiuixIcons.Symbol.Music1.toImageVector() }
    val music2 by lazy { MiuixIcons.Symbol.Music2.toImageVector() }
    val notes by lazy { MiuixIcons.Symbol.Notes.toImageVector() }
    val ok by lazy { MiuixIcons.Symbol.Ok.toImageVector() }
    val starFill by lazy {
        ImageVector.Builder("StarFill", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(12f, 2.5f)
                lineTo(14.95f, 8.48f)
                lineTo(21.55f, 9.44f)
                lineTo(16.78f, 14.09f)
                lineTo(17.90f, 20.66f)
                lineTo(12f, 17.56f)
                lineTo(6.10f, 20.66f)
                lineTo(7.22f, 14.09f)
                lineTo(2.45f, 9.44f)
                lineTo(9.05f, 8.48f)
                close()
            }
        }.build()
    }
    val visionSpark by lazy {
        ImageVector.Builder("VisionSpark", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(12f, 2.5f)
                lineTo(14.4f, 9.6f)
                lineTo(21.5f, 12f)
                lineTo(14.4f, 14.4f)
                lineTo(12f, 21.5f)
                lineTo(9.6f, 14.4f)
                lineTo(2.5f, 12f)
                lineTo(9.6f, 9.6f)
                close()
            }
        }.build()
    }
    val openExternal by lazy {
        ImageVector.Builder("OpenExternal", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(11f, 5f)
                horizontalLineTo(6.5f)
                arcToRelative(2.5f, 2.5f, 0f, false, false, -2.5f, 2.5f)
                verticalLineTo(17.5f)
                arcToRelative(2.5f, 2.5f, 0f, false, false, 2.5f, 2.5f)
                horizontalLineTo(16.5f)
                arcToRelative(2.5f, 2.5f, 0f, false, false, 2.5f, -2.5f)
                verticalLineTo(13f)
            }
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(14.5f, 4f)
                horizontalLineTo(20f)
                verticalLineTo(9.5f)
                moveTo(19.5f, 4.5f)
                lineTo(11f, 13f)
            }
        }.build()
    }
    val paste by lazy { MiuixIcons.Symbol.Paste.toImageVector() }
    // Miuix 的 SubtractSetCircleBottom 图形实际是居中的横线减号（真正的缩小/分隔线符号）。
    val minus by lazy { MiuixIcons.Symbol.SubtractSetCircleBottom.toImageVector() }
    val pause by lazy { MiuixIcons.Symbol.Pause.toImageVector() }
    // Miuix 原生 Phone 是电话听筒，设备与「跟随系统」需要手机轮廓；按 2f 线宽自绘线框手机。
    val phone by lazy {
        ImageVector.Builder("PhoneMobile", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(8.2f, 2.5f); lineTo(15.8f, 2.5f)
                arcToRelative(2.8f, 2.8f, 0f, false, true, 2.8f, 2.8f)
                lineTo(18.6f, 18.7f)
                arcToRelative(2.8f, 2.8f, 0f, false, true, -2.8f, 2.8f)
                lineTo(8.2f, 21.5f)
                arcToRelative(2.8f, 2.8f, 0f, false, true, -2.8f, -2.8f)
                lineTo(5.4f, 5.3f)
                arcToRelative(2.8f, 2.8f, 0f, false, true, 2.8f, -2.8f)
                close()
                moveTo(10f, 18.2f); lineTo(14f, 18.2f)
            }
        }.build()
    }
    // Miuix 原生 Profile 是卡通吉祥物头（带尖耳），Contacts 才是线框人形轮廓。
    val profileOutline by lazy { MiuixIcons.Symbol.Contacts.toImageVector() }
    val community by lazy { MiuixIcons.Symbol.Community.toImageVector() }
    val autoAppearance by lazy {
        ImageVector.Builder("AutoAppearance", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f) {
                moveTo(12f, 2.5f)
                arcToRelative(9.5f, 9.5f, 0f, true, true, 0f, 19f)
                arcToRelative(9.5f, 9.5f, 0f, true, true, 0f, -19f)
                close()
            }
            path(fill = SolidColor(Color.Black)) {
                moveTo(12f, 2.5f)
                arcToRelative(9.5f, 9.5f, 0f, false, true, 0f, 19f)
                close()
            }
        }.build()
    }
    // 线框弯月（深色模式）：与浅色太阳 displayBrightness 配对。
    val moon by lazy {
        ImageVector.Builder("Moon", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(21f, 12.79f)
                arcToRelative(9f, 9f, 0f, true, true, -9.79f, -9.79f)
                arcToRelative(7f, 7f, 0f, false, false, 9.79f, 9.79f)
                close()
            }
        }.build()
    }
    val photos by lazy { MiuixIcons.Symbol.Photos.toImageVector() }
    val play by lazy { MiuixIcons.Symbol.Play.toImageVector() }
    val playbackSpeed by lazy { MiuixIcons.Symbol.PlaybackSpeed.toImageVector() }
    val playlist by lazy { MiuixIcons.Symbol.Playlist.toImageVector() }
    val power by lazy { MiuixIcons.Symbol.Power.toImageVector() }
    val privacySecurity by lazy { MiuixIcons.Symbol.PrivacySecurity.toImageVector() }
    val processor by lazy { MiuixIcons.Symbol.Processor.toImageVector() }
    val profile by lazy { MiuixIcons.Symbol.Profile.toImageVector() }
    val prohibit by lazy { MiuixIcons.Symbol.Prohibit.toImageVector() }
    val quotationMarks by lazy { MiuixIcons.Symbol.QuotationMarks.toImageVector() }
    val refresh by lazy { MiuixIcons.Symbol.Refresh.toImageVector() }
    val remove1 by lazy { MiuixIcons.Symbol.Remove1.toImageVector() }
    val replace by lazy { MiuixIcons.Symbol.Replace.toImageVector() }
    val rocket by lazy { MiuixIcons.Symbol.Rocket.toImageVector() }
    val screenSize by lazy { MiuixIcons.Symbol.ScreenSize.toImageVector() }
    val search by lazy { MiuixIcons.Symbol.Search.toImageVector() }
    val security1 by lazy { MiuixIcons.Symbol.Security1.toImageVector() }
    val settings by lazy { MiuixIcons.Symbol.Settings.toImageVector() }
    val share by lazy { MiuixIcons.Symbol.Share.toImageVector() }
    val show by lazy { MiuixIcons.Symbol.Show.toImageVector() }
    val sleep by lazy { MiuixIcons.Symbol.Sleep.toImageVector() }
    val sort1 by lazy { MiuixIcons.Symbol.Sort1.toImageVector() }
    val sort2 by lazy { MiuixIcons.Symbol.Sort2.toImageVector() }
    val tags by lazy { MiuixIcons.Symbol.Tags.toImageVector() }
    val tasks by lazy { MiuixIcons.Symbol.Tasks.toImageVector() }
    // 存储、我的和设置共用调色盘，当前明暗模式由菜单的图标和选中项表示。
    val themePalette by lazy {
        ImageVector.Builder("ThemePalette", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.85f, strokeLineJoin = StrokeJoin.Round) {
                moveTo(12f, 2f)
                curveTo(6.45f, 2f, 2f, 6.47f, 2f, 12f)
                curveTo(2f, 17.55f, 6.48f, 22f, 12f, 22f)
                curveTo(13.62f, 22f, 14.54f, 20.42f, 13.63f, 19f)
                curveTo(12.37f, 17.05f, 13.56f, 15.05f, 15.75f, 15.05f)
                lineTo(17.27f, 15.05f)
                curveTo(20.25f, 15.05f, 22f, 13.06f, 22f, 10.55f)
                curveTo(22f, 5.64f, 17.45f, 2f, 12f, 2f)
                close()
            }
            path(fill = SolidColor(Color.Black)) {
                for ((x, y) in listOf(6.5f to 12.5f, 8.55f to 7.93f, 13.22f to 6.36f, 17.48f to 9.12f)) {
                    moveTo(x, y - 1.42f)
                    arcToRelative(1.42f, 1.42f, 0f, true, true, 0f, 2.84f)
                    arcToRelative(1.42f, 1.42f, 0f, true, true, 0f, -2.84f)
                    close()
                }
            }
        }.build()
    }
    val timer by lazy { MiuixIcons.Symbol.Timer.toImageVector() }
    val tune by lazy { MiuixIcons.Symbol.Tune.toImageVector() }
    val tv by lazy { MiuixIcons.Symbol.Tv.toImageVector() }
    val undo by lazy { MiuixIcons.Symbol.Undo.toImageVector() }
    val unlock by lazy { MiuixIcons.Symbol.Unlock.toImageVector() }
    val uploadCloud by lazy { MiuixIcons.Symbol.UploadCloud.toImageVector() }
    val volumeUp by lazy { MiuixIcons.Symbol.VolumeUp.toImageVector() }
}
