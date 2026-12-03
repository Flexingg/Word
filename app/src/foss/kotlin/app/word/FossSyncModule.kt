package app.word

import app.word.core.sync.AccountManager
import app.word.core.sync.NoopAccountManager
import app.word.core.sync.NoopSyncBackend
import app.word.core.sync.SyncBackend
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** The foss build is local-only: sync and account are inert. */
@Module
@InstallIn(SingletonComponent::class)
object FossSyncModule {
    @Provides fun accountManager(): AccountManager = NoopAccountManager
    @Provides fun syncBackend(): SyncBackend = NoopSyncBackend
}
