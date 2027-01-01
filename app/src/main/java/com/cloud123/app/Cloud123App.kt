package com.cloud123.app

import android.app.Application
import android.content.Context
import kotlinx.coroutines.sync.withLock
import com.cloud123.app.auth.AuthGateway
import com.cloud123.app.auth.AuthRepository
import com.cloud123.app.auth.BaiduAuthRepository
import com.cloud123.app.auth.BaiduSessionStore
import com.cloud123.app.auth.GuangyaAuthRepository
import com.cloud123.app.auth.GuangyaSessionStore
import com.cloud123.app.auth.MultiProviderAuthGateway
import com.cloud123.app.auth.Pan115AuthRepository
import com.cloud123.app.auth.Pan115SessionStore
import com.cloud123.app.auth.PikPakAuthRepository
import com.cloud123.app.auth.PikPakSessionStore
import com.cloud123.app.auth.QuarkAuthRepository
import com.cloud123.app.auth.QuarkSessionStore
import com.cloud123.app.core.AppConfig
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.CloudProviderStore
import com.cloud123.app.core.Http
import com.cloud123.app.core.SessionStore
import com.cloud123.app.data.ArchiveApi
import com.cloud123.app.data.CloudFileBackend
import com.cloud123.app.data.CloudOfflineBackend
import com.cloud123.app.data.CloudShareBackend
import com.cloud123.app.data.CloudSharedLinkBackend
import com.cloud123.app.data.CloudUserBackend
import com.cloud123.app.data.DeviceApi
import com.cloud123.app.data.MountApi
import com.cloud123.app.data.PlaybackStore
import com.cloud123.app.data.DownloadRepository
import com.cloud123.app.data.FileApi
import com.cloud123.app.data.FastlinkRepository
import com.cloud123.app.data.FastlinkImporter
import com.cloud123.app.data.RoutingFileBackend
import com.cloud123.app.data.RoutingOfflineBackend
import com.cloud123.app.data.RoutingShareBackend
import com.cloud123.app.data.RoutingSharedLinkBackend
import com.cloud123.app.data.RoutingUserBackend
import com.cloud123.app.data.UploadApi
import com.cloud123.app.data.ShareApi
import com.cloud123.app.data.SharedLinkApi
import com.cloud123.app.data.UploadRepository
import com.cloud123.app.data.UserApi
import com.cloud123.app.data.VerifyApi
import com.cloud123.app.data.guangya.GuangyaFastTransferBackend
import com.cloud123.app.data.guangya.GuangyaFileBackend
import com.cloud123.app.data.guangya.GuangyaOfflineBackend
import com.cloud123.app.data.guangya.GuangyaShareBackend
import com.cloud123.app.data.guangya.GuangyaSharedLinkBackend
import com.cloud123.app.data.guangya.GuangyaUploadBackend
import com.cloud123.app.data.guangya.GuangyaUserBackend
import com.cloud123.app.data.baidu.BaiduFileBackend
import com.cloud123.app.data.baidu.BaiduOfflineBackend
import com.cloud123.app.data.baidu.BaiduShareBackend
import com.cloud123.app.data.baidu.BaiduSharedLinkBackend
import com.cloud123.app.data.baidu.BaiduUserBackend
import com.cloud123.app.data.pan115.Pan115FileBackend
import com.cloud123.app.data.pan115.Pan115OfflineBackend
import com.cloud123.app.data.pan115.Pan115ShareBackend
import com.cloud123.app.data.pan115.Pan115SharedLinkBackend
import com.cloud123.app.data.pan115.Pan115UserBackend
import com.cloud123.app.data.pikpak.PikPakArchiveBackend
import com.cloud123.app.data.pikpak.PikPakFileBackend
import com.cloud123.app.data.pikpak.PikPakInstantTransfer
import com.cloud123.app.data.pikpak.PikPakOfflineBackend
import com.cloud123.app.data.pikpak.PikPakShareBackend
import com.cloud123.app.data.pikpak.PikPakSharedLinkBackend
import com.cloud123.app.data.pikpak.PikPakUploadBackend
import com.cloud123.app.data.pikpak.PikPakUserBackend
import com.cloud123.app.data.quark.QuarkFileBackend
import com.cloud123.app.data.quark.QuarkOfflineBackend
import com.cloud123.app.data.quark.QuarkShareBackend
import com.cloud123.app.data.quark.QuarkSharedLinkBackend
import com.cloud123.app.data.quark.QuarkUserBackend
import com.cloud123.app.data.remote.BaiduHttpClient
import com.cloud123.app.data.remote.GuangyaHttpClient
import com.cloud123.app.data.remote.OpenApiClient
import com.cloud123.app.data.remote.Pan115HttpClient
import com.cloud123.app.data.remote.QuarkHttpClient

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
            baiduHttp.clearCachedBdsToken()
            baiduFiles.clearSession()
            baiduSharedLinks.clearSession()
            pikpakFiles.clearSession()
            pikpakSharedLinks.clearSession()
            quarkFiles.clearSession()
            quarkSharedLinks.clearSession()
            incrementalShareSync.updateCache.clear()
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
        } finally {
            if (provider.current == CloudProvider.CLOUD123) {
                runCatching { com.cloud123.app.core.LumenCredentialStore.clearGuestSession() }
            }
            auth.logout()
        }
        errors
    }

    /** 切换当前激活网盘（保留两个网盘各自的已登录凭据与断点队列）。 */
    suspend fun switchProvider(target: CloudProvider): List<String> {
        if (target == provider.current) return emptyList()
        val errors = clearSessionWork(discardCurrentTransfers = false)
        provider.set(target)
        return errors
    }

    fun authFor(target: CloudProvider): AuthGateway = when (target) {
        CloudProvider.CLOUD123 -> cloud123Auth
        CloudProvider.GUANGYA -> guangyaAuth
        CloudProvider.PAN115 -> pan115Auth
        CloudProvider.BAIDU -> baiduAuth
        CloudProvider.PIKPAK -> pikpakAuth
        CloudProvider.QUARK -> quarkAuth
    }

    fun filesFor(target: CloudProvider): CloudFileBackend = when (target) {
        CloudProvider.CLOUD123 -> cloud123Files
        CloudProvider.GUANGYA -> guangyaFiles
        CloudProvider.PAN115 -> pan115Files
        CloudProvider.BAIDU -> baiduFiles
        CloudProvider.PIKPAK -> pikpakFiles
        CloudProvider.QUARK -> quarkFiles
    }

    fun offlineFor(target: CloudProvider): CloudOfflineBackend = when (target) {
        CloudProvider.CLOUD123 -> cloud123Offline
        CloudProvider.GUANGYA -> guangyaOffline
        CloudProvider.PAN115 -> pan115Offline
        CloudProvider.BAIDU -> baiduOffline
        CloudProvider.PIKPAK -> pikpakOffline
        CloudProvider.QUARK -> quarkOffline
    }

    fun verifiedNamespace(target: CloudProvider): String? {
        if (target == provider.current) {
            return com.cloud123.app.core.AccountStorage.namespace.takeIf { it.isNotBlank() && it != "guest" }
        }
        val session = (authFor(target).state.value as? com.cloud123.app.auth.AuthState.LoggedIn)?.session ?: return null
        val uid = com.cloud123.app.core.AccountStorage.cachedVerifiedUid(appContext, target, session) ?: return null
        return com.cloud123.app.core.AccountStorageKeys.namespace(target, uid)
    }

    /** 单独退出指定网盘，不影响另一网盘的登录会话与本地分区。 */
    suspend fun logoutProvider(target: CloudProvider): List<String> = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
        if (target == provider.current) return@withContext logout()
        val errors = mutableListOf<String>()
        val targetAuth = authFor(target)
        val session = (targetAuth.state.value as? com.cloud123.app.auth.AuthState.LoggedIn)?.session
        val targetAccount = session?.let {
            com.cloud123.app.core.AccountStorage.cachedVerifiedUid(appContext, target, it)?.let { uid ->
                com.cloud123.app.core.AccountStorageKeys.namespace(target, uid)
            }
        }
        if (targetAccount != null) {
            val uploadRepo = synchronized(uploadStores) { uploadStores[targetAccount] }
            val downloadRepo = synchronized(downloadStores) { downloadStores[targetAccount] }
            if (uploadRepo != null) {
                try { uploadRepo.resetSession() }
                catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                catch (error: Exception) { errors += "上传会话：${error.message}" }
            }
            if (downloadRepo != null) {
                try { downloadRepo.resetSession() }
                catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                catch (error: Exception) { errors += "下载任务：${error.message}" }
            }
        }
        if (target == CloudProvider.CLOUD123 && targetAuth.currentTokenOrNull() != null) {
            try { cloud123Users.logout() }
            catch (_: com.cloud123.app.core.AuthExpiredException) { }
            catch (error: Exception) { errors += "服务端退出：${error.message}" }
        }
        if (target == CloudProvider.CLOUD123) {
            runCatching { com.cloud123.app.core.LumenCredentialStore.clearGuestSession() }
        }
        try { targetAuth.logout() }
        catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (error: Exception) { errors += "退出凭证：${error.message}" }
        if (session != null) {
            runCatching { com.cloud123.app.core.AccountStorage.invalidateVerifiedSession(appContext, target, session) }
        }
        errors
    }

    val provider: CloudProviderStore by lazy { CloudProviderStore(appContext) }
    val sessionStore: SessionStore by lazy { SessionStore(appContext) }
    val cloud123Auth: AuthRepository by lazy { AuthRepository(sessionStore) }
    val guangyaSessionStore: GuangyaSessionStore by lazy { GuangyaSessionStore(appContext) }
    val guangyaHttp: GuangyaHttpClient by lazy { GuangyaHttpClient { guangyaSessionStore.ensureDeviceId() } }
    val guangyaAuth: GuangyaAuthRepository by lazy { GuangyaAuthRepository(guangyaSessionStore, guangyaHttp) }
    val pan115SessionStore: Pan115SessionStore by lazy { Pan115SessionStore(appContext) }
    val pan115Http: Pan115HttpClient by lazy { Pan115HttpClient() }
    val pan115Auth: Pan115AuthRepository by lazy { Pan115AuthRepository(pan115SessionStore, pan115Http) }
    val baiduSessionStore: BaiduSessionStore by lazy { BaiduSessionStore(appContext) }
    val baiduHttp: BaiduHttpClient by lazy { BaiduHttpClient() }
    val baiduAuth: BaiduAuthRepository by lazy { BaiduAuthRepository(baiduSessionStore, baiduHttp) }
    val pikpakSessionStore: PikPakSessionStore by lazy { PikPakSessionStore(appContext) }
    val pikpakAuth: PikPakAuthRepository by lazy { PikPakAuthRepository(pikpakSessionStore) }
    val quarkSessionStore: QuarkSessionStore by lazy { QuarkSessionStore(appContext) }
    val quarkHttp: QuarkHttpClient by lazy { QuarkHttpClient() }
    val quarkAuth: QuarkAuthRepository by lazy { QuarkAuthRepository(quarkSessionStore, quarkHttp) }
    val auth: AuthGateway by lazy { MultiProviderAuthGateway(provider, cloud123Auth, guangyaAuth, pan115Auth, baiduAuth, pikpakAuth, quarkAuth) }
    val api: OpenApiClient by lazy { OpenApiClient(cloud123Auth) }

    /** 网页口径备份客户端：默认不启用（AppConfig.USE_WEB_API_BACKUP=false 时不会被实例化使用）。 */
    val webApi: OpenApiClient by lazy {
        OpenApiClient(
            auth = cloud123Auth,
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
            auth = cloud123Auth,
            apiBase = "https://api.123278.com/b/api",
            apiPath = "/b/api",
            platform = "web",
            signVersion = "3",
            origin = "https://www.123pan.com",
            referer = "https://www.123pan.com/",
        )
    }
    val cloud123Files: FileApi by lazy { FileApi(api) }
    val guangyaFiles: GuangyaFileBackend by lazy { GuangyaFileBackend(guangyaHttp) }
    val pan115Files: Pan115FileBackend by lazy { Pan115FileBackend(pan115Http) }
    val baiduFiles: BaiduFileBackend by lazy { BaiduFileBackend(baiduHttp) }
    val pikpakFiles: PikPakFileBackend by lazy { PikPakFileBackend(pikpakAuth) }
    val quarkFiles: QuarkFileBackend by lazy { QuarkFileBackend(quarkHttp) }
    val files: CloudFileBackend by lazy { RoutingFileBackend(provider, cloud123Files, guangyaFiles, pan115Files, baiduFiles, pikpakFiles, quarkFiles) }
    val guangyaFastTransfer: GuangyaFastTransferBackend by lazy { GuangyaFastTransferBackend(guangyaHttp, guangyaFiles) }
    val fastlink: FastlinkRepository by lazy { FastlinkRepository(files, UploadApi(api), provider, guangyaFastTransfer) }
    val fastlinkImporter: FastlinkImporter by lazy { FastlinkImporter(files, UploadApi(api), provider, guangyaFastTransfer) }
    val guangyaTo123: com.cloud123.app.data.GuangyaTo123Transfer by lazy {
        com.cloud123.app.data.GuangyaTo123Transfer(
            guangyaFiles = guangyaFiles,
            guangyaHttp = guangyaHttp,
            cloud123Files = cloud123Files,
            upload123Api = UploadApi(api),
            ensure123SessionValid = { cloud123Auth.ensureCurrent(cloud123Auth.requireToken()) },
            tempDirProvider = { appContext.cacheDir },
        )
    }
    val pikpakToGuangya: com.cloud123.app.data.PikPakToGuangyaTransfer by lazy {
        com.cloud123.app.data.PikPakToGuangyaTransfer(
            pikpakFiles = pikpakFiles,
            guangyaFastTransfer = guangyaFastTransfer,
            ensureGuangyaSessionValid = { guangyaAuth.requireToken() },
        )
    }
    val cloud123Users: UserApi by lazy { UserApi(api) }
    val guangyaUsers: GuangyaUserBackend by lazy { GuangyaUserBackend(guangyaHttp) }
    val pan115Users: Pan115UserBackend by lazy { Pan115UserBackend(pan115Http) }
    val baiduUsers: BaiduUserBackend by lazy { BaiduUserBackend(baiduHttp) }
    val pikpakUsers: PikPakUserBackend by lazy { PikPakUserBackend(pikpakAuth) }
    val quarkUsers: QuarkUserBackend by lazy { QuarkUserBackend(quarkHttp) }
    val users: CloudUserBackend by lazy { RoutingUserBackend(provider, cloud123Users, guangyaUsers, pan115Users, baiduUsers, pikpakUsers, quarkUsers) }
    val tokenProfiles: com.cloud123.app.auth.TokenProfileStore by lazy {
        com.cloud123.app.auth.TokenProfileStore(appContext)
    }
    val tokenManager: com.cloud123.app.auth.TokenManager by lazy {
        com.cloud123.app.auth.TokenManager(
            providerStore = provider,
            cloud123Auth = cloud123Auth,
            guangyaAuth = guangyaAuth,
            pan115Auth = pan115Auth,
            baiduAuth = baiduAuth,
            pikpakAuth = pikpakAuth,
            quarkAuth = quarkAuth,
            cloud123Users = cloud123Users,
            guangyaUsers = guangyaUsers,
            pan115Users = pan115Users,
            baiduUsers = baiduUsers,
            pikpakUsers = pikpakUsers,
            quarkUsers = quarkUsers,
            profileStore = tokenProfiles,
            onResetActiveSessionCache = { clearSessionWork(discardCurrentTransfers = false) },
        )
    }
    private val downloadStores = mutableMapOf<String, DownloadRepository>()
    val downloads: DownloadRepository get() = synchronized(downloadStores) { downloadStores.getOrPut(com.cloud123.app.core.AccountStorage.namespace) { DownloadRepository(appContext) } }
    val cloud123Shares: ShareApi by lazy { ShareApi(api) }
    val guangyaShares: GuangyaShareBackend by lazy { GuangyaShareBackend(guangyaHttp) }
    val pan115Shares: Pan115ShareBackend by lazy { Pan115ShareBackend(pan115Http) { pan115Auth.currentCredentialOrNull()?.numericUserId.orEmpty() } }
    val baiduShares: BaiduShareBackend by lazy { BaiduShareBackend(baiduHttp, baiduFiles) }
    val pikpakShares: PikPakShareBackend by lazy { PikPakShareBackend(pikpakAuth) }
    val quarkShares: QuarkShareBackend by lazy { QuarkShareBackend(quarkHttp) }
    val shares: CloudShareBackend by lazy { RoutingShareBackend(provider, cloud123Shares, guangyaShares, pan115Shares, baiduShares, pikpakShares, quarkShares) }
    val cloud123SharedLinks: SharedLinkApi by lazy { SharedLinkApi(api) }
    val guangyaSharedLinks: GuangyaSharedLinkBackend by lazy { GuangyaSharedLinkBackend(guangyaHttp) }
    val pan115SharedLinks: Pan115SharedLinkBackend by lazy { Pan115SharedLinkBackend(pan115Http) }
    val baiduSharedLinks: BaiduSharedLinkBackend by lazy { BaiduSharedLinkBackend(baiduHttp) }
    val pikpakSharedLinks: PikPakSharedLinkBackend by lazy { PikPakSharedLinkBackend(pikpakAuth) }
    val quarkSharedLinks: QuarkSharedLinkBackend by lazy { QuarkSharedLinkBackend(quarkHttp) }
    val sharedLinks: CloudSharedLinkBackend by lazy { RoutingSharedLinkBackend(provider, cloud123SharedLinks, guangyaSharedLinks, pan115SharedLinks, baiduSharedLinks, pikpakSharedLinks, quarkSharedLinks) }
    private val savedShareLinkStores = mutableMapOf<String, com.cloud123.app.data.SavedShareLinkStore>()
    val savedShareLinks: com.cloud123.app.data.SavedShareLinkStore
        get() = savedShareLinksFor(com.cloud123.app.core.AccountStorage.namespace)
    fun savedShareLinksFor(namespace: String): com.cloud123.app.data.SavedShareLinkStore =
        synchronized(savedShareLinkStores) {
            savedShareLinkStores.getOrPut(namespace) {
                com.cloud123.app.data.SavedShareLinkStore(appContext, namespace)
            }
        }
    fun reloadSavedShareLinks(namespace: String) {
        synchronized(savedShareLinkStores) { savedShareLinkStores[namespace] }?.reload()
    }
    val incrementalShareSync: com.cloud123.app.data.IncrementalShareSync by lazy {
        com.cloud123.app.data.IncrementalShareSync(
            sharedLinksFor = { targetProvider ->
                when (targetProvider) {
                    com.cloud123.app.core.CloudProvider.CLOUD123 -> cloud123SharedLinks
                    com.cloud123.app.core.CloudProvider.GUANGYA -> guangyaSharedLinks
                    com.cloud123.app.core.CloudProvider.PAN115 -> pan115SharedLinks
                    com.cloud123.app.core.CloudProvider.BAIDU -> baiduSharedLinks
                    com.cloud123.app.core.CloudProvider.PIKPAK -> pikpakSharedLinks
                    com.cloud123.app.core.CloudProvider.QUARK -> quarkSharedLinks
                }
            },
            filesFor = { targetProvider ->
                when (targetProvider) {
                    com.cloud123.app.core.CloudProvider.CLOUD123 -> cloud123Files
                    com.cloud123.app.core.CloudProvider.GUANGYA -> guangyaFiles
                    com.cloud123.app.core.CloudProvider.PAN115 -> pan115Files
                    com.cloud123.app.core.CloudProvider.BAIDU -> baiduFiles
                    com.cloud123.app.core.CloudProvider.PIKPAK -> pikpakFiles
                    com.cloud123.app.core.CloudProvider.QUARK -> quarkFiles
                }
            },
        )
    }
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
    val webDavSync: com.cloud123.app.data.WebDavSyncClient by lazy { com.cloud123.app.data.WebDavSyncClient() }
    val guangyaUploads: GuangyaUploadBackend by lazy { GuangyaUploadBackend(guangyaHttp) }
    val guangyaUploadTokens: com.cloud123.app.data.guangya.GuangyaUploadTokenBackend by lazy {
        com.cloud123.app.data.guangya.GuangyaUploadTokenBackend(guangyaHttp)
    }
    val guangyaDeveloper: com.cloud123.app.data.guangya.GuangyaDeveloperClient by lazy {
        com.cloud123.app.data.guangya.GuangyaDeveloperClient()
    }
    private val guangyaMultiTransferStores = mutableMapOf<String, com.cloud123.app.data.guangya.GuangyaMultiTransferStore>()
    val guangyaMultiTransferStore: com.cloud123.app.data.guangya.GuangyaMultiTransferStore
        get() = synchronized(guangyaMultiTransferStores) {
            guangyaMultiTransferStores.getOrPut(com.cloud123.app.core.AccountStorage.namespace) {
                com.cloud123.app.data.guangya.GuangyaMultiTransferStore(appContext)
            }
        }
    val guangyaMultiTransfer: com.cloud123.app.data.guangya.GuangyaMultiTransferController by lazy {
        com.cloud123.app.data.guangya.GuangyaMultiTransferController(
            storeProvider = { guangyaMultiTransferStore },
            developerClient = guangyaDeveloper,
            uploadTokenBackend = guangyaUploadTokens,
            profileLoader = { guangyaUsers.profile() },
            listRootFirstItem = { guangyaFiles.list("0", page = 1).files.firstOrNull() },
            listFolderAll = { guangyaFiles.listAll(it) },
            fileInfoLoader = { guangyaFiles.info(it) },
            renameFile = { id, newName -> guangyaFiles.rename(id, newName) },
        )
    }
    private val uploadStores = mutableMapOf<String, UploadRepository>()
    val uploads: UploadRepository get() = synchronized(uploadStores) {
        uploadStores.getOrPut(com.cloud123.app.core.AccountStorage.namespace) {
            UploadRepository(appContext, com.cloud123.app.core.AccountStorage.provider)
        }
    }
    val cloud123Offline: com.cloud123.app.data.OfflineApi by lazy { com.cloud123.app.data.OfflineApi(api, if (AppConfig.USE_WEB_API_BACKUP) webApi else api) }
    val guangyaOffline: GuangyaOfflineBackend by lazy { GuangyaOfflineBackend(guangyaHttp) }
    val pan115Offline: Pan115OfflineBackend by lazy { Pan115OfflineBackend(pan115Http) { pan115Auth.currentCredentialOrNull()?.numericUserId.orEmpty() } }
    val baiduOffline: BaiduOfflineBackend by lazy { BaiduOfflineBackend() }
    val quarkOffline: QuarkOfflineBackend by lazy { QuarkOfflineBackend() }
    val pikpakOffline: PikPakOfflineBackend by lazy { PikPakOfflineBackend(pikpakAuth) }
    val pikpakUploads: PikPakUploadBackend by lazy { PikPakUploadBackend(pikpakAuth) }
    val pikpakArchives: PikPakArchiveBackend by lazy { PikPakArchiveBackend(pikpakAuth) }
    val pikpakInstant: PikPakInstantTransfer by lazy { PikPakInstantTransfer(pikpakAuth) }
    val pan115Chat: com.cloud123.app.data.pan115.Pan115ChatBackend by lazy {
        com.cloud123.app.data.pan115.Pan115ChatBackend(
            http = pan115Http,
            userIdProvider = { pan115Auth.currentCredentialOrNull()?.numericUserId.orEmpty() },
            pickCodeResolver = { file -> pan115Files.info(file.id)?.s3KeyFlag.orEmpty() },
        )
    }
    private val pan115LocalGroupStores = mutableMapOf<String, com.cloud123.app.data.pan115.Pan115LocalGroupStore>()
    val pan115LocalGroups: com.cloud123.app.data.pan115.Pan115LocalGroupStore
        get() = synchronized(pan115LocalGroupStores) {
            val owner = com.cloud123.app.core.AccountStorage.namespace
            pan115LocalGroupStores.getOrPut(owner) {
                com.cloud123.app.data.pan115.Pan115LocalGroupStore(appContext, owner)
            }
        }
    val offline: CloudOfflineBackend by lazy { RoutingOfflineBackend(provider, cloud123Offline, guangyaOffline, pan115Offline, baiduOffline, pikpakOffline, quarkOffline) }
    val offlineBatch: com.cloud123.app.data.OfflineBatchRunner by lazy { com.cloud123.app.data.OfflineBatchRunner(offline) }
    private val playbackStores = mutableMapOf<String, PlaybackStore>()
    val playback: PlaybackStore get() = playbackFor(com.cloud123.app.core.AccountStorage.namespace)
    fun playbackFor(namespace: String): PlaybackStore = synchronized(playbackStores) {
        playbackStores.getOrPut(namespace) { PlaybackStore(appContext, namespace) }
    }
    val mediaLibrary: com.cloud123.app.data.MediaLibraryScanner by lazy {
        com.cloud123.app.data.MediaLibraryScanner(files, tmdb)
    }
    private val libraryStores = mutableMapOf<String, com.cloud123.app.data.MediaLibraryStore>()
    val mediaLibraryStore: com.cloud123.app.data.MediaLibraryStore
        get() = mediaLibraryStoreFor(com.cloud123.app.core.AccountStorage.namespace)
    fun mediaLibraryStoreFor(namespace: String): com.cloud123.app.data.MediaLibraryStore =
        synchronized(libraryStores) {
            libraryStores.getOrPut(namespace) { com.cloud123.app.data.MediaLibraryStore(appContext, namespace) }
        }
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
    internal val updateCache by lazy { com.cloud123.app.data.UpdateCache(appContext.cacheDir, BuildConfig.VERSION_CODE) }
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
        AppGraph.updateCache.onStartup()
        com.cloud123.app.core.AppearanceStore.init(this)
        com.cloud123.app.data.LocalLibraryStore.init(this)
        com.cloud123.app.core.PlayerSettings.init(this)
        com.cloud123.app.core.AiSubtitlePrefs.init(this)
        com.cloud123.app.core.OnlineSubtitlePrefs.init(this)
        com.cloud123.app.core.ResourceSourcePrefs.init(this)
        com.cloud123.app.core.HgemeCredentialStore.init(this)
        com.cloud123.app.core.LumenCredentialStore.init(this)
        com.cloud123.app.core.EmbyCredentialStore.init(this)
        com.cloud123.app.core.WebDavSyncConfigStore.init(this)
    }
}
