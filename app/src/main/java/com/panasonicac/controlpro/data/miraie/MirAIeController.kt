package com.panasonicac.controlpro.data.miraie

import com.hivemq.client.mqtt.MqttClient
import com.hivemq.client.mqtt.datatypes.MqttQos
import com.hivemq.client.mqtt.mqtt3.Mqtt3AsyncClient
import com.panasonicac.controlpro.data.settings.Keys
import com.panasonicac.controlpro.data.settings.SettingsStore
import com.panasonicac.controlpro.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.future.await
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * REAL controller: MirAIe cloud (REST for login/discovery/status, MQTT for commands + live status).
 * It never reports success unless the cloud's status afterwards shows the change.
 */
@Singleton
class MirAIeController @Inject constructor(
    private val api: MirAIeApi,
    private val creds: CredentialStore,
    private val diag: DiagLog,
    private val settings: SettingsStore
) : AcController {
    override val isDemo = false
    private val _state = MutableStateFlow(AcState())
    private val _conn = MutableStateFlow(ConnectionStatus.NOT_CONFIGURED)
    private val _devices = MutableStateFlow<List<AcDevice>>(emptyList())
    private val _error = MutableStateFlow<String?>(null)
    override val state: StateFlow<AcState> = _state
    override val connection: StateFlow<ConnectionStatus> = _conn
    override val devices: StateFlow<List<AcDevice>> = _devices
    override val lastError: StateFlow<String?> = _error

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val ticks = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    private var session: MirAIeSession? = null
    private var device: AcDevice? = null
    private var mqtt: Mqtt3AsyncClient? = null
    @Volatile private var foreground = false

    private fun fail(e: Throwable): String {
        val msg = e.message ?: e.javaClass.simpleName
        when {
            e is MirAIeException && e.kind == MirAIeException.Kind.AUTH -> { session = null; _conn.value = ConnectionStatus.AUTH_REQUIRED }
            e is MirAIeException -> _conn.value = ConnectionStatus.ERROR
            e is IOException -> _conn.value = ConnectionStatus.OFFLINE
            else -> _conn.value = ConnectionStatus.ERROR
        }
        _error.value = msg
        diag.log("ERROR", msg)
        return msg
    }

    /** Log in + discover the device if we have not yet. Caller holds [mutex]. */
    private suspend fun ensureReady(): Pair<MirAIeSession, AcDevice> {
        val c = creds.get()
        if (c == null) { _conn.value = ConnectionStatus.NOT_CONFIGURED; throw MirAIeException(MirAIeException.Kind.AUTH, "No MirAIe account saved. Sign in under Settings.") }
        var s = session
        if (s == null) {
            _conn.value = ConnectionStatus.CONNECTING
            s = api.login(c.first, c.second); session = s
        }
        var d = device
        if (d == null) {
            val list = api.devices(s); _devices.value = list
            val wanted = settings.current().selectedDevice
            d = list.firstOrNull { it.id == wanted } ?: list.first(); device = d
        }
        return s to d
    }

    private suspend fun ensureMqtt(s: MirAIeSession, d: AcDevice): Mqtt3AsyncClient {
        mqtt?.let { if (it.state.isConnected) return it }
        val client = MqttClient.builder().useMqttVersion3()
            .identifier("an" + (100000..999999).random())
            .serverHost(MirAIeProtocol.MQTT_HOST).serverPort(MirAIeProtocol.MQTT_PORT)
            .sslWithDefaultConfig().buildAsync()
        // ASSUMPTION (community convention): username = homeId, password = accessToken.
        client.connectWith().simpleAuth().username(d.homeId).password(s.accessToken.toByteArray()).applySimpleAuth()
            .keepAlive(60).send().await()
        diag.log("MQTT connected", "${MirAIeProtocol.MQTT_HOST}:${MirAIeProtocol.MQTT_PORT}")
        for (t in listOf(MirAIeProtocol.statusTopic(d), MirAIeProtocol.connectionTopic(d))) {
            client.subscribeWith().topicFilter(t).qos(MqttQos.AT_LEAST_ONCE).callback { pub ->
                val text = String(pub.payloadAsBytes)
                diag.log("MQTT ← ${pub.topic}", text)
                if (pub.topic.toString().endsWith("/status")) runCatching {
                    _state.update { MirAIeProtocol.applyStatus(it, JSONObject(text), System.currentTimeMillis()) }
                    ticks.tryEmit(Unit)
                }
            }.send().await()
        }
        mqtt = client
        _conn.value = ConnectionStatus.CONNECTED
        return client
    }

    private suspend fun disconnectMqtt() {
        val c = mqtt ?: return; mqtt = null
        runCatching { c.disconnect().await() }
        diag.log("MQTT disconnected")
    }

    override suspend fun connect(): Result<Unit> = mutex.withLock {
        runCatching {
            val (s, d) = withAuthRetry { ensureReady().also { (ss, dd) -> applyRest(ss, dd) } }
            if (foreground) ensureMqtt(s, d) else _conn.value = ConnectionStatus.CONNECTED
            _error.value = null
        }.onFailure { fail(it) }
    }

    private suspend fun applyRest(s: MirAIeSession, d: AcDevice) {
        val j = api.status(s, d.id)
        _state.update { MirAIeProtocol.applyStatus(it, j, System.currentTimeMillis()) }
    }

    /** Run [block]; if the cloud rejects our token, drop the session, log in again from the saved credentials, retry once. */
    private suspend fun <T> withAuthRetry(block: suspend () -> T): T = try { block() } catch (e: MirAIeException) {
        if (e.kind != MirAIeException.Kind.AUTH || creds.get() == null) throw e
        diag.log("Session rejected – signing in again")
        session = null; device = null; disconnectMqtt()
        block()
    }

    override suspend fun refresh(): Result<Unit> = mutex.withLock {
        runCatching {
            withAuthRetry { val (s, d) = ensureReady(); applyRest(s, d) }
            if (_conn.value != ConnectionStatus.CONNECTED) _conn.value = ConnectionStatus.CONNECTED
            _error.value = null
        }.onFailure { fail(it) }
    }

    private suspend fun sendOnce(commands: List<AcCommand>): CommandResult {
        val (s, d) = ensureReady()
        val c = ensureMqtt(s, d)
        coroutineScope {
            val tick = async(start = CoroutineStart.UNDISPATCHED) { withTimeoutOrNull(6000) { ticks.first() } }
            for (cmd in commands) for (p in MirAIeProtocol.payloads(cmd)) {
                diag.log("MQTT → control", p.toString())
                withTimeout(8000) {
                    c.publishWith().topic(MirAIeProtocol.controlTopic(d)).qos(MqttQos.AT_LEAST_ONCE)
                        .payload(p.toString().toByteArray()).send().await()
                }
            }
            if (tick.await() == null) runCatching { applyRest(s, d) }  // no live echo: ask REST once
        }
        _error.value = null
        val checkable = commands.filter { it.isVerifiable() }
        return when {
            checkable.isEmpty() -> CommandResult.Unconfirmed("Sent. The AC does not report this setting back, so it cannot be verified.")
            checkable.all { it.isReflectedIn(_state.value) } ->
                if (checkable.size == commands.size) CommandResult.Confirmed() else CommandResult.Confirmed("Confirmed (timer part cannot be verified)")
            else -> CommandResult.Unconfirmed("Sent to the cloud, but the AC status did not change yet")
        }
    }

    override suspend fun send(commands: List<AcCommand>): CommandResult = mutex.withLock {
        try {
            if (_conn.value == ConnectionStatus.OFFLINE) {   // do not fire commands into the void
                val probe = runCatching { withAuthRetry { val (s, d) = ensureReady(); applyRest(s, d) } }
                if (probe.isFailure) return@withLock CommandResult.Failed("Offline – command not sent. " + fail(probe.exceptionOrNull()!!))
                _conn.value = ConnectionStatus.CONNECTED
            }
            withAuthRetry { sendOnce(commands) }
        } catch (e: CancellationException) { throw e }
        catch (e: Throwable) { CommandResult.Failed(fail(e)) }
        finally { if (!foreground) disconnectMqtt() }
    }

    override suspend fun selectDevice(id: String) = mutex.withLock {
        settings.set(Keys.DEVICE, id)
        disconnectMqtt()
        device = _devices.value.firstOrNull { it.id == id } ?: device
        _state.value = AcState()
    }

    override fun setForeground(foreground: Boolean) {
        this.foreground = foreground
        scope.launch {
            if (foreground) { if (creds.get() != null) connect() }
            else mutex.withLock { disconnectMqtt() }
        }
    }

    /** Called on sign-out: forget session and device. */
    suspend fun reset() = mutex.withLock {
        disconnectMqtt(); session = null; device = null
        _devices.value = emptyList(); _state.value = AcState(); _conn.value = ConnectionStatus.NOT_CONFIGURED
    }
}
