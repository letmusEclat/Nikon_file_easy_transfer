# Nikon D5600 protocol notes

## Expected connection

- Camera access point: `192.168.1.1`
- PTP/IP TCP port: `15740`
- Two sockets are opened: command/data and event.
- Android binds the process and creates both sockets through the selected Wi-Fi `Network`.

## Hardware validation checklist

1. Enable **Setup → Wi-Fi → Establish Wi-Fi connection** on the D5600.
2. Save the displayed SSID and password in the app's Settings tab.
3. Tap **Conectar a la cámara** and accept Android's network dialog.
4. Open **Cámara**, select a JPEG, and download it.
5. Record the exact operation and response code here if the camera returns `0x200F`.

## Compatibility fallback

The first implementation uses standard `GetObjectHandles`, `GetObjectInfo`, `GetThumb`, and `GetObject`. If the real D5600 returns `AccessDenied (0x200F)`, capture the camera mode and response so a Nikon `AdvancedTransfer (0x9010)` adapter can be added without changing the UI or MediaStore layer.

## File formats, capture dates and ratings in 0.1.11

The app requests format-specific GetObjectHandles for JPEG (`0x3801`) and uses the device's advertised image formats to select candidates for video and RAW. See the [D5600 capability dump](https://github.com/gphoto/libgphoto2/blob/master/camlibs/ptp2/cameras/nikon-d5600.txt) and [libgphoto2 PTP format definitions](https://github.com/gphoto/libgphoto2/blob/master/camlibs/ptp2/ptp.h). A card with QuickTime movies (`0x300D`) can return just those handles. When several formats match, the general handle list restores card order. If no suitable format is advertised or filtering is rejected, the app uses the general index and checks filenames locally. Retrieving a list of handles does not require GetObjectInfo for every file.

The catalog caches metadata within a connection. For one storage it checks both ends of the list and probes nine evenly spaced positions before looking for the two date boundaries by binary search. All comparisons use the camera's local capture day. Day navigation uses the nearest dates in that index, before applying ratings. Missing or contradictory samples, or multiple storage devices, trigger a sequential search. Sampling cannot rule out isolated timestamp changes between probes.

Each page stops at 30 matches or 60 candidates, whichever comes first. Date probes are additional and reusable. A sparse block needs a new swipe before the app inspects another block. Diagnostics separate handle counts, examined candidates and fresh metadata calls. Thumbnail and rating operations are separate from these counts.

For photos, GetPartialObject reads bounded EXIF and XMP ranges. The reader follows JPEG APP1 segments or the TIFF directory in NEF files. It uses the [Adobe XMP Rating field](https://developer.adobe.com/xmp/docs/xmp-namespaces/xmp/) and recognizes TIFF Rating and RatingPercent. If file metadata cannot be read, the client checks for the MTP Rating property `0xDC8A` when the device advertises that operation. See the [PTP definitions in libgphoto2](https://github.com/gphoto/libgphoto2/blob/master/camlibs/ptp2/ptp.h). Unknown ratings are excluded from exact matches. All reads share the command mutex with thumbnails and transfers. There are no writes to the card.

