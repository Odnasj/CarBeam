# Rediseño del Cockpit Automotriz Modular (Modo sin Android Auto)

Este plan transforma la vista proyectada en la pantalla del vehículo cuando no se usa Android Auto en un tablero Bento modular con cristal translúcido, cinco temas visuales intercambiables, reloj analógico en vivo, reproductor musical con ecualizador, tarjeta protagonista del vehículo y corrección completa de los recortes y fallos del reproductor web observados en pantallas panorámicas como Geely.

---

## Decisiones Confirmadas y Puntos Clave

> [!IMPORTANT]
> Este diseño toma como referencia directa las 5 capturas enviadas por el usuario e incorpora las mejoras detectadas en las fotos reales de tu vehículo.

- **Referencia visual confirmada**: Interfaz Bento con tarjetas de vidrio translúcido, encabezado limpio con selector `Widgets | Apps`, tarjeta protagonista del auto con fondo escénico y botón amplio `Abrir Android Auto`.
- **Sin información de batería**: Respetando tu preferencia anterior, la cuarta tarjeta Bento muestra **velocidad GPS en tiempo real, estado del enlace y ruta de audio Bluetooth** en lugar de la batería del teléfono.
- **Temas intercambiables desde el auto y el teléfono**: Se incluirán los 5 estilos visuales de tus capturas (*Blueprint 3D*, *Cosmos Púrpura*, *Atardecer Desierto*, *Aurora Bosque* y *Día Claro Aero*) con cambio directo desde la pantalla del auto o sincronizado con el modo oscuro.
- **Correcciones sobre las fotos reales de tu Geely**: Eliminación del recorte en el borde derecho, corrección de marca/modelo duplicado (`GEELY SX11 SX11` → `Geely SX11 / Coolray SUV`) y reemplazo de la vista web rota por un reproductor embebido estable con estados de carga y error amigables.

---

## 1. Visión General y Concepto Central

- **Qué ofrece**: Un sistema operativo visual proyectado para la pantalla del auto que funciona como pantalla de inicio antes o en lugar de Android Auto, combinando widgets informativos de lectura rápida con un lanzador limpio de aplicaciones y reproductores web.
- **Para quién está pensado**: Conductores con pantallas panorámicas o cuadradas (como Geely Coolray / Emgrand / Starray y estéreos compatibles con CarbitLink/QDLink) que desean una estética de cabina moderna sin perder acceso rápido a Android Auto, música, clima y apps web mientras están estacionados.
- **Valor principal**: Cambia un panel rígido y propenso a recortes por una cabina visualmente inmersiva, de alto contraste, con zonas táctiles amplias y navegación en un solo toque entre `Widgets` y `Apps`.

---

## 2. Experiencia de Usuario y Diseño Visual

### Flujos Principales

1. **Vista `Widgets` (Inicio del Cockpit)**:
   - Al conectar el teléfono al auto en modo Cockpit, el conductor ve un marco redondeado limpio sin barra lateral abarrotada ni advertencias intrusivas ocupando media pantalla.
   - En la barra superior izquierda aparece el ícono del vehículo junto al nombre depurado y enlace activo (ej. `Geely SX11 · USB`), y a la derecha el selector segmentado **`Widgets | Apps`** más un botón compacto para alternar tema o activar comandos de voz.
   - Las tarjetas Bento organizan: **Reloj digital + esfera analógica en vivo**, **Clima con ícono circular**, **Música con barras de ecualizador y controles `⏮ ⏯ ⏭`**, **Velocímetro GPS + estado de audio Bluetooth**, la **Tarjeta Protagonista del Auto** con su escenario temático y selector `< Tema / Vista >`, y el botón destacado **`Abrir Android Auto`**.
2. **Vista `Apps` (Lanzador y Reproductor Web)**:
   - Al tocar `Apps` en el encabezado superior, el contenedor principal hace una transición limpia hacia una cuadrícula de accesos con **íconos vectoriales de alta definición** (Android Auto, YouTube, YT Music, Google Maps, Waze, Twitch, Plex, Casa, Trabajo y Audio BT) sin siglas genéricas de texto.
   - Al abrir cualquier app web, se despliega el visor web optimizado con barra superior compacta que no desborda el ancho de pantalla, indicador sutil de carga y pantalla de recuperación amigable si no hay conexión o el sitio bloquea la reproducción embebida (evitando el ícono roto de Android).
3. **Cambio de Tema y Sincronización con Modo Oscuro**:
   - Desde la tarjeta protagonista del auto (`< 360° / Tema >`) o desde los ajustes del teléfono, el usuario puede elegir entre los 5 temas o dejar selección automática según día/noche.

### Identidad Visual y Temas

- **Dirección estética**: Cristal espacial automotriz (paneles translúcidos con bordes finos de `1dp`, fondos escénicos vectoriales escalables detrás del auto y jerarquía limpia inspirada en interfaces OEM modernas).
- **Paleta de los 5 temas (tokens de color)**:
  - **Blueprint 3D (Predeterminado oscuro)**: Fondo pizarra profunda (`#111827` → `#0B1120`), tarjetas translúcidas (`#1E293B` al 82%), retícula perspectiva azul cian (`#38BDF8`) y CTA luminoso de alto contraste (`#F8FAFC` con texto `#0F172A`).
  - **Cosmos Púrpura**: Fondo galaxia índigo (`#1E1B4B` → `#0F0A24`), tarjetas violeta cristal (`#312E81` al 70%), planeta y órbitas sutiles con acento lavanda (`#C4B5FD`) y CTA nacarado.
  - **Atardecer Desierto**: Gradiente terracota cálido (`#7C2D12` → `#431407`), cristal cobrizo translúcido, sol y dunas vectoriales con acento ámbar dorado (`#FDBA74`).
  - **Aurora Bosque**: Fondo verde petróleo nocturno (`#0F292E` → `#081C21`), tarjetas cristal menta oscuro, silueta de pinos y aurora boreal (`#34D399`) con CTA lima suave (`#D9F99D`).
  - **Día Claro Aero**: Modo diurno luminoso (`#E0F2FE` → `#BAE6FD`), tarjetas blanco translúcido (`#FFFFFF` al 75%), colinas verdes suaves con destellos bokeh, tipografía oscura (`#0F172A`) y CTA verde lima (`#A3E635`).
- **Tipografía y Jerarquía**:
  - Títulos, reloj, temperatura y velocidades en **Outfit** (números tabulares grandes y legibles de un vistazo).
  - Subtítulos, fecha, artistas y etiquetas secundarias en **Plus Jakarta Sans**.
- **Composición y Diseño Adaptativo**:
  - Distribución sensible a la relación de aspecto real de la pantalla del auto (adaptando automáticamente la posición del Hero del auto y el grid 2×2 o tira horizontal en pantallas ultraanchas como en el modo *Día Claro Aero*).
  - Todo el layout calcula pesos flexibles y límites de ancho para garantizar **cero desbordamiento horizontal** en resoluciones de 800×480, 1280×720, 1920×720 o paneles Geely recortados.
  - Objetivos táctiles mínimos de `48dp`–`56dp` en todos los botones multimedia y accesos.

### Retroalimentación Interactiva y Movimiento

- Transición suave entre pestañas `Widgets` y `Apps`.
- Manecillas del reloj analógico actualizadas cada segundo junto con barras animadas de ecualizador cuando la música está reproduciéndose.
- Feedback visual inmediato al alternar ruta de audio Bluetooth o cambiar de tema visual.

---

## 3. Decisiones Clave de Producto y Compromisos

- **Escenarios vectoriales dibujados en lienzo (`Canvas`) frente a imágenes raster fijas para los 5 temas**:
  - *Enfoque elegido*: Dibujar los fondos escénicos (retícula 3D, planeta orbital, dunas/sol, bosque/aurora, colinas/bokeh), el reloj analógico y las barras de ecualizador mediante gráficos vectoriales nativos sobre `Canvas`, manteniendo la foto personalizada o render 3D del vehículo del usuario encima.
  - *Por qué*: Escala con nitidez perfecta a cualquier relación de aspecto de pantalla de auto sin pixelarse, ocupa casi cero memoria y permite animar sutilmente manecillas y ecualizador a bajo costo de CPU mientras se codifica video H.264.
  - *Alternativa descartada*: Cinco fondos JPG/PNG pesados por cada resolución habría incrementado el tamaño de la app y generado recortes feos en pantallas panorámicas.

- **Reorganización de la barra lateral izquierda hacia el encabezado superior `Widgets | Apps`**:
  - *Enfoque elegido*: Mover la conmutación principal a la píldora superior `Widgets | Apps` y liberar el ancho completo para las tarjetas Bento, dejando el acceso directo de Voz y Audio BT integrados limpiamente sin estrechar el panel derecho.
  - *Por qué*: Aprovecha al máximo el espacio horizontal útil en pantallas como la del Geely SX11/Coolray y elimina el problema actual donde el panel derecho quedaba cortado al abrir la vista dividida.

- **Endurecimiento del visor web embebido para streaming**:
  - *Enfoque elegido*: Configurar correctamente cookies, aceleración de capa en `Presentation`, agente de navegador moderno compatible con reproductores HTML5, barra de herramientas compacta con desplazamiento horizontal seguro y vista de recuperación ante errores de carga/red.
  - *Por qué*: Evita que YouTube o sitios HTTPS muestren el cuadro oscuro vacío con el ícono genérico roto de Android visto en las fotos.

---

## 4. Arquitectura Técnica y Estrategia de Datos

### Diagrama de Arquitectura y Componentes

```
┌──────────────────────────────────────────────────────────────────────────┐
│                 Preferencias & Estado Persistente                        │
│  [Tema Cockpit Seleccionado]  [Perfil & Foto del Auto]  [Atajos Custom]  │
└───────────────┬──────────────────────────────────┬───────────────────────┘
                │                                  │
                ▼                                  ▼
┌───────────────────────────────┐  ┌───────────────────────────────────────┐
│   Detectores & Repositorios   │  │     Controladores de Audio / Medios   │
│  • Detector de Marca/Modelo   │  │  • CarAudioRouter (BT / Teléfono)     │
│  • Telemetría GPS (Velocidad) │  │  • CarMediaSessionStore (Track/Play)  │
│  • Clima (Open-Meteo + GPS)   │  │  • CarMediaBridge (Sincronía Web)     │
└───────────────┬───────────────┘  └───────────────┬───────────────────────┘
                │                                  │
                └──────────────┬───────────────────┘
                               ▼
┌──────────────────────────────────────────────────────────────────────────┐
│                Presentación del Cockpit en Pantalla del Auto             │
│                                                                          │
│  ┌────────────────────────────────────────────────────────────────────┐  │
│  │ Encabezado: [Auto · USB/Wi-Fi]       [Voz] [Tema] [Widgets | Apps] │  │
│  └────────────────────────────────────────────────────────────────────┘  │
│                                                                          │
│  ┌────────────────────── Modo Widgets (Bento) ────────────────────────┐  │
│  │  • Reloj Digital + Analógico    • Clima en vivo                    │  │
│  │  • Música + Ecualizador         • Velocidad GPS + Audio BT         │  │
│  │  • Tarjeta Hero del Auto (Fondo escénico + < Tema > + Abrir AA)    │  │
│  └────────────────────────────────────────────────────────────────────┘  │
│                                                                          │
│  ┌─────────────────────── Modo Apps & Web ────────────────────────────┐  │
│  │  • Cuadrícula de íconos vectoriales (AA, YT, YTM, Maps, Waze...)   │  │
│  │  • Reproductor Web HTTPS endurecido (barra compacta + fallback)    │  │
│  └────────────────────────────────────────────────────────────────────┘  │
└──────────────────────────────────────────────────────────────────────────┘
```

### Modelo de Datos y Estado

- **Configuración de Tema del Cockpit**: Enumeración con los 5 estilos (`BLUEPRINT`, `COSMOS`, `SUNSET`, `AURORA`, `DAYLIGHT`) más modo `AUTO` (que sigue el modo oscuro de la app), persistida en preferencias para recordarse entre sesiones y modificable tanto desde el auto como desde el teléfono.
- **Estado del Cockpit en Pantalla**: Pestaña activa (`WIDGETS` o `APPS`), reproductor web activo o cerrado, tema actual y lecturas reactivas de velocidad GPS, clima, sesión multimedia, ruta Bluetooth y estado de enlace USB/Wi-Fi.
- **Identidad Vehicular Corregida**: Reglas de detección mejoradas para limpiar tokens repetidos en `carBrand`/`carModel` (evitando `GEELY SX11 SX11`) y clasificar correctamente modelos SUV como `SX11` / `Coolray`.

### Mapeo de Interacciones y Comportamientos

- **Selector `Widgets | Apps`**: Alterna instantáneamente el contenedor central; si había un reproductor web abierto al volver a `Widgets`, se mantiene o pausa de forma limpia sin romper la sincronización de `CarMediaBridge`.
- **Controles `< Tema >` en la Tarjeta Hero del Auto**: Rotan entre los 5 temas visuales con persistencia inmediata y actualización en vivo de colores, fondos escénicos y contraste tipográfico.
- **Botón `Abrir Android Auto`**: Lanza directamente la sesión proyectada de Android Auto sin pasos intermedios.
- **Tarjeta de Velocidad / Audio BT**: Muestra velocidad GPS y estado de enlace; al tocarla, alterna el enrutamiento de audio Bluetooth del auto mediante `CarAudioRouter`.
- **Controles Musicales**: Envían eventos multimedia (`PREVIOUS`, `PLAY_PAUSE`, `NEXT`) al reproductor activo o al reproductor web embebido y animan el ecualizador únicamente cuando hay reproducción activa.
- **Visor Web en `Apps`**: Aplica restricciones HTTPS estrictas, ajusta agente de navegador y aceleración gráfica dentro del `VirtualDisplay`, oculta cualquier error crudo del sistema mediante un banner interactivo de reintento y permite pasar a pantalla completa o regresar a la cuadrícula en un toque.
