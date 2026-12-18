# HotelGTV Shell

**Open-source, white-label hospitality launcher shell for Google TV & Android TV — paired with a zero-dependency C# ASP.NET Core Front Desk & Housekeeping Server.**

Turn **any** Google TV or Android TV system — built-in Smart TVs (Sony Bravia, TCL, Hisense, Philips, Panasonic) or streaming devices (Chromecast with Google TV, Google TV Streamer, NVIDIA Shield, Mi Box, onn., Mecool, etc.) — into branded, ad-free, centrally managed hotel/motel/Airbnb room TVs over **Ethernet or Wi-Fi**, with zero monthly per-room middleware fees.

- **Android TV / Google TV Client (`HotelGTV.apk`):** Ultra-lightweight (`~48 KB`), zero third-party dependencies, instant boot, responsive across 720p / 1080p / 4K and any OEM TV DPI (`minSdkVersion 28`, Android TV 9–15+).
- **Zero-Config LAN Auto-Discovery (UDP `:5081`):** Any room TV automatically locates your `HotelGTV.Server` on the property Ethernet/Wi-Fi network — or configure any Room/Suite ID and Server URL right on the TV via the hidden Staff Console.
- **C# Server (`HotelGTV.Server`):** `.NET 10` ASP.NET Core Minimal API + built-in Front Desk Web Console + UDP LAN discovery responder + pure-C# ISO/IEC 18004 Wi-Fi QR PNG generator — **zero NuGet packages, zero external database**.

> **[Download the latest TV APK from Releases](https://github.com/ssfdre38/hotelgtv-shell/releases/latest)**

---

## Screenshots

| Branded Guest Home + Custom Wallpaper & Wi-Fi QR | Live Front Desk Push Notice |
|---|---|
| ![HotelGTV Guest Home](docs/screenshots/guest-home.png) | ![Front Desk Push Notice](docs/screenshots/front-desk-notice.png) |

| Scrollable Property Guide & Amenities | Hidden Staff & Housekeeping PIN Pad |
|---|---|
| ![Property Guide](docs/screenshots/property-guide.png) | ![Hidden Staff PIN Pad](docs/screenshots/staff-pin.png) |

---

## Features

### Guest Room TV Experience (`client/`)
- **100% White-Label & Server-Driven (Zero Rebuilds):**
  - Property name, tagline, custom **Accent Color**, uploaded **Full-Screen Wallpaper**, uploaded **Property Logo**, personalized guest greeting (`Welcome, Alex`), checkout time, front desk extension, and live property announcement banner.
  - **Scannable Guest Wi-Fi QR Code** rendered dynamically by the C# server (`WIFI:T:WPA;...`) so guests scan with their phone camera to join Wi-Fi instantly.
- **Curated Guest Streaming Dock:**
  - Only displays apps enabled by property management — Android Settings, Play Store, File Explorers, and Developer Options stay hidden from guests.
- **Guest Concierge Cards:**
  - **Hotel Guide:** Scrollable D-pad amenities cards (Breakfast, Pool & Fitness, Wi-Fi/Cast Help, Checkout & Rules).
  - **How to Cast:** Clear instructions showing the room TV name & guest Wi-Fi SSID.
  - **Sign Out & Clear:** Guest privacy screen for clearing personal streaming logins + requesting room checkout reset.
- **Live Pushed Room Notices:**
  - Front desk messages pop up cleanly on the room TV within seconds with one-click guest acknowledgement.
- **Completely Hidden Staff & Housekeeping Unlock (No Default `1234` PIN):**
  - No visible "Admin", "Staff", or "Kiosk" buttons anywhere on the guest screen.
  - Staff press **`BACK → BACK → BACK → OK`** (within 3.5s) on the remote (or `Menu`) and enter their **custom 4–8 digit property Staff PIN**.
  - On first server start, `HotelGTV.Server` generates a unique **cryptographically random 6-digit bootstrap PIN** (or reads `HOTELGTV_STAFF_PIN`), blocks trivial defaults (`1234`, `0000`, `1111`, etc.), and transmits only a **SHA-256 hash (`staffPinHash`)** to room TVs — never plaintext.
  - Standalone/offline TVs prompt staff to create their own custom 4–8 digit PIN on first unlock.
- **Housekeeping Room Status Signaling from the TV:**
  - **`✓ Mark Room CLEAN & READY`** — notifies the Front Desk dashboard in real time with timestamp and resets the room TV for the next guest.
  - **`Report Maintenance Issue`** — one-click issue picker (*TV/Remote, Wi-Fi, HVAC, Plumbing, General*) that flags the room in red on the Front Desk dashboard.
  - **`Mark Room Needs Cleaning (Dirty)`** — updates room status immediately.

### C# Front Desk & Property Management Server (`server/HotelGTV.Server/`)
- **Live Rooms & Housekeeping KPI Bar:** Real-time counts for **TVs Online**, **Clean & Ready**, **Occupied**, **Needs Cleaning**, and **Maintenance**, plus live toast alerts whenever a housekeeper updates a room from its TV.
- **Front Desk Operations:** Check-In Guest (personalizes TV welcome & sets room `Occupied`), Send TV Notice, Mark Clean, and Checkout Reset (resets TV & marks room `Needs Cleaning`).
- **Branding, Wallpaper & Logo Uploads:** Upload any PNG/JPG/WebP **Full-Screen TV Wallpaper** or **Property Logo** directly in the web dashboard — automatically pushed to every connected Google TV within ~5 seconds.
- **100% Clickable Guest Apps Menu:** Connected TVs auto-report installed apps via heartbeat; staff toggle apps **ON / OFF** by friendly display name (zero Java package names to type).
- **Visual Hotel Guide Card Builder:** Add, edit, reorder, and delete Property Guide cards without touching JSON.

---

## Quick Start

### 1. Start the Front Desk Server (on Your Existing Front Desk PC)
Requires [.NET 10 SDK](https://dotnet.microsoft.com/download) (Windows, Linux, macOS, or Raspberry Pi):

- **Windows (1-click Front Desk helper — displays LAN URL, optional Private Firewall & Windows Startup auto-launch):**
  ```powershell
  # First time (run as Administrator if enabling Private LAN Firewall rules):
  .\scripts\start-frontdesk-server.ps1 -SetupFirewall -InstallStartupShortcut -OpenBrowser

  # Or simply start right now:
  .\scripts\start-frontdesk-server.ps1 -OpenBrowser
  ```

- **macOS / Linux / Raspberry Pi / Cross-platform:**
  ```bash
  dotnet run --project server/HotelGTV.Server/HotelGTV.Server.csproj
  ```

Open the Front Desk Console in your browser:
- **Local:** `http://localhost:5080`
- **Hotel LAN:** `http://<SERVER_LAN_IP>:5080`

Runtime state and uploaded media are saved cleanly to `server/HotelGTV.Server/data/`.

---

### 2. Provision Any Google TV / Android TV in One Command (Zero TV Typing!)

Works on **built-in Google TVs** (Sony Bravia, TCL, Hisense, Philips, Panasonic), **Google TV streaming devices** (Chromecast with Google TV, Google TV Streamer, onn., Mecool, Homatics), and **classic Android TV** (NVIDIA Shield TV, Mi Box, Android TV 9–15) over **Ethernet or Wi-Fi**.

#### Option A — One-Script Zero-Touch Rollout (Recommended for 1 to 100+ Rooms)
The provisioner automatically downloads the latest `HotelGTV` APK from GitHub Releases (if not built locally), connects over ADB, installs the app, sets the **Room Number** and **Server URL** automatically via intent extras, auto-detects **Google TV vs. classic Android TV** to lock the Home button, and verifies the TV checks in **`ONLINE`** on your Front Desk server:

- **Single room (Windows PowerShell):**
  ```powershell
  .\scripts\provision-room.ps1 -TvIp 192.168.1.50 -Room 204 -ServerUrl http://192.168.1.10:5080 -SetDefaultLauncher
  ```

- **Batch entire floor / motel from CSV (Windows PowerShell):**
  Edit [scripts/rooms.example.csv](scripts/rooms.example.csv) (`ip,room`) and run:
  ```powershell
  .\scripts\provision-room.ps1 -CsvFile .\scripts\rooms.example.csv -ServerUrl http://192.168.1.10:5080 -SetDefaultLauncher
  ```

- **macOS / Linux:**
  ```bash
  ./scripts/provision-room.sh --ip 192.168.1.50 --room 204 --server http://192.168.1.10:5080 --default-launcher
  ```

- **Instant rollback to stock Google TV / Android TV (zero data loss):**
  ```powershell
  .\scripts\provision-room.ps1 -TvIp 192.168.1.50 -RevertToStock
  ```

#### Option B — Direct Sideload (USB Flash Drive / Downloader — No PC Needed)
1. Copy `HotelGTV-v1.3.0.apk` from [Releases](https://github.com/ssfdre38/hotelgtv-shell/releases/latest) onto a USB drive (or download it on the TV using any file manager / Downloader app).
2. Install the APK on the TV and launch **HotelGTV**.
3. If your C# `HotelGTV.Server` is running on the same property LAN (with TCP `5080` and UDP `5081` open), the TV **auto-discovers the server automatically**.
4. Press **`BACK → BACK → BACK → OK`** on the remote, enter your property's custom Staff PIN (shown on initial server console / Web Console, or created on-screen if offline), and open **Configure Server URL & Room Number...** to assign the room/suite ID (e.g., `101`, `412`, `Suite-A`) or manually set `http://<SERVER_LAN_IP>:5080`.

#### Option C — Manual ADB Commands
1. On the TV, open **Settings → System → About** and click **Android TV OS build** **7 times** to unlock Developer options.
2. Go to **Settings → System → Developer options** and turn **ON** **USB debugging** *(or Network debugging)*.
3. Connect, sideload, and pass optional zero-touch room/server extras:
   ```bash
   adb connect <TV_IP>:5555
   adb install -r HotelGTV-v1.3.0.apk
   adb shell am start -n com.hotelgtv.shell/.MainActivity --es hotel_room 204 --es hotel_server http://<SERVER_LAN_IP>:5080
   ```
   *(Testing locally on one PC behind a strict firewall? Run `adb reverse tcp:5080 tcp:5080` so the TV reaches `http://127.0.0.1:5080` directly over ADB.)*

#### Manual Default Launcher Switch / Rollback
```bash
# Google TV systems (Sony / TCL / Hisense Google TV, Chromecast, Google TV Streamer, Android TV 12-15)
adb shell pm disable-user --user 0 com.google.android.apps.tv.launcherx
adb shell pm disable-user --user 0 com.google.android.tungsten.setupwraith
adb shell cmd package set-home-activity com.hotelgtv.shell/.MainActivity

# Classic Android TV systems (NVIDIA Shield, Android TV 9-11)
adb shell pm disable-user --user 0 com.google.android.tvlauncher
adb shell cmd package set-home-activity com.hotelgtv.shell/.MainActivity

# Revert back to stock anytime (zero data loss)
adb shell pm enable com.google.android.tungsten.setupwraith
adb shell pm enable com.google.android.apps.tv.launcherx
adb shell pm enable com.google.android.tvlauncher
```

---

## Hidden Staff Controls & Custom PIN Security

| Setting | Behavior |
|---|---|
| **Open Hidden Staff & Housekeeping PIN Pad** | **`BACK` → `BACK` → `BACK` → `OK`** *(within 3.5 seconds)* or **`MENU`** |
| **No Hardcoded Default PIN** | First server start generates a unique random 6-digit PIN (or set `HOTELGTV_STAFF_PIN` env var). Common defaults (`1234`, `0000`, `1111`, etc.) are blocked. |
| **Custom 4–8 Digit PIN** | Set in the Web Console (**Branding → Custom Staff PIN**) or via **Random 6-Digit**, and pushed to all TVs as a **SHA-256 hash** (`staffPinHash`) — never sent in plaintext. |
| **Standalone / Offline TVs** | First unlock prompts staff to create & confirm a custom 4–8 digit local PIN directly on the TV. |

---

## REST API Overview (PMS / Automation Ready)

| Method & Endpoint | Description |
|---|---|
| `GET /api/health` | Server health & room count |
| `GET / PUT /api/property` | Read or update property branding, Wi-Fi, PIN, approved apps & guide cards |
| `GET /api/apps/catalog` | Auto-discovered installed TV apps merged with streaming catalog |
| `GET / POST / DELETE /api/media/wallpaper` | Serve, upload (multipart or raw image), or clear TV wallpaper |
| `GET / POST / DELETE /api/media/logo` | Serve, upload, or clear property logo emblem |
| `GET /api/wifi-qr.png` | Pure-C# scannable ISO/IEC 18004 Wi-Fi QR PNG |
| `GET /api/rooms` | All rooms with live TV heartbeat telemetry & housekeeping status |
| `PUT /api/rooms/{room}` | Check in guest / update custom greeting & checkout override |
| `POST /api/rooms/{room}/message` | Push an instant on-screen notice to a room's TV |
| `POST /api/rooms/{room}/checkout` | Reset room TV & mark room `NeedsCleaning` |
| `POST /api/rooms/{room}/housekeeping` | Set housekeeping status (`CleanReady`, `NeedsCleaning`, `Maintenance`, `Occupied`) + note |
| `GET /api/tv/config?room=204` | Merged property + room config fetched by TV client |
| `POST /api/tv/heartbeat` | Live TV telemetry, installed apps discovery & command queue delivery |

---

## Build Android TV Client from Source (Windows PowerShell)

No Gradle download required — compiles and signs with standard Android SDK tools (`android-34`, `build-tools\34.0.0`, JDK 11+):

```powershell
.\client\build.ps1
```
Outputs `client\build\HotelGTV.apk`.

---

## Project Structure

```text
├── server/HotelGTV.Server/          # .NET 10 ASP.NET Core Management Server
│   ├── Program.cs                   # Minimal API & static dashboard host
│   ├── Models.cs                    # Property, Room, Housekeeping & Heartbeat DTOs
│   ├── HotelStore.cs                # Thread-safe JSON store, media & app catalog manager
│   ├── QrPngGenerator.cs            # Zero-dependency ISO/IEC 18004 QR Code PNG generator
│   ├── LanDiscoveryService.cs       # UDP :5081 LAN auto-discovery responder for all room TVs
│   └── wwwroot/index.html           # Front Desk, Branding, Image Upload & Apps Web Console
├── client/                          # Native Android TV Hospitality Shell (~45 KB APK)
│   ├── AndroidManifest.xml
│   ├── build.ps1                    # Zero-Gradle 3-second Android SDK build script
│   └── src/com/hotelgtv/shell/
│       ├── MainActivity.java        # Guest UI, hidden BACK×3→OK Staff PIN & Housekeeping Console
│       ├── HotelApiClient.java      # Live HTTP sync, heartbeat, scaled media loader & housekeeping API
│       ├── HotelConfig.java         # JSON config & offline cache manager
│       ├── AppCatalog.java          # Curated guest streaming app loader
│       └── HotelUi.java             # Dynamic server-accented glass hospitality UI components
├── scripts/                         # One-command rollout & Front Desk PC scripts
│   ├── provision-room.ps1           # Windows single-room & batch CSV zero-touch provisioner (+ rollback)
│   ├── provision-room.sh            # macOS / Linux single-room & batch CSV provisioner
│   ├── start-frontdesk-server.ps1   # 1-click Front Desk PC launcher + Firewall & Startup shortcut helper
│   └── rooms.example.csv            # Sample batch CSV for multi-room rollout
└── docs/screenshots/                # Live TV screenshots
```

---

## License

[MIT](LICENSE)
