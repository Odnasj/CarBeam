<p align="center">
  <img src="docs/social-preview.jpg" alt="CarBeam: Android Auto, Modular Automotive OS Cockpit, Geely 360° Studio & OBD-II Telemetry on CarbitLink, QDLink & Native Android Auto screens." width="100%" />
</p>

# CarBeam

**CarBeam (v1.6.2)** transforms head units that only support **CarbitLink / EasyConnection** or **QDLink** into a full **Android Auto** and customizable **Automotive OS Cockpit**—over a **USB data cable** or wirelessly via **Wi-Fi Direct**—plus **Native Android Auto** template support for factory AA cars and an optional live **OBD-II (ELM327 Classic & BLE)** telemetry studio.

<p align="center">
  <a href="https://github.com/Odnasj/CarBeam/releases/latest/download/CarBeam.apk"><img src="https://img.shields.io/badge/Download_APK-CarBeam_v1.6.2-0EA5E9?style=for-the-badge&logo=android&logoColor=white" alt="Download CarBeam APK" /></a>
  <a href="https://github.com/Odnasj/CarBeam/releases"><img src="https://img.shields.io/badge/GitHub-Releases-1E293B?style=for-the-badge&logo=github" alt="GitHub Releases" /></a>
  <a href="https://github.com/Odnasj/CarBeam/actions/workflows/android-ci.yml"><img src="https://img.shields.io/badge/CI_Builds-APK_Artifacts-10B981?style=for-the-badge&logo=githubactions&logoColor=white" alt="Android CI APK Builds" /></a>
</p>

> **Versión en español / Guía completa:** Consulta [`docs/CARBEAM-GUIDE.md`](docs/CARBEAM-GUIDE.md) y [`docs/previews/README.md`](docs/previews/README.md).
> **Descarga directa (Android 10+):** [⬇️ **Descargar CarBeam.apk (Última Release)**](https://github.com/Odnasj/CarBeam/releases/latest/download/CarBeam.apk) · [📦 Ver todas las Releases](https://github.com/Odnasj/CarBeam/releases) · [⚙️ Compilaciones recientes (CI)](https://github.com/Odnasj/CarBeam/actions/workflows/android-ci.yml)

---

## Highlights & Capabilities (v1.6.0)

### 1. Android Auto Bridge + Embedded `AA` & Dual-Zone Split View (`62% / 38%`)
- **USB-AOA & Wi-Fi Direct Projection:** Projects your local Android Auto head-unit session onto **CarbitLink / EasyConnection** and **QDLink** car displays with full bidirectional touch forwarding.
- **Embedded `AA` Tab + Fullscreen Toggle (`⤢`):** Run Android Auto framed inside CarBeam's cockpit chrome, expand fullscreen anytime, or return to the cockpit via a discrete floating corner pill without dropping the video stream.
- **Zero-Detach Dual-Zone Split View (`Split`):** Side-by-side **`62%` Android Auto / Web** alongside **`38%` live speed, trip summary, enriched Now Playing (album art + progress bar), clock, and weather**.
- **Rock-Solid Cable & BT Auto-Launch:** Includes ADB `CNXN` retry watchdog, 30 s USB-C detach reseat recovery polling, seamless wireless-to-USB handoff, Quick Settings tile, and Bluetooth auto-launch notifications.

### 2. Native Android Auto Mode (No Mirror Needed)
- **Built-in `CarAppService` (`androidx.car.app`):** Vehicles that already come with factory **Android Auto** (without CarbitLink/QDLink) can launch **CarBeam** straight from the Android Auto app menu via official 4-tab templates (**Engine OBD-II**, **Trip**, **Weather**, **Voice**) with fallback support for older AA hosts.

### 3. Modular Automotive OS Cockpit (`AA | Split | Inicio | Widgets | Motor | Apps`)
- **4 Adaptive OS Interface Shells:** Switch live between **Auto Dock**, **Tesla Drive**, **Bento Studio**, and **OEM Cluster** with 0 ms reconnects.
- **Appearance Studio & Quick Control Center:** Customize **9 Themes** (4 Light: *Clarity Light, Nordic Frost, Warm Sand, Daylight Mint*; 5 Dark: *Obsidian Dark, Cobalt Pro, Emerald Pro, Midnight Crimson, Titanium Mono*), **8 Accent Styles** (including live vehicle paint match), **3 Glassmorphism Levels**, **3 Corner Styles**, **4 Dynamic Wallpapers**, projection **Brightness Dimmer (`25%–100%`)**, and **5-Second Screen Clean Mode** wipe lock.
- **Direct Visual Layout & Size Editor:** Adjust `Inicio` split ratios (`50/50 · 58/42 · 66/34`), `Widgets` split ratios (`46/54 · 54/46 · 62/38`), vehicle/HUD scale, and per-card Bento sizes (`S · M · L`) directly on the car head unit or from the phone's interactive diagram.
- **Inicio (Road Stage) & Geely 360° Studio:** Perspective curved-lane visualization driven by gyroscope yaw + GPS bearing deadzone, official **Geely 360°** chase camera or **3D / Custom Showroom photo**, fused **ECU OBD / GPS** speedometer with red limit alerts, and live trip computer.
- **Motor (OBD-II Engine Tab):** Automatically appears when an **ELM327 Bluetooth Classic or BLE** adapter is configured or active (hides cleanly when unconfigured so GPS works seamlessly). Features a 0–8,000 RPM tachometer, ECU speed/load/throttle strip, adaptive Mode `01` sensor tiles, and read-only Mode `03` DTC fault scanning.
- **Apps (`5×2` Launcher) & Car Web Theater:** Displays **real installed app icons** (`PackageManager`) with crisp **multicolor vector fallbacks** (`AppIconResolver`), plus an embedded Car Web player controlled from your phone via **Car Web Remote** (touchpad, seek `-10s/+10s`, mute, fullscreen, keyboard).

### 4. Phone Companion, Voice & Diagnostics
- **Enriched Now Playing & Hands-Free Voice:** Real-time track metadata, album art, and elapsed progress bar synced via `CarMediaListenerService`, plus hands-free voice commands routed over your car's Bluetooth cabin mic (SCO/BLE) or phone fallback with TTS confirmations.
- **Quick Diagnostics & Xiaomi / Redmi Keep-Alive:** Live checker for Android Auto server, Wi-Fi, Bluetooth, mic level test, USB charge-only / app-conflict alerts, OBD-II pairing sheet, and direct **Autostart / Battery ("No restrictions")** shortcuts for **Xiaomi / Redmi / POCO (MIUI & HyperOS)**, Huawei, OPPO, and Vivo.

---

## Head-Unit & Car Compatibility

- **Verified:** 2026 Geely Emgrand (CarbitLink cable & wireless; QDLink cable), plus Geely Coolray / Starray / Tugella / Okavango / Geometry C screen presets.
- **Reported Working:** Geely Atlas Pro 2023, Livan X3 Pro, Chery Tiggo 8 (QDLink), BAIC BJ30, Changan CS35 Plus.
- **Likely Compatible:** Vehicles from Geely, Chery, Jetour, BAIC, JAC, GAC, and Proton with **CarbitLink / EasyConnection / QDLink**, plus **any car with factory Android Auto** via native CarApp templates.

---

## Cockpit & App Previews

<p align="center">
  <img src="docs/previews/carbeam-tour.gif" alt="CarBeam animated feature tour (Inicio, Widgets 360°, Motor OBD-II, Apps)" width="100%" />
</p>
<p align="center">
  <sub>Animated visual tour of CarBeam · <a href="docs/previews/carbeam-tour.mp4">Download / Watch MP4 video (<code>docs/previews/carbeam-tour.mp4</code>)</a></sub>
</p>

<p align="center">
  <img src="docs/previews/inicio_obsidian.jpg" alt="CarBeam Inicio — Obsidian Dark" width="48%" />
  <img src="docs/previews/widgets_cobalt.jpg" alt="CarBeam Widgets — Cobalt Pro 360 Studio" width="48%" />
</p>
<p align="center">
  <img src="docs/previews/motor_obd.jpg" alt="CarBeam Motor — OBD-II ELM327 Telemetry & DTC" width="48%" />
  <img src="docs/previews/apps_emerald.jpg" alt="CarBeam Apps — Emerald Pro 5x2 Launcher" width="48%" />
</p>
<p align="center"><sub>Vector logo: <a href="docs/logo.svg"><code>docs/logo.svg</code></a> · Gallery & details: <a href="docs/previews/README.md">docs/previews/README.md</a> · <a href="docs/CARBEAM-GUIDE.md">docs/CARBEAM-GUIDE.md</a></sub></p>

---

## Install APK & Quick Setup

1. Download the signed Release **[CarBeam.apk (Latest Release)](https://github.com/Odnasj/CarBeam/releases/latest/download/CarBeam.apk)** (or grab the latest build from **[GitHub Releases](https://github.com/Odnasj/CarBeam/releases)** / **[Actions → Android CI](https://github.com/Odnasj/CarBeam/actions/workflows/android-ci.yml)**) and install it on an **Android 10+** phone with Android Auto installed.
   - **If Android blocks installation (Play Protect / Unknown apps / Samsung Auto Blocker):**
     - **Google Play Protect:** Tap **More details** (*Más detalles*) → **Install anyway** (*Instalar de todas formas*).
     - **Unknown sources:** Tap **Settings** → enable **Allow from this source** (*Permitir desde esta fuente*) for your browser/Files app.
     - **Samsung Galaxy (One UI 6+):** Temporarily disable **Settings → Security and privacy → Auto Blocker** (*Bloqueador automático*) while installing the APK.
   - <sub>Note: whenever changes are pushed to `main`, the **Release APK** workflow compiles and publishes a non-debuggable signed Release `CarBeam.apk` automatically in ~2–3 minutes.</sub>
2. Open the guided 5-step wizard: grant **Notifications, Location, Microphone, and Nearby Bluetooth** permissions (optional **Notification Access** for Now Playing cover art & progress).
3. Enable **Android Auto Developer Mode** (tap *Version* 10 times in Android Auto settings) and tap **⋮ → Start head unit server**.
4. **Connect:**
   - **USB Cable:** Plug into the car's data USB port and choose **CarBeam → Always**.
   - **Wireless (Wi-Fi Direct):** Open **Nearby cars** while the car head unit displays its CarbitLink / EasyConnection screen.
   - **Factory Android Auto (no mirror):** Open **CarBeam** straight from your car's Android Auto launcher for Engine OBD-II, Trip, Weather & Voice.
5. *(Optional)* **Pair OBD-II (ELM327):** Open **Quick Diagnostics → OBD-II Engine Adapter** (or **Advanced Settings → OBD-II Adapter**), scan Bluetooth Classic / BLE adapters, and tap your reader to unlock the **Motor** tab and ECU speed fusion.

---

## FAQ & Troubleshooting

- **Can Bluetooth transmit Android Auto wirelessly if my car has no Wi-Fi?**
  No — **Bluetooth Classic and BLE cannot stream Android Auto video projection** (Bluetooth tops out around ~2 Mbps, whereas H.264 car video projection + touch telemetry requires **10–30 Mbps** over **Wi-Fi Direct** or a **USB data cable**). In cars without Wi-Fi, connect using a **USB data cable**; CarBeam uses Bluetooth for **auto-launch detection, cabin audio/microphone routing, and OBD-II ELM327 telemetry**.
- **Xiaomi / Redmi / POCO (MIUI & HyperOS) disconnects:** Open **Quick Diagnostics** and tap the battery/autostart shortcut to enable **Autostart** and set Battery Saver to **No restrictions** so MIUI/HyperOS does not kill the background car link.
- **"Android Auto needs a tap":** Android Auto's head-unit server stops after a phone reboot. Tap the CarBeam prompt or open Android Auto → **⋮ → Start head unit server**.
- **Another app (QDLink / CarbitLink) hijacks USB:** Go to **System Settings → Apps → QDLink/CarbitLink → Open by default → Clear defaults**, reconnect USB, and select **CarBeam → Always**.
- **Charge-only USB cable:** Quick Diagnostics warns if the port/cable supplies power without AOA data. Switch to a certified data cable and the head unit's data USB port.

---

## Building & Testing

Requires **JDK 17** and the Android SDK (`ANDROID_SDK_ROOT` configured; do not commit `local.properties`).

```bash
# Build signed debug APK (generated at app/build/outputs/apk/debug/app-debug.apk)
gradle assembleDebug

# Run all JVM unit tests (protocol framing, telemetry & motion math, OBD SAE J1979, layout/appearance prefs, native AA mapper)
gradle :app:testDebugUnitTest :protocol:test
```

Release builds are signed when `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) is present in the project root (gitignored).

---

## Documentation Index

- [`docs/CARBEAM-GUIDE.md`](docs/CARBEAM-GUIDE.md) — Architecture, Automotive OS Cockpit, Native AA templates, OBD-II SAE J1979 PIDs, Telemetry fusion, Geely 360°, and OEM Keep-Alive guide (ES).
- [`docs/CarbitLink-Protocol.md`](docs/CarbitLink-Protocol.md) — Reverse-engineered USB-AOA / PXC / Mirror protocol notes.
- [`docs/previews/README.md`](docs/previews/README.md) — Visual preview gallery for the Car Cockpit themes and tabs.

---

## Credits & License

- Built upon **[AA-Bridge](https://github.com/alimorgaan/AA-Bridge)** and **[CarAALink](https://github.com/JObersi10/CarAALink)**. Android Auto certificate provenance: [`app/src/main/assets/aa/PROVENANCE.md`](app/src/main/assets/aa/PROVENANCE.md).
- Licensed under **GPL-3.0**, see [`LICENSE`](LICENSE).

Android Auto is a trademark of Google LLC. CarBeam is not affiliated with Google, Geely, or the makers of CarbitLink / QDLink.
