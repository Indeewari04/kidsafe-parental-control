package lk.kidsafe.child

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions

class LocationService : Service() {

    private val locationClient by lazy {
        LocationServices.getFusedLocationProviderClient(this)
    }

    private val handler = Handler(Looper.getMainLooper())
    private var started = false

    // The last location saved in the history
    private var lastSaved: android.location.Location? = null

    // Sends screen time every 1 minute (for testing)
    private val usageTask = object : Runnable {
        override fun run() {
            Thread { UsageHelper.upload(this@LocationService); StatusReporter.report(this@LocationService) }.start()
            handler.postDelayed(this, 60_000L)
        }
    }

    // Runs every time a new location is received
    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val location = result.lastLocation ?: return
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
            val deviceId = DeviceId.get(this@LocationService)

            val data = hashMapOf(
                "lat" to location.latitude,
                "lng" to location.longitude,
                "accuracy" to location.accuracy,
                "time" to System.currentTimeMillis()
            )

            val db = FirebaseFirestore.getInstance()
            val deviceDoc = db.collection("devices").document(deviceId)

            // Save latest location (for the map)
            deviceDoc.set(
                hashMapOf("childUid" to uid, "lastLocation" to data),
                SetOptions.merge()
            )
            // Save location history only when the child moved 25 m or 5 minutes passed.
            // This keeps the database small but still draws a good path.
            val prev = lastSaved
            val moved = prev == null || location.distanceTo(prev) >= 25f
            val longTime = prev == null || location.time - prev.time >= 5 * 60_000L
            if (location.accuracy <= 100f && (moved || longTime)) {
                deviceDoc.collection("locations").add(data)
                lastSaved = location
            }

            // Arrived at or left a safe zone?
            SafeZones.check(this@LocationService, location)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startAsForeground()
        if (!started) {
            started = true
            signInAndStart()
        }
        return START_STICKY
    }

    // Step 1: sign in to Firebase (no email needed for the child)
    private fun signInAndStart() {
        val auth = FirebaseAuth.getInstance()
        if (auth.currentUser != null) {
            registerAndStart()
            return
        }
        auth.signInAnonymously()
            .addOnSuccessListener { registerAndStart() }
            .addOnFailureListener {
                // No internet? Try again in 30 seconds
                handler.postDelayed({ signInAndStart() }, 30_000L)
            }
    }

    // Step 2: save this phone's account ID in its device document
    private fun registerAndStart() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        FirebaseFirestore.getInstance()
            .collection("devices").document(DeviceId.get(this))
            .set(hashMapOf("childUid" to uid), SetOptions.merge())
            .addOnCompleteListener { startTracking() }
    }

    // Step 3: start location, screen time, app blocking and safe zones
    private fun startTracking() {
        // Get location every 1 minute (for testing)
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 60_000L)
            .setMinUpdateIntervalMillis(30_000L)
            .build()

        try {
            locationClient.requestLocationUpdates(request, callback, Looper.getMainLooper())
        } catch (e: SecurityException) {
            stopSelf()
            return
        }

        handler.removeCallbacks(usageTask)
        handler.post(usageTask)

        AppBlocker.start(this)
        SafeZones.start(this)
    }

    // Shows a permanent notification so the child knows tracking is on
    private fun startAsForeground() {
        val channelId = "kidsafe_location"
        val channel = NotificationChannel(
            channelId, "Location sharing", NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)

        val notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("KidSafe is active")
            .setContentText("Your location and screen time are shared with your parent")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } else {
            startForeground(1, notification)
        }
    }

    override fun onDestroy() {
        AppBlocker.stop()
        SafeZones.stop()
        handler.removeCallbacksAndMessages(null)
        locationClient.removeLocationUpdates(callback)
        super.onDestroy()
    }
}

// Creates a unique 6-letter code for this phone and remembers it
object DeviceId {
    fun get(context: Context): String {
        val prefs = context.getSharedPreferences("kidsafe", Context.MODE_PRIVATE)
        var id = prefs.getString("device_id", null)
        if (id == null) {
            val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
            id = (1..6).map { chars.random() }.joinToString("")
            prefs.edit().putString("device_id", id).apply()
        }
        return id
    }
}