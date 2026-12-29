# ScanPay

Offline-first Android barcode billing & POS app with Firebase Auth (Email + Google Sign-In), Cloud Firestore sync, dynamic-amount UPI QR payments, GST invoicing, and inventory management.

**Latest Release:** [Download ScanPay v1.2.0 APK](https://github.com/tejasdhakate/ScanPay/releases/download/v1.2.0/ScanPay-v1.2.0.apk)

## Screenshots (5 Pages)

| 1. Splash Screen | 2. Billing POS | 3. Shop Profile & QR | 4. UPI Payment | 5. Tax Invoice |
| :---: | :---: | :---: | :---: | :---: |
| <img src="screenshots/01_splash.png" width="165" alt="Splash Screen" /> | <img src="screenshots/02_billing.jpg" width="165" alt="Billing POS" /> | <img src="screenshots/03_profile_qr.png" width="165" alt="Shop Profile & QR" /> | <img src="screenshots/05_upi_payment.jpg" width="165" alt="UPI Payment" /> | <img src="screenshots/04_invoice.jpg" width="165" alt="Tax Invoice" /> |

## What's New (v1.2.0 Update)
- **Firebase Auth & Google Sign-In:** Secure Shop Owner login with Email/Password and full-color **Continue with Google** (with official Google `G` logo); guest skip button removed
- **Cloud Firestore Auto-Sync:** Automatic backup & restore of Shop Profile, Products, Bills, Next Bill #, and UPI URI (`google-services.json` safely gitignored)
- **Dynamic-Amount UPI QR:** Auto-crops any uploaded QR (PhonePe, GPay, Paytm, BharatPe, BHIM) via ML Kit and generates a real ZXing QR pre-filled with the **exact cart total**
- **Thermal Printer Animation:** Slide-out thermal receipt animation for UPI/Card payments after tapping **Payment Done**
- **Payment Status Flow:** Clear `PAID` / `PENDING` badges in Bills tab; Cash bills start `PENDING` with one-tap **Mark Paid**
- **Scanner Accuracy Upgrades:** HD `1280×720` analysis, tap-to-focus, instant match for saved products, and anti-duplicate lock (2.5s out-of-frame + 2.8s cooldown)
- **Low-Stock Alerts & Reports:** `LOW` (≤5) / `OUT OF STOCK` badges, one-tap **CSV / Excel Sales & GST Report**, and **JSON Backup**
- **UI Polish:** Animated splash screen with sweeping laser beam, modern vector icons, and adaptive homescreen icon

## Core Features
- Offline barcode scanning (CameraX + ML Kit) + manual/USB barcode input
- Mandatory Shop Name & Mobile Number; optional Address & Website printed automatically on bills
- Stock limit enforcement during scan, quick-tap, `+` qty, and checkout
- GST toggle, flat discount (₹), and payment modes (`Cash`, `UPI`, `Card`)
- Printable/PDF Tax Invoice via Android `PrintManager`
- Forest Green palette (`#051F20`, `#0B2B26`, `#163832`, `#235347`, `#8EB69B`, `#DAF1DE`)
