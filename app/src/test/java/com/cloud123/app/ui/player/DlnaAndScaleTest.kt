package com.cloud123.app.ui.player

import com.cloud123.app.core.FillMode
import com.cloud123.app.data.DlnaCaster
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DlnaAndScaleTest {

    @Test
    fun scalePresetsMatchExpectedOptions() {
        assertEquals(
            listOf("适应屏幕", "裁剪全屏", "拉伸全屏", "4:3", "5:4", "16:9", "16:10"),
            VIDEO_SCALE_PRESETS.map { it.label },
        )
    }

    @Test
    fun switchingFromCropOrStretchOrFixedRatioBackToFitRestoresNaturalRatio() {
        val natural = computeNaturalAspectRatio(1920, 804, pixelWidthHeightRatio = 1f, unappliedRotationDegrees = 0)
        assertEquals(1920f / 804f, natural, 0.001f)

        val crop = resolveVideoViewport(FillMode.CROP, "", natural)
        assertEquals(VideoResizeKind.ZOOM, crop.resizeKind)
        assertEquals(natural, crop.frameAspectRatio, 0.001f)

        val backToFit = resolveVideoViewport(FillMode.FIT, "", natural)
        assertEquals(VideoResizeKind.FIT, backToFit.resizeKind)
        assertEquals(natural, backToFit.frameAspectRatio, 0.001f)

        val stretch = resolveVideoViewport(FillMode.STRETCH, "", natural)
        assertEquals(VideoResizeKind.FILL, stretch.resizeKind)
        assertEquals(natural, stretch.frameAspectRatio, 0.001f)

        val ratio43 = resolveVideoViewport(FillMode.FIT, "4:3", natural)
        assertEquals(VideoResizeKind.FIT, ratio43.resizeKind)
        assertEquals(4f / 3f, ratio43.frameAspectRatio, 0.001f)

        val ratio54 = resolveVideoViewport(FillMode.FIT, "5:4", natural)
        assertEquals(5f / 4f, ratio54.frameAspectRatio, 0.001f)

        val ratio1610 = resolveVideoViewport(FillMode.FIT, "16:10", natural)
        assertEquals(16f / 10f, ratio1610.frameAspectRatio, 0.001f)

        val restoredAgain = resolveVideoViewport(FillMode.FIT, "", natural)
        assertEquals(VideoResizeKind.FIT, restoredAgain.resizeKind)
        assertEquals(natural, restoredAgain.frameAspectRatio, 0.001f)
    }

    @Test
    fun naturalAspectRatioHandlesRotationAndAnamorphicPixels() {
        val rotated = computeNaturalAspectRatio(1920, 1080, pixelWidthHeightRatio = 1f, unappliedRotationDegrees = 90)
        assertEquals(1080f / 1920f, rotated, 0.001f)

        val anamorphic = computeNaturalAspectRatio(720, 480, pixelWidthHeightRatio = 32f / 27f, unappliedRotationDegrees = 0)
        assertEquals(16f / 9f, anamorphic, 0.01f)

        assertEquals(0f, computeNaturalAspectRatio(0, 1080), 0.001f)
    }

    @Test
    fun dlnaParsesSsdpLocationAndDeviceDescriptionXml() {
        val ssdp = "HTTP/1.1 200 OK\r\n" +
            "CACHE-CONTROL: max-age=1800\r\n" +
            "location: http://192.168.5.88:49152/description.xml\r\n" +
            "ST: urn:schemas-upnp-org:service:AVTransport:1\r\n\r\n"
        assertEquals("http://192.168.5.88:49152/description.xml", DlnaCaster.parseSsdpLocation(ssdp))
        assertNull(DlnaCaster.parseSsdpLocation("HTTP/1.1 200 OK\r\nST: upnp:rootdevice\r\n\r\n"))

        val xml = """
            <root xmlns="urn:schemas-upnp-org:device-1-0">
              <device>
                <friendlyName>客厅小米电视</friendlyName>
                <manufacturer>Xiaomi</manufacturer>
                <modelName>MiTV-AXSO0</modelName>
                <UDN>uuid:abc-123</UDN>
                <serviceList>
                  <service>
                    <serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>
                    <controlURL>/upnp/control/render</controlURL>
                  </service>
                  <service>
                    <serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
                    <controlURL>/upnp/control/avtransport</controlURL>
                  </service>
                </serviceList>
              </device>
            </root>
        """.trimIndent()
        val device = DlnaCaster.parseDeviceDescription(xml, "http://192.168.5.88:49152/description.xml")
        assertNotNull(device)
        assertEquals("客厅小米电视", device!!.name)
        assertEquals("Xiaomi", device.manufacturer)
        assertEquals("http://192.168.5.88:49152/upnp/control/avtransport", device.controlUrl)
        assertEquals("192.168.5.88", device.host)
    }

    @Test
    fun dlnaSoapEscapesXmlAndParsesTimesAndFaults() {
        val soap = DlnaCaster.buildSetUriSoap(
            mediaUrl = "https://cdn.example.com/v.mkv?a=1&b=2",
            title = "Show <S01E01> & \"Bonus\"",
            mimeType = DlnaCaster.guessVideoMime("Show.mkv", "https://cdn.example.com/v.mkv"),
        )
        assertTrue(soap.contains("a=1&amp;b=2"))
        assertTrue(soap.contains("video/x-matroska"))
        assertTrue(soap.contains("SetAVTransportURI"))
        assertTrue(soap.contains("&amp;lt;S01E01&amp;gt;"))

        assertEquals("01:02:03", DlnaCaster.formatDlnaTime(3_723_000L))
        assertEquals(3_723_000L, DlnaCaster.parseDlnaTime("01:02:03.450"))
        assertEquals(0L, DlnaCaster.parseDlnaTime("NOT_IMPLEMENTED"))

        val pos = DlnaCaster.parsePositionInfo("<RelTime>00:12:30</RelTime><TrackDuration>01:40:00</TrackDuration>")
        assertEquals(750_000L, pos.positionMs)
        assertEquals(6_000_000L, pos.durationMs)

        assertEquals("Media format unsupported", DlnaCaster.parseSoapFault("<errorDescription>Media format unsupported</errorDescription>"))
        assertEquals("PAUSED_PLAYBACK", DlnaCaster.parseTransportState("<CurrentTransportState>paused_playback</CurrentTransportState>"))
        assertEquals("", DlnaCaster.parseTransportState("<OtherTag>PLAYING</OtherTag>"))
    }

    @Test
    fun dlnaRejectsNonLanAndNonHttpUrls() {
        assertTrue(DlnaCaster.isSafeLanUrl("http://192.168.1.50:49152/desc.xml"))
        assertTrue(DlnaCaster.isSafeLanUrl("http://10.0.0.12:8080/ctrl"))
        assertTrue(DlnaCaster.isSafeLanUrl("http://172.16.5.4/ctrl"))
        assertTrue(DlnaCaster.isSafeLanUrl("https://169.254.10.20/ctrl"))
        assertTrue(DlnaCaster.isSafeLanUrl("http://[fe80::1]:8080/ctrl"))
        assertTrue(DlnaCaster.isSafeLanUrl("http://[fd12:3456:789a::1]/ctrl"))

        assertTrue(!DlnaCaster.isSafeLanUrl("http://127.0.0.1:8080/ctrl"))
        assertTrue(!DlnaCaster.isSafeLanUrl("http://[::1]:8080/ctrl"))
        assertTrue(!DlnaCaster.isSafeLanUrl("http://[::ffff:127.0.0.1]:8080/ctrl"))
        assertTrue(!DlnaCaster.isSafeLanUrl("http://8.8.8.8/ctrl"))
        assertTrue(!DlnaCaster.isSafeLanUrl("http://localhost:8080/ctrl"))
        assertTrue(!DlnaCaster.isSafeLanUrl("http://192.168.1.1.evil.com/ctrl"))
        assertTrue(!DlnaCaster.isSafeLanUrl("file:///etc/passwd"))
        assertTrue(!DlnaCaster.isSafeLanUrl("ftp://192.168.1.5/file"))
    }
}
