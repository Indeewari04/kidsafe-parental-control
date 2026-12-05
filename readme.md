# 🛡️ KidSafe – Parental Control System

KidSafe helps parents keep children under 18 safe on their Android phones.
It has two parts: an **Android app** that runs on the child's phone, and a
**parent app** (an installable web app) where parents can see activity, set limits
and get alerts.

> **Transparency first:** KidSafe is not hidden. The child always sees a
> notification and a clear message explaining what is shared with their parent.

🔗 **Parent app:** https://kid-safe-8581f.web.app

---

## ✨ Features

### Monitoring
| Feature | Description |
|---|---|
| 📍 **Live location** | The child's location is shown on a map and updates automatically. |
| 🗺️ **Location history** | The path the child travelled today or yesterday, with the total distance. |
| 📊 **Screen time** | Daily usage of each app and a 7-day chart with the weekly average. |
| 🔋 **Phone status** | Battery level, charging, Wi-Fi or mobile data, and which permissions are on. |

### Controls
| Feature | Description |
|---|---|
| ⛔ **App blocking & time limits** | Parents can block an app or set a daily limit with a time dial. |
| 🌙 **Bedtime & study time** | All apps are locked during set hours and days, except apps the parent allows. Calls and messages always work. |
| ⏰ **Ask for more time** | When a limit is reached, the child can ask for 15, 30 or 60 more minutes. The parent approves or denies it. |
| 🌐 **Web filter** | Blocks adult and harmful websites (Cloudflare for Families) and any website the parent chooses. |

### Safety & alerts
| Feature | Description |
|---|---|
| 🆘 **SOS button** | The child holds the button for 2 seconds. The parent's app shows a full-screen alarm with sound and the child's location. |
| 📍 **Safe zones** | Parents mark places like home and school on the map and get an alert when the child arrives or leaves. |
| ⚠️ **Tamper alerts** | The parent is told when location, usage access, the web filter or another setting is turned off on the child's phone. |
| 🔔 **Alerts & notifications** | All alerts in one list, with phone notifications for new ones. |

### Family
| Feature | Description |
|---|---|
| 👨‍👩‍👧 **Two parents** | A parent can invite another parent with a one-time code. Both see and control the same child. |
| 👨‍👧 **Multiple children** | One parent can link and switch between several children's phones. |
| 🖼️ **Profile photos** | Photos for parents and children, processed on the device (see below). |
| 📱 **Installable app** | The parent app can be installed on the home screen like a normal app (PWA). |

### 🖼️ Image processing pipeline
Profile photos are processed in the browser before they are saved, so a 4 MB phone
photo becomes about 20 KB:

1. **Validate** – checks the file type (JPG, PNG, WebP) and size (max 10 MB)
2. **Decode + auto-rotate** – reads the EXIF data so phone photos are the right way up
3. **Crop** – the parent drags and pinch-zooms the photo inside a circle
4. **Resize** – step-by-step halving to 256 px (profile) and 64 px (map pin) for a sharp result
5. **Compress** – WebP (or JPEG), lowering the quality until the photo is under 30 KB

---

## 🏗️ System architecture

```mermaid
flowchart LR
    A["📱 Child's phone<br/>(KidSafe Child app)"] -- "location, screen time, phone status,<br/>alerts, SOS, time requests" --> B[("☁️ Firebase<br/>Firestore + Auth")]
    B -- "app rules, schedules, safe zones,<br/>blocked websites, answers" --> A
    C["📲 Parent app<br/>(PWA on Firebase Hosting)"] -- "reads data,<br/>saves rules" --> B
    B -- "live updates<br/>and alerts" --> C
    D["📲 Second parent"] -- "joins with<br/>invite code" --> B
```

---

## 🛠️ Technologies

**Child app (Android)**
- Kotlin
- Fused Location Provider (GPS location and SOS location)
- UsageStatsManager (screen time and open app detection)
- Foreground Service (runs in the background)
- VpnService (local DNS-based web filter)
- BatteryManager and ConnectivityManager (phone status)
- Firebase Auth (anonymous) and Cloud Firestore

**Parent app (Web / PWA)**
- HTML, CSS, JavaScript (no framework)
- Firebase Auth (email and password), Cloud Firestore and Firebase Hosting
- Leaflet and OpenStreetMap (map, path and safe zones)
- Service worker and web app manifest (installable app)
- Canvas API (image processing), Web Audio API (SOS alarm), Notifications API

---

## 📁 Project structure

```
kidsafe-parental-control/
├── child-app/          Android Studio project (Kotlin)
│   └── app/src/main/java/lk/kidsafe/child/
│       ├── MainActivity.kt       Main screen: device code, SOS button, status
│       ├── LocationService.kt    Background service: location, history, screen time
│       ├── UsageHelper.kt        Calculates daily app usage
│       ├── AppBlocker.kt         Applies app rules, limits, bedtime and study time
│       ├── BlockActivity.kt      Block screen and "Ask for more time"
│       ├── Sos.kt                Sends and cancels SOS alerts
│       ├── StatusReporter.kt     Phone status, tamper and low battery alerts
│       ├── SafeZones.kt          Checks if the child arrives at or leaves a safe zone
│       ├── WebFilterService.kt   Local VPN that filters websites by DNS
│       └── Ui.kt                 Colours and design helpers
├── dashboard/          Parent app (PWA)
│   ├── index.html
│   ├── firebase-config.js
│   ├── manifest.json
│   ├── sw.js             Service worker
│   └── icon-*.png
├── firebase.json       Firebase Hosting settings
├── firestore.rules     Firestore security rules
└── README.md
```

---

## 🗄️ Database structure (Cloud Firestore)

```
devices/{deviceCode}
    childUid           ID of the child's phone (anonymous login)
    parentUid          ID of the parent who linked the phone
    parentUids         [ IDs of all parents who can see this child ]
    parentNames        { "<uid>": "name" }
    childName          Child's name given by the parent
    lastLocation       { lat, lng, accuracy, time }
    status             { battery, charging, network, location, gps, usage, ... }
    sos                { active, time, lat, lng }
    installedApps      [ { name, package } ]
    rules              { "<package>": { blocked, limitMinutes } }
    webRules           { blockAdult, blockedSites: [] }
    webFilterActive    true / false
    zones              [ { id, name, lat, lng, radius } ]
    schedules          { bedtime: {...}, study: { enabled, start, end, days } }
    allowedApps        [ packages that work during bedtime and study time ]
    extraTime          { "<package>": { date, minutes } }
    answers            { "<requestId>": { status, time } }
    invite             { code, expires }

    locations/{autoId}     Location history
    usage/{yyyy-MM-dd}     Daily screen time per app
    alerts/{autoId}        SOS, tamper, battery and safe zone alerts
    requests/{autoId}      "Ask for more time" requests

invites/{code}          One-time invite codes for a second parent
parents/{uid}           Parent's name and profile photo
childPhotos/{code}      Child's profile photo
```

---

## 🔐 Security

Security is enforced with **Firestore Security Rules** (see `firestore.rules`):

- Only signed-in users can read or write anything.
- The **child's phone** can write its own data (location, screen time, alerts),
  but **cannot change** the parent's rules, schedules, safe zones, extra time or
  parents, so a child cannot remove a block or approve their own request.
- Knowing the device code is not enough to take over a phone that is already linked.
- A **second parent** can only join with a valid invite code. The rules check that
  the code is correct and not expired, and the code can only be used **once**.
- A **parent** can only see and control the children linked to their account.
- Profile photos must be smaller than 100 KB, and the app only shows real image data.

---

## 🚀 Setup

### 1. Firebase
1. Create a Firebase project.
2. Enable **Authentication**: Email/Password and Anonymous.
3. Create a **Cloud Firestore** database.
4. Copy `firestore.rules` into **Firestore → Rules** and publish.

### 2. Child app
1. In Firebase, add an Android app with the package name `lk.kidsafe.child`.
2. Download `google-services.json` and put it in `child-app/app/`.
3. Open `child-app` in Android Studio and run it on an Android phone (Android 8.0 or newer).
4. Allow the permissions: location (all the time), usage access, display over other apps, notifications and VPN.
5. On some phones (for example Samsung), set battery usage to **Unrestricted** so the app keeps running.

### 3. Parent app
1. In Firebase, add a Web app and copy its config into `dashboard/firebase-config.js`.
2. Install the Firebase CLI: `npm install -g firebase-tools`, then `firebase login`.
3. Deploy: `firebase deploy --only hosting`.
4. Open the website on the parent's phone and choose **Install app** in Profile.
5. Create a parent account and link the child's phone using the code shown in the app.

---

## 🧪 Tests performed

| Test | Expected result | Result |
|---|---|---|
| Location updates on the map | Marker moves within 1 minute | ✅ Pass |
| Screen time chart | Apps used more than 1 minute appear | ✅ Pass |
| Block an app from the parent app | Block screen appears on the phone in about 2 seconds | ✅ Pass |
| Daily time limit | App is blocked after the limit | ✅ Pass |
| Block a website | Website cannot be opened on the phone | ✅ Pass |
| Child turns off the web filter | Parent app shows "OFF" | ✅ Pass |
| Parent app without login | Only the login page is shown | ✅ Pass |
| Another parent tries to link an already linked phone | Linking is refused | ✅ Pass |
| Another parent tries to see someone else's child | No data is shown | ✅ Pass |
| Child holds the SOS button | Full-screen alarm with sound on the parent's app | ✅ Pass |
| Parent taps "Mark as safe" | SOS is cleared on both phones | ✅ Pass |
| Child turns off location | "Setting turned off" alert after about 2 minutes | ✅ Pass |
| Phone status card | Battery, network and permissions are correct | ✅ Pass |
| Today's location history | Path and distance are shown on the map | ✅ Pass |
| Child leaves and returns to a safe zone | "Left" and "Arrived" alerts | ✅ Pass |
| Bedtime is active | Apps are locked, calls and allowed apps still work | ✅ Pass |
| Child asks for more time, parent approves | App opens again with the extra minutes | ✅ Pass |
| Second parent joins with an invite code | Both parents see the same child and alerts | ✅ Pass |
| Same invite code is used again | Joining is refused | ✅ Pass |
| Large phone photo as profile picture | Saved as about 20 KB, the right way up | ✅ Pass |

---

## ⚠️ Known limitations

- **Force stop:** On Android, a child can open **Settings → Apps → KidSafe → Force stop**.
  This stops tracking and blocking until the app is opened again. The parent can still
  notice it, because the location shows "Last seen …" and the phone status stops updating.
- **Uninstalling:** A child can also uninstall the app, because KidSafe runs as a normal app.
- **Notifications when closed:** Parent notifications work while the parent app is open
  or in the background. A notification when the app is fully closed needs server-side
  push messages.
- **Same phone:** If the parent app and the child app are on the same phone, bedtime
  can also lock the parent app. In real use they are on different phones.

---

## 🔮 Future work

- 🔒 **Device Owner / Device Admin mode** – stop the child from force stopping or
  uninstalling KidSafe, as professional parental control apps (for example Google
  Family Link) do. This needs the phone to be set up with a special provisioning step.
- 📴 **"Phone went offline" alert** – a server function that tells the parent when the
  child's phone stops sending data for a long time (for example after a force stop).
- 🔔 **Push notifications** with Firebase Cloud Messaging and Cloud Functions, so alerts
  arrive even when the parent app is closed.
- 📈 **Weekly reports** sent to the parent by email.
- 🧠 **Smart content filtering** that understands the content of a page, not only its domain.
- 🍎 **iPhone support** for the child app.
- 🌍 **Sinhala and Tamil** language options.

---

## 👩‍💻 Author

**Indeewari Thennakoon**