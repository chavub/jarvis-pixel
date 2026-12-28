package com.jarvis.pixel

import android.telecom.Call
import android.telecom.CallScreeningService

class JarvisCallScreeningService : CallScreeningService() {
    override fun onScreenCall(callDetails: Call.Details) {
        val number = callDetails.handle?.schemeSpecificPart.orEmpty()
        val isUnknown = number.isBlank() || number.length < 7

        val response = CallResponse.Builder()
            .setDisallowCall(isUnknown)
            .setRejectCall(isUnknown)
            .setSilenceCall(isUnknown)
            .setSkipCallLog(false)
            .setSkipNotification(false)
            .build()

        respondToCall(callDetails, response)
    }
}
