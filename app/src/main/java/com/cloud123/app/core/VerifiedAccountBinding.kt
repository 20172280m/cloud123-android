package com.cloud123.app.core

/** A server-verified UID bound to one complete login session; no credentials are persisted here. */
internal data class VerifiedAccountBinding(
    val fingerprint: String,
    val uid: Long,
    val verifiedAt: Long,
    val expiresAt: Long,
) {
    fun matches(session: Session, now: Long = System.currentTimeMillis()): Boolean =
        uid > 0 && verifiedAt > 0 && verifiedAt <= now && verifiedAt < expiresAt &&
            session.isValid(now) && session.token.isNotBlank() && expiresAt == session.expiresAt &&
            fingerprint == AccountStorageKeys.sessionFingerprint(session)

    companion object {
        fun verified(session: Session, uid: Long, now: Long = System.currentTimeMillis()): VerifiedAccountBinding {
            require(uid > 0 && now > 0 && session.isValid(now) && session.token.isNotBlank())
            return VerifiedAccountBinding(AccountStorageKeys.sessionFingerprint(session), uid, now, session.expiresAt)
        }
    }
}
