package com.jarvis.pixel
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telecom.CallScreeningService
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {}
}
class JarvisCallScreeningService : CallScreeningService() {
    override fun onScreenCall(callDetails: Call.Details) {
        respondToCall(callDetails, CallResponse.Builder().build())
    }
}
