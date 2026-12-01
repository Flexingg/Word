package app.word.feature.prayer

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.word.core.data.BibleRepository
import app.word.core.data.Prayer
import app.word.core.data.PrayerGroup
import app.word.core.data.PrayerPerson
import app.word.core.data.PrayerRepository
import app.word.core.markdown.RefText
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PersonState(
    val loaded: Boolean = false,
    val person: PrayerPerson? = null,
    val groups: List<PrayerGroup> = emptyList(),
    val praying: List<Prayer> = emptyList(),
    val answered: List<Prayer> = emptyList(),
)

@HiltViewModel
class PersonViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val repo: PrayerRepository,
    bible: BibleRepository,
) : ViewModel() {
    val personId: String = checkNotNull(handle.get<String>("personId"))

    val state: StateFlow<PersonState> = combine(repo.people, repo.groups, repo.prayers) { people, groups, prayers ->
        val mine = prayers.filter { it.personId == personId }
        PersonState(
            loaded = true,
            person = people.firstOrNull { it.id == personId },
            groups = groups,
            praying = mine.filter { !it.answered }.sortedByDescending { it.updated },
            answered = mine.filter { it.answered }.sortedByDescending { it.answeredAt ?: it.updated },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PersonState())

    private val bookNames: StateFlow<Map<Int, String>> = flow { emit(bible.books().associate { it.id to it.name }) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    fun passageLabel(start: Int, end: Int): String = bookNames.value.let { names -> RefText.label(start, end) { names[it] ?: "?" } }

    fun prayed(p: Prayer) = viewModelScope.launch {
        repo.markPrayed(p.id)
        _messages.send("Prayed for ${state.value.person?.name ?: "them"}")
    }

    fun save(name: String, note: String, groupIds: List<String>) = viewModelScope.launch {
        if (name.isNotBlank()) repo.savePerson(personId, name, note, groupIds)
    }

    fun addGroupThen(name: String, then: (String) -> Unit) = viewModelScope.launch { repo.addGroup(name)?.let(then) }

    fun delete() = repo.detached { deletePerson(personId) }
}
