package com.cloud123.app.data

import java.util.Base64
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** 保留协议来源用于排序和故障提示。签名 URL 不进入 toString。 */
internal class SharedAddress(val url: HttpUrl, val upgraded: Boolean)

private fun decodeAddress(value: String): String? {
    val encoded = value.replace(' ', '+').replace('-', '+').replace('_', '/')
    return runCatching { Base64.getDecoder().decode(encoded).toString(Charsets.UTF_8) }.getOrNull()
}

internal fun sharedDownloadAddress(value: String, base: HttpUrl? = null): SharedAddress? {
    if (value.isBlank() || value.length > 32_768) return null
    val raw = value.trim()
    val url = when {
        raw.startsWith("//") -> "https:$raw".toHttpUrlOrNull()
        raw.startsWith("http://", true) || raw.startsWith("https://", true) -> raw.toHttpUrlOrNull()
        else -> decodeAddress(raw)?.toHttpUrlOrNull() ?: base?.resolve(raw)
    } ?: return null
    if (url.username.isNotEmpty() || url.password.isNotEmpty() ||
        !MediaSourceRepository.isDirectMediaUrl(url.toString())
    ) return null
    // 不重组查询串，不允许跳转把临时签名降级为明文。
    return SharedAddress(url.newBuilder().scheme("https").fragment(null).build(), !url.isHttps)
}

/** 只有已知的下载包装页才解释 params，普通 CDN 的同名参数属于签名的一部分。 */
internal fun SharedAddress.unwrapped(): SharedAddress? {
    if (url.encodedPath.trimEnd('/').substringAfterLast('/') !in setOf("download-v2", "download")) return null
    val params = url.queryParameter("params") ?: return null
    return decodeAddress(params)?.let { sharedDownloadAddress(it) }
}

internal fun JsonObject.sharedDownloadUrls(): List<String> =
    listOf("DownloadURL", "DownloadUrl", "downloadUrl", "downloadURL", "redirect_url", "redirectUrl")
        .mapNotNull { key -> stringAny(key).trim().takeIf { it.isNotEmpty() } }

/** 分享接口和中途的 JSON 调度都可能返回完整地址或相对路径和节点列表。 */
internal fun JsonObject.sharedAddresses(base: HttpUrl? = null): List<SharedAddress> {
    val data = this["data"] as? JsonObject ?: this
    val addresses = mutableListOf<SharedAddress>()
    // 同时出现 DownloadURL 包装页和 v2 节点时先探测原文件节点。
    val path = data.stringAny("downloadPath").ifBlank { data.stringAny("DownloadPath") }.trim()
    if (path.isNotBlank() && path.length <= 32_768) {
        val absolute = sharedDownloadAddress(path)
        if (absolute != null) {
            addresses += absolute
        } else {
            val nodes = (data["dispatchList"] ?: data["DispatchList"]) as? JsonArray
            for (node in nodes.orEmpty().take(16)) {
                val prefix = when (node) {
                    is JsonObject -> node.stringAny("prefix", "Prefix")
                    is JsonPrimitive -> node.contentOrNull.orEmpty()
                    else -> ""
                }.trim().trimEnd('/')
                if (prefix.isEmpty()) continue
                sharedDownloadAddress("$prefix/${path.trimStart('/')}")?.let(addresses::add)
            }
        }
    }
    for (url in data.sharedDownloadUrls()) {
        sharedDownloadAddress(url, base)?.let(addresses::add)
    }
    return addresses.sortedBy { it.upgraded }.distinctBy { it.url }.take(6)
}

// 分享播放器允许 Await、IncompleteOk 和 Success。仍需逐个验证清单。
private fun JsonObject.playableStatus(): Boolean =
    "status" !in this || intAny("status") in setOf(2, 254, 255)

/** /v2/video/play/info 的 url 是播放清单，dispatch_info 提供同一清晰度的备用线路。 */
internal fun JsonObject.sharedPlaybackAddresses(): List<SharedAddress> {
    if (boolAny("isPlaytimeLimited") && !boolAny("isPurchased")) {
        throw SharedVideoError("分享仅允许试看")
    }
    if (!playableStatus()) throw SharedVideoError("视频流未就绪（状态 ${intAny("status")}）")
    val config = this["videoConf"] as? JsonObject
    val allowed = (config?.get("resolutionList") as? JsonArray).orEmpty()
        .mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
    val streams = this["video_play_info"] as? JsonArray
    val addresses = mutableListOf<SharedAddress>()
    for (stream in streams.orEmpty().take(16)) {
        if (stream !is JsonObject || !stream.playableStatus()) continue
        if (allowed.isNotEmpty() && stream.stringAny("resolution") !in allowed) continue
        sharedDownloadAddress(stream.stringAny("url"))?.let(addresses::add)
        val dispatch = stream["dispatch_info"] as? JsonObject
        if (dispatch != null) addresses += dispatch.sharedAddresses()
    }
    return addresses.distinctBy { it.url }.take(6)
}
