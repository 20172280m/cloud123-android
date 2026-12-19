package com.cloud123.app.data.community

import kotlinx.coroutines.CancellationException

internal sealed interface CommunityLoginCaptureResult {
    data class Saved(val credentials: CommunityCredentials) : CommunityLoginCaptureResult
    data object MissingCookies : CommunityLoginCaptureResult
    data object ServerRejected : CommunityLoginCaptureResult
    data object SaveFailed : CommunityLoginCaptureResult
}

/** Verify the WebView session before persisting it. Failed attempts never clear existing sessions. */
internal suspend fun verifyAndSaveCommunityLogin(
    candidate: CommunityCredentials?,
    verify: suspend (CommunityCredentials) -> Boolean,
    save: () -> CommunityCredentials?,
): CommunityLoginCaptureResult {
    if (candidate == null || !candidate.isValid) return CommunityLoginCaptureResult.MissingCookies
    val accepted = try {
        verify(candidate)
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        false
    }
    if (!accepted) return CommunityLoginCaptureResult.ServerRejected
    val saved = try {
        save()
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        null
    }
    if (saved == null || saved != candidate) return CommunityLoginCaptureResult.SaveFailed
    return CommunityLoginCaptureResult.Saved(saved)
}
