# HotelGTV Shell

**Open-source, white-label hospitality launcher shell for Google TV & Android TV — paired with a zero-dependency C# ASP.NET Core Front Desk & Housekeeping Server.**

Turn affordable $20 Google TV / onn. 4K boxes into branded, ad-free, centrally managed hotel/motel/Airbnb room TVs — with zero monthly per-room middleware fees.

- **Android TV Client (`HotelGTV.apk`):** Ultra-lightweight (`~45 KB`), zero third-party dependencies, instant boot, Android TV 9–14+ (`minSdkVersion 28`).
- **C# Server (`HotelGTV.Server`):** `.NET 10` ASP.NET Core Minimal API + built-in Front Desk Web Console + pure-C# ISO/IEC 18004 Wi-Fi QR PNG generator — **zero NuGet packages, zero external database**.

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
- **Completely Hidden Staff & Housekeeping Unlock:**
  - No visible "Admin", "Staff", or "Kiosk" buttons anywhere on the guest screen.
  - Staff press **`BACK → BACK → BACK → OK`** (within 3.5s) on the remote (or `Menu`) and enter the configurable 4-digit **Staff PIN** (default: `1234`).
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

### 1. Run the C# Server
Requires [.NET 10 SDK](https://dotnet.microsoft.com/download) (Windows, Linux, macOS, or Raspberry Pi):

```bash
dotnet run --project server/HotelGTV.Server/HotelGTV.Server.csproj
```

Open the Front Desk Console in your browser:
- **Local:** `http://localhost:5080`
- **Hotel LAN:** `http://<SERVER_LAN_IP>:5080`

Runtime state and uploaded media are saved cleanly to `server/HotelGTV.Server/data/`.

---

### 2. Install `HotelGTV` onto a Google TV / Android TV Box via ADB

#### Enable Debugging on the TV
1. Open **Settings → System → About** on the TV.
2. Click **Android TV OS build** **7 times** to unlock Developer options.
3. Go to **Settings → System → Developer options** and turn **ON** **USB debugging** *(or Network debugging)*.
4. Note the TV's IP address in **Settings → Network & Internet**.

#### Connect & Sideload
Download `HotelGTV-v1.0.0.apk` from [Releases](https://github.com/ssfdre38/hotelgtv-shell/releases/latest) (or build from source with `.\client\build.ps1`):

```bash
adb connect <TV_IP>:5555
# Accept "Allow USB debugging?" on the TV screen

adb install -r HotelGTV-v1.0.0.apk
```

#### Point the TV at Your C# Server
- **For quick local PC testing over ADB (works even behind strict firewalls):**
  ```bash
  adb reverse tcp:5080 tcp:5080
  adb shell am start -n com.hotelgtv.shell/.MainActivity
  ```
  *(Default TV server URL is `http://127.0.0.1:5080`, default room is `204`.)*

- **For production hotel LAN deployment (or per-room provisioning):**
  Point each room TV to `http://<SERVER_LAN_IP>:5080` and assign its room number via the hidden Staff Console (`BACK × 3 → OK`, PIN `1234`), or pre-configure via SharedPreferences / provisioning script.

#### (Optional) Set HotelGTV as the Default Kiosk Home Launcher
To make the TV boot straight into **HotelGTV** and keep the **Home** button locked to the hospitality shell:

```bash
# Google TV (onn. 4K, Chromecast with Google TV, Google TV Streamer, Android TV 12-14)
adb shell pm disable-user --user 0 com.google.android.apps.tv.launcherx
adb shell pm disable-user --user 0 com.google.android.tungsten.setupwraith
adb shell cmd package set-home-activity com.hotelgtv.shell/.MainActivity
```

#### Revert Back to Stock Google TV Anytime (Zero Data Loss)
```bash
adb shell pm enable com.google.android.tungsten.setupwraith
adb shell pm enable com.google.android.apps.tv.launcherx
```

---

## Hidden Staff Controls (TV Remote)

| Action | Remote Combo |
|---|---|
| **Open Hidden Staff & Housekeeping PIN Pad** | **`BACK` → `BACK` → `BACK` → `OK`** *(within 3.5 seconds)* or **`MENU`** |
| **Default Staff PIN** | **`1234`** *(change anytime in the Web Console under Branding)* |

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
└── docs/screenshots/                # Live TV screenshots
```

---

## License

[MIT](LICENSE)
