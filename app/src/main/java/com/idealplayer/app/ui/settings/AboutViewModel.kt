package com.idealplayer.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.idealplayer.app.core.diagnostics.AppHealthLog
import com.idealplayer.app.core.licenses.LicenseCatalog
import com.idealplayer.app.core.licenses.LicenseEntry
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The open licence text; [blocks] is null while it is being read. */
data class OpenLicense(val entry: LicenseEntry, val blocks: List<String>? = null)

@HiltViewModel
class AboutViewModel @Inject constructor(
    private val licenseCatalog: LicenseCatalog,
    private val healthLog: AppHealthLog
) : ViewModel() {
    private val _licenses = MutableStateFlow<List<LicenseEntry>>(emptyList())
    val licenses = _licenses.asStateFlow()
    private val _openLicense = MutableStateFlow<OpenLicense?>(null)
    val openLicense = _openLicense.asStateFlow()
    private val _supportReport = MutableStateFlow<String?>(null)
    val supportReport = _supportReport.asStateFlow()
    private var textJob: Job? = null

    fun loadLicenses() {
        if (_licenses.value.isNotEmpty()) return
        viewModelScope.launch { _licenses.value = licenseCatalog.entries() }
    }

    fun openLicense(entry: LicenseEntry) {
        textJob?.cancel()
        _openLicense.value = OpenLicense(entry)
        textJob = viewModelScope.launch {
            _openLicense.value = OpenLicense(entry, licenseCatalog.text(entry))
        }
    }

    fun closeLicense() {
        textJob?.cancel()
        _openLicense.value = null
    }

    fun openSupportReport() {
        viewModelScope.launch {
            _supportReport.value = withContext(Dispatchers.IO) { healthLog.buildReport() }
        }
    }

    fun closeSupportReport() {
        _supportReport.value = null
    }
}
