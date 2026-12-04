package com.panasonicac.controlpro.domain

import kotlinx.coroutines.flow.StateFlow

/** One interface, two implementations: MirAIeController (real cloud) and DemoController (fake). */
interface AcController {
    val isDemo: Boolean
    val state: StateFlow<AcState>
    val connection: StateFlow<ConnectionStatus>
    val devices: StateFlow<List<AcDevice>>
    val lastError: StateFlow<String?>
    suspend fun connect(): Result<Unit>
    suspend fun refresh(): Result<Unit>
    suspend fun send(commands: List<AcCommand>): CommandResult
    suspend fun selectDevice(id: String)
    /** True while the app is on screen. Real controller only keeps MQTT open then (battery). */
    fun setForeground(foreground: Boolean)
}
