# ScanPay

Offline-first Android barcode billing & POS app with Firebase cloud sync, dynamic-amount UPI QR payments, GST invoicing, and real-time inventory control.

**Latest Release:** [Download ScanPay v1.2.0 APK](https://github.com/tejasdhakate/ScanPay/releases/download/v1.2.0/ScanPay-v1.2.0.apk)

## Screenshots

| Live Splash Screen | Live Shop Profile & QR | Billing POS | Tax Invoice |
| :---: | :---: | :---: | :---: |
| <img src="screenshots/live_splash.png" width="200" alt="ScanPay Live Splash" /> | <img src="screenshots/live_home.png" width="200" alt="ScanPay Shop Profile & QR" /> | <img src="screenshots/billing.jpg" width="200" alt="ScanPay Billing POS" /> | <img src="screenshots/invoice.jpg" width="200" alt="ScanPay Tax Invoice" /> |

## Features
- **Firebase Auth & Google Sign-In:** Secure Shop Owner login via Email/Password or full-color **Continue with Google**
- **Cloud Firestore Auto-Sync:** Automatic cloud backup & restore for Shop Profile, Products, Bills, and UPI payment URI
- **Fast Barcode Scanning:** Offline CameraX + ML Kit scanner with HD `1280×720` analysis, tap-to-focus, instant product matching, anti-duplicate lock, beep sound, and manual/USB input
- **Dynamic-Amount UPI QR:** Upload any PhonePe, GPay, Paytm, BharatPe, or BHIM QR — automatically cropped, centered, and regenerated with the **exact cart total** pre-filled
- **Card, UPI & Cash Flows:** `UPI` / `Card` show payment dialog with `WAITING FOR PAYMENT` → **Payment Done** → realistic **Thermal Printer slide-out receipt animation**; `Cash` creates a `PENDING` bill with one-tap **Mark Paid**
- **Shop Profile & Tax Invoice:** Mandatory Shop Name & Mobile Number; optional Address & Website printed automatically on a clean printable/PDF Tax Invoice
- **Inventory & Low-Stock Alerts:** Product CRUD with stock enforcement (prevents exceeding available stock) plus `LOW` (≤5) and `OUT OF STOCK` visual alerts
- **Reports & Backup:** Daily sales stats, `PAID`/`PENDING` transaction badges, one-tap **CSV / Excel Sales & GST Report** export, and **JSON Backup**
- **Modern Design:** Animated splash screen with sweeping laser beam, adaptive homescreen icon, custom vector icons, and Forest Green palette (`#051F20`, `#0B2B26`, `#163832`, `#235347`, `#8EB69B`, `#DAF1DE`)
