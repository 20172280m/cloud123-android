package com.cloud123.app.data.community

internal const val COMMUNITY_THREAD_CREATE_COOLDOWN_MILLIS = 65_000L

internal enum class CommunityMediaType(val fid: Int, val forumLabel: String) {
    TV(48, "电视剧"),
    MOVIE(2, "电影"),
    ANIME(37, "动漫"),
}

internal fun communityMediaType(kind: String, genreIds: String): CommunityMediaType {
    val ids = genreIds.split(',').mapNotNull { it.trim().toIntOrNull() }
    return when {
        16 in ids -> CommunityMediaType.ANIME
        kind.equals("tv", ignoreCase = true) -> CommunityMediaType.TV
        else -> CommunityMediaType.MOVIE
    }
}

internal data class CommunityPostMetadata(
    val title: String = "",
    val year: String = "",
    val posterUrl: String = "",
    val rating: String = "",
    val genres: List<String> = emptyList(),
    val director: String = "",
    val cast: String = "",
    val plot: String = "",
    val countries: List<String> = emptyList(),
    val status: String = "",
    val shareUrl: String = "",
)

internal data class CommunityVideoInfo(
    val resolution: String = "",
    val source: String = "",
    val videoProfile: String = "",
    val videoCodec: String = "",
    val audioCodec: String = "",
    val audioProfile: String = "",
    val audioChannels: String = "",
    val filename: String = "",
)

internal data class CommunityThreadDraft(
    val subject: String,
    val messageHtml: String,
    val tagIds: List<Int>,
)

private val communityCountryRegions = mapOf(
    "CN" to "大陆",
    "HK" to "香港",
    "TW" to "台湾",
    "KR" to "韩国",
    "JP" to "日本",
    "US" to "欧美",
    "GB" to "欧美",
    "FR" to "欧美",
    "DE" to "欧美",
    "CA" to "欧美",
    "AU" to "欧美",
)

private val communityRegionTags = mapOf(
    CommunityMediaType.TV to mapOf(
        "大陆" to 49, "香港" to 50, "台湾" to 51, "韩国" to 52, "日本" to 53, "欧美" to 54, "其他" to 55,
    ),
    CommunityMediaType.MOVIE to mapOf(
        "大陆" to 41, "香港" to 42, "台湾" to 43, "韩国" to 44, "日本" to 46, "欧美" to 47, "其他" to 48,
    ),
    CommunityMediaType.ANIME to mapOf(
        "大陆" to 70, "香港" to 70, "台湾" to 70, "韩国" to 73, "日本" to 71, "欧美" to 72, "其他" to 73,
    ),
)

private val communityQualityTags = mapOf(
    CommunityMediaType.TV to mapOf(
        "480p" to 22, "720p" to 23, "1080p" to 24, "2k" to 25, "4k" to 26, "2160p" to 26, "default" to 24,
    ),
    CommunityMediaType.MOVIE to mapOf(
        "480p" to 7, "720p" to 8, "1080p" to 1, "2k" to 2, "4k" to 3, "2160p" to 3, "default" to 1,
    ),
    CommunityMediaType.ANIME to mapOf(
        "480p" to 113, "720p" to 114, "1080p" to 115, "2k" to 116, "4k" to 117, "2160p" to 117, "default" to 115,
    ),
)

private val communitySourceTags = mapOf(
    CommunityMediaType.TV to mapOf(
        "hdtv" to 221, "hdrip" to 221, "bdrip" to 219, "blurayencode" to 219, "remux" to 218, "bluray" to 218,
        "webdl" to 220, "webrip" to 220, "default" to 221,
    ),
    CommunityMediaType.MOVIE to mapOf(
        "hdtv" to 258, "hdrip" to 258, "bdrip" to 258, "blurayencode" to 258, "remux" to 257, "bluray" to 257,
        "webdl" to 259, "webrip" to 259, "default" to 258,
    ),
    CommunityMediaType.ANIME to mapOf(
        "hdtv" to 221, "hdrip" to 221, "bdrip" to 219, "blurayencode" to 219, "remux" to 218, "bluray" to 218,
        "webdl" to 220, "webrip" to 220, "default" to 221,
    ),
)

private val communityGenreTags = mapOf(
    CommunityMediaType.TV to mapOf(
        "古装" to 27, "喜剧" to 39, "动作" to 38, "爱情" to 36, "悬疑" to 35, "奇幻" to 34,
        "冒险" to 33, "犯罪" to 32, "战争" to 37, "惊悚" to 31, "剧情" to 30, "历史" to 29,
        "纪录片" to 28, "动画" to 40,
    ),
    CommunityMediaType.MOVIE to mapOf(
        "古装" to 21, "家庭" to 212, "恐怖" to 198, "灾难" to 194, "科幻" to 193, "动画" to 20,
        "纪录片" to 19, "历史" to 18, "剧情" to 17, "惊悚" to 16, "犯罪" to 15, "冒险" to 14,
        "奇幻" to 13, "悬疑" to 12, "爱情" to 11, "战争" to 10, "动作" to 9, "喜剧" to 6,
        "演唱会" to 215,
    ),
    CommunityMediaType.ANIME to mapOf(
        "古装" to 233, "喜剧" to 230, "动作" to 229, "爱情" to 238, "悬疑" to 237, "奇幻" to 228,
        "冒险" to 240, "犯罪" to 247, "战争" to 226, "惊悚" to 237, "剧情" to 231, "历史" to 241,
        "纪录片" to 241, "动画" to 223,
    ),
)

internal fun communityRegionName(countries: List<String>): String =
    countries.firstOrNull()?.let { communityCountryRegions[it.uppercase(java.util.Locale.ROOT)] ?: "其他" } ?: "其他"

internal fun communityRegionTag(countries: List<String>, mediaType: CommunityMediaType): Int =
    communityRegionTags.getValue(mediaType).getValue(communityRegionName(countries))

internal fun communityQualityTag(resolution: String, mediaType: CommunityMediaType): Int {
    val normalized = resolution.lowercase(java.util.Locale.ROOT)
    val mapping = communityQualityTags.getValue(mediaType)
    mapping.entries.firstOrNull { (key, _) -> key != "default" && normalized.contains(key) }?.let { return it.value }
    val key = when {
        "8k" in normalized || "4320" in normalized || "4k" in normalized || "2160" in normalized -> "4k"
        "2k" in normalized || "1440" in normalized || "2560x1440" in normalized || "2560×1440" in normalized -> "2k"
        "1080" in normalized -> "1080p"
        "720" in normalized -> "720p"
        "480" in normalized -> "480p"
        else -> "default"
    }
    return mapping.getValue(key)
}

internal fun communitySourceTag(source: String, mediaType: CommunityMediaType): Int {
    val normalized = source.lowercase(java.util.Locale.ROOT).replace(Regex("[^a-z0-9]"), "")
    val mapping = communitySourceTags.getValue(mediaType)
    mapping.entries.firstOrNull { (key, _) -> key != "default" && normalized.contains(key) }?.let { return it.value }
    val hasIso = Regex("(?i)(?:^|[^A-Z0-9])ISO(?:$|[^A-Z0-9])").containsMatchIn(source)
    val key = when {
        "blu" in normalized || "bd" in normalized || hasIso || "蓝光原盘" in source -> "bluray"
        "remux" in normalized -> "remux"
        "web" in normalized -> "webdl"
        "tv" in normalized -> "hdtv"
        "rip" in normalized -> "bdrip"
        else -> "default"
    }
    return mapping.getValue(key)
}

internal fun communitySourceLabel(filename: String, category: String): String {
    val rawName = filename.uppercase(java.util.Locale.ROOT)
    val rawCategory = category.uppercase(java.util.Locale.ROOT)
    val name = rawName.replace(Regex("[^A-Z0-9]"), "")
    val source = rawCategory.replace(Regex("[^A-Z0-9]"), "")
    val hasIso = Regex("(?:^|[^A-Z0-9])ISO(?:$|[^A-Z0-9])").containsMatchIn(rawName) ||
        Regex("(?:^|[^A-Z0-9])ISO(?:$|[^A-Z0-9])").containsMatchIn(rawCategory)
    return when {
        "WEBRIP" in name -> "WEBRip"
        "WEBDL" in name -> "WEB-DL"
        "REMUX" in name || "REMUX" in source -> "REMUX"
        "HDTV" in name || "HDTV" in source -> "HDTV"
        "BDRIP" in name || "BLURAYENCODE" in name || "BDRIP" in source -> "BDRip"
        "蓝光原盘" in rawName || "蓝光原盘" in rawCategory || hasIso -> "BluRay"
        "WEB" in name || "WEBDL" in source || "WEBRIP" in source -> "WEB-DL"
        else -> category
    }
}

private fun communityGenreTag(genres: List<String>, mediaType: CommunityMediaType): Int {
    val mapping = communityGenreTags.getValue(mediaType)
    genres.firstNotNullOfOrNull { mapping[it] ?: mapping[it.trim().replace(" ", "")] }?.let { return it }
    return when (mediaType) {
        CommunityMediaType.TV -> 30
        CommunityMediaType.MOVIE -> 17
        CommunityMediaType.ANIME -> 250
    }
}

private fun communityStatusTag(status: String, mediaType: CommunityMediaType): Int? {
    val normalized = status.lowercase(java.util.Locale.ROOT)
    val statuses = when (mediaType) {
        CommunityMediaType.TV -> listOf("ended" to 109, "canceled" to 109, "returning series" to 110, "planned" to 110, "in production" to 110)
        CommunityMediaType.MOVIE -> listOf("released" to 109, "post production" to 110, "in production" to 110)
        CommunityMediaType.ANIME -> listOf("released" to 111, "ended" to 111, "canceled" to 111, "returning series" to 112, "planned" to 112, "in production" to 112)
    }
    return statuses.firstOrNull { (key, _) -> normalized == key || key in normalized }?.second
}

internal fun communityHdrLabel(videoInfo: CommunityVideoInfo): String {
    val values = listOf(videoInfo.filename, videoInfo.videoProfile, videoInfo.videoCodec, videoInfo.resolution)
        .joinToString(" ").lowercase(java.util.Locale.ROOT)
    return when {
        "dolby vision" in values || "dolbyvision" in values || "杜比视界" in values ||
            Regex("(?<![a-z0-9])(?:dovi|dov|dv)(?![a-z0-9])").containsMatchIn(values) -> "DOLBY VISION"
        "hdr10+" in values -> "HDR10+"
        "hdr10" in values -> "HDR10"
        "hlg" in values -> "HLG"
        Regex("(?<![a-z0-9])hdr(?![a-z0-9])").containsMatchIn(values) -> "HDR"
        else -> ""
    }
}

internal fun communityGenerateTitle(
    metadata: CommunityPostMetadata,
    videoInfo: CommunityVideoInfo,
    mediaType: CommunityMediaType,
): String = buildList {
    add(communityRegionName(metadata.countries))
    add(mediaType.forumLabel)
    add(metadata.title.ifBlank { "未知标题" })
    add("(${metadata.year.ifBlank { "未知年份" }})")
    val resolution = videoInfo.resolution.lowercase(java.util.Locale.ROOT)
    when {
        "8k" in resolution || "4320" in resolution -> add("8K")
        "1080" in resolution -> add("1080P")
        "720" in resolution -> add("720P")
        "480" in resolution -> add("480P")
        "2160" in resolution || "4k" in resolution -> add("4K")
        "1440" in resolution || "2560x1440" in resolution || "2560×1440" in resolution -> add("1440P")
        "2k" in resolution -> add("2K")
    }
    val source = videoInfo.source.lowercase(java.util.Locale.ROOT)
    val normalizedSource = source.replace(Regex("[^a-z0-9]"), "")
    when {
        "webrip" in normalizedSource -> add("WEBRip")
        "webdl" in normalizedSource || "web" in source -> add("WEB-DL")
        "remux" in source -> add("REMUX")
        "blu" in source || "bd" in source -> add("BluRay")
        "hdtv" in source -> add("HDTV")
    }
    communityHdrLabel(videoInfo).takeIf { it.isNotBlank() }?.let(::add)
    val audioCodec = when (videoInfo.audioCodec.lowercase(java.util.Locale.ROOT).trim()) {
        "aac" -> "AAC"
        "ac3", "dolby ac3" -> "AC3"
        "dts" -> "DTS"
        "dolby digital" -> "DD"
        "dolby digital plus" -> "DDP"
        "dolby truehd", "thd" -> "TrueHD"
        "dolby atmos" -> "Atmos"
        "dolby eac3" -> "E-AC3"
        "flac" -> "FLAC"
        "mp3" -> "MP3"
        "ogg" -> "OGG"
        "lpcm" -> "LPCM"
        "pcm" -> "PCM"
        else -> videoInfo.audioCodec.uppercase(java.util.Locale.ROOT)
    }
    val audioProfile = when (videoInfo.audioProfile.trim().lowercase(java.util.Locale.ROOT)) {
        "atmos" -> "Atmos"
        else -> videoInfo.audioProfile.uppercase(java.util.Locale.ROOT)
    }
    listOf(audioCodec, audioProfile, videoInfo.audioChannels)
        .filter { it.isNotBlank() }
        .joinToString(".")
        .takeIf { it.isNotBlank() }
        ?.let(::add)
}.joinToString(" ")

internal fun communityGenerateTags(
    metadata: CommunityPostMetadata,
    videoInfo: CommunityVideoInfo,
    mediaType: CommunityMediaType,
    fixedTagIds: List<Int> = emptyList(),
): List<Int> {
    require(fixedTagIds.all { it > 0 }) { "标签 ID 无效" }
    return buildList {
        add(communityRegionTag(metadata.countries, mediaType))
        add(communityQualityTag(videoInfo.resolution, mediaType))
        add(communitySourceTag(videoInfo.source, mediaType))
        addAll(fixedTagIds)
        add(communityGenreTag(metadata.genres, mediaType))
        if (mediaType != CommunityMediaType.MOVIE) add(communityStatusTag(metadata.status, mediaType) ?: if (mediaType == CommunityMediaType.ANIME) 111 else 109)
    }
}

internal fun communityGenerateContent(metadata: CommunityPostMetadata): String {
    fun escaped(value: String): String = communityHtmlEscape(value)
    val genres = metadata.genres.takeIf { it.isNotEmpty() }?.joinToString(" / ") ?: "未知"
    return """
        <div class="movie-card">
          <div class="movie-poster"><img src="${escaped(metadata.posterUrl)}" alt="${escaped(metadata.title.ifBlank { "未知标题" })} 海报"></div>
          <div class="movie-info">
            <h2 class="movie-title">${escaped(metadata.title.ifBlank { "未知标题" })}</h2>
            <div class="movie-details">
              <div class="detail-label">评分：</div><div>${escaped(metadata.rating.ifBlank { "无" })}</div>
              <div class="detail-label">年份：</div><div>${escaped(metadata.year.ifBlank { "未知年份" })}</div>
              <div class="detail-label">类型：</div><div>${escaped(genres)}</div>
              <div class="detail-label">导演：</div><div>${escaped(metadata.director.ifBlank { "未知" })}</div>
              <div class="detail-label">主演：</div><div>${escaped(metadata.cast.ifBlank { "未知" })}</div>
            </div>
          </div>
        </div>
        <div class="movie-plot">
          <h3 class="plot-title">剧情简介：</h3>
          <p class="plot-content">${escaped(metadata.plot.ifBlank { "暂无简介" })}</p>
        </div>
    """.trimIndent()
}

internal fun communityBuildThreadDraft(
    metadata: CommunityPostMetadata,
    videoInfo: CommunityVideoInfo,
    mediaType: CommunityMediaType,
    fixedTagIds: List<Int> = emptyList(),
): CommunityThreadDraft = CommunityThreadDraft(
    subject = communityGenerateTitle(metadata, videoInfo, mediaType),
    messageHtml = communityThreadMessageHtml(communityGenerateContent(metadata), metadata.shareUrl),
    tagIds = communityGenerateTags(metadata, videoInfo, mediaType, fixedTagIds),
)

private fun communityHtmlEscape(value: String): String = value
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")
    .replace("\"", "&quot;")
    .replace("'", "&#39;")

enum class CommunityThreadCreateOutcome { SUCCESS, AUTH_REQUIRED, REJECTED, UNCONFIRMED }

internal fun communityThreadCreateForm(
    fid: Int,
    subject: String,
    messageHtml: String,
    tagIds: List<Int>,
): List<Pair<String, String>> = buildList {
    add("doctype" to "0")
    add("quotepid" to "0")
    add("subject" to subject)
    add("message" to messageHtml)
    add("fid" to fid.toString())
    tagIds.forEach { add("tagid[]" to it.toString()) }
}

internal fun classifyCommunityThreadCreateResponse(
    httpStatus: Int,
    redirectLocation: String?,
    businessCode: Int?,
    message: String,
    body: String = "",
    domain: String = CommunitySite.DEFAULT_DOMAIN,
): CommunityThreadCreateOutcome {
    val normalized = message.lowercase(java.util.Locale.ROOT)
    val target = redirectLocation?.let { location ->
        runCatching { java.net.URI(CommunitySite.baseUrl(domain)).resolve(location) }.getOrNull()
    }
    val targetDomain = target?.host?.let(::communitySiteDomainForHost)
    val isMirrorRedirect = targetDomain != null && !targetDomain.equals(domain, ignoreCase = true)
    val isSameHostLoginRedirect = target != null && isCommunityLoginRedirect(httpStatus, redirectLocation) &&
        target.scheme.equals("https", ignoreCase = true) && targetDomain != null &&
        targetDomain.equals(domain, ignoreCase = true) && (target.port == -1 || target.port == 443)
    if (httpStatus == 401 || httpStatus == 403 || isSameHostLoginRedirect) {
        return CommunityThreadCreateOutcome.AUTH_REQUIRED
    }
    if (httpStatus !in 200..299) {
        return if (httpStatus in 400..499 && httpStatus != 408) {
            CommunityThreadCreateOutcome.REJECTED
        } else {
            CommunityThreadCreateOutcome.UNCONFIRMED
        }
    }
    // A successful business code takes precedence over free-form message or login markup checks.
    if (businessCode == 0) return CommunityThreadCreateOutcome.SUCCESS
    val authMessage = listOf("请先登录", "未登录", "登录后", "登陆后", "login required", "sign in")
        .any(normalized::contains)
    if (!isMirrorRedirect && (isCommunityLoginHtml(body) || authMessage)) {
        return CommunityThreadCreateOutcome.AUTH_REQUIRED
    }
    val unsuccessfulMessage = Regex("(?:不成功|失败|(?:未|尚未|没有|未能|无法).{0,8}(?:成功|发布)|\\b(?:not successful|unsuccessful|failed|error)\\b)")
        .containsMatchIn(normalized)
    if (unsuccessfulMessage) return CommunityThreadCreateOutcome.REJECTED
    if (listOf("发帖成功", "发布成功", "主题发布成功", "post successful", "post created")
            .any(normalized::contains)
    ) return CommunityThreadCreateOutcome.SUCCESS
    if (businessCode != null || message.isNotBlank()) return CommunityThreadCreateOutcome.REJECTED
    return CommunityThreadCreateOutcome.UNCONFIRMED
}

internal fun communityThreadCreateCooldownRemaining(lastPostMillis: Long, nowMillis: Long): Long {
    if (lastPostMillis <= 0L) return 0L
    return (COMMUNITY_THREAD_CREATE_COOLDOWN_MILLIS - (nowMillis - lastPostMillis))
        .coerceIn(0L, COMMUNITY_THREAD_CREATE_COOLDOWN_MILLIS)
}

internal fun parseCommunityTagIds(value: String): List<Int>? {
    if (value.isBlank()) return emptyList()
    val parts = value.replace('，', ',').split(',').map { it.trim() }
    if (parts.any { it.isEmpty() }) return null
    val tagIds = mutableListOf<Int>()
    for (part in parts) {
        val tagId = part.toIntOrNull()?.takeIf { it > 0 } ?: return null
        tagIds += tagId
    }
    return tagIds
}

internal fun communityThreadMessageHtml(messageHtml: String, shareUrl: String): String {
    val url = shareUrl.trim()
    if (url.isEmpty()) return messageHtml
    require(url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)) {
        "分享链接必须以 http:// 或 https:// 开头"
    }
    val escapedUrl = url.replace("<", "").replace(">", "").replace("\"", "")
    return "$messageHtml\n<p>[ttreply] $escapedUrl [/ttreply]</p>"
}
