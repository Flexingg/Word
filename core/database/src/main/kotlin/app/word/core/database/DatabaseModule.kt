package app.word.core.database

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides @Singleton
    fun bibleDatabase(@ApplicationContext context: Context): BibleDatabase = BibleDatabase.create(context)

    @Provides fun bookDao(db: BibleDatabase) = db.bookDao()
    @Provides fun verseDao(db: BibleDatabase) = db.verseDao()
    @Provides fun lexiconDao(db: BibleDatabase) = db.lexiconDao()
    @Provides fun crossRefDao(db: BibleDatabase) = db.crossRefDao()
    @Provides fun metaDao(db: BibleDatabase) = db.metaDao()
}
