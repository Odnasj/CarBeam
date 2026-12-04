# Sistema Operativo Automotriz Personalizable para CarBeam

Evoluciona la interfaz proyectada en la pantalla del auto de CarBeam manteniendo intactas todas las funciones actuales (vehículo 360°, selector de pintura, telemetría OBD-II, Android Auto, reproductor web y editor de tamaños), transformándola en un sistema nativo moderno con estilos de interfaz intercambiables, personalización avanzada de temas claros y oscuros, centro de control rápido, reproductor multimedia enriquecido y vista dividida.

## Revisión de Usuario y Decisiones Clave

> [!IMPORTANT]
> Este plan integra todas las preferencias confirmadas en la entrevista inicial sin eliminar ninguna capacidad existente del cockpit actual.

- **Estilos de interfaz intercambiables**: Soporte para alternar entre múltiples estilos modernos de sistema automotriz (Dock lateral tipo Flyme/HyperOS, Vista dividida tipo Tesla, Cuadrícula Bento Pro y Clúster OEM de telemetría) tanto desde el teléfono como directo en el auto.
- **Personalización clara y oscura completa**: Nuevos temas claros y oscuros curados, selección independiente de tema favorito para Día y tema favorito para Noche en modo automático, selector de color de acento (incluyendo sincronización con el color del vehículo), nivel de transparencia cristal, curvatura de tarjetas y fondos ambientales.
- **Funciones nativas de auto moderno**: Centro de control rápido (atenuador nocturno de brillo, audio Bluetooth, cambio Día/Noche/Auto y bloqueo de limpieza de pantalla), carátula del álbum y barra de progreso en vivo, vista dividida (Android Auto o mapa/web junto a widgets en vivo) y estudio visual de temas directo en la pantalla del auto.
- **Alcance evolutivo**: Toda la lógica actual de conducción, OBD-II, voz manos libres, accesos directos y editor S/M/L se conserva y adapta al nuevo sistema de estilos y tokens visuales.

---

## 1. Visión General y Concepto Principal

- **Qué ofrece**: Convierte la proyección en la pantalla del vehículo en un entorno modular estilo sistema operativo automotriz nativo, donde el conductor puede elegir tanto la *estructura visual* (dónde vive la navegación, los controles y los widgets) como la *identidad cromática* de día y noche.
- **Contexto de uso**: Conductor y copiloto usando la pantalla del vehículo mediante USB o enlace inalámbrico, alternando de día a noche de forma automática o con un toque rápido, con controles grandes (mínimo `48dp`), legibilidad de alto contraste y cero fricción.
- **Valor principal**: Elimina la rigidez de una única barra de pestañas superior y un solo tema claro/oscuro automático, logrando una experiencia comparable a sistemas OEM actuales como Flyme Auto, Tesla v12, HyperOS Car o CarPlay, sincronizada en tiempo real entre el teléfono y la pantalla del auto.

---

## 2. Experiencia de Usuario y Diseño Visual

### Flujos Principales del Usuario

1. **Experiencia al conectar el auto**:
   - El sistema detecta si es día o noche (según modo `Auto`, hora solar o faros/sistema), resuelve el par de tema configurado (por ejemplo *Warm Sand* de día y *Obsidian Dark* de noche), aplica el fondo ambiental, el color de acento y el estilo de interfaz elegido.
   - Si el usuario eligió el estilo **Dock Moderno**, aparece una barra lateral persistente con accesos rápidos (Inicio, Vista Dividida, Android Auto, Widgets, Motor OBD, Apps y Centro de Control) junto a una cápsula de estado superior minimalista (reloj, estado USB/Wi-Fi + FPS, GPS/ECU y botón de voz).
2. **Cambio rápido y Centro de Control**:
   - Desde el botón de control en el dock o barra superior se despliega un panel flotante translúcido sin interrumpir la vista actual:
     - **Atenuador nocturno (Brillo proyectado)**: deslizador de `25%` a `100%` que aplica un velo de confort visual sobre la pantalla del auto sin alterar el brillo del teléfono.
     - **Modo Día / Noche / Auto** en un toque y acceso directo al **Estudio Visual de Temas**.
     - **Salida de audio** (Bluetooth del auto vs altavoz) y minicontrol multimedia.
     - **Modo Limpieza de Pantalla**: bloquea toques temporalmente durante 5 segundos (o hasta mantener presionado) para limpiar la pantalla sin activar botones.
3. **Estudio Visual de Temas e Interfaz (en el auto y en el teléfono)**:
   - Al tocar el selector de temas en el auto se abre un modal visual con tarjetas de vista previa en tiempo real organizadas por secciones: *Estilo de Interfaz*, *Tema de Día*, *Tema de Noche*, *Color de Acento*, *Fondo y Brillo Ambiental*, y *Superficie Cristal y Bordes*.
   - Cada cambio se guarda al instante y actualiza simultáneamente la pantalla del auto y el editor en la app del teléfono.
4. **Vista Dividida (Dual-Zone) y Multimedia en Vivo**:
   - El nuevo modo **Dividida** muestra en el panel principal (`62%`) la proyección activa de Android Auto o el reproductor web/mapa integrado, y en el panel lateral (`38%`) un bloque compacto con velocímetro/viaje en vivo, tarjeta de música con carátula y barra de progreso en tiempo real, y reloj/clima.
   - Las tarjetas de música en *Inicio*, *Widgets* y *Vista Dividida* muestran la portada real del álbum (con respaldo vectorial elegante si no hay imagen), artista, ecualizador animado y barra de progreso interpolada cada segundo.

### Identidad Visual, Paletas y Tokens

- **Dirección estética**: Superficies automotrices en capas con efecto vidrio esmerilado, separación clara por elevación tonal y contraste estricto para lectura rápida con visión periférica (legibilidad diurna anti-reflejo y nocturna sin deslumbramiento).
- **Nuevos temas curados (9 paletas listas para usar)**:
  - **Claros (Día)**:
    1. *Clarity Light*: Blanco cerámico frío con acento azul cobalto de alto contraste.
    2. *Nordic Frost*: Gris hielo suave con superficies perladas y acento cian nórdico.
    3. *Warm Sand*: Marfil cálido antirreflejo con acento ámbar-bronce (ideal bajo sol intenso).
    4. *Daylight Mint*: Niebla mineral clara con acento verde esmeralda limpio.
  - **Oscuros (Noche)**:
    5. *Obsidian Dark*: Azul medianoche profundo con acento cielo eléctrico.
    6. *Cobalt Pro*: Pizarra naval metálica con acento azul intenso.
    7. *Carbon Emerald*: Carbón oscuro con acento esmeralda de rendimiento.
    8. *Midnight Crimson*: Grafito mate con acento rojo-naranja deportivo.
    9. *Titanium Mono*: Negro OLED grafito con contraste platino/oro suave.
- **Personalización modular sobre cualquier tema**:
  - **Color de Acento**: Predeterminado del tema, Azul Eléctrico, Cian, Esmeralda, Ámbar, Rojo Deportivo, Violeta o *Sincronizado con el Color del Auto*.
  - **Transparencia Cristal**: `Sólido` (máximo contraste), `Cristal` (translúcido equilibrado) o `Ultra Cristal` (mayor visibilidad del fondo ambiental).
  - **Estilo de Tarjetas**: Bordes `Definidos (14dp)`, `Modernos (22dp)` o `Orgánicos (28dp)`.
  - **Fondos Ambientales**: `Horizonte Estudio`, `Aurora Fluida`, `Malla Carbón` y `Minimal Sólido`, con halo ambiental adaptativo al color de acento.
- **Tipografía y Jerarquía**: Mantiene el emparejamiento de **Outfit** (números de velocidad, reloj, títulos y etiquetas interactivas de alto peso) con **Plus Jakarta Sans** (metadatos, subtítulos y telemetría secundaria), escalando limpiamente con `dp`/`sp` y respetando los presets S/M/L existentes.

### Estilos de Interfaz Disponibles

| Estilo | Estructura Principal | Uso Ideal |
| :--- | :--- | :--- |
| **Auto Dock OS** | Dock lateral persistente (o inferior en vertical) + barra superior minimalista de estado + tarjetas flotantes sobre fondo ambiental. | Uso diario moderno tipo Flyme Auto / HyperOS / CarPlay. |
| **Tesla Drive** | Escenario fijo de carretera dinámica y vehículo 360° a la izquierda + pila inteligente de widgets/apps/AA a la derecha. | Prioridad visual en conducción y telemetría de ruta. |
| **Bento Studio** | Barra superior compacta + cuadrícula Bento 2×2 personalizable junto al estudio 360° de vehículo y pintura. | Máximo equilibrio entre reloj, clima, música y coche 360°. |
| **Clúster OEM** | Distribución tipo tablero de instrumentos con énfasis en velocidad/RPM, datos de viaje y controles rápidos en franja horizontal. | Conducción deportiva o vehículos con adaptador OBD-II activo. |

### Muestras Visuales y Esquemas de Validación

#### 1. Auto Dock OS — Modo Oscuro (Inicio + Vehículo 360° + Música con Carátula)

![Muestra Auto Dock OS Modo Oscuro](/.aistudio/artifacts/brain/66ba568a-f831-483c-b09d-e2b733de701c/auto_dock_dark_1796410476626.jpg)

```
┌──────┬───────────────────────────────────────────────────────────────────┐
│      │              [ 10:45 AM ]          USB 60fps  [GPS]  [🎙 Voz]     │
│ [🏠] ├─────────────────────────────────────┬─────────────────────────────┤
│      │  78 km/h                            │  Soleado 24°C   [☁/☀]       │
│ [◫]  │  Viaje · 15.4 km · 34 min           │  Mar, Oct 26                │
│      │                                     ├─────────────────────────────┤
│ [▲]  │         ╭──────────────────╮        │ ┌────┐ Awake · Tycho   [BT] │
│      │         │   Vehículo 360°  │        │ │ 🎨 │ ━━━━●──────── 0:45   │
│ [❖]  │         │   sobre carril   │        │ └────┘ ⏮   ⏸   ⏭   ▂▄▆▃     │
│      │         ╰──────────────────╯        ├─────────────────────────────┤
│ [⏱]  │                                     │    [ ▲ Abrir Android Auto ] │
│ [🎛]  └─────────────────────────────────────┴─────────────────────────────┘
└──────┴───────────────────────────────────────────────────────────────────┘
  Dock lateral cristal persistente + Cápsula de estado + Tarjetas flotantes
```

#### 2. Auto Dock OS — Modo Claro diurno (Warm Sand / Clarity Light + Vista Dividida)

![Muestra Auto Dock OS Modo Claro y Vista Dividida](/.aistudio/artifacts/brain/66ba568a-f831-483c-b09d-e2b733de701c/auto_dock_light_1796410476532.jpg)

```
┌──────┬───────────────────────────────────────────┬───────────────────────┐
│ [🏠] │  ┌─────────────────────────────────────┐  │  64 km/h [ECU] │ 10:45│
│ [◫]  │  │  Mapa / Android Auto   [⤢ Expandir] │  │  ──────────────┼──────┤
│ [▲]  │  │                                     │  │  ☀ 24°C Despejado    │
│ [❖]  │  │      Zona Principal (62%)           │  ├───────────────────────┤
│ [⏱]  │  │      Navegación o Web Media         │  │ ┌────┐ Carátula       │
│ [⊞]  │  │                                     │  │ │ 🎨 │ ━━━━●─── 01:42│
│ [⚙]  │  └─────────────────────────────────────┘  │ └────┘   ⏮  ⏸  ⏭      │
└──────┴───────────────────────────────────────────┴───────────────────────┘
  Superficie cerámica antirreflejo diurna + Dual-Zone Split (62% / 38%)
```

#### 3. Comparativa de Estilos Alternativos (Tesla Drive vs Clúster OEM)

![Muestra Estilos Tesla Drive y Clúster OEM](/.aistudio/artifacts/brain/66ba568a-f831-483c-b09d-e2b733de701c/tesla_cluster_preview_1796410478283.jpg)

#### 4. Centro de Control Rápido y Estudio Visual de Temas (Directo en el Auto)

![Muestra Centro de Control y Estudio de Temas](/.aistudio/artifacts/brain/66ba568a-f831-483c-b09d-e2b733de701c/theme_control_overlay_1796410478631.jpg)

---

## 3. Decisiones Clave de Producto y Trade-Offs

- **Sistema de Contenedor Adaptable sobre los Panes Existentes**:
  - *Enfoque elegido*: Introducir un coordinador de apariencia y shell (`CockpitAppearancePrefs` + selector de estructura de navegación/dock + modo Dividido) que envuelve y reordena los panes existentes (*AA*, *Inicio*, *Widgets*, *Motor*, *Apps*) en lugar de duplicar código por cada estilo.
  - *Por qué*: Garantiza cero pérdida de funcionalidades (OBD-II, WebView, 360° oficial, voz y editor S/M/L siguen funcionando en todos los estilos) y mantiene el código modular y fácil de mantener.
  - *Alternativa descartada*: Crear 4 pantallas independientes desde cero, lo que multiplicaría errores de estado en Android Auto y el ciclo de vida del encoder de video.

- **Atenuador Nocturno por Capa de Presentación (`Brightness Overlay`)**:
  - *Enfoque elegido*: Aplicar una capa regulable de oscurecimiento suave directamente en la ventana proyectada de la pantalla virtual del auto (independiente del brillo físico del teléfono).
  - *Por qué*: Las pantallas de muchos vehículos no obedecen comandos de brillo vía USB/Wi-Fi; atenuar los píxeles proyectados permite confort real al conducir de noche sin afectar el teléfono.

- **Interpolación Local del Progreso Multimedia**:
  - *Enfoque elegido*: Capturar duración, posición base, velocidad de reproducción y marca de tiempo desde la sesión multimedia activa del sistema y avanzar la barra de progreso localmente en cada tick visual.
  - *Por qué*: Evita consultas IPC constantes hacia `MediaSessionManager`, ofrece una barra fluida segundo a segundo y se resincroniza de inmediato ante pausas, saltos o cambios de pista.

- **Pareja Independiente Día/Noche Persistida en Configuración Local**:
  - *Enfoque elegido*: Guardar las preferencias de apariencia (estilo de shell, tema de día, tema de noche, acento, opacidad cristal, radio de borde, fondo ambiental y brillo proyectado) como configuración local tipada sincronizada por el puente en memoria hacia la presentación activa.
  - *Por qué*: Permite actualización en vivo en `< 50ms` sin reiniciar la transmisión de video ni desconectar el enlace USB o Wi-Fi.

---

## 4. Arquitectura Técnica y Estrategia de Datos

### Diagrama de Arquitectura y Flujo de Componentes

```
┌─────────────────────────────────────────────────────────────────────────┐
│                    Preferencias y Estado en Vivo                        │
│  ┌──────────────────────┐  ┌─────────────────────┐  ┌────────────────┐  │
│  │CockpitAppearancePrefs│  │ CarMediaSessionStore│  │CarAudioRouter /│  │
│  │ (Estilo, Día/Noche,  │  │ (Título, Artista,   │  │Telemetry / OBD │  │
│  │  Acento, Cristal,    │  │  Carátula, Duración,│  │                │  │
│  │  Fondo, Brillo)      │  │  Posición en vivo)  │  │                │  │
│  └──────────┬───────────┘  └──────────┬──────────┘  └───────┬────────┘  │
└─────────────┼─────────────────────────┼─────────────────────┼───────────┘
              │ notifyDisplayPrefsChanged│ StateFlow          │ StateFlow
              ▼                         ▼                     ▼
┌─────────────────────────────────────────────────────────────────────────┐
│             Puente y Ventana Proyectada del Vehículo                    │
│  ┌───────────────────────────────────────────────────────────────────┐  │
│  │                   Coordinador del Cockpit del Auto                │  │
│  │  • Resuelve Paleta Base + Acento + Cristal + Fondo Ambiental      │  │
│  │  • Configura Shell activo (Dock OS / Tesla / Bento / Clúster OEM) │  │
│  │  • Aplica Velo de Brillo Nocturno y Modo Limpieza sobre root      │  │
│  └──────┬────────────────────┬────────────────────┬──────────────────┘  │
│         │                    │                    │                     │
│         ▼                    ▼                    ▼                     │
│  ┌──────────────┐   ┌─────────────────┐   ┌──────────────────────────┐  │
│  │ Dock / Barra │   │ Contenedor de   │   │ Overlays Nativos         │  │
│  │ de Estado    │   │ Modos y Split   │   │ • Centro de Control      │  │
│  │ (Navegación, │   │ • Inicio / Ruta │   │   (Brillo, BT, Día/Noche,│  │
│  │  Voz, Estado)│   │ • Widgets       │   │    Limpieza de pantalla) │  │
│  └──────────────┘   │ • Vista Dividida│   │ • Estudio Visual de Temas│  │
│                     │   (AA/Web+Panel)│   │   e Interfaz             │  │
│                     │ • Motor OBD-II  │   │ • Selector Vehículo 360° │  │
│                     │ • Apps / Web    │   └──────────────────────────┘  │
│                     └─────────────────┘                                 │
└─────────────────────────────────────────────────────────────────────────┘
              ▲
              │ Edición en vivo sincronizada
┌─────────────┴───────────────────────────────────────────────────────────┐
│                  Interfaz en el Teléfono (Jetpack Compose)              │
│  • Tarjeta / Diálogo de Apariencia del Cockpit (Temas Día/Noche,        │
│    Estilo OS, Acento, Fondo, Cristal, Brillo) junto al Editor de Diseño │
│  • Ajustes Avanzados actualizados con acceso directo al Estudio Visual  │
└─────────────────────────────────────────────────────────────────────────┘
```

### Modelo de Datos y Estado

- **Configuración de Apariencia del Cockpit (`CockpitAppearancePrefs`)**:
  - `shellStyle`: `AUTO_DOCK`, `TESLA_DRIVE`, `BENTO_STUDIO`, `OEM_CLUSTER`.
  - `dayNightOverride`: `AUTO`, `DAY`, `NIGHT`.
  - `dayTheme`: cualquiera de los temas disponibles (por defecto *Clarity Light*).
  - `nightTheme`: cualquiera de los temas disponibles (por defecto *Obsidian Dark*).
  - `accentOverride`: `THEME_DEFAULT`, `CAR_PAINT`, `BLUE`, `CYAN`, `EMERALD`, `AMBER`, `CRIMSON`, `VIOLET`.
  - `glassLevel`: `SOLID`, `FROSTED`, `ULTRA_GLASS`.
  - `cornerStyle`: `SHARP`, `ROUNDED`, `PILL`.
  - `wallpaperStyle`: `STUDIO_HORIZON`, `MESH_AURORA`, `CARBON_GRID`, `MINIMAL_SOLID`.
  - `brightnessPercent`: entero `25..100` para atenuación nocturna en la pantalla del auto.
- **Metadatos Multimedia Enriquecidos (`NowPlayingMetadata`)**:
  - Mantiene `title`, `artist`, `appName`, `packageName`, `isPlaying`, `albumArt`, `hasPermission`.
  - Añade `durationMs`, `positionMs`, `playbackSpeed`, `positionTimestampMs` y helper de cálculo de progreso actual.
- **Resolución Dinámica de Paleta (`CockpitPalette`)**:
  - Combina la paleta base (resuelta por `dayTheme`/`nightTheme` según estado día/noche activo) con el `accentOverride` (incluyendo extracción del color de pintura del coche actual), ajuste de transparencia alfa según `glassLevel` y radio de esquinas según `cornerStyle`.

### Mapeo Interactivo de Componentes y Estados

- **Cambio de Estilo OS (`shellStyle`)**: Reorganiza dinámicamente las barras de navegación (dock lateral/inferior vs barra superior), visibilidad persistente de widgets laterales y proporción del contenedor sin destruir la superficie de video de Android Auto ni el `WebView`.
- **Selector de Tema Día/Noche y Acento**: Persistido en `AppSettings`, dispara `notifyDisplayPrefsChanged()` para re-estilizar en vivo el fondo ambiental (`CockpitBackdropView`), todas las tarjetas, textos, controles de transporte, dock y vista previa en el teléfono.
- **Centro de Control Rápido**: Deslizador de brillo actualiza en tiempo real el overlay de atenuación; botón de audio invoca el enrutador Bluetooth existente; botón de limpieza bloquea eventos táctiles con cuenta regresiva o pulsación prolongada para desbloquear.
- **Modo Vista Dividida (`Split`)**: Permite anclar Android Auto o un mapa/web en el área principal mientras la columna lateral muestra velocidad, viaje, carátula + progreso musical y clima/hora; si Android Auto pasa a pantalla completa o se regresa, conserva la superficie activa sin reconexiones.
- **Estudio de Apariencia en Teléfono (Compose)**: Expone la misma selección visual con miniaturas de temas claros/oscuros, selector de estilo de interfaz, acento, fondo y transparencia cristal usando tokens M3 (`CarBeamThemeTokens`), sincronizado vía `CarMediaBridge`.
