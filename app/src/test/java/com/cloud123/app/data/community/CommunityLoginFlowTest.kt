package com.cloud123.app.data.community

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommunityLoginFlowTest {
    private val valid = CommunityCredentials("sid", "token")

    @Test fun guestWebViewDoesNotReachValidationOrSave() = runBlocking {
        var verified = false
        var saved = false
        val result = verifyAndSaveCommunityLogin(
            candidate = null,
            verify = { verified = true; true },
            save = { saved = true; valid },
        )

        assertEquals(CommunityLoginCaptureResult.MissingCookies, result)
        assertFalse(verified)
        assertFalse(saved)
    }

    @Test fun serverRejectionOrTransientNetworkFailureDoesNotSave() = runBlocking {
        var saved = false
        val result = verifyAndSaveCommunityLogin(
            candidate = valid,
            verify = { throw java.io.IOException("temporary network error") },
            save = { saved = true; valid },
        )

        assertEquals(CommunityLoginCaptureResult.ServerRejected, result)
        assertFalse(saved)
    }

    @Test fun nullCookieSaveIsFailureAndCannotReportLoginSuccess() = runBlocking {
        var verified = false
        val result = verifyAndSaveCommunityLogin(
            candidate = valid,
            verify = { verified = true; true },
            save = { null },
        )

        assertTrue(verified)
        assertEquals(CommunityLoginCaptureResult.SaveFailed, result)
    }

    @Test fun onlyTheVerifiedAndSavedSameSessionCanReportSuccess() = runBlocking {
        val result = verifyAndSaveCommunityLogin(
            candidate = valid,
            verify = { true },
            save = { valid },
        )
        assertEquals(CommunityLoginCaptureResult.Saved(valid), result)
    }
}
