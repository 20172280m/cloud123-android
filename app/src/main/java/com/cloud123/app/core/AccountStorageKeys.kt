package com.cloud123.app.core

import java.security.MessageDigest

/** 不把手机号、token或UID明文放进本地分区文件名。 */
internal object AccountStorageKeys {
    fun namespace(uid: Long): String = namespace(CloudProvider.CLOUD123, uid.toString())

    fun namespace(provider: CloudProvider, uid: String): String {
        val raw = when (provider) {
            CloudProvider.CLOUD123 -> {
                val parsed = uid.toLongOrNull()
                require(parsed != null && parsed > 0 && uid == parsed.toString()) { "账号缺少有效UID，不能关联本机数据" }
                "cloud123-account:$parsed"
            }
            CloudProvider.GUANGYA -> {
                require(uid.isNotBlank()) { "光鸭账号缺少有效UID，不能关联本机数据" }
                "guangya-account:$uid"
            }
            CloudProvider.PAN115 -> {
                require(uid.isNotBlank()) { "115账号缺少有效UID，不能关联本机数据" }
                "pan115-account:$uid"
            }
            CloudProvider.BAIDU -> {
                require(uid.isNotBlank()) { "百度账号缺少有效UID，不能关联本机数据" }
                "baidu-account:$uid"
            }
            CloudProvider.PIKPAK -> {
                require(uid.isNotBlank()) { "PikPak账号缺少有效UID，不能关联本机数据" }
                "pikpak-account:$uid"
            }
            CloudProvider.QUARK -> {
                require(uid.isNotBlank()) { "夸克账号缺少有效UID，不能关联本机数据" }
                "quark-account:$uid"
            }
        }
        return MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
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

    fun sessionFingerprint(provider: CloudProvider, session: Session): String = when (provider) {
        CloudProvider.CLOUD123 -> sessionFingerprint(session)
        CloudProvider.GUANGYA -> sessionFingerprint(
            "guangya:" + session.token.length.toString() + ":" + session.token + ":" +
                session.loginUuid.length.toString() + ":" + session.loginUuid + ":" + session.expiresAt,
        )
        CloudProvider.PAN115 -> sessionFingerprint(
            "pan115:" + session.token.length.toString() + ":" + session.token + ":" +
                session.loginUuid.length.toString() + ":" + session.loginUuid + ":" + session.expiresAt,
        )
        CloudProvider.BAIDU -> sessionFingerprint(
            "baidu:" + session.token.length.toString() + ":" + session.token + ":" +
                session.loginUuid.length.toString() + ":" + session.loginUuid + ":" + session.expiresAt,
        )
        CloudProvider.PIKPAK -> sessionFingerprint(
            "pikpak:" + session.token.length.toString() + ":" + session.token + ":" +
                session.loginUuid.length.toString() + ":" + session.loginUuid + ":" + session.expiresAt,
        )
        CloudProvider.QUARK -> sessionFingerprint(
            "quark:" + session.token.length.toString() + ":" + session.token + ":" +
                session.loginUuid.length.toString() + ":" + session.loginUuid + ":" + session.expiresAt,
        )
    }

    fun preference(base: String, namespace: String): String {
        require(namespace == "guest" || namespace.matches(Regex("[a-f0-9]{64}")))
        require(base.matches(Regex("[a-z0-9_]+")))
        return "${base}_account_$namespace"
    }
}
