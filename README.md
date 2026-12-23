# Nikon Easy Transfer

Aplicación Android nativa y ligera para explorar y transferir fotografías desde una Nikon D5600 mediante PTP/IP, sin depender de SnapBridge.

## Estado

La versión 0.1.13 conecta el teléfono al punto de acceso Wi-Fi de la cámara, abre la sesión PTP/IP y entra automáticamente en la galería de miniaturas con selección múltiple. Muestra primero las tomas más recientes y añade grupos de hasta 30 archivos al desplazarte. Las fotos se descargan en `Pictures/NikonD5600` o `DCIM/NikonD5600` y los vídeos en `DCIM/NikonD5600`. El servicio en primer plano comprueba la longitud de cada archivo antes de publicarlo.

Mientras la app está visible, una consulta ligera de almacenamiento mantiene activa la sesión en las pausas. La pantalla se mantiene encendida al explorar la galería conectada. Si se interrumpe la sesión, la app intenta recuperar primero PTP sobre el enlace Wi-Fi disponible. La reconexión automática se puede desactivar en Ajustes. Un archivo interrumpido vuelve a empezar desde el primer byte y se reintenta hasta dos veces.

## Conectar la cámara

La pantalla inicial lleva el encabezado **Nikon ChirpLink**. El nombre instalado sigue siendo **Nikon Easy Transfer**.

1. En la D5600, abre **Configuración → Wi‑Fi → Establecer conexión Wi‑Fi**.
2. Toca el engranaje y guarda el nombre de red y la contraseña que aparecen en la cámara.
3. Pulsa **Conectar a la cámara** o **Buscar cámaras disponibles**. La app solicita a Android la red configurada. Acepta el diálogo del sistema si aparece.
4. Mientras aparece el radar, la flecha, el gesto Atrás o **Cancelar y volver** detienen la búsqueda. Si la conexión tarda más de 60 segundos, la app vuelve al inicio con un aviso.
5. Cuando la cámara confirme la sesión, se abrirá la galería. La flecha o el gesto Atrás vuelven al inicio y conservan la conexión. Pulsa **Ver fotos en la cámara** para volver a entrar o **Desconectar** para finalizar.

La campana abre el diagnóstico con las opciones para copiar y limpiar el registro. El icono de Chirp en la barra inferior abre la guía de conexión. Bluetooth aparece como no disponible y permite continuar por Wi‑Fi.

## Ver una foto

Toca la imagen para abrir el visor a pantalla completa. La miniatura aparece mientras llega el JPEG original o la vista previa JPEG incluida en un NEF. El porcentaje indica el progreso de la lectura. La resolución de visualización se adapta a la memoria disponible, con un máximo de ocho megapíxeles. El archivo temporal privado se elimina al terminar la lectura y la preparación de la imagen.

- Desliza a la izquierda para ver la siguiente foto y a la derecha para volver. El visor usa el orden y los filtros de la galería, omite los vídeos y solicita más fotos al acercarte al final. El signo + junto al contador indica que aún quedan archivos por consultar.
- Toca dos veces para ampliar o recuperar el encuadre completo. Mientras la foto esté ampliada, arrastrar desplaza la imagen. Vuelve al encuadre completo para cambiar de foto.
- Separa o junta dos dedos para ajustar el zoom y arrastra para recorrer la foto.
- Toca una vez para ocultar o mostrar los controles. Usa la equis o el gesto Atrás para volver a la galería junto a la última foto que viste.
- Marca la casilla de la esquina para seleccionar una foto y descargar el original. Los vídeos conservan la selección al tocar la tarjeta.

## Filtros de la galería

- **Formato** abre en JPEG y permite elegir RAW (NEF), vídeo o todos los formatos.
- **Estrellas** admite todas las calificaciones, una cantidad exacta de una a cinco estrellas, fotos sin calificar y rechazadas. Se combina con el formato y la fecha. Cambiar un filtro vuelve al inicio y limpia la selección.
- **Todas las fechas** abre el calendario. También puedes tocar **Último día** o el encabezado de una fecha. Las flechas saltan a la fecha anterior o siguiente con archivos en el índice consultado, antes de comprobar las estrellas. La ✕ quita la fecha sin cambiar los demás filtros. Se usa el día registrado en la cámara.
- La barra de actividad indica si se están consultando imágenes, estrellas o miniaturas. Los resultados aparecen durante la búsqueda. El contador de objetos revisados incluye los descartados por el filtro.
- La app solicita a la cámara el índice del formato elegido cuando está disponible. Para localizar un día en un índice ordenado, consulta fechas espaciadas y acota los dos extremos del día. Si detecta fechas desordenadas o ausentes, continúa por bloques. Un cambio aislado de fecha en la cámara puede quedar fuera de las muestras y del intervalo. En ese caso usa **Todas las fechas** para revisar la tarjeta.
- Cada página reúne hasta 30 coincidencias y examina hasta 60 candidatos, además de las consultas para localizar la fecha. Si alcanza ese límite, desliza hacia arriba al final de la cuadrícula para continuar, incluso cuando el bloque esté vacío. Así puedes cambiar de filtro sin esperar a que se revise toda la tarjeta.
- La app conserva los índices, los metadatos y las calificaciones leídas durante la sesión. Los archivos cuya calificación no se puede consultar quedan fuera de los filtros por estrellas. Consultar estrellas no modifica los originales.

## Compilar y probar

Requiere JDK 17. El workflow de GitHub Actions genera el APK de depuración como artefacto.

```bash
./gradlew :ptpip-core:test
./gradlew :app:assembleDebug
```

Consulta las [instrucciones de prueba con la D5600 y ADB](docs/pruebas-reales.md) y las [notas de protocolo](docs/protocol-notes.md).
