package com.jondude1.orbit

import android.app.Application
import com.jondude1.orbit.builder.BuildSetup
import com.jondude1.orbit.data.Household
import com.jondude1.orbit.data.HouseStore
import com.jondude1.orbit.data.NoteStore
import com.jondude1.orbit.data.Settings
import com.jondude1.orbit.data.ThoughtStore
import com.jondude1.orbit.notify.ReviewScheduler
import com.jondude1.orbit.sync.SyncScheduler

class OrbitApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Settings.init(this)
        BuildSetup.init()
        Household.init()
        ThoughtStore.init(this)
        ThoughtStore.database?.let { HouseStore.initWith(it) }
        ThoughtStore.database?.let { NoteStore.initWith(it) }
        SyncScheduler.init(this)
        ReviewScheduler.createChannel(this)
        ReviewScheduler.schedule(this)
    }
}
