package com.panasonicac.controlpro.data.miraie

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** In-memory ring buffer of redacted protocol events, shown in Diagnostics. Never persisted. */
@Singleton
class DiagLog @Inject constructor() {
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines

    fun log(title: String, detail: String = "") {
        val line = "${fmt.format(Date())}  $title" + if (detail.isBlank()) "" else "\n    ${redact(detail).take(400)}"
        _lines.value = (listOf(line) + _lines.value).take(200)
    }
    fun clear() { _lines.value = emptyList() }

    companion object {
        private val secret = Regex("\"(accessToken|refreshToken|password|token)\"\\s*:\\s*\"[^\"]*\"")
        fun redact(s: String) = s.replace(secret, "\"$1\":\"***\"")
    }
}
