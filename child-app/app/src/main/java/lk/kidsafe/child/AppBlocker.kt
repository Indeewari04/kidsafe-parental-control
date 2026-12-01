package lk.kidsafe.child

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions

object AppBlocker {

    // A rule for one app: fully blocked, or a daily limit in minutes (0 = no limit)
    data class Rule(val blocked: Boolean, val limitMinutes: Long)

    @Volatile private var rules: Map<String, Rule> = emptyMap()
    private var listener: ListenerRegistration? = null
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var appContext: Context

    private var lastCheck = 0L
    private var currentApp: String? = null
    private var usageCache: Map<String, Long> = emptyMap()
    private var usageCacheTime = 0L
    private var lastBlockTime = 0L

    fun start(context: Context) {
        appContext = context.applicationContext
        stop()

        uploadInstalledApps()

        // Listen for rules set by the parent on the dashboard
        val deviceId = DeviceId.get(appContext)
        listener = FirebaseFirestore.getInstance()
            .collection("devices").document(deviceId)
            .addSnapshotListener { snap, _ ->
                val raw = snap?.get("rules") as? Map<*, *> ?: return@addSnapshotListener
                val parsed = HashMap<String, Rule>()
                for ((key, value) in raw) {
                    val map = value as? Map<*, *> ?: continue
                    val blocked = map["blocked"] as? Boolean ?: false
                    val limit = (map["limitMinutes"] as? Number)?.toLong() ?: 0L
                    parsed[key.toString()] = Rule(blocked, limit)
                }
                rules = parsed
            }

        lastCheck = System.currentTimeMillis() - 60_000L
        handler.post(checkTask)
    }

    fun stop() {
        listener?.remove()
        listener = null
        handler.removeCallbacks(checkTask)
    }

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
        if (app == appContext.packageName) return
        val rule = rules[app] ?: return

        var reason: String? = null
        if (rule.blocked) {
            reason = "This app has been blocked by your parent."
        } else if (rule.limitMinutes > 0) {
            // Refresh today's usage every 30 seconds
            if (now - usageCacheTime > 30_000L) {
                usageCache = UsageHelper.getTodayUsage(appContext)
                usageCacheTime = now
            }
            val usedMinutes = (usageCache[app] ?: 0L) / 60_000L
            if (usedMinutes >= rule.limitMinutes) {
                reason = "Your daily time limit of ${rule.limitMinutes} minutes for this app is over."
            }
        }

        if (reason != null && now - lastBlockTime > 3000L) {
            lastBlockTime = now
            showBlockScreen(app, reason)
        }
    }

    private fun showBlockScreen(pkg: String, reason: String) {
        val intent = Intent(appContext, BlockActivity::class.java)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        intent.putExtra("appName", appName(appContext.packageManager, pkg))
        intent.putExtra("reason", reason)
        appContext.startActivity(intent)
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