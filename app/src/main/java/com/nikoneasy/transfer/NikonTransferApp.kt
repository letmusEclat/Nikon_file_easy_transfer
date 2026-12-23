package com.nikoneasy.transfer

import android.app.Application
import com.nikoneasy.ptpip.DefaultPtpIpClient
import com.nikoneasy.transfer.storage.MediaStoreWriter
import com.nikoneasy.transfer.storage.ThumbnailCache
import com.nikoneasy.transfer.storage.PreviewReader
import com.nikoneasy.transfer.wifi.CameraWifiConnector

class NikonTransferApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        ConnectionLog.init(this)
        val client = DefaultPtpIpClient(report = ConnectionLog::add)
        container = AppContainer(
            session = CameraSession(CameraWifiConnector(this), client),
            client = client,
            mediaStore = MediaStoreWriter(this),
            previews = PreviewReader(cacheDir),
            thumbnails = ThumbnailCache(this)
        )
    }
}

data class AppContainer(
    val session: CameraSession,
    val client: DefaultPtpIpClient,
    val mediaStore: MediaStoreWriter,
    val previews: PreviewReader,
    val thumbnails: ThumbnailCache
)

