package app.word.feature.prayer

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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZoneId
import javax.inject.Inject

enum class PrayerTab(val label: String) { PRAYING("Praying"), ANSWERED("Answered"), PEOPLE("People") }

data class PrayerUiState(
    val loaded: Boolean = false,
    val index: PrayerIndex = PrayerIndex(emptyList(), emptyList(), emptyList()),
    val sections: List<PrayerSection> = emptyList(),
    val people: List<PrayerPerson> = emptyList(),
    val answeredCount: Int = 0,
    val activeCount: Int = 0,
)

@HiltViewModel
class PrayerViewModel @Inject constructor(
    private val repo: PrayerRepository,
    bible: BibleRepository,
) : ViewModel() {
    val tab = MutableStateFlow(PrayerTab.PRAYING)
    val sectionBy = MutableStateFlow(SectionBy.PERSON)
    val filter = MutableStateFlow<GroupFilter>(GroupFilter.All)
    val query = MutableStateFlow("")

    private val bookNames: StateFlow<Map<Int, String>> = flow { emit(bible.books().associate { it.id to it.name }) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private val index = combine(repo.prayers, repo.people, repo.groups) { p, people, g -> PrayerIndex(p, people, g) }

    val state: StateFlow<PrayerUiState> = combine(index, tab, sectionBy, filter, query) { idx, t, by, f, q ->
        // A group that was deleted can't stay selected.
        // "Me" has no people, so the People tab shows everyone instead.
        val fl = if ((f is GroupFilter.Group && f.id !in idx.groupsById) || (f == GroupFilter.Me && t == PrayerTab.PEOPLE)) GroupFilter.All else f
        PrayerUiState(
            loaded = true,
            index = idx,
            sections = when (t) {
                PrayerTab.PRAYING -> idx.praying(by, fl, q)
                PrayerTab.ANSWERED -> idx.answered(fl, q, ZoneId.systemDefault())
                PrayerTab.PEOPLE -> emptyList()
            },
            people = if (t == PrayerTab.PEOPLE) idx.peopleIn(fl, q) else emptyList(),
            answeredCount = idx.answered(GroupFilter.All, "", ZoneId.systemDefault()).sumOf { it.prayers.size },
            activeCount = idx.praying(SectionBy.PERSON, GroupFilter.All, "").sumOf { it.prayers.size },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PrayerUiState())

    val groups: StateFlow<List<PrayerGroup>> = repo.groups.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    fun passageLabel(start: Int, end: Int): String = bookNames.value.let { names -> RefText.label(start, end) { names[it] ?: "?" } }

    fun prayed(p: Prayer, who: String?) = viewModelScope.launch {
        repo.markPrayed(p.id)
        _messages.send(if (who != null) "Prayed for $who" else "Prayed")
    }

    // ----- people and groups (dialogs on this screen) -------------------------------------------------------------

    fun savePerson(id: String?, name: String, note: String, groupIds: List<String>) = viewModelScope.launch {
        if (name.isNotBlank()) repo.savePerson(id, name, note, groupIds)
    }

    fun removePerson(id: String) = repo.detached { deletePerson(id) }

    fun setMembers(groupId: String, changes: Map<String, Boolean>) = viewModelScope.launch {
        repo.setMembers(groupId, changes)
    }

    fun addGroup(name: String) = viewModelScope.launch { repo.addGroup(name) }
    fun renameGroup(id: String, name: String) = viewModelScope.launch { repo.renameGroup(id, name) }
    fun deleteGroup(id: String) = viewModelScope.launch { repo.deleteGroup(id) }

    /** Adds a group while editing a person and returns its id through [then]. */
    fun addGroupThen(name: String, then: (String) -> Unit) = viewModelScope.launch { repo.addGroup(name)?.let(then) }
}
