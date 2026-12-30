package com.cloud123.app.data

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AppConfig
import com.cloud123.app.data.remote.OpenApiClient
import com.cloud123.app.model.FilePage
import com.cloud123.app.model.FileTypeFilter
import com.cloud123.app.model.PanFile
import com.cloud123.app.model.SortKey
import com.cloud123.app.model.isSystemFolder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.longOrNull
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.ensureActive

/** 文件接口：沿用鸿蒙参考请求字段，附加ID、分页和写前状态校验；真实服务端行为待验收。 */
data class FolderStats(val size: Long, val files: Long, val dirs: Long)

class FileApi(private val client: OpenApiClient) : CloudFileBackend {
    override suspend fun livePhotoLink(fileId: String): String {
        numericId(fileId)
        val data = client.get("/restful/goapi/v1/file/preview", mapOf("fileID" to fileId))
            ?: throw ApiException("动态照片预览未返回数据")
        return data.stringAny("LiveLink", "liveLink").takeIf { MediaSourceRepository.isDirectMediaUrl(it) }
            ?: throw ApiException("动态照片未返回有效的视频地址")
    }


    override suspend fun list(
        parentId: String,
        page: Int,
        sortKey: SortKey,
        ascending: Boolean,
        filter: FileTypeFilter?,
        keyword: String,
    ): FilePage {
        val limit = if (keyword.isEmpty()) FolderBrowser.LIMIT else 200
        val data = requestList(parentId, page, sortKey, ascending, filter, keyword, limit)
        val rows = FileResponse.rows(data)
        val files = rows.map(::toPanFile)
        val hasMore = FileResponse.hasMore(data, rows.size, limit)
        return FilePage(files = files, hasMore = hasMore, nextPage = if (hasMore) page + 1 else 1)
    }

    /** 全量分页读取目录；不把达到上限当成空目录。 */
    override suspend fun listAll(parentId: String, maxPages: Int, maxEntries: Int): List<PanFile> {
        require(maxPages in 1..1000 && maxEntries in 1..20_000)
        val output = mutableListOf<PanFile>()
        val ids = mutableSetOf<String>()
        var page = 1
        while (true) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            require(page <= maxPages) { "目录分页达到上限，未完成读取" }
            val batch = list(parentId, page)
            for (file in batch.files) {
                require(file.id.isNotBlank() && ids.add(file.id)) { "目录分页出现重复文件，请刷新后重试" }
                output += file
                require(output.size <= maxEntries) { "目录项目超过支持上限，未完成读取" }
            }
            if (!batch.hasMore) return output
            require(batch.files.isNotEmpty()) { "目录分页为空但仍有后续页" }
            page = batch.nextPage
        }
    }

    /** fileTypes[] 有跨层结果，按普通目录列表翻页，在本地只取直属子文件夹。 */
    override suspend fun browseFolders(parentId: String, page: Int): FolderBrowser.Page {
        val data = requestList(parentId, page, SortKey.NAME, true, null, "", FolderBrowser.LIMIT)
        return FolderBrowser.parse(parentId, data)
    }

    private suspend fun requestList(
        parentId: String, page: Int, sortKey: SortKey, ascending: Boolean,
        filter: FileTypeFilter?, keyword: String, limit: Int,
    ): JsonObject {
        val query = linkedMapOf(
            "driveId" to "0",
            "limit" to limit.toString(),
            "next" to "0",
            "orderBy" to sortKey.orderBy,
            "orderDirection" to if (ascending) "asc" else "desc",
            "parentFileId" to parentId,
            "trashed" to "false",
        )
        if (keyword.isNotEmpty()) {
            // 搜索键为小写 page / searchData，单页 200，和安卓 pan_search 同口径
            query["page"] = page.toString()
            query["searchData"] = keyword
        } else {
            query["Page"] = page.toString()
            query["event"] = "homeListFile"
            query["operateType"] = "4"
        }
        if (filter != null) {
            query["fileTypes[]"] = filter.value.toString()
        }

        require(parentId.toLongOrNull()?.let { it >= 0 } == true && page in 1..1000) { "目录或分页参数无效" }
        return client.get("/file/list/new", query) ?: throw ApiException("123 接口未返回数据")
    }

    /** 创建文件夹，返回新目录 id。body 与鸿蒙 mkdir 逐字一致（etag 空串必带）。 */
    override suspend fun mkdir(parentId: String, name: String): String {
        val data = client.post("/file/upload_request", mkdirBody(parentId, name))
            ?: throw ApiException("创建文件夹失败：接口未返回数据")
        val info = data["Info"] as? JsonObject ?: data["info"] as? JsonObject
        val dirId = info?.longAny("FileId", "FileID", "fileId")
            ?: data.longAny("fileID", "fileId")
        if (dirId <= 0) throw ApiException("创建文件夹失败：$name")
        return dirId.toString()
    }


    /**
     * 批量复制（异步）：POST /restful/goapi/v1/file/copy/async。
     * 必须带 etag；mode=2 为同步完成，否则轮询 copy/task 到终态。
     */
    override suspend fun copyBatch(files: List<PanFile>, targetParentId: String) {
        if (files.isEmpty()) return
        requireIds(files.map { it.id })
        require(targetParentId.toLongOrNull()?.let { it >= 0 } == true && files.all {
            it.id.toLongOrNull()?.let { id -> id > 0 } == true && it.parentId.toLongOrNull()?.let { id -> id >= 0 } == true && it.size >= 0
        }) { "复制文件或目标目录信息无效，请刷新后重试" }
        val missing = files.count { it.etag.isEmpty() }
        if (missing > 0) throw ApiException("有 $missing 个文件缺少校验信息（etag），请刷新列表后重试")
        val body = buildJsonObject {
            put("fileList", buildJsonArray {
                files.forEach { file ->
                    add(buildJsonObject {
                        put("fileId", numericId(file.id))
                        put("size", file.size)
                        put("etag", file.etag)
                        put("type", if (file.isFolder) 1 else 0)
                        put("parentFileId", numericId(file.parentId, rootAllowed = true))
                        put("fileName", file.name)
                    })
                }
            })
            put("targetFileId", numericId(targetParentId, rootAllowed = true))
        }
        val auth = com.cloud123.app.AppGraph.auth
        val token = auth.requireToken()
        // 默认安卓口径；备份开关开时文件复制切回网页 profile。
        val copyClient = if (AppConfig.USE_WEB_API_BACKUP) com.cloud123.app.AppGraph.webApi else client
        CopyTask.run(body, object : CopyTask.Gateway {
            override suspend fun submit(body: JsonObject): JsonObject? {
                auth.ensureCurrent(token)
                return copyClient.post("/restful/goapi/v1/file/copy/async", body).also { auth.ensureCurrent(token) }
            }
            override suspend fun status(id: String): JsonObject? {
                auth.ensureCurrent(token)
                return copyClient.get("/restful/goapi/v1/file/copy/task", mapOf("taskId" to id)).also { auth.ensureCurrent(token) }
            }
        })
    }

    override suspend fun rename(fileId: String, name: String) {
        client.post("/file/rename", renameBody(fileId, name))
    }

    /** 移入回收站；服务端把 0/1/200 都视为成功。 */
    override suspend fun trash(fileId: String) = trash(listOf(fileId))

    override suspend fun trash(fileIds: List<String>) {
        if (fileIds.isEmpty()) return
        val envelope = client.postEnvelope("/file/trash", trashBody(fileIds))
        if (envelope.code !in SUCCESS_CODES) {
            throw ApiException(envelope.message.ifEmpty { "123 接口错误（${envelope.code}）" }, envelope.code)
        }
    }

    /** 批量移动到目标目录：POST /file/mod_pid。 */
    override suspend fun move(fileIds: List<String>, targetParentId: String) {
        if (fileIds.isEmpty()) return
        require(fileIds.size <= 2000 && fileIds.distinct().size == fileIds.size &&
            fileIds.all { it.toLongOrNull()?.let { id -> id > 0 } == true } && targetParentId.toLongOrNull()?.let { it >= 0 } == true) { "移动文件或目录ID无效、重复或超过2000项" }
        val auth = com.cloud123.app.AppGraph.auth
        val token = auth.requireToken()
        // 详情接口每33项一批，缺失/回收站项都停止；祖先事实仅在本次预检复用。
        val sources = filesByIds(fileIds)
        require(sources.size == fileIds.size) { "部分文件不存在或已进入回收站，请刷新后重试" }
        val ancestors = mutableMapOf<String, PanFile>()
        for (file in sources) {
            if (file.isFolder && file.parentId != targetParentId) FolderMoveGuard.check(file.id, targetParentId) { id ->
                ancestors[id] ?: info(id)?.also { ancestors[id] = it }
            }
            auth.ensureCurrent(token)
        }
        auth.ensureCurrent(token)
        client.post("/file/mod_pid", moveBody(fileIds, targetParentId))
    }

    /** 回收站列表：trashed=true + event=recycleListFile，单页 100。 */
    override suspend fun trashList(page: Int): FilePage {
        require(page in 1..1000) { "回收站分页参数无效" }
        val query = linkedMapOf(
            "driveId" to "0",
            "limit" to "100",
            "next" to "0",
            "orderBy" to "update_time",
            "orderDirection" to "desc",
            "parentFileId" to "0",
            "trashed" to "true",
            "Page" to page.toString(),
            "event" to "recycleListFile",
            "operateType" to "4",
        )
        val data = client.get("/file/list/new", query) ?: throw ApiException("回收站接口未返回数据")
        val files = FileResponse.rows(data).map { toPanFile(it, inTrashList = true) }
        val hasMore = FileResponse.hasMore(data, files.size, 100)
        return FilePage(files, hasMore, if (hasMore) page + 1 else 1)
    }

    override suspend fun restore(fileIds: List<String>) {
        if (fileIds.isEmpty()) return
        val envelope = client.postEnvelope("/file/trash", restoreBody(fileIds))
        if (envelope.code !in SUCCESS_CODES) {
            throw ApiException(envelope.message.ifEmpty { "还原失败（${envelope.code}）" }, envelope.code)
        }
    }

    override suspend fun deleteForever(fileIds: List<String>, vCode: String) {
        if (fileIds.isEmpty()) return
        val envelope = client.postEnvelope("/file/delete", deleteForeverBody(fileIds, vCode))
        if (envelope.code !in SUCCESS_CODES) {
            throw ApiException(envelope.message.ifEmpty { "删除失败（${envelope.code}）" }, envelope.code)
        }
    }

    override suspend fun clearTrash(vCode: String) {
        val body = buildJsonObject { if (vCode.isNotEmpty()) put("vCode", vCode) }
        val envelope = client.postEnvelope("/file/trash_delete_all", body)
        if (envelope.code !in CLEAR_SUCCESS_CODES) {
            throw ApiException(envelope.message.ifEmpty { "清空失败（${envelope.code}）" }, envelope.code)
        }
    }

    /** 批量详情：/file/info（33 个以上会静默截断，调用方需自行分批）。 */
    override suspend fun info(fileId: String): PanFile? {
        val data = client.post("/file/info", infoBody(listOf(fileId)))
            ?: throw ApiException("文件详情未返回数据，不能确认文件是否已删除")
        val files = FileResponse.rows(data).map(::toPanFile)
        require(files.all { it.id == fileId }) { "文件详情返回未请求的ID，未确认状态" }
        return files.singleOrNull()
    }

    /** 按 fileId 批量取元数据，每批 33 个，跳过回收站条目；返回顺序与入参一致。 */
    override suspend fun filesByIds(fileIds: List<String>): List<PanFile> {
        if (fileIds.isEmpty()) return emptyList()
        require(fileIds.size <= 20_000 && fileIds.all { it.toLongOrNull()?.let { id -> id > 0 } == true }) { "批量详情文件ID无效或超过20000项" }
        val auth = com.cloud123.app.AppGraph.auth
        val token = auth.requireToken()
        val byId = mutableMapOf<String, PanFile>()
        for (batch in fileIds.distinct().chunked(33)) {
            auth.ensureCurrent(token)
            val data = client.post("/file/info", infoBody(batch)) ?: throw ApiException("批量文件详情未返回数据，请刷新后重试")
            auth.ensureCurrent(token)
            val rows = FileResponse.rows(data)
            for (dto in rows) {
                val file = toPanFile(dto)
                require(file.id in batch) { "批量详情返回未请求的文件ID，请刷新后重试" }
                if (file.id.isEmpty() || file.trashed) continue
                byId[file.id] = file
            }
        }
        return fileIds.mapNotNull { byId[it] }
    }

    /** 直链空间：文件夹启用 / 关闭。 */
    override suspend fun enableDirectLink(fileId: String) {
        client.post("/cdn-link/enable", directLinkBody(fileId))
    }

    override suspend fun disableDirectLink(fileId: String) {
        client.post("/cdn-link/disable", directLinkBody(fileId))
    }

    /** 文件短链：cdnLink/links 返回 url，未启用时带 reason。 */
    override suspend fun shortDirectLink(fileId: String): String {
        numericId(fileId)
        val data = client.post(
            "/restful/goapi/v1/cdnLink/links",
            buildJsonObject {
                put("fileIds", buildJsonArray { add(JsonPrimitive(numericId(fileId))) })
                put("linkType", 1)
            },
        ) ?: throw ApiException("短链接口未返回数据")
        val list = data["list"] as? JsonArray ?: throw ApiException("短链接口未返回目标文件")
        val item = list.mapNotNull { it as? JsonObject }
            .firstOrNull { (it["fileId"]?.jsonPrimitive?.contentOrNull ?: "") == fileId }
            ?: throw ApiException("短链接口未返回目标文件")
        val url = item["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
        if (url.isEmpty()) {
            throw ApiException(item["reason"]?.jsonPrimitive?.contentOrNull?.ifEmpty { null } ?: "短链接口未返回地址")
        }
        return url
    }

    /**
     * 文件夹递归大小：默认 Android 原生 `/file/details` 建任务（备份开关开时走网页 profile），大目录按 taskId 订阅 SSE，
     * 收到 completed 的 totalSize 即返回；与鸿蒙 folderTotalSize 同一条链路。
     */
    override suspend fun folderStats(fileId: String): FolderStats {
        numericId(fileId)
        return folderStatsFromNative(fileId)
    }

    override suspend fun directDownloadUrls(file: PanFile): List<String> =
        MediaSourceRepository.downloadCandidates123(file)

    private suspend fun folderStatsFromNative(fileId: String): FolderStats {
        val numericId = numericId(fileId)
        val auth = com.cloud123.app.AppGraph.auth
        val token = auth.requireToken()
        val initClient = if (AppConfig.USE_WEB_API_BACKUP) com.cloud123.app.AppGraph.webApi else client
        val init = initClient.post(
            "/restful/goapi/v1/file/details",
            buildJsonObject { put("file_ids", buildJsonArray { add(JsonPrimitive(numericId)) }) },
        ) ?: throw ApiException("文件夹统计未返回数据")
        auth.ensureCurrent(token)
        if (init.boolAny("completed")) {
            return FolderStats(
                size = init.longAny("totalSize", "TotalSize"),
                files = init.longAny("fileNum", "FileNum", "totalFileNum", "TotalFileNum"),
                dirs = init.longAny("dirNum", "DirNum", "totalDirNum", "TotalDirNum"),
            )
        }
        val taskId = init.stringAny("taskId", "TaskId")
        if (taskId.isEmpty()) throw ApiException("文件夹统计任务创建失败")
        var stats: FolderStats? = null
        withTimeout(45_000) {
            auth.ensureCurrent(token)
            val sseClient = if (AppConfig.USE_WEB_API_BACKUP) com.cloud123.app.AppGraph.webDetail else client
            sseClient.streamSse(
                "/restful/goapi/v1/file/detail/query",
                mapOf("taskId" to taskId),
            ) { raw ->
                auth.ensureCurrent(token)
                val root = runCatching {
                    kotlinx.serialization.json.Json.parseToJsonElement(raw) as? JsonObject
                }.getOrNull()
                val data = (root?.get("data") as? JsonObject) ?: root
                if (data != null && data.boolAny("completed")) {
                    stats = FolderStats(
                        size = data.longAny("totalSize", "TotalSize"),
                        files = data.longAny("fileNum", "FileNum", "totalFileNum", "TotalFileNum"),
                        dirs = data.longAny("dirNum", "DirNum", "totalDirNum", "TotalDirNum"),
                    )
                    false
                } else {
                    true
                }
            }
        }
        return stats ?: throw ApiException("文件夹统计未完成")
    }

    companion object {
        private fun numericId(value: String, rootAllowed: Boolean = false): Long =
            value.toLongOrNull()?.takeIf { (it > 0 || rootAllowed && it == 0L) && value == it.toString() }
                ?: throw IllegalArgumentException("文件或目录ID无效，请刷新后重试")
        private fun requireIds(ids: List<String>, maximum: Int = 2000) {
            require(ids.size in 1..maximum && ids.distinct().size == ids.size) { "文件数量无效、重复或超过单批上限" }
            ids.forEach { numericId(it) }
        }
        private val SUCCESS_CODES = setOf(0, 1, 200)
        private val CLEAR_SUCCESS_CODES = setOf(0, 200, 7301)
        const val CODE_NEED_VERIFY = 11000
        const val CODE_VERIFY_REJECTED = 5002

        /** 与鸿蒙 `mkdir` 的 body 一致：etag 空串必带，NotReuse=true。 */
        internal fun directLinkBody(fileId: String): JsonObject = buildJsonObject {
            put("fileID", numericId(fileId))
        }

        internal fun mkdirBody(parentId: String, name: String): JsonObject = buildJsonObject {
            com.cloud123.app.core.OrganizeNaming.requireOutput(name)
            put("fileName", name)
            put("parentFileId", numericId(parentId, rootAllowed = true))
            put("driveId", 0)
            put("etag", "")
            put("size", 0)
            put("type", 1)
            put("duplicate", 1)
            put("NotReuse", true)
        }

        internal fun renameBody(fileId: String, name: String): JsonObject = buildJsonObject {
            com.cloud123.app.core.OrganizeNaming.requireOutput(name)
            put("fileId", numericId(fileId))
            put("fileName", name)
            put("driveId", 0)
        }

        internal fun trashBody(fileIds: List<String>): JsonObject = buildJsonObject {
            requireIds(fileIds)
            put(
                "fileTrashInfoList",
                buildJsonArray {
                    fileIds.forEach { id ->
                        add(buildJsonObject { put("fileId", numericId(id)) })
                    }
                },
            )
            put("driveId", 0)
            put("event", "intoRecycle")
            put("operation", true)
            put("operatePlace", 1)
            put("RequestSource", JsonNull)
        }

        internal fun moveBody(fileIds: List<String>, targetParentId: String): JsonObject = buildJsonObject {
            requireIds(fileIds)
            put(
                "fileIdList",
                buildJsonArray {
                    fileIds.forEach { id ->
                        add(buildJsonObject { put("FileId", numericId(id)) })
                    }
                },
            )
            numericId(targetParentId, rootAllowed = true)
            put("parentFileId", targetParentId)
            put("operatePlace", 1)
            put("event", "fileMove")
            put("RequestSource", JsonNull)
        }

        internal fun restoreBody(fileIds: List<String>): JsonObject = buildJsonObject {
            requireIds(fileIds)
            put(
                "fileTrashInfoList",
                buildJsonArray {
                    fileIds.forEach { id ->
                        add(buildJsonObject { put("fileId", numericId(id)) })
                    }
                },
            )
            put("driveId", 0)
            put("event", "recycleRestore")
            put("operation", false)
            put("operatePlace", 1)
            put("RequestSource", JsonNull)
        }

        internal fun deleteForeverBody(fileIds: List<String>, vCode: String = ""): JsonObject = buildJsonObject {
            requireIds(fileIds)
            if (vCode.isNotEmpty()) put("vCode", vCode)
            put(
                "fileIdList",
                buildJsonArray {
                    fileIds.forEach { id ->
                        add(buildJsonObject { put("fileId", numericId(id)) })
                    }
                },
            )
            put("operatePlace", 1)
            put("event", "recycleDelete")
            put("RequestSource", JsonNull)
        }

        internal fun infoBody(fileIds: List<String>): JsonObject = buildJsonObject {
            requireIds(fileIds, 33)
            put(
                "fileIdList",
                buildJsonArray {
                    fileIds.forEach { fileId ->
                        add(buildJsonObject { put("fileId", numericId(fileId)) })
                    }
                },
            )
        }
    }
}

internal fun toPanFile(dto: JsonObject, inTrashList: Boolean = false): PanFile {
    val name = FileResponse.name(dto)
    val isFolder = FileResponse.integer(dto, "Type", "type") == 1L
    val size = dto.longAny("Size")
    val baseSize = dto.longAny("BaseSize")
    val updated = parseDateTime(dto.stringAny("UpdateAt"))
    val created = parseDateTime(dto.stringAny("CreateAt"))
    val trashState = FileResponse.trashState(dto)
    // 123 回收站列表实测会返回 Trashed=false 但带真实 TrashedAt；仅在回收站接口保留该时间并标记 trashed=true，
    // 避免影响普通目录中已还原文件残留 TrashAt 的防误判逻辑。
    val trashed = if (inTrashList) true else trashState.trashed
    val trashedAt = if (inTrashList) {
        parseDateTime(dto.stringAny("TrashedAt")).takeIf { it > 0L }
            ?: parseDateTime(dto.stringAny("TrashAt")).takeIf { it > 0L }
            ?: updated.takeIf { it > 0L }
            ?: created
    } else {
        trashState.trashedAt
    }
    return PanFile(
        id = FileResponse.integer(dto, "FileId", "FileID", "fileId").toString(),
        name = name,
        isFolder = isFolder,
        size = size,
        downloadSize = if (baseSize > 0) baseSize else size,
        modifiedAt = if (updated > 0) updated else created,
        createdAt = if (created > 0) created else updated,
        isSystem = isFolder && isSystemFolder(name),
        parentId = FileResponse.integer(dto, "ParentFileId", "parentFileId").toString(),
        etag = dto.stringAny("Etag"),
        s3KeyFlag = dto.stringAny("S3KeyFlag", "s3keyFlag"),
        downloadUrl = dto.stringAny("DownloadUrl"),
        thumbnail = dto.stringAny("Thumbnail"),
        directLink = dto.intAny("DirectLink"),
        liveSize = dto.longAny("LiveSize"),
        liveLink = dto.stringAny("LiveLink"),
        trashedAt = trashedAt,
        trashed = trashed,
    )
}
