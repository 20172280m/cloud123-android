package com.cloud123.app.core

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.Locale

data class SiteVerificationData(
    val cookie: String,
    val userAgent: String,
    val updatedAt: Long = 0L,
)

enum class ResourceSiteParser(val id: String, val label: String) {
    BTSOW_HTML("btsow_html", "BtSow HTML"),
    DMHY_RSS("dmhy_rss", "动漫花园 RSS"),
    BANGUMI_MOE_API("bangumi_moe", "萌番组 API"),
    NYAA_RSS("nyaa_rss", "Nyaa RSS"),
    CILIMAO_HTML("cilimao_html", "磁力猫 HTML"),
    ZHONGZISOU_HTML("zhongzisou_html", "种子搜 HTML"),
    HEIMACILI_HTML("heimacili_html", "黑马磁力 HTML"),
    BTDIGG_HTML("btdigg_html", "BTDigg HTML"),
    GENERIC_RSS("generic_rss", "通用 RSS"),
    GENERIC_HTML("generic_html", "通用 HTML");

    companion object {
        fun fromId(id: String): ResourceSiteParser =
            entries.firstOrNull { it.id == id } ?: GENERIC_HTML
    }
}

data class ResourceSource(
    val id: String,
    val name: String,
    val baseUrl: String,
    val parser: ResourceSiteParser,
    val enabled: Boolean = true,
    val builtIn: Boolean = true,
    /** 自定义站点可填写完整搜索地址模板，支持 `{q}` 与可选 `{page}`。 */
    val searchUrlTemplate: String = "",
)

/**
 * 在线资源库站点配置：
 * - 初版内置 6 个常规/动漫磁力索引站（BtSow、动漫花园、萌番组、Nyaa、磁力猫、种子搜），
 *   并支持自定义镜像域名和添加自定义 RSS / HTML 搜索源。
 * - 不内置成人索引站（如 U3C3 / U9A9 / Sukebei）。
 */
object ResourceSourcePrefs {
    private const val PREFS = "cloud123_resource_sources"
    private const val KEY_OVERRIDES = "overrides_json"
    private const val KEY_CUSTOM = "custom_sources_json"
    private const val KEY_SELECTED_ID = "selected_source_id"
    private const val KEY_SECTION_ID = "selected_section_id"
    private const val KEY_MIKAN_URL = "mikan_base_url"
    private const val KEY_HGEME_URL = "hgeme_base_url"
    private const val KEY_LAST_SAVE_PROVIDER = "last_save_provider"
    private const val KEY_LAST_SAVE_FOLDERS = "last_save_folders_json"
    private const val KEY_SITE_VERIFICATION = "site_verification_json"
    private const val KEY_WHATSLINK_URL = "whatslink_base_url"
    private const val KEY_EXT_CATALOG_ENABLED = "ext_catalog_enabled"
    private const val KEY_EXT_CATALOG_NAME = "ext_catalog_name"
    private const val KEY_EXT_CATALOG_URL = "ext_catalog_base_url"
    private const val KEY_EXT_IMAGE_MIRROR_PREFIX = "ext_catalog_image_mirror_prefix"
    private const val KEY_EXT_IMAGE_XOR_DECODE = "ext_catalog_image_xor_decode"
    private const val KEY_EXT_PLUGIN_JSON = "ext_catalog_plugin_json"
    private const val KEY_EXT_PLUGIN_URL = "ext_catalog_plugin_url"
    private const val KEY_EXT_PLUGIN_ENABLED = "ext_catalog_plugin_enabled"
    private const val KEY_EXT_CATALOG_HISTORY = "ext_catalog_history_json"
    private const val KEY_EXT_SEARCH_HISTORY = "ext_catalog_search_history_json"
    private const val KEY_EXT_CATALOG_FAVORITES = "ext_catalog_favorites_json"
    private const val KEY_EXT_CATALOG_FOLLOWED_ACTORS = "ext_catalog_followed_actors_json"
    private const val KEY_EXT_TITLE_AUTO_TRANSLATE = "ext_title_auto_translate"
    private const val KEY_EXT_TITLE_CACHE = "ext_title_cache_json"
    private const val KEY_EXT_CATALOG_FOLLOWED_COLLECTIONS = "ext_catalog_followed_collections_json"
    private const val KEY_EXT_CATALOG_GRID_MODE = "ext_catalog_grid_mode"

    const val DEFAULT_MIKAN_URL = "https://mikanime.tv"
    const val DEFAULT_HGEME_URL = "https://www.xn--ykq321c.com/"
    const val DEFAULT_WHATSLINK_URL = "https://whatslink.info"
    const val DEFAULT_EXT_CATALOG_NAME = "扩展片库"

    val MIKAN_MIRRORS: List<Pair<String, String>> = listOf(
        "蜜柑国内直连 (mikanime.tv)" to "https://mikanime.tv",
        "蜜柑国际主站 (mikanani.me)" to "https://mikanani.me",
    )

    val HGEME_MIRRORS: List<Pair<String, String>> = listOf(
        "观影导航 (节点检测)" to "https://www.xn--ykq321c.com/",
        "hgeme.com" to "https://www.hgeme.com/",
        "hgeme.net" to "https://www.hgeme.net/",
        "hgeme.org" to "https://www.hgeme.org/",
        "教父.com" to "https://www.xn--wcv59z.com/",
        "星际穿越.com" to "https://www.xn--kivn76b41nnhi.com/",
        "盗梦空间.com" to "https://www.xn--10vr61a3xc5x3b.com/",
        "黑客帝国.com" to "https://www.xn--vcsx1ip8b8w4i.com/",
        "肖申克的救赎.com" to "https://www.xn--74qz10cqsltibh40akss.com/",
    )

    val DEFAULT_BUILT_INS: List<ResourceSource> = listOf(
        ResourceSource("btsow", "BtSow", "https://btsow.lol", ResourceSiteParser.BTSOW_HTML),
        ResourceSource("dmhy", "动漫花园", "https://share.dmhy.org", ResourceSiteParser.DMHY_RSS),
        ResourceSource("bangumi_moe", "萌番组", "https://bangumi.moe", ResourceSiteParser.BANGUMI_MOE_API),
        ResourceSource("nyaa", "Nyaa", "https://nyaa.si", ResourceSiteParser.NYAA_RSS),
        ResourceSource("cilimao", "磁力猫", "https://clmclm.com", ResourceSiteParser.CILIMAO_HTML),
        ResourceSource("zhongzisou", "种子搜", "https://www.zhongziso.com", ResourceSiteParser.ZHONGZISOU_HTML),
        ResourceSource("heimacili", "黑马磁力", "https://heimacili.org", ResourceSiteParser.HEIMACILI_HTML),
        // BTDigg 公共节点较易触发限流，默认关闭，按需在「站源设置」中启用
        ResourceSource("btdigg", "BTDigg", "https://btdig.com", ResourceSiteParser.BTDIGG_HTML, enabled = false),
    )

    private lateinit var prefs: SharedPreferences

    var revision by mutableIntStateOf(0)
        private set

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    fun loadAll(): List<ResourceSource> {
        if (!::prefs.isInitialized) return DEFAULT_BUILT_INS
        val overrides = parseOverrides(prefs.getString(KEY_OVERRIDES, "").orEmpty())
        val builtIns = DEFAULT_BUILT_INS.map { def ->
            val ov = overrides[def.id]
            if (ov == null) def
            else def.copy(
                baseUrl = ov.first.ifBlank { def.baseUrl },
                enabled = ov.second,
            )
        }
        val customs = parseCustomSources(prefs.getString(KEY_CUSTOM, "").orEmpty())
        return builtIns + customs
    }

    fun loadEnabled(): List<ResourceSource> =
        loadAll().filter { it.enabled }.ifEmpty { DEFAULT_BUILT_INS.take(1) }

    fun loadSelectedId(): String =
        if (!::prefs.isInitialized) DEFAULT_BUILT_INS.first().id
        else prefs.getString(KEY_SELECTED_ID, DEFAULT_BUILT_INS.first().id).orEmpty().ifBlank { DEFAULT_BUILT_INS.first().id }

    fun saveSelectedId(id: String) {
        if (!::prefs.isInitialized) return
        prefs.edit().putString(KEY_SELECTED_ID, id.trim()).apply()
    }

    fun loadSelectedSectionId(): String =
        if (!::prefs.isInitialized) "mikan"
        else prefs.getString(KEY_SECTION_ID, "mikan").orEmpty().ifBlank { "mikan" }

    fun saveSelectedSectionId(id: String) {
        if (!::prefs.isInitialized) return
        prefs.edit().putString(KEY_SECTION_ID, id.trim()).apply()
    }

    fun loadMikanBaseUrl(): String =
        if (!::prefs.isInitialized) DEFAULT_MIKAN_URL
        else prefs.getString(KEY_MIKAN_URL, DEFAULT_MIKAN_URL).orEmpty().trim().trimEnd('/').ifBlank { DEFAULT_MIKAN_URL }

    fun saveMikanBaseUrl(url: String) {
        if (!::prefs.isInitialized) return
        val clean = url.trim().trimEnd('/').ifBlank { DEFAULT_MIKAN_URL }
        prefs.edit().putString(KEY_MIKAN_URL, clean).apply()
        com.cloud123.app.data.MikanApi.clearPreferredBase()
        revision += 1
    }

    fun loadHgemeBaseUrl(): String =
        if (!::prefs.isInitialized) DEFAULT_HGEME_URL
        else prefs.getString(KEY_HGEME_URL, DEFAULT_HGEME_URL).orEmpty().trim().ifBlank { DEFAULT_HGEME_URL }

    fun saveHgemeBaseUrl(url: String) {
        if (!::prefs.isInitialized) return
        val clean = url.trim().ifBlank { DEFAULT_HGEME_URL }
        prefs.edit().putString(KEY_HGEME_URL, clean).apply()
        revision += 1
    }

    fun loadWhatsLinkBaseUrl(): String =
        if (!::prefs.isInitialized) DEFAULT_WHATSLINK_URL
        else prefs.getString(KEY_WHATSLINK_URL, DEFAULT_WHATSLINK_URL).orEmpty().trim().trimEnd('/').ifBlank { DEFAULT_WHATSLINK_URL }

    fun saveWhatsLinkBaseUrl(url: String) {
        if (!::prefs.isInitialized) return
        val clean = url.trim().trimEnd('/').ifBlank { DEFAULT_WHATSLINK_URL }
        prefs.edit().putString(KEY_WHATSLINK_URL, clean).apply()
        revision += 1
    }

    fun isExtCatalogEnabled(): Boolean =
        ::prefs.isInitialized && prefs.getBoolean(KEY_EXT_CATALOG_ENABLED, false)

    fun saveExtCatalogEnabled(enabled: Boolean) {
        if (!::prefs.isInitialized) return
        prefs.edit().putBoolean(KEY_EXT_CATALOG_ENABLED, enabled).apply()
        revision += 1
    }

    fun loadExtCatalogName(): String =
        if (!::prefs.isInitialized) DEFAULT_EXT_CATALOG_NAME
        else prefs.getString(KEY_EXT_CATALOG_NAME, DEFAULT_EXT_CATALOG_NAME).orEmpty().trim().ifBlank { DEFAULT_EXT_CATALOG_NAME }

    fun saveExtCatalogName(name: String) {
        if (!::prefs.isInitialized) return
        val clean = name.trim().take(8).ifBlank { DEFAULT_EXT_CATALOG_NAME }
        prefs.edit().putString(KEY_EXT_CATALOG_NAME, clean).apply()
        revision += 1
    }

    fun loadExtCatalogBaseUrl(): String =
        if (!::prefs.isInitialized) ""
        else prefs.getString(KEY_EXT_CATALOG_URL, "").orEmpty().trim().trimEnd('/')

    fun saveExtCatalogBaseUrl(url: String) {
        if (!::prefs.isInitialized) return
        prefs.edit().putString(KEY_EXT_CATALOG_URL, url.trim().trimEnd('/')).apply()
        revision += 1
    }

    fun loadExtImageMirrorPrefix(): String =
        if (!::prefs.isInitialized) ""
        else prefs.getString(KEY_EXT_IMAGE_MIRROR_PREFIX, "").orEmpty().trim().trimEnd('/')

    fun saveExtImageMirrorPrefix(prefix: String) {
        if (!::prefs.isInitialized) return
        prefs.edit().putString(KEY_EXT_IMAGE_MIRROR_PREFIX, prefix.trim().trimEnd('/')).apply()
        revision += 1
    }

    fun isExtImageXorDecodeEnabled(): Boolean =
        ::prefs.isInitialized && prefs.getBoolean(KEY_EXT_IMAGE_XOR_DECODE, false)

    fun saveExtImageXorDecodeEnabled(enabled: Boolean) {
        if (!::prefs.isInitialized) return
        prefs.edit().putBoolean(KEY_EXT_IMAGE_XOR_DECODE, enabled).apply()
        revision += 1
    }

    @Volatile
    private var cachedPluginRaw: String? = null

    @Volatile
    private var cachedPluginParsed: com.cloud123.app.data.ExtSourcePlugin? = null

    fun loadExtPluginJson(): String =
        if (!::prefs.isInitialized) ""
        else prefs.getString(KEY_EXT_PLUGIN_JSON, "").orEmpty()

    fun saveExtPluginJson(json: String) {
        if (!::prefs.isInitialized) return
        cachedPluginRaw = null
        cachedPluginParsed = null
        prefs.edit().putString(KEY_EXT_PLUGIN_JSON, json.trim()).apply()
        revision += 1
    }

    fun loadExtPluginUrl(): String =
        if (!::prefs.isInitialized) ""
        else prefs.getString(KEY_EXT_PLUGIN_URL, "").orEmpty().trim()

    fun saveExtPluginUrl(url: String) {
        if (!::prefs.isInitialized) return
        prefs.edit().putString(KEY_EXT_PLUGIN_URL, url.trim()).apply()
        revision += 1
    }

    fun isExtPluginEnabled(): Boolean =
        ::prefs.isInitialized && prefs.getBoolean(KEY_EXT_PLUGIN_ENABLED, false) && loadExtPluginJson().isNotBlank()

    fun saveExtPluginEnabled(enabled: Boolean) {
        if (!::prefs.isInitialized) return
        prefs.edit().putBoolean(KEY_EXT_PLUGIN_ENABLED, enabled).apply()
        revision += 1
    }

    fun clearExtPlugin() {
        if (!::prefs.isInitialized) return
        cachedPluginRaw = null
        cachedPluginParsed = null
        prefs.edit()
            .remove(KEY_EXT_PLUGIN_JSON)
            .remove(KEY_EXT_PLUGIN_URL)
            .putBoolean(KEY_EXT_PLUGIN_ENABLED, false)
            .apply()
        revision += 1
    }

    internal fun cachedExtPlugin(raw: String): com.cloud123.app.data.ExtSourcePlugin? {
        if (cachedPluginRaw == raw) return cachedPluginParsed
        val parsed = runCatching { com.cloud123.app.data.ExtSourcePluginEngine.parse(raw) }.getOrNull()
        cachedPluginRaw = raw
        cachedPluginParsed = parsed
        return parsed
    }

    fun loadExtCatalogHistoryJson(): String =
        if (!::prefs.isInitialized) ""
        else prefs.getString(KEY_EXT_CATALOG_HISTORY, "").orEmpty()

    fun saveExtCatalogHistoryJson(json: String) {
        if (!::prefs.isInitialized) return
        prefs.edit().putString(KEY_EXT_CATALOG_HISTORY, json).apply()
        revision += 1
    }

    fun loadExtSearchHistoryJson(): String =
        if (!::prefs.isInitialized) ""
        else prefs.getString(KEY_EXT_SEARCH_HISTORY, "").orEmpty()

    fun saveExtSearchHistoryJson(json: String) {
        if (!::prefs.isInitialized) return
        prefs.edit().putString(KEY_EXT_SEARCH_HISTORY, json).apply()
        revision += 1
    }

    fun loadExtCatalogFavoritesJson(): String =
        if (!::prefs.isInitialized) ""
        else prefs.getString(KEY_EXT_CATALOG_FAVORITES, "").orEmpty()

    fun saveExtCatalogFavoritesJson(json: String) {
        if (!::prefs.isInitialized) return
        prefs.edit().putString(KEY_EXT_CATALOG_FAVORITES, json).apply()
        revision += 1
    }

    fun loadExtCatalogFollowedActorsJson(): String =
        if (!::prefs.isInitialized) ""
        else prefs.getString(KEY_EXT_CATALOG_FOLLOWED_ACTORS, "").orEmpty()

    fun saveExtCatalogFollowedActorsJson(json: String) {
        if (!::prefs.isInitialized) return
        prefs.edit().putString(KEY_EXT_CATALOG_FOLLOWED_ACTORS, json).apply()
        revision += 1
    }

    fun isExtTitleAutoTranslate(): Boolean =
        ::prefs.isInitialized && prefs.getBoolean(KEY_EXT_TITLE_AUTO_TRANSLATE, false)

    fun saveExtTitleAutoTranslate(enabled: Boolean) {
        if (!::prefs.isInitialized) return
        prefs.edit().putBoolean(KEY_EXT_TITLE_AUTO_TRANSLATE, enabled).apply()
        revision += 1
    }

    fun loadExtTitleCacheJson(): String =
        if (!::prefs.isInitialized) ""
        else prefs.getString(KEY_EXT_TITLE_CACHE, "").orEmpty()

    /** 标题缓存高频写入时不递增全局 revision，由 ExtTitleTranslator.cacheRevision 精确驱动刷新。 */
    fun saveExtTitleCacheJson(json: String) {
        if (!::prefs.isInitialized) return
        prefs.edit().putString(KEY_EXT_TITLE_CACHE, json).apply()
    }

    fun loadExtCatalogFollowedCollectionsJson(): String =
        if (!::prefs.isInitialized) ""
        else prefs.getString(KEY_EXT_CATALOG_FOLLOWED_COLLECTIONS, "").orEmpty()

    fun saveExtCatalogFollowedCollectionsJson(json: String) {
        if (!::prefs.isInitialized) return
        prefs.edit().putString(KEY_EXT_CATALOG_FOLLOWED_COLLECTIONS, json).apply()
        revision += 1
    }

    fun isExtCatalogGridMode(): Boolean =
        ::prefs.isInitialized && prefs.getBoolean(KEY_EXT_CATALOG_GRID_MODE, false)

    fun saveExtCatalogGridMode(grid: Boolean) {
        if (!::prefs.isInitialized) return
        prefs.edit().putBoolean(KEY_EXT_CATALOG_GRID_MODE, grid).apply()
        revision += 1
    }

    fun updateBuiltIn(id: String, baseUrl: String, enabled: Boolean) {
        if (!::prefs.isInitialized) return
        val overrides = parseOverrides(prefs.getString(KEY_OVERRIDES, "").orEmpty()).toMutableMap()
        overrides[id] = baseUrl.trim().trimEnd('/') to enabled
        val obj = JSONObject()
        overrides.forEach { (k, pair) ->
            obj.put(k, JSONObject().put("baseUrl", pair.first).put("enabled", pair.second))
        }
        prefs.edit().putString(KEY_OVERRIDES, obj.toString()).apply()
        revision += 1
    }

    fun saveCustomSource(source: ResourceSource) {
        if (!::prefs.isInitialized) return
        val current = parseCustomSources(prefs.getString(KEY_CUSTOM, "").orEmpty())
            .filterNot { it.id == source.id } + source.copy(builtIn = false)
        writeCustomSources(current)
    }

    fun deleteCustomSource(id: String) {
        if (!::prefs.isInitialized) return
        val current = parseCustomSources(prefs.getString(KEY_CUSTOM, "").orEmpty())
            .filterNot { it.id == id }
        writeCustomSources(current)
    }

    private val magnetStore by lazy { MagnetPlanStore(prefs) }

    internal fun loadMagnetPlan(): MagnetPlan? = if (::prefs.isInitialized) magnetStore.load() else null

    internal fun magnetFolder(provider: CloudProvider, namespace: String): MagnetFolder =
        magnetStore.folder(provider, namespace) ?: loadLastSaveFolder(provider, namespace).let { (id, name) ->
            MagnetFolder(namespace, id, name)
        }

    internal fun saveMagnetPlan(plan: MagnetPlan, folders: Map<CloudProvider, MagnetFolder>) =
        magnetStore.save(plan, folders)

    fun loadLastSaveProvider(): CloudProvider? {
        if (!::prefs.isInitialized) return null
        val raw = prefs.getString(KEY_LAST_SAVE_PROVIDER, "").orEmpty().trim()
        return CloudProvider.entries.firstOrNull { it.id == raw }
    }

    fun saveLastSaveProvider(provider: CloudProvider) {
        if (!::prefs.isInitialized) return
        prefs.edit().putString(KEY_LAST_SAVE_PROVIDER, provider.id).apply()
    }

    fun loadLastSaveFolder(provider: CloudProvider, accountNamespace: String): Pair<String, String> {
        val default = "0" to "根目录"
        if (!::prefs.isInitialized || accountNamespace.isBlank()) return default
        val raw = prefs.getString(KEY_LAST_SAVE_FOLDERS, "").orEmpty()
        if (raw.isBlank()) return default
        return runCatching {
            val obj = JSONObject(raw).optJSONObject("${provider.id}|$accountNamespace") ?: return@runCatching default
            val id = obj.optString("id").trim().ifBlank { "0" }
            val name = obj.optString("name").trim().ifBlank { if (id == "0") "根目录" else id }
            id to if (id == "0") "根目录" else name
        }.getOrDefault(default)
    }

    fun saveLastSaveFolder(provider: CloudProvider, accountNamespace: String, folderId: String, folderName: String) {
        if (!::prefs.isInitialized || accountNamespace.isBlank()) return
        val cleanId = folderId.trim().ifBlank { "0" }
        val cleanName = if (cleanId == "0") "根目录" else folderName.trim().ifBlank { cleanId }
        val root = runCatching {
            val existing = prefs.getString(KEY_LAST_SAVE_FOLDERS, "").orEmpty()
            if (existing.isBlank()) JSONObject() else JSONObject(existing)
        }.getOrDefault(JSONObject())
        root.put(
            "${provider.id}|$accountNamespace",
            JSONObject().put("id", cleanId).put("name", cleanName),
        )
        prefs.edit().putString(KEY_LAST_SAVE_FOLDERS, root.toString()).apply()
    }

    /** 提取站点域名作为人工验证会话 Cookie/UA 缓存键。 */
    fun verificationHostOf(urlOrHost: String): String {
        val clean = urlOrHost.trim()
        if (clean.isEmpty()) return ""
        val host = if (clean.contains("://")) {
            runCatching { URI(clean).host.orEmpty() }.getOrDefault("")
        } else {
            clean.substringBefore('/').substringBefore('?').substringBefore(':')
        }
        return host.trim().trimEnd('.').lowercase(Locale.ROOT)
    }

    fun loadSiteVerification(urlOrHost: String): SiteVerificationData? {
        if (!::prefs.isInitialized) return null
        val host = verificationHostOf(urlOrHost)
        if (host.isEmpty()) return null
        val raw = prefs.getString(KEY_SITE_VERIFICATION, "").orEmpty()
        if (raw.isBlank()) return null
        return runCatching {
            val obj = JSONObject(raw).optJSONObject(host) ?: return@runCatching null
            val cookie = obj.optString("cookie").trim()
            val ua = obj.optString("userAgent").trim()
            if (cookie.isEmpty() && ua.isEmpty()) null
            else SiteVerificationData(cookie = cookie, userAgent = ua, updatedAt = obj.optLong("updatedAt", 0L))
        }.getOrNull()
    }

    fun hasSiteVerification(urlOrHost: String): Boolean =
        loadSiteVerification(urlOrHost)?.cookie?.isNotBlank() == true

    fun saveSiteVerification(urlOrHost: String, cookie: String, userAgent: String) {
        if (!::prefs.isInitialized) return
        val host = verificationHostOf(urlOrHost)
        if (host.isEmpty()) return
        val cleanCookie = cookie.trim()
        val cleanUa = userAgent.trim()
        if (cleanCookie.isEmpty()) return
        val root = runCatching {
            val raw = prefs.getString(KEY_SITE_VERIFICATION, "").orEmpty()
            if (raw.isBlank()) JSONObject() else JSONObject(raw)
        }.getOrDefault(JSONObject())
        root.put(
            host,
            JSONObject()
                .put("cookie", cleanCookie)
                .put("userAgent", cleanUa)
                .put("updatedAt", System.currentTimeMillis()),
        )
        prefs.edit().putString(KEY_SITE_VERIFICATION, root.toString()).apply()
        revision += 1
    }

    fun clearSiteVerification(urlOrHost: String) {
        if (!::prefs.isInitialized) return
        val host = verificationHostOf(urlOrHost)
        if (host.isEmpty()) return
        val raw = prefs.getString(KEY_SITE_VERIFICATION, "").orEmpty()
        if (raw.isBlank()) return
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return
        if (!root.has(host)) return
        root.remove(host)
        prefs.edit().putString(KEY_SITE_VERIFICATION, root.toString()).apply()
        revision += 1
    }

    fun resetBuiltIns() {
        if (!::prefs.isInitialized) return
        prefs.edit()
            .remove(KEY_OVERRIDES)
            .remove(KEY_MIKAN_URL)
            .remove(KEY_HGEME_URL)
            .remove(KEY_WHATSLINK_URL)
            .apply()
        revision += 1
    }

    private fun writeCustomSources(list: List<ResourceSource>) {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(
                JSONObject()
                    .put("id", s.id)
                    .put("name", s.name.trim())
                    .put("baseUrl", s.baseUrl.trim().trimEnd('/'))
                    .put("parser", s.parser.id)
                    .put("enabled", s.enabled)
                    .put("template", s.searchUrlTemplate.trim()),
            )
        }
        prefs.edit().putString(KEY_CUSTOM, arr.toString()).apply()
        revision += 1
    }

    private fun parseOverrides(raw: String): Map<String, Pair<String, Boolean>> {
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            buildMap {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = obj.optJSONObject(k) ?: continue
                    put(k, v.optString("baseUrl") to v.optBoolean("enabled", true))
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun parseCustomSources(raw: String): List<ResourceSource> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    val name = obj.optString("name").trim()
                    val base = obj.optString("baseUrl").trim()
                    val template = obj.optString("template").trim()
                    if (id.isEmpty() || name.isEmpty() || (base.isEmpty() && template.isEmpty())) continue
                    add(
                        ResourceSource(
                            id = id,
                            name = name,
                            baseUrl = base,
                            parser = ResourceSiteParser.fromId(obj.optString("parser")),
                            enabled = obj.optBoolean("enabled", true),
                            builtIn = false,
                            searchUrlTemplate = template,
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
