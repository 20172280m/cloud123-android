package com.cloud123.app.ui.resource

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.cloud123.app.data.ResourceSearchItem
import org.json.JSONArray
import org.json.JSONObject

/** A module may provide cross-library search. Payload and magnet results are never written to the shelf. */
interface ResourceFeed {
    suspend fun find(query: String): List<ShelfItem>
    @Composable fun Cover(item: ShelfItem, modifier: androidx.compose.ui.Modifier) {
        coil.compose.AsyncImage(item.cover, null, modifier, contentScale = androidx.compose.ui.layout.ContentScale.Crop)
    }
    fun existingHistory(): List<ShelfItem> = emptyList()
    suspend fun updates(items: List<ShelfItem>): List<ShelfItem> = emptyList()
}

data class ShelfItem(
    val owner: String, val id: String, val title: String, val cover: String = "", val status: String = "",
    val ref: String = "", val changed: Long = 0, val payload: String = "", val link: ResourceSearchItem? = null,
) {
    val key get() = listOf(owner, ref, id)
    val subscribable get() = link == null && owner in listOf("hgeme", "lumen", "mikan")
}

internal val LocalShelfTarget = staticCompositionLocalOf<ShelfItem?> { null }
internal fun putRecent(old: List<ShelfItem>, item: ShelfItem) = (listOf(item) + old.filterNot { it.key == item.key }).take(80)
internal fun mergeSubscriptions(current: List<ShelfItem>, incoming: List<ShelfItem>, now: Long): List<ShelfItem> {
    val map = incoming.associateBy { it.key }
    return current.map { old ->
        val fresh = map[old.key]
        if (fresh == null || fresh.status.isBlank()) old
        else fresh.copy(changed = if (fresh.status == old.status) old.changed else now)
    }.sortedByDescending { it.changed }
}
internal fun encodeShelf(rows: List<ShelfItem>): String = JSONArray().apply {
    rows.filter { it.subscribable }.forEach {
        put(JSONObject().put("owner", it.owner).put("id", it.id).put("title", it.title).put("cover", it.cover)
            .put("status", it.status).put("ref", it.ref).put("changed", it.changed))
    }
}.toString()
internal fun decodeShelf(raw: String): List<ShelfItem> {
    val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
    return (0 until array.length()).mapNotNull { index ->
        val obj = array.optJSONObject(index) ?: return@mapNotNull null
        ShelfItem(obj.optString("owner"), obj.optString("id"), obj.optString("title"), obj.optString("cover"),
            obj.optString("status"), obj.optString("ref"), obj.optLong("changed"))
            .takeIf { it.subscribable && it.id.isNotBlank() && it.title.isNotBlank() }
    }
}

internal class ResourceShelf(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("resource_shelf", Context.MODE_PRIVATE)
    var recent by mutableStateOf(decodeShelf(prefs.getString("recent", "").orEmpty()))
        private set
    var follows by mutableStateOf(decodeShelf(prefs.getString("subscriptions", "").orEmpty()))
        private set
    val catalogTime get() = prefs.getLong("catalogTime", 0)
    fun touchCatalog() { prefs.edit().putLong("catalogTime", System.currentTimeMillis()).apply() }
    fun visit(item: ShelfItem) {
        recent = putRecent(recent, item.copy(changed = System.currentTimeMillis()))
        prefs.edit().putString("recent", encodeShelf(recent)).apply()
    }
    fun follow(item: ShelfItem) {
        if (!item.subscribable) return
        save(if (follows.any { it.key == item.key }) follows.filterNot { it.key == item.key }
            else listOf(item.copy(changed = System.currentTimeMillis())) + follows)
    }
    fun refresh(items: List<ShelfItem>) = save(mergeSubscriptions(follows, items, System.currentTimeMillis()))
    private fun save(rows: List<ShelfItem>) {
        follows = rows
        prefs.edit().putString("subscriptions", encodeShelf(rows)).apply()
    }
    var lastChecked: Long
        get() = prefs.getLong("checked", 0L)
        set(value) { prefs.edit().putLong("checked", value).apply() }
}

@Composable
internal fun RecordVisit(item: ShelfItem) {
    val context = LocalContext.current
    LaunchedEffect(item.key) { ResourceShelf(context).visit(item) }
}
