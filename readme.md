# Where Am I (Wear OS)

An accessible, single-tap location announcement app built specifically for Wear OS (tested on **Xiaomi Watch 2**) designed for blind and visually impaired users relying on **TalkBack**. 

Tapping the app or its watch face complication immediately fetches the current GPS coordinates, resolves nearby points of interest and street addresses in Thai, announces the location aloud via TalkBack, and automatically closes itself to conserve battery.

## Features

- **Instant Launch & Announce:** Automatically starts fetching GPS coordinates the moment the app opens—no extra screen taps required.
- **TalkBack First Design:** Built with a full-screen accessible touch target and uses `announceForAccessibility` to speak location updates seamlessly through the system's active TTS engine.
- **Detailed Thai Location Lookup:** 
  - Queries **OpenStreetMap (Overpass API)** within a 50-meter radius to identify nearby landmarks, convenience stores, bus stops, or buildings.
  - Combines the landmark with **Android `Geocoder`** data (road, sub-district, district, and province) for natural, easy-to-understand announcements.
  - Falls back gracefully to raw latitude/longitude coordinates if offline.
- **Watch Face Complication Support:** Includes a custom `ComplicationDataSourceService` so you can place a **Where Am I** shortcut directly onto any Wear OS watch face.
- **Battery-Friendly Auto-Close:** Automatically minimizes/closes the app 8 seconds after announcing the location to prevent accidental re-triggers and save battery.
- **Automated Cloud Builds:** Configured with **GitHub Actions** to automatically compile and sign a 32-bit (`armeabi-v7a`) APK on every push to `main`.

## Project Structure

```text
├── .github/workflows/
│   └── build.yml                                      # GitHub Actions CI workflow for building APK
├── app/
│   ├── src/main/
│   │   ├── java/com/example/whereami/
│   │   │   ├── MainActivity.kt                        # Core UI, GPS logic, OSM + Geocoder lookup, auto-close
│   │   │   └── WhereAmIComplicationService.kt         # Watch face complication provider
│   │   └── AndroidManifest.xml                        # Permissions and service declarations
│   └── build.gradle.kts                               # App dependencies and 32-bit ABI config
├── build.gradle.kts                                   # Root Gradle configuration
├── gradle.properties                                  # AndroidX and JVM flags
└── settings.gradle.kts                                # Project settings
```

## Building the APK

You do not need Android Studio installed locally to build this project.

1. Push any changes to the `main` branch.
2. Go to the **Actions** tab in this GitHub repository.
3. Select the latest **Build Wear OS APK** workflow run.
4. Download the `WhereAmI-WearOS-32bit` artifact (contains `app-release.apk`).

## Installation (Sideloading via Wireless ADB)

Because this app is distributed outside the Google Play Store, install it on your Wear OS watch using Wireless ADB:

1. On your watch, go to **Settings > System > About > Versions** and tap **Build number** 7 times to enable Developer Options.
2. Go to **Settings > Developer options** and enable **ADB debugging** and **Wireless debugging** (ensure your watch and PC are on the same Wi-Fi network).
3. Pair and connect from your PC terminal:
   ```bash
   adb pair <WATCH_IP>:<PAIRING_PORT>
   adb connect <WATCH_IP>:<CONNECT_PORT>
   ```
4. Install the APK:
   ```bash
   adb install app-release.apk
   ```
   *(Note: If updating from an older build signed with a different temporary debug key, run `adb uninstall com.example.whereami` first before installing the new APK).*

## Usage

1. **First Launch:** Open **Where Am I** from the app drawer and grant **Precise Location** permissions when prompted.
2. **Adding to Watch Face (Recommended):** Long-press your current watch face, tap **Customize**, select an empty complication slot, and choose **Where Am I**.
3. **Checking Location:** Tap the complication (or open the app). The watch will announce *"กำลังค้นหาตำแหน่ง..."*, speak your current location once found, and automatically close 8 seconds later. Tap anywhere on the screen while the app is open to refresh manually.
