package com.nikoneasy.transfer.nfc

import java.nio.ByteBuffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CameraTagTest {
    private val name = "D5600_0123456"
    private val pass = "Sample123"
    private val snap = "com.nikon.snapbridge.cmru"
    private val aar = TagRecord("android.com:pkg", snap.encodeToByteArray())
    private fun uri(value: String) = TagRecord("uri", value.encodeToByteArray())
    private fun field(type: Int, bytes: ByteArray) = ByteBuffer.allocate(4 + bytes.size)
        .putShort(type.toShort()).putShort(bytes.size.toShort()).put(bytes).array()
    private fun wifi(ssid: String = name, key: String = pass, auth: Int = 32): TagRecord {
        val credential = field(0x1045, ssid.encodeToByteArray()) +
            field(0x1003, byteArrayOf(0, auth.toByte())) + field(0x1027, key.encodeToByteArray())
        return TagRecord("application/vnd.wfa.wsc", field(0x100e, credential))
    }

    @Test fun snapBridgeAppRecordOnlyStartsWithSavedSettings() {
        val tag = assertNotNull(recognizeCamera(listOf(aar), ""))
        assertEquals(TagSource.SNAPBRIDGE, tag.source)
        assertNull(tag.network)
        assertTrue(tag.canUseSaved(name, pass))
        assertFalse(tag.canUseSaved("", ""))
    }

    @Test fun acceptsCanonicalLinksWithoutFollowingThem() {
        for (link in listOf("https://nikonimglib.com/snbr/", "market://details?id=$snap",
            "https://play.google.com/store/apps/details?hl=es&id=$snap")) {
            assertEquals(TagSource.SNAPBRIDGE, recognizeCamera(listOf(uri(link)), "")?.source)
        }
    }

    @Test fun rejectsUnrelatedTagsAndLookalikeDomains() {
        for (record in listOf(aarWithSuffix(), uri("https://nikonimglib.com.example.org/snbr/"),
            uri("https://snapbridge.nikon.com@example.org/"), uri("market://details?id=$snap.bad"),
            uri("%"), TagRecord("text", "My D5600 photos".encodeToByteArray()),
            TagRecord("application/octet-stream", name.encodeToByteArray()))) {
            assertNull(recognizeCamera(listOf(record), name))
        }
        assertNull(recognizeCamera(emptyList(), name))
    }

    private fun aarWithSuffix() = TagRecord(aar.type, aar.payload + 0.toByte())

    @Test fun detectsTheModelInTextAndBluetoothHandover() {
        val text = "NIKON D5600".encodeToByteArray()
        val ble = byteArrayOf(2, 1, 6, (text.size + 1).toByte(), 9) + text
        val bluetooth = "application/vnd.bluetooth.le.oob"
        assertEquals(TagSource.D5600, recognizeCamera(listOf(TagRecord("text", text)), "")?.source)
        assertEquals(TagSource.D5600, recognizeCamera(listOf(TagRecord(bluetooth, ble)), "")?.source)
        assertNull(recognizeCamera(listOf(TagRecord(bluetooth, ble.copyOf(ble.size - 1))), ""))
        assertNull(recognizeCamera(listOf(TagRecord(bluetooth, byteArrayOf(-1, 8))), ""))
    }

    @Test fun onlyIdenticalWifiCredentialsCanSkipReview() {
        val tag = assertNotNull(recognizeCamera(listOf(aar, wifi()), ""))
        assertEquals(TagSource.WIFI, tag.source)
        assertEquals(name, tag.network?.ssid)
        assertEquals(pass, tag.network?.password)
        assertFalse(tag.network.toString().contains(pass))
        assertTrue(tag.canUseSaved(name, pass))
        assertFalse(tag.canUseSaved(name, "old-password"))
        assertFalse(tag.canUseSaved("D5600_other", pass))
        assertFalse(tag.canUseSaved("", ""))
    }

    @Test fun rejectsUnrelatedOrUnsupportedWifiEvenWithAnAppRecord() {
        for (record in listOf(wifi("Cafe"), wifi(key = "short"), wifi(auth = 1), wifi(key = "abc\u0000defg"),
            wifi(key = "a".repeat(64)), wifi("D5600_" + "a".repeat(27)), wifi(""))) {
            assertNull(recognizeCamera(listOf(aar, record), name))
        }
        assertNotNull(recognizeCamera(listOf(wifi("MyCamera")), "MyCamera"))
        assertNull(recognizeCamera(listOf(wifi(), wifi()), name))
    }

    @Test fun checksAllFieldBoundariesAndDuplicateCredentials() {
        val token = wifi()
        for (n in token.payload.indices) {
            assertNull(recognizeCamera(listOf(TagRecord(token.type, token.payload.copyOf(n))), ""))
        }
        assertNull(recognizeCamera(listOf(TagRecord(token.type, token.payload + token.payload)), name))
        assertNull(recognizeCamera(listOf(TagRecord(token.type, byteArrayOf(16,14,-1,-1))), name))
        assertNull(recognizeCamera(List(33) { aar }, name))
        assertNull(recognizeCamera(listOf(aar, TagRecord("text", ByteArray(8193))), name))
    }
}
