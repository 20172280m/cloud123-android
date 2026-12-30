package com.cloud123.app.data

import com.cloud123.app.core.CloudProvider
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal fun JsonObject.shareCount(vararg fields: String): Int? = fields.firstNotNullOfOrNull { key ->
    (get(key) as? JsonPrimitive)?.contentOrNull?.trim()?.toIntOrNull()?.takeIf { it >= 0 }
}

internal fun JsonObject.shareBytes(vararg fields: String): Long? = fields.firstNotNullOfOrNull { key ->
    (get(key) as? JsonPrimitive)?.contentOrNull?.trim()?.toLongOrNull()?.takeIf { it >= 0 }
}

/** 不改动服务端给出的其它参数，提取码只根据对应网盘的链接规则写入一次。 */
internal fun shareLink(record: ShareRecord, includeCode: Boolean): String {
    if (record.customUrlBase.isBlank()) return ShareApi.shareUrl(record.shareKey, if (includeCode) record.sharePwd else "")
    val original = record.customUrlBase.toHttpUrlOrNull() ?: return record.customUrlBase
    val codeKey = when (record.provider) {
        CloudProvider.PAN115 -> "password"
        CloudProvider.GUANGYA -> "code"
        CloudProvider.PIKPAK -> null
        else -> "pwd"
    }
    val keys = original.queryParameterNames.filter { it.lowercase() in setOf("pwd", "code", "pass_code", "password", "passcode") }
    if (includeCode && (record.sharePwd.isBlank() || codeKey == null)) return record.customUrlBase
    val builder = original.newBuilder()
    keys.forEach { builder.removeAllQueryParameters(it) }
    if (includeCode && codeKey != null) builder.addQueryParameter(codeKey, record.sharePwd)
    return builder.build().toString()
}
