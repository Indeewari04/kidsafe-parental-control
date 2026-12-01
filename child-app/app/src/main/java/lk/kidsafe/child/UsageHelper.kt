package lk.kidsafe.child

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import android.os.Process
import com.google.firebase.firestore.FirebaseFirestore
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object UsageHelper {

    // Checks if the user turned on "Usage access" for this app
    fun hasPermission(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    // Calculates how long each app was on screen today (in milliseconds)
    @Suppress("DEPRECATION")
    fun getTodayUsage(context: Context): Map<String, Long> {
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager

        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val start = cal.timeInMillis
        val end = System.currentTimeMillis()

        val events = usm.queryEvents(start, end)
        val event = UsageEvents.Event()
        val openSince = HashMap<String, Long>()
        val totals = HashMap<String, Long>()

        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val pkg = event.packageName
            when (event.eventType) {
                UsageEvents.Event.MOVE_TO_FOREGROUND -> {
                    if (!openSince.containsKey(pkg)) openSince[pkg] = event.timeStamp
                }
                UsageEvents.Event.MOVE_TO_BACKGROUND -> {
                    val startTime = openSince.remove(pkg)
                    if (startTime != null) {
                        totals[pkg] = (totals[pkg] ?: 0L) + (event.timeStamp - startTime)
                    }
                }
            }
        }

        // Apps that are still open right now
        for ((pkg, startTime) in openSince) {
            totals[pkg] = (totals[pkg] ?: 0L) + (end - startTime)
        }
        return totals
    }

    // Sends today's screen time to Firebase
    fun upload(context: Context) {
        if (!hasPermission(context)) return
        val pm = context.packageManager

        val apps = getTodayUsage(context)
            .filter { (pkg, ms) ->
                pkg != context.packageName &&
                        ms >= 60_000L &&
                        pm.getLaunchIntentForPackage(pkg) != null
            }
            .map { (pkg, ms) ->
                val name = try {
                    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                } catch (e: Exception) {
                    pkg
                }
                hashMapOf("name" to name, "package" to pkg, "minutes" to ms / 60_000L)
            }
            .sortedByDescending { it["minutes"] as Long }

        val total = apps.sumOf { it["minutes"] as Long }
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

        val data = hashMapOf(
            "date" to today,
            "totalMinutes" to total,
            "apps" to apps,
            "updatedAt" to System.currentTimeMillis()
        )

        FirebaseFirestore.getInstance()
            .collection("devices").document(DeviceId.get(context))
            .collection("usage").document(today)
            .set(data)
    }
}