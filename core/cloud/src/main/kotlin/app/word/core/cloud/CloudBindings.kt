package app.word.core.cloud

import app.word.core.data.cloud.CloudAuth
import app.word.core.data.cloud.CloudBackupStore
import app.word.core.data.cloud.GoogleSignIn
import app.word.core.data.cloud.RemoteNotesFactory
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Provides the Firebase implementations of the cloud interfaces declared in core:data. */
@Module
@InstallIn(SingletonComponent::class)
abstract class CloudBindings {
    @Binds abstract fun auth(impl: FirebaseCloudAuth): CloudAuth
    @Binds abstract fun backups(impl: FirestoreBackupStore): CloudBackupStore
    @Binds abstract fun google(impl: CredentialManagerGoogleSignIn): GoogleSignIn
    @Binds abstract fun remoteNotes(impl: FirestoreRemoteNotesFactory): RemoteNotesFactory
}
