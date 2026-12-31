package com.nikoneasy.transfer.nfc

import android.app.Activity
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.nikoneasy.transfer.ConnectionLog

internal sealed interface ScanResult {
    data object Disabled : ScanResult
    data object Timeout : ScanResult
    class Unknown(val format: String) : ScanResult
    data object Error : ScanResult
    class Found(val camera: CameraTag) : ScanResult
}

/** Own the reader only while the explicit NFC dialog is open and the activity is resumed. */
@Composable
internal fun CameraNfcReader(
    activity: Activity, adapter: NfcAdapter, ssid: String, onResult: (ScanResult) -> Unit
) {
    val callback = rememberUpdatedState(onResult)
    LifecycleResumeEffect(activity, adapter, ssid) {
        val main = Handler(Looper.getMainLooper())
        var listening = true
        var registered = false
        fun finish(result: ScanResult) {
            if (!listening) return
            listening = false
            callback.value(result)
        }
        val timeout = Runnable { finish(ScanResult.Timeout) }
        try {
            if (!adapter.isEnabled) {
                finish(ScanResult.Disabled)
            } else {
                val flags = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
                    NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V
                adapter.enableReaderMode(activity, { tag ->
                    val result = try {
                        readCamera(tag, ssid)
                    } catch (_: Exception) {
                        ScanResult.Error
                    }
                    main.post { finish(result) }
                }, flags, null)
                registered = true
                main.postDelayed(timeout, 35_000L)
                ConnectionLog.add("NFC · esperando el toque en la marca N")
            }
        } catch (e: RuntimeException) {
            ConnectionLog.failure("NFC · activar lector", e)
            finish(ScanResult.Error)
        }
        onPauseOrDispose {
            listening = false
            main.removeCallbacks(timeout)
            if (registered) {
                try {
                    adapter.disableReaderMode(activity)
                } catch (e: RuntimeException) {
                    ConnectionLog.failure("NFC · detener lector", e)
                }
            }
        }
    }
}

private fun readCamera(tag: Tag, ssid: String): ScanResult {
    val ndef = Ndef.get(tag) ?: return ScanResult.Unknown("sin NDEF")
    val message = ndef.cachedNdefMessage ?: ndef.use {
        it.connect()
        it.ndefMessage
    } ?: return ScanResult.Unknown("NDEF vacío")
    val records = message.records
    if (records.size !in 1..32 || records.any { it.payload.size > 8192 }) {
        return ScanResult.Unknown("NDEF fuera de límites")
    }
    val camera = recognizeCamera(records.mapNotNull { it.cameraRecord() }, ssid)
        ?: return ScanResult.Unknown("NDEF · TNF " + records.joinToString(limit = 6) { it.tnf.toString() })
    return ScanResult.Found(camera)
}

private fun NdefRecord.cameraRecord(): TagRecord? {
    val bytes = payload
    return when (tnf) {
        NdefRecord.TNF_EXTERNAL_TYPE -> {
            val name = type.decodeToString().lowercase()
            if (':' in name) TagRecord(name, bytes) else null
        }
        NdefRecord.TNF_MIME_MEDIA -> toMimeType()?.takeIf { '/' in it }?.let { TagRecord(it, bytes) }
        NdefRecord.TNF_WELL_KNOWN -> when {
            type.contentEquals(NdefRecord.RTD_URI) ->
                toUri()?.let { TagRecord("uri", it.toString().encodeToByteArray()) }
            type.contentEquals(NdefRecord.RTD_TEXT) && bytes.isNotEmpty() -> {
                val offset = 1 + (bytes[0].toInt() and 0x3f)
                if (offset >= bytes.size) return null
                val charset = if (bytes[0] < 0) Charsets.UTF_16 else Charsets.UTF_8
                val text = String(bytes, offset, bytes.size - offset, charset)
                TagRecord("text", text.encodeToByteArray())
            }
            else -> null
        }
        NdefRecord.TNF_ABSOLUTE_URI -> TagRecord("uri", type)
        else -> null
    }
}
