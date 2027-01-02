// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
/**
 * Global observable state holder (`StateFlow<EngineStatus>`) bridging [EngineService] lifecycle,
 * Watchdog Basic Auth probes, process group memory usage, and UI status banners.
 */
package com.piwebmobile.engine

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class EnginePhase {
    STOPPED,
    STARTING,
    RUNNING,
    RECOVERING,
    ERROR,
}

data class EngineStatus(
    val phase: EnginePhase = EnginePhase.STOPPED,
    val pid: Int? = null,
    val memoryMb: Int? = null,
    val restartCount: Int = 0,
    val lastAuthProbeOk: Boolean = false,
    val unauthenticatedRejectedOk: Boolean? = null,
    val detail: String = "Stopped",
)

object EngineStateHolder {
    private val _status = MutableStateFlow(EngineStatus())
    val status: StateFlow<EngineStatus> = _status.asStateFlow()

    fun update(transform: (EngineStatus) -> EngineStatus) {
        _status.value = transform(_status.value)
    }

    fun set(newStatus: EngineStatus) {
        _status.value = newStatus
    }
}
