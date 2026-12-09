package app.word.play

import app.word.core.circles.CirclesBackend
import app.word.core.sync.AccountManager
import app.word.core.sync.BookCloudSync
import app.word.core.sync.SyncBackend
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
internal abstract class PlayModule {
    @Binds abstract fun accountManager(impl: PlayAccountManager): AccountManager
    @Binds abstract fun syncBackend(impl: PlaySyncBackend): SyncBackend
    @Binds abstract fun bookCloudSync(impl: FirestoreBookCloudSync): BookCloudSync
    @Binds abstract fun circlesBackend(impl: FirestoreCirclesBackend): CirclesBackend
}
