package com.panasonicac.controlpro.data.miraie

import com.panasonicac.controlpro.domain.AcDevice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

class MirAIeException(val kind: Kind, message: String, val http: Int? = null) : Exception(message) {
    enum class Kind { AUTH, PROTOCOL }
}

data class MirAIeSession(val userId: String, val accessToken: String, val refreshToken: String?)

@Singleton
class MirAIeApi @Inject constructor(private val diag: DiagLog) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
    private val json = "application/json".toMediaType()

    private fun exec(req: Request, what: String): String =
        http.newCall(req).execute().use { r ->
            val text = r.body?.string().orEmpty()
            diag.log("$what → HTTP ${r.code}", text)
            when {
                r.code == 401 || r.code == 403 -> throw MirAIeException(MirAIeException.Kind.AUTH, "Rejected by MirAIe (HTTP ${r.code}). Check your login.", r.code)
                !r.isSuccessful -> throw MirAIeException(MirAIeException.Kind.PROTOCOL, "MirAIe answered HTTP ${r.code}. The API may have changed.", r.code)
                else -> text
            }
        }

    suspend fun login(identifier: String, password: String): MirAIeSession = withContext(Dispatchers.IO) {
        val body = MirAIeProtocol.loginBody(identifier, password, MirAIeProtocol.scope()).toString().toRequestBody(json)
        val text = exec(Request.Builder().url("${MirAIeProtocol.AUTH_BASE}/userManagement/login").post(body).build(), "login")
        val j = try { JSONObject(text) } catch (e: JSONException) {
            throw MirAIeException(MirAIeException.Kind.PROTOCOL, "Login answer was not JSON")
        }
        val token = j.optString("accessToken")
        if (token.isBlank()) throw MirAIeException(MirAIeException.Kind.PROTOCOL,
            "Login answer had no accessToken – MirAIe may now require OAuth2. See Diagnostics.")
        MirAIeSession(j.optString("userId"), token, j.optString("refreshToken").ifBlank { null })
    }

    suspend fun devices(s: MirAIeSession): List<AcDevice> = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("${MirAIeProtocol.APP_BASE}/homeManagement/homes")
            .header("Authorization", "Bearer ${s.accessToken}").get().build()
        val list = try { MirAIeProtocol.parseDevices(exec(req, "homes"), s.userId) } catch (e: JSONException) {
            throw MirAIeException(MirAIeException.Kind.PROTOCOL, "Home list was not valid JSON")
        }
        if (list.isEmpty()) throw MirAIeException(MirAIeException.Kind.PROTOCOL, "No devices found in this MirAIe account")
        list
    }

    suspend fun status(s: MirAIeSession, deviceId: String): JSONObject = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("${MirAIeProtocol.APP_BASE}/deviceManagement/devices/$deviceId/mobile/status")
            .header("Authorization", "Bearer ${s.accessToken}").get().build()
        val text = exec(req, "status")
        try {
            val v = org.json.JSONTokener(text).nextValue()
            if (v is JSONArray) v.getJSONObject(0) else v as JSONObject
        } catch (e: Exception) { throw MirAIeException(MirAIeException.Kind.PROTOCOL, "Status answer was not JSON") }
    }
}
