package com.nikoneasy.transfer.nfc

import java.net.URI
import java.nio.ByteBuffer

/** Only normalized NDEF records, never a tag UID or a raw memory dump. */
internal class TagRecord(val type: String, val payload: ByteArray)

internal enum class TagSource { SNAPBRIDGE, NIKON, D5600, WIFI }

// Deliberately avoid generated toString() for credentials.
internal class CameraNetwork(val ssid: String, val password: String)

internal class CameraTag(val source: TagSource, val network: CameraNetwork? = null) {
    fun canUseSaved(ssid: String, password: String): Boolean =
        ssid.isNotBlank() && (network == null || (network.ssid == ssid && network.password == password))
}

private const val SNAPBRIDGE = "com.nikon.snapbridge.cmru"
private val model = Regex("""(?:NIKON[ _-]*)?D5600(?:[ _-][a-z0-9._ -]+)?""", RegexOption.IGNORE_CASE)

/** A tag is a discovery hint. Only the existing Wi-Fi + PTP/IP session can report CONNECTED. */
internal fun recognizeCamera(records: List<TagRecord>, savedSsid: String): CameraTag? {
    if (records.size !in 1..32 || records.any { it.payload.size > 8192 }) return null
    var source: TagSource? = null
    var network: CameraNetwork? = null
    for (record in records) {
        val type = record.type
        val bytes = record.payload
        when {
            type == "application/vnd.wfa.wsc" -> {
                if (network != null) return null
                val candidate = readWifi(bytes) ?: return null
                if (candidate.ssid != savedSsid && !model.matches(candidate.ssid)) return null
                network = candidate
            }
            type == "android.com:pkg" && bytes.decodeToString() == SNAPBRIDGE -> source = TagSource.SNAPBRIDGE
            type == "uri" && isSnapBridgeLink(bytes.decodeToString()) -> source = TagSource.SNAPBRIDGE
            type.startsWith("nikon.com:") || type.startsWith("application/vnd.nikon.") -> source = TagSource.NIKON
            type == "text" && model.matches(bytes.decodeToString()) -> source = TagSource.D5600
            type == "application/vnd.bluetooth.le.oob" && hasCameraName(bytes) -> source = TagSource.D5600
        }
    }
    return if (network != null) CameraTag(TagSource.WIFI, network) else source?.let { CameraTag(it) }
}

private fun isSnapBridgeLink(value: String): Boolean {
    val uri = runCatching { URI(value) }.getOrNull() ?: return false
    if (uri.userInfo != null) return false
    val host = uri.host?.lowercase()
    val play = uri.scheme == "https" && host == "play.google.com" && uri.path == "/store/apps/details"
    val market = uri.scheme == "market" && host == "details"
    if (play || market) return uri.rawQuery?.split('&')?.contains("id=$SNAPBRIDGE") == true
    return uri.scheme in setOf("https", "http") && (host == "snapbridge.nikon.com" ||
        (host in setOf("nikonimglib.com", "www.nikonimglib.com") && uri.path.startsWith("/snbr/")))
}

// Read just the LE local name AD structures. No Bluetooth address or pairing data is used.
private fun hasCameraName(data: ByteArray): Boolean {
    var pos = 0
    while (pos < data.size) {
        val length = data[pos++].toInt() and 0xff
        if (length == 0 || length > data.size - pos) return false
        if (data[pos].toInt() in 8..9 && model.matches(data.decodeToString(pos + 1, pos + length))) return true
        pos += length
    }
    return false
}

// Wi-Fi Simple Configuration NFC token. Do not assume that a D5600 supplies one.
private fun readWifi(payload: ByteArray): CameraNetwork? {
    val credential = fields(payload)?.get(0x100e) ?: return null
    val fields = fields(credential) ?: return null
    val auth = fields[0x1003] ?: return null
    if (auth.size != 2 || auth[0].toInt() != 0 || auth[1].toInt() !in setOf(0x20, 0x22)) return null
    val name = fields[0x1045] ?: return null
    val key = fields[0x1027] ?: return null
    if (name.size !in 1..32 || key.size !in 8..63 || key.any { it.toInt() !in 32..126 }) return null
    val ssid = name.decodeToString()
    val password = key.decodeToString()
    if (ssid.isBlank() || ssid != ssid.trim() || ssid.any { it.isISOControl() || it == '\uFFFD' } ||
        password.isBlank()) return null
    return CameraNetwork(ssid, password)
}

private fun fields(bytes: ByteArray): Map<Int, ByteArray>? {
    val input = ByteBuffer.wrap(bytes)
    val result = mutableMapOf<Int, ByteArray>()
    while (input.hasRemaining()) {
        if (input.remaining() < 4 || result.size >= 64) return null
        val id = input.short.toInt() and 0xffff
        val length = input.short.toInt() and 0xffff
        if (length > input.remaining() || id in result) return null
        result[id] = ByteArray(length).also { input.get(it) }
    }
    return result
}
