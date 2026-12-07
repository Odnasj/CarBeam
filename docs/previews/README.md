# Vistas previas de la pantalla del auto (CarBeam v1.6.0)

Las pestañas de la consola proyectada en la pantalla del vehículo (**AA | Split | Inicio | Widgets | Motor | Apps**) se adaptan a **4 estilos de interfaz OS** (**Auto Dock**, **Tesla Drive**, **Bento Studio**, **OEM Cluster**) y **9 temas visuales** (4 claros + 5 oscuros), personalizables en vivo junto con proporciones y tamaños:

1. **Inicio — Oscuro Obsidiana (Curva estilo Tesla + HUD ECU/GPS + Viaje en vivo)**: `docs/previews/inicio_obsidian.jpg`
2. **Inicio — Claro Limpio (Recta de día con silueta trasera Geely 360°)**: `docs/previews/inicio_clarity.jpg`
3. **Widgets — Cobalto Pro (Tarjetas Bento configurables S/M/L + Estudio 360° y pintura)**: `docs/previews/widgets_cobalt.jpg`
4. **Motor (OBD-II) — Oscuro Obsidiana (Tacómetro RPM, sensores ECU SAE J1979 y lectura DTC)**: `docs/previews/motor_obd.jpg`
5. **Apps — Esmeralda Pro (Cuadrícula 5×2 con iconos reales + respaldo multicolor + Web Theater)**: `docs/previews/apps_emerald.jpg`
6. **Tour animado / Video**: `docs/previews/carbeam-tour.mp4` (MP4 HD) y `docs/previews/carbeam-tour.gif` (vista previa inline para GitHub). *Nota: si deseas reemplazarlo con una captura en vivo desde un teléfono físico, puedes grabar con `adb shell screenrecord` y sustituir `docs/previews/carbeam-tour.mp4`.*

> **Nota sobre Android Auto integrado y Dual-Zone Split:** La pestaña **AA** permite usar Android Auto dentro de CarBeam (con botón de pantalla completa `⤢`) y la pestaña **Split** divide la pantalla `62% / 38%` entre Android Auto/Web y telemetría/música en vivo. Además, en vehículos con Android Auto de fábrica (sin CarbitLink), CarBeam aparece directamente en el menú de AA con plantillas de **Motor · Viaje · Clima · Voz**.
