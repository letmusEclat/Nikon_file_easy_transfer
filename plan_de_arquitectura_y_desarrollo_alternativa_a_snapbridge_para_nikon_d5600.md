# Plan Maestro: Aplicación Android Ultraligera para Nikon D5600 (Alternativa a SnapBridge)

## 1. Visión General y Objetivos del Proyecto

El objetivo es construir una aplicación Android propia que reemplace las funciones esenciales de **Nikon SnapBridge** para la **Nikon D5600**, eliminando sus problemas crónicos de desconexión, lentitud y consumo excesivo de recursos.

### Objetivos Principales
1. **Máxima ligereza y velocidad:** Minimizar el tamaño del APK, el uso de almacenamiento local y el consumo de memoria RAM, logrando transferencias rápidas y estables incluso con archivos grandes (JPG de 24 MP y RAW/NEF).
2. **Conectividad sin fricción y reconexión inteligente:** Saltarse la frágil conmutación automática Bluetooth -> Wi-Fi de SnapBridge. La app debe reconectar de forma automática tras una desconexión temporal o permitir hacerlo con **un solo botón ("Buscar y Conectar")**.

### Principios de Diseño y Cumplimiento Android
* **Estética familiar y directa:** Interfaz inspirada en la simplicidad visual de SnapBridge (o apps modernas como qDslrDashboard/Cascable), pero sin menús recargados ni pantallas de espera innecesarias.
* **Almacenamiento estándar:** Todas las fotos y videos se guardan en las carpetas públicas correctas de Android mediante `MediaStore` (`DCIM` o `Pictures`), apareciendo de inmediato en la galería o Google Fotos.
* **Respeto a los límites del sistema operativo:** Sin permisos invasivos innecesarios, con descargas estables en segundo plano mediante `ForegroundService` y compatibilidad moderna con *Scoped Storage*.

---

## 2. Evaluación de Viabilidad Técnica (Nikon D5600)

**Viabilidad general:** Alta.  
**Complejidad estimada:** Media (muy factible para desarrollar con asistencia de IA en fases iterativas).

### Cómo se comunica realmente la Nikon D5600
* **Protocolo de transferencia:** La cámara utiliza el estándar abierto **PTP/IP (ISO 15740)** sobre TCP en el puerto **`15740`**.
* **Dirección IP típica:** Al activar el punto de acceso Wi-Fi propio de la cámara, esta actúa como *Access Point* y servidor en la IP **`192.168.1.1`**.
* **Activación manual de Wi-Fi sin SnapBridge:** Según el *Addendum* oficial del manual de Nikon para la D5600, el menú de configuración incluye la opción **Wi-Fi -> Establecer conexión Wi-Fi** (*Establish Wi-Fi connection*), que levanta la red Wi-Fi mostrando directamente el SSID y la contraseña sin requerir emparejamiento Bluetooth previo.
* **Por qué Android suele "romper" la conexión Wi-Fi de las cámaras:** Cuando el celular se une a una red Wi-Fi sin salida a Internet, Android intenta enrutar el tráfico por datos móviles (4G/5G) o desconectar la red. La solución nativa correcta consiste en vincular el proceso de la app explícitamente a esa interfaz Wi-Fi mediante `ConnectivityManager.bindProcessToNetwork(network)` y crear los sockets desde `network.socketFactory`.
* **El papel de Bluetooth Low Energy (BLE):** La D5600 apaga su radio Wi-Fi rápidamente tras inactividad para ahorrar batería.
  * **Estrategia MVP (Nivel 1):** Operar 100 % por Wi-Fi directo automatizado. Es mucho más estable, rápido de construir y evita la complejidad de emparejamiento Bluetooth/BLE.
  * **Estrategia Avanzada (Nivel 2 - Opcional):** Añadir un pulso BLE para "despertar" el Wi-Fi de la cámara desde la app cuando haya caído en reposo, apoyándose en la ingeniería inversa de la comunidad abierta.

### Referencias Open Source Útiles (para guiar a la IA de código)
* **libgphoto2 (`ptp2` / `ptpip`):** Referencia histórica estándar de los comandos PTP/IP y particularidades de Nikon.
* **`AchooLuv/NikonLink` (`docs/PROTOCOL.md`):** Documentación práctica de handshake PTP/IP y tipos de datos para Nikon.
* **`subhashraveendran/aero-shutter`:** Implementación ligera de PTP/IP en puerto `15740` sobre `192.168.1.1`.
* **`gkoh/furble`, `hurui200320/nsg` y `HowenXu/snapbridge-id-extractor`:** Proyectos de referencia sobre el protocolo BLE propietario de Nikon (útiles únicamente si se aborda la Fase 5 opcional).

---

## 3. Arquitectura Propuesta (100 % Nativa en Kotlin)

Esta arquitectura separa claramente la lógica del protocolo binario de red en un módulo Kotlin/JVM puro (`ptpip-core`) de la capa de plataforma e interfaz Android (`app`):

```text
+---------------------------------------------------------------+
|                Capa UI (Jetpack Compose / Material 3)         |
|  [Estado y Botón Conectar]   [Galería]   [Cola y Ajustes]     |
+-------------------------------+-------------------------------+
                                |
+-------------------------------v-------------------------------+
|           Capa de Plataforma Android (Módulo :app)            |
|  - WifiNetworkSpecifier + NetworkCallback                     |
|  - bindProcessToNetwork() + network.socketFactory             |
|  - ForegroundService (descargas en segundo plano)             |
|  - MediaStore (guardado en DCIM/Pictures) + Caché LRU disco   |
+-------------------------------+-------------------------------+
                                |  (Kotlin Coroutines / Flow)
+-------------------------------v-------------------------------+
|         Motor de Red PTP/IP (Módulo :ptpip-core JVM)          |
|  - Sockets TCP asíncronos (Dispatchers.IO) en puerto 15740    |
|  - Protocolo PTP/IP (ByteBuffer en orden Little-Endian)       |
|  - Streaming con buffer fijo directo a OutputStream           |
+-------------------------------+-------------------------------+
                                |
                         Wi-Fi Directo (AP)
                       192.168.1.1 : 15740
                     [ Cámara Nikon D5600 ]
```

### Por qué Kotlin 100 % nativo
* **RAM mínima:** El motor descarga las fotos mediante un *buffer* fijo reutilizable (`ByteArray` de 64 KB o 256 KB) y escribe directamente en el `OutputStream` provisto por `MediaStore`. Una foto RAW de 30 MB nunca se carga entera en memoria, evitando picos de RAM y pausas innecesarias del *Garbage Collector*.
* **Almacenamiento reducido:** Sin máquinas virtuales extra, sin librerías nativas compiladas adicionales ni frameworks multiplataforma pesados. Con optimización R8 en modo `release`, el APK se mantiene muy compacto.
* **Fiabilidad y simplicidad de mantenimiento:** Todo el proyecto vive en un único lenguaje y un único sistema de compilación (Gradle). Las APIs oficiales de red de Android se integran directamente con los sockets TCP de Kotlin, y aislar `ptpip-core` como módulo JVM puro permite probar todo el protocolo de forma rápida sin depender del emulador ni del SDK de Android.

---

## 4. Plan de Desarrollo por Fases

### Fase 0: Preparación y Validación Básica (Prueba de Humo)
* **Objetivo:** Confirmar que la D5600 responde por red antes de construir toda la app.
* **Tareas:**
  1. En la D5600, activar **Configuración -> Wi-Fi -> Establecer conexión Wi-Fi** y anotar el SSID y contraseña.
  2. Conectar un PC o el celular a esa red Wi-Fi y validar conectividad TCP a `192.168.1.1:15740` (por ejemplo, con `nc -zv 192.168.1.1 15740` o una herramienta PTP de prueba).
  3. Crear el repositorio en GitHub y preparar el pipeline CI (ver Sección 7), o configurar el entorno local si decides compilar en tu equipo (Android Studio con JDK 17 y Gradle).
* **Criterio de éxito:** Un proyecto base multimódulo en Gradle (`:ptpip-core` + `:app`) compilado en la nube (o en local) donde la app Android consume correctamente las clases de `ptpip-core` sin errores.

---

### Fase 1: Conexión Inteligente y Reconexión Automática (Capa Android)
* **Objetivo:** Lograr una experiencia de conexión rápida, estable y tolerante a caídas.
* **Componentes clave:**
  * **Guardado de credenciales:** Almacenar de forma segura el SSID y la contraseña de la cámara usando DataStore / cifrado local tras la primera configuración (permitiendo incluso cambiar entre varias cámaras si en el futuro hace falta).
  * **Solicitud de red programática:** Usar `WifiNetworkSpecifier.Builder()` (Android 10+) con `setSsid(...)` y `setWpa2Passphrase(...)`, pasando el `NetworkRequest` con `.addTransportType(TRANSPORT_WIFI)` y **`.removeCapability(NET_CAPABILITY_INTERNET)`**.
  * **Enrutamiento forzado:** En `NetworkCallback.onAvailable(network)`, invocar `connectivityManager.bindProcessToNetwork(network)` y entregar `network.socketFactory` al motor PTP/IP para garantizar que todo el tráfico TCP pase exclusivamente por el Wi-Fi de la cámara.
  * **Liberación limpia:** Al desconectar o cerrar la sesión, ejecutar `bindProcessToNetwork(null)` y `unregisterNetworkCallback(...)` para devolverle la salida normal a Internet al teléfono.
  * **Máquina de estados y reconexión:**
    `Idle -> SearchingWifi -> BindingNetwork -> HandshakingPtp -> Connected -> Reconnecting -> Disconnected`
    * Ante `onLost()`, cerrar los sockets activos, cancelar las corrutinas en vuelo e intentar reconectar con *backoff* suave durante una ventana corta configurable (por ejemplo, 3 intentos) sin congelar la interfaz.
    * El botón maestro **"Buscar y Conectar"** reinicia el ciclo desde cero con retroalimentación visual inmediata en cada paso.
* **Permisos Android a contemplar:** `INTERNET`, `ACCESS_NETWORK_STATE`, `CHANGE_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_STATE`, `NEARBY_WIFI_DEVICES` (Android 13+, usando `neverForLocation` si no se escanean ubicaciones) y `ACCESS_FINE_LOCATION` solo si se requiere compatibilidad con Android 10-12.
* **Criterio de éxito:** Pulsar un botón en la app, unirse al Wi-Fi de la cámara, apagar y encender el Wi-Fi para simular una caída, y lograr que la app detecte la desconexión y se reconecte limpia y rápidamente.

---

### Fase 2: Núcleo de Transferencia PTP/IP Ultraligero (Motor en Kotlin)
* **Objetivo:** Implementar el subconjunto mínimo y más rápido de PTP/IP con huella mínima de memoria en el módulo JVM puro `:ptpip-core`.
* **Estructura del protocolo:**
  * Dos conexiones TCP al host `192.168.1.1` puerto `15740`:
    1. **Canal de comandos (`Cmd`):** Peticiones, respuestas y flujo de datos de archivos.
    2. **Canal de eventos (`Event`):** Notificaciones asíncronas de la cámara (foto nueva, cambio de batería, desconexión).
  * Codificación binaria **Little-Endian**: cada paquete inicia con `length` (32 bits sin signo) y `packetType` (32 bits sin signo), manejados con `java.nio.ByteBuffer` configurado en `ByteOrder.LITTLE_ENDIAN`.
* **Secuencia y códigos de operación esenciales:**

| Etapa | Nombre del Paquete / Comando | Código | Propósito |
| :--- | :--- | :--- | :--- |
| Handshake Cmd | `InitCommandRequest` / `Ack` | `0x0001` / `0x0002` | Abrir canal de comandos enviando GUID (16 bytes) y nombre de la app |
| Handshake Event | `InitEventRequest` / `Ack` | `0x0003` / `0x0004` | Asociar el canal de eventos con el `ConnectionNumber` recibido |
| Sesión | `GetDeviceInfo` | `0x1001` | Leer modelo, versión y operaciones soportadas por la cámara |
| Sesión | `OpenSession` / `CloseSession` | `0x1002` / `0x1003` | Iniciar y cerrar sesión PTP limpia |
| Almacenamiento | `GetStorageIDs` | `0x1004` | Identificar la tarjeta SD activa |
| Catálogo | `GetObjectHandles` | `0x1007` | Listar IDs de fotos y videos en la SD |
| Metadatos | `GetObjectInfo` | `0x1008` | Obtener nombre de archivo, formato (JPEG/NEF/MOV), tamaño y fecha |
| Vista previa | `GetThumb` | `0x100A` | Descargar miniaturas ligeras para la cuadrícula |
| Descarga | `GetObject` | `0x1009` | Descargar archivo completo en streaming |
| Descarga chunk | `GetPartialObject` | `0x101B` | Descargar por rangos (ideal para reanudación o archivos de video/RAW grandes) |

> **Nota técnica de compatibilidad Nikon:** Algunos firmwares/modos modernos de transferencia inalámbrica en cámaras Nikon responden con `AccessDenied (0x200F)` si se intenta leer un objeto arbitrario fuera de la cola de transferencia, usando en su lugar el opcode propietario `AdvancedTransfer (0x9010)` combinado con `GetPartialObject (0x101B)`. El motor en Kotlin debe encapsular la lectura detrás de una `interface` limpia para soportar primero el flujo estándar (`GetObjectHandles` + `GetObject`/`GetPartialObject`) y poder añadir el adaptador Nikon específico si las pruebas en la D5600 real lo requieren.

* **Optimizaciones clave en Kotlin:**
  * Uso ligero de `kotlinx-coroutines-core` sobre `Dispatchers.IO` con cancelación estructurada y `java.net.Socket` (aceptando un `SocketFactory` inyectable para vincularse a la red Wi-Fi de Android o usar sockets estándar en pruebas JVM).
  * Streaming directo mediante un buffer fijo reutilizable (`ByteArray(64 * 1024)` a `256 * 1024`) desde el `InputStream` del socket hacia un `OutputStream`; nunca almacenar una foto completa en memoria.
  * *Timeouts* estrictos en conexión (`socket.connect(address, timeoutMs)`) y lectura (`socket.soTimeout`), junto con comprobaciones `ensureActive()` en cada bloque leído para que un corte silencioso de señal o una cancelación no dejen corrutinas colgadas.
  * Configuración `release` en `app/build.gradle.kts` para minimizar tamaño del APK:
    ```kotlin
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    ```
* **Criterio de éxito:** Una suite de pruebas JUnit en `:ptpip-core` capaz de validar el protocolo contra un servidor mock PTP/IP en CI y luego conectarse a la D5600 real para listar archivos, bajar miniaturas y transferir un JPG/RAW al disco usando muy pocos megabytes de RAM.

---

### Fase 3: Integración de Dominio y Almacenamiento Estándar (Coroutines + MediaStore)
* **Objetivo:** Conectar el motor `ptpip-core` con la app Android de forma limpia y guardar archivos siguiendo las normas de la plataforma.
* **Interfaz sugerida (`PtpIpClient` en Kotlin):**
  * `suspend fun connect(host: String, port: Int, clientName: String): DeviceSummary`
  * `suspend fun listObjects(storageId: UInt, offset: Int, limit: Int): List<CameraObject>`
  * `suspend fun getThumbnail(handle: UInt): ByteArray` *(miniaturas son pequeñas, pocos KB)*
  * `suspend fun downloadObject(handle: UInt, output: OutputStream, onProgress: (Long, Long) -> Unit)` *(escritura en streaming)*
  * `fun cancelCurrentTransfer()` y `suspend fun disconnect()`
  * `val events: SharedFlow<CameraEvent>` para eventos en tiempo real (`ObjectAdded`, `ConnectionLost`, `BatteryChanged`).
* **Guardado estándar con `MediaStore` (Android 10+):**
  * Insertar registro en `MediaStore.Images.Media` (o `Video.Media` según extensión/MIME) usando `RELATIVE_PATH = "Pictures/NikonD5600"` (o `"DCIM/NikonD5600"` configurable por el usuario).
  * Marcar `IS_PENDING = 1` antes de abrir `contentResolver.openOutputStream(uri)` y pasar ese flujo directamente a `downloadObject(...)` dentro de un bloque `use { ... }`.
  * Solo al completar con éxito y validar el tamaño final, cambiar `IS_PENDING = 0`. Si falla la conexión a mitad de archivo, eliminar el registro pendiente para evitar fotos corruptas o fantasmas en la galería.
* **Control de duplicados:** Guardar un índice local ultraligero (DataStore o SQLite/Room mínimo con `nombre_archivo + tamano_bytes + fecha_disparo`) para marcar instantáneamente en la galería qué fotos ya fueron descargadas.
* **Descargas en segundo plano:** Ejecutar las colas de transferencia dentro de un `ForegroundService` con notificación persistente de progreso (barra + botón Cancelar), evitando que Android mate el proceso si el usuario bloquea la pantalla o cambia de app.
* **Criterio de éxito:** Descargar un lote de 10 fotos (JPG y/o NEF) en segundo plano con la pantalla apagada y verificar que aparecen limpias en Google Fotos / Galería sin duplicarse ni corromperse.

---

### Fase 4: Interfaz Fluida Inspirada en SnapBridge (Jetpack Compose)
* **Objetivo:** Ofrecer una experiencia limpia, rápida y familiar sin los bloqueos visuales de SnapBridge.
* **Estructura en 3 pantallas/pestañas principales:**
  1. **Inicio / Conexión:**
     * Tarjeta superior prominente con el estado de la cámara (Desconectada / Buscando / Conectada), nombre del modelo, nivel de batería y estado del enlace Wi-Fi.
     * Botón principal grande: **"Buscar y Conectar"** (cambia a **"Desconectar"** cuando la sesión está activa).
     * Acciones rápidas: "Ver fotos en cámara", "Descargar nuevas desde la última vez".
  2. **Galería de la Cámara:**
     * Cuadrícula paginada (`LazyVerticalGrid`) con carga diferida de miniaturas bajo demanda.
     * Caché en disco acotada (LRU, por ejemplo máximo 100 MB configurables) para evitar pedir dos veces la misma miniatura a la cámara.
     * Indicador visual de tipo de archivo (`JPG`, `RAW`, `VIDEO`) y marca de "Ya descargada".
     * Filtros rápidos y selección múltiple intuitiva con barra inferior flotante: **"Descargar (N)"**.
  3. **Descargas y Ajustes:**
     * Cola activa con barra de progreso por archivo, velocidad estimada en MB/s y reintento automático si se interrumpe la señal.
     * Ajustes simples: carpeta de destino (`DCIM` o `Pictures`), credenciales Wi-Fi guardadas de la cámara, limpieza de caché de miniaturas y comportamiento de reconexión automática.
* **Criterio de éxito:** Desplazamiento fluido a 60/120 fps por cientos de fotos, selección rápida y consumo de memoria muy inferior al de SnapBridge.

---

### Fase 5 (Opcional / V2): Despertador BLE y Control Remoto
* **Objetivo:** Reducir todavía más la interacción física con los menús de la D5600.
* **Mejoras posibles:**
  * **Despertar Wi-Fi por BLE:** Investigar la secuencia de emparejamiento y envío del comando de activación Wi-Fi basándose en los hallazgos comunitarios (`gkoh/furble`, `hurui200320/nsg`, `HowenXu/snapbridge-id-extractor`). Se recomienda abordarlo únicamente cuando las Fases 1 a 4 funcionen de forma impecable.
  * **Disparador remoto sencillo:** Implementar `InitiateCapture (0x100E)` para usar el celular como control de obturador de larga exposición o foto grupal.
  * **Etiquetado GPS opcional:** Solo si se implementa la capa BLE y si el usuario desea gastar batería extra en el servicio de ubicación.

---

## 5. Riesgos Principales y Mitigaciones

| Riesgo | Causa Raíz | Mitigación |
| :--- | :--- | :--- |
| La cámara apaga el Wi-Fi tras pocos minutos | Política de ahorro de energía del firmware de la D5600 | Mantener tráfico ligero (*keep-alive* PTP/polling periódico cada pocos segundos) mientras la sesión esté activa, y reconexión en 1 toque cuando vuelva a encenderse |
| La app pierde conexión al bloquear la pantalla | Optimización de batería (Doze) de Android | Ejecutar las transferencias en un `ForegroundService` activo y manejar reconexión limpia al volver a primer plano |
| Android desvía los sockets a datos móviles | La red Wi-Fi de la cámara no tiene Internet | Llamar `removeCapability(NET_CAPABILITY_INTERNET)` en la petición, `bindProcessToNetwork(network)` en `onAvailable` y usar `network.socketFactory` |
| Fotos corruptas si se cae la señal | Cortes de señal Wi-Fi a mitad de archivo | Usar `IS_PENDING = 1` en `MediaStore`, verificar conteo exacto de bytes antes de publicar y reintentar con `GetPartialObject` cuando proceda |
| Exceso de memoria en descargas RAW | Fotos NEF de 20-35 MB cargadas en RAM | Streaming puro desde `InputStream` del socket TCP hacia `OutputStream` de `MediaStore` usando buffers fijos reutilizables de 64-256 KB |
| Permisos distintos según versión de Android | Cambios de seguridad en Android 10, 12, 13, 14+ | Abstraer la petición de permisos (`NEARBY_WIFI_DEVICES` en 13+, ubicación solo cuando la API lo exija) y declarar correctamente `foregroundServiceType` |

---

## 6. Estructura de Repositorio Sugerida

```text
nikon-fast-link/
├── .github/
│   └── workflows/
│       └── android-build.yml   # Compilación CI (tests Kotlin + APK)
├── AGENTS.md                   # Reglas persistentes para Codex / otras IAs
├── CLAUDE.md                   # Reglas persistentes para Claude Code
├── settings.gradle.kts         # Incluye :ptpip-core y :app
├── build.gradle.kts            # Configuración Gradle raíz
├── ptpip-core/                 # Motor PTP/IP en Kotlin/JVM puro
│   ├── build.gradle.kts
│   └── src/
│       ├── main/kotlin/.../
│       │   ├── PtpIpClient.kt  # Interfaz pública suspend/Flow
│       │   ├── PtpIpFrame.kt   # Framing binario TCP Little-Endian (Cmd / Event)
│       │   ├── OpCodes.kt      # Constantes PTP y Nikon
│       │   ├── PtpSession.kt   # Handshake, streaming y reconexión
│       │   └── Models.kt       # Data classes CameraObject, DeviceSummary, etc.
│       └── test/kotlin/.../
│           └── MockPtpIpServerTest.kt  # Servidor simulado para validar en la nube
├── app/                        # Módulo Android (Kotlin + Jetpack Compose)
│   ├── build.gradle.kts
│   └── src/main/java/.../
│       ├── wifi/               # WifiNetworkSpecifier, NetworkCallback, binding
│       ├── service/            # ForegroundService de descargas
│       ├── storage/            # MediaStore + caché LRU + índice de duplicados
│       ├── ui/                 # Pantallas (Conexión, Galería, Descargas/Ajustes)
│       └── viewmodel/          # Estado unificado de la app
└── docs/
    ├── plan_app_nikon_d5600.md # Este documento maestro
    └── protocol-notes.md       # Capturas y resultados reales con tu D5600
```

> **Tip para sesiones múltiples:** Guardar unas instrucciones cortas en `AGENTS.md` (para Codex) y `CLAUDE.md` (para Claude Code) indicando la arquitectura, los comandos de prueba (`./gradlew :ptpip-core:test`) y la regla de compilar el APK vía GitHub Actions evita repetir el contexto en cada nueva tarea en la nube.

---

## 7. Flujo de Trabajo en la Nube con IA (Claude Code / Codex Cloud) + GitHub Actions

Este flujo permite desarrollar toda la app desde un navegador o el celular, sin instalar Android Studio localmente, y sirve indistintamente para **Claude Code en la nube** (`claude.ai/code`) o **OpenAI Codex Cloud** (`Work in > Cloud`).

### 7.1 Principio de División de Trabajo (Por qué usar GitHub Actions)

Las máquinas virtuales de los agentes de IA en la nube están pensadas para editar código y correr pruebas ligeras, no para compilar stacks móviles pesados ni conectarse a hardware real:

| Aspecto | Agente IA en la Nube (Claude / Codex) | GitHub Actions (`ubuntu-latest`) | Tu Teléfono + Nikon D5600 |
| :--- | :--- | :--- | :--- |
| **Rol principal** | Crear estructura, escribir Kotlin (`:ptpip-core` y `:app`), correr tests JVM y abrir PRs | Configurar Android SDK, ejecutar tests y compilar el `.apk` | Instalar el `.apk` y probar la conexión Wi-Fi real |
| **Limitación clave** | En algunos planes el disco es ajustado (p. ej. ~8 GiB en Codex Cloud Plus; 32 GiB en Pro/Business/Edu) y las sesiones son temporales | Tiene mucho más margen para Android SDK/Gradle y guarda caché entre ejecuciones | Único entorno con acceso físico a `192.168.1.1:15740` |
| **Persistencia** | Cambios efímeros si no se suben (Codex guarda estado recuperable hasta 7 días; Claude clona el repo en cada tarea) | Historial permanente de builds y artefactos descargables | Logs de errores o capturas para retroalimentar a la IA |

**Regla de oro para cualquier IA que ejecute este plan:**
* **NO intentar instalar el Android SDK completo ni empaquetar el APK pesado dentro del sandbox de la IA** si el espacio en disco es limitado.
* Dentro del sandbox de la IA: ejecutar y validar únicamente el módulo JVM puro **`:ptpip-core`** (`./gradlew :ptpip-core:test` contra el servidor *mock* PTP/IP).
* Delegar la compilación del módulo Android `:app` y el empaquetado del `.apk` al workflow de **GitHub Actions**.

### 7.2 Preparación Rápida en GitHub (Antes del Primer Prompt)

1. **Crear el repositorio:** Crea un repo nuevo en GitHub (por ejemplo, `nikon-fast-link`) e inicialízalo con un `README.md` (necesario tanto en Claude Code como en Codex Cloud para que puedan clonarlo).
2. **Subir este plan:** Agrega este archivo como `docs/plan_app_nikon_d5600.md`.
3. **Conectar la IA con permisos de repositorio:**
   * **En Claude Code (`claude.ai/code`):** Conecta tu cuenta de GitHub e instala la **Claude GitHub App** en el repositorio (habilita también *Auto-fix* para que Claude pueda reaccionar automáticamente si falla GitHub Actions en un PR).
   * **En ChatGPT / Codex Cloud:** Entra a `Work in > Cloud`, conecta GitHub y selecciona `nikon-fast-link` al crear el entorno.
4. **Acceso de red del entorno en la nube:** Asegúrate de que el entorno tenga acceso a los repositorios de dependencias necesarios para Kotlin/Gradle (`repo.maven.apache.org`, `plugins.gradle.org`, `dl.google.com`) y GitHub. En Claude Code el entorno *Default* ya permite registros comunes; en Codex Cloud puedes habilitarlo al configurar el entorno.
5. **Trabajo por ramas y Pull Requests:** Pide a la IA que trabaje cada fase en una rama/PR distinta para que puedas revisar los cambios y dejar que GitHub Actions compile y verifique cada hito antes de fusionarlo a `main`.

### 7.3 Plantilla Base de GitHub Actions (`.github/workflows/android-build.yml`)

La IA debe crear y ajustar un workflow similar a este (adaptando los nombres de tareas o agregando verificación de formato como `ktlint`/`detekt` si lo desea):

```yaml
name: Build Kotlin Core & Android APK

on:
  push:
    branches: [ main ]
  pull_request:
  workflow_dispatch:

jobs:
  ptpip-tests:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v7

      - uses: actions/setup-java@v6
        with:
          distribution: temurin
          java-version: '17'

      - uses: gradle/actions/setup-gradle@v6
        with:
          cache-provider: basic

      - name: Run ptpip-core unit tests
        run: ./gradlew :ptpip-core:test

  build-android-apk:
    needs: ptpip-tests
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v7

      - uses: actions/setup-java@v6
        with:
          distribution: temurin
          java-version: '17'

      - uses: gradle/actions/setup-gradle@v6
        with:
          cache-provider: basic

      - name: Build Debug APK
        run: ./gradlew :app:assembleDebug

      - name: Upload APK (descarga directa sin ZIP)
        uses: actions/upload-artifact@v7
        with:
          path: app/build/outputs/apk/debug/app-debug.apk
          archive: false
```

* **Descarga directa al celular:** El ajuste `archive: false` en `actions/upload-artifact@v7` sube el `.apk` sin comprimirlo en `.zip`, para que puedas bajarlo e instalarlo directamente desde el navegador de tu teléfono Android.
* **Caché compatible con repos públicos y privados:** `cache-provider: basic` en `setup-gradle@v6` utiliza caché estándar MIT sin requisitos adicionales.
* **Firma y secretos:** Durante las Fases 0 a 4 usa **APKs de depuración (`assembleDebug`)**. Si más adelante compilas un APK `release` firmado, guarda el keystore y sus contraseñas únicamente en **GitHub Secrets**, nunca dentro del repositorio.

### 7.4 Estrategia de Pruebas Sin Cámara Física (Mock PTP/IP)

Como ninguna IA en la nube puede unirse al Wi-Fi de tu Nikon D5600, el proyecto debe incluir desde el principio un servidor **mock PTP/IP en TCP** (`java.net.ServerSocket`) dentro de `ptpip-core/src/test/kotlin/.../MockPtpIpServerTest.kt` que simule:
* Handshake en canal `Cmd` y canal `Event` (`0x0001`–`0x0004`).
* Respuestas de `GetDeviceInfo`, `OpenSession`, `GetStorageIDs`, `GetObjectHandles` y `GetObjectInfo`.
* Envío de una miniatura sintética (`GetThumb`) y un archivo grande por streaming (`GetObject` / `GetPartialObject`).
* Casos de error: respuesta `AccessDenied (0x200F)`, corte abrupto de socket a mitad de transferencia y *timeout* de lectura.

De esta forma, tanto Claude como Codex pueden demostrar con `./gradlew :ptpip-core:test` (JUnit + `kotlinx-coroutines-test`) que el motor binario funciona antes de que instales el APK en tu teléfono.

### 7.5 Buenas Prácticas para Ahorrar Cuota y Evitar Bloqueos

* **Pide una fase por tarea / PR:** Evita pedir "construye las 4 fases de golpe". Es más rápido, gasta menos cuota y facilita corregir errores de CI.
* **Haz *commit* / *push* en cada hito:** No dependas de la memoria temporal de la VM en la nube.
* **Modos estándar por defecto:** Usa velocidad/esfuerzo estándar para la mayoría de tareas; reserva esfuerzos máximos o modos persistentes solo si la IA se atasca en un error difícil de Kotlin, Compose o Gradle.
* **Retroalimentación con CI:** Si GitHub Actions falla, pasa el log del error a la IA (o deja que el *Auto-fix* de Claude lo tome del PR) para que lo corrija directamente sobre la misma rama.

---

## 8. Prompts Iniciales Listos para tu IA de Programación

### Prompt A — Arranque del Proyecto en GitHub (Sirve para Claude Code y Codex Cloud)

Copia y pega este prompt cuando el repositorio ya tenga `docs/plan_app_nikon_d5600.md`:

> Lee `docs/plan_app_nikon_d5600.md` completo y síguelo estrictamente como especificación del proyecto. Estás trabajando sobre este repositorio de GitHub desde un entorno en la nube con acceso limitado a hardware físico y posiblemente espacio de disco ajustado.
>
> **Reglas obligatorias:**
> 1. No instales el Android SDK completo ni empaquetes el APK de `:app` dentro de tu sandbox local si el espacio en disco es limitado. Valida localmente solo el módulo Kotlin/JVM puro **`:ptpip-core`** ejecutando `./gradlew :ptpip-core:test`.
> 2. Configura **GitHub Actions** (`.github/workflows/android-build.yml`) siguiendo la Sección 7.3 para correr los tests de `:ptpip-core`, compilar el APK debug con `./gradlew :app:assembleDebug` y subirlo directamente con `actions/upload-artifact@v7` (`archive: false`).
> 3. Crea archivos cortos `AGENTS.md` y `CLAUDE.md` con estas mismas convenciones para futuras sesiones.
> 4. Trabaja en una rama nueva y abre un PR (o deja los commits listos) abordando primero el **esqueleto multimódulo en Kotlin/Gradle (`:ptpip-core` + `:app`) + Fase 2 (motor PTP/IP en Kotlin)** junto con el servidor **mock PTP/IP** en `ptpip-core/src/test/kotlin/.../MockPtpIpServerTest.kt` (`InitCommandRequest`, `InitEventRequest`, `OpenSession`, `GetDeviceInfo`, `GetStorageIDs`, `GetObjectHandles`, `GetObjectInfo`, `GetThumb`, `GetObject` / `GetPartialObject` en streaming con buffer fijo hacia `OutputStream` y timeouts, además de simulación de corte de conexión y `0x200F`).
>
> No pases todavía a la UI completa en Compose ni a `WifiNetworkSpecifier` hasta que este primer hito compile y pase las pruebas.

### Prompt B — Siguiente Iteración (Después de Probar con la Nikon D5600 Real)

Cuando ya hayas descargado el APK desde GitHub Actions y lo hayas probado con la cámara:

> Probé el APK generado por el workflow con mi Nikon D5600 real (`192.168.1.1:15740`). Aquí están los resultados / logs obtenidos:
>
> `[pega aquí el log, error o comportamiento observado]`
>
> Revisa si la cámara requiere ajustar algún opcode o handshake (por ejemplo `AdvancedTransfer 0x9010` con `GetPartialObject 0x101B` si aparece `AccessDenied 0x200F`), actualiza también `docs/protocol-notes.md` y el mock en `ptpip-core/src/test/kotlin/.../MockPtpIpServerTest.kt` para reproducir el caso real, valida con `./gradlew :ptpip-core:test` y prepáralo en un PR para la siguiente fase del plan (`Fase 1 / Fase 3 / Fase 4`).