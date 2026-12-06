package io.github.elitap.co2ampel.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.elitap.co2ampel.data.ControlResult
import io.github.elitap.co2ampel.data.DeviceControlRepository
import io.github.elitap.co2ampel.data.TokenStore
import io.github.elitap.co2ampel.domain.DeviceControl
import io.github.elitap.co2ampel.domain.DeviceControlFormat
import io.github.elitap.co2ampel.domain.DeviceMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ControlStatus { NONE, LOADED, SAVED, BAD_TOKEN, NO_RIGHTS, CONFLICT, FAILED }

data class ControlState(
    val hasToken: Boolean = false,
    val mode: DeviceMode = DeviceMode.PRICE,
    val message: String = "",
    val sha: String? = null,
    val busy: Boolean = false,
    val status: ControlStatus = ControlStatus.NONE,
)

class ControlViewModel(app: Application) : AndroidViewModel(app) {
    private val tokens = TokenStore(app)
    private val repo = DeviceControlRepository()
    private val _state = MutableStateFlow(ControlState())
    val state: StateFlow<ControlState> = _state.asStateFlow()

    init {
        viewModelScope.launch { tokens.hasToken.collect { has -> _state.update { it.copy(hasToken = has) } } }
        reload()
    }

    fun setMode(mode: DeviceMode) = _state.update { it.copy(mode = mode) }

    fun setMessage(text: String) = _state.update { it.copy(message = text.take(DeviceControlFormat.MAX_MESSAGE * 2)) }

    fun saveToken(token: String) {
        viewModelScope.launch {
            runCatching { tokens.setToken(token) }
            reload()
        }
    }

    fun clearToken() {
        viewModelScope.launch { tokens.clear() }
    }

    fun reload() {
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val result = repo.load(runCatching { tokens.token() }.getOrNull())
            apply(result, ControlStatus.LOADED)
        }
    }

    fun save() {
        val s = _state.value
        val sha = s.sha ?: return reload()
        viewModelScope.launch {
            val token = runCatching { tokens.token() }.getOrNull()
            if (token == null) {
                _state.update { it.copy(status = ControlStatus.BAD_TOKEN) }
                return@launch
            }
            _state.update { it.copy(busy = true) }
            val control = DeviceControl(s.mode, s.message)
            apply(repo.save(token, control, sha), ControlStatus.SAVED)
        }
    }

    private fun apply(result: ControlResult, okStatus: ControlStatus) {
        _state.update {
            when (result) {
                is ControlResult.Loaded -> it.copy(
                    mode = result.control.mode,
                    message = result.control.message,
                    sha = result.sha,
                    busy = false,
                    status = okStatus,
                )
                ControlResult.BadToken -> it.copy(busy = false, status = ControlStatus.BAD_TOKEN)
                ControlResult.NoRights -> it.copy(busy = false, status = ControlStatus.NO_RIGHTS)
                ControlResult.Conflict -> it.copy(busy = false, status = ControlStatus.CONFLICT)
                ControlResult.Failed -> it.copy(busy = false, status = ControlStatus.FAILED)
            }
        }
    }
}
