package dev.bastion.app.ui.timeline

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.bastion.app.data.RepositoryException
import dev.bastion.app.domain.House
import dev.bastion.app.domain.timeline.TimelineEntry
import dev.bastion.app.domain.timeline.TimelineKind
import dev.bastion.app.usecase.timeline.GetTimelineUseCase
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TimelineState(
    val loading: Boolean = true,
    val entries: List<TimelineEntry> = emptyList(),
    /** Null shows every kind. */
    val kind: TimelineKind? = null,
    val error: String? = null,
) {
    val shown: List<TimelineEntry>
        get() = if (kind == null) entries else entries.filter { it.type.kind == kind }
}

@HiltViewModel
class TimelineViewModel @Inject constructor(
    private val getTimeline: GetTimelineUseCase,
) : ViewModel() {
    private val mutable = MutableStateFlow(TimelineState())
    val state = mutable.asStateFlow()

    fun load(house: House) {
        viewModelScope.launch {
            mutable.update { it.copy(loading = it.entries.isEmpty(), error = null) }
            try {
                val entries = getTimeline(house)
                mutable.update { it.copy(loading = false, entries = entries) }
            } catch (e: RepositoryException) {
                mutable.update { it.copy(loading = false, error = e.message) }
            }
        }
    }

    fun filter(kind: TimelineKind?) = mutable.update { it.copy(kind = kind) }
}
