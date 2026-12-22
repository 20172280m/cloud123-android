package com.cloud123.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MikanApiTest {
    @Test
    fun parsesHomeSeasonsAndDayGroups() {
        val html = """
            <html><body>
              <div class="sk-col date-text">2026 秋</div>
              <a data-year="2027" data-season="冬">冬季番组</a>
              <a data-year="2026" data-season="秋">秋季番组</a>
              <div class="sk-bangumi" data-dayofweek="0">
                <ul class="list-inline an-ul">
                  <li>
                    <span data-src="/images/Bangumi/202610/abc.jpg?width=400&amp;height=400&amp;format=webp" data-bangumiid="4063"></span>
                    <div class="an-info"><div class="an-info-group">
                      <div class="date-text">2026/12/20 更新</div>
                      <a href="/Home/Bangumi/4063" class="an-text" title="魔法少女育成计划">魔法少女育成计划</a>
                    </div></div>
                  </li>
                </ul>
              </div>
              <div class="sk-bangumi" data-dayofweek="1">
                <ul class="list-inline an-ul">
                  <li>
                    <span data-src="/images/Bangumi/202610/def.jpg" data-bangumiid="4090"></span>
                    <div class="an-info"><div class="an-info-group">
                      <div class="date-text">2026/12/21 更新</div>
                      <a href="/Home/Bangumi/4090" class="an-text" title="百妖谱">百妖谱</a>
                    </div></div>
                  </li>
                </ul>
              </div>
            </body></html>
        """.trimIndent()
        val data = MikanApi.parseMikanHomeHtml(html, "https://mikanani.me")
        assertEquals(2026, data.currentSeason?.year)
        assertEquals("秋", data.currentSeason?.season)
        assertEquals(2, data.seasons.size)
        // Monday (1) comes before Sunday (0)
        assertEquals(listOf(1, 0), data.dayGroups.map { it.dayOfWeek })
        assertEquals("周一", data.dayGroups[0].label)
        assertEquals("https://mikanani.me/images/Bangumi/202610/def.jpg", data.dayGroups[0].items[0].coverUrl)
        assertEquals("周日", data.dayGroups[1].label)
        assertEquals("2026/12/20 更新", data.dayGroups[1].items[0].updateText)
    }

    @Test
    fun parsesSearchHtmlBangumisAndEpisodes() {
        val html = """
            <html><body>
              <ul class="an-ul">
                <li>
                  <a href="/Home/Bangumi/2335">
                    <span data-src="/images/Bangumi/202012/0de4153a.jpg?width=400&amp;height=400&amp;format=webp"></span>
                    <div class="an-info"><div class="an-text" title="进击的巨人 最终季">进击的巨人 最终季</div></div>
                  </a>
                </li>
              </ul>
              <table>
                <tr>
                  <td><input class="js-magnet-checkbox" /></td>
                  <td>
                    <a class="magnet-link-wrap" href="/Home/Episode/c2018b52e9e0dd17dd378ed8ff7b28e3717fdaa2">[7³ACG] 进击的巨人</a>
                    <a data-clipboard-text="magnet:?xt=urn:btih:c2018b52e9e0dd17dd378ed8ff7b28e3717fdaa2&amp;tr=http://t.example/announce"></a>
                  </td>
                  <td>3.6 GB</td>
                  <td>2026/08/11 18:47</td>
                </tr>
              </table>
            </body></html>
        """.trimIndent()
        val res = MikanApi.parseMikanSearchHtml(html, "https://mikanani.me", "进击", "https://mikanani.me/Home/Search?searchstr=进击")
        assertEquals(1, res.bangumis.size)
        assertEquals("2335", res.bangumis[0].id)
        assertEquals(1, res.episodes.size)
        assertTrue(res.episodes[0].magnet.contains("&tr="))
        assertEquals("3.6 GB", res.episodes[0].sizeText)
        assertEquals("2026/08/11 18:47", res.episodes[0].dateText)
    }

    @Test
    fun parsesDetailWithSubgroupTables() {
        val html = """
            <html><body>
              <div class="bangumi-poster" style="background-image: url('/images/Bangumi/202610/eb8f3663.jpg?width=400&height=560');"></div>
              <p class="bangumi-title">魔法少女育成计划 restart <a class="mikan-rss" href="/RSS/Bangumi?bangumiId=4063">RSS</a></p>
              <p class="bangumi-info">放送日期：星期日</p>
              <p class="header2-desc">测试简介内容。</p>
              <div class="subgroup-text" id="370">
                <a href="/Home/PublishGroup/370">LoliHouse</a>
                <a class="mikan-rss" href="/RSS/Bangumi?bangumiId=4063&subgroupid=370">RSS</a>
              </div>
              <table class="table">
                <tr>
                  <td><input type="checkbox" /></td>
                  <td>
                    <a class="magnet-link-wrap" href="/Home/Episode/ad151dbc850a35332f40a61213d100563c706d9a">[LoliHouse] Episode 11</a>
                    <a data-clipboard-text="magnet:?xt=urn:btih:ad151dbc850a35332f40a61213d100563c706d9a"></a>
                  </td>
                  <td>717.1 MB</td>
                  <td>2026/12/18 21:43</td>
                </tr>
              </table>
            </body></html>
        """.trimIndent()
        val detail = MikanApi.parseMikanDetailHtml(html, "https://mikanani.me", "4063", "https://mikanani.me/Home/Bangumi/4063")
        assertEquals("魔法少女育成计划 restart", detail.title)
        assertEquals("https://mikanani.me/images/Bangumi/202610/eb8f3663.jpg?width=400&height=560", detail.coverUrl)
        assertEquals("测试简介内容。", detail.description)
        assertEquals(1, detail.subgroups.size)
        assertEquals("LoliHouse", detail.subgroups[0].name)
        assertEquals(1, detail.episodes.size)
        assertEquals("370", detail.episodes[0].subgroupId)
        assertEquals("717.1 MB", detail.episodes[0].sizeText)
    }

    @Test
    fun parsesRssSearchXmlFallback() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <rss version="2.0"><channel><title>Search</title>
              <item>
                <title>[ANi] Demo - 01</title>
                <link>https://mikanani.me/Home/Episode/2223c73e730ca6658f4ababd32ccda846396aa48</link>
                <torrent xmlns="https://mikanani.me/0.1/">
                  <contentLength>1073741824</contentLength>
                  <pubDate>2026-12-20T10:15:00</pubDate>
                </torrent>
                <enclosure type="application/x-bittorrent" length="1073741824" url="https://mikanani.me/Download/20261220/2223c73e730ca6658f4ababd32ccda846396aa48.torrent" />
              </item>
            </channel></rss>
        """.trimIndent()
        val items = MikanApi.parseMikanRssSearchXml(xml, "https://mikanani.me")
        assertEquals(1, items.size)
        assertEquals("magnet:?xt=urn:btih:2223c73e730ca6658f4ababd32ccda846396aa48", items[0].magnet)
        assertEquals("1.00GB", items[0].sizeText)
        assertEquals("2026-12-20 10:15", items[0].dateText)
    }

    @Test
    fun candidateBasesIncludeOfficialMirrorFallback() {
        assertEquals(
            listOf("https://mikanani.me", "https://mikanime.tv"),
            MikanApi.candidateBases("https://mikanani.me/", preferredBase = null),
        )
        assertEquals(
            listOf("https://mikanime.tv", "https://mikanani.me"),
            MikanApi.candidateBases("https://mikanime.tv", preferredBase = null),
        )
        assertEquals(
            listOf("https://mikanime.tv", "https://mikanani.me"),
            MikanApi.candidateBases("https://mikanani.me", preferredBase = "https://mikanime.tv"),
        )
        assertEquals(
            listOf("https://custom.example.com"),
            MikanApi.candidateBases("https://custom.example.com/", preferredBase = "https://mikanime.tv"),
        )
    }

    @Test
    fun parsesReleaseTagsFromFansubTitles() {
        val t1 = "[星塔汉化组] 冷淡的佐藤同学只对我撒娇 Shiotaiou no Satou-san ga Ore ni dake Amai - 11 [WebRip 1080p AVC 8bit AAC MP4][简日内嵌]"
        assertEquals(
            listOf("1080P", "WEB-Rip", "简日", "AVC", "MP4"),
            parseMikanReleaseTags(t1).map { it.label },
        )

        val t2 = "[黒ネズミたち] 百妖谱·京师篇（日配版） / Fairies Album Season 3 (Japanese Dub) - 10 [1080p]"
        assertEquals(
            listOf("1080P", "日配"),
            parseMikanReleaseTags(t2).map { it.label },
        )

        val t3 = "[LoliHouse] 葬送的芙莉莲 - 28 [WebRip 1080p HEVC-10bit AAC][简繁内封字幕].mkv"
        assertEquals(
            listOf("1080P", "WEB-Rip", "简繁", "HEVC", "10bit", "MKV"),
            parseMikanReleaseTags(t3).map { it.label },
        )

        val t4 = "[ANi] School Days - 01 [2160P][WEB-DL][HDR][CHT].mp4"
        assertEquals(
            listOf("4K", "WEB-DL", "繁中", "HDR", "MP4"),
            parseMikanReleaseTags(t4).map { it.label },
        )
    }
}
