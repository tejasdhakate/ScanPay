# ScanPay

Offline-first Android barcode billing app built with Kotlin, CameraX, and ML Kit.

## Screenshots

| Splash Screen | Billing POS | Tax Invoice |
| :---: | :---: | :---: |
| <img src="screenshots/splash.jpg" width="240" alt="Splash Screen" /> | <img src="screenshots/billing.jpg" width="240" alt="Billing POS" /> | <img src="screenshots/invoice.jpg" width="240" alt="Tax Invoice" /> |

## Features
- **Barcode Scanning:** CameraX + ML Kit offline scan, beep sound, duplicate-scan cooldown, and manual/USB barcode input
- **Shop Details:** Mandatory Business/Shop Name & Mobile Number; optional Address & Website printed when filled
- **Billing & GST:** Cart with quantity controls, GST toggle, discount (₹), and payment modes (`Cash`, `UPI`, `Card`)
- **Tax Invoice:** Formatted invoice preview and Print/PDF export via Android `PrintManager`
- **Inventory & History:** Product CRUD with preloaded samples, daily sales stats, and bill history (`SharedPreferences`)
- **Branding:** Adaptive homescreen icon, animated splash screen, and Forest Green theme (`#051F20`, `#0B2B26`, `#163832`, `#235347`, `#8EB69B`, `#DAF1DE`)

## Build & Run
1. Open this folder in Android Studio.
2. Run Gradle sync (`compileSdk 36`, `minSdk 24`).
3. Build APK: **Build > Build APK(s)** or run `gradle assembleDebug`.

## Output APK
`app/build/outputs/apk/debug/app-debug.apk`
