# CarBeam — Guía Técnica y de Funcionalidades (v1.5)

Documento de referencia actualizado sobre la arquitectura, módulos y capacidades actuales de **CarBeam**.

---

## 1. Arquitectura General

El proyecto se divide en dos módulos Gradle:
- **`:protocol`**: Framing CarbitLink / PXC, canales de control y video Mirror sobre USB-AOA / Wi-Fi Direct.
- **`:app`**: Aplicación Android (Kotlin + Jetpack Compose en teléfono; Presentation nativo de alta fluidez en pantalla del auto).

### Estructura principal en `app/src/main/kotlin/dev/caraalink/`
- **`aa/`**: Servidor/proxy Android Auto, captura de micrófono (`AaMicCapture`, `AaMicStatusStore`), descubrimiento de servicios y pruebas de sesión.
- **`link/` & `usb/` & `service/`**: Sesión USB/Wi-Fi (`CarSession`), servicio en primer plano (`UsbLinkForegroundService`), mosaico rápido (`CarBeamTileService`), detección de cables solo-carga y apps USB en conflicto.
- **`video/`**: Consola proyectada modular en el vehículo:
  - `CarCockpitPresentation.kt` — Coordinador de cabecera, pestañas (`INICIO`, `WIDGETS`, `MOTOR`, `APPS`), selector rápido de modelo + color de pintura y banner de voz.
  - `CarCockpitInicioPane.kt` — Carretera perspectiva (`CarTeslaRoadView`), silueta Geely 360° con indicador de carga limpio, velocímetro con fuente **ECU OBD / GPS**, alerta de límite de velocidad y resumen de viaje en vivo.
  - `CarCockpitWidgetsPane.kt` — Cuadrícula Bento 2×2 (reloj analógico/digital, clima, controles multimedia vectoriales, velocidad/enlace/audio BT) y Estudio 360°.
  - `CarCockpitMotorPane.kt` — Tacómetro Canvas (`ObdTachometerView`, 0–8.000 RPM con zona roja), tira rápida (velocidad ECU, carga de motor, acelerador), cuadrícula adaptable de sensores y escaneo bajo demanda de códigos de falla DTC (Modo `03`).
  - `CarCockpitAppsPane.kt` — Cuadrícula `5×2` de accesos multimedia y reproductor web integrado.
- **`obd/`**: Integración OBD-II ELM327 dual **Bluetooth Clásico (SPP)** + **BLE GATT**:
  - `ObdProtocol.kt` — Codificador/decodificador puro SAE J1979 (bitmasks `0100`/`0120`/`0140`/`0160`, PIDs Modo `01`, voltaje `AT RV` y tramas DTC Modo `03` simples y multi-línea ISO-TP).
  - `ObdBluetoothTransport.kt` — Implementaciones `ClassicObdTransport` y `BleObdTransport` (autodescubrimiento de servicios `FFF0`/`18F0`/`FFE0`/`E7810A71`, descriptores CCCD `0x2902`, escritura fragmentada y lectura hasta prompt `>`).
  - `ObdConnectionManager.kt` — Gestor singleton de escaneo, conexión automática al iniciar sesión de coche, sondeo en dos niveles (rápido/lento), deshabilitación temporal de PIDs no soportados y reconexión con backoff exponencial.
- **`cockpit/`**: Motor compartido de telemetría (`CockpitTelemetryMonitor`), fusión **ECU OBD → GPS** (`DrivingMotionMath.resolveEffectiveSpeed`), acumulador de viaje (`accumulateTripDistanceKm`), deadzone de giro por giroscopio/rumbo y clima (`CarWeatherRepository`).
- **`car/` & `ui/car3d/`**: Repositorio Geely 360° (`Geely360Repository` con precarga prioritaria frontal + trasera), vista `GeelyOfficial360View`, escenario `Car3DStageView` y showroom 3D interactivo (`Car3DShowroomDialog`).
- **`voice/` & `audio/`**: Control por voz (`VoiceControlManager`, `VoiceSessionHost`), comandos personalizados y enrutamiento de audio/micrófono Bluetooth (`CarAudioRouter`).
- **`diagnostics/`**: Diagnóstico rápido (`QuickDiagnosticsScreen`), registro técnico (`DiagnosticLogger`), centro de reportes `.zip` (`BugReportScreen`) y asistente anti-cierre para **Xiaomi / Redmi / POCO (MIUI / HyperOS)**, Huawei, OPPO y Vivo (`BackgroundKeepAliveHelper`).

---

## 2. Comportamiento de Telemetría OBD-II y Fallback GPS

1. **Prioridad de velocidad:** Si hay un adaptador ELM327 conectado con lectura reciente del PID `010D` (`<= 2.5 s`), la app muestra **`ECU OBD`** en la consola del auto y widgets del teléfono. Si no hay OBD o la trama caduca, cambia transparentemente a **`GPS`** (`LocationManager`).
2. **Pestaña Motor dinámica:** `ObdConnectionManager.shouldShowMotorTab()` solo muestra la pestaña **Motor** cuando existe un adaptador guardado, una sesión OBD activa o el usuario activó *Mostrar siempre pestaña Motor*.
3. **Solo lectura segura:** Por seguridad vehicular y compatibilidad estándar SAE J1979, el módulo OBD opera estrictamente en modo lectura (PIDs Modo `01`, `AT RV` y lectura de códigos Modo `03`; sin comandos de escritura ni borrado).

---

## 3. Recomendaciones específicas para teléfonos Xiaomi / Redmi / POCO (MIUI / HyperOS)

Los dispositivos Xiaomi, Redmi y POCO aplican restricciones agresivas en segundo plano que pueden detener el servicio USB/Wi-Fi o la lectura OBD al apagar la pantalla:
1. Abre **Diagnóstico rápido** dentro de CarBeam.
2. En la tarjeta de **Batería / Segundo plano**, pulsa el botón directo para abrir los ajustes del sistema de **MIUI / HyperOS**.
3. Activa **Inicio automático (Autostart)** para CarBeam y selecciona **Sin restricciones** en el ahorro de batería.
