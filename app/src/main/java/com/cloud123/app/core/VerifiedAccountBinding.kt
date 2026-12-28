package com.cloud123.app.core

/** A server-verified UID bound to one complete login session; no credentials are persisted here. */
internal data class VerifiedAccountBinding(
    val fingerprint: String,
    val uid: Long,
    val verifiedAt: Long,
    val expiresAt: Long,
    val rawUid: String = if (uid > 0) uid.toString() else "",
    val provider: CloudProvider = CloudProvider.CLOUD123,
) {
    val stableUid: String get() = rawUid.ifBlank { if (uid > 0) uid.toString() else "" }

    fun matches(session: Session, now: Long = System.currentTimeMillis()): Boolean {
        val validIdentity = when (provider) {
            CloudProvider.CLOUD123 -> uid > 0
            CloudProvider.GUANGYA, CloudProvider.PAN115, CloudProvider.BAIDU, CloudProvider.PIKPAK, CloudProvider.QUARK -> stableUid.isNotBlank()
        }
        return validIdentity && verifiedAt > 0 && verifiedAt <= now && verifiedAt < expiresAt &&
            session.isValid(now) && session.token.isNotBlank() && expiresAt == session.expiresAt &&
            fingerprint == AccountStorageKeys.sessionFingerprint(provider, session)
    }

    companion object {
        fun verified(session: Session, uid: Long, now: Long = System.currentTimeMillis()): VerifiedAccountBinding {
            require(uid > 0 && now > 0 && session.isValid(now) && session.token.isNotBlank())
            return VerifiedAccountBinding(
                fingerprint = AccountStorageKeys.sessionFingerprint(session),
                uid = uid,
                verifiedAt = now,
                expiresAt = session.expiresAt,
                rawUid = uid.toString(),
                provider = CloudProvider.CLOUD123,
            )
        }

        fun verified(
            provider: CloudProvider,
            session: Session,
            rawUid: String,
            now: Long = System.currentTimeMillis(),
        ): VerifiedAccountBinding {
            if (provider == CloudProvider.CLOUD123) {
                val numericUid = rawUid.toLongOrNull() ?: 0L
                return verified(session, numericUid, now)
            }
            require(rawUid.isNotBlank() && now > 0 && session.isValid(now) && session.token.isNotBlank())
            return VerifiedAccountBinding(
                fingerprint = AccountStorageKeys.sessionFingerprint(provider, session),
                uid = rawUid.toLongOrNull() ?: 0L,
                verifiedAt = now,
                expiresAt = session.expiresAt,
                rawUid = rawUid,
                provider = provider,
            )
        }
    }
}
