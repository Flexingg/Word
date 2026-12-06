package app.word

import com.cor925.donkey.core.OnDeviceEngine
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class FossDonkeyModule {
    @Binds
    @Singleton
    abstract fun onDeviceEngine(impl: FossGemmaEngine): OnDeviceEngine
}
