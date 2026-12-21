package com.cloud123.app.data.community

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommunityPostTest {
    @Test fun mediaTypeUsesAnimationGenreBeforeTvOrMovieKind() {
        assertEquals(CommunityMediaType.ANIME, communityMediaType("tv", "10759, 16"))
        assertEquals(CommunityMediaType.ANIME, communityMediaType("movie", "16"))
        assertEquals(CommunityMediaType.TV, communityMediaType("tv", "18,10765"))
        assertEquals(CommunityMediaType.MOVIE, communityMediaType("", "18"))
    }

    @Test fun threadCreateFormIncludesFixedFieldsAndRepeatedTagIds() {
        assertEquals(
            listOf(
                "doctype" to "0",
                "quotepid" to "0",
                "subject" to "电影 标题",
                "message" to "<p>正文</p>",
                "fid" to "2",
                "tagid[]" to "41",
                "tagid[]" to "1",
            ),
            communityThreadCreateForm(2, "电影 标题", "<p>正文</p>", listOf(41, 1)),
        )
    }

    @Test fun threadCreateResponseRecognizesSuccessAndAuthenticationFailures() {
        assertEquals(
            CommunityThreadCreateOutcome.SUCCESS,
            classifyCommunityThreadCreateResponse(200, null, 0, ""),
        )
        assertEquals(
            CommunityThreadCreateOutcome.SUCCESS,
            classifyCommunityThreadCreateResponse(200, null, 7, "发帖成功"),
        )
        assertEquals(
            CommunityThreadCreateOutcome.AUTH_REQUIRED,
            classifyCommunityThreadCreateResponse(302, "?user-login.htm", null, ""),
        )
        assertEquals(
            CommunityThreadCreateOutcome.AUTH_REQUIRED,
            classifyCommunityThreadCreateResponse(200, null, -1, "请先登录"),
        )
        assertEquals(
            CommunityThreadCreateOutcome.REJECTED,
            classifyCommunityThreadCreateResponse(200, null, 3, "标题不能为空"),
        )
        assertEquals(
            CommunityThreadCreateOutcome.UNCONFIRMED,
            classifyCommunityThreadCreateResponse(200, null, null, ""),
        )
        assertEquals(
            CommunityThreadCreateOutcome.REJECTED,
            classifyCommunityThreadCreateResponse(200, null, -1, "发帖不成功"),
        )
        assertEquals(
            CommunityThreadCreateOutcome.REJECTED,
            classifyCommunityThreadCreateResponse(200, null, null, "帖子尚未发布成功"),
        )
        assertEquals(
            CommunityThreadCreateOutcome.UNCONFIRMED,
            classifyCommunityThreadCreateResponse(
                302,
                "https://123panfx.com/?user-login.htm",
                null,
                "",
                body = "<form action='?user-login.htm'></form>",
                domain = "pan1.me",
            ),
        )
        assertEquals(
            CommunityThreadCreateOutcome.AUTH_REQUIRED,
            classifyCommunityThreadCreateResponse(302, "?user-login.htm", null, "", domain = "pan1.me"),
        )
    }

    @Test fun threadCreateCooldownUsesSixtyFiveSeconds() {
        assertEquals(0L, communityThreadCreateCooldownRemaining(0L, 100_000L))
        assertEquals(65_000L, communityThreadCreateCooldownRemaining(100_000L, 100_000L))
        assertEquals(15_000L, communityThreadCreateCooldownRemaining(100_000L, 150_000L))
        assertEquals(0L, communityThreadCreateCooldownRemaining(100_000L, 165_000L))
    }

    @Test fun optionalShareLinkIsWrappedInTtReplyMarkupAndEscaped() {
        val html = communityThreadMessageHtml("<p>剧情</p>", "https://example.com/a?x=1&y=2")
        assertTrue(html.contains("[ttreply]"))
        assertTrue(html.contains("[/ttreply]"))
        assertTrue(html.contains("[ttreply] https://example.com/a?x=1&y=2 [/ttreply]"))
        assertEquals("正文", communityThreadMessageHtml("正文", ""))
    }

    @Test fun tagIdsAcceptAsciiOrFullWidthCommasAndRejectInvalidValues() {
        assertEquals(listOf(49, 1), parseCommunityTagIds("49，1"))
        assertEquals(emptyList<Int>(), parseCommunityTagIds(""))
        assertEquals(null, parseCommunityTagIds("49,nope"))
        assertEquals(null, parseCommunityTagIds("0"))
        assertEquals(null, parseCommunityTagIds("49,,1"))
        assertEquals(null, parseCommunityTagIds(",49"))
    }

    @Test fun generatedTitleIncludesRegionQualitySourceHdrAndAudio() {
        assertEquals(
            "大陆 电影 示例片 (2024) 4K BluRay HDR10+ DDP.Atmos.5.1",
            communityGenerateTitle(
                CommunityPostMetadata(title = "示例片", year = "2024", countries = listOf("CN")),
                CommunityVideoInfo(
                    resolution = "2160p",
                    source = "BluRay",
                    videoProfile = "HDR10+",
                    audioCodec = "Dolby Digital Plus",
                    audioProfile = "Atmos",
                    audioChannels = "5.1",
                ),
                CommunityMediaType.MOVIE,
            ),
        )
    }

    @Test fun generatedTitleDistinguishesWebRipAndSupports1440pAnd8k() {
        val metadata = CommunityPostMetadata(title = "示例", year = "2024")
        assertEquals(
            "其他 电影 示例 (2024) 1440P WEBRip",
            communityGenerateTitle(metadata, CommunityVideoInfo("1440p", "webrip"), CommunityMediaType.MOVIE),
        )
        assertEquals(
            "其他 电影 示例 (2024) 8K WEB-DL",
            communityGenerateTitle(metadata, CommunityVideoInfo("8K", "web-dl"), CommunityMediaType.MOVIE),
        )
        assertEquals(2, communityQualityTag("1440p", CommunityMediaType.MOVIE))
        assertEquals(3, communityQualityTag("8K", CommunityMediaType.MOVIE))
    }

    @Test fun sourceLabelRecognizesIsoAndChineseBlurayCategory() {
        assertEquals("BluRay", communitySourceLabel("Movie.1080p.iso", ""))
        assertEquals("BluRay", communitySourceLabel("", "蓝光原盘/ISO"))
        assertEquals("WEBRip", communitySourceLabel("Sample.WEBRip.mkv", "WEB-DL/WEBRip"))
        assertEquals(257, communitySourceTag("BluRay", CommunityMediaType.MOVIE))
        assertEquals(257, communitySourceTag("蓝光原盘/ISO", CommunityMediaType.MOVIE))
    }

    @Test fun generatedTagsUseDocumentedMappingsAndOmitUnmappedHdrText() {
        val metadata = CommunityPostMetadata(
            countries = listOf("CN"),
            genres = listOf("动作"),
            status = "Released",
        )
        assertEquals(
            listOf(41, 3, 257, 500, 9),
            communityGenerateTags(metadata, CommunityVideoInfo("4k", "bluray", videoProfile = "HDR10"), CommunityMediaType.MOVIE, listOf(500)),
        )
        assertEquals(
            listOf(49, 24, 220, 30, 110),
            communityGenerateTags(
                metadata.copy(genres = emptyList(), status = "Returning Series"),
                CommunityVideoInfo("1080p", "web-dl"),
                CommunityMediaType.TV,
            ),
        )
        assertEquals(
            listOf(71, 117, 218, 250, 112),
            communityGenerateTags(
                CommunityPostMetadata(countries = listOf("JP"), status = "planned"),
                CommunityVideoInfo("2160p", "remux"),
                CommunityMediaType.ANIME,
            ),
        )
        assertTrue(communityGenerateTags(
            CommunityPostMetadata(countries = listOf("JP")),
            CommunityVideoInfo("1080p", "web-dl"),
            CommunityMediaType.TV,
        ).contains(109))
        assertTrue(communityGenerateTags(
            CommunityPostMetadata(countries = listOf("JP"), status = "Released"),
            CommunityVideoInfo("2160p", "web-dl"),
            CommunityMediaType.ANIME,
        ).contains(111))
    }

    @Test fun regionAndQualityMappingsHaveSafeFallbacks() {
        assertEquals("其他", communityRegionName(listOf("ZZ", "US")))
        assertEquals("欧美", communityRegionName(listOf("US", "ZZ")))
        assertEquals("其他", communityRegionName(emptyList()))
        assertEquals(26, communityQualityTag("4k", CommunityMediaType.TV))
        assertEquals(1, communityQualityTag("unrecognized", CommunityMediaType.MOVIE))
        assertEquals(115, communityQualityTag("", CommunityMediaType.ANIME))
    }

    @Test fun generatedMovieCardEscapesMetadataAndAddsShareMarkup() {
        val draft = communityBuildThreadDraft(
            CommunityPostMetadata(
                title = "<片名>",
                year = "2024",
                posterUrl = "https://example.com/poster?a=1&b=2",
                genres = listOf("动作", "喜剧"),
                plot = "A & B",
                shareUrl = "https://example.com/share?a=1&b=2",
            ),
            CommunityVideoInfo("1080p", "webdl"),
            CommunityMediaType.MOVIE,
        )
        assertTrue(draft.messageHtml.contains("class=\"movie-card\""))
        assertTrue(draft.messageHtml.contains("&lt;片名&gt;"))
        assertTrue(draft.messageHtml.contains("poster?a=1&amp;b=2"))
        assertTrue(draft.messageHtml.contains("A &amp; B"))
        assertTrue(draft.messageHtml.contains("[ttreply]"))
        assertTrue(draft.messageHtml.contains("tagid[]").not())
        assertEquals("其他 电影 <片名> (2024) 1080P WEB-DL", draft.subject)
        assertEquals(listOf(48, 1, 259, 9), draft.tagIds)
    }

    @Test fun blurayEncodeMapsSpecificallyBeforeBlurayAndHdrFromResolutionIsIncluded() {
        assertEquals(219, communitySourceTag("BluRayEncode", CommunityMediaType.TV))
        assertEquals(258, communitySourceTag("BluRayEncode", CommunityMediaType.MOVIE))
        assertEquals("HDR", communityHdrLabel(CommunityVideoInfo(resolution = "4K HDR")))
        assertEquals("DOLBY VISION", communityHdrLabel(CommunityVideoInfo(resolution = "4K DoVi")))
    }

    @Test fun threadCreateSuccessCodeBeatsAuthWordingAndLoginMarkupAndCooldownClamps() {
        assertEquals(
            CommunityThreadCreateOutcome.SUCCESS,
            classifyCommunityThreadCreateResponse(
                200,
                null,
                0,
                "发帖成功，登录后可见",
                body = "<form action='?user-login.htm'></form>",
            ),
        )
        assertEquals(
            COMMUNITY_THREAD_CREATE_COOLDOWN_MILLIS,
            communityThreadCreateCooldownRemaining(200_000L, 100_000L),
        )
    }
}
