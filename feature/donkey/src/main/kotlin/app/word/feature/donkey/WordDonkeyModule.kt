package app.word.feature.donkey

import com.cor925.donkey.bridge.DonkeyBridgeHost
import com.cor925.donkey.core.DonkeyAppProfile
import com.cor925.donkey.core.DonkeyToolExecutor
import com.cor925.donkey.core.LocalIntentHandler
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class WordDonkeyModule {
    @Binds @Singleton abstract fun profile(impl: WordDonkeyProfile): DonkeyAppProfile
    @Binds @Singleton abstract fun localHandler(impl: WordLocalIntentHandler): LocalIntentHandler
    @Binds @Singleton abstract fun toolExecutor(impl: WordDonkeyTools): DonkeyToolExecutor
    @Binds @Singleton abstract fun bridgeHost(impl: WordDonkeyBridgeHost): DonkeyBridgeHost
}
