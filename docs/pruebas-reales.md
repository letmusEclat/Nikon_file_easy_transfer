# Pruebas con cámara física

## Navegación y pérdida de sesión del 23 de diciembre de 2026

Motorola Edge 40, Android 13 y Nikon D5600. Se compararon los eventos de la actividad Android con el registro PTP de la app. Horas locales del teléfono en Bogotá.

| Versión | Último mantenimiento correcto | Android ejecutó onStop | Cierre del canal de eventos | Desde el último mantenimiento |
|---|---|---|---|---|
| 0.1.11 | 11:08:29.354 | 11:08:34.075 | 11:08:59.319 | 29,965 s |
| 0.1.12 | 11:14:07.637 | 11:14:08.063 | 11:14:37.724 | 30,087 s |

En la 0.1.11 se estableció la sesión PTP a las 11:07:29.040. A continuación solo hubo consultas de mantenimiento. En la 0.1.12 se observó la galería abierta y se leyeron 30 de 2.879 entradas. Con una fecha seleccionada se mostraron 60 de 327 entradas. Se comprobó por ADB que la flecha volvía al inicio, que **Ver fotos en la cámara** volvía a abrir la galería y que Atrás de Android dejaba el inicio conectado. La cámara continuó respondiendo hasta las 11:14:07. No se observó directamente el primer cambio del radar a la galería.

En ambas versiones, `MainActivity.onStop` desactiva `appVisible`. En ese estado `CameraSession` omite las consultas de mantenimiento. Tras unos 30 segundos sin respuesta PTP se registró `EOFException`, seguida de la pérdida de Wi-Fi. En la 0.1.12 Android notificó que la nueva solicitud de red no estaba disponible. El registro permite distinguir este corte de una acción de volver dentro de la propia app.

## Pruebas de la 0.1.4 del 22 de diciembre de 2026

Motorola Edge 40, Android 13, Nikon Easy Transfer 0.1.4 y Nikon D5600. Horas del teléfono en Bogotá. Las observaciones proceden de ADB, del registro de Android y de la salida de la instrumentación.

| Hora | Variante | Resultado |
|---|---|---|
| 16:51 y 16:56 | Aplicación | Ambos canales inicializados. EOF al abrir sesión en 10,063 y 10,064 s respectivamente. |
| 16:57 | Aplicación | OpenSession y GetDeviceInfo confirmados. Pérdida de red unos 32 s después. |
| 16:58 | joined | 6.024 identificadores y 30 consultas de metadatos correctas. La búsqueda inicial solo aceptaba JPEG. |
| 17:00:11 | joined | Cinco asociaciones 0x3001 de tamaño cero, luego un RAW. Miniatura de 8.635 bytes. El teléfono recibió 34.036.023 bytes en 21,24 s. GetObject y CloseSession devolvieron 0x2001. El canal de eventos agotó su espera durante la descarga. |
| 17:00:51 | baseline | Falló la asociación antes de TCP. Android registró tres AUTH_TIMEOUT. |
| 17:01:55 | baseline | Misma longitud RAW y miniatura. Tras 10,077 s llegó StartData con el tamaño correcto. La cabecera siguiente se interpretó como tipo -1425143795 y longitud 1.945.401.509. Android confirmó OutOfMemoryError al intentar reservar 1.945.401.513 bytes, con límite de 268.435.456. |
| 17:05:37 | Galería de la app | Tras cinco objetos, solicitudes de miniatura con respuesta 0x2009 y una espera de 10 s en GetObjectInfo, Android registró Connection reset. Los tres nuevos intentos fallaron con IllegalStateException. |

El motor 0.1.4 usa readExact(length - 8) para tipos desconocidos en DefaultPtpIpClient.operation. Se confirmó la causa de la asignación desmesurada. No se determinó por qué se interpretaron esos ocho bytes como cabecera ni si juntar las escrituras resuelve los cortes. Una transferencia por variante no basta para atribuir causalidad. La protección CheckedFrames se añadió al APK de prueba después de observar el fallo. Se compiló e instaló sin repetir la descarga. La versión 0.1.5 incorpora la validación en el motor de la app.

## Comprobaciones en la versión 0.1.5

La prueba utiliza el mismo gestor de sesión, el cliente PTP/IP y el catálogo de la app. Los modos de comparación `baseline`, `joined` y `pong` corresponden a la investigación de la versión anterior. Ahora el cliente agrupa cada solicitud, atiende las sondas de la cámara desde el inicio y valida las cabeceras antes de reservar memoria. Las lecturas de archivos se hacen por bloques.

La reconexión reutiliza la red que mantiene Android. Si el teléfono pierde el enlace, vuelve a solicitar la red. Se respeta el ajuste de reconexión automática. La galería conserva su posición si la cámara y el índice siguen iguales. El servicio puede reiniciar el archivo desde cero hasta dos veces y comprueba sus metadatos antes de escribir.

### Validación de la cabecera observada

El 22 de diciembre se ejecutó `./gradlew :ptpip-core:test --tests com.nikoneasy.ptpip.D5600CaptureTest`. El lector rechazó los dos enteros registrados en la prueba de las 17:01:55 antes de intentar reservar el cuerpo del paquete. El resultado fue una prueba superada. Esta comprobación local no requiere una cámara ni acredita que el enlace permanezca estable.

## Galería y cierre tras una pausa en la 0.1.5

El 22 de diciembre a las 17:39:00.123, el teléfono recibió la respuesta correcta a la miniatura de la transacción 112. A las 17:39:30.158 se cerró el canal de eventos con EOF. Android notificó la pérdida de Wi-Fi a las 17:39:31.373 y los tres intentos de solicitar la red fallaron. En la segunda sesión, el índice terminó de leerse a las 17:43:03.014 y el canal de eventos se cerró a las 17:43:33.013, tras 29,999 s. La secuencia es compatible con un cierre por inactividad, sin demostrar qué temporizador lo produjo.

En la versión 0.1.6, cada cinco segundos la app comprueba si lleva diez segundos sin respuesta y si el canal de comandos está libre. Cuando se cumplen ambas condiciones y la app está visible, solicita los identificadores de almacenamiento. El tiempo normal entre consultas en reposo es de diez a quince segundos.

La galería compara fechas de los dos extremos del índice para elegir el sentido de lectura. Ordena los archivos leídos por fecha de captura, con la fecha de modificación como alternativa. Si el índice de la tarjeta está desordenado, una foto de una página posterior puede insertarse entre las anteriores. La app mantiene la pantalla encendida al explorar la galería conectada.

## Prueba del 22 de diciembre en la 0.1.6 instalada

Se observó la app directamente por ADB en el Motorola Edge 40, con la D5600 conectada. La sesión ya estaba abierta, así que se usaron gestos en la interfaz normal para evitar el reinicio del proceso que implica la instrumentación.

| Hora del Motorola | Resultado |
|---|---|
| 17:46:33.457 | Sesión PTP establecida. |
| 17:47:05.659 | 60 archivos con fecha, de un índice de 6.024 objetos. |
| 17:47:09.444 | Miniatura correcta en la transacción 126. |
| 17:47:23.639 a 17:47:53.868 | Las consultas de mantenimiento 127 a 130 devolvieron 0x2001. |
| 17:48:25.750 | Tras más de un minuto de pausa y gestos de desplazamiento por ADB, la galería mostró 90 archivos. La miniatura 168 llegó completa. |
| 17:48:53.416 | Otra serie de gestos cargó 120 archivos. La solicitud de miniatura 229 devolvió 0x2001. |
| 17:49:54.430 | Tras 60,446 s desde la última miniatura, las seis consultas consecutivas de mantenimiento 230 a 235 devolvieron 0x2001. La sesión acumulaba 3 min 21 s. |

La app mantuvo la sesión y cargó dos páginas adicionales sin pulsar botones. Las fechas visibles en la cuadrícula estaban en orden descendente en las tres observaciones (6, 8 y 8 fechas, respectivamente). Esta comprobación cubre la galería en primer plano y la tarjeta probada. No comprueba el orden de los 6.024 objetos, ni el funcionamiento con la pantalla bloqueada.

## Galería de la 0.1.7

El 22 de diciembre a las 17:58:08, la D5600 anunció lectura parcial de archivos y no anunció lectura directa de propiedades MTP. En el Motorola se comprobó el inicio en JPEG, el indicador «Cargando imágenes… 12 de 2879 revisados» y la recepción de rangos de metadatos de 4.096 y 13.308 bytes. Los filtros de tipo y estrellas aparecen en la pantalla. Para validar la exactitud de las estrellas hay que contrastar al menos una imagen calificada en la cámara con la misma imagen en la galería.

## Comprobación del visor de la 0.1.8

1. Abre la galería, desplázate hasta una foto y toca el centro de la imagen. Debe aparecer la miniatura a pantalla completa y el progreso de la lectura.
2. Espera a que desaparezca el progreso. En el diagnóstico, una entrada «Visor» incluye el tipo y las dimensiones decodificadas. Comprueba el encuadre y la orientación.
3. Amplía con doble toque y prueba el zoom con dos dedos. Arrastra la foto ampliada y toca dos veces para volver a ajustarla a la pantalla.
4. Cierra el visor y comprueba que la cuadrícula sigue en el mismo lugar sin añadir la foto a la selección. Marca la casilla de la esquina para seleccionarla.
5. Repite con un NEF que tenga un JPEG incrustado. Prueba también cerrar el visor mientras carga y abrir otra foto para verificar que la lectura anterior no sustituye a la nueva.

## Gestos del visor en la 0.1.9

Para la comprobación automática con la D5600, ejecuta `.\tools\Test-NikonDevice.ps1 -Mode viewer` siguiendo los pasos de instalación de la sección siguiente. La prueba necesita al menos dos JPEG en la cámara. Abre el primero, espera la imagen de alta calidad, desliza hacia la siguiente y regresa a la anterior. Comprueba el identificador de cada foto y exige que la primera vuelva a cargar en alta calidad en la misma sesión.

Para comprobar también el zoom, los filtros y la continuidad de la galería, sigue estos pasos en la app.

1. Abre una foto intermedia del filtro actual. Desliza hacia la izquierda y después hacia la derecha. Verifica que el contador avanza y vuelve al mismo número, y que coincide el nombre de la foto inicial.
2. Amplía la imagen con doble toque y arrástrala. El contador debe permanecer en la misma foto. Vuelve al encuadre completo y cambia de foto. Repite con dos dedos.
3. Pasa rápidamente varias fotos durante la lectura en alta calidad. Verifica que la imagen final y su nombre corresponden a la última posición.
4. Navega más allá de las primeras 30 fotos. Comprueba que se cargan más resultados del filtro actual y que, al cerrar el visor, la última foto queda visible en la cuadrícula.
5. Repite con el filtro Todos para comprobar que el visor omite vídeos y con una sola foto disponible para comprobar los límites.

## Comprobación de fechas en la D5600

Con una tarjeta ordenada con al menos dos días de JPEG, `.\tools\Test-NikonDevice.ps1 -Mode dates` comprueba en la D5600 el restablecimiento desde una fecha vacía y el recorrido de ida y vuelta antes de aplicar. Cierra la conexión al terminar.

Para la revisión manual, con la cámara conectada abre la galería y selecciona un día sin fotos. Vuelve a **Filtros**, pulsa **Restablecer filtros** y **Último día**. Con una tarjeta de varios días, pulsa la flecha izquierda dos veces y la derecha una vez sin aplicar los pasos intermedios. Comprueba que cambia la fecha y que **Cancelar** vuelve al filtro inicial. Repite y pulsa **Aplicar** para ver solo las fotos de la fecha elegida. En el registro de conexión, las líneas «Fechas» indican los días vecinos y el número de lecturas de metadatos.

## Prueba de las vistas en 0.1.27

Instala los APK de la aplicación y de instrumentación. Con la Nikon desconectada y el teléfono desbloqueado, ejecuta `.\tools\Test-NikonDevice.ps1 -Mode screens`. Si el enlace automático está activo, la prueba cancela la búsqueda inicial sin cambiar tu preferencia. Comprueba que Chirp dice «Estamos sin conexión.»

En Cámara, Galería, Descargas y Ajustes, la prueba cuenta los píxeles de color `#F6E04D` de la pestaña activa y de un control de la vista. El registro debe incluir cuatro mediciones con ambos recuentos positivos. En Descargas comprueba «Ver galería» si está vacía o «Compartir» si hay archivos. No pulsa «Compartir».

Con las animaciones de Android activadas, toca a la izquierda, a la derecha y debajo de los ojos de Chirp en Cámara. Comprueba en los píxeles de la pantalla que las pupilas se desplazan hacia el toque y vuelven al centro después de cuatro segundos. Toca «Descargar fotos» y verifica que se abre la galería sin conexión. Comprueba que la ardilla olvidadiza aparece en Galería sin conexión y la ardilla dormida en Descargas si está vacía. Verifica la descripción y las proporciones de cada imagen y comprueba que Ajustes ya no ofrece la opción de ocultar a Chirp. Cuando Android permite animaciones, compara en memoria varios fotogramas del área de la ardilla y exige que cambie la imagen y que el GIF esté en bucle. No guarda capturas ni inicia envíos o descargas. Los modos `navigation`, `gallery` y `viewer` usan la cámara física.

## Prueba NFC con la Nikon física

En un teléfono con NFC, el modo `screens` comprueba el mensaje de Chirp según esté activo o desactivado el lector. Al cancelar, debe volver a «Estamos sin conexión.» y mostrar **Buscar**. Para comprobar el recorrido completo, instala los dos APK como se indica abajo, guarda la red correcta en la app y activa NFC. Usa ADB por USB si el móvil pierde la depuración inalámbrica al cambiar de red. Haz la prueba sin transferencias en curso.

1. Abre **Conectar con dispositivo inteligente** en la D5600 y deja el celular desbloqueado. Ejecuta `.\tools\Test-NikonDevice.ps1 -Mode nfc`. Esta prueba cancela la búsqueda inicial si el enlace automático está activo.
2. Cuando Chirp diga «Acércame a tu Nikon…», acerca el celular a la marca N. La prueba espera «¡Encontré tu Nikon!». Separa el teléfono, activa **Establecer conexión Wi‑Fi** en la D5600 y acepta el aviso de Android.
3. El modo `nfc` exige una lectura NFC nueva que inicie la solicitud de red, una sesión PTP/IP con una D5600, el canal de eventos activo y la apertura de la galería. Cierra la sesión al terminar. Si aparece una ventana para cambiar credenciales, cancela la prueba y verifica la configuración.

En caso de error, copia el registro desde el indicador de conexión. Las entradas NFC indican si hubo un problema de lectura, una etiqueta desconocida o un paso a Wi‑Fi. El [modo lector de Android](https://developer.android.com/reference/android/nfc/NfcAdapter#enableReaderMode(android.app.Activity,%20android.nfc.NfcAdapter.ReaderCallback,%20int,%20android.os.Bundle)) solo funciona con la aplicación en primer plano.

## Ejecución en Windows

Se requiere la app debug instalada, configurada y firmada con la misma clave de depuración que el APK de pruebas. La prueba reinicia el proceso de la app. Ejecutarla sin descargas activas, con el teléfono desbloqueado y la red de la Nikon encendida. Aceptar el diálogo Wi-Fi de Android si aparece. Reactivar la red de la cámara antes de cada intento.

```powershell
.\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest
.\.gradle\sdk\platform-tools\adb.exe install -r app/build/outputs/apk/debug/app-debug.apk
.\.gradle\sdk\platform-tools\adb.exe install -t -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
.\tools\Test-NikonDevice.ps1
```

Para probar la galería, ejecutar `.\tools\Test-NikonDevice.ps1 -Mode gallery`. La prueba abre la galería en la app, desplaza la cuadrícula mediante las acciones de accesibilidad y comprueba dos páginas en una tarjeta con más de 30 archivos. Verifica la ausencia de identificadores repetidos y el orden descendente de las fechas disponibles. Después de 45 segundos sin interacción exige que siga abierta la misma sesión PTP y vuelve a consultar los metadatos de la primera foto. No descarga originales. Al finalizar cierra la sesión de prueba.

Para varios teléfonos, seleccionar el mismo dispositivo con `-s` en ADB y `-Serial` en el script.

Con la cámara encendida y los permisos concedidos, ejecuta `.\tools\Test-NikonDevice.ps1 -Mode navigation` para comprobar la navegación. La prueba pulsa **Buscar**, espera que la galería se abra sola y vuelve al inicio con la flecha. Luego entra otra vez y pulsa Atrás de Android. Verifica que el inicio siga visible y que ambas acciones conserven la misma sesión PTP. Al finalizar cierra la conexión de prueba.

Para comprobar la cancelación manual, inicia una búsqueda, pulsa **Cancelar y volver** mientras aparece el radar y comprueba que regresa al inicio. Repite con la flecha y con el gesto Atrás. Si el diálogo del sistema está abierto, ciérralo primero. En el intento siguiente verifica que la búsqueda se inicia aunque el anterior se acabe de cancelar.

La prueba predeterminada recorre la primera página de hasta 30 archivos compatibles, omite carpetas y solicita una miniatura y el primer JPEG o NEF de hasta 64 MiB. Cuenta los bytes recibidos y vuelve a consultar los metadatos en la misma sesión. El mensaje «Fin de la prueba · cierre solicitado» indica una desconexión intencionada. La instrumentación descarta los bytes, deja la tarjeta intacta y no comprueba el contenido byte por byte. La interfaz y la publicación con MediaStore requieren una prueba aparte.

El script solo acepta resultados de la ejecución actual. Devuelve 0 si se confirma la D5600, la longitud y la consulta posterior, 1 si falla y 2 si la salida es insuficiente.

## Avisos de Chirp

Al conectar la D5600, comprueba que la galería muestra «¡Estamos conectados!» y que el aviso desaparece. En Cámara, el bocadillo sigue indicando la conexión. Durante una descarga de fotos debe aparecer «Descargando foticos…» y el porcentaje se actualiza por separado. Con un vídeo debe aparecer «Descargando vídeo…». Al finalizar o cancelar, comprueba que el resultado se anuncia una sola vez y que el contador de archivos permanece en Descargas hasta cerrarlo.

## Comprobar la búsqueda por formato y día

1. Conecta la D5600, abre **Cámara** y elige **Formato → Vídeo**. Mantén **Todas las fechas** y todas las estrellas. Espera a que termine la primera consulta sin desplazar la cuadrícula.
2. En **Actividad y diagnóstico**, busca las líneas **Índice PTP**, **Índice · VIDEO** y **Catálogo** de ese intento. Anota la cantidad de identificadores, los candidatos revisados y las consultas de metadatos. Estas últimas cuentan lecturas nuevas de información de archivo. No incluyen la lista de identificadores, las miniaturas ni las estrellas.
3. Vuelve a **Cámara** y toca una fecha que tenga vídeos. Comprueba que todos los resultados sean de ese día. Usa las flechas para recorrer las fechas de la tarjeta y la ✕ para volver a la lista. Si la tarjeta no tiene vídeos, prueba la navegación con JPEG.
4. Elige un día sin archivos entre dos eventos. Si la app encontró ambos límites, comprueba que las flechas lleven a los eventos vecinos. Si muestra búsqueda por bloques, espera a que termine un bloque y desliza hacia arriba para continuar. Cada bloque revisa como máximo 60 candidatos adicionales a las consultas de orientación y fecha.
5. Repite una fecha ya consultada en la misma sesión y compara las lecturas de metadatos. Las entradas que siguen en memoria se reutilizan. Si ADB pierde la conexión al cambiar de red, copia el informe desde **Actividad y diagnóstico** al terminar.
