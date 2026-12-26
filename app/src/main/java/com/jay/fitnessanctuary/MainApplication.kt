package com.jay.fitnessanctuary

import android.app.Application
import com.jay.fitnessanctuary.data.local.FitnessDatabase

class MainApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        FitnessDatabase.getDatabase(this)
    }
}
