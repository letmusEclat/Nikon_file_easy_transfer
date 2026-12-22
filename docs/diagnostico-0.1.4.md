# Diagnóstico de Nikon Easy Transfer 0.1.4

Revisión del 22 de diciembre de 2026. Se usaron los registros de la app y de Android del 21 de diciembre (hora de Bogotá), el código de la versión instalada, Android Lint y conexiones TCP locales. El Motorola Edge 40 tenía Android 13 y permisos de dispositivos cercanos y notificaciones concedidos. No se instaló otra versión ni se realizó una sesión nueva con la D5600.

## Qué ocurrió

| Momento | Evidencia | Interpretación |
|---|---|---|
| 21:02:19–34, versión anterior | La cámara completó la sesión, devolvió el índice de 24.124 bytes y confirmó 12 lecturas de metadatos. La transacción 16 recibió los 146 bytes de datos tras una pausa de unos 10 s. Faltó la respuesta final y se produjo un error de socket. Android registró desasociación con motivo 4 a las 21:02:34.253. | Se perdió la sesión con datos en tránsito. La lectura del índice no demuestra una descarga de fotos. |
| 21:02:36–49 | Ocho rechazos de asociación en la interfaz local del teléfono con estado 16, AUTH_TIMEOUT. | En esos reintentos falló la negociación Wi-Fi. El estado por sí solo no identifica una contraseña incorrecta. |
| 21:24:54–21:25:04, versión 0.1.4 | Android asignó 192.168.1.2 en wlan1. Ambos canales TCP completaron su inicio. OpenSession salió a las 21:24:54.249 y hubo EOF a las 21:25:04.318. Android registró CMD_STOP a las 21:25:04.356 y motivo 4 a las 21:25:04.452. | El cierre observado precede al registro de desasociación. El código libera la red al fallar. El orden de estos registros asíncronos no prueba quién inició el corte ni que falte tráfico de mantenimiento. No intervino la galería. |
| 21:30:57, versión 0.1.4 | Android liberó la solicitud Wi-Fi 11925 de la app a las 21:30:57.673 con activeRequest nulo. A las 21:30:57.682 se registró IllegalStateException. No hay asociación satisfactoria ni DHCP de wlan1 para ese intento. | Muy probable onUnavailable. No hay evidencia de inicio de PTP. Falta la hora de inicio de la petición para afirmar que vencieron exactamente 30 s. |

En [CameraWifiConnector](../app/src/main/java/com/nikoneasy/transfer/wifi/CameraWifiConnector.kt) la misma excepción representa dos causas, red no disponible o fallo al vincular el proceso. [ConnectionLog](../app/src/main/java/com/nikoneasy/transfer/ConnectionLog.kt) conserva la clase y omite el mensaje en ambos casos. [Android](https://developer.android.com/reference/android/net/ConnectivityManager.NetworkCallback#onUnavailable()) permite que onUnavailable se dispare tanto al vencer el plazo como si el sistema no puede satisfacer la solicitud.

## Pruebas reproducibles

En la raíz del proyecto, con JDK 17 o 21 y el SDK configurado para Lint. En Windows conviene una ruta sin caracteres especiales. Usar --rerun-tasks al cambiar la variable evita resultados de caché.

```powershell
.\gradlew.bat :ptpip-core:test --rerun-tasks
.\gradlew.bat :app:lintDebug
$env:NIKON_DIAGNOSTICS = '1'
.\gradlew.bat :ptpip-core:test --rerun-tasks
Remove-Item Env:NIKON_DIAGNOSTICS
```

La [batería adicional](../ptpip-core/src/test/kotlin/com/nikoneasy/ptpip/ConnectionDiagnosticsTest.kt) usa un servidor de bucle local con codificación independiente del cliente. Se ejecutaron 21 pruebas, 17 correctas y 4 fallidas. Las cuatro comprobaciones de problemas abiertos son explícitas para poder reproducirlas sin modificar la compilación ordinaria.

- El cliente aceptó OpenSession con una demora de 10,07 s. Un cierre sin respuesta produjo EOF. Una sesión ya abierta devolvió un código PTP distinguible. El límite de lectura es de 15 s.
- Se probaron transacciones equivocadas, tarjeta ocupada, índice fragmentado de 6.030 identificadores, reanudación del catálogo, eventos en paralelo, falta de respuesta final, denegación de acceso y cortes de transferencia. Una carga sintética de 32 MiB se escribió en bloques de hasta 64 KiB.
- Dos comprobaciones fallaron al enviar ProbeRequest durante la apertura y después. No llegó ProbeResponse. [Wireshark](https://github.com/wireshark/wireshark/blob/master/epan/dissectors/packet-ptpip.c) identifica esos paquetes como tipos 13 y 14. No hay captura de esos paquetes en la D5600 real.
- Otra comprobación detectó ConnectionLost tras 15 s sin eventos, aunque GetStorageIDs seguía funcionando. El lector termina al agotar el tiempo. La interfaz no observa ese flujo, por lo que esta señal no desencadena por sí sola las desconexiones registradas.
- La cuarta prueba aceptó 512 bytes de 1.024 anunciados con respuesta final de éxito cuando no se pasó tamaño externo. Con tamaño esperado el cliente sí detectó la discrepancia. MediaStore le pasa el tamaño del objeto.

Android Lint encontró 1 error y 9 advertencias. Falta solicitar ubicación aproximada junto con la precisa para Android 12 y 12L. En Android 13 la app toma otra rama. Las advertencias son de dependencias, icono y compatibilidad de un atributo.

## Prioridades para la próxima corrección

1. Diferenciar búsqueda, indisponibilidad, vinculación y pérdida de red con un identificador de intento y tiempo transcurrido. Conservar los diagnósticos de un intento en curso aunque se limpie el historial previo. El permiso de notificaciones no debería bloquear el acceso a la cámara.
2. En MainViewModel, lost() ignora HANDSHAKING y la primera conexión solo intenta una sesión. Separar el reintento de sesión del de asociación y evitar dos recuperaciones simultáneas. Reabrir Wi-Fi únicamente si se perdió el enlace. Tratar aparte las cancelaciones del usuario.
3. Instrumentar el canal de eventos desde InitEventAck, distinguir silencio de EOF y comprobar si llegan sondas antes de introducir tráfico periódico. Validar la longitud total de los datos y limitar las asignaciones de memoria para metadatos.
4. Revisar la cola de descargas. Una excepción se registra, pero la cola continúa sin restaurar la sesión. Cancelar cierra el socket compartido. La caché de miniaturas usa solo el identificador y puede mezclar tarjetas. El índice de duplicados compara nombre y tamaño, sin fecha de captura. Son riesgos encontrados por lectura del código, no causas verificadas del incidente.

## Validación pendiente con la cámara

En cada prueba borrar el historial antes de pulsar conectar, mantener la cámara activa y copiar el registro después del resultado. Anotar qué muestra la pantalla de la Nikon. No compartir contraseñas.

1. Probar la sesión sin abrir la galería durante 30 s. Después abrirla y anotar el primer código y la última transacción confirmada.
2. Repetir con la misma configuración abriendo la galería inmediatamente. Si el enlace dura, verificar una descarga JPEG y comparar el tamaño.
3. Si hay cortes, repetir con el móvil sin conexión simultánea al Wi-Fi de casa. Esto interrumpe ADB inalámbrico. El registro queda localmente en la app y se puede recuperar al volver a la red de casa. Comparar varios intentos bajo ambas condiciones antes de atribuir el fallo a la coexistencia de redes.
