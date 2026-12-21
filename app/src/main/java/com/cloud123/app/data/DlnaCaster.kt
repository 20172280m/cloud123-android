package com.cloud123.app.data

import android.content.Context
import android.net.wifi.WifiManager
import com.cloud123.app.core.ApiException
import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.core.Http
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet6Address
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

data class DlnaDevice(
    val id: String,
    val name: String,
    val manufacturer: String,
    val model: String,
    val controlUrl: String,
    val host: String,
)

data class DlnaPositionInfo(
    val positionMs: Long,
    val durationMs: Long,
)

/**
 * Pure-Kotlin DLNA / UPnP AVTransport discovery & casting helper (no Play Services required).
 * Works over local Wi-Fi with smart TVs, set-top boxes, Kodi, Dangbei, LeCast, etc.
 */
object DlnaCaster {
    private const val SSDP_ADDRESS = "239.255.255.250"
    private const val SSDP_PORT = 1900
    private const val AV_TRANSPORT_SERVICE = "urn:schemas-upnp-org:service:AVTransport:1"
    private const val MEDIA_RENDERER_DEVICE = "urn:schemas-upnp-org:device:MediaRenderer:1"
    private val SOAP_MEDIA_TYPE = "text/xml; charset=\"utf-8\"".toMediaType()

    private const val MAX_RESPONSE_BYTES = 1 * 1024 * 1024
    private val IPV4_LITERAL_REGEX = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$")

    private val dlnaHttp by lazy {
        Http.client.newBuilder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .writeTimeout(4, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    suspend fun discoverDevices(context: Context, timeoutMs: Int = 2600): List<DlnaDevice> =
        withContext(Dispatchers.IO) {
            val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val multicastLock = runCatching {
                wifiManager?.createMulticastLock("cloud123-dlna")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }.getOrNull()

            val locations = linkedSetOf<String>()
            try {
                DatagramSocket().use { socket ->
                    socket.broadcast = true
                    socket.soTimeout = 450
                    val group = InetAddress.getByName(SSDP_ADDRESS)
                    val targets = listOf(AV_TRANSPORT_SERVICE, MEDIA_RENDERER_DEVICE)
                    repeat(2) {
                        for (st in targets) {
                            coroutineContext.ensureActive()
                            val payload = buildMSearchRequest(st).toByteArray(Charsets.US_ASCII)
                            val packet = DatagramPacket(payload, payload.size, group, SSDP_PORT)
                            runCatching { socket.send(packet) }
                        }
                    }

                    val deadline = System.currentTimeMillis() + timeoutMs.coerceIn(1000, 6000)
                    val buffer = ByteArray(4096)
                    while (System.currentTimeMillis() < deadline) {
                        coroutineContext.ensureActive()
                        val packet = DatagramPacket(buffer, buffer.size)
                        try {
                            socket.receive(packet)
                            val text = String(packet.data, 0, packet.length, Charsets.UTF_8)
                            parseSsdpLocation(text)?.let { loc ->
                                if (isSafeLanUrl(loc)) {
                                    locations += loc
                                }
                            }
                        } catch (_: SocketTimeoutException) {
                            // Continue until deadline
                        }
                    }
                }
            } finally {
                runCatching {
                    if (multicastLock?.isHeld == true) multicastLock.release()
                }
            }

            if (locations.isEmpty()) return@withContext emptyList()

            coroutineScope {
                locations.take(24).map { location ->
                    async {
                        try {
                            fetchDeviceDescription(location)
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (_: Exception) {
                            null
                        }
                    }
                }.awaitAll()
                    .filterNotNull()
                    .distinctBy { it.controlUrl }
                    .sortedBy { it.name.lowercase(Locale.ROOT) }
            }
        }

    private suspend fun fetchDeviceDescription(location: String): DlnaDevice? {
        if (!isSafeLanUrl(location)) return null
        val req = Request.Builder().url(location).get().build()
        return CancellableHttp.use(dlnaHttp.newCall(req)) { res, _ ->
            if (!res.isSuccessful) return@use null
            val xml = readBoundedText(res.body)
            if (xml.isBlank()) return@use null
            parseDeviceDescription(xml, location)
        }
    }

    suspend fun castMedia(device: DlnaDevice, url: String, title: String, mimeType: String) {
        val cleanUrl = url.trim()
        require(cleanUrl.startsWith("http://", true) || cleanUrl.startsWith("https://", true)) {
            "当前播放地址不支持 DLNA 投屏"
        }
        sendSoap(device, "SetAVTransportURI", buildSetUriSoap(cleanUrl, title, mimeType))
        sendSoap(device, "Play", buildSimpleSoap("Play", extraBody = "<Speed>1</Speed>"))
    }

    suspend fun play(device: DlnaDevice) {
        sendSoap(device, "Play", buildSimpleSoap("Play", extraBody = "<Speed>1</Speed>"))
    }

    suspend fun pause(device: DlnaDevice) {
        sendSoap(device, "Pause", buildSimpleSoap("Pause"))
    }

    suspend fun stop(device: DlnaDevice) {
        sendSoap(device, "Stop", buildSimpleSoap("Stop"))
    }

    suspend fun seek(device: DlnaDevice, positionMs: Long) {
        val target = formatDlnaTime(positionMs)
        sendSoap(
            device,
            "Seek",
            buildSimpleSoap("Seek", extraBody = "<Unit>REL_TIME</Unit><Target>$target</Target>"),
        )
    }

    suspend fun getPositionInfo(device: DlnaDevice): DlnaPositionInfo {
        val xml = sendSoap(device, "GetPositionInfo", buildSimpleSoap("GetPositionInfo"))
        return parsePositionInfo(xml)
    }

    suspend fun getTransportInfo(device: DlnaDevice): String {
        val xml = sendSoap(device, "GetTransportInfo", buildSimpleSoap("GetTransportInfo"))
        return parseTransportState(xml)
    }

    private suspend fun sendSoap(device: DlnaDevice, action: String, bodyXml: String): String {
        if (!isSafeLanUrl(device.controlUrl)) {
            throw ApiException("无效的投屏设备控制地址")
        }
        val req = Request.Builder()
            .url(device.controlUrl)
            .header("SOAPACTION", "\"$AV_TRANSPORT_SERVICE#$action\"")
            .header("Content-Type", "text/xml; charset=\"utf-8\"")
            .post(bodyXml.toRequestBody(SOAP_MEDIA_TYPE))
            .build()
        return CancellableHttp.use(dlnaHttp.newCall(req)) { res, _ ->
            val text = readBoundedText(res.body)
            if (!res.isSuccessful) {
                val fault = parseSoapFault(text)
                throw ApiException(fault ?: "投屏设备响应异常（HTTP ${res.code}）", res.code)
            }
            text
        }
    }

    private fun readBoundedText(body: ResponseBody?, maxBytes: Int = MAX_RESPONSE_BYTES): String {
        val stream = body?.byteStream() ?: return ""
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        stream.use {
            while (true) {
                val read = it.read(buf)
                if (read <= 0) break
                if (out.size() + read > maxBytes) {
                    throw ApiException("投屏设备响应过大，已拒绝读取")
                }
                out.write(buf, 0, read)
            }
        }
        return out.toString(Charsets.UTF_8.name())
    }

    internal fun isSafeLanUrl(rawUrl: String): Boolean {
        val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
        if (scheme != "http" && scheme != "https") return false
        val rawHost = uri.host?.trim()?.trim('[', ']')?.substringBefore('%') ?: return false
        if (rawHost.isEmpty()) return false
        val ipv4Match = IPV4_LITERAL_REGEX.matchEntire(rawHost)
        if (ipv4Match != null) {
            val octets = (1..4).map { ipv4Match.groupValues[it].toIntOrNull() ?: return false }
            return isLanIpv4(octets[0], octets[1], octets[2], octets[3])
        }
        if (':' !in rawHost) return false
        val addr = runCatching { InetAddress.getByName(rawHost) }.getOrNull() as? Inet6Address ?: return false
        if (addr.isLoopbackAddress || addr.isAnyLocalAddress || addr.isMulticastAddress) return false
        val bytes = addr.address
        if (bytes.size == 16 &&
            (0 until 10).all { bytes[it].toInt() == 0 } &&
            bytes[10] == 0xFF.toByte() && bytes[11] == 0xFF.toByte()
        ) {
            return isLanIpv4(
                bytes[12].toInt() and 0xFF,
                bytes[13].toInt() and 0xFF,
                bytes[14].toInt() and 0xFF,
                bytes[15].toInt() and 0xFF,
            )
        }
        val isUla = (bytes[0].toInt() and 0xFE) == 0xFC
        return addr.isLinkLocalAddress || addr.isSiteLocalAddress || isUla
    }

    private fun isLanIpv4(a: Int, b: Int, c: Int, d: Int): Boolean {
        if (a !in 0..255 || b !in 0..255 || c !in 0..255 || d !in 0..255) return false
        return a == 10 ||
            (a == 172 && b in 16..31) ||
            (a == 192 && b == 168) ||
            (a == 169 && b == 254)
    }

    internal fun buildMSearchRequest(searchTarget: String): String =
        "M-SEARCH * HTTP/1.1\r\n" +
            "HOST: $SSDP_ADDRESS:$SSDP_PORT\r\n" +
            "MAN: \"ssdp:discover\"\r\n" +
            "MX: 2\r\n" +
            "ST: $searchTarget\r\n\r\n"

    internal fun parseSsdpLocation(response: String): String? {
        val match = Regex("(?im)^LOCATION\\s*:\\s*(\\S+)\\s*$").find(response) ?: return null
        return match.groupValues[1].trim().takeIf { it.isNotEmpty() }
    }

    internal fun parseDeviceDescription(xml: String, baseUrl: String): DlnaDevice? {
        val serviceBlocks = Regex("(?is)<(?:[a-z0-9_]+:)?service\\b[^>]*>(.*?)</(?:[a-z0-9_]+:)?service>")
            .findAll(xml)
            .map { it.groupValues[1] }
            .toList()
        val avBlock = serviceBlocks.firstOrNull { block ->
            val st = extractTag(block, "serviceType").orEmpty()
            st.contains("AVTransport", ignoreCase = true)
        } ?: return null

        val rawControl = extractTag(avBlock, "controlURL")?.trim().orEmpty()
        if (rawControl.isEmpty()) return null
        val resolvedControl = try {
            URI(baseUrl).resolve(rawControl).toString()
        } catch (_: Exception) {
            return null
        }
        if (!isSafeLanUrl(resolvedControl)) return null

        val name = extractTag(xml, "friendlyName")?.trim().orEmpty().ifBlank { "未知投屏设备" }
        val manufacturer = extractTag(xml, "manufacturer")?.trim().orEmpty()
        val model = extractTag(xml, "modelName")?.trim().orEmpty()
        val udn = extractTag(xml, "UDN")?.trim().orEmpty().ifBlank { resolvedControl }
        val host = runCatching { URI(resolvedControl).host.orEmpty() }.getOrDefault("")
        return DlnaDevice(
            id = udn,
            name = name,
            manufacturer = manufacturer,
            model = model,
            controlUrl = resolvedControl,
            host = host,
        )
    }

    internal fun buildSetUriSoap(mediaUrl: String, title: String, mimeType: String): String {
        val cleanMime = mimeType.ifBlank { "video/mp4" }
        val safeTitle = xmlEscape(title.ifBlank { "Video" })
        val safeUrl = xmlEscape(mediaUrl)
        val didl = "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" " +
            "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" " +
            "xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">" +
            "<item id=\"0\" parentID=\"-1\" restricted=\"1\">" +
            "<dc:title>$safeTitle</dc:title>" +
            "<upnp:class>object.item.videoItem</upnp:class>" +
            "<res protocolInfo=\"http-get:*:$cleanMime:*\">$safeUrl</res>" +
            "</item></DIDL-Lite>"
        return buildSimpleSoap(
            action = "SetAVTransportURI",
            extraBody = "<CurrentURI>$safeUrl</CurrentURI>" +
                "<CurrentURIMetaData>${xmlEscape(didl)}</CurrentURIMetaData>",
        )
    }

    internal fun buildSimpleSoap(action: String, instanceId: Int = 0, extraBody: String = ""): String =
        "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
            "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" " +
            "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">" +
            "<s:Body>" +
            "<u:$action xmlns:u=\"$AV_TRANSPORT_SERVICE\">" +
            "<InstanceID>$instanceId</InstanceID>" +
            extraBody +
            "</u:$action>" +
            "</s:Body></s:Envelope>"

    internal fun parsePositionInfo(xml: String): DlnaPositionInfo {
        val rel = parseDlnaTime(extractTag(xml, "RelTime").orEmpty())
        val dur = parseDlnaTime(extractTag(xml, "TrackDuration").orEmpty())
        return DlnaPositionInfo(positionMs = rel, durationMs = dur)
    }

    internal fun parseTransportState(xml: String): String =
        extractTag(xml, "CurrentTransportState")?.trim()?.uppercase(Locale.ROOT).orEmpty()

    internal fun parseSoapFault(xml: String): String? =
        extractTag(xml, "errorDescription")?.trim()?.takeIf { it.isNotEmpty() }
            ?: extractTag(xml, "faultstring")?.trim()?.takeIf { it.isNotEmpty() }

    internal fun formatDlnaTime(ms: Long): String {
        val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
    }

    internal fun parseDlnaTime(raw: String): Long {
        val clean = raw.trim()
        if (clean.isEmpty() || clean.equals("NOT_IMPLEMENTED", ignoreCase = true)) return 0L
        val main = clean.substringBefore('.')
        val parts = main.split(':')
        if (parts.size != 3) return 0L
        val h = parts[0].toLongOrNull() ?: return 0L
        val m = parts[1].toLongOrNull() ?: return 0L
        val s = parts[2].toLongOrNull() ?: return 0L
        if (h < 0 || m < 0 || s < 0) return 0L
        return (h * 3600L + m * 60L + s) * 1000L
    }

    internal fun guessVideoMime(fileName: String, url: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
            .ifBlank { url.substringBefore('?').substringAfterLast('.', "").lowercase(Locale.ROOT) }
        return when (ext) {
            "mkv" -> "video/x-matroska"
            "mov" -> "video/quicktime"
            "webm" -> "video/webm"
            "avi" -> "video/x-msvideo"
            "ts", "m2ts" -> "video/mp2t"
            "flv" -> "video/x-flv"
            "m3u8" -> "application/x-mpegURL"
            else -> "video/mp4"
        }
    }

    internal fun xmlEscape(text: String): String = buildString(text.length + 16) {
        for (ch in text) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(ch)
            }
        }
    }

    private fun extractTag(xml: String, tagName: String): String? {
        val regex = Regex("(?is)<(?:[a-z0-9_]+:)?${Regex.escape(tagName)}\\b[^>]*>(.*?)</(?:[a-z0-9_]+:)?${Regex.escape(tagName)}>")
        return regex.find(xml)?.groupValues?.getOrNull(1)
    }
}
