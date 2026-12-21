package com.cloud123.app.data.zy

import com.cloud123.app.AppGraph
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.data.BoundedInput
import com.cloud123.app.data.SharedLinkRef
import com.cloud123.app.data.parseSharedLinkForProvider
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.util.concurrent.TimeUnit

internal data class Film(val id: Long, val title: String, val kind: String, val url: String,
                         val year: String = "", val poster: String = "") {
    val label get() = if (kind == "tv") "剧集" else "电影"
}
internal data class PanResource(val id: Long, val title: String, val detail: String, val points: String,
                                val note: String, val author: String, val date: String)

/** 公开检索和站内登录分离。公开 HTTP 客户端不带云盘请求头，不随重定向跨站。 */
internal object ZySite {
    const val HOME = "https://www.zy4k.com"
    const val MEMBER = "$HOME/member/submit/"
    private const val API = "$HOME/wp-json/wp/v2"
    private val web = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).followRedirects(false).build()
    private val details = Semaphore(4)

    fun sameSite(url: String): Boolean {
        val u = url.toHttpUrlOrNull() ?: return false
        return u.isHttps && u.port == 443 && u.host in setOf("www.zy4k.com", "zy4k.com") && u.username.isEmpty() && u.password.isEmpty()
    }

    private suspend fun read(url: String): String = withContext(Dispatchers.IO) {
        var address = url
        repeat(4) {
            ensureActive()
            require(sameSite(address)) { "影片地址不属于臻影" }
            val request = Request.Builder().url(address).build()
            web.newCall(request).execute().use { response ->
                if (response.isRedirect) {
                    address = request.url.resolve(response.header("Location").orEmpty())?.toString() ?: error("无效跳转")
                } else {
                    check(response.isSuccessful) { "臻影返回 HTTP ${response.code}" }
                    val input = response.body?.byteStream() ?: error("站点没有返回内容")
                    return@withContext BoundedInput.read(input, 4_194_304L) { ensureActive() }.toString(Charsets.UTF_8)
                }
            }
        }
        error("影片页面跳转次数过多")
    }

    suspend fun search(keyword: String): List<Film> = withContext(Dispatchers.IO) {
        val url = requireNotNull("$API/search".toHttpUrlOrNull()).newBuilder()
            .addQueryParameter("search", keyword.trim().take(120))
            .addQueryParameter("subtype[]", "zy_movie").addQueryParameter("subtype[]", "zy_tv")
            .addQueryParameter("per_page", "20").build()
        val rows = JSONArray(read(url.toString()))
        (0 until minOf(rows.length(), 20)).mapNotNull { i ->
            val row = rows.optJSONObject(i) ?: return@mapNotNull null
            val kind = when (row.optString("subtype")) { "zy_tv" -> "tv"; "zy_movie" -> "movie"; else -> return@mapNotNull null }
            val film = Film(row.optLong("id"), Jsoup.parse(row.optString("title")).text(), kind, row.optString("url"))
            film.takeIf { it.id > 0 && sameSite(it.url) }
        }.distinctBy { it.id }
    }

    suspend fun enrich(film: Film): Film = details.withPermit {
        val embed = JSONObject(read("$API/zy_${film.kind}/${film.id}?_embed=1")).optJSONObject("_embedded") ?: return@withPermit film
        val poster = embed.optJSONArray("wp:featuredmedia")?.optJSONObject(0)?.optString("source_url").orEmpty()
        val groups = embed.optJSONArray("wp:term") ?: JSONArray()
        var year = ""
        for (i in 0 until groups.length()) {
            val terms = groups.optJSONArray(i) ?: continue
            for (j in 0 until terms.length()) {
                val item = terms.optJSONObject(j) ?: continue
                if (item.optString("taxonomy") == "zy_year") year = item.optString("name")
            }
        }
        film.copy(year = year, poster = poster.takeIf { it.toHttpUrlOrNull()?.isHttps == true }.orEmpty())
    }

    suspend fun resources(film: Film) = withContext(Dispatchers.IO) { parseCards(read(film.url)) }

    internal fun parseCards(html: String): List<PanResource> = Jsoup.parse(html)
        .select("article.zy-pan-card[data-pan-type=pan123]").mapNotNull { el ->
            val id = el.attr("data-pan-id").toLongOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
            PanResource(id, el.attr("data-pan-title"), el.attr("data-pan-subtitle"), el.select(".zy-pan-points").text(),
                el.select(".zy-pan-note").text(), el.select(".zy-pan-user").text(), el.select(".zy-pan-date").text())
        }.distinctBy { it.id }

    fun ref(data: JSONObject): SharedLinkRef {
        val ref = parseSharedLinkForProvider(data.optString("url"), CloudProvider.CLOUD123) ?: error("站点返回的链接不是 123 云盘分享")
        val code = data.optString("code").takeIf { it.matches(Regex("[A-Za-z0-9]{1,16}")) }.orEmpty()
        return ref.copy(sharePwd = ref.sharePwd.ifBlank { code })
    }

    suspend fun save(ref: SharedLinkRef, destination: String): Int {
        val target = destination.toLongOrNull()?.takeIf { it >= 0 } ?: error("转存目录无效")
        val token = AppGraph.auth.requireToken()
        val api = AppGraph.sharedLinks
        val list = api.listAll(ref, "0")
        check(list.isNotEmpty()) { "分享内没有可转存的内容" }
        AppGraph.auth.ensureCurrent(token)
        val task = api.save(ref, list, target.toString())
        api.awaitSave(task)
        AppGraph.auth.ensureCurrent(token)
        return list.size
    }
}
