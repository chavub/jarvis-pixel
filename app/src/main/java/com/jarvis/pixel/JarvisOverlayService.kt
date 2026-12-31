package com.jarvis.pixel
import android.app.Service
import android.content.Intent
import android.os.IBinder
class JarvisOverlayService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
}
