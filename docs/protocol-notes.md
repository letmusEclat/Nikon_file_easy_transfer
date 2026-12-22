# Nikon D5600 protocol notes

## Expected connection

- Camera access point: `192.168.1.1`
- PTP/IP TCP port: `15740`
- Two sockets are opened: command/data and event.
- Android binds the process and creates both sockets through the selected Wi-Fi `Network`.

## Hardware validation checklist

1. Enable **Setup → Wi-Fi → Establish Wi-Fi connection** on the D5600.
2. Save the displayed SSID and password in the app's Settings tab.
3. Tap **Buscar y conectar** and accept Android's network dialog.
4. Open **Cámara**, select a JPEG, and download it.
5. Record the exact operation and response code here if the camera returns `0x200F`.

## Compatibility fallback

The first implementation uses standard `GetObjectHandles`, `GetObjectInfo`, `GetThumb`, and `GetObject`. If the real D5600 returns `AccessDenied (0x200F)`, capture the camera mode and response so a Nikon `AdvancedTransfer (0x9010)` adapter can be added without changing the UI or MediaStore layer.

## Ratings and file formats in 0.1.7

The JPEG filter first requests format `0x3801` from GetObjectHandles. If the camera rejects filtering, the app reads the full index and filters the metadata locally. All formats also undergo a local kind check.

For photos, GetPartialObject reads bounded EXIF and XMP ranges. The reader follows JPEG APP1 segments or the TIFF directory in NEF files. It uses the [Adobe XMP Rating field](https://developer.adobe.com/xmp/docs/xmp-namespaces/xmp/) and recognizes TIFF Rating and RatingPercent. If file metadata cannot be read, the client checks for the MTP Rating property `0xDC8A` when the device advertises that operation. See the [PTP definitions in libgphoto2](https://github.com/gphoto/libgphoto2/blob/master/camlibs/ptp2/ptp.h). Unknown ratings are excluded from exact matches. All reads share the command mutex with thumbnails and transfers. There are no writes to the card.

