package com.nikoneasy.transfer

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import com.nikoneasy.ptpip.PtpException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

object ConnectionLog {
    private lateinit var store: SharedPreferences
    private val history = MutableStateFlow<List<String>>(emptyList())
    val lines = history.asStateFlow()
    private val format = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")

    fun init(context: Context) {
        store = context.getSharedPreferences("diagnostics", Context.MODE_PRIVATE)
        history.value = store.getString("entries", null)?.lines().orEmpty().filter { it.isNotBlank() }
    }

    @Synchronized fun add(message: String) {
        val entry = "${LocalDateTime.now().format(format)}  $message"
        save((history.value + entry).takeLast(200))
    }

    // Avoid arbitrary exception messages, which may include the network or a file name.
    fun failure(stage: String, error: Throwable) {
        val code = (error as? PtpException)?.responseCode?.let { " PTP 0x${it.toString(16)}" }.orEmpty()
        val detail = when {
            error is java.net.SocketTimeoutException -> " · tiempo agotado"
            error is java.io.EOFException -> " · canal cerrado por el otro extremo"
            error is java.net.SocketException -> listOf("ECONNRESET", "EPIPE", "ENETUNREACH",
                "ETIMEDOUT", "ECONNREFUSED", "Connection reset", "Socket closed", "Broken pipe",
                "Software caused connection abort").firstOrNull { error.message?.contains(it, true) == true }
                ?.let { " · $it" }.orEmpty()
            else -> ""
        }
        add("$stage · ${error.javaClass.simpleName}$code$detail")
    }

    @Synchronized fun clear() = save(emptyList())

    private fun save(entries: List<String>) {
        history.value = entries
        store.edit().putString("entries", entries.joinToString("\n")).apply()
    }

    fun report() = "Nikon Easy Transfer ${BuildConfig.VERSION_NAME} · Android ${Build.VERSION.RELEASE} · ${Build.MODEL}\n" +
        history.value.joinToString("\n")
}
