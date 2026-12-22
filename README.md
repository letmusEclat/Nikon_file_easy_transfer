# Nikon Easy Transfer

Aplicación Android nativa y ligera para explorar y transferir fotografías desde una Nikon D5600 mediante PTP/IP, sin depender de SnapBridge.

## Estado

La versión 0.1.7 conecta el teléfono al punto de acceso Wi-Fi de la cámara, abre la sesión PTP/IP y muestra una galería de miniaturas con selección múltiple. Muestra primero las tomas más recientes y añade grupos de 30 archivos al desplazarte. Las fotos se descargan en `Pictures/NikonD5600` o `DCIM/NikonD5600` y los vídeos en `DCIM/NikonD5600`. El servicio en primer plano comprueba la longitud de cada archivo antes de publicarlo.

Mientras la app está visible, una consulta ligera de almacenamiento mantiene activa la sesión en las pausas. La pantalla se mantiene encendida al explorar la galería conectada. Si se interrumpe la sesión, la app intenta recuperar primero PTP sobre el enlace Wi-Fi disponible. La reconexión automática se puede desactivar en Ajustes. Un archivo interrumpido vuelve a empezar desde el primer byte y se reintenta hasta dos veces.

## Filtros de la galería

- **Formato** abre en JPEG y permite elegir RAW (NEF), vídeo o todos los formatos.
- **Estrellas** admite todas las calificaciones, una cantidad exacta de una a cinco estrellas, fotos sin calificar y rechazadas. Las dos condiciones se aplican juntas. Cambiar un filtro vuelve al inicio y limpia la selección.
- La barra de actividad indica si se están consultando imágenes, estrellas o miniaturas. Los resultados aparecen durante la búsqueda. El contador de objetos revisados incluye los descartados por el filtro.
- Cuando se elige una cantidad de estrellas, la búsqueda recorre el índice hasta reunir 30 coincidencias o agotar la tarjeta. Al acercarte al final continúa automáticamente. Puedes cambiar de filtro o salir de la pestaña para interrumpir una búsqueda larga.
- La app conserva las calificaciones leídas durante la sesión. Los archivos cuya calificación no se puede consultar quedan fuera de los filtros por estrellas. Consultar estrellas no modifica los originales.

## Compilar y probar

Requiere JDK 17. El workflow de GitHub Actions genera el APK de depuración como artefacto.

```bash
./gradlew :ptpip-core:test
./gradlew :app:assembleDebug
```

Consulta las [instrucciones de prueba con la D5600 y ADB](docs/pruebas-reales.md) y las [notas de protocolo](docs/protocol-notes.md).
