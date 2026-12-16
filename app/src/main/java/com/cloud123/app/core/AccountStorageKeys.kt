package com.cloud123.app.core

import java.security.MessageDigest

/** 不把手机号、token或UID明文放进本地分区文件名。 */
internal object AccountStorageKeys {
    fun namespace(uid: Long): String {
        require(uid > 0) { "账号缺少有效UID，不能关联本机数据" }
        return MessageDigest.getInstance("SHA-256").digest("cloud123-account:$uid".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    /** 会话缓存只保存不可逆摘要，不把 access token 写入 SharedPreferences。 */
    fun sessionFingerprint(token: String): String {
        require(token.isNotEmpty()) { "会话凭证不能为空" }
        return MessageDigest.getInstance("SHA-256").digest("cloud123-session:$token".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    /** Length-prefix fields so renewed/replaced sessions cannot reuse an old UID binding. */
    fun sessionFingerprint(session: Session): String = sessionFingerprint(
        session.token.length.toString() + ":" + session.token + ":" +
            session.loginUuid.length.toString() + ":" + session.loginUuid + ":" + session.expiresAt,
    )
    fun preference(base: String, namespace: String): String {
        require(namespace == "guest" || namespace.matches(Regex("[a-f0-9]{64}")))
        require(base.matches(Regex("[a-z0-9_]+")))
        return "${base}_account_$namespace"
    }
}
