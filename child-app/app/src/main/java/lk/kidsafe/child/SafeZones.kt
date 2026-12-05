package lk.kidsafe.child

import android.content.Context
import android.location.Location
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration

// A place the parent marked on the map (home, school...)
data class Zone(
    val id: String,
    val name: String,
    val lat: Double,
    val lng: Double,
    val radius: Double
)

// Checks if the child arrives at or leaves a safe zone, and tells the parent
object SafeZones {

    // The child must be this many metres outside the circle before it counts as "left".
    // This stops false alerts when the GPS jumps a little near the edge.
    private const val EXIT_MARGIN = 50f

    // Locations less accurate than this are ignored
    private const val MAX_ACCURACY = 150f

    private var listener: ListenerRegistration? = null
    private var zones: List<Zone> = emptyList()
    private var childName = "Your child"

    // zone id -> how many readings in a row showed a change
    private val pending = mutableMapOf<String, Int>()

    // Listens to the zones the parent saves in the device document
    fun start(context: Context) {
        if (listener != null) return
        val code = DeviceId.get(context)

        listener = FirebaseFirestore.getInstance()
            .collection("devices").document(code)
            .addSnapshotListener { snap, _ ->
                if (snap == null || !snap.exists()) return@addSnapshotListener
                childName = snap.getString("childName") ?: "Your child"

                val list = snap.get("zones") as? List<*> ?: emptyList<Any>()
                zones = list.mapNotNull { item ->
                    val m = item as? Map<*, *> ?: return@mapNotNull null
                    val id = m["id"] as? String ?: return@mapNotNull null
                    val lat = (m["lat"] as? Number)?.toDouble() ?: return@mapNotNull null
                    val lng = (m["lng"] as? Number)?.toDouble() ?: return@mapNotNull null
                    Zone(
                        id = id,
                        name = m["name"] as? String ?: "Safe zone",
                        lat = lat,
                        lng = lng,
                        radius = (m["radius"] as? Number)?.toDouble() ?: 200.0
                    )
                }
            }
    }

    fun stop() {
        listener?.remove()
        listener = null
    }

    // Called for every new location
    fun check(context: Context, location: Location) {
        if (location.accuracy > MAX_ACCURACY) return

        val prefs = context.getSharedPreferences("kidsafe_zones", Context.MODE_PRIVATE)
        val code = DeviceId.get(context)

        for (zone in zones) {
            val result = FloatArray(1)
            Location.distanceBetween(location.latitude, location.longitude, zone.lat, zone.lng, result)
            val distance = result[0]

            val key = "inside_" + zone.id
            val known = prefs.contains(key)
            val wasInside = prefs.getBoolean(key, false)
            val inside = if (wasInside) {
                distance <= zone.radius + EXIT_MARGIN
            } else {
                distance <= zone.radius
            }

            // A new zone: just remember where the child is, no alert
            if (!known) {
                prefs.edit().putBoolean(key, inside).apply()
                continue
            }

            if (inside == wasInside) {
                pending.remove(zone.id)
                continue
            }

            // Wait for 2 readings in a row before sending an alert
            val count = (pending[zone.id] ?: 0) + 1
            if (count < 2) {
                pending[zone.id] = count
                continue
            }

            pending.remove(zone.id)
            prefs.edit().putBoolean(key, inside).apply()
            sendAlert(code, zone, inside, location)
        }
    }

    private fun sendAlert(code: String, zone: Zone, arrived: Boolean, location: Location) {
        val alert = hashMapOf(
            "type" to if (arrived) "zone_enter" else "zone_exit",
            "message" to if (arrived) "$childName arrived at ${zone.name}." else "$childName left ${zone.name}.",
            "zone" to zone.name,
            "lat" to location.latitude,
            "lng" to location.longitude,
            "time" to System.currentTimeMillis()
        )
        FirebaseFirestore.getInstance()
            .collection("devices").document(code)
            .collection("alerts").add(alert)
    }
}