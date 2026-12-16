package com.cloud123.app.data

import com.cloud123.app.core.ApiException
import com.cloud123.app.data.remote.OpenApiClient
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class DeviceItem(
    val key: String,
    val name: String,
    val deviceType: String,
    val lastLoginTime: String,
    val ip: String,
    val address: String,
    val isCurrent: Boolean,
)

data class DeviceListResult(val devices: List<DeviceItem>, val canKick: Boolean)

class DeviceApi(private val client: OpenApiClient) {

    suspend fun list(): DeviceListResult {
        val data = client.get("/user/device_list") ?: return DeviceListResult(emptyList(), false)
        val devices = (data["DeviceS"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.toDevice() }
        return DeviceListResult(devices, data.boolAny("del_device_power"))
    }

    suspend fun kick(key: String, vCode: String = "", passport: String = "") {
        val body = buildJsonObject {
            put("del_derive", key)
            put("event", "deviceLogout")
            if (vCode.isNotEmpty()) {
                put("v_code", vCode)
                put("passport", passport)
            }
        }
        val envelope = client.postEnvelope("/user/kick_device", body)
        if (envelope.code != 0 && envelope.code != 200) {
            throw ApiException(envelope.message.ifBlank { "退出登录失败（${envelope.code}）" }, envelope.code)
        }
    }

    private fun JsonObject.toDevice(): DeviceItem = DeviceItem(
        key = stringAny("key"),
        name = stringAny("device_name").ifBlank { "未知设备" },
        deviceType = stringAny("device_type").ifBlank { "未知设备" },
        lastLoginTime = stringAny("last_login_time"),
        ip = stringAny("ip"),
        address = stringAny("login_address"),
        isCurrent = boolAny("cur_device"),
    )
}
