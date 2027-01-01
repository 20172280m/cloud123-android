package com.cloud123.app.data.pan115

import android.content.Context
import com.cloud123.app.core.AccountStorage
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.data.MediaLibraryStore
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal object LegacyGroups {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    fun decode(raw: String): List<Pan115LocalGroup> = json.decodeFromString<List<Pan115LocalGroup>>(raw).also { groups ->
        require(groups.map { it.id }.distinct().size == groups.size && groups.all {
            it.id.isNotBlank() && it.name.isNotBlank() && it.records.size <= 50 && it.members.all { m -> m.contactId.isNotBlank() }
        }) { "本地群组记录无效" }
    }
    fun merge(current: String?, old: String): String {
        val groups = (current?.let(::decode).orEmpty() + decode(old)).distinctBy { it.id }
        return json.encodeToString(groups)
    }
    private fun pending(ctx: Context) = ctx.getSharedPreferences("pan115_local_groups", 0)
    fun count(ctx: Context): Int = pending(ctx).getString("groups_v1", null)?.let { decode(it).size } ?: 0

    fun claim(ctx: Context, owner: String) = synchronized(MediaLibraryStore.FILE_LOCK) {
        require(AccountStorage.namespace == owner && owner.matches(AccountStorage.NAMESPACE_HEX) &&
            AccountStorage.provider == CloudProvider.PAN115) { "请切回对应的 115 账号" }
        val raw = pending(ctx).getString("groups_v1", null) ?: return@synchronized
        val dest = AccountStorage.preferences(ctx, "pan115_local_groups", owner)
        val merged = merge(dest.getString("groups_v1", null), raw)
        check(dest.edit().putString("groups_v1", merged).commit()) { "群组写入失败，已保留原数据" }
        check(pending(ctx).edit().remove("groups_v1").commit()) { "未完成迁移，请重试" }
    }
}
