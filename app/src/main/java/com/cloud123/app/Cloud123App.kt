package com.cloud123.app

import android.app.Application
import android.content.Context
import kotlinx.coroutines.sync.withLock
import com.cloud123.app.auth.AuthRepository
import com.cloud123.app.core.AppConfig
import com.cloud123.app.core.Http
import com.cloud123.app.core.SessionStore
import com.cloud123.app.data.ArchiveApi
import com.cloud123.app.data.DeviceApi
import com.cloud123.app.data.MountApi
import com.cloud123.app.data.PlaybackStore
import com.cloud123.app.data.DownloadRepository
import com.cloud123.app.data.FileApi
import com.cloud123.app.data.FastlinkRepository
import com.cloud123.app.data.FastlinkImporter
import com.cloud123.app.data.UploadApi
import com.cloud123.app.data.ShareApi
import com.cloud123.app.data.SharedLinkApi
import com.cloud123.app.data.UploadRepository
import com.cloud123.app.data.UserApi
import com.cloud123.app.data.VerifyApi
import com.cloud123.app.data.remote.OpenApiClient

/** 只有用户明确退出已确认的账号时，才允许丢弃该账号的断点。 */
internal fun transferOwnerToClear(namespace: String, discardCurrentTransfers: Boolean): String? =
    namespace.takeIf { discardCurrentTransfers && it.isNotBlank() && it != "guest" }

/** 轻量服务定位器：V1 不引入 DI 框架，依赖方向仍是 UI → Repository → API → Core。 */
object AppGraph {
    lateinit var appContext: Context
        private set

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    /** 本地清理和服务端退出分开报告；不因远端离线而保留本机登录。 */
    private val cleanupLock = kotlinx.coroutines.sync.Mutex()
    internal suspend fun clearSessionWork(discardCurrentTransfers: Boolean): List<String> = cleanupLock.withLock {
        val errors = mutableListOf<String>()
        suspend fun attempt(label: String, action: suspend () -> Unit) {
            try { action() }
            catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (error: Exception) { errors += "$label：${error.message}" }
        }
        com.cloud123.app.ui.safebox.SafeBoxSession.reset()
        attempt("音乐播放") { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate) { com.cloud123.app.data.music.MusicDeck.close() } }
        // 自动失效只停止已创建的工作，不打开/清空其他账号的队列。主动退出也只清理已核验的当前账号。
        val current = transferOwnerToClear(com.cloud123.app.core.AccountStorage.namespace, discardCurrentTransfers)
        if (current != null) {
            attempt("上传队列初始化") { uploads }
            attempt("下载队列初始化") { downloads }
        }
        val uploadSnapshot = synchronized(uploadStores) { uploadStores.toMap() }
        val downloadSnapshot = synchronized(downloadStores) { downloadStores.toMap() }
        val scanSnapshot = synchronized(libraryScans) { libraryScans.values.toList() }
        uploadSnapshot.forEach { (owner, repository) -> attempt("上传会话") {
            if (owner == current) repository.resetSession() else repository.pauseForSessionEnd()
        } }
        downloadSnapshot.forEach { (owner, repository) -> attempt("下载任务") {
            if (owner == current) repository.resetSession() else repository.pauseForSessionEnd()
        } }
        attempt("离线批处理") { offlineBatch.resetSession() }
        scanSnapshot.forEach { controller -> attempt("媒体扫描") { controller.stopAndJoin() } }
        // 播放历史已按UID隔离，退出只停止任务，不清掉用户历史；旧播放器回调绑定原分区。
        attempt("会话缓存") {
            fastlink.clearSession()
            com.cloud123.app.data.AudioTagRepository.clearSession()
            com.cloud123.app.data.MediaMetaRepository.clearSession()
            com.cloud123.app.data.InstallerIconRepository.clearSession()
        }
        attempt("账号本地数据") {
            com.cloud123.app.core.AccountStorage.resetToGuest()
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.cloud123.app.data.LocalLibraryStore.init(appContext)
            }
        }
        errors
    }

    suspend fun logout(accountVerified: Boolean = true): List<String> = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
        val errors = mutableListOf<String>()
        try {
            errors += clearSessionWork(discardCurrentTransfers = accountVerified)
            try { users.logout() }
            catch (_: com.cloud123.app.core.AuthExpiredException) { }
            catch (error: Exception) { errors += "服务端退出：${error.message}" }
        } finally { auth.logout() }
        errors
    }

    val sessionStore: SessionStore by lazy { SessionStore(appContext) }
    val auth: AuthRepository by lazy { AuthRepository(sessionStore) }
    val api: OpenApiClient by lazy { OpenApiClient(auth) }

    /** 网页口径备份客户端：默认不启用（AppConfig.USE_WEB_API_BACKUP=false 时不会被实例化使用）。 */
    val webApi: OpenApiClient by lazy {
        OpenApiClient(
            auth = auth,
            apiBase = "https://yun.123pan.com/b/api",
            apiPath = "/b/api",
            platform = "web",
            signVersion = "3",
            origin = "https://yun.123pan.com",
            referer = "https://yun.123pan.com/",
        )
    }

    /** 网页 detail profile 备份：v2/download_info 等详情接口走 api.123278.com/b/api。 */
    val webDetail: OpenApiClient by lazy {
        OpenApiClient(
            auth = auth,
            apiBase = "https://api.123278.com/b/api",
            apiPath = "/b/api",
            platform = "web",
            signVersion = "3",
            origin = "https://www.123pan.com",
            referer = "https://www.123pan.com/",
        )
    }
    val files: FileApi by lazy { FileApi(api) }
    val fastlink: FastlinkRepository by lazy { FastlinkRepository(files, UploadApi(api)) }
    val fastlinkImporter: FastlinkImporter by lazy { FastlinkImporter(files, UploadApi(api)) }
    val users: UserApi by lazy { UserApi(api) }
    private val downloadStores = mutableMapOf<String, DownloadRepository>()
    val downloads: DownloadRepository get() = synchronized(downloadStores) { downloadStores.getOrPut(com.cloud123.app.core.AccountStorage.namespace) { DownloadRepository(appContext) } }
    val shares: ShareApi by lazy { ShareApi(api) }
    val sharedLinks: SharedLinkApi by lazy { SharedLinkApi(api) }
    val tmdb: com.cloud123.app.data.TmdbApi by lazy { com.cloud123.app.data.TmdbApi() }
    val strategySources: com.cloud123.app.data.remote.StrategySourceApi by lazy {
        com.cloud123.app.data.remote.StrategySourceApi()
    }
    val introOutro: com.cloud123.app.data.IntroOutroApi by lazy { com.cloud123.app.data.IntroOutroApi() }
    val safeBox: com.cloud123.app.data.SafeBoxApi by lazy { com.cloud123.app.data.SafeBoxApi(api) }
    val archives: ArchiveApi by lazy { ArchiveApi(if (AppConfig.USE_WEB_API_BACKUP) webApi else api) }
    val devices: DeviceApi by lazy { DeviceApi(api) }
    val verify: VerifyApi by lazy { VerifyApi(api) }
    val mounts: MountApi by lazy { MountApi(if (AppConfig.USE_WEB_API_BACKUP) webApi else api) }
    private val uploadStores = mutableMapOf<String, UploadRepository>()
    val uploads: UploadRepository get() = synchronized(uploadStores) { uploadStores.getOrPut(com.cloud123.app.core.AccountStorage.namespace) { UploadRepository(appContext) } }
    val offline: com.cloud123.app.data.OfflineApi by lazy { com.cloud123.app.data.OfflineApi(api, if (AppConfig.USE_WEB_API_BACKUP) webApi else api) }
    val offlineBatch: com.cloud123.app.data.OfflineBatchRunner by lazy { com.cloud123.app.data.OfflineBatchRunner(offline) }
    private val playbackStores = mutableMapOf<String, PlaybackStore>()
    val playback: PlaybackStore get() = synchronized(playbackStores) { playbackStores.getOrPut(com.cloud123.app.core.AccountStorage.namespace) { PlaybackStore(appContext) } }
    val mediaLibrary: com.cloud123.app.data.MediaLibraryScanner by lazy {
        com.cloud123.app.data.MediaLibraryScanner(files, tmdb)
    }
    private val libraryStores = mutableMapOf<String, com.cloud123.app.data.MediaLibraryStore>()
    val mediaLibraryStore: com.cloud123.app.data.MediaLibraryStore get() = synchronized(libraryStores) { libraryStores.getOrPut(com.cloud123.app.core.AccountStorage.namespace) { com.cloud123.app.data.MediaLibraryStore(appContext) } }
    private val libraryScans = mutableMapOf<String, com.cloud123.app.data.MediaLibraryScanController>()
    val mediaLibraryScan: com.cloud123.app.data.MediaLibraryScanController get() = synchronized(libraryScans) { libraryScans.getOrPut(com.cloud123.app.core.AccountStorage.namespace) {
        com.cloud123.app.data.MediaLibraryScanController(appContext, mediaLibrary, mediaLibraryStore)
    } }
    /** 服务只观察已创建队列，不在通知/超时回调里读取并初始化新的账号分区。 */
    internal fun activeUploadTasks(): List<com.cloud123.app.data.UploadTask> =
        synchronized(uploadStores) { uploadStores.values.toList() }.flatMap { it.tasks.filter { task -> task.active } }
    internal fun activeDownloadTasks(): List<com.cloud123.app.data.DownloadSnapshot> =
        synchronized(downloadStores) { downloadStores.values.toList() }.flatMap { it.snapshots().filter { task -> task.managed && task.running } }
    internal fun pauseUploadTasks() { synchronized(uploadStores) { uploadStores.values.toList() }.forEach { it.pauseAll() } }
    internal fun pauseDownloadTasks() { synchronized(downloadStores) { downloadStores.values.toList() }.forEach { it.pauseAll() } }
    val http get() = Http.client
}

class Cloud123App : Application() {
    override fun onCreate() {
        super.onCreate()
        // 采纳自我们版 CrashApp：崩溃落盘，便于真机报错定位
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                val text = java.util.Date().toString() + "\n" + e.stackTraceToString()
                listOfNotNull(filesDir, getExternalFilesDir(null), cacheDir).forEach { dir ->
                    runCatching { java.io.File(dir, "crash.txt").writeText(text) }
                }
            }
            prev?.uncaughtException(t, e)
        }
        com.cloud123.app.core.LegacyOpenPlatformCleanup.run(this)
        AppGraph.init(this)
        com.cloud123.app.core.AppearanceStore.init(this)
        com.cloud123.app.data.LocalLibraryStore.init(this)
        com.cloud123.app.core.PlayerSettings.init(this)
    }
}
