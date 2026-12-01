# 🛡️ KidSafe – Parental Control System

KidSafe helps parents keep children under 18 safe on their Android phones.
It has two parts: an **Android app** that runs on the child's phone, and a
**web dashboard** where parents can see activity and set limits.

> **Transparency first:** KidSafe is not hidden. The child always sees a
> notification and a clear message explaining what is shared with their parent.

---

## ✨ Features

| Feature | Description |
|---|---|
| 📍 **Live location** | The child's location is shown on a map and updates automatically. |
| 📊 **Screen time** | Daily usage of each app, shown as a chart. |
| ⛔ **App blocking & time limits** | Parents can block an app or set a daily limit in minutes. |
| 🌐 **Web filter** | Blocks adult and harmful websites (Cloudflare for Families) and any website the parent chooses. |
| 🔐 **Secure login** | Parents log in with email and password. Each parent can only see their own children. |
| 👨‍👧 **Multiple children** | One parent can link and switch between several children's phones. |
| 🌙 **Modern dark UI** | Responsive dashboard that also works on phones. |

---

## 🏗️ System architecture

```mermaid
flowchart LR
    A["📱 Child's phone<br/>(KidSafe Child app)"] -- "location, screen time,<br/>installed apps, filter status" --> B[("☁️ Firebase<br/>Firestore + Auth")]
    B -- "app rules,<br/>blocked websites" --> A
    C["💻 Parent dashboard<br/>(web)"] -- "reads data,<br/>saves rules" --> B
    B -- "live updates" --> C
```

---

## 🛠️ Technologies

**Child app (Android)**
- Kotlin
- Fused Location Provider (GPS location)
- UsageStatsManager (screen time and open app detection)
- Foreground Service (runs in the background)
- VpnService (local DNS-based web filter)
- Firebase Auth (anonymous) and Cloud Firestore

**Parent dashboard (Web)**
- HTML, CSS, JavaScript
- Firebase Auth (email and password) and Cloud Firestore
- Leaflet and OpenStreetMap (map)
- Chart.js (screen time chart)

---

## 📁 Project structure

```
kidsafe-parental-control/
├── child-app/          Android Studio project (Kotlin)
│   └── app/src/main/java/lk/kidsafe/child/
│       ├── MainActivity.kt       Main screen (status and device code)
│       ├── LocationService.kt    Background service: location + screen time
│       ├── UsageHelper.kt        Calculates daily app usage
│       ├── AppBlocker.kt         Detects the open app and applies parent rules
│       ├── BlockActivity.kt      "Time's up" screen
│       ├── WebFilterService.kt   Local VPN that filters websites by DNS
│       └── Ui.kt                 Colours and design helpers
├── dashboard/          Parent web dashboard
│   ├── index.html
│   └── firebase-config.js
├── firestore.rules     Firestore security rules
└── README.md
```

---

## 🗄️ Database structure (Cloud Firestore)

```
devices/{deviceCode}
    childUid           ID of the child's phone (anonymous login)
    parentUid          ID of the linked parent
    childName          Child's name given by the parent
    lastLocation       { lat, lng, accuracy, time }
    installedApps      [ { name, package } ]
    rules              { "<package>": { blocked, limitMinutes } }
    webRules           { blockAdult, blockedSites: [] }
    webFilterActive    true / false

    locations/{autoId}     Location history
    usage/{yyyy-MM-dd}     Daily screen time per app
```

---

## 🔐 Security

Security is enforced with **Firestore Security Rules** (see `firestore.rules`):

- Only signed-in users can read or write anything.
- The **child's phone** can write its own data (location, screen time, apps),
  but **cannot change** the parent's rules, so a child cannot remove a block.
- A phone can be linked to **only one parent**. Knowing the code is not enough
  to take over a phone that is already linked.
- A **parent** can only see and control the children linked to their account.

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
4. Allow the permissions: location, usage access, display over other apps, and VPN.

### 3. Parent dashboard
1. In Firebase, add a Web app and copy its config into `dashboard/firebase-config.js`.
2. Open `dashboard/index.html` with a local server (for example the VS Code **Live Server** extension).
3. Create a parent account and link the child's phone using the code shown in the app.

---

## 🧪 Tests performed

| Test | Expected result | Result |
|---|---|---|
| Location updates on the map | Marker moves within 1 minute | ✅ Pass |
| Screen time chart | Apps used more than 1 minute appear | ✅ Pass |
| Block an app from the dashboard | Block screen appears on the phone in about 2 seconds | ✅ Pass |
| Daily time limit | App is blocked after the limit | ✅ Pass |
| Block a website | Website cannot be opened on the phone | ✅ Pass |
| Child turns off the web filter | Dashboard shows "OFF" | ✅ Pass |
| Dashboard without login | Only the login page is shown | ✅ Pass |
| Second parent tries to link an already linked phone | Linking is refused | ✅ Pass |
| Second parent tries to see another parent's child | No data is shown | ✅ Pass |

---

## 🔮 Future work

- 🆘 SOS button for the child
- 🌙 Bedtime and study-time schedules
- 📍 Safe zones (geofencing) with alerts
- ⏳ "Ask for more time" requests
- 🗺️ Location history on the map
- 📈 Weekly screen time reports
- 🔋 Battery level and phone status
- 🔔 Push notifications to the parent's phone

---

## 👩‍💻 Author

**Indeewari Thennakoon**  
