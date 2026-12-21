package com.babyplayer.app.distance

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * 前台服务与界面之间共享的轻量运行时状态。
 * 服务与 Activity 位于同一进程，因此无需广播或绑定即可更新。
 */
data class GuardUiState(
    val running: Boolean = false,
    val blocked: Boolean = false,
    val distanceCm: Int? = null,
    val error: String? = null
)

object GuardRuntime {

    private val _state = MutableStateFlow(GuardUiState())
    val state: StateFlow<GuardUiState> = _state.asStateFlow()

    fun begin() {
        _state.value = GuardUiState(running = true)
    }

    fun setDistance(distanceCm: Int?) {
        _state.update { it.copy(distanceCm = distanceCm) }
    }

    fun setBlocked(blocked: Boolean) {
        _state.update { it.copy(blocked = blocked) }
    }

    fun finish(error: String? = null) {
        _state.value = GuardUiState(error = error)
    }
}
