package com.idealplayer.app.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.idealplayer.app.R
import com.idealplayer.app.core.common.rethrowIfCancellation
import com.idealplayer.app.core.security.ParentalControlManager
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Asks for the parental PIN before an action that would get around the lock, such as deleting a
 * list or pointing it at another source. Without an active lock the action runs straight away.
 */
@HiltViewModel
class ParentalGateViewModel @Inject constructor(
    private val manager: ParentalControlManager
) : ViewModel() {
    private var pendingAction: (() -> Unit)? = null
    private val _isAsking = MutableStateFlow(false)
    val isAsking: StateFlow<Boolean> = _isAsking.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    fun run(action: () -> Unit) {
        viewModelScope.launch {
            val policy = manager.snapshot()
            // An unreadable PIN cannot be entered; Settings offers its own reset for that case.
            if (policy.ready && policy.enabled && policy.isPinSet && !policy.recoveryRequired) {
                pendingAction = action
                _isAsking.value = true
            } else {
                action()
            }
        }
    }

    suspend fun lockedForMs(): Long = manager.lockedForMs()

    fun verify(pin: String, complete: (Boolean) -> Unit) {
        if (_busy.value) return
        _busy.value = true
        viewModelScope.launch {
            try {
                val accepted = runCatching { manager.authorize(pin) != null }
                    .getOrElse { it.rethrowIfCancellation(); false }
                // The grant only proves the PIN here; it must not stay valid for settings changes.
                if (accepted) manager.revokeAuthorization()
                val action = pendingAction.takeIf { accepted }
                if (accepted) dismiss()
                complete(accepted)
                action?.invoke()
            } finally {
                _busy.value = false
            }
        }
    }

    fun dismiss() {
        pendingAction = null
        _isAsking.value = false
    }
}

@Composable
internal fun ParentalGateDialog(gate: ParentalGateViewModel) {
    val isAsking by gate.isAsking.collectAsStateWithLifecycle()
    val busy by gate.busy.collectAsStateWithLifecycle()
    if (isAsking) {
        VerifyPinDialog(
            busy = busy,
            title = stringResource(R.string.a2_verify_pin_admin),
            lockedForMs = gate::lockedForMs,
            onVerify = gate::verify,
            onDismiss = gate::dismiss
        )
    }
}
