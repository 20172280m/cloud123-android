package com.cloud123.app.data.community

/** Resolves a forum thread to a share link only; directory selection and copy/save stay in SharedLinkScreen. */
object CommunityTransferFlow {
    suspend fun prepareShareLink(
        domain: String,
        threadId: String,
        onProgress: (String) -> Unit,
    ): String = CommunityApi.transferLink(
        domain = domain,
        tid = threadId,
        credentials = CommunitySessionStore.credentials(domain),
        onProgress = onProgress,
    )
}
