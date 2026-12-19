package com.cloud123.app.data.remote

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/**
 * 递归 JSON 提取工具，对应 guangya_flutter JsonDeep。
 * 光鸭接口在不同版本和网关间字段命名不统一（如 fileId / file_id / id），统一按优先级深度查找。
 */
internal object JsonDeep {
    fun findString(root: JsonElement?, keys: List<String>): String? =
        find(root, keys) { value ->
            val primitive = value as? JsonPrimitive ?: return@find null
            if (primitive is JsonNull) return@find null
            val text = primitive.contentOrNull?.trim().orEmpty()
            text.ifEmpty { null }
        }

    fun findLong(root: JsonElement?, keys: List<String>): Long? =
        find(root, keys) { value ->
            val primitive = value as? JsonPrimitive ?: return@find null
            if (primitive is JsonNull) return@find null
            primitive.longOrNull
                ?: primitive.doubleOrNull?.toLong()
                ?: primitive.contentOrNull?.trim()?.toLongOrNull()
        }

    fun findInt(root: JsonElement?, keys: List<String>): Int? =
        findLong(root, keys)?.toInt()

    fun findDouble(root: JsonElement?, keys: List<String>): Double? =
        find(root, keys) { value ->
            val primitive = value as? JsonPrimitive ?: return@find null
            if (primitive is JsonNull) return@find null
            primitive.doubleOrNull ?: primitive.contentOrNull?.trim()?.toDoubleOrNull()
        }

    fun findBoolean(root: JsonElement?, keys: List<String>): Boolean? =
        find(root, keys) { value ->
            val primitive = value as? JsonPrimitive ?: return@find null
            if (primitive is JsonNull) return@find null
            primitive.booleanOrNull ?: when (primitive.contentOrNull?.trim()?.lowercase()) {
                "true", "1" -> true
                "false", "0" -> false
                else -> null
            }
        }

    fun findObject(root: JsonElement?, keys: List<String>): JsonObject? =
        find(root, keys) { it as? JsonObject }

    fun findArray(root: JsonElement?, keys: List<String>): JsonArray? =
        find(root, keys) { it as? JsonArray }

    private fun <T> find(value: JsonElement?, keys: List<String>, convert: (JsonElement) -> T?): T? {
        when (value) {
            is JsonObject -> {
                for (key in keys) {
                    val child = value[key] ?: continue
                    val converted = convert(child)
                    if (converted != null) return converted
                }
                for (child in value.values) {
                    val found = find(child, keys, convert)
                    if (found != null) return found
                }
            }
            is JsonArray -> {
                for (child in value) {
                    val found = find(child, keys, convert)
                    if (found != null) return found
                }
            }
            else -> Unit
        }
        return null
    }
}
