# Project conventions

- Keep `ptpip-core` free of Android dependencies and validate it with `./gradlew :ptpip-core:test`.
- Stream camera objects to an `OutputStream`; never buffer full photos or videos in memory.
- Android sockets must use the `SocketFactory` of the camera Wi-Fi network.
- Publish MediaStore entries only after a successful, size-checked transfer.
- Build the APK in CI with `./gradlew :app:assembleDebug`.

