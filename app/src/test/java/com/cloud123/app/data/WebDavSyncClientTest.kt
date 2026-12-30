package com.cloud123.app.data

import com.cloud123.app.core.WebDavSyncConfig
import com.cloud123.app.core.WebDavSyncConfigStore
import com.cloud123.app.core.WebDavSyncMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebDavSyncClientTest {

    @Test
    fun normalizesRemoteDirSafely() {
        assertEquals("/", WebDavSyncConfigStore.normalizeRemoteDir(""))
        assertEquals("/", WebDavSyncConfigStore.normalizeRemoteDir(" / ../ ./ "))
        assertEquals("/云合备份/手机", WebDavSyncConfigStore.normalizeRemoteDir("""云合备份\手机/"""))
        assertEquals("/a/b", WebDavSyncConfigStore.normalizeRemoteDir("/a/../b"))
    }

    @Test
    fun buildsUrlsWithChineseSegmentsAndTrailingSlashSafe() {
        val config = WebDavSyncConfig(
            mode = WebDavSyncMode.CLOUD123,
            serverUrl = "https://webdav.123pan.cn/webdav/",
            username = "13800000000",
            password = "secret",
            remoteDir = "/云合备份",
        )
        assertEquals(
            "https://webdav.123pan.cn/webdav/%E4%BA%91%E5%90%88%E5%A4%87%E4%BB%BD",
            WebDavSyncClient.buildDirUrl(config).toString(),
        )
        assertEquals(
            "https://webdav.123pan.cn/webdav/%E4%BA%91%E5%90%88%E5%A4%87%E4%BB%BD/yunhe-backup-20261230-120000.json",
            WebDavSyncClient.buildFileUrl(config, "yunhe-backup-20261230-120000.json").toString(),
        )

        val rootConfig = config.copy(remoteDir = "/")
        assertEquals(
            "https://webdav.123pan.cn/webdav/yunhe-backup-20261230-120000.json",
            WebDavSyncClient.buildFileUrl(rootConfig, "yunhe-backup-20261230-120000.json").toString(),
        )
    }

    @Test
    fun validatesBackupFileNamesAndAutoBackupRegex() {
        assertTrue(WebDavSyncClient.validBackupFileName("yunhe-backup-20261230-120000.json"))
        assertTrue(WebDavSyncClient.validBackupFileName("云合备份.json"))
        assertFalse(WebDavSyncClient.validBackupFileName("../secret.json"))
        assertFalse(WebDavSyncClient.validBackupFileName("dir/backup.json"))
        assertFalse(WebDavSyncClient.validBackupFileName("""dir\backup.json"""))
        assertFalse(WebDavSyncClient.validBackupFileName("notes.txt"))
        assertFalse(WebDavSyncClient.validBackupFileName(""))

        assertTrue(WebDavSyncClient.AUTO_BACKUP_FILE_REGEX.matches("yunhe-backup-20261230-120000.json"))
        assertFalse(WebDavSyncClient.AUTO_BACKUP_FILE_REGEX.matches("manual-backup.json"))
        assertFalse(WebDavSyncClient.AUTO_BACKUP_FILE_REGEX.matches("yunhe-backup-20261230-120000.json.bak"))
    }

    @Test
    fun parsesPropfindXmlAcrossNamespacesAndSortsNewestFirst() {
        val xml = """<?xml version="1.0" encoding="utf-8"?>
<D:multistatus xmlns:D="DAV:">
  <D:response>
    <D:href>/webdav/%E4%BA%91%E5%90%88%E5%A4%87%E4%BB%BD/</D:href>
    <D:propstat>
      <D:prop>
        <D:displayname>云合备份</D:displayname>
        <D:resourcetype><D:collection/></D:resourcetype>
      </D:prop>
      <D:status>HTTP/1.1 200 OK</D:status>
    </D:propstat>
  </D:response>
  <D:response>
    <D:href>/webdav/%E4%BA%91%E5%90%88%E5%A4%87%E4%BB%BD/subfolder.json/</D:href>
    <D:propstat>
      <D:prop>
        <D:resourcetype><D:collection/></D:resourcetype>
      </D:prop>
      <D:status>HTTP/1.1 200 OK</D:status>
    </D:propstat>
  </D:response>
  <D:response>
    <D:href>/webdav/%E4%BA%91%E5%90%88%E5%A4%87%E4%BB%BD/yunhe-backup-20261229-080000.json</D:href>
    <D:propstat>
      <D:prop>
        <D:getcontentlength>2048</D:getcontentlength>
        <D:getlastmodified>Tue, 29 Dec 2026 08:00:00 GMT</D:getlastmodified>
        <D:resourcetype/>
      </D:prop>
      <D:status>HTTP/1.1 200 OK</D:status>
    </D:propstat>
  </D:response>
  <D:response>
    <D:href>https://webdav.123pan.cn/webdav/%E4%BA%91%E5%90%88%E5%A4%87%E4%BB%BD/%E4%BA%91%E5%90%88%E6%89%8B%E5%8A%A8.json</D:href>
    <D:propstat>
      <D:prop>
        <D:getcontentlength>4096</D:getcontentlength>
        <D:getlastmodified>Wed, 30 Dec 2026 09:30:00 GMT</D:getlastmodified>
        <D:resourcetype/>
      </D:prop>
      <D:status>HTTP/1.1 200 OK</D:status>
    </D:propstat>
  </D:response>
  <D:response>
    <D:href>/webdav/%E4%BA%91%E5%90%88%E5%A4%87%E4%BB%BD/readme.txt</D:href>
    <D:propstat>
      <D:prop>
        <D:getcontentlength>10</D:getcontentlength>
        <D:resourcetype/>
      </D:prop>
      <D:status>HTTP/1.1 200 OK</D:status>
    </D:propstat>
  </D:response>
</D:multistatus>"""

        val entries = WebDavSyncClient.parsePropfindXml(xml, "/webdav/%E4%BA%91%E5%90%88%E5%A4%87%E4%BB%BD/")
        assertEquals(listOf("云合手动.json", "yunhe-backup-20261229-080000.json"), entries.map { it.name })
        assertEquals(4096L, entries[0].sizeBytes)
        assertEquals(2048L, entries[1].sizeBytes)
        assertTrue(entries[0].lastModifiedMs > entries[1].lastModifiedMs)
    }

    @Test
    fun parsesPropfindXmlWithDefaultNamespaceAndLowerPrefix() {
        val xml = """<?xml version="1.0" encoding="utf-8"?>
<multistatus xmlns="DAV:">
  <response>
    <href>/backup/yunhe-backup-20261230-010203.json</href>
    <propstat>
      <prop>
        <getcontentlength>512</getcontentlength>
        <getlastmodified>Wed, 30 Dec 2026 01:02:03 GMT</getlastmodified>
        <resourcetype/>
      </prop>
      <status>HTTP/1.1 200 OK</status>
    </propstat>
  </response>
</multistatus>"""

        val entries = WebDavSyncClient.parsePropfindXml(xml, "/backup/")
        assertEquals(1, entries.size)
        assertEquals("yunhe-backup-20261230-010203.json", entries.single().name)
        assertEquals(512L, entries.single().sizeBytes)
    }

    @Test(expected = Exception::class)
    fun rejectsDoctypeDeclarationToPreventXxe() {
        val xxe = """<?xml version="1.0" encoding="utf-8"?>
<!DOCTYPE foo [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
<D:multistatus xmlns:D="DAV:"><D:response><D:href>/backup/a.json</D:href></D:response></D:multistatus>"""
        WebDavSyncClient.parsePropfindXml(xxe, "/backup/")
    }

    @Test
    fun handlesBomAndPercentEncodingCaseMismatchInPropfindXml() {
        val xml = "\uFEFF" + """<?xml version="1.0" encoding="utf-8"?>
<D:multistatus xmlns:D="DAV:">
  <D:response>
    <D:href>/webdav/%e4%ba%91%e5%90%88%e5%a4%87%e4%bb%bd/</D:href>
    <D:propstat>
      <D:prop><D:displayname>云合备份</D:displayname></D:prop>
      <D:status>HTTP/1.1 200 OK</D:status>
    </D:propstat>
  </D:response>
  <D:response>
    <D:href>/webdav/%e4%ba%91%e5%90%88%e5%a4%87%e4%bb%bd/yunhe-backup-20261230-180000.json</D:href>
    <D:propstat>
      <D:prop>
        <D:getcontentlength>1024</D:getcontentlength>
        <D:resourcetype/>
      </D:prop>
      <D:status>HTTP/1.1 200 OK</D:status>
    </D:propstat>
  </D:response>
</D:multistatus>"""

        val entries = WebDavSyncClient.parsePropfindXml(xml, "/webdav/%E4%BA%91%E5%90%88%E5%A4%87%E4%BB%BD/")
        assertEquals(listOf("yunhe-backup-20261230-180000.json"), entries.map { it.name })
    }
}
