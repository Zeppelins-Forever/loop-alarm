package com.cornetum.loopalarm

import android.app.Application
import com.cornetum.loopalarm.data.Store
import com.cornetum.loopalarm.system.Notifications

/** Runs first in every process start, including before the first unlock after a reboot. */
class LoopAlarmApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        Notifications.createChannels(this)
    }
}
