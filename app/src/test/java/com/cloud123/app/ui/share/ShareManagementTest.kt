package com.cloud123.app.ui.share

import com.cloud123.app.core.CloudProvider
import com.cloud123.app.data.ShareApi
import com.cloud123.app.data.ShareRecord
import com.cloud123.app.data.baidu.BaiduMappers
import com.cloud123.app.data.guangya.GuangyaMappers
import com.cloud123.app.data.pan115.Pan115Mappers
import com.cloud123.app.data.pikpak.PikPakMappers
import com.cloud123.app.data.quark.QuarkMappers
import com.cloud123.app.data.shareCount
import io.github.nihildigit.pikpak.ShareSummary
import io.github.nihildigit.pikpak.ShareStatus
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class ShareManagementTest {
    private fun obj(value: String) = Json.parseToJsonElement(value).jsonObject
    private fun record(id: String, saves: Int?) = ShareRecord(
        shareId = id, shareName = "example", shareKey = "example", sharePwd = "", fileCount = 1,
        createdAt = 1000L, previewCount = null, downloadCount = null, saveCount = saves,
    )

    @Test fun refreshKeepsVisibleRecordsAndSearchAndBlocksRepeatedPulls() {
        val old = ShareListState(records = listOf(record("a", 2)), loading = false, hasMore = true,
            keyword = "example", filter = ShareStatusFilter.ACTIVE, sort = ShareSortMode.MOST_SAVED,
            loadingMore = true, loadMoreError = "retry")
        assertTrue(old.canRefresh)
        val during = old.beginLoad(keepVisible = true)
        assertFalse(during.canRefresh)
        assertTrue(during.refreshing)
        assertFalse(during.loading || during.loadingMore)
        assertEquals(old.records, during.records)
        assertEquals(old.filter, during.filter)
        assertEquals(old.sort, during.sort)
        assertEquals(old.keyword, during.keyword)
        assertTrue(during.hasMore)
        assertTrue(during.loadMoreError.isEmpty())
        assertTrue(during.copy(refreshing = false).canRefresh)
        val newSearch = old.beginLoad(keepVisible = false)
        assertTrue(newSearch.loading && !newSearch.refreshing && newSearch.records.isEmpty())
    }

    @Test fun emptyAndErrorSupportRefreshButSelectionAndDialogsDoNot() {
        val empty = ShareListState(loading = false)
        assertTrue(empty.canRefresh)
        assertTrue(empty.copy(error = "offline").canRefresh)
        assertFalse(empty.copy(selecting = true).canRefresh)
        assertFalse(empty.copy(loading = true).canRefresh)
        assertFalse(empty.copy(busy = true).canRefresh)
        assertFalse(empty.copy(detail = record("a", 1)).canRefresh)
    }

    @Test fun explicitZeroIsDifferentFromAbsentOrInvalid() {
        val row = obj("""{"PreviewCount":0,"SaveCount":"0","bad":-1,"unknown":null,"empty":""}""")
        assertEquals(0, row.shareCount("PreviewCount"))
        assertEquals(0, row.shareCount("bad", "SaveCount"))
        assertNull(row.shareCount("DownloadCount", "bad", "unknown", "empty"))
    }

    @Test fun onlyValid115ReceivesCountAsTransfers() {
        val row = Pan115Mappers.toShareRecord(obj("""{"share_code":"example","file_count":2,"folder_count":1,"file_size":"7000000000","receive_code":"abcd","skip_login_down_flow":888,"have_vio_file":1,"receive_count":0}"""))!!
        assertEquals(listOf("已接收" to 0), row.visibleCounts())
        assertEquals(3, row.fileCount)
        assertEquals(7000000000L, row.sizeBytes)
        assertEquals("https://115cdn.com/s/example?password=abcd",row.url)
        assertFalse(row.plainUrl.contains("abcd"))
        assertEquals(listOf(ShareSortMode.NEWEST, ShareSortMode.MOST_SAVED),summarizeShares(listOf(row)).sorts)
        assertTrue(Pan115Mappers.toShareRecord(obj("""{"share_code":"abc","have_vio_file":1}"""))!!.visibleCounts().isEmpty())
    }

    @Test fun baiduUsesRealDimensionsAndOnePasscode() {
        val row = BaiduMappers.toShareRecord(obj("""{"shareId":12,"shortlink":"https://pan.baidu.com/s/1abc?pwd=abcd","passwd":"abcd","tCnt":3,"dCnt":"0","vCnt":23}"""))!!
        assertEquals(listOf("转存" to 3,"下载" to 0,"浏览" to 23),row.visibleCounts())
        assertEquals("https://pan.baidu.com/s/1abc?pwd=abcd",row.url)
        assertEquals("https://pan.baidu.com/s/1abc",row.plainUrl)
    }

    @Test fun quarkOmitsPlaceholderSavesDownloadsAndUniqueUsers() {
        val row = QuarkMappers.toShareRecord(obj("""{"share_id":"s1","click_pv":-1,"visit_user_count":7,"download_pv":0,"save_pv":0,"size":"123"}"""))!!
        assertTrue(row.visibleCounts().isEmpty())
        assertNull(row.saveCount)
        assertNull(row.downloadCount)
        assertNull(row.previewCount)
        val summary = summarizeShares(listOf(row))
        assertNull(summary.totalSaves)
        assertNull(summary.totalDownloads)
        assertEquals(listOf(ShareSortMode.NEWEST), summary.sorts)
        assertEquals(123L, row.sizeBytes)
    }

    @Test fun guangyaOnlyEnrichesReturnedValues() {
        val initial = GuangyaMappers.toShareRecord(obj("""{"shareId":"x","browseCount":7,"downloadType":2}"""))!!
        assertEquals(listOf("浏览" to 7), initial.visibleCounts())
        val enriched = GuangyaMappers.mergeShareSummary(initial,obj("""{"data":{"restoreCount":0,"downloadCount":-1}}"""))
        assertEquals(listOf("转存" to 0,"浏览" to 7), enriched.visibleCounts())
    }

    @Test fun pikpakHasNoPlaceholderDownloads() {
        val row = PikPakMappers.toShareRecord(ShareSummary(shareId="a",shareStatus=ShareStatus.OK,viewCount="0",restoreCount="8",passCode="1234"))
        assertEquals(listOf("转存" to 8,"浏览" to 0),row.visibleCounts())
        assertEquals(CloudProvider.PIKPAK,row.provider)
        assertTrue(row.copyText.contains("提取码：1234"))
    }

    @Test fun partialTotalsUnavailableSortAndCsv() {
        val rows = listOf(record("missing",null),record("zero",0),record("known",5))
        val summary = summarizeShares(rows)
        assertEquals(5L,summary.totalSaves)
        assertTrue(summary.partial)
        assertNull(summary.totalDownloads)
        assertFalse(ShareSortMode.MOST_VIEWED in summary.sorts)
        assertEquals(listOf("known","zero","missing"),filterAndSortShares(rows,ShareStatusFilter.ALL,ShareSortMode.MOST_SAVED).map{it.shareId})
        assertEquals(listOf("","",""),ShareApi.buildCsv(rows).lines()[1].split(',').subList(4,7))
        assertEquals(listOf("","","0"),ShareApi.buildCsv(rows).lines()[2].split(',').subList(4,7))
    }
}
