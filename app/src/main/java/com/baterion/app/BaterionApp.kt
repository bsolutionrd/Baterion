package com.baterion.app

import android.app.Application
import com.baterion.app.work.LevelWorker

class BaterionApp : Application() {
    override fun onCreate() {
        super.onCreate()
        LevelWorker.schedule(this)
    }
}
