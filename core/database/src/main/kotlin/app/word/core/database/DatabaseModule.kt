package app.word.core.database

import android.content.Context
import app.word.core.database.user.UserDatabase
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

    @Provides @Singleton
    fun userDatabase(@ApplicationContext context: Context): UserDatabase = UserDatabase.create(context)

    @Provides fun highlightDao(db: UserDatabase) = db.highlightDao()
    @Provides fun bookmarkDao(db: UserDatabase) = db.bookmarkDao()
    @Provides fun noteDao(db: UserDatabase) = db.noteDao()
    @Provides fun userDataDao(db: UserDatabase) = db.userDataDao()
    @Provides fun habitDao(db: UserDatabase) = db.habitDao()
    @Provides fun planDao(db: UserDatabase) = db.planDao()
    @Provides fun verseFlagDao(db: UserDatabase) = db.verseFlagDao()
    @Provides fun partnerDao(db: UserDatabase) = db.partnerDao()
    @Provides fun prayerDao(db: UserDatabase) = db.prayerDao()
    @Provides fun memoryDao(db: UserDatabase) = db.memoryDao()
    @Provides fun bookStudyDao(db: UserDatabase) = db.bookStudyDao()
    @Provides fun catechismDao(db: UserDatabase) = db.catechismDao()
}
