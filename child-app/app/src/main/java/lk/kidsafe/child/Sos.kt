package lk.kidsafe.child

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions

object Sos {

    // Gets the location right now and sends an SOS to the parent
    @SuppressLint("MissingPermission")
    fun send(context: Context, onDone: (Boolean) -> Unit) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (uid == null) {
            onDone(false)
            return
        }

        var finished = false

        fun save(lat: Double?, lng: Double?, accuracy: Float?) {
            if (finished) return
            finished = true

            val now = System.currentTimeMillis()
            val sos = hashMapOf<String, Any?>("active" to true, "time" to now, "lat" to lat, "lng" to lng)
            val data = hashMapOf<String, Any?>("childUid" to uid, "sos" to sos)
            if (lat != null && lng != null) {
                data["lastLocation"] = hashMapOf(
                    "lat" to lat, "lng" to lng, "accuracy" to (accuracy ?: 50f), "time" to now
                )
            }

            FirebaseFirestore.getInstance()
                .collection("devices").document(DeviceId.get(context))
                .set(data, SetOptions.merge())

            val extra = HashMap<String, Any>()
            if (lat != null && lng != null) {
                extra["lat"] = lat
                extra["lng"] = lng
            }
            StatusReporter.sendAlert(context, "sos", "SOS! Your child pressed the emergency button", extra)
            onDone(true)
        }

        try {
            LocationServices.getFusedLocationProviderClient(context)
                .getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
                .addOnSuccessListener { loc -> save(loc?.latitude, loc?.longitude, loc?.accuracy) }
                .addOnFailureListener { save(null, null, null) }
        } catch (e: SecurityException) {
            save(null, null, null)
        }

        // If GPS takes too long, send the SOS anyway after 10 seconds
        Handler(Looper.getMainLooper()).postDelayed({ save(null, null, null) }, 10_000L)
    }

    // The child says they are safe again
    fun cancel(context: Context) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val sos = hashMapOf("active" to false, "time" to System.currentTimeMillis())

        FirebaseFirestore.getInstance()
            .collection("devices").document(DeviceId.get(context))
            .set(hashMapOf("childUid" to uid, "sos" to sos), SetOptions.merge())

        StatusReporter.sendAlert(context, "safe", "Your child says they are safe now")
    }
}