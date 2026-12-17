package com.cloud123.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TransferServicePolicyTest {
    @Test fun staleQueueCheckCannotStopServiceAfterANewerStart() {
        assertTrue(canStopTransferServiceForStart(observedStartId = 7, latestStartId = 7))
        assertFalse(canStopTransferServiceForStart(observedStartId = 7, latestStartId = 8))
        assertFalse(canStopTransferServiceForStart(observedStartId = 0, latestStartId = 0))
    }
}
