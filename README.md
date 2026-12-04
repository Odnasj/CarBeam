<p align="center">
  <img src="docs/social-preview.jpg" alt="CarBeam: Android Auto, Tesla-style Cockpit, Geely 360° Studio & OBD-II Telemetry on CarbitLink and QDLink screens." width="100%" />
</p>

# CarBeam

**CarBeam** transforms head units that only support **CarbitLink / EasyConnection** or **QDLink** into a full **Android Auto** and smart **Car Cockpit** display—over a USB cable or wirelessly via Wi-Fi Direct—plus an optional live **OBD-II (ELM327 Classic & BLE)** engine telemetry studio.

> **Versión en español / Guía completa:** Consulta [`docs/CARBEAM-GUIDE.md`](docs/CARBEAM-GUIDE.md) y [`docs/previews/README.md`](docs/previews/README.md).

---

## Highlights & Capabilities

### 1. Android Auto Bridge (USB-AOA & Wi-Fi Direct)
- Projects a local Android Auto head-unit session onto **CarbitLink / EasyConnection** and **QDLink** car displays with full bidirectional touch forwarding.
- **Seamless Link Handoff:** Plugging in a USB data cable while connected wirelessly switches to USB without restarting Android Auto.
- **Per-Car Profiles & Geely Presets:** Save resolution, orientation, DPI, and bezel overscan margins per car profile, including **1-tap Geely Screen Presets**.
- **Quick Settings Tile & BT Auto-Launch:** Start wireless discovery from Android Quick Settings or auto-launch Android Auto / Cockpit when your car's Bluetooth connects.

### 2. Tesla-Style Car Display Cockpit (`Inicio | Widgets | Motor | Apps`)
- **Inicio (Home Road Stage):** Perspective highway and curved-lane visualization driven by gyroscope yaw + GPS bearing deadzone, featuring your selected vehicle (official **Geely 360°** chase angle with clean loading spinner or **3D / Custom Showroom photo**), fused **ECU OBD / GPS** speed readout with red speed-limit alerts, live trip summary (`km/mi`, duration, avg speed), weather, crisp vector media controls, and a 1-tap **Open Android Auto** CTA.
- **Widgets (Bento Studio):** Modular 2×2 Bento grid (digital/analog clock, weather, vector playback controls, speed & BT audio switch) paired with the interactive **360° Vehicle Studio** and 8 metallic paint finishes.
- **Motor (OBD-II Engine Tab):** Automatically appears when an **ELM327 Bluetooth Classic or BLE** adapter is configured or active (remains hidden when unconfigured so the cockpit stays uncluttered using GPS seamlessly). Includes a 0–8,000 RPM tachometer with redline zone, ECU speed/load/throttle strip, adaptive SAE J1979 Mode `01` sensor tiles (coolant, voltage, fuel, intake/ambient/oil temp, MAP, MAF, fuel rate, HV battery SOC), and on-demand read-only Mode `03` DTC fault code scanning.
- **Apps (Multimedia & Car Web Theater):** Symmetrical `5×2` app launcher grid plus an embedded Car Web video/streaming player controlled from your phone via **Car Web Remote** (touchpad, seek `-10s/+10s`, mute, fullscreen, keyboard).
- **4 Cockpit Visual Themes:** Auto (Day/Night), **Clarity Light**, **Obsidian Dark**, **Cobalt Pro**, and **Emerald Pro**.

### 3. Phone Companion, Voice & Diagnostics
- **Hands-Free Voice Commands:** Trigger voice actions from the phone or car screen using your car's Bluetooth cabin mic (SCO/BLE) or phone fallback, plus custom spoken phrases and TTS confirmations.
- **Live Phone Telemetry & Trip Computer:** Speed (`km/h` or `mph`) fused between ECU OBD and GPS, live trip distance/duration/average/max counters, and 1-tap reset from Advanced Settings.
- **Quick Diagnostics & Xiaomi / Redmi Keep-Alive:** Live checker for Android Auto server state, Wi-Fi, Bluetooth, mic level test, USB charge-only / app-conflict warnings, OBD-II pairing sheet, and direct **Autostart / Battery ("No restrictions")** shortcuts for **Xiaomi / Redmi / POCO (MIUI & HyperOS)**, Huawei, OPPO, and Vivo.
- **Searchable Advanced Settings & Local Bug Reports:** Instant keyword filter + collapsible categories, screen edge calibration, and local `.zip` diagnostic log sharing.

---

## Head-Unit & Car Compatibility

- **Verified:** 2026 Geely Emgrand (CarbitLink cable & wireless; QDLink cable), plus Geely Coolray / Starray / Tugella / Okavango / Geometry C screen presets.
- **Reported Working:** Geely Atlas Pro 2023, Livan X3 Pro, Chery Tiggo 8 (QDLink), BAIC BJ30, Changan CS35 Plus.
- **Likely Compatible:** Vehicles from Geely, Chery, Jetour, BAIC, JAC, GAC, and Proton equipped with CarbitLink, EasyConnection, or QDLink.

---

## Cockpit & App Previews

<p align="center">
  <img src="docs/previews/carbeam-tour.gif" alt="CarBeam v1.5.0 animated feature tour (Inicio, Widgets 360°, Motor OBD-II, Apps)" width="100%" />
</p>
<p align="center">
  <sub>Animated visual tour of CarBeam v1.5.0 · <a href="docs/previews/carbeam-tour.mp4">Download / Watch MP4 video (<code>docs/previews/carbeam-tour.mp4</code>)</a></sub>
</p>

<p align="center">
  <img src="docs/previews/inicio_obsidian.jpg" alt="CarBeam Inicio — Obsidian Dark" width="48%" />
  <img src="docs/previews/widgets_cobalt.jpg" alt="CarBeam Widgets — Cobalt Pro 360 Studio" width="48%" />
</p>
<p align="center">
  <img src="docs/previews/motor_obd.jpg" alt="CarBeam Motor — OBD-II ELM327 Telemetry & DTC" width="48%" />
  <img src="docs/previews/apps_emerald.jpg" alt="CarBeam Apps — Emerald Pro 5x2 Launcher" width="48%" />
</p>
<p align="center">
  <img src="docs/screenshots/android-auto-starting.webp" alt="Android Auto starting on a 2026 Geely Emgrand" width="460" />
</p>
<p align="center"><sub>Vector logo: <a href="docs/logo.svg"><code>docs/logo.svg</code></a> · Gallery & details: <a href="docs/previews/README.md">docs/previews/README.md</a> · <a href="docs/CARBEAM-GUIDE.md">docs/CARBEAM-GUIDE.md</a></sub></p>

---

## Quick Setup

1. Install **CarBeam** on an **Android 10+** phone with Android Auto installed.
2. Open the guided 5-step wizard: grant **Notifications, Location, Microphone, and Nearby Bluetooth** permissions.
3. Enable **Android Auto Developer Mode** (tap *Version* 10 times in Android Auto settings) and tap **⋮ → Start head unit server**.
4. **Connect:**
   - **USB Cable:** Plug into the car's data USB port and choose **CarBeam → Always**.
   - **Wireless:** Open **Nearby cars** (or tap Connect without cable) while the car head unit displays its CarbitLink / EasyConnection screen.
5. *(Optional)* **Pair OBD-II (ELM327):** Open **Quick Diagnostics → OBD-II Engine Adapter** (or **Advanced Settings → OBD-II Adapter**), scan Bluetooth Classic / BLE adapters, and tap your reader to unlock the car's **Motor** tab and ECU speed fusion.

---

## Troubleshooting (Xiaomi / Redmi, Android Auto & USB)

- **Xiaomi / Redmi / POCO (MIUI & HyperOS) disconnects:** Open **Quick Diagnostics** and tap the battery/autostart shortcut to enable **Autostart** and set Battery Saver to **No restrictions** so MIUI/HyperOS does not kill the background car link.
- **"Android Auto needs a tap":** Android Auto's head-unit server stops after a phone reboot. Tap the CarBeam prompt or open Android Auto → **⋮ → Start head unit server**.
- **Another app (QDLink / CarbitLink) hijacks USB:** Go to **System Settings → Apps → QDLink/CarbitLink → Open by default → Clear defaults**, reconnect USB, and select **CarBeam → Always**.
- **Charge-only USB cable:** Quick Diagnostics warns if the port/cable supplies power without AOA data. Switch to a certified data cable and the head unit's data USB port.

---

## Building & Testing

Requires **JDK 17** and the Android SDK (`ANDROID_SDK_ROOT` configured; do not commit `local.properties`).

```bash
# Build debug APK
gradle assembleDebug

# Run all JVM unit tests (protocol framing, telemetry & motion math, OBD SAE J1979 parser, voice, themes)
gradle :app:testDebugUnitTest
```

Release builds are signed when `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) is present in the project root (gitignored).

---

## Documentation Index

- [`docs/CARBEAM-GUIDE.md`](docs/CARBEAM-GUIDE.md) — Architecture, Cockpit panes, OBD-II SAE J1979 PIDs, Telemetry fusion, Geely 360°, and OEM Keep-Alive guide (ES / EN).
- [`docs/CarbitLink-Protocol.md`](docs/CarbitLink-Protocol.md) — Reverse-engineered USB-AOA / PXC / Mirror protocol notes.
- [`docs/previews/README.md`](docs/previews/README.md) — Visual preview gallery for the Car Cockpit themes and tabs.

---

## Credits & License

- Built upon **[AA-Bridge](https://github.com/alimorgaan/AA-Bridge)** and **[CarAALink](https://github.com/JObersi10/CarAALink)**. Android Auto certificate provenance: [`app/src/main/assets/aa/PROVENANCE.md`](app/src/main/assets/aa/PROVENANCE.md).
- Licensed under **GPL-3.0**, see [`LICENSE`](LICENSE).

Android Auto is a trademark of Google LLC. CarBeam is not affiliated with Google, Geely, or the makers of CarbitLink / QDLink.
