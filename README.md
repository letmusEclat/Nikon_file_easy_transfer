# Nikon Easy Transfer

Aplicación Android nativa y ligera para explorar y transferir fotografías desde una Nikon D5600 mediante PTP/IP, sin depender de SnapBridge.

## Estado

La versión 0.1.27 conecta el teléfono al punto de acceso Wi-Fi de la cámara, abre la sesión PTP/IP y entra automáticamente en la galería de miniaturas con selección múltiple. Muestra primero las tomas más recientes y añade grupos de hasta 30 archivos al desplazarte. Las instalaciones nuevas guardan fotos en `Pictures/ChirpLink` y vídeos en `DCIM/ChirpLink`. Si ya elegiste otra ubicación se conserva esa preferencia. El servicio en primer plano comprueba la longitud de cada archivo antes de publicarlo.

Mientras la app está visible, una consulta ligera de almacenamiento mantiene activa la sesión en las pausas. La pantalla se mantiene encendida al explorar la galería conectada. Si se interrumpe la sesión, la app intenta recuperar primero PTP sobre el enlace Wi-Fi disponible. La reconexión automática se puede desactivar en Ajustes. Un archivo interrumpido vuelve a empezar desde el primer byte y se reintenta hasta dos veces.

## Conectar la cámara

La pantalla inicial lleva el encabezado **ChirpLink**. El nombre instalado sigue siendo **Nikon Easy Transfer**.

Chirp te avisa cuando busca la Nikon, se conecta, pierde la conexión o intenta recuperarla. Durante una transferencia distingue entre fotos y vídeos. El bocadillo muestra el estado actual y los avisos temporales informan del resultado. En **Descargas** puedes consultar el archivo, el porcentaje y el resultado de la última transferencia.

1. En la D5600, abre **Configuración → Wi‑Fi → Establecer conexión Wi‑Fi**.
2. En **Ajustes → Nikon D5600** escribe el nombre de red y la contraseña que aparecen en la cámara. Pulsa **Guardar y conectar**.
3. Si ya guardaste la red, pulsa **Buscar** desde Cámara, Galería o la guía de conexión. La app solicita a Android la red configurada. Acepta el diálogo del sistema si aparece.
4. Mientras aparece el radar, la flecha, el gesto Atrás o **Cancelar y volver** detienen la búsqueda. Si la conexión tarda más de 60 segundos, la app vuelve al inicio con un aviso.
5. Cuando la cámara confirme la sesión, se abrirá la galería. La flecha o el gesto Atrás vuelven al inicio y conservan la conexión. Pulsa **Descargar fotos** para volver a entrar o **Desconectar** para finalizar.

El indicador de conexión del encabezado y **Ajustes → Ayuda → Actividad y diagnóstico** abren el registro, que se puede copiar o limpiar.

### Iniciar la conexión con NFC

La [guía de Nikon](https://nikonimglib.com/snbr/onlinehelp/es/07_appendix_02.html) describe el toque en la marca N para iniciar el emparejamiento de SnapBridge. ChirpLink usa el toque como acceso directo a su conexión Wi‑Fi y PTP/IP. La D5600 dispone del modo Wi‑Fi directo desde el [firmware C 1.10](https://downloadcenter.nikonimglib.com/es/download/fw/543.html). El lector de ChirpLink no empareja por Bluetooth ni enciende el Wi‑Fi de la cámara.

1. En el teléfono desbloqueado, abre **Cámara → Usar NFC**. Si está desactivado, abre los ajustes de NFC y vuelve a ChirpLink. En teléfonos sin lector puedes usar **Buscar**.
2. En la D5600, abre **Configuración → Conectar con dispositivo inteligente**. Acerca la antena del celular a la marca **N** de la cámara. El lector espera hasta 35 segundos y se detiene al salir.
3. Cuando Chirp diga «¡Encontré tu Nikon!», separa el teléfono y activa **Configuración → Wi‑Fi → Establecer conexión Wi‑Fi** en la cámara. Con la red guardada, tras 1,5 segundos la app inicia la conexión. Acepta el aviso de Android.
4. Si falta la red o cambian las credenciales, comprueba el nombre y la contraseña en la pantalla de la Nikon antes de pulsar **Guardar y conectar**. Si la cámara tarda en activar su red, deja el Wi‑Fi encendido y pulsa **Buscar**.

El bocadillo de Chirp en Cámara indica si debes activar NFC, acercar el celular o repetir la lectura. Si se agota el tiempo, se detecta otra etiqueta o falla la lectura, pulsa **Leer otra vez**. **Cancelar** y el gesto Atrás cierran el lector. «¡Estamos conectados!» aparece cuando la Nikon confirma la sesión PTP/IP.

La compatibilidad con la etiqueta de la D5600 está pendiente de prueba física. El lector identifica registros NDEF de Nikon y SnapBridge, nombres D5600 compatibles y configuraciones Wi‑Fi WSC compatibles cuando existen. No presupone que la cámara incluya la clave. Una etiqueta desconocida no inicia la conexión. El diagnóstico omite la contraseña, el contenido y el identificador de la etiqueta.

## Las cuatro pestañas

- **Cámara** muestra a Chirp, que parpadea y mira hacia el punto que tocas. Tras cuatro segundos sin tocar la pantalla vuelve a mirar al frente. Esta pestaña muestra la conexión y las fotos nuevas entre las que ya cargó la galería. Comprueba nombre y tamaño contra los archivos guardados por la aplicación. **Descargar todo** requiere confirmación y recorre el filtro activo, incluidas las páginas pendientes. Disparo remoto y Live View quedan identificados como funciones no disponibles.
- **Galería** muestra tres columnas. Toca una foto para verla, mantén pulsada una miniatura o usa su círculo para seleccionarla. La barra inferior permite descargar la selección. Sin cámara, la ardilla olvidadiza aparece sobre «No hay fotos que mostrar» y el botón «Buscar». La ardilla dormida acompaña las búsquedas sin resultados, la tarjeta vacía y la pantalla de Descargas sin archivos. La animación se repite mientras la vista está activa. Si Android desactiva las animaciones se muestra una imagen fija del GIF.
- **Descargas** agrupa por fecha de guardado los originales que la aplicación ha publicado en el teléfono. Sigue disponible sin la Nikon. Toca un archivo para abrirlo o pulsa **Compartir**, elige los archivos y confirma para abrir el selector de Android. El indicador de progreso permite cancelar las descargas en curso.
- **Ajustes** configura la conexión, el álbum, las notificaciones de finalización y el enlace al abrir la app. La notificación de progreso del servicio se gestiona por separado. Solo se transfieren originales. En **Guardar en** también puedes limpiar la caché. La ayuda contiene la guía de conexión.

## Ver una foto

Toca la imagen para abrir el visor a pantalla completa. La miniatura aparece mientras llega el JPEG original o la vista previa JPEG incluida en un NEF. El porcentaje indica el progreso de la lectura. La resolución de visualización se adapta a la memoria disponible, con un máximo de ocho megapíxeles. El archivo temporal privado se elimina al terminar la lectura y la preparación de la imagen.

- Desliza a la izquierda para ver la siguiente foto y a la derecha para volver. El visor usa el orden y los filtros de la galería, omite los vídeos y solicita más fotos al acercarte al final. El signo + junto al contador indica que aún quedan archivos por consultar.
- Toca dos veces para ampliar o recuperar el encuadre completo. Mientras la foto esté ampliada, arrastrar desplaza la imagen. Vuelve al encuadre completo para cambiar de foto.
- Separa o junta dos dedos para ajustar el zoom y arrastra para recorrer la foto.
- Toca una vez para ocultar o mostrar los controles. Usa la equis o el gesto Atrás para volver a la galería junto a la última foto que viste.
- Marca la casilla de la esquina para seleccionar una foto y descargar el original. Los vídeos conservan la selección al tocar la tarjeta.

## Filtros de la galería

Toca el icono de ajustes junto al contador de la galería y pulsa **Aplicar** tras elegir los filtros.

- **Formato** abre en JPEG y permite elegir RAW (NEF), vídeo o todos los formatos.
- **Estrellas** admite todas las calificaciones, una cantidad exacta de una a cinco estrellas, fotos sin calificar y rechazadas. Se combina con el formato y la fecha. Cambiar un filtro vuelve al inicio y limpia la selección.
- **Todas las fechas** abre el calendario. También puedes tocar **Último día** o el encabezado de una fecha. En Filtros, **Restablecer filtros** vuelve a JPEG, todas las fechas y todas las estrellas. **Último día** toma la fecha más reciente del formato elegido, aunque la galería esté vacía. Las flechas consultan los días con archivos de ese formato antes de comprobar las estrellas. Puedes recorrer varias fechas y pulsar **Aplicar** una sola vez. **Cancelar** conserva la galería original. Si el índice está desordenado, las flechas avanzan por días de calendario. La ✕ quita la fecha sin cambiar los demás filtros. Se usa el día registrado en la cámara.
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
