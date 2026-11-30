package com.moonlight.android.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.moonlight.android.data.MoonlightDatabase
import com.moonlight.android.data.LibraryItem
import kotlinx.coroutines.flow.Flow

class LibraryViewModel(application: Application) : AndroidViewModel(application) {

    private val db = MoonlightDatabase.get(application)
    private val dao = db.libraryDao()

    val favorites: Flow<List<LibraryItem>> = dao.favorites()
    val continueWatching: Flow<List<LibraryItem>> = dao.continueWatching()
    val history: Flow<List<LibraryItem>> = dao.history()
}
