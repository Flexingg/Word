package app.word

import android.app.Application
import app.word.core.data.vault.VaultSyncScheduler
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class WordApp : Application() {
    @Inject lateinit var vaultSync: VaultSyncScheduler

    override fun onCreate() {
        super.onCreate()
        vaultSync.start()
    }
}
