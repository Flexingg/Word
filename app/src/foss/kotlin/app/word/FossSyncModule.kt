package app.word

import app.word.core.circles.CirclesBackend
import app.word.core.circles.NoopCirclesBackend
import app.word.core.sync.AccountManager
import app.word.core.sync.BookCloudSync
import app.word.core.sync.NoopAccountManager
import app.word.core.sync.NoopBookCloudSync
import app.word.core.sync.NoopSyncBackend
import app.word.core.sync.SyncBackend
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** The foss build is local-only: sync, account and Circles are inert. */
@Module
@InstallIn(SingletonComponent::class)
object FossSyncModule {
    @Provides fun accountManager(): AccountManager = NoopAccountManager
    @Provides fun syncBackend(): SyncBackend = NoopSyncBackend
    @Provides fun bookCloudSync(noop: NoopBookCloudSync): BookCloudSync = noop
    @Provides fun circlesBackend(): CirclesBackend = NoopCirclesBackend
}
