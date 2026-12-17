package com.cloud123.app.data

/** A polling loop may stop only for the most recently delivered service start. */
internal fun canStopTransferServiceForStart(observedStartId: Int, latestStartId: Int): Boolean =
    observedStartId > 0 && observedStartId == latestStartId
