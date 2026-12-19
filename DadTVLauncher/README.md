# DadTVLauncher — Custom Android TV Home Shell

A lightweight, zero-bloat, D-pad friendly Android TV launcher designed to replace the stock interface on a **National Line** (or any Android) smart TV without touching firmware or risking a brick.

## What's Inside
- **Instant-boot HOME screen:** Large high-contrast cards (`Movies & TV`, `Video Player`, `YouTube`, `Install Apps`, `TV Settings`) + dynamic `All Apps` row.
- **Zero-jank performance:** Pure lightweight Android Views + RecyclerView (no heavy Compose runtime) with smooth 120ms focus zoom animations, tuned for 1–2 GB RAM smart TVs.
- **Live Network Pill:** Displays `LAN Connected` or `Wi-Fi • <speed> Mbps` with a one-click jump into network settings.
- **Built-in APK Installer (`Install Apps`):** Scans your TV's `Downloads` folder and any plugged-in **USB drive** for `.apk` files so you can easily add future movie players (Nova, VLC) and streaming software (Jellyfin, Kodi, Stremio).

## 1. Build the APK
1. Open this `DadTVLauncher` folder in **Android Studio**.
2. Wait for Gradle Sync to finish (uses `compileSdk = 34`, `minSdk = 24`).
3. Go to **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
4. Copy the generated `app/build/outputs/apk/debug/app-debug.apk`.

## 2. Install & Set as Default on the National Line TV
Turn on **Developer Options** (tap Build Number 7 times in TV Settings → About) and enable **USB / Network Debugging**. From your PC:

```bash
adb connect <TV_IP>:5555
adb install -r app-debug.apk
```

Press **Home** on your TV remote and select **Home (DadTVLauncher) → Always**.

To make it boot *even faster* and free up RAM, find the stock launcher package name and disable it safely (fully reversible!):

```bash
# Find the current launcher package
adb shell cmd package resolve-activity -c android.intent.category.HOME -a android.intent.action.MAIN

# Replace <stock.launcher.package> with the result above
adb shell pm disable-user --user 0 <stock.launcher.package>
```

*(To ever restore the original interface, run `adb shell pm enable <stock.launcher.package>`.)*

## 3. Recommended Network & Streaming Tweaks
- **Wired Ethernet (LAN):** Plug an Ethernet cable into the TV for the most stable 4K/HD streaming.
- **Fast DNS (optional):** Set Private DNS in Android Network Settings or your router to `1.1.1.1` (Cloudflare) or `8.8.8.8` (Google).
- **Power-on behavior:** In TV Settings → System/Power, set power-on input to **Home Screen** so your dad lands straight on this interface every time he turns on the TV.
- **Customize Hero Cards:** Open `MainActivity.kt` and edit `movieApps`, `videoPlayers`, or `youtubeApps` to match any future apps you install.
