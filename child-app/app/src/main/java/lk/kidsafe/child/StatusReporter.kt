package lk.kidsafe.child

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions

object StatusReporter {

    // Things we watch. If one is turned off, the parent gets an alert.
    private val watched = listOf(
        "location" to "Location permission was turned off",
        "gps" to "Location (GPS) was turned off on the phone",
        "usage" to "Usage access was turned off",
        "overlay" to "\"Display over other apps\" was turned off",
        "webFilter" to "The web filter was turned off",
        "notifications" to "KidSafe notifications were turned off"
    )

    // Sends battery, network and permission status. Called every minute.
    fun report(context: Context) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return

        // Battery
        val bm = context.getSystemService(BatteryManager::class.java)
        var battery = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        if (battery < 0 || battery > 100) battery = -1
        val charging = bm?.isCharging ?: false

        // Location switch (GPS)
        val lm = context.getSystemService(LocationManager::class.java)
        val gpsOn = lm != null && LocationManagerCompat.isLocationEnabled(lm)

        val status = hashMapOf<String, Any>(
            "battery" to battery,
            "charging" to charging,
            "network" to networkType(context),
            "location" to hasLocationPermission(context),
            "gps" to gpsOn,
            "usage" to UsageHelper.hasPermission(context),
            "overlay" to Settings.canDrawOverlays(context),
            "webFilter" to WebFilterService.running,
            "notifications" to NotificationManagerCompat.from(context).areNotificationsEnabled(),
            "time" to System.currentTimeMillis()
        )

        FirebaseFirestore.getInstance()
            .collection("devices").document(DeviceId.get(context))
            .set(hashMapOf("childUid" to uid, "status" to status), SetOptions.merge())

        checkForAlerts(context, status, battery, charging)
    }

    // Compares with the last check and sends alerts when something is turned off
    private fun checkForAlerts(context: Context, status: Map<String, Any>, battery: Int, charging: Boolean) {
        val prefs = context.getSharedPreferences("kidsafe_status", Context.MODE_PRIVATE)
        val editor = prefs.edit()

        for ((key, message) in watched) {
            val isOn = status[key] as Boolean
            val wasOn = prefs.getBoolean(key, isOn)

            if (isOn) {
                editor.putBoolean(key, true)
                editor.putInt(key + "_off", 0)
            } else if (wasOn) {
                // Must be off for 2 checks in a row (avoids false alerts when the app restarts)
                val count = prefs.getInt(key + "_off", 0) + 1
                if (count >= 2) {
                    sendAlert(context, "tamper", message)
                    editor.putBoolean(key, false)
                    editor.putInt(key + "_off", 0)
                } else {
                    editor.putInt(key + "_off", count)
                }
            }
        }

        // Low battery: warn once, then again only after it was charged
        val warned = prefs.getBoolean("battery_warned", false)
        if (battery in 0..15 && !charging && !warned) {
            sendAlert(context, "battery", "Battery is low ($battery%)")
            editor.putBoolean("battery_warned", true)
        }
        if (battery > 20 || charging) editor.putBoolean("battery_warned", false)

        editor.apply()
    }

    // Saves an alert that the parent app shows in its alerts list
    fun sendAlert(context: Context, type: String, message: String, extra: Map<String, Any> = emptyMap()) {
        val data = HashMap<String, Any>()
        data["type"] = type
        data["message"] = message
        data["time"] = System.currentTimeMillis()
        data.putAll(extra)

        FirebaseFirestore.getInstance()
            .collection("devices").document(DeviceId.get(context))
            .collection("alerts").add(data)
    }

    @Suppress("DEPRECATION")
    private fun networkType(context: Context): String {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return "unknown"
        var type = "offline"
        for (network in cm.allNetworks) {
            val caps = cm.getNetworkCapabilities(network) ?: continue
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return "wifi"
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) type = "mobile"
        }
        return type
    }

    private fun hasLocationPermission(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION)
        return fine == PackageManager.PERMISSION_GRANTED || coarse == PackageManager.PERMISSION_GRANTED
    }
}