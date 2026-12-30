package com.cloud123.app.data.remote

import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import org.junit.Assert.*
import org.junit.Test

class BusinessRequestPolicyTest {
    @Test fun sharePasswordBusiness401DoesNotMeanAccountTokenExpired() {
        assertTrue(BusinessRequestPolicy.isSharePasswordRejection("/share/get", 401, "提取码错误"))
        assertTrue(BusinessRequestPolicy.isSharePasswordRejection("/share/download/info", 401, "提取码错误"))
        assertFalse(BusinessRequestPolicy.isSharePasswordRejection("/share/download/info", 401, "登录凭证已过期"))
        for (path in listOf("/v2/share/download/info", "/v2/video/play/info")) {
            assertTrue(BusinessRequestPolicy.isSharePasswordRejection(path, 401, "提取码错误"))
            assertFalse(BusinessRequestPolicy.isSharePasswordRejection(path, 401, "登录凭证已过期"))
            assertFalse(BusinessRequestPolicy.isSharePasswordRejection(path, 20101, "密码错误"))
        }
        assertTrue(BusinessRequestPolicy.isSharePasswordRejection("/search/link", 401, "分享密码不正确"))
        assertFalse(BusinessRequestPolicy.isSharePasswordRejection("/share/get", 401, "登录凭证已过期"))
        assertFalse(BusinessRequestPolicy.isSharePasswordRejection("/file/list/new", 401, "提取码错误"))
        assertFalse(BusinessRequestPolicy.isSharePasswordRejection("/share/get", 20101, "提取码错误"))
    }

    @Test fun recognizesHttpAndBusinessTokenExpiryForStreamingRequests() {
        assertTrue(BusinessRequestPolicy.isAuthExpired(401, 0))
        assertTrue(BusinessRequestPolicy.isAuthExpired(200, 20101))
        assertFalse(BusinessRequestPolicy.isAuthExpired(200, 0))
        assertFalse(BusinessRequestPolicy.isAuthExpired(403, 0))
    }

    @Test fun retriesTransientNetworkFailuresOnlyForGetWithBoundedBackoff() {
        assertTrue(BusinessRequestPolicy.retryReadNetwork("GET", 0))
        assertTrue(BusinessRequestPolicy.retryReadNetwork("GET", 2))
        assertFalse(BusinessRequestPolicy.retryReadNetwork("GET", 3))
        for (method in listOf("POST", "DELETE", "PUT", "PATCH")) {
            assertFalse(BusinessRequestPolicy.retryReadNetwork(method, 0))
        }
        assertEquals(800L, BusinessRequestPolicy.readNetworkRetryDelayMillis(0))
        assertEquals(1_600L, BusinessRequestPolicy.readNetworkRetryDelayMillis(1))
        assertEquals(3_000L, BusinessRequestPolicy.readNetworkRetryDelayMillis(2))
    }

    @Test fun retriesOnlyFailuresKnownToHappenBeforeTheRequestIsSent() {
        assertTrue(BusinessRequestPolicy.retryReadNetwork("GET", 0, UnknownHostException()))
        assertTrue(BusinessRequestPolicy.retryReadNetwork("GET", 0, ConnectException()))
        assertTrue(BusinessRequestPolicy.retryReadNetwork("GET", 0, NoRouteToHostException()))
        assertFalse(BusinessRequestPolicy.retryReadNetwork("GET", 0, SocketTimeoutException()))
        assertFalse(BusinessRequestPolicy.retryReadNetwork("GET", 0, IOException()))
        assertFalse(BusinessRequestPolicy.retryReadNetwork("POST", 0, UnknownHostException()))
    }

    @Test fun retriesOnlyReadOnceAfterExplicitRateLimit() {
        assertTrue(BusinessRequestPolicy.retry("GET", false, true))
        assertFalse(BusinessRequestPolicy.retry("GET", true, true))
        assertFalse(BusinessRequestPolicy.retry("GET", false, false))
        for (method in listOf("POST", "DELETE", "PUT", "PATCH")) assertFalse(BusinessRequestPolicy.retry(method, false, true))
    }
}
