package com.arq0n.android

import android.app.Application
import com.arq0n.android.data.Arq0nRuntime
import kotlinx.coroutines.launch

class Arq0nApplication : Application() {
    lateinit var runtime: Arq0nRuntime
        private set

    override fun onCreate() {
        super.onCreate()
        runtime = Arq0nRuntime(this)
        runtime.refreshPermissions()
        runtime.scope.launch {
            runtime.visionCoordinator.detectionManager.initializeDefault(
                preferGpu = runtime.settingsStore.state.value.useGpuBackend
            )
        }
    }
}
