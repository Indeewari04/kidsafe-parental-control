package lk.kidsafe.child

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.provider.Telephony
import android.telecom.TelecomManager
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object AppBlocker {

    // A rule for one app: fully blocked, or a daily limit in minutes (0 = no limit)
    data class Rule(val blocked: Boolean, val limitMinutes: Long)

    // Bedtime or study time. start and end are minutes after midnight, days: 0 = Sunday ... 6 = Saturday
    data class Schedule(val enabled: Boolean, val start: Int, val end: Int, val days: Set<Int>)

    // Extra minutes the parent gave for one app on one day
    data class Extra(val date: String, val minutes: Long)

    @Volatile private var rules: Map<String, Rule> = emptyMap()
    @Volatile private var schedules: Map<String, Schedule> = emptyMap()   // "bedtime", "study"
    @Volatile private var allowedApps: Set<String> = emptySet()           // chosen by the parent
    @Volatile private var extraTime: Map<String, Extra> = emptyMap()

    // Apps that always work: home screen, phone calls, messages, settings
    private var essentialApps: Set<String> = emptySet()

    private var listener: ListenerRegistration? = null
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var appContext: Context

    private var lastCheck = 0L
    private var currentApp: String? = null
    private var usageCache: Map<String, Long> = emptyMap()
    private var usageCacheTime = 0L
    private var lastBlockTime = 0L

    fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    fun start(context: Context) {
        appContext = context.applicationContext
        stop()

        essentialApps = findEssentialApps()
        uploadInstalledApps()

        // Listen for rules, schedules and extra time set by the parent
        val deviceId = DeviceId.get(appContext)
        listener = FirebaseFirestore.getInstance()
            .collection("devices").document(deviceId)
            .addSnapshotListener { snap, _ ->
                if (snap == null || !snap.exists()) return@addSnapshotListener
                rules = parseRules(snap.get("rules"))
                schedules = parseSchedules(snap.get("schedules"))
                allowedApps = (snap.get("allowedApps") as? List<*>)?.mapNotNull { it as? String }?.toSet() ?: emptySet()
                extraTime = parseExtra(snap.get("extraTime"))
            }

        lastCheck = System.currentTimeMillis() - 60_000L
        handler.post(checkTask)
    }

    fun stop() {
        listener?.remove()
        listener = null
        handler.removeCallbacks(checkTask)
    }

    // ---------- Reading the parent's settings ----------

    private fun parseRules(raw: Any?): Map<String, Rule> {
        val map = raw as? Map<*, *> ?: return emptyMap()
        val parsed = HashMap<String, Rule>()
        for ((key, value) in map) {
            val m = value as? Map<*, *> ?: continue
            val blocked = m["blocked"] as? Boolean ?: false
            val limit = (m["limitMinutes"] as? Number)?.toLong() ?: 0L
            parsed[key.toString()] = Rule(blocked, limit)
        }
        return parsed
    }

    private fun parseSchedules(raw: Any?): Map<String, Schedule> {
        val map = raw as? Map<*, *> ?: return emptyMap()
        val parsed = HashMap<String, Schedule>()
        for ((key, value) in map) {
            val m = value as? Map<*, *> ?: continue
            val start = toMinutes(m["start"] as? String) ?: continue
            val end = toMinutes(m["end"] as? String) ?: continue
            val days = (m["days"] as? List<*>)?.mapNotNull { (it as? Number)?.toInt() }?.toSet() ?: emptySet()
            parsed[key.toString()] = Schedule(m["enabled"] as? Boolean ?: false, start, end, days)
        }
        return parsed
    }

    private fun parseExtra(raw: Any?): Map<String, Extra> {
        val map = raw as? Map<*, *> ?: return emptyMap()
        val parsed = HashMap<String, Extra>()
        for ((key, value) in map) {
            val m = value as? Map<*, *> ?: continue
            val date = m["date"] as? String ?: continue
            val minutes = (m["minutes"] as? Number)?.toLong() ?: 0L
            parsed[key.toString()] = Extra(date, minutes)
        }
        return parsed
    }

    // "21:30" -> 1290
    private fun toMinutes(text: String?): Int? {
        val parts = text?.split(":") ?: return null
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        return h * 60 + m
    }

    // 1290 -> "9:30 PM"
    private fun timeText(minutes: Int): String {
        val h = minutes / 60
        val m = minutes % 60
        val h12 = if (h % 12 == 0) 12 else h % 12
        return String.format(Locale.US, "%d:%02d %s", h12, m, if (h < 12) "AM" else "PM")
    }

    // Returns "bedtime" or "study" if one is running now
    private fun activeSchedule(): Pair<String, Schedule>? {
        val cal = Calendar.getInstance()
        val now = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val today = cal.get(Calendar.DAY_OF_WEEK) - 1          // 0 = Sunday
        val yesterday = (today + 6) % 7

        // Bedtime is checked first
        for (type in listOf("bedtime", "study")) {
            val s = schedules[type] ?: continue
            if (!s.enabled || s.start == s.end) continue
            val active = if (s.start < s.end) {
                today in s.days && now >= s.start && now < s.end
            } else {
                // Overnight, for example 21:00 - 06:00
                (today in s.days && now >= s.start) || (yesterday in s.days && now < s.end)
            }
            if (active) return Pair(type, s)
        }
        return null
    }

    // Extra minutes for this app today
    private fun extraToday(pkg: String): Long {
        val e = extraTime[pkg] ?: return 0L
        return if (e.date == today()) e.minutes else 0L
    }

    // ---------- Checking the open app ----------

    // Checks the open app every 1.5 seconds
    private val checkTask = object : Runnable {
        override fun run() {
            try {
                check()
            } catch (e: Exception) {
                // ignore and try again next time
            }
            handler.postDelayed(this, 1500L)
        }
    }

    @Suppress("DEPRECATION")
    private fun check() {
        if (!UsageHelper.hasPermission(appContext)) return

        // Find which app is open right now
        val usm = appContext.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val events = usm.queryEvents(lastCheck, now)
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                currentApp = event.packageName
            }
        }
        lastCheck = now

        val app = currentApp ?: return
        if (app == appContext.packageName || app in essentialApps) return

        var kind: String? = null
        var reason = ""

        // 1. Bedtime or study time: every app is locked except the allowed ones
        val schedule = activeSchedule()
        if (schedule != null && app !in allowedApps) {
            val (type, s) = schedule
            kind = type
            reason = if (type == "bedtime") {
                "It's bedtime. Your apps will open again at ${timeText(s.end)}."
            } else {
                "It's study time. Your apps will open again at ${timeText(s.end)}."
            }
        } else {
            // 2. Rules for this app
            val rule = rules[app]
            if (rule != null && rule.blocked) {
                kind = "blocked"
                reason = "This app has been blocked by your parent."
            } else if (rule != null && rule.limitMinutes > 0) {
                // Refresh today's usage every 30 seconds
                if (now - usageCacheTime > 30_000L) {
                    usageCache = UsageHelper.getTodayUsage(appContext)
                    usageCacheTime = now
                }
                val usedMinutes = (usageCache[app] ?: 0L) / 60_000L
                val allowed = rule.limitMinutes + extraToday(app)
                if (usedMinutes >= allowed) {
                    kind = "limit"
                    reason = "Your daily time limit of $allowed minutes for this app is over."
                }
            }
        }

        if (kind != null && now - lastBlockTime > 3000L) {
            lastBlockTime = now
            showBlockScreen(app, kind, reason)
        }
    }

    private fun showBlockScreen(pkg: String, kind: String, reason: String) {
        val intent = Intent(appContext, BlockActivity::class.java)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        intent.putExtra("appName", appName(appContext.packageManager, pkg))
        intent.putExtra("package", pkg)
        intent.putExtra("kind", kind)
        intent.putExtra("reason", reason)
        appContext.startActivity(intent)
    }

    // Home screen, phone, messages and settings are never blocked
    private fun findEssentialApps(): Set<String> {
        val set = HashSet<String>()
        set.add("com.android.systemui")
        set.add("com.android.settings")
        set.add("com.android.permissioncontroller")
        set.add("com.google.android.permissioncontroller")

        val pm = appContext.packageManager
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        pm.queryIntentActivities(home, 0).forEach { set.add(it.activityInfo.packageName) }

        try {
            val telecom = appContext.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            telecom.defaultDialerPackage?.let { set.add(it) }
        } catch (e: Exception) { }
        try {
            Telephony.Sms.getDefaultSmsPackage(appContext)?.let { set.add(it) }
        } catch (e: Exception) { }
        return set
    }

    // Sends the list of installed apps so the parent can choose from them
    private fun uploadInstalledApps() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val pm = appContext.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

        val apps = pm.queryIntentActivities(launcherIntent, 0)
            .map { it.activityInfo.packageName }
            .distinct()
            .filter { it != appContext.packageName }
            .map { pkg -> hashMapOf("package" to pkg, "name" to appName(pm, pkg)) }
            .sortedBy { (it["name"] as String).lowercase() }

        FirebaseFirestore.getInstance()
            .collection("devices").document(DeviceId.get(appContext))
            .set(hashMapOf("childUid" to uid, "installedApps" to apps), SetOptions.merge())
    }

    private fun appName(pm: PackageManager, pkg: String): String {
        return try {
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        } catch (e: Exception) {
            pkg
        }
    }
}