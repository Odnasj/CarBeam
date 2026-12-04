# Vistas previas de la pantalla del auto (CarBeam)

Las pestañas de la consola proyectada en la pantalla del vehículo (**Inicio | Widgets | Motor | Apps**) se adaptan a los 4 temas visuales integrados (**Claro Limpio**, **Oscuro Obsidiana**, **Cobalto Pro**, **Esmeralda Pro**):

1. **Inicio — Oscuro Obsidiana (Curva estilo Tesla + HUD ECU/GPS + Viaje en vivo)**: `docs/previews/inicio_obsidian.jpg`
2. **Inicio — Claro Limpio (Recta de día con silueta trasera Geely 360°)**: `docs/previews/inicio_clarity.jpg`
3. **Widgets — Cobalto Pro (Tarjetas Bento + Estudio 360° y selección de pintura)**: `docs/previews/widgets_cobalt.jpg`
4. **Motor (OBD-II) — Oscuro Obsidiana (Tacómetro RPM, sensores ECU SAE J1979 y lectura DTC)**: `docs/previews/motor_obd.jpg`
5. **Apps — Esmeralda Pro (Cuadrícula simétrica 5×2 + Web Theater)**: `docs/previews/apps_emerald.jpg`
6. **Tour animado / Video (v1.5.0)**: `docs/previews/carbeam-tour.mp4` (MP4 HD) y `docs/previews/carbeam-tour.gif` (vista previa inline para GitHub). *Nota: es un recorrido visual animado generado a partir de las vistas actuales; si deseas reemplazarlo con una captura en vivo desde un teléfono físico, puedes grabar con `adb shell screenrecord` y sustituir `docs/previews/carbeam-tour.mp4`.*

> **Nota sobre la pestaña Motor (OBD-II):** La pestaña **Motor** aparece automáticamente entre *Widgets* y *Apps* cuando configuras o conectas un adaptador OBD-II ELM327 (Bluetooth Clásico o BLE). Si no hay adaptador OBD conectado, se oculta automáticamente y la app usa **GPS** sin estorbar la vista de conducción.
