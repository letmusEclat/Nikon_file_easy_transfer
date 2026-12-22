# Pruebas con cámara física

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

La prueba predeterminada recorre la primera página de hasta 30 archivos compatibles, omite carpetas y solicita una miniatura y el primer JPEG o NEF de hasta 64 MiB. Cuenta los bytes recibidos y vuelve a consultar los metadatos en la misma sesión. El mensaje «Fin de la prueba · cierre solicitado» indica una desconexión intencionada. La instrumentación descarta los bytes, deja la tarjeta intacta y no comprueba el contenido byte por byte. La interfaz y la publicación con MediaStore requieren una prueba aparte.

El script solo acepta resultados de la ejecución actual. Devuelve 0 si se confirma la D5600, la longitud y la consulta posterior, 1 si falla y 2 si la salida es insuficiente.
