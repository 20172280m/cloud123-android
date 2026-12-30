package com.cloud123.app.data

import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedVideoResolverTest {
    private val ref = SharedLinkRef("fixture", "")
    private val video = SharedLinkFile("37", "episode.mkv", false, 4096, "fixture")
    private val headers = mapOf(
        "User-Agent" to "test",
        "Referer" to "https://www.123pan.com/",
        "Accept-Encoding" to "identity",
    )
    private val mp4 = byteArrayOf(0, 0, 0, 24) + "ftypisom".toByteArray()
    private val noPlayInfo: suspend (Map<String, String>) -> JsonObject? = {
        throw AssertionError("不应查询在线播放")
    }

    private fun resolver(reply: (Request) -> Response.Builder): SharedVideoResolver {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertEquals("GET", request.method)
            assertEquals(headers["User-Agent"], request.header("User-Agent"))
            assertEquals(headers["Referer"], request.header("Referer"))
            assertEquals("identity", request.header("Accept-Encoding"))
            assertTrue(request.header("Range") in listOf(null, "bytes=0-"))
            assertNull(request.header("Authorization"))
            assertNull(request.header("Cookie"))
            assertTrue(request.isHttps)
            reply(request).request(request).message("test").protocol(Protocol.HTTP_1_1).build()
        }.build()
        return SharedVideoResolver(client, headers)
    }

    private suspend fun SharedVideoResolver.resolve(url: String, size: Long) =
        resolve(listOf(requireNotNull(sharedDownloadAddress(url))), size)

    private fun response(text: String, code: Int = 200) =
        Response.Builder().code(code).body(text.toResponseBody())

    @Test fun unwrapsParamsAndFollowsJsonAndRelativeRedirectsWithoutLeakingTheWrapper() = runBlocking {
        val dispatch = "https://dispatch.example.org/start?q=a%2Bb%2Fc%3D"
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(dispatch.toByteArray())
        val outer = "https://share.example.org/download-v2?params=$encoded"
        val final = "https://cdn.example.org/video?s=a%2Bb%2Fc%3D"
        var calls = 0
        val resolver = resolver { request ->
            when (++calls) {
                1 -> {
                    assertEquals(dispatch, request.url.toString())
                    assertEquals(headers["Referer"], request.header("Referer"))
                    response("""{"data":{"redirect_url":"https://cdn.example.org/download"}}""")
                }
                2 -> response("", 302).header("Location", "/video?s=a%2Bb%2Fc%3D")
                3 -> {
                    assertEquals(final, request.url.toString())
                    assertNull(request.header("Range"))
                    Response.Builder().code(206).header("Content-Range", "bytes 0-11/4096")
                        .body(mp4.toResponseBody())
                }
                else -> error("不应继续跳转")
            }
        }
        val result = resolver.resolve(outer, video.size)
        assertEquals(3, calls)
        assertEquals(final, result.url)
        assertEquals("video/mp4", result.mimeType)
        assertEquals(headers, result.headers)
        assertFalse(result.toString().contains(final))
    }

    @Test fun previewResponseTriggersExactlyOneRefreshForTheChosenFile() = runBlocking {
        val listed = video.copy(downloadUrl = "http://example.org/preview")
        val requests = mutableListOf<String>()
        val resolver = resolver { request ->
            requests += request.url.encodedPath
            if (request.url.encodedPath == "/preview") response("  <!doctype html><title>preview</title>")
            else Response.Builder().code(206).header("Content-Range", "bytes 0-3/4096")
                .body(byteArrayOf(0x1a, 0x45, 0xdf.toByte(), 0xa3.toByte()).toResponseBody())
        }
        var downloads = 0
        val result = verifiedSharedVideo(ref, listed, false, resolver::resolve, noPlayInfo) { body ->
            downloads++
            assertEquals("37", body.stringAny("FileID"))
            assertFalse("SharePwd" in body)
            buildJsonObject { put("DownloadURL", "https://example.org/file") }
        }
        assertEquals(listOf("/preview", "/file"), requests)
        assertEquals(1, downloads)
        assertEquals("video/x-matroska", result.mimeType)
        assertEquals(headers, result.headers)
    }

    @Test fun forbiddenGetRetriesOpenRangeAndPreservesSeekHeadersInMedia3() = runBlocking {
        val seen = mutableListOf<String?>()
        val resolver = resolver { request ->
            seen += request.header("Range")
            when (seen.size) {
                1 -> response("denied", 403)
                2 -> response("", 307).header("Location", "http://cdn.example.org/video?a=1%2B2")
                else -> Response.Builder().code(206).header("Content-Range", "bytes 0-11/4096")
                    .header("Content-Type", "application/json").body(mp4.toResponseBody())
            }
        }
        val result = resolver.resolve("https://dispatch.example.org/video", video.size)
        assertEquals(listOf(null, "bytes=0-", "bytes=0-"), seen)
        assertEquals("https://cdn.example.org/video?a=1%2B2", result.url)
        assertEquals("video/mp4", result.mimeType)
        assertEquals(headers + ("Range" to "bytes=0-"), result.headers)

        val playback = sharedPlaybackHttp(OkHttpClient(), result.headers).newBuilder()
            .addInterceptor { chain ->
                val request = chain.request()
                assertEquals(listOf("identity"), request.headers("Accept-Encoding"))
                assertEquals("test", request.header("User-Agent"))
                assertEquals(headers["Referer"], request.header("Referer"))
                assertNull(request.header("Authorization"))
                assertNull(request.header("Cookie"))
                response("").request(request).message("test").protocol(Protocol.HTTP_1_1).build()
            }.build()
        for (range in listOf(null, "bytes=1024-", "bytes=300-499")) {
            val request = Request.Builder().url(result.url).header("Accept-Encoding", "identity")
                .apply { if (range != null) header("Range", range) }.build()
            playback.newCall(request).execute().use {
                assertEquals(listOf(range ?: "bytes=0-"), it.request.headers("Range"))
            }
        }
    }

    @Test fun dispatchNodesPreferNativeHttpsAndFailOverWithoutRefreshingTheShare() = runBlocking {
        val nodes = """{"downloadPath":"/f?v=a%2Bb%3D","dispatchList":[
            {"prefix":"http://upgraded.example.org"},
            {"prefix":"https://bad.example.org/"},
            {"Prefix":"https://bad.example.org"},
            {"Prefix":"https://good.example.org"}
        ]}"""
        for (viaRedirect in listOf(false, true)) {
            val attempts = mutableListOf<String>()
            val resolver = resolver { request ->
                attempts += request.url.host
                when (request.url.host) {
                    "dispatch.example.org" -> response("""{"data":$nodes}""")
                    "bad.example.org" -> response("denied", 403)
                    "good.example.org" -> {
                        assertNull(request.header("Range"))
                        assertEquals("v=a%2Bb%3D", request.url.encodedQuery)
                        Response.Builder().code(200).body(mp4.toResponseBody())
                    }
                    else -> error("不应使用明文候选")
                }
            }
            var downloads = 0
            val result = verifiedSharedVideo(ref, video.copy(size = mp4.size.toLong()), false, resolver::resolve, noPlayInfo) {
                downloads++
                if (viaRedirect) buildJsonObject { put("DownloadURL", "https://dispatch.example.org/start") }
                else Json.parseToJsonElement(nodes).jsonObject
            }
            assertEquals(1, downloads)
            assertEquals(listOf("bad.example.org", "bad.example.org", "good.example.org"), attempts.takeLast(3))
            assertEquals("https://good.example.org/f?v=a%2Bb%3D", result.url)
            assertNull(result.headers["Range"])
        }
    }

    @Test fun aDeniedWrappedTargetCanStillUseTheOriginalDispatcher() = runBlocking {
        val inner = Base64.getEncoder().encodeToString("https://expired.example.org/signed".toByteArray())
        val outer = "https://download.example.org/download-v2?params=$inner"
        val final = "https://cdn.example.org/media?params=$inner"
        val resolver = resolver { request ->
            when (request.url.host) {
                "expired.example.org" -> response("", 403)
                "download.example.org" -> response("""{"DownloadURL":"","downloadUrl":"$final"}""")
                "cdn.example.org" -> Response.Builder().code(200).body(mp4.toResponseBody())
                else -> error("未知节点")
            }
        }
        assertEquals(final, resolver.resolve(outer, mp4.size.toLong()).url)
    }

    @Test fun v2FileNodesPrecedeThePageAndReadLongJsonWithoutChangingTheSignature() = runBlocking {
        val final = "https://cdn.example.org/movie?part=a%2Bb%2Fc%3D"
        val attempts = mutableListOf<String>()
        val resolver = resolver { request ->
            attempts += request.url.host
            when (request.url.host) {
                "dispatch.example.org" -> response("""{"extra":"${"x".repeat(9000)}","data":{"redirect_url":"$final"}}""")
                "cdn.example.org" -> Response.Builder().code(200).body(mp4.toResponseBody())
                else -> throw AssertionError("原文件可用时不访问包装页")
            }
        }
        val found = verifiedSharedVideo(ref, video.copy(size = mp4.size.toLong()), false, resolver::resolve, noPlayInfo) {
            Json.parseToJsonElement("""{
                "DownloadURL":"https://page.example.org/download-v2",
                "downloadPath":"/dispatch","dispatchList":[{"prefix":"https://dispatch.example.org"}]
            }""").jsonObject
        }
        assertEquals(listOf("dispatch.example.org", "cdn.example.org"), attempts)
        assertEquals(final, found.url)
    }

    @Test fun fourHtmlNodesFallBackToTheSelectedSharesHlsAndItsAlternateLine() = runBlocking {
        val paths = mutableListOf<String>()
        val resolver = resolver { request ->
            paths += request.url.encodedPath
            when (request.url.encodedPath) {
                "/page" -> response("<!DOCTYPE html><title>private</title>").header("Content-Type", "text/html")
                "/first" -> response("GIF89a").header("Content-Type", "image/gif")
                "/stream" -> response("#EXTM3U\n#EXT-X-TARGETDURATION:8\n#EXTINF:8,\nsegment.ts")
                else -> throw AssertionError("不应请求无权限或未就绪的线路")
            }
        }
        var playRequests = 0
        var downloads = 0
        val result = verifiedSharedVideo(ref.copy(sharePwd = "example"), video, false, resolver::resolve, { query ->
            playRequests++
            assertEquals(mapOf(
                "fileId" to "37", "etag" to "fixture", "size" to "4096", "from" to "1", "shareKey" to "fixture",
            ), query)
            Json.parseToJsonElement("""{
                "status":254,"videoConf":{"resolutionList":["720p"]},"video_play_info":[
                  {"resolution":"1080p","url":"https://example.org/excluded"},
                  {"resolution":"720p","status":1,"url":"https://example.org/loading"},
                  {"resolution":"720p","status":255,"url":"https://example.org/first","dispatch_info":{
                     "downloadPath":"/stream?a=1%2B2%3D","dispatchList":[{"prefix":"https://cdn.example.org/"}]
                  }}
                ]
            }""").jsonObject
        }) { body ->
            downloads++
            assertEquals("example", body.stringAny("SharePwd"))
            Json.parseToJsonElement("""{"downloadPath":"/page","dispatchList":[
                "https://one.example.org","https://two.example.org","https://three.example.org","https://four.example.org"
            ]}""").jsonObject
        }
        assertEquals(1, downloads)
        assertEquals(1, playRequests)
        assertEquals(List(4) { "/page" } + listOf("/first", "/stream"), paths)
        assertEquals("https://cdn.example.org/stream?a=1%2B2%3D", result.url)
        assertEquals("application/x-mpegURL", result.mimeType)
        assertEquals(headers, result.headers)
    }

    @Test fun streamOnlyResponsesMustBeAvailableAndNotPreviewLimited() = runBlocking {
        val calls = mutableListOf<String>()
        val resolver = resolver { request ->
            calls += request.url.encodedPath
            response("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=500000\nlow.m3u8")
        }
        suspend fun attempt(status: Int, purchased: Boolean) = verifiedSharedVideo(ref, video, true, resolver::resolve, {
            Json.parseToJsonElement("""{
                "status":$status,"isPlaytimeLimited":true,"isPurchased":$purchased,
                "video_play_info":[{"url":"init"},{"url":"https://example.org/playlist"}]
            }""").jsonObject
        }) { buildJsonObject {} }
        for ((status, purchased) in listOf(3 to true, 255 to false)) {
            val failure = runCatching { attempt(status, purchased) }.exceptionOrNull()
            assertTrue(failure is SharedVideoError)
            assertTrue("在线播放" in failure!!.message.orEmpty())
        }
        assertTrue(calls.isEmpty())
        assertEquals("https://example.org/playlist", attempt(255, true).url)
        assertEquals(listOf("/playlist"), calls)
    }

    @Test fun quotaAndPlaybackFailuresAreLocalAndCancellationStopsFallback() = runBlocking {
        val resolver = resolver { response("<html>private</html>") }
        val quota = runCatching {
            verifiedSharedVideo(ref, video, false, resolver::resolve, noPlayInfo) {
                throw com.cloud123.app.core.ApiException("private", 5112)
            }
        }.exceptionOrNull()
        assertTrue("流量不足" in quota?.message.orEmpty())
        val failure = runCatching {
            verifiedSharedVideo(ref, video, false, resolver::resolve, {
                throw com.cloud123.app.core.ApiException("private", 11022)
            }) { buildJsonObject { put("DownloadURL", "https://example.org/private") } }
        }.exceptionOrNull()
        val message = failure?.message.orEmpty()
        for (part in listOf("原文件", "HTML", "在线播放", "流量不足", "11022")) assertTrue(message, part in message)
        for (part in listOf("private", "example.org", "fixture")) assertFalse(part in message)
        val cancelled = runCatching {
            verifiedSharedVideo(ref, video, false, resolver::resolve, { throw CancellationException() }) { null }
        }.exceptionOrNull()
        assertTrue(cancelled is CancellationException)
    }

    @Test fun diagnosticIsLocalAndDistinguishesAnUpgradedRedirectFromTheShareApi() = runBlocking {
        val resolver = resolver { request ->
            if (request.url.host == "first.example.org") {
                response("", 302).header("Location", "http://node.example.org/hidden?secret=private")
            } else response("<Error><Code>SignatureDoesNotMatch</Code>private</Error>", 403)
        }
        val failure = runCatching {
            verifiedSharedVideo(ref, video.copy(downloadUrl = "https://first.example.org/file"), false, resolver::resolve, noPlayInfo) {
                throw com.cloud123.app.core.ApiException("private", 401)
            }
        }.exceptionOrNull()
        assertTrue(failure is SharedVideoError)
        val message = failure!!.message.orEmpty()
        for (expected in listOf("调度第1跳", "HTTP 转 HTTPS", "HTTP 403", "签名不匹配", "分享取链", "401")) {
            assertTrue(message, expected in message)
        }
        for (secret in listOf("example.org", "hidden", "private", "secret", "<Error>")) assertFalse(secret in message)
    }

    @Test fun aBranchingDispatchHasOneRequestBudget() = runBlocking {
        var calls = 0
        val resolver = resolver {
            calls++
            response("""{"redirectUrl":"/a$calls","downloadUrl":"/b$calls"}""")
        }
        val failure = runCatching { resolver.resolve("https://example.org/media", video.size) }.exceptionOrNull()
        assertTrue(failure is SharedVideoError)
        assertTrue(calls in 1..12)
    }

    @Test fun rejectsNonVideoAndWrongFileEvenOnHttpSuccess() = runBlocking {
        val invalid = listOf(
            response("""{"code":403,"message":"private error"}"""),
            response("Access Denied"),
            response("<Error>private error</Error>"),
            response("GIF89a"),
            response(""),
            response("private error", 403),
            Response.Builder().code(206).header("Content-Range", "bytes 100-111/4096").body(mp4.toResponseBody()),
            Response.Builder().code(206).header("Content-Range", "bytes 0-11/9999").body(mp4.toResponseBody()),
            Response.Builder().code(200).body(mp4.toResponseBody()),
        )
        for (reply in invalid) {
            val error = runCatching {
                resolver { reply }.resolve("https://example.org/media", video.size)
            }.exceptionOrNull()
            assertTrue(error is SharedVideoError)
            assertFalse(error!!.message.orEmpty().contains("private"))
        }
    }

    @Test fun supportsAnHlsManifestAtAnExtensionlessAddress() = runBlocking {
        val resolver = resolver { response("#EXTM3U\n#EXT-X-VERSION:3\n#EXTINF:5,\nseg1.ts") }
        val result = resolver.resolve("https://example.org/media", video.size)
        assertEquals("application/x-mpegURL", result.mimeType)
    }

    @Test fun invalidUrlsRedirectLoopsAndCancellationDoNotRetryIndefinitely() = runBlocking {
        for (value in listOf("https://name@example.org/file", "file:///tmp/media", "https://example.org/a?trade_key=thumb")) {
            assertNull(sharedDownloadAddress(value))
        }
        var calls = 0
        val resolver = resolver {
            calls++
            response("", 302).header("Location", "/media")
        }
        val loop = runCatching { resolver.resolve("https://example.org/media", video.size) }.exceptionOrNull()
        assertTrue(loop is SharedVideoError)
        assertEquals(1, calls)
        val listed = video.copy(downloadUrl = "https://example.org/old")
        var downloads = 0
        val cancel = runCatching {
            verifiedSharedVideo(ref, listed, false, { _, _ -> throw CancellationException() }, noPlayInfo) {
                downloads++
                null
            }
        }.exceptionOrNull()
        assertTrue(cancel is CancellationException)
        assertEquals(0, downloads)
        val failed = runCatching {
            verifiedSharedVideo(ref, listed, true, resolver::resolve, { null }) {
                downloads++
                buildJsonObject { put("DownloadURL", "https://example.org/media") }
            }
        }.exceptionOrNull()
        assertTrue(failed is SharedVideoError)
        assertEquals(1, downloads)
    }
}
