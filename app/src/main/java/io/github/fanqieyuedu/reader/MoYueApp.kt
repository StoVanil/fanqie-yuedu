package io.github.fanqieyuedu.reader

import android.app.Application
import io.github.fanqieyuedu.reader.bridge.RustCoreRepository
import io.github.fanqieyuedu.reader.ui.audio.AudioCoordinator

class MoYueApp : Application() {
    lateinit var repo: RustCoreRepository
        private set
    lateinit var audioCoordinator: AudioCoordinator
        private set

    override fun onCreate() {
        super.onCreate()
        repo = RustCoreRepository(this)
        audioCoordinator = AudioCoordinator(this, repo)
    }
}
