package com.cloud123.app.data

import com.cloud123.app.core.EmbyCredentialStore
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmbyApiTest {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Test
    fun normalizeServerUrlHandlesLanPortAndPublicDomain() {
        assertEquals("http://192.168.1.10:8096", EmbyCredentialStore.normalizeServerUrl("192.168.1.10:8096/"))
        assertEquals("http://localhost:8096", EmbyCredentialStore.normalizeServerUrl("localhost:8096"))
        assertEquals("http://emby.local:8096/emby", EmbyCredentialStore.normalizeServerUrl("emby.local:8096/emby/"))
        assertEquals("https://emby.example.com", EmbyCredentialStore.normalizeServerUrl("emby.example.com/"))
        assertEquals("https://emby.example.com/emby", EmbyCredentialStore.normalizeServerUrl("https://emby.example.com/emby/"))
        assertEquals("http://emby.example.com", EmbyCredentialStore.normalizeServerUrl("http://emby.example.com/"))
        assertEquals("", EmbyCredentialStore.normalizeServerUrl("   "))
    }

    @Test
    fun parseServerInfoUsersAndAuthResponse() {
        val (name, ver) = EmbyApi.parseServerInfo("""{"ServerName":"飞牛 Emby","Version":"4.8.10.0"}""")
        assertEquals("飞牛 Emby", name)
        assertEquals("4.8.10.0", ver)

        val usersJson = """
            [
              {"Id":"u1","Name":"disabledAdmin","Policy":{"IsDisabled":true,"IsAdministrator":true}},
              {"Id":"u2","Name":"guest","Policy":{"IsDisabled":false,"IsAdministrator":false}},
              {"Id":"u3","Name":"owner","Policy":{"IsDisabled":false,"IsAdministrator":true}}
            ]
        """.trimIndent()
        assertEquals("u3", EmbyApi.parsePreferredUserId(usersJson))

        val auth = EmbyApi.parseAuthenticateResponse(
            """{"AccessToken":"tok_abc","User":{"Id":"u9","Name":"alice"}}""",
        )
        assertNotNull(auth)
        assertEquals("tok_abc", auth!!.accessToken)
        assertEquals("u9", auth.userId)
        assertEquals("alice", auth.username)
    }

    @Test
    fun parseIndexPageExtractsProviderIdsCaseInsensitively() {
        val raw = """
            {
              "TotalRecordCount": 2,
              "Items": [
                {
                  "Id": "m1",
                  "Name": "泥面人",
                  "OriginalTitle": "Clayface",
                  "Type": "Movie",
                  "ProductionYear": 2026,
                  "ProviderIds": {"Tmdb": "1399999", "Imdb": "TT34987654"}
                },
                {
                  "Id": "s1",
                  "Name": "国民Quiz",
                  "OriginalTitle": "Quiztopia",
                  "Type": "Series",
                  "ProductionYear": 2026,
                  "ProviderIds": {"tmdb": "298888"}
                }
              ]
            }
        """.trimIndent()
        val (items, total) = EmbyApi.parseIndexPage(raw)
        assertEquals(2, total)
        assertEquals(2, items.size)
        assertEquals("1399999", items[0].tmdbId)
        assertEquals("tt34987654", items[0].imdbId)
        assertTrue(items[0].isMovie)
        assertEquals("298888", items[1].tmdbId)
        assertTrue(items[1].isSeries)
    }

    @Test
    fun parseMatchedMovieMultiVersionExtractsDualHdrAudioSizeAndGroup() {
        val itemJson = """
            {
              "Id": "m100",
              "Name": "泥面人",
              "OriginalTitle": "Clayface",
              "Type": "Movie",
              "ProductionYear": 2026,
              "ProviderIds": {"Tmdb": "1399999"},
              "MediaSources": [
                {
                  "Name": "Clayface 2160p Remux",
                  "Path": "/media/movies/Clayface.2026.2160p.BluRay.Remux.DV.HDR10.TrueHD.Atmos.7.1-CHD.mkv",
                  "Container": "mkv",
                  "Size": 65390878720,
                  "Bitrate": 89840000,
                  "MediaStreams": [
                    {
                      "Type": "Video",
                      "Codec": "hevc",
                      "Width": 3840,
                      "Height": 2160,
                      "VideoRange": "HDR",
                      "VideoRangeType": "DOVIWithHDR10",
                      "DisplayTitle": "4K HEVC Dolby Vision HDR10"
                    },
                    {
                      "Type": "Audio",
                      "Codec": "truehd",
                      "Profile": "Dolby TrueHD + Dolby Atmos",
                      "Channels": 8,
                      "ChannelLayout": "7.1",
                      "IsDefault": true
                    }
                  ]
                },
                {
                  "Name": "Clayface 1080p",
                  "Path": "/media/movies/Clayface.2026.1080p.WEB-DL.H264.DDP.5.1-FRDS.mkv",
                  "Container": "mkv",
                  "Size": 6657199309,
                  "Bitrate": 8200000,
                  "MediaStreams": [
                    {
                      "Type": "Video",
                      "Codec": "h264",
                      "Width": 1920,
                      "Height": 1080,
                      "VideoRange": "SDR"
                    },
                    {
                      "Type": "Audio",
                      "Codec": "eac3",
                      "Channels": 6,
                      "IsDefault": true
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val matched = EmbyApi.parseMatchedItemBase(json.parseToJsonElement(itemJson).jsonObject)
        assertEquals(2, matched.versions.size)

        val v1 = matched.versions[0]
        assertEquals("2160p Remux", v1.qualityHeadline)
        assertEquals("HEVC", v1.videoCodec)
        assertEquals(listOf("杜比视界", "HDR10"), v1.hdrTags)
        assertEquals("全景声 7.1", v1.audioSummary)
        assertEquals("CHD", v1.releaseGroup)
        assertEquals("60.90 GiB", v1.sizeLabel)
        assertEquals("89.8 Mbps", v1.bitrateLabel)

        val v2 = matched.versions[1]
        assertEquals("1080p WEB-DL", v2.qualityHeadline)
        assertEquals("H.264", v2.videoCodec)
        assertTrue(v2.hdrTags.isEmpty())
        assertEquals("DDP 5.1", v2.audioSummary)
        assertEquals("FRDS", v2.releaseGroup)
        assertEquals("6.20 GiB", v2.sizeLabel)
    }

    @Test
    fun parseSeriesEpisodesSummarizesSeasonsAndDeduplicatesVersions() {
        val baseSeries = EmbyMatchedItem(
            id = "s1",
            type = "Series",
            name = "国民Quiz",
            year = 2026,
            seasonCount = 1,
            episodeCount = 8,
        )
        val episodesJson = """
            {
              "TotalRecordCount": 10,
              "Items": [
                {
                  "Id": "e1",
                  "ParentIndexNumber": 1,
                  "MediaSources": [{
                    "Path": "/tv/Quiz.S01E01.2160p.WEB-DL.H265.HDR-ADWeb.mkv",
                    "Size": 3435973837,
                    "MediaStreams": [{"Type":"Video","Codec":"hevc","Width":3840,"Height":2160,"VideoRange":"HDR"}]
                  }]
                },
                {
                  "Id": "e2",
                  "ParentIndexNumber": 1,
                  "MediaSources": [{
                    "Path": "/tv/Quiz.S01E02.2160p.WEB-DL.H265.HDR-ADWeb.mkv",
                    "Size": 3500000000,
                    "MediaStreams": [{"Type":"Video","Codec":"hevc","Width":3840,"Height":2160,"VideoRange":"HDR"}]
                  }]
                },
                {
                  "Id": "e3",
                  "ParentIndexNumber": 2,
                  "MediaSources": [{
                    "Path": "/tv/Quiz.S02E01.1080p.WEB-DL.H264-UBWEB.mkv",
                    "Size": 1500000000,
                    "MediaStreams": [{"Type":"Video","Codec":"h264","Width":1920,"Height":1080,"VideoRange":"SDR"}]
                  }]
                }
              ]
            }
        """.trimIndent()
        val enriched = EmbyApi.parseSeriesEpisodesSummary(baseSeries, episodesJson)
        assertEquals(2, enriched.seasonCount)
        assertEquals(10, enriched.episodeCount)
        assertEquals("S01 (2集) · S02 (1集)", enriched.seasonSummary)
        assertEquals(2, enriched.versions.size)
        assertEquals("2160p WEB-DL", enriched.versions[0].qualityHeadline)
        assertEquals("ADWeb", enriched.versions[0].releaseGroup)
        assertEquals("1080p WEB-DL", enriched.versions[1].qualityHeadline)
        assertEquals("UBWEB", enriched.versions[1].releaseGroup)
    }

    @Test
    fun matchesProviderOrTitleEnforcesTypeAndYearTolerance() {
        val movieObj = json.parseToJsonElement(
            """{"Id":"1","Name":"城市特警","OriginalTitle":"The Big Heat","Type":"Movie","ProductionYear":1988,"ProviderIds":{"Tmdb":"42191","Imdb":"tt0094902"}}""",
        ).jsonObject

        assertTrue(EmbyApi.matchesProviderOrTitle(movieObj, EmbyQuery(tmdbId = "42191", mediaType = "movie"), strictProviderOnly = true))
        assertTrue(EmbyApi.matchesProviderOrTitle(movieObj, EmbyQuery(imdbId = "tt0094902", mediaType = "movie"), strictProviderOnly = true))
        assertFalse(EmbyApi.matchesProviderOrTitle(movieObj, EmbyQuery(tmdbId = "42191", mediaType = "tv"), strictProviderOnly = true))
        assertTrue(EmbyApi.matchesProviderOrTitle(movieObj, EmbyQuery(title = "城市特警", year = 1989, mediaType = "movie"), strictProviderOnly = false))
        assertFalse(EmbyApi.matchesProviderOrTitle(movieObj, EmbyQuery(title = "城市特警", year = 2010, mediaType = "movie"), strictProviderOnly = false))
        assertTrue(EmbyApi.matchesProviderOrTitle(movieObj, EmbyQuery(title = "the big heat", year = 1988), strictProviderOnly = false))
    }

    @Test
    fun parseEmby410RealWorldStreamsAndLongSeriesSeasons() {
        // 实测 Emby 4.10.3.0 字段形态：VideoRange="HDR 10"（带空格）、VideoRangeType 为空、ExtendedVideoType="Hdr10"
        val hdr10Movie = """
            {
              "Id": "m_hdr10",
              "Name": "007：大破天幕杀机",
              "Type": "Movie",
              "ProductionYear": 2012,
              "MediaSources": [{
                "Name": "007：大破天幕杀机",
                "Path": "http://192.0.2.1:8115/api/redirect115/abc/def/Skyfall (2012).2160p.HDR.BluRay.x265.10bit.2Audios.mkv",
                "Container": "mkv",
                "Size": 26290355172,
                "Bitrate": 24483905,
                "MediaStreams": [
                  {
                    "Type": "Video",
                    "Codec": "hevc",
                    "Width": 3840,
                    "Height": 1604,
                    "VideoRange": "HDR 10",
                    "VideoRangeType": "",
                    "ExtendedVideoType": "Hdr10",
                    "ExtendedVideoSubType": "Hdr10",
                    "DisplayTitle": "4K HDR 10 HEVC"
                  },
                  {
                    "Type": "Audio",
                    "Codec": "dts",
                    "Profile": "DTS-HD MA",
                    "Channels": 2,
                    "ChannelLayout": "stereo",
                    "IsDefault": true
                  }
                ]
              }]
            }
        """.trimIndent()
        val parsedHdr10 = EmbyApi.parseMatchedItemBase(json.parseToJsonElement(hdr10Movie).jsonObject).versions.single()
        assertEquals("2160p BluRay", parsedHdr10.qualityHeadline)
        assertEquals(listOf("HDR10"), parsedHdr10.hdrTags)
        assertEquals("DTS-HD MA 2.0", parsedHdr10.audioSummary)
        assertEquals("", parsedHdr10.releaseGroup)

        // 实测 Emby 4.10.3.0：TrueHD 音轨元数据无 Atmos 字样，需从文件名回退识别「全景声」
        val atmosMovie = """
            {
              "Id": "m_atmos",
              "Name": "阿甘正传",
              "Type": "Movie",
              "ProductionYear": 1994,
              "MediaSources": [{
                "Name": "阿甘正传.1994.2160p.REMUX.Dolby Vision, HDR10.h265.TrueHD Atmos.7.1-404",
                "Path": "http://192.0.2.1:8115/api/redirect115/a/b/阿甘正传.1994.2160p.REMUX.Dolby Vision, HDR10.h265.TrueHD Atmos.7.1-404.mkv",
                "Container": "mkv",
                "Size": 88405789506,
                "Bitrate": 82928010,
                "MediaStreams": [
                  {
                    "Type": "Video",
                    "Codec": "hevc",
                    "Width": 3840,
                    "Height": 2160,
                    "VideoRange": "DolbyVision",
                    "VideoRangeType": "",
                    "ExtendedVideoType": "DolbyVision",
                    "ExtendedVideoSubType": "DoviProfile76",
                    "DisplayTitle": "4K Dolby Vision HEVC"
                  },
                  {
                    "Type": "Audio",
                    "Codec": "truehd",
                    "Profile": "",
                    "Channels": 8,
                    "ChannelLayout": "8 channels ",
                    "IsDefault": true,
                    "DisplayTitle": "English TRUEHD 7.1 (默认)"
                  }
                ]
              }]
            }
        """.trimIndent()
        val parsedAtmos = EmbyApi.parseMatchedItemBase(json.parseToJsonElement(atmosMovie).jsonObject).versions.single()
        assertEquals("2160p Remux", parsedAtmos.qualityHeadline)
        assertEquals(listOf("杜比视界", "HDR10"), parsedAtmos.hdrTags)
        assertEquals("全景声 7.1", parsedAtmos.audioSummary)
        assertEquals("82.33 GiB", parsedAtmos.sizeLabel)

        // 实测 Emby 4.10.3.0：pcm_s24le / mono 与 {tmdbid-...} 刮削后缀不应误识别为制作组
        val tmdbTagMovie = """
            {
              "Id": "m_tmdbid",
              "Name": "阿凡达",
              "Type": "Movie",
              "MediaSources": [{
                "Path": "http://192.0.2.1:8115/api/redirect115/a/b/阿凡达 (2009) 2160p.DTSHD-MA.加长版.{tmdbid-19995}.mkv",
                "MediaStreams": [
                  {"Type": "Video", "Codec": "hevc", "Width": 3840, "Height": 2160, "VideoRange": "DolbyVision"},
                  {"Type": "Audio", "Codec": "pcm_s24le", "Channels": 1, "ChannelLayout": "mono", "IsDefault": true}
                ]
              }]
            }
        """.trimIndent()
        val parsedTmdbTag = EmbyApi.parseMatchedItemBase(json.parseToJsonElement(tmdbTagMovie).jsonObject).versions.single()
        assertEquals("", parsedTmdbTag.releaseGroup)
        assertEquals("LPCM 1.0", parsedTmdbTag.audioSummary)

        // 超过 200 集的长剧：单页抽样不再错误生成 S01 (2集)，应由 /Shows/{id}/Seasons 覆盖为真实集数
        val longBase = EmbyMatchedItem(id = "c1", type = "Series", name = "名侦探柯南", seasonCount = 1, episodeCount = 1191)
        val truncatedEps = """
            {
              "TotalRecordCount": 1191,
              "Items": [
                {"Id": "e1", "ParentIndexNumber": 1, "MediaSources": [{"Path": "/tv/Conan.S01E01.1080p.WEB-DL.H264-UBWEB.mkv", "MediaStreams": []}]},
                {"Id": "e2", "ParentIndexNumber": 1, "MediaSources": [{"Path": "/tv/Conan.S01E02.1080p.WEB-DL.H264-UBWEB.mkv", "MediaStreams": []}]}
              ]
            }
        """.trimIndent()
        val afterEps = EmbyApi.parseSeriesEpisodesSummary(longBase, truncatedEps)
        assertEquals("", afterEps.seasonSummary)
        assertEquals(1191, afterEps.episodeCount)

        val seasonsRaw = """
            {
              "Items": [
                {"IndexNumber": 0, "Name": "特别篇", "RecursiveItemCount": 15},
                {"IndexNumber": 1, "Name": "第 1 季", "RecursiveItemCount": 1191}
              ]
            }
        """.trimIndent()
        val afterSeasons = EmbyApi.applySeasonsSummary(afterEps, seasonsRaw)
        assertEquals(1, afterSeasons.seasonCount)
        assertEquals(1191, afterSeasons.episodeCount)
        assertEquals("S01 (1191集)", afterSeasons.seasonSummary)
    }

    @Test
    fun parseLibraryViewsVirtualFoldersAndSelectedIdsRoundTrip() {
        val viewsJson = """
            {
              "Items": [
                {"Id": "3", "Name": "豆瓣TOP250", "CollectionType": "movies"},
                {"Id": "55523", "Name": "外语电影", "CollectionType": "movies"},
                {"Id": "302056", "Name": "外语剧集", "CollectionType": "tvshows"},
                {"Id": "900", "Name": "音乐收藏", "CollectionType": "music"},
                {"Id": "901", "Name": "合集", "CollectionType": "boxsets"},
                {"Id": "55523", "Name": "外语电影重复", "CollectionType": "movies"},
                {"Id": "902", "Name": "混合影视", "CollectionType": "mixed"}
              ]
            }
        """.trimIndent()
        val views = EmbyApi.parseLibraryViews(viewsJson)
        assertEquals(4, views.size)
        assertEquals(listOf("3", "55523", "302056", "902"), views.map { it.id })
        assertEquals(listOf("电影", "电影", "剧集", "混合"), views.map { it.typeLabel })

        val vfJson = """
            [
              {"ItemId": "10", "Name": "动画电影", "CollectionType": "movies"},
              {"ItemId": "11", "Name": "电子书", "CollectionType": "books"},
              {"ItemId": "12", "Name": "记录影片", "CollectionType": "tvshows"}
            ]
        """.trimIndent()
        val vfs = EmbyApi.parseVirtualFolders(vfJson)
        assertEquals(2, vfs.size)
        assertEquals(listOf("10", "12"), vfs.map { it.id })

        val encoded = EmbyCredentialStore.encodeLibraryIds(setOf(" 302056 ", "", "3", "3", "55523"))
        assertEquals("3,302056,55523", encoded)
        assertEquals(setOf("3", "302056", "55523"), EmbyCredentialStore.parseLibraryIds(encoded))
        assertTrue(EmbyCredentialStore.parseLibraryIds("").isEmpty())
    }

    @Test
    fun indexSnapshotAndJsonRoundTripLookupWorks() {
        val entries = listOf(
            EmbyIndexEntry(id = "m1", type = "Movie", name = "泥面人", originalTitle = "Clayface", year = 2026, tmdbId = "1399999", imdbId = "tt34987654"),
            EmbyIndexEntry(id = "s1", type = "Series", name = "国民Quiz", year = 2026, tmdbId = "298888"),
        )
        val encoded = EmbyLibraryManager.encodeIndexJson(entries)
        val decoded = EmbyLibraryManager.decodeIndexJson(encoded)
        assertEquals(entries, decoded)

        EmbyLibraryManager.replaceIndexForPreview(decoded)
        try {
            assertEquals("m1", EmbyLibraryManager.findInIndex(tmdbId = "1399999", mediaType = "movie")?.id)
            assertNull(EmbyLibraryManager.findInIndex(tmdbId = "1399999", mediaType = "tv"))
            assertEquals("m1", EmbyLibraryManager.findInIndex(imdbId = "tt34987654", mediaType = "movie")?.id)
            assertEquals("m1", EmbyLibraryManager.findInIndex(title = "Clayface", year = 2026, mediaType = "movie")?.id)
            assertEquals("s1", EmbyLibraryManager.findInIndex(title = "国民 Quiz", year = 2026, mediaType = "tv")?.id)
            assertNull(EmbyLibraryManager.findInIndex(title = "不存在的片子", year = 2026))
        } finally {
            EmbyLibraryManager.replaceIndexForPreview(emptyList())
        }
    }
}
