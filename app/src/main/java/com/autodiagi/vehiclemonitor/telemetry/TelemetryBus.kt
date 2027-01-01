package com.autodiagi.vehiclemonitor.telemetry

import com.autodiagi.vehiclemonitor.obd.polling.TelemetryFrame
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

object TelemetryBus {
    private val _frames = MutableSharedFlow<TelemetryFrame>(extraBufferCapacity = 64)
    val frames: SharedFlow<TelemetryFrame> = _frames.asSharedFlow()

    fun emit(frame: TelemetryFrame) {
        _frames.tryEmit(frame)
    }
}

