package com.nikoneasy.ptpip

data class DeviceSummary(
    val manufacturer: String,
    val model: String,
    val deviceVersion: String,
    val serialNumber: String
)

enum class ObjectKind { JPEG, RAW, VIDEO, OTHER }

data class CameraObject(
    val handle: UInt,
    val storageId: UInt,
    val formatCode: Int,
    val size: Long,
    val fileName: String,
    val capturedAt: String,
    val kind: ObjectKind
)

sealed interface CameraEvent {
    data class ObjectAdded(val handle: UInt) : CameraEvent
    data object ConnectionLost : CameraEvent
}

class PtpException(message: String, val responseCode: Int? = null) : Exception(message)

val CameraObject.isMedia: Boolean
    get() = formatCode != 0x3001 && kind != ObjectKind.OTHER && size > 0 && fileName.isNotBlank()

val Throwable.isSessionFailure: Boolean
    get() = this is java.io.IOException ||
        (this is PtpException && (responseCode == null || responseCode == 0x2003 || responseCode == 0x201e))

