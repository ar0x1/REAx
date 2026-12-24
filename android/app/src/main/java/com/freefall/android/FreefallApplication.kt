package com.freefall.android

import android.app.Application
import com.freefall.android.data.FreefallRuntime
import kotlinx.coroutines.launch

class FreefallApplication : Application() {
    lateinit var runtime: FreefallRuntime
        private set

    override fun onCreate() {
        super.onCreate()
        runtime = FreefallRuntime(this)
        runtime.refreshPermissions()
        runtime.scope.launch {
            runtime.visionCoordinator.detectionManager.initializeDefault(
                preferGpu = runtime.settingsStore.state.value.useGpuBackend
            )
        }
    }
}
