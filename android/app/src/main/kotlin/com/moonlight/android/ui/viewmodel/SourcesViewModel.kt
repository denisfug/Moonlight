package com.moonlight.android.ui.viewmodel

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.moonlight.android.data.MoonlightDatabase
import com.moonlight.android.data.SourceType
import com.moonlight.android.data.StreamSource
import com.moonlight.android.data.online.MusicSources
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Fontes de música da loja. Só entra a que responde. */
class SourcesViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = MoonlightDatabase.get(application).sourceDao()
    val sources: StateFlow<List<StreamSource>> = dao.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    var busy by mutableStateOf<SourceType?>(null); private set
    /** Qual não entrou e por quê. */
    var problem by mutableStateOf<Pair<SourceType, String>?>(null); private set

    fun add(source: StreamSource, done: () -> Unit = {}) {
        if (busy != null) return
        busy = source.type; problem = null
        viewModelScope.launch {
            val why = MusicSources.problem(source)
            if (why == null) { dao.upsert(source); done() } else problem = source.type to why
            busy = null
        }
    }

    fun remove(type: SourceType) { viewModelScope.launch { dao.all().filter { it.type == type }.forEach { dao.delete(it) } } }
}
