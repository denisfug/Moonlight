package com.moonlight.android.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.moonlight.android.data.SourceRepository
import com.moonlight.android.data.SourceTestResult
import com.moonlight.android.data.SourceType
import com.moonlight.android.data.StreamSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SourceUiState(
    val busyIds: Set<Long> = emptySet(),
    val lastMessage: String? = null
)

class SourcesViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = SourceRepository.get(application)

    val sources: StateFlow<List<StreamSource>> = repo.sources
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _ui = MutableStateFlow(SourceUiState())
    val ui: StateFlow<SourceUiState> = _ui

    fun addSubsonic(label: String, baseUrl: String, username: String, password: String) {
        viewModelScope.launch {
            val id = repo.add(
                StreamSource(
                    type = SourceType.SUBSONIC,
                    label = label,
                    baseUrl = baseUrl,
                    username = username,
                    password = password
                )
            )
            testById(id, SourceType.SUBSONIC, baseUrl, username, password, "")
        }
    }

    fun addSimple(type: SourceType, label: String) {
        viewModelScope.launch {
            val id = repo.add(StreamSource(type = type, label = label))
            testExisting(StreamSource(id = id, type = type, label = label))
        }
    }

    fun addYouTube(label: String, apiKey: String) {
        viewModelScope.launch {
            val id = repo.add(StreamSource(type = SourceType.YOUTUBE, label = label, apiKey = apiKey))
            testById(id, SourceType.YOUTUBE, "", "", "", apiKey)
        }
    }

    fun retest(source: StreamSource) {
        viewModelScope.launch { testExisting(source) }
    }

    fun remove(source: StreamSource) {
        viewModelScope.launch { repo.remove(source) }
    }

    private suspend fun testById(
        id: Long, type: SourceType, baseUrl: String, username: String, password: String, apiKey: String
    ) {
        testExisting(
            StreamSource(id = id, type = type, label = "", baseUrl = baseUrl, username = username,
                password = password, apiKey = apiKey)
        )
    }

    private suspend fun testExisting(source: StreamSource) {
        _ui.value = _ui.value.copy(busyIds = _ui.value.busyIds + source.id)
        val result = repo.testAndPersist(source)
        _ui.value = _ui.value.copy(
            busyIds = _ui.value.busyIds - source.id,
            lastMessage = when (result) {
                is SourceTestResult.Ok -> result.message
                is SourceTestResult.Fail -> result.message
            }
        )
    }

    fun consumeMessage() {
        _ui.value = _ui.value.copy(lastMessage = null)
    }
}
