package com.omnibus.omnibus.feature.shell

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.omnibus.omnibus.data.home.local.HomePreferencesStore
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** Owns which tabs the signed-in shell shows: Home first, or the old tabs while Start on Library is on. */
@HiltViewModel
class ShellViewModel @Inject constructor(home: HomePreferencesStore) : ViewModel() {

    /** The tabs in the bar, or null until the device has said whether Start on Library is on, so the shell never opens on the wrong tab. */
    val bar: StateFlow<List<ShellTab>?> = home.startOnLibrary
        .map { ShellTab.bar(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
}
