package com.cloud123.app.data.remote

import org.junit.Assert.*
import org.junit.Test

class BusinessRequestPolicyTest {
    @Test fun retriesOnlyReadOnceAfterExplicitRateLimit() {
        assertTrue(BusinessRequestPolicy.retry("GET", false, true))
        assertFalse(BusinessRequestPolicy.retry("GET", true, true))
        assertFalse(BusinessRequestPolicy.retry("GET", false, false))
        for (method in listOf("POST", "DELETE", "PUT", "PATCH")) assertFalse(BusinessRequestPolicy.retry(method, false, true))
    }
}
