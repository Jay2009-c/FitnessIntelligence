package com.jay.fitnessanalyzer

import android.app.Application
import com.jay.fitnessanalyzer.data.local.FitnessDatabase

class MainApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        FitnessDatabase.getDatabase(this)
    }
}
