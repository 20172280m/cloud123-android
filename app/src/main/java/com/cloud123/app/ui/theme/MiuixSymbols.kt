package com.cloud123.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.AccountsSync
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
import top.yukonga.miuix.kmp.icon.symbol.Tags
import top.yukonga.miuix.kmp.icon.symbol.Tasks
import top.yukonga.miuix.kmp.icon.symbol.Theme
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
    val paste by lazy { MiuixIcons.Symbol.Paste.toImageVector() }
    val pause by lazy { MiuixIcons.Symbol.Pause.toImageVector() }
    val phone by lazy { MiuixIcons.Symbol.Phone.toImageVector() }
    val photos by lazy { MiuixIcons.Symbol.Photos.toImageVector() }
    val play by lazy { MiuixIcons.Symbol.Play.toImageVector() }
    val playbackSpeed by lazy { MiuixIcons.Symbol.PlaybackSpeed.toImageVector() }
    val playlist by lazy { MiuixIcons.Symbol.Playlist.toImageVector() }
    val power by lazy { MiuixIcons.Symbol.Power.toImageVector() }
    val privacySecurity by lazy { MiuixIcons.Symbol.PrivacySecurity.toImageVector() }
    val processor by lazy { MiuixIcons.Symbol.Processor.toImageVector() }
    val profile by lazy { MiuixIcons.Symbol.AccountsSync.toImageVector() }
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
    val theme by lazy { MiuixIcons.Symbol.Theme.toImageVector() }
    val timer by lazy { MiuixIcons.Symbol.Timer.toImageVector() }
    val tune by lazy { MiuixIcons.Symbol.Tune.toImageVector() }
    val tv by lazy { MiuixIcons.Symbol.Tv.toImageVector() }
    val undo by lazy { MiuixIcons.Symbol.Undo.toImageVector() }
    val unlock by lazy { MiuixIcons.Symbol.Unlock.toImageVector() }
    val uploadCloud by lazy { MiuixIcons.Symbol.UploadCloud.toImageVector() }
    val volumeUp by lazy { MiuixIcons.Symbol.VolumeUp.toImageVector() }
}
