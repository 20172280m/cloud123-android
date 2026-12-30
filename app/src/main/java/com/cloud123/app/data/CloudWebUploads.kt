package com.cloud123.app.data

import com.cloud123.app.AppGraph
import com.cloud123.app.core.*
import com.cloud123.app.data.baidu.BaiduMappers
import com.cloud123.app.data.quark.QuarkMappers
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import java.io.IOException
import java.io.InputStream
import java.net.URLConnection
import java.security.MessageDigest
import java.time.ZonedDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale
import java.util.concurrent.TimeUnit

internal const val PCS_SLICE = 4 * 1024 * 1024
internal data class WebFileMeta(val size: Long, val md5: String, val sha1: String, val blocks: List<String>)
internal fun ByteArray.asHexText() = joinToString("") { "%02x".format(it) }

/** One sequential pass, including streams that report no size or return short reads. */
internal fun webUploadMeta(input: InputStream, cancelled: () -> Unit = {}): WebFileMeta {
    val md5 = MessageDigest.getInstance("MD5")
    val sha = MessageDigest.getInstance("SHA-1")
    val part = MessageDigest.getInstance("MD5")
    val blocks = mutableListOf<String>()
    val buffer = ByteArray(64 * 1024)
    var size = 0L
    while (true) {
        cancelled()
        val n = input.read(buffer, 0, minOf(buffer.size, PCS_SLICE - (size % PCS_SLICE).toInt()))
        if (n < 0) break
        if (n == 0) continue
        md5.update(buffer, 0, n); sha.update(buffer, 0, n); part.update(buffer, 0, n)
        size += n
        if (size % PCS_SLICE == 0L) blocks.add(part.digest().asHexText())
    }
    if (size == 0L || size % PCS_SLICE != 0L) blocks.add(part.digest().asHexText())
    return WebFileMeta(size, md5.digest().asHexText(), sha.digest().asHexText(), blocks)
}

internal fun webUploadName(name: String, existing: Set<String>, policy: UploadConflictPolicy): String {
    require(name.isNotBlank() && name !in listOf(".", "..") && name.none { it == '/' || it.code == 92 || it.isISOControl() }) { "文件名无效" }
    if (name !in existing) return name
    if (policy != UploadConflictPolicy.KEEP_BOTH) throw ApiException(
        if (policy == UploadConflictPolicy.OVERWRITE) "此网盘不支持安全覆盖同名文件，请选择保留两者" else "目标目录已有同名文件", 5060)
    val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
    return (1..10000).asSequence().map { name.take(dot) + " ($it)" + name.drop(dot) }
        .firstOrNull { it !in existing } ?: error("请为文件改名后重新上传")
}

internal fun uploadObjectHost(raw: String, bucket: String = ""): HttpUrl {
    val url = ("https://" + raw.trim().removePrefix("https://").removePrefix("http://").trimEnd('/')).toHttpUrl()
    require(url.username.isEmpty() && url.password.isEmpty() && url.port == 443 && url.encodedPath == "/" && url.query == null &&
        listOf("aliyuncs.com", "aliyuncs.com.cn", "quark.cn", "uc.cn", "115.com").any { url.host.endsWith(".$it") }) { "网盘返回的上传节点无效" }
    if (bucket.isBlank() || url.host.startsWith("$bucket.")) return url
    require(bucket.matches(Regex("[A-Za-z0-9-]+")))
    return url.newBuilder().host("$bucket.${url.host}").build()
}

internal fun JsonObject.webValue(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()
internal fun JsonObject.webRequired(key: String) = webValue(key).ifBlank { throw ApiException("上传响应缺少 $key") }
internal fun JsonObject.webData() = get("data") as? JsonObject ?: this
internal data class WebUploadResult(val id: String, val name: String, val size: Long)
internal data class WebPart(val body: String, val etag: String)
internal class CloudWebUploads(
    private val provider: CloudProvider,
    private val owner: String,
    private val open: () -> InputStream,
    private val progress: (UploadPhase, Long, Long) -> Unit,
) {
    private val http = Http.client.newBuilder().retryOnConnectionFailure(false).followRedirects(false)
        .followSslRedirects(false).writeTimeout(2, TimeUnit.MINUTES).readTimeout(90, TimeUnit.SECONDS).build()
    private val files get() = AppGraph.filesFor(provider)
    private suspend fun guard() {
        currentCoroutineContext().ensureActive()
        if (AccountStorage.namespace != owner || AccountStorage.provider != provider || AppGraph.provider.current != provider)
            throw AuthExpiredException("网盘已切换，任务已暂停")
    }
    suspend fun upload(task: UploadTask, policy: UploadConflictPolicy): WebUploadResult = coroutineScope {
        guard()
        val job = currentCoroutineContext().job
        val meta = withContext(Dispatchers.IO) { open().use { webUploadMeta(it) { job.ensureActive() } } }
        require(task.size <= 0 || task.size == meta.size) { "本地文件大小已变化，请重新添加" }
        progress(UploadPhase.REQUESTING, 0, meta.size)
        val parent = task.parentId
        require(validCloudFileId(parent, provider, rootAllowed = true)) { "上传目录无效" }
        val name = if (provider == CloudProvider.BAIDU) webUploadName(task.name, emptySet(), policy) else {
            val names = files.listAll(parent).mapTo(hashSetOf()) { it.name }
            webUploadName(task.name, names, policy)
        }
        guard()
        val mime = URLConnection.guessContentTypeFromName(name) ?: "application/octet-stream"
        val onSent: (Long) -> Unit = { bytes ->
            if (job.isActive) launch(Dispatchers.Main.immediate) { progress(UploadPhase.UPLOADING, bytes, meta.size) }
        }
        val fileId = when (provider) {
            CloudProvider.BAIDU -> baidu(name, parent, meta, policy, onSent)
            CloudProvider.PAN115 -> pan115(name, parent, meta, mime, onSent)
            CloudProvider.QUARK -> quark(name, parent, meta, mime, onSent)
            else -> error("不适用的上传通道")
        }
        guard()
        require(fileId.isNotBlank() && fileId != "0") { "上传已提交，请刷新目录确认" }
        WebUploadResult(fileId, if (provider == CloudProvider.BAIDU) fileId.substringAfterLast('/') else name, meta.size)
    }

    private suspend fun confirm(parent: String, name: String, meta: WebFileMeta): String {
        repeat(3) { index ->
            if (index > 0) delay(650L * index)
            guard()
            val hit = files.listAll(parent).singleOrNull { !it.isFolder && !it.trashed && it.name == name && it.size == meta.size &&
                (it.etag.isBlank() || it.etag.equals(meta.md5, true) || it.etag.equals(meta.sha1, true)) }
            if (hit != null) return hit.id
        }
        throw ApiException("服务端未确认文件，请先检查目标目录")
    }
    private suspend fun send(request: Request): WebPart {
        guard()
        return CancellableHttp.use(http.newCall(request)) { response, job ->
            if (!response.isSuccessful) throw ApiException("${provider.shortLabel} 上传节点返回 HTTP ${response.code}", response.code)
            val text = response.body?.byteStream()?.use { BoundedInput.read(it, 1024L * 1024) { job.ensureActive() }.decodeToString() }.orEmpty()
            WebPart(text, response.header("ETag").orEmpty())
        }
    }

    private suspend fun fileBody(meta: WebFileMeta, mime: String, onSent: (Long) -> Unit): RequestBody {
        val job = currentCoroutineContext().job
        return object : RequestBody() {
            override fun isOneShot() = true
            override fun contentType() = mime.toMediaType()
            override fun contentLength() = meta.size
            override fun writeTo(sink: BufferedSink) {
                open().use { input ->
                    val digest = MessageDigest.getInstance("SHA-1")
                    UploadStreams.copyExactly(input, meta.size, { job.ensureActive() }, onSent) { bytes, count ->
                        digest.update(bytes, 0, count); sink.write(bytes, 0, count)
                    }
                    if (input.read() != -1 || digest.digest().asHexText() != meta.sha1) throw IOException("本地文件已变化")
                }
            }
        }
    }

    private suspend fun baiduFile(path: String, name: String, meta: WebFileMeta, policy: UploadConflictPolicy, onSent: (Long) -> Unit): String {
        val url = ("https://d.pcs.baidu.com/rest/2.0/pcs/file").toHttpUrl().newBuilder()
            .addQueryParameter("method", "upload").addQueryParameter("app_id", BaiduConfig.APP_ID)
            .addQueryParameter("path", path).addQueryParameter("ondup", when (policy) {
                UploadConflictPolicy.OVERWRITE -> "overwrite"
                UploadConflictPolicy.KEEP_BOTH -> "newcopy"
                else -> "fail"
            }).build()
        val payload = fileBody(meta, "application/octet-stream", onSent)
        val body = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("file", name, payload).build()
        guard()
        val request = Request.Builder().url(url).post(body)
        AppGraph.baiduHttp.downloadHeaders(userAgentOverride = BaiduConfig.USER_AGENT).forEach { (k,v) -> request.header(k,v) }
        val reply = Json.parseToJsonElement(send(request.build()).body).jsonObject
        val code = reply.webValue("error_code").toIntOrNull() ?: 0
        if (code == 31061) throw ApiException("目标目录已有同名文件", 5060)
        if (code != 0) throw ApiException("百度网盘上传失败（$code）", code)
        require(reply.webValue("size").toLongOrNull() == meta.size &&
            baiduUploadDigestMatches(reply.webValue("md5"), meta.md5)) { "百度上传文件校验失败" }
        return reply.webRequired("path")
    }

    private suspend fun pan115(name: String, parent: String, meta: WebFileMeta, mime: String, onSent: (Long) -> Unit): String {
        val form = AppGraph.pan115Http.postForm("https://uplb.115.com/3.0/sampleinitupload.php", listOf(
            "filename" to name, "filesize" to meta.size.toString(), "target" to "U_1_$parent", "path" to "",
        )).webData()
        val endpoint = uploadObjectHost(form.webRequired("host"))
        val payload = fileBody(meta, mime, onSent)
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("name", name).addFormDataPart("key", form.webRequired("object"))
            .addFormDataPart("policy", form.webRequired("policy")).addFormDataPart("OSSAccessKeyId", form.webRequired("accessid"))
            .addFormDataPart("success_action_status", "200").addFormDataPart("callback", form.webRequired("callback"))
            .addFormDataPart("signature", form.webRequired("signature")).addFormDataPart("file", name, payload).build()
        val result = send(Request.Builder().url(endpoint).post(body).build())
        progress(UploadPhase.MERGING, meta.size, meta.size)
        val obj = runCatching { Json.parseToJsonElement(result.body).jsonObject }.getOrNull()
        if (obj?.webValue("state") in setOf("0", "false")) throw ApiException("115 未确认上传，请检查空间与登录状态")
        val id = obj?.webData()?.webValue("file_id").orEmpty()
        return id.takeIf { it.isNotBlank() && it != "0" } ?: confirm(parent, name, meta)
    }

    private suspend fun baidu(name: String, parent: String, meta: WebFileMeta, policy: UploadConflictPolicy, onSent: (Long) -> Unit): String {
        val api = AppGraph.baiduHttp
        val path = BaiduMappers.joinPath(parent, name)
        if (meta.size <= 256L * 1024 * 1024) return baiduFile(path, name, meta, policy, onSent)
        val blocks = JsonArray(meta.blocks.map(::JsonPrimitive)).toString()
        val query = mapOf("web" to "1", "clienttype" to "0", "app_id" to BaiduConfig.APP_ID, "bdstoken" to api.ensureBdsToken())
        val rtype = when (policy) {
            UploadConflictPolicy.OVERWRITE -> "3"
            UploadConflictPolicy.KEEP_BOTH -> "1"
            else -> "0"
        }
        val params = listOf("path" to path, "size" to meta.size.toString(), "isdir" to "0", "rtype" to rtype, "block_list" to blocks)
        suspend fun post(url: String, form: List<Pair<String,String>>, commit: Boolean = false): JsonObject {
            guard()
            return try {
                api.postForm(url, form = form, query = if (commit) query + ("a" to "commit") else query,
                    credentialOverride = api.credentialProvider() ?: throw AuthExpiredException("请先登录百度网盘"))
            } catch (e: ApiException) {
                if (e.code == -6) throw ApiException("百度未授权本次分片上传，请检查网盘登录状态", -6)
                if (e.code == -8 || e.code == 31061) throw ApiException("目标目录已有同名文件", 5060)
                throw e
            }
        }
        val pre = post(BaiduConfig.ORIGIN + "/api/precreate", params + listOf("autoinit" to "1", "content-md5" to meta.md5))
        if (pre.webValue("return_type") == "2") {
            val info = pre["info"] as? JsonObject ?: pre
            return info.webValue("path").ifBlank { confirm(parent, name, meta) }
        }
        val uploadId = pre.webRequired("uploadid")
        val requested = baiduNeededParts(pre, meta.blocks.size)
        val job = currentCoroutineContext().job
        withContext(Dispatchers.IO) {
            open().use { input ->
                val buffer = ByteArray(PCS_SLICE)
                for (i in meta.blocks.indices) {
                    guard()
                    val offset = i.toLong() * PCS_SLICE
                    val length = minOf(meta.size - offset, PCS_SLICE.toLong()).toInt()
                    if (i !in requested) {
                        UploadStreams.skipFully(input, length.toLong()) { job.ensureActive() }
                    } else {
                        var pos = 0
                        UploadStreams.copyExactly(input, length.toLong(), { job.ensureActive() }) { bytes, count ->
                            bytes.copyInto(buffer, pos, 0, count); pos += count
                        }
                        val digest = MessageDigest.getInstance("MD5").apply { update(buffer, 0, length) }.digest().asHexText()
                        require(meta.blocks[i] == digest) { "源文件已变化，请重新选择" }
                        val url = "https://d.pcs.baidu.com/rest/2.0/pcs/superfile2".toHttpUrl().newBuilder().apply {
                            mapOf("method" to "upload", "type" to "tmpfile", "path" to path, "uploadid" to uploadId,
                                "partseq" to i.toString(), "app_id" to BaiduConfig.APP_ID, "clienttype" to "0", "web" to "1")
                                .forEach { (k,v) -> addQueryParameter(k,v) }
                        }.build()
                        val part = buffer.toRequestBody("application/octet-stream".toMediaType(), 0, length)
                        val body = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("file", name, part).build()
                        val req = Request.Builder().url(url).post(body)
                        api.downloadHeaders(userAgentOverride = BaiduConfig.USER_AGENT).forEach { (k,v) -> req.header(k,v) }
                        val reply = Json.parseToJsonElement(send(req.build()).body).jsonObject
                        if (!digest.equals(reply.webValue("md5"), true)) throw ApiException("百度分片未确认，错误码 " + reply.webValue("error_code").ifBlank { reply.webValue("errno").ifBlank { "未知" } })
                    }
                    onSent(offset + length)
                }
            }
        }
        progress(UploadPhase.MERGING, meta.size, meta.size)
        val result = post(BaiduConfig.API_CREATE, params + ("uploadid" to uploadId), true)
        return result.webValue("path").ifBlank { confirm(parent, name, meta) }
    }

    private suspend fun quark(name: String, parent: String, meta: WebFileMeta, mime: String, onSent: (Long) -> Unit): String {
        suspend fun post(path: String, payload: JsonObject): JsonObject {
            guard()
            return AppGraph.quarkHttp.postJson(QuarkConfig.API_BASE + path, payload)
        }
        val stamp = System.currentTimeMillis()
        val pre = post("/file/upload/pre", buildJsonObject {
            put("ccp_hash_update", true); put("dir_name", ""); put("file_name", name); put("format_type", mime)
            put("l_created_at", stamp); put("l_updated_at", stamp); put("pdir_fid", QuarkMappers.normalizeDirId(parent)); put("size", meta.size)
        })
        val data = pre.webData()
        val task = data.webRequired("task_id")
        val match = post("/file/update/hash", buildJsonObject {
            put("md5", meta.md5); put("sha1", meta.sha1); put("task_id", task)
        }).webData()
        if (match.webValue("finish") in setOf("true", "1")) {
            return match.webValue("fid").ifBlank { data.webValue("fid") }.ifBlank { confirm(parent, name, meta) }
        }
        val bucket = data.webRequired("bucket")
        val key = data.webRequired("obj_key").trimStart('/')
        val uid = data.webRequired("upload_id")
        val endpoint = uploadObjectHost(data.webRequired("upload_url"), bucket).newBuilder().addPathSegments(key).build()
        val size = (pre["metadata"] as? JsonObject)?.webValue("part_size")?.toLongOrNull()
            ?: (pre["meta"] as? JsonObject)?.webValue("part_size")?.toLongOrNull() ?: (16L shl 20)
        require(size > 0 && (meta.size - 1).coerceAtLeast(0) / size < 10000) { "分片数量超出网盘限制" }
        val agent = "aliyun-sdk-js/6.6.1 Chrome 98.0.4758.80 on Windows 10 64-bit"
        suspend fun part(number: Int?, payload: RequestBody, xml: String = ""): WebPart {
            val method = if (number == null) "POST" else "PUT"
            val time = DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US).format(ZonedDateTime.now(ZoneOffset.UTC))
            val headers = sortedMapOf("x-oss-date" to time, "x-oss-user-agent" to agent)
            fun encode(text: ByteArray) = Base64.getEncoder().encodeToString(text)
            val md5 = if (number != null) "" else encode(MessageDigest.getInstance("MD5").digest(xml.toByteArray()))
            if (number == null) headers["x-oss-callback"] = encode((data["callback"]?.toString() ?: "{}").toByteArray())
            val type = if (number == null) "application/xml" else mime
            val query = (number?.let { "partNumber=$it&" } ?: "") + "uploadId=$uid"
            val descriptor = "$method\n$md5\n$type\n$time\n" + headers.entries.joinToString("\n") { "${it.key}:${it.value}" } + "\n/$bucket/$key?$query"
            val authorization = post("/file/upload/auth", buildJsonObject {
                put("auth_info", data.webRequired("auth_info")); put("auth_meta", descriptor); put("task_id", task)
            }).webData().webRequired("auth_key")
            val url = endpoint.newBuilder().apply {
                if (number != null) addQueryParameter("partNumber", number.toString())
                addQueryParameter("uploadId", uid)
            }.build()
            val request = Request.Builder().url(url).method(method, payload).header("Authorization", authorization)
                .header("Referer", QuarkConfig.REFERER).header("Content-Type", type)
            headers.forEach { (k,v) -> request.header(k,v) }
            if (md5.isNotEmpty()) request.header("Content-MD5", md5)
            return send(request.build())
        }
        val etags = mutableListOf<String>()
        val job = currentCoroutineContext().job
        withContext(Dispatchers.IO) {
            open().use { input ->
                var offset = 0L
                val digest = MessageDigest.getInstance("SHA-1")
                do {
                    val length = minOf(size, meta.size - offset)
                    val body = object : RequestBody() {
                        override fun contentLength() = length
                        override fun contentType() = mime.toMediaType()
                        override fun isOneShot() = true
                        override fun writeTo(sink: BufferedSink) {
                            UploadStreams.copyExactly(input, length, { job.ensureActive() }, { onSent(offset + it) }) { bytes, count ->
                                digest.update(bytes, 0, count); sink.write(bytes, 0, count)
                            }
                        }
                    }
                    val ack = part(etags.size + 1, body).etag.trim().trim('"')
                    require(ack.matches(Regex("[A-Za-z0-9-]+"))) { "夸克分片未确认" }
                    etags.add(ack)
                    offset += length
                } while (offset < meta.size)
                require(input.read() == -1 && digest.digest().asHexText() == meta.sha1) { "源文件已变化" }
            }
        }
        progress(UploadPhase.MERGING, meta.size, meta.size)
        val xml = buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<CompleteMultipartUpload>")
            etags.forEachIndexed { i, tag -> append("\n<Part>\n<PartNumber>${i+1}</PartNumber>\n<ETag>\"$tag\"</ETag>\n</Part>") }
            append("\n</CompleteMultipartUpload>")
        }
        val complete = part(null, xml.toByteArray().toRequestBody("application/xml".toMediaType()), xml)
        if (complete.body.contains("<Error>")) throw ApiException("夸克分片合并失败")
        val result = post("/file/upload/finish", buildJsonObject { put("task_id", task); put("obj_key", key) }).webData()
        return result.webValue("fid").ifBlank { data.webValue("fid") }.ifBlank { confirm(parent, name, meta) }
    }
}

// 百度部分接口返回的 md5 实际为非十六进制文件标识，不可当作本地摘要比较。
internal fun baiduUploadDigestMatches(value: String, expected: String) =
    !value.matches(Regex("[a-fA-F0-9]{32}")) || value.equals(expected, true)

internal fun baiduNeededParts(response: JsonObject, count: Int): Set<Int> {
    val rows = response["block_list"] as? JsonArray ?: return (0 until count).toSet()
    return rows.mapTo(linkedSetOf()) {
        requireNotNull((it as? JsonPrimitive)?.intOrNull?.takeIf { idx -> idx in 0 until count }) { "百度返回无效分片序号" }
    }
}
