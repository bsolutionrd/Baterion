package com.baterion.app

import android.app.Application
import com.baterion.app.work.LevelWorker
import com.baterion.app.work.UpdateWorker

class BaterionApp : Application() {
    override fun onCreate() {
        super.onCreate()
        LevelWorker.schedule(this)
        UpdateWorker.schedule(this)
    }

    companion object {
        /** True mientras MainActivity está en primer plano. Lo usa la
         *  comprobación en segundo plano para no notificar dentro de la app
         *  (ahí manda el banner) y el bucle periódico para no gastar red
         *  con la app en segundo plano. */
        @Volatile
        var isForeground: Boolean = false
    }
}
