package app.word.core.circles

import app.word.core.data.PrayerRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject

/** A personal prayer as "Share to circle…" needs it. */
data class PersonalPrayer(val id: String, val title: String, val details: String, val forWhom: String?)

/** The user's own prayer list (Room), behind an interface so the repository can be tested without a database. */
interface PersonalPrayerSource {
    suspend fun prayer(id: String): PersonalPrayer?
}

internal class RoomPersonalPrayers @Inject constructor(private val repo: PrayerRepository) : PersonalPrayerSource {
    override suspend fun prayer(id: String): PersonalPrayer? = repo.prayer(id)?.let { p ->
        PersonalPrayer(p.id, p.title, p.details, p.personId?.let { repo.person(it)?.name })
    }
}

@Module
@InstallIn(SingletonComponent::class)
internal abstract class CirclesModule {
    @Binds abstract fun personalPrayers(impl: RoomPersonalPrayers): PersonalPrayerSource
}
