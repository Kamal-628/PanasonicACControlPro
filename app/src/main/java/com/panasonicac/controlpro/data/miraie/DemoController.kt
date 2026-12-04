package com.panasonicac.controlpro.data.miraie

import com.panasonicac.controlpro.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import javax.inject.Inject
import javax.inject.Singleton

/** SIMULATED controller. Nothing is sent anywhere. Every result is CommandResult.Simulated. */
@Singleton
class DemoController @Inject constructor() : AcController {
    override val isDemo = true
    private val _state = MutableStateFlow(AcState(roomTemp = 29f, vSwing = 0, hSwing = 0, display = true, clean = false,
        reported = setOf(Field.PS, Field.ACTMP, Field.RMTMP, Field.ACMD, Field.ACFS, Field.ACVS, Field.ACHS, Field.ACDC, Field.ACEM, Field.ACPM, Field.ACEC),
        updatedAt = System.currentTimeMillis()))
    override val state: StateFlow<AcState> = _state
    override val connection: StateFlow<ConnectionStatus> = MutableStateFlow(ConnectionStatus.DEMO)
    override val devices: StateFlow<List<AcDevice>> =
        MutableStateFlow(listOf(AcDevice("demo", "Living Room AC (demo)", "demo", "demo")))
    override val lastError: StateFlow<String?> = MutableStateFlow(null)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    override suspend fun connect() = Result.success(Unit)
    override suspend fun refresh() = Result.success(Unit)
    override suspend fun selectDevice(id: String) {}

    override suspend fun send(commands: List<AcCommand>): CommandResult {
        delay(400)
        _state.update { st ->
            var s = st
            for (c in commands) s = when (c) {
                is AcCommand.Power -> s.copy(power = c.on)
                is AcCommand.Temperature -> s.copy(targetTemp = c.celsius.coerceIn(AcLimits.MIN_TEMP, AcLimits.MAX_TEMP))
                is AcCommand.Mode -> s.copy(mode = c.mode)
                is AcCommand.Fan -> s.copy(fan = c.speed)
                is AcCommand.Boost -> s.copy(boost = c.boost)
                is AcCommand.VSwing -> s.copy(vSwing = c.pos)
                is AcCommand.HSwing -> s.copy(hSwing = c.pos)
                is AcCommand.Display -> s.copy(display = c.on)
                is AcCommand.Clean -> s.copy(clean = c.on)
                is AcCommand.Nanoe -> s.copy(nanoe = c.on)
                is AcCommand.Converti -> s.copy(converti = c.percent)
                is AcCommand.CloudTimer -> s
            }
            s.copy(updatedAt = System.currentTimeMillis())
        }
        return CommandResult.Simulated()
    }

    override fun setForeground(foreground: Boolean) {
        job?.cancel()
        if (!foreground) return
        job = scope.launch {
            while (isActive) {
                delay(5000)
                _state.update { s ->
                    val room = s.roomTemp ?: 29f
                    val goal = if (s.power && s.mode != AcMode.FAN) s.targetTemp else 31f
                    val next = room + (goal - room).coerceIn(-0.3f, 0.3f)
                    s.copy(roomTemp = (next * 10).toInt() / 10f, updatedAt = System.currentTimeMillis())
                }
            }
        }
    }
}
