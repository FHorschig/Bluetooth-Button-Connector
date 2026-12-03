package com.antigravity.blemonitor

import android.app.Application
import com.antigravity.blemonitor.flic.Flic2Controller

/**
 * Initializes Flic2Manager on app startup so paired Flic 2 buttons reconnect automatically
 * whenever the app process starts (including after reboot or Bluetooth toggle).
 */
class BleMonitorApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        Flic2Controller.init(this)
    }
}
