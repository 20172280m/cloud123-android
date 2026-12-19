package com.cloud123.app.model

import com.cloud123.app.core.CloudProvider

/** 我的页账号资料，字段取自 GET /user/info（123）或 user/me + get_assets（光鸭）。 */
data class UserProfile(
    val uid: Long = 0,
    val nickname: String = "",
    val avatarUrl: String = "",
    /** 登录手机号；邮箱登录的账号该字段为空，纯数字手机号也按字符串接。 */
    val passport: String = "",
    val mail: String = "",
    val authentication: Boolean = false,
    val isVip: Boolean = false,
    val vipLevel: Int = 0,
    val vipExpire: String = "",
    val spaceUsed: Long = 0,
    val spaceTotal: Long = 0,
    val fileCount: Long = 0,
    val safeBoxFileId: Long = 0,
    /** 成长容量等级（GrowSpaceAddCount，实测 48 即 LV48）。 */
    val growthLevel: Int = 0,
    val provider: CloudProvider = CloudProvider.CLOUD123,
    val rawUid: String = "",
    val memberLabel: String = "",
) {
    val stableUid: String
        get() = rawUid.ifBlank { if (uid > 0) uid.toString() else "" }

    val usedRatio: Float
        get() = if (spaceTotal <= 0) 0f else (spaceUsed.toDouble() / spaceTotal).toFloat().coerceIn(0f, 1f)

    val isPermanentVip: Boolean
        get() = isVip && vipExpire.startsWith("1970")

    val vipLabel: String
        get() = when {
            memberLabel.isNotBlank() -> memberLabel
            !isVip -> "普通用户"
            isPermanentVip -> "长期会员"
            else -> "VIP$vipLevel"
        }

    val membershipExpiryText: String
        get() = when {
            !isVip -> ""
            isPermanentVip -> "长期有效"
            vipExpire.length >= 10 -> vipExpire.take(10)
            else -> ""
        }
}
