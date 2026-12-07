# CarBeam — Guía Técnica y de Funcionalidades (v1.6.0)

Documento de referencia actualizado sobre la arquitectura, módulos y capacidades de **CarBeam v1.6.0** ([⬇️ **Descargar CarBeam.apk (Última Release)**](https://github.com/Odnasj/CarBeam/releases/latest/download/CarBeam.apk) · [GitHub Releases](https://github.com/Odnasj/CarBeam/releases) · [Actions CI](https://github.com/Odnasj/CarBeam/actions/workflows/android-ci.yml)).

---

## 1. Arquitectura General

El proyecto se divide en dos módulos Gradle:
- **`:protocol`**: Framing CarbitLink / PXC, canales de control y video Mirror sobre USB-AOA / Wi-Fi Direct.
- **`:app`**: Aplicación Android (Kotlin + Jetpack Compose en teléfono; Presentation nativo de alta fluidez en pantalla del auto; `CarAppService` nativo para Android Auto de fábrica).

### Estructura principal en `app/src/main/kotlin/dev/caraalink/`
- **`aa/`**: Servidor/proxy Android Auto, captura de micrófono (`AaMicCapture`, `AaMicStatusStore`), descubrimiento de servicios y pruebas de sesión.
- **`auto/`**: Soporte nativo para autos con **Android Auto de fábrica** sin necesidad de CarbitLink/QDLink (`CarBeamCarAppService`, `CarBeamCarSession`, `CarBeamCarScreen`, `CarBeamCarStateMapper`), usando `TabTemplate` con pestañas **Motor · Viaje · Clima · Voz** (y fallback `PaneTemplate` para hosts AA anteriores a API 6).
- **`link/` & `usb/` & `service/`**: Sesión USB/Wi-Fi (`CarSession`), watchdog `CNXN` y recuperación de cable en `AdbTransport`, ventana de reconexión física de 30 s (`UsbLinkForegroundService`), mosaico rápido (`CarBeamTileService`), detección de cables solo-carga y apps USB en conflicto.
- **`video/`**: Consola Automotive OS modular proyectada en el vehículo:
  - `CarCockpitPresentation.kt` — Coordinador de 4 shells adaptativos (**Auto Dock**, **Tesla Drive**, **Bento Studio**, **OEM Cluster**) y pestañas (`AA`, `SPLIT`, `INICIO`, `WIDGETS`, `MOTOR`, `APPS`).
  - `CarCockpitAaPane.kt` — Android Auto incrustado dentro de la cabina con botón de expansión a pantalla completa (`⤢`) y retorno discreto sin desconectar el flujo de video.
  - `CarCockpitSplitPane.kt` — Vista dividida **Dual-Zone (`62% / 38%`)**: Android Auto o Web en el área principal junto a telemetría en vivo, reproductor con carátula/progreso, reloj y clima.
  - `CarCockpitOverlays.kt` — Centro de Control Rápido (atenuador de brillo `25–100%`, selector Día/Noche, audio BT, reproductor), Estudio Visual en vivo y **Modo Limpieza de Pantalla (5 s)**.
  - `CarCockpitInicioPane.kt` — Carretera perspectiva (`CarTeslaRoadView`), silueta Geely 360°, velocímetro **ECU OBD / GPS**, alerta de velocidad, resumen de viaje y barra flotante de edición de tamaños.
  - `CarCockpitWidgetsPane.kt` — Cuadrícula Bento 2×2 configurable (`S · M · L` por tarjeta) y Estudio 360°.
  - `CarCockpitMotorPane.kt` — Tacómetro Canvas (`ObdTachometerView`, 0–8.000 RPM con zona roja), tira rápida (velocidad ECU, carga, acelerador), sensores SAE J1979 Modo `01` y escaneo DTC Modo `03`.
  - `CarCockpitAppsPane.kt` — Cuadrícula `5×2` con iconos reales de apps instaladas + respaldos multicolor (`AppIconResolver`) y reproductor Car Web Theater.
- **`obd/`**: Integración OBD-II ELM327 dual **Bluetooth Clásico (SPP)** + **BLE GATT** (`ObdProtocol.kt`, `ObdBluetoothTransport.kt`, `ObdConnectionManager.kt`).
- **`cockpit/`**: Motor compartido de telemetría (`CockpitTelemetryMonitor`), fusión **ECU OBD → GPS** (`DrivingMotionMath`), acumulador de viaje y clima (`CarWeatherRepository`).
- **`settings/` & `ui/`**: `CockpitAppearancePrefs` / `CockpitAppearanceStudio` (4 shells, 9 temas claros/oscuros, 8 acentos, 3 niveles glass, 3 esquinas, 4 fondos, brillo) y `CockpitLayoutPrefs` / `CockpitLayoutEditor` (editor visual de proporciones y tamaños sincronizado en vivo con el auto).
- **`voice/` & `audio/` & `media/`**: Control por voz (`VoiceControlManager`, `VoiceSessionHost`), audio/micrófono Bluetooth (`CarAudioRouter`) y metadatos multimedia con carátula/progreso (`CarMediaListenerService`).
- **`diagnostics/`**: Diagnóstico rápido (`QuickDiagnosticsScreen`), centro de reportes `.zip` (`BugReportScreen`) y asistente anti-cierre para **Xiaomi / Redmi / POCO (MIUI / HyperOS)**, Huawei, OPPO y Vivo.

---

## 2. Bluetooth vs. Wi-Fi Direct / USB en Android Auto

- **¿Bluetooth puede transmitir la señal de Android Auto sin Wi-Fi?**
  No. **Bluetooth Clásico y BLE no tienen suficiente ancho de banda** (~2 Mbps máx.) para transmitir video proyectado H.264 ni retorno táctil en tiempo real (que requieren **10–30 Mbps**).
- **Cómo usarlo según tu auto:**
  - Si la pantalla del auto **no tiene Wi-Fi**, conecta mediante **cable USB de datos** (CarbitLink / QDLink o Android Auto nativo).
  - En CarBeam, **Bluetooth** se encarga del **disparador automático al encender el auto**, el enrutamiento de **audio y micrófono de cabina**, y la lectura **OBD-II ELM327**.

---

## 3. Telemetría OBD-II y Fallback GPS

1. **Prioridad de velocidad:** Si hay un adaptador ELM327 conectado con lectura reciente del PID `010D` (`<= 2.5 s`), la app muestra **`ECU OBD`**. Si no hay OBD o la trama caduca, cambia transparentemente a **`GPS`**.
2. **Pestaña Motor dinámica:** `ObdConnectionManager.shouldShowMotorTab()` solo muestra **Motor** cuando existe un adaptador guardado, una sesión OBD activa o el usuario activó *Mostrar siempre pestaña Motor*.
3. **Solo lectura segura:** Opera estrictamente en modo lectura (PIDs Modo `01`, `AT RV` y códigos Modo `03`; sin comandos de escritura ni borrado).

---

## 4. Recomendaciones para Xiaomi / Redmi / POCO (MIUI / HyperOS)

1. Abre **Diagnóstico rápido** dentro de CarBeam.
2. En la tarjeta de **Batería / Segundo plano**, pulsa el acceso directo a los ajustes de **MIUI / HyperOS**.
3. Activa **Inicio automático (Autostart)** y selecciona **Sin restricciones** en ahorro de batería.

---

## 5. Si tu teléfono bloquea la instalación del APK

Como `CarBeam.apk` se distribuye fuera de Google Play (sideload desde GitHub Releases), Android puede mostrar una advertencia al instalar:
- **Google Play Protect ("App bloqueada por Play Protect"):** Pulsa **Más detalles** → **Instalar de todas formas**.
- **Orígenes desconocidos:** Pulsa **Configuración** y activa **Permitir desde esta fuente** para Chrome o tu gestor de archivos.
- **Samsung Galaxy (One UI 6+):** Entra a **Ajustes → Seguridad y privacidad → Bloqueador automático** y desactívalo temporalmente mientras instalas el APK.
- **Conflicto con versión previa o "El paquete no es válido":** Desinstala cualquier versión previa de CarBeam, borra descargas anteriores de `CarBeam.apk` (verifica que el archivo descargado desde **Releases** termine en `.apk` y no sea el `.zip` de **Actions**), y asegúrate de tener **Android 10 o superior**.
