package com.cloud123.app.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import com.cloud123.app.core.AuthExpiredException
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import com.cloud123.app.AppGraph
import com.cloud123.app.core.DeviceIdentity
import com.cloud123.app.core.Http
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** 新下载器：沙箱断点 -> 校验 -> 导出到 Download/123云盘；不覆盖现有文件，不持久化临时签名URL。 */
internal fun downloadDigestAlgorithm(provider: com.cloud123.app.core.CloudProvider, etag: String): String? = when {
    etag.matches(Regex("[0-9a-fA-F]{32}")) -> "MD5"
    provider == com.cloud123.app.core.CloudProvider.PAN115 && etag.matches(Regex("[0-9a-fA-F]{40}")) -> "SHA-1"
    else -> null
}

internal class ManagedDownloads(context: Context) {
    private val context=context.applicationContext
    private val provider = com.cloud123.app.core.AccountStorage.provider
    private val prefs=com.cloud123.app.core.AccountStorage.preferences(this.context,"cloud123_managed_downloads")
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val slots=Semaphore(2)
    private val exportLock=kotlinx.coroutines.sync.Mutex()
    private val jobs=mutableMapOf<Long,Job>()
    private val taskLocks=mutableMapOf<Long,kotlinx.coroutines.sync.Mutex>()
    private val calls=ConcurrentHashMap<Long,okhttp3.Call>()
    private val root=com.cloud123.app.core.AccountStorage.downloadsRoot(this.context)
    private val client by lazy {Http.client.newBuilder().addNetworkInterceptor { chain ->
        val request = chain.request()
        val url = request.url
        val trusted = url.isHttps && when (provider) {
            com.cloud123.app.core.CloudProvider.PAN115 -> listOf("115.com", "115cdn.com", "115vod.com", "anxia.com")
                .any { url.host == it || url.host.endsWith(".$it") }
            com.cloud123.app.core.CloudProvider.BAIDU -> com.cloud123.app.AppGraph.baiduHttp.isBaiduUrl(url.toString())
            com.cloud123.app.core.CloudProvider.QUARK -> com.cloud123.app.AppGraph.quarkHttp.isQuarkUrl(url.toString())
            else -> true
        }
        chain.proceed(if (trusted) request else request.newBuilder().removeHeader("Cookie").build())
    }.callTimeout(0,TimeUnit.MILLISECONDS).readTimeout(30,TimeUnit.SECONDS).build()}
    private data class Task(val id:Long,val file:PanFile,val path:List<String>,val createdAt:Long,
        val status:Int=DownloadManager.STATUS_PENDING,val bytes:Long=0,val total:Long=if(file.liveSize>0) file.size else file.downloadSize.takeIf {it>0} ?: file.size,
        val speed:Long=0,val error:String="",val uri:String="",val saving:Boolean=false,val ready:Boolean=false,
        val destination:String="",val output:String="",val directories:List<List<String>> = emptyList(),val liveVideo:Boolean=false,
        val group:Long=0, val childCount:Int=0, val directoriesDone:Boolean=false,
        val pendingName:String="", val tempName:String="", val exportDigest:String="")
    private var tasks=listOf<Task>()
    private var sequence=System.currentTimeMillis()
    var storageError by mutableStateOf("")
        private set
    init {restore()}
    fun records()=tasks.map {DownloadRecord(it.id,it.file.id,it.file.name,it.total,it.createdAt)}
    fun snapshots()=tasks.map {DownloadSnapshot(it.id,it.path.joinToString("/"),it.total,it.bytes,it.status,it.speed,it.uri,true,it.saving,it.error)}
    fun hasActive()=tasks.any {it.status in setOf(DownloadManager.STATUS_PENDING,DownloadManager.STATUS_RUNNING)}
    fun destinationLabel():String = prefs.getString("destination","").orEmpty().let {
        if(it.isBlank()) PublicDownloads.RELATIVE_DIR else Uri.parse(it).lastPathSegment ?: "已选择保存目录"
    }
    fun isDefaultDestination():Boolean = prefs.getString("destination","").isNullOrBlank()
    private fun preferredDestination():String =
        prefs.getString("destination","").orEmpty().ifBlank { PublicDownloads.DESTINATION }
    suspend fun setDestination(uri:Uri):Result<Unit> = try { Result.success(run {
        check(storageError.isBlank()) { storageError }
        withContext(Dispatchers.IO) {
        context.contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        val dir=DocumentFile.fromTreeUri(context,uri)
        require(dir!=null && dir.isDirectory && dir.canWrite()) {"所选目录不可写"}
        }
        check(prefs.edit().putString("destination",uri.toString()).commit()) { "保存目录设置失败" }
        tasks=tasks.map {if(it.uri.isBlank() && !it.saving && it.pendingName.isBlank() && it.status!=DownloadManager.STATUS_SUCCESSFUL)it.copy(destination=uri.toString()) else it}
        persist()
    }) } catch(e:CancellationException){throw e} catch(e:Exception){Result.failure(e)}
    suspend fun setDirectDestination(directory: File): Result<Unit> = try {
        check(storageError.isBlank()) { storageError }
        val destination = withContext(Dispatchers.IO) {
            require(PublicDownloads.hasDirectFilesystemAccess()) { "需要所有文件访问权限" }
            val selected = directory.canonicalFile
            require(selected.isDirectory && selected.canWrite()) { "所选目录不可写" }
            Uri.fromFile(selected).toString()
        }
        check(prefs.edit().putString("destination", destination).commit()) { "保存目录设置失败" }
        tasks = tasks.map {
            if (it.uri.isBlank() && !it.saving && it.pendingName.isBlank() && it.status != DownloadManager.STATUS_SUCCESSFUL)
                it.copy(destination=destination) else it
        }
        persist()
        Result.success(Unit)
    } catch (e: CancellationException) { throw e } catch (e: Exception) { Result.failure(e) }
    fun clearDestination() {
        check(prefs.edit().remove("destination").commit()) { "保存目录设置失败" }
        tasks=tasks.map {if(it.uri.isBlank() && !it.saving && it.pendingName.isBlank() && it.status!=DownloadManager.STATUS_SUCCESSFUL)it.copy(destination=PublicDownloads.DESTINATION) else it}
        persist()
    }
    fun enqueue(file:PanFile):Result<Long> = runCatching {
        check(storageError.isBlank()) { storageError }
        require(file.id.isNotBlank() && file.size>=0 && file.downloadSize>=0 && file.liveSize>=0) {"下载文件信息无效"}
        tasks.firstOrNull {it.path.size==1 && !it.liveVideo && DownloadPolicy.sameRequest(it.file,file,it.status)}?.let {return@runCatching it.id}
        val count = if (file.liveSize > 0 && !file.isFolder) 2 else 1
        require(tasks.size <= 10_000 - count) {"下载任务数量已达上限"}
        val id=-(++sequence)
        val destination=preferredDestination()
        val image=Task(id,file,listOf(DownloadProtocol.safeSegment(file.name)),System.currentTimeMillis(),destination=destination)
        val added=if(count==2) listOf(image,Task(-(++sequence),file,listOf(liveVideoName(file.name)),System.currentTimeMillis(),
            total=file.liveSize,destination=destination,liveVideo=true)) else listOf(image)
        tasks=tasks+added
        try { persist(required=true) } catch (error: Exception) { tasks=tasks.map { if (it.id in added.map { row -> row.id }) it.copy(status=DownloadManager.STATUS_FAILED,error=error.message.orEmpty()) else it }; throw error }
        added.forEach {start(it.id)};id
    }
    private fun liveVideoName(name:String)=DownloadProtocol.safeSegment(name.substringBeforeLast('.',name)+".live.mp4")
    private fun start(id:Long) {
        check(storageError.isBlank()) { storageError }
        if(jobs[id]?.isActive==true)return
        val row = task(id) ?: return
        if (row.status == DownloadManager.STATUS_SUCCESSFUL) return
        update(id){it.copy(status=DownloadManager.STATUS_PENDING,error="",speed=0,saving=false)}
        val service=runCatching {ContextCompat.startForegroundService(context,Intent(context,DownloadService::class.java))}
        if(service.isFailure){update(id){it.copy(status=DownloadManager.STATUS_PAUSED,error="无法启动后台下载，请保持应用在前台后重试")};persist();return}
        val gate=taskLocks.getOrPut(id){kotlinx.coroutines.sync.Mutex()}
        val job=scope.launch(start=CoroutineStart.LAZY) {
            try { gate.withLock { slots.withPermit {
                val current=task(id) ?: return@withPermit
                if (current.status == DownloadManager.STATUS_SUCCESSFUL) return@withPermit
                
                update(id){it.copy(status=DownloadManager.STATUS_RUNNING)}
                if(current.file.isFolder) {
                    if (!current.ready) expandFolder(current)
                    if (task(id)?.directoriesDone != true) exportDirectories(id)
                    currentCoroutineContext().ensureActive()
                    // 目录任务不持有并发名额等待子任务，避免两个大目录互相等待。
                    startChildren(id)
                } else download(id)
            }}} catch(e:CancellationException){throw e} catch(e:Exception){
                coroutineContext.ensureActive()
                update(id) { row ->
                    if (row.status == DownloadManager.STATUS_SUCCESSFUL) row
                    else row.copy(status=if(e is AuthExpiredException) DownloadManager.STATUS_PAUSED else DownloadManager.STATUS_FAILED,
                        error=e.message?.take(240) ?: "下载失败",speed=0,saving=false)
                }
            } finally {if(jobs[id]===coroutineContext[Job]){jobs.remove(id);persist()}}
        }
        jobs[id]=job;job.start()
    }
    private fun startChildren(id: Long) {
        tasks.filter { it.group == id && it.status != DownloadManager.STATUS_SUCCESSFUL }.forEach { start(it.id) }
        refreshFolders()
    }

    private fun refreshFolders() {
        val groups = tasks.filter { it.group != 0L }.groupBy { it.group }
        tasks = tasks.map { folder ->
            if (!folder.directoriesDone) folder else {
                val state = DownloadPolicy.folder(folder.childCount, groups[folder.id].orEmpty().map { it.status })
                folder.copy(status = state.status, error = state.message)
            }
        }
    }

    private fun stop(ids: Set<Long>) {
        ids.forEach { jobs.remove(it)?.cancel(); calls.remove(it)?.cancel() }
        tasks = tasks.map {
            if (it.id in ids && DownloadPolicy.active(it.status)) it.copy(status=DownloadManager.STATUS_PAUSED, speed=0, saving=false)
            else it
        }
    }
    private fun groupIds(id: Long) = tasks.filter { it.id == id || it.group == id }.map { it.id }.toSet()
    fun pause(id:Long) { stop(groupIds(id)); persist() }
    fun pauseAll() { stop(tasks.filter { DownloadPolicy.active(it.status) }.map { it.id }.toSet()); persist() }

    fun retry(id:Long) {
        val row = task(id) ?: return
        check(row.childCount >= 0) { "旧目录记录缺少关联，请核对子文件后重新下载" }
        if (row.group != 0L && task(row.group)?.directoriesDone != true) start(row.group)
        else if (row.directoriesDone) {
            check(row.childCount == tasks.count { it.group == id }) { "部分子任务已移除，请核对目录后重新下载" }
            startChildren(id)
            persist()
        } else start(id)
    }

    fun remove(id:Long) = removeTasks(groupIds(id))
    private fun removeTasks(ids: Set<Long>) {
        if (ids.isEmpty()) return
        stop(ids)
        // 清空已成功的子记录不等于缺失。取消未完成的子项则保留缺口，不误报整组成功。
        val removed = tasks.filter { it.id in ids && it.group != 0L && it.status == DownloadManager.STATUS_SUCCESSFUL }
            .groupingBy { it.group }.eachCount()
        tasks = tasks.filterNot { it.id in ids }.map { row ->
            removed[row.id]?.let { row.copy(childCount = (row.childCount - it).coerceAtLeast(0)) } ?: row
        }
        persist()
        // 等写线程完全退出，只删除沙箱分片。
        scope.launch {
            for (id in ids) {
                val gate = taskLocks.getOrPut(id) { kotlinx.coroutines.sync.Mutex() }
                gate.withLock { withContext(Dispatchers.IO) { part(id).delete() } }
                taskLocks.remove(id, gate)
            }
        }
    }

    suspend fun pauseForSessionEnd() {
        val running = scope.coroutineContext[Job]!!.children.toList()
        val active = tasks.filter { DownloadPolicy.active(it.status) }.map { it.id }.toSet()
        stop(active)
        running.joinAll()
        if (active.isNotEmpty()) persist(required=true)
    }

    /** 仅用户主动退出时删除本账号沙箱断点。已导出的文件保留。 */
    suspend fun resetSession() {
        check(storageError.isBlank()) { storageError }
        val running = scope.coroutineContext[Job]!!.children.toList()
        running.forEach { it.cancel() }; calls.values.forEach { it.cancel() }
        jobs.clear(); calls.clear()
        running.joinAll()
        tasks = emptyList(); taskLocks.clear()
        withContext(Dispatchers.IO) { root.listFiles()?.forEach { file -> check(file.delete() || !file.exists()) { "下载暂存清理失败" } } }
        check(prefs.edit().clear().commit()) { "下载任务清理失败" }
    }
    fun clearFinished() = removeTasks(tasks.filter { it.status == DownloadManager.STATUS_SUCCESSFUL }.map { it.id }.toSet())
    private fun task(id:Long)=tasks.firstOrNull {it.id==id}
    private fun update(id:Long,block:(Task)->Task){tasks=tasks.map {if(it.id==id)block(it) else it}}
    private fun part(id:Long)=File(root,"${-id}.part")

    private suspend fun expandFolder(task:Task) {
        // 完整预扫描通过后再入队，页号、ID和层级循环均拒绝；不悄悄遗漏后面的文件。
        val nodes=mutableMapOf(task.file.id to task.file)
        val plan=FolderUploadPlanner.scan(FolderUploadPlanner.Node(task.file.id,task.path.first(),true)) {id->
            val entries=mutableListOf<PanFile>();var page=1;val pages=mutableSetOf<Int>()
            while(true){
                currentCoroutineContext().ensureActive();require(pages.add(page) && pages.size<=1000){"下载目录分页异常或过大"}
                val batch=AppGraph.files.list(id,page,com.cloud123.app.model.SortKey.NAME,true);entries+=batch.files
                require(entries.size<=20_000){"下载目录项目过多"};if(!batch.hasMore)break;page=batch.nextPage
            }
            entries.map {child->nodes[child.id]=child;FolderUploadPlanner.Node(child.id,child.name,child.isFolder)}
        }
        currentCoroutineContext().ensureActive()
        require(tasks.size+plan.files.size + plan.files.count { nodes.getValue(it.second).liveSize > 0 }<=10_000){"下载任务数量已达上限"}
        // 同一树中的非法本地字符消毒后若碰撞则停止，不把两个云目录误合并。
        val mapped=plan.folders.associateWith {path->path.map(DownloadProtocol::safeSegment)}
        require(mapped.values.toSet().size==mapped.size){"云端目录名转换后冲突，请先重命名后下载"}
        val paths=mutableSetOf<List<String>>()
        val newTasks=plan.files.flatMap {(path,id)->
            val file=nodes.getValue(id);val relative=mapped.getValue(path)+DownloadProtocol.safeSegment(file.name)
            require(paths.add(relative) && relative !in mapped.values){"云端文件名转换后冲突，请先重命名后下载"}
            val image=Task(-(++sequence),file,relative,System.currentTimeMillis(),destination=task.destination,group=task.id)
            if(file.liveSize>0) {
                val videoPath=relative.dropLast(1)+liveVideoName(file.name)
                require(paths.add(videoPath) && videoPath !in mapped.values) {"动态照片视频文件名与目录内容冲突，请先重命名后下载"}
                listOf(image,Task(-(++sequence),file,videoPath,System.currentTimeMillis(),total=file.liveSize,destination=PublicDownloads.DESTINATION,liveVideo=true,group=task.id))
            } else listOf(image)
        }
        val previous = tasks
        val destination = this.task(task.id)?.destination ?: return
        tasks += newTasks.map { it.copy(destination=destination, status=DownloadManager.STATUS_PAUSED) }
        update(task.id){it.copy(ready=true,directories=mapped.values.toList(),childCount=newTasks.size)}
        try { persist(required=true) } catch (error: Exception) { tasks = previous; throw error }
    }

    private suspend fun download(id:Long) {
        val initial=task(id) ?: return
        if (initial.pendingName.isNotBlank()) { reconcileExport(id); return }
        if(initial.ready && !part(id).isFile)update(id){it.copy(ready=false)}
        if(!initial.ready || !part(id).isFile) {
            if(!initial.liveVideo && initial.total==initial.file.size && initial.total>0 && part(id).length()==initial.total && downloadDigestAlgorithm(provider, initial.file.etag) != null) {
                verify(id);update(id){it.copy(ready=true,bytes=it.total)};persist(required=true);exportFile(id);return
            }
            var lastError:Exception?=null
            for(attempt in 0..3) {
                currentCoroutineContext().ensureActive()
                try {
                    val latest=task(id) ?: return
                    val urls=if(latest.liveVideo) listOf(AppGraph.files.livePhotoLink(latest.file.id))
                        else if (provider == com.cloud123.app.core.CloudProvider.BAIDU && attempt == 0) {
                            val path = com.cloud123.app.data.baidu.BaiduMappers.normalizeDirPath(latest.file.id)
                            listOf(com.cloud123.app.core.BaiduConfig.API_PCS_DOWNLOAD.toHttpUrl().newBuilder()
                                .addQueryParameter("method", "download")
                                .addQueryParameter("app_id", com.cloud123.app.core.BaiduConfig.APP_ID)
                                .addQueryParameter("path", path).build().toString())
                        }
                        else if (provider == com.cloud123.app.core.CloudProvider.PIKPAK) AppGraph.pikpakFiles.directOriginalDownloadUrls(latest.file)
                        else if(attempt==0 && MediaSourceRepository.isDirectMediaUrl(latest.file.downloadUrl))listOf(latest.file.downloadUrl)
                        else MediaSourceRepository.downloadCandidates(latest.file, provider)
                    require(urls.isNotEmpty()){ "下载信息未返回节点" }
                    for(url in urls) {
                        try {transfer(id,url);lastError=null;break} catch(e:CancellationException){throw e} catch(e:Exception){lastError=e}
                    }
                    if(lastError==null)break
                } catch(e:CancellationException){throw e} catch(e:AuthExpiredException){throw e} catch(e:Exception){lastError=e}
                if(attempt<3)delay(600L*(attempt+1))
            }
            lastError?.let {throw it}
            verify(id)
            update(id){it.copy(ready=true,speed=0)};persist(required=true)
        }
        exportFile(id)
    }
    private suspend fun transfer(id:Long,url:String)=withContext(Dispatchers.IO) {
        val source=withContext(Dispatchers.Main.immediate){task(id)} ?: return@withContext
        val file=part(id)
        // 仅有可靠源摘要时允许跨连接续传，否则重下而不拼接未知版本。
        val canResume=!source.liveVideo && source.total==source.file.size && downloadDigestAlgorithm(provider, source.file.etag) != null
        val offset=if(canResume)file.length().takeIf {it in 1 until source.total} ?: 0 else 0
        val request = Request.Builder().url(url).header("Accept-Encoding", "identity").apply {
            when (provider) {
                com.cloud123.app.core.CloudProvider.PAN115 -> {
                    com.cloud123.app.AppGraph.pan115Http.downloadHeaders().forEach { (k, v) -> header(k, v) }
                }
                com.cloud123.app.core.CloudProvider.BAIDU -> {
                    val web = url.startsWith(com.cloud123.app.core.BaiduConfig.API_PCS_DOWNLOAD + "?")
                    com.cloud123.app.AppGraph.baiduHttp.downloadHeaders(userAgentOverride = if (web) com.cloud123.app.core.BaiduConfig.USER_AGENT else null).forEach { (k, v) -> header(k, v) }
                }
                com.cloud123.app.core.CloudProvider.QUARK -> {
                    com.cloud123.app.AppGraph.quarkHttp.downloadHeaders().forEach { (k, v) ->
                        if (k.equals("Cookie", ignoreCase = true) && !com.cloud123.app.AppGraph.quarkHttp.isQuarkUrl(url)) return@forEach
                        header(k, v)
                    }
                }
                com.cloud123.app.core.CloudProvider.GUANGYA -> {
                    header("Referer", com.cloud123.app.core.GuangyaConfig.SHARE_REFERER)
                    header("User-Agent", DeviceIdentity.headers()["user-agent"].orEmpty())
                }
                com.cloud123.app.core.CloudProvider.PIKPAK -> {
                    header("User-Agent", DeviceIdentity.headers()["user-agent"].orEmpty())
                }
                com.cloud123.app.core.CloudProvider.CLOUD123 -> {
                    header("Referer", "https://www.123pan.com/")
                    header("User-Agent", DeviceIdentity.headers()["user-agent"].orEmpty())
                }
            }
        }
        if(offset>0)request.header("Range","bytes=$offset-")
        val call=client.newCall(request.build());calls[id]=call
        coroutineScope {
        val cancelWatch=launch(start=CoroutineStart.UNDISPATCHED) {
            try { awaitCancellation() } finally { call.cancel() }
        }
        try {
            call.execute().use {response->
                if(response.code !in listOf(200,206))throw IOException("下载失败（HTTP ${response.code}）")
                val body=response.body ?: throw IOException("下载响应为空")
                val spec=DownloadProtocol.validate(response.code,response.header("Content-Range"),body.contentLength(),response.header("Content-Encoding"),offset,source.total)
                var downloaded=if(spec.append)offset else 0L;var received=0L
                var sample=System.nanoTime();var previous=downloaded
                withContext(Dispatchers.Main.immediate){update(id){it.copy(bytes=downloaded,total=spec.total)}}
                java.io.FileOutputStream(file,spec.append).use {out->body.byteStream().use {input->
                    val buffer=ByteArray(64*1024)
                    while(true) {
                        currentCoroutineContext().ensureActive()
                        val n=input.read(buffer);if(n<0)break;if(n==0)continue
                        require((spec.total==0L || downloaded<=spec.total-n) && (spec.count==null || received<=spec.count-n)){"下载节点返回了多余数据"}
                        out.write(buffer,0,n);downloaded+=n;received+=n
                        val now=System.nanoTime()
                        if(now-sample>=300_000_000L){
                            val speed=((downloaded-previous)*1_000_000_000L/(now-sample)).coerceAtLeast(0);previous=downloaded;sample=now
                            val count=downloaded
                            withContext(Dispatchers.Main.immediate){update(id){it.copy(bytes=count,speed=speed)}}
                        }
                    }
                    require(spec.count==null || received==spec.count){"下载内容被截断，可重试续传"}
                    require(spec.total==0L || downloaded==spec.total){"下载内容长度不足"}
                    out.fd.sync()
                }}
                withContext(Dispatchers.Main.immediate){update(id){it.copy(bytes=downloaded,total=downloaded,speed=0)}}
            }
        } finally {calls.remove(id,call);cancelWatch.cancel()}
        }
    }
    private suspend fun verify(id:Long) {
        val source=task(id) ?: return
        withContext(Dispatchers.IO){
            require(part(id).isFile && source.total==part(id).length()){"下载文件长度校验失败"}
            if(!source.liveVideo && source.total==source.file.size && downloadDigestAlgorithm(provider, source.file.etag) != null) {
                val algorithm = checkNotNull(downloadDigestAlgorithm(provider, source.file.etag))
                val digest = MessageDigest.getInstance(algorithm)
                part(id).inputStream().use {input->val buffer=ByteArray(64*1024);while(true){currentCoroutineContext().ensureActive();val n=input.read(buffer);if(n<0)break;digest.update(buffer,0,n)}}
                val actual=digest.digest().joinToString(""){"%02x".format(it)}
                if(!actual.equals(source.file.etag,true)){part(id).delete();throw IOException("下载文件 $algorithm 校验失败，请重试")}
            }
        }
    }
    private fun destination(task:Task):Uri {
        require(task.destination.isNotBlank()) { "文件已下载，请在传输页选择保存目录后重试" }
        val root = DocumentFile.fromTreeUri(context,Uri.parse(task.destination))?.takeIf { it.isDirectory && it.canWrite() }
            ?: error("保存目录授权失效，请重新选择目录后重试")
        return root.uri
    }
    private suspend fun folder(root:Uri,path:List<String>,checkActive: () -> Unit):Uri {
        var current=root
        for(name in path) {
            checkActive()
            val rows=SafDocuments.children(context,current,checkActive)
            val matches=rows.filter { it.name == name }
            require(matches.size <= 1 && matches.all { it.directory }) { "目标位置存在同名文件或多个同名目录：$name" }
            current=matches.singleOrNull()?.uri ?: SafDocuments.create(context,current,name,true).also { created ->
                DownloadProtocol.requireNewOutput(rows.map { it.uri.toString() }.toSet(),created.toString())
            }
        }
        return current
    }
    private fun directDestination(task: Task): File {
        require(Uri.parse(task.destination).scheme == "file") { "直写保存目录无效" }
        val directory = File(Uri.parse(task.destination).path ?: error("直写保存目录无效")).canonicalFile
        require(directory.isDirectory && directory.canWrite()) { "保存目录不可写或已移动，请重新选择目录" }
        return directory
    }
    private fun directFolder(root: File, path: List<String>, checkActive: () -> Unit): File {
        val canonicalRoot = root.canonicalFile
        var current = canonicalRoot
        for (name in path) {
            checkActive()
            require(name == DownloadProtocol.safeSegment(name)) { "目标目录名称无效" }
            val parent = current.canonicalFile
            val child = File(parent, name)
            val canonicalChild = child.canonicalFile
            require(canonicalChild.path.startsWith(canonicalRoot.path + File.separator) && canonicalChild.parentFile == parent) { "目标目录超出保存目录" }
            require(child.isDirectory || child.mkdir()) { "无法创建保存目录：$name" }
            current = canonicalChild
        }
        return current
    }
    private fun directChildren(directory: File): List<File> =
        directory.listFiles()?.toList() ?: error("无法读取保存目录")
    private suspend fun exportDirectories(id:Long) = exportLock.withLock {
        val source=task(id) ?: return@withLock
        // Download/123云盘 子目录随文件导出自动创建，空目录不落盘。
        if (source.destination == PublicDownloads.DESTINATION) {
            update(id){it.copy(directoriesDone=true,saving=false,error="")}
            return@withLock
        }
        update(id){it.copy(saving=true)}
        withContext(Dispatchers.IO){
            val job=currentCoroutineContext()[Job]!!
            if (Uri.parse(source.destination).scheme == "file") {
                val root=directDestination(source)
                for(path in source.directories){job.ensureActive();directFolder(root,path){job.ensureActive()}}
            } else {
                val root=destination(source)
                for(path in source.directories){job.ensureActive();folder(root,path){job.ensureActive()}}
            }
        }
        update(id){it.copy(directoriesDone=true,saving=false,error="")}
    }
    private suspend fun exportFile(id: Long) = exportLock.withLock {
        val source = task(id) ?: return@withLock
        if (Uri.parse(source.destination).scheme == "file") {
            exportToDirectDirectory(id, source)
            return@withLock
        }
        if (source.destination == PublicDownloads.DESTINATION) {
            exportToPublicDownloads(id, source)
            return@withLock
        }
        try { verify(id) } catch (cancel: CancellationException) { throw cancel } catch (error: Exception) { update(id) { it.copy(ready=false) }; persist(); throw error }
        update(id) { it.copy(saving=true, speed=0) }
        val job = currentCoroutineContext()[Job]!!
        val temporaryName = "cloud123-${java.util.UUID.randomUUID()}.part"
        var temporary: Uri? = null
        var journaled = false
        try {
            val (dir, digest) = withContext(Dispatchers.IO) {
                val parent = folder(destination(source), source.path.dropLast(1)) { job.ensureActive() }
                val existing = SafDocuments.children(context, parent) { job.ensureActive() }
                require(existing.none { it.name == temporaryName }) { "临时文件名冲突，请重试" }
                job.ensureActive()
                val target = SafDocuments.create(context, parent, temporaryName, false)
                DownloadProtocol.requireNewOutput(existing.map { it.uri.toString() }.toSet(), target.toString())
                temporary = target
                val hash = MessageDigest.getInstance("SHA-256")
                var written = 0L
                context.contentResolver.openOutputStream(target, "wt")?.use { out ->
                    part(id).inputStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            job.ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            hash.update(buffer, 0, n)
                            written += n
                        }
                        out.flush()
                    }
                } ?: error("无法写入保存目录")
                require(written == source.total) { "导出文件长度不符，未发布" }
                parent to hash.digest().joinToString("") { "%02x".format(it) }
            }
            val target = checkNotNull(temporary)
            val name = withContext(Dispatchers.IO) {
                val current = SafDocuments.children(context, dir) { job.ensureActive() }
                require(current.any { it.uri == target && it.name == temporaryName && !it.directory }) { "保存目录不支持临时文件，请换目录" }
                DownloadProtocol.availableName(source.path.last(), current.map { it.name }.toSet())
            }
            job.ensureActive()
            // 先记录预定名称和内容指纹。改名成功但最终回执丢失时，重试只对账，绝不另存一份。
            update(id) { it.copy(output=target.toString(), tempName=temporaryName, pendingName=name, exportDigest=digest) }
            try { persist(required=true) } catch (failure: Exception) { update(id) { it.withoutJournal() }; throw failure }
            journaled = true
            publish(id, target, name)
        } finally {
            // 只删除刚刚由本次调用创建、确定尚未交给改名接口的临时文档。
            if (!journaled) temporary?.let { uri ->
                withContext(NonCancellable + Dispatchers.IO) {
                    runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
                }
            }
        }
    }

    private suspend fun exportToDirectDirectory(id: Long, source: Task) {
        try { verify(id) } catch (cancel: CancellationException) { throw cancel } catch (error: Exception) { update(id) { it.copy(ready=false) }; persist(); throw error }
        update(id) { it.copy(saving=true, speed=0) }
        val job = currentCoroutineContext()[Job]!!
        val temporaryName = "cloud123-${java.util.UUID.randomUUID()}.part"
        var temporary: File? = null
        var journaled = false
        try {
            val (directory, digest) = withContext(Dispatchers.IO) {
                val parent = directFolder(directDestination(source), source.path.dropLast(1)) { job.ensureActive() }
                require(directChildren(parent).none { it.name == temporaryName }) { "临时文件名冲突，请重试" }
                job.ensureActive()
                val target = File(parent, temporaryName)
                check(target.createNewFile()) { "无法在保存目录创建临时文件" }
                temporary = target
                val hash = MessageDigest.getInstance("SHA-256")
                var written = 0L
                java.io.FileOutputStream(target).use { out ->
                    part(id).inputStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            job.ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            hash.update(buffer, 0, n)
                            written += n
                        }
                        out.flush()
                        out.fd.sync()
                    }
                }
                require(written == source.total) { "导出文件长度不符，未发布" }
                parent to hash.digest().joinToString("") { "%02x".format(it) }
            }
            val target = checkNotNull(temporary)
            val name = withContext(Dispatchers.IO) {
                val current = directChildren(directory)
                require(current.any { it.canonicalFile == target.canonicalFile && it.name == temporaryName && it.isFile }) { "保存目录不支持临时文件，请换目录" }
                DownloadProtocol.availableName(source.path.last(), current.map { it.name }.toSet())
            }
            job.ensureActive()
            update(id) { it.copy(output=Uri.fromFile(target).toString(), tempName=temporaryName, pendingName=name, exportDigest=digest) }
            try { persist(required=true) } catch (failure: Exception) { update(id) { it.withoutJournal() }; throw failure }
            journaled = true
            publishDirect(id, target, name)
        } finally {
            if (!journaled) withContext(NonCancellable + Dispatchers.IO) { temporary?.delete() }
        }
    }

    private fun Task.withoutJournal() = copy(output="", tempName="", pendingName="", exportDigest="")

    /** 提交区只含改名与回执。取消若赶上改名完成，仍记录已保存，不再触发二次导出。 */
    private suspend fun publish(id: Long, temporary: Uri, name: String) {
        currentCoroutineContext().ensureActive()
        withContext(NonCancellable) {
            val uri = withContext(Dispatchers.IO) {
                DocumentsContract.renameDocument(context.contentResolver, temporary, name)
                    ?: error("保存目录无法改名，请核对目录后重试")
            }
            saved(id, uri)
        }
    }

    private suspend fun publishDirect(id: Long, temporary: File, name: String) {
        currentCoroutineContext().ensureActive()
        withContext(NonCancellable) {
            val uri = withContext(Dispatchers.IO) {
                val parent = temporary.parentFile ?: error("保存目录无效")
                val target = File(parent, name)
                require(target.canonicalFile.parentFile == parent.canonicalFile && !target.exists()) { "保存目录中已出现同名文件，未覆盖" }
                java.nio.file.Files.move(temporary.toPath(), target.toPath())
                Uri.fromFile(target)
            }
            saved(id, uri)
        }
    }

    private suspend fun saved(id: Long, uri: Uri) {
        update(id) { it.withoutJournal().copy(status=DownloadManager.STATUS_SUCCESSFUL, uri=uri.toString(), saving=false, error="") }
        try { persist(required=true) } catch (_: Exception) {
            update(id) { it.copy(error="已保存，任务记录写入失败，请核对保存目录") }
            return
        }
        withContext(Dispatchers.IO) { part(id).delete() }
    }

    /** 旧进程可能停在改名前或改名后。不仅比文件名，还核对完整内容。 */
    private suspend fun reconcileExport(id: Long) = exportLock.withLock {
        val row = task(id) ?: return@withLock
        if (row.destination == PublicDownloads.DESTINATION) {
            reconcilePublicExport(id, row)
            return@withLock
        }
        if (Uri.parse(row.destination).scheme == "file") {
            reconcileDirectExport(id, row)
            return@withLock
        }
        update(id) { it.copy(saving=true) }
        val job = currentCoroutineContext()[Job]!!
        val (matched, action) = withContext(Dispatchers.IO) {
            val dir = folder(destination(row), row.path.dropLast(1)) { job.ensureActive() }
            val items = SafDocuments.children(context, dir) { job.ensureActive() }
            val temporary = items.singleOrNull { !it.directory && it.name == row.tempName && it.uri.toString() == row.output }
            val finals = items.filter { it.name == row.pendingName }
            val candidate = temporary ?: finals.singleOrNull()?.takeUnless { it.directory }
                ?: error("上次保存结果无法确认，请核对保存目录，未重复导出")
            val recovery = context.contentResolver.openInputStream(candidate.uri)?.use { input ->
                DownloadPolicy.recoverExport(temporary != null, finals.isNotEmpty(), row.total, row.exportDigest, input) {
                    job.ensureActive()
                }
            } ?: error("无法核对上次保存结果，未重复导出")
            candidate.uri to recovery
        }
        job.ensureActive()
        when (action) {
            DownloadPolicy.ExportRecovery.PUBLISH_TEMP -> publish(id, matched, row.pendingName)
            DownloadPolicy.ExportRecovery.RECORD_SAVED -> saved(id, matched)
        }
    }

    private suspend fun reconcileDirectExport(id: Long, row: Task) {
        update(id) { it.copy(saving=true) }
        val job = currentCoroutineContext()[Job]!!
        val (matched, action) = withContext(Dispatchers.IO) {
            val directory = directFolder(directDestination(row), row.path.dropLast(1)) { job.ensureActive() }
            val items = directChildren(directory)
            val temporary = items.singleOrNull {
                it.isFile && it.name == row.tempName && Uri.fromFile(it).toString() == row.output
            }
            val finals = items.filter { it.name == row.pendingName }
            val candidate = temporary ?: finals.singleOrNull()?.takeIf { it.isFile }
                ?: error("上次保存结果无法确认，请核对保存目录，未重复导出")
            val recovery = candidate.inputStream().use { input ->
                DownloadPolicy.recoverExport(temporary != null, finals.isNotEmpty(), row.total, row.exportDigest, input) {
                    job.ensureActive()
                }
            }
            candidate to recovery
        }
        job.ensureActive()
        when (action) {
            DownloadPolicy.ExportRecovery.PUBLISH_TEMP -> publishDirect(id, matched, row.pendingName)
            DownloadPolicy.ExportRecovery.RECORD_SAVED -> saved(id, Uri.fromFile(matched))
        }
    }

    /** 导出到 Download/123云盘：先建 pending 条目并记账，写完发布；崩溃后按指纹对账，不重复导出。 */
    private suspend fun exportToPublicDownloads(id: Long, source: Task) {
        try { verify(id) } catch (cancel: CancellationException) { throw cancel } catch (error: Exception) { update(id) { it.copy(ready=false) }; persist(); throw error }
        update(id) { it.copy(saving=true, speed=0) }
        val job = currentCoroutineContext()[Job]!!
        val digest = withContext(Dispatchers.IO) {
            val hash = MessageDigest.getInstance("SHA-256")
            part(id).inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) { job.ensureActive(); val n = input.read(buffer); if (n < 0) break; hash.update(buffer, 0, n) }
            }
            hash.digest().joinToString("") { "%02x".format(it) }
        }
        val (uri, actualName) = withContext(Dispatchers.IO) {
            PublicDownloads.createPending(context, source.path.dropLast(1), source.path.last())
        }
        var journaled = false
        try {
            update(id) { it.copy(destination=PublicDownloads.DESTINATION, output=uri.toString(), tempName="", pendingName=actualName, exportDigest=digest) }
            try { persist(required=true) } catch (failure: Exception) { update(id) { it.withoutJournal() }; throw failure }
            journaled = true
            withContext(Dispatchers.IO) { PublicDownloads.writePending(context, uri, part(id)) { job.ensureActive() } }
            job.ensureActive()
            withContext(NonCancellable + Dispatchers.IO) { PublicDownloads.publish(context, uri) }
            saved(id, uri)
        } catch (error: Exception) {
            if (!journaled) withContext(NonCancellable + Dispatchers.IO) { PublicDownloads.delete(context, uri) }
            throw error
        }
    }

    private suspend fun reconcilePublicExport(id: Long, row: Task) {
        update(id) { it.copy(saving=true) }
        val job = currentCoroutineContext()[Job]!!
        val uri = Uri.parse(row.output)
        val matched = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    DownloadPolicy.recoverExport(true, false, row.total, row.exportDigest, input) { job.ensureActive() }
                }
            }.getOrNull() != null
        }
        if (matched) {
            withContext(NonCancellable + Dispatchers.IO) { PublicDownloads.publish(context, uri) }
            saved(id, uri)
        } else {
            // pending 条目不完整：删掉后从沙箱分片重新导出，不产生重复文件。
            withContext(NonCancellable + Dispatchers.IO) { PublicDownloads.delete(context, uri) }
            update(id) { it.withoutJournal() }
            persist(required=true)
            val source = task(id) ?: return
            exportToPublicDownloads(id, source)
        }
    }

    private fun panJson(f:PanFile)=JSONObject().put("id",f.id).put("name",f.name).put("folder",f.isFolder).put("size",f.size).put("downloadSize",f.downloadSize).put("parent",f.parentId).put("etag",f.etag).put("s3",f.s3KeyFlag).put("liveSize",f.liveSize)
    private fun pan(row:JSONObject)=PanFile(row.getString("id"),row.getString("name"),row.optBoolean("folder"),row.getLong("size"),row.optLong("downloadSize"),0,0,false,row.optString("parent"),row.optString("etag"),row.optString("s3"),"","",0,row.optLong("liveSize"),"")
    private fun persist(required: Boolean = false) {
        if (storageError.isNotBlank()) { if (required) error(storageError); return }
        refreshFolders()
        try {
            val rows = JSONArray()
            for (t in tasks) rows.put(JSONObject()
                .put("id",t.id).put("file",panJson(t.file)).put("path",JSONArray(t.path)).put("at",t.createdAt)
                .put("status",t.status).put("bytes",t.bytes).put("total",t.total).put("error",t.error)
                .put("uri",t.uri).put("ready",t.ready).put("liveVideo",t.liveVideo).put("destination",t.destination)
                .put("output",t.output).put("dirs",JSONArray(t.directories.map { JSONArray(it) }))
                .put("group", t.group).put("childCount", t.childCount).put("directoriesDone", t.directoriesDone)
                .put("pendingName",t.pendingName).put("tempName",t.tempName).put("exportDigest",t.exportDigest))
            val raw = rows.toString()
            require(raw.toByteArray(Charsets.UTF_8).size <= 32*1024*1024) { "下载记录超过32MiB，已停止保存，请分批处理" }
            check(prefs.edit().putLong("sequence",sequence).putString("tasks",raw).commit()) { "下载任务保存失败，请检查设备存储" }
        } catch (error: Exception) {
            if (required) throw error
            tasks = tasks.map { if (it.status == DownloadManager.STATUS_SUCCESSFUL) it else it.copy(error="下载记录未保存，请检查设备存储") }
        }
    }
    private fun restore(){
        try {
            sequence=prefs.getLong("sequence",sequence).also { require(it in 0 until Long.MAX_VALUE) { "下载任务序号无效" } }
            val rows=TransferQueueJson.rows(prefs.getString("tasks","[]") ?: error("下载队列格式无效"))
            fun path(a:JSONArray):List<String>{require(a.length() in 1..33);return (0 until a.length()).map {a.getString(it).also {n->require(n==DownloadProtocol.safeSegment(n))}}}
            var restoredSequence = sequence
            val restored = rows.map { t ->
                val id=TransferQueueJson.long(t,"id");require(id<0 && id!=Long.MIN_VALUE);restoredSequence=maxOf(restoredSequence,-id)
                val dirs=t.optJSONArray("dirs") ?: JSONArray();require(dirs.length()<=10_000)
                val file=pan(t.getJSONObject("file"))
                val provider = com.cloud123.app.core.AccountStorage.provider
                require(com.cloud123.app.core.validCloudFileId(file.id, provider) && file.size>=0 && file.downloadSize>=0 && file.liveSize>=0) { "下载文件信息无效" }
                val status=t.getInt("status");require(status in setOf(DownloadManager.STATUS_PENDING,DownloadManager.STATUS_RUNNING,DownloadManager.STATUS_PAUSED,DownloadManager.STATUS_SUCCESSFUL,DownloadManager.STATUS_FAILED))
                val bytes=t.optLong("bytes");val total=t.optLong("total");require(bytes>=0 && total>=0) { "下载进度无效" }
                Task(id,file,path(t.getJSONArray("path")),t.optLong("at"),
                    if(status in setOf(DownloadManager.STATUS_SUCCESSFUL,DownloadManager.STATUS_FAILED))status else DownloadManager.STATUS_PAUSED,
                    bytes,total,error=t.optString("error"),uri=t.optString("uri"),ready=t.optBoolean("ready"),
                    destination=t.optString("destination"),output=t.optString("output"),directories=(0 until dirs.length()).map {path(dirs.getJSONArray(it))},liveVideo=t.optBoolean("liveVideo"),
                    group=t.optLong("group"), childCount=t.optInt("childCount"), directoriesDone=t.optBoolean("directoriesDone"),
                    pendingName=t.optString("pendingName"), tempName=t.optString("tempName"), exportDigest=t.optString("exportDigest"))
                    .let { row ->
                        // 旧版已展开的目录没有可靠的子项归属，不能推断整组成功。
                        if (row.file.isFolder && row.ready && !t.has("childCount")) row.copy(status=DownloadManager.STATUS_PAUSED,
                            childCount=-1, error="旧目录记录缺少子项关联，请核对子文件后重新下载") else row
                    }
            }
            val byId = restored.associateBy { it.id }
            for (row in restored) {
                require(row.childCount in -1..10_000 && (!row.directoriesDone || row.file.isFolder && row.ready))
                if (row.group != 0L) {
                    val owner = byId[row.group]
                    require(!row.file.isFolder && owner != null && owner.file.isFolder && owner.ready && row.path.first() == owner.path.first())
                }
                if (row.pendingName.isNotEmpty()) {
                    require(!row.file.isFolder && row.ready && row.output.isNotBlank() && row.exportDigest.matches(Regex("[a-f0-9]{64}")))
                    require(row.destination == PublicDownloads.DESTINATION || row.tempName.matches(Regex("cloud123-[a-f0-9-]{36}[.]part")))
                    require(row.pendingName.isNotBlank() && row.pendingName.none { it == '/' || it == '\\' || it.isISOControl() })
                }
            }
            sequence=restoredSequence
            // 未开始导出的旧任务统一改到默认目录，不再要求选保存目录。
            tasks=restored.map { row ->
                if (row.status != DownloadManager.STATUS_SUCCESSFUL && row.pendingName.isBlank() && row.destination.isBlank())
                    row.copy(destination=PublicDownloads.DESTINATION) else row
            }
            refreshFolders()
        } catch (error: Exception) {
            storageError="下载记录读取失败，原记录和暂存已保留，未开启新下载：${error.message}"
        }
    }
}
