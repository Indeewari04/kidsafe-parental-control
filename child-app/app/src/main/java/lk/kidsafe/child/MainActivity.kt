package lk.kidsafe.child

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.firebase.firestore.FirebaseFirestore

class MainActivity : AppCompatActivity() {

    private lateinit var statusList: LinearLayout
    private lateinit var sosButton: TextView
    private lateinit var sosHint: TextView
    private lateinit var safeButton: TextView

    private val sosHandler = Handler(Looper.getMainLooper())
    private val sosRunnable = Runnable { triggerSos() }

    // Called after the user answers the permission popup
    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        startServicesIfAllowed()
        updateScreen()
    }

    // Called after the user answers the VPN popup
    private val vpnLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) startWebFilter()
        updateScreen()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Dark status bar and navigation bar
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        val scroll = ScrollView(this)
        scroll.setBackgroundColor(Ui.BG)
        scroll.isFillViewport = true

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        scroll.addView(root)

        // Keep content away from the status bar and navigation bar
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            root.setPadding(dp(20), bars.top + dp(16), dp(20), bars.bottom + dp(24))
            insets
        }

        root.addView(buildHeader())
        root.addView(buildCodeCard(), margins(24))
        root.addView(buildSosCard(), margins(16))
        root.addView(Ui.text(this, "Protection status", 18f, Ui.TEXT, true), margins(32))

        statusList = LinearLayout(this)
        statusList.orientation = LinearLayout.VERTICAL
        root.addView(statusList, margins(12))

        root.addView(buildInfoCard(), margins(20))

        setContentView(scroll)

        // Ask for location and notification permissions
        val permissions = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        permissionLauncher.launch(permissions.toTypedArray())
    }

    override fun onResume() {
        super.onResume()
        startServicesIfAllowed()
        updateScreen()
        updateSosUI()
        syncSos()
    }

    // ---------- Screen parts ----------

    private fun buildHeader(): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL

        val logo = ImageView(this)
        logo.setImageResource(R.mipmap.ic_launcher_round)
        row.addView(logo, LinearLayout.LayoutParams(dp(48), dp(48)))

        val texts = LinearLayout(this)
        texts.orientation = LinearLayout.VERTICAL
        texts.addView(Ui.text(this, "KidSafe", 22f, Ui.TEXT, true))
        texts.addView(Ui.text(this, "Keeping you safe", 13f, Ui.MUTED))

        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        params.marginStart = dp(12)
        row.addView(texts, params)
        return row
    }

    private fun buildCodeCard(): View {
        val code = DeviceId.get(this)

        val card = LinearLayout(this)
        card.orientation = LinearLayout.VERTICAL
        card.gravity = Gravity.CENTER_HORIZONTAL
        card.background = Ui.gradient(this, 20)
        card.setPadding(dp(20), dp(24), dp(20), dp(24))

        val label = Ui.text(this, "YOUR DEVICE CODE", 12f, Color.parseColor("#DDD6FE"), true)
        label.letterSpacing = 0.15f

        val codeView = Ui.text(this, code, 40f, Color.WHITE, true)
        codeView.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        codeView.letterSpacing = 0.2f
        codeView.setPadding(0, dp(6), 0, dp(6))

        val hint = Ui.text(
            this, "Tap to copy  •  Give this code to your parent",
            12f, Color.parseColor("#DDD6FE")
        )

        card.addView(label)
        card.addView(codeView)
        card.addView(hint)

        // Tap the card to copy the code
        card.setOnClickListener {
            val clipboard = getSystemService(ClipboardManager::class.java)
            clipboard.setPrimaryClip(ClipData.newPlainText("KidSafe code", code))
            Toast.makeText(this, "Code copied", Toast.LENGTH_SHORT).show()
        }
        return card
    }

    // Big round SOS button. Must be held for 2 seconds so it is not pressed by mistake.
    @SuppressLint("ClickableViewAccessibility")
    private fun buildSosCard(): View {
        val card = LinearLayout(this)
        card.orientation = LinearLayout.VERTICAL
        card.gravity = Gravity.CENTER_HORIZONTAL
        card.background = Ui.rounded(this, Ui.CARD, 20, Ui.BORDER)
        card.setPadding(dp(20), dp(20), dp(20), dp(20))

        card.addView(Ui.text(this, "Need help?", 16f, Ui.TEXT, true))

        val circle = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.parseColor("#C026D3"), Ui.PRIMARY_DARK)
        )
        circle.shape = GradientDrawable.OVAL
        circle.setStroke(dp(8), Ui.PRIMARY_SOFT)

        sosButton = Ui.text(this, "SOS", 34f, Color.WHITE, true)
        sosButton.gravity = Gravity.CENTER
        sosButton.background = circle
        val buttonParams = LinearLayout.LayoutParams(dp(150), dp(150))
        buttonParams.topMargin = dp(14)
        card.addView(sosButton, buttonParams)

        sosHint = Ui.text(this, "Press and hold for 2 seconds", 13f, Ui.MUTED)
        sosHint.gravity = Gravity.CENTER
        val hintParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        hintParams.topMargin = dp(12)
        card.addView(sosHint, hintParams)

        safeButton = Ui.button(this, "I'm safe now") { cancelSos() }
        val safeParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        safeParams.topMargin = dp(14)
        card.addView(safeButton, safeParams)
        safeButton.visibility = View.GONE

        sosButton.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    if (!isSosActive()) {
                        v.animate().scaleX(0.9f).scaleY(0.9f).setDuration(2000).start()
                        sosHint.text = "Keep holding..."
                        sosHandler.postDelayed(sosRunnable, 2000)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    sosHandler.removeCallbacks(sosRunnable)
                    v.animate().scaleX(1f).scaleY(1f).setDuration(150).start()
                    if (sosHint.text == "Keep holding...") updateSosUI()
                }
            }
            true
        }
        return card
    }

    private fun buildInfoCard(): View {
        val info = Ui.text(
            this,
            "\uD83D\uDD12  Your parent can see your location, screen time and the apps you use, " +
                    "to help keep you safe. They cannot read your messages or see your photos.",
            13f, Ui.MUTED
        )
        info.setLineSpacing(0f, 1.3f)
        info.background = Ui.rounded(this, Ui.CARD, 16, Ui.BORDER)
        info.setPadding(dp(16), dp(16), dp(16), dp(16))
        return info
    }

    // Draws the 4 status cards
    private fun updateScreen() {
        statusList.removeAllViews()

        val locationOn = hasLocationPermission()
        val usageOn = UsageHelper.hasPermission(this)
        val overlayOn = Settings.canDrawOverlays(this)
        val webOn = WebFilterService.running

        addStatus(
            "\uD83D\uDCCD", "Location",
            if (locationOn) "Shared with your parent" else "Location permission needed",
            locationOn
        ) { openAppSettings() }

        addStatus(
            "\u23F1\uFE0F", "Screen time",
            if (usageOn) "App usage is shared" else "Usage access needed",
            usageOn
        ) { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }

        addStatus(
            "\uD83D\uDEAB", "App limits",
            if (usageOn && overlayOn) "Your parent's limits are active" else "Display over other apps needed",
            usageOn && overlayOn
        ) {
            if (!overlayOn) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            } else {
                startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            }
        }

        addStatus(
            "\uD83C\uDF10", "Safe browsing",
            if (webOn) "Unsafe websites are blocked" else "Web filter is off",
            webOn
        ) { requestWebFilter() }
    }

    private fun addStatus(icon: String, title: String, subtitle: String, isOn: Boolean, onTurnOn: () -> Unit) {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.background = Ui.rounded(this, Ui.CARD, 16, Ui.BORDER)
        row.setPadding(dp(14), dp(14), dp(14), dp(14))

        val iconView = Ui.text(this, icon, 20f, Ui.TEXT)
        iconView.gravity = Gravity.CENTER
        iconView.background = Ui.rounded(this, if (isOn) Ui.PRIMARY_SOFT else Ui.CARD2, 12)
        row.addView(iconView, LinearLayout.LayoutParams(dp(46), dp(46)))

        val texts = LinearLayout(this)
        texts.orientation = LinearLayout.VERTICAL
        texts.addView(Ui.text(this, title, 16f, Ui.TEXT, true))
        texts.addView(Ui.text(this, subtitle, 13f, Ui.MUTED))
        val textParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        textParams.marginStart = dp(14)
        textParams.marginEnd = dp(10)
        row.addView(texts, textParams)

        if (isOn) {
            val chip = Ui.text(this, "ON", 12f, Ui.SUCCESS_TEXT, true)
            chip.background = Ui.rounded(this, Ui.SUCCESS_SOFT, 999)
            chip.setPadding(dp(12), dp(6), dp(12), dp(6))
            row.addView(chip)
        } else {
            row.addView(Ui.button(this, "Turn on", onTurnOn))
        }

        val top = if (statusList.childCount == 0) 0 else 10
        statusList.addView(row, margins(top))
    }

    // ---------- SOS ----------

    private fun triggerSos() {
        vibrate()
        sosHint.text = "Sending SOS..."
        Sos.send(this) { ok ->
            runOnUiThread {
                if (ok) {
                    setSosActive(true)
                    Toast.makeText(this, "SOS sent to your parent", Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(this, "Could not send SOS. Please try again.", Toast.LENGTH_LONG).show()
                }
                updateSosUI()
            }
        }
    }

    private fun cancelSos() {
        Sos.cancel(this)
        setSosActive(false)
        updateSosUI()
        Toast.makeText(this, "Your parent will see that you are safe", Toast.LENGTH_SHORT).show()
    }

    private fun isSosActive(): Boolean {
        return getSharedPreferences("kidsafe", MODE_PRIVATE).getBoolean("sos_active", false)
    }

    private fun setSosActive(active: Boolean) {
        getSharedPreferences("kidsafe", MODE_PRIVATE).edit().putBoolean("sos_active", active).apply()
    }

    private fun updateSosUI() {
        if (isSosActive()) {
            sosButton.text = "SOS\nSENT"
            sosButton.textSize = 26f
            sosHint.text = "Your parent has been alerted with your location."
            safeButton.visibility = View.VISIBLE
        } else {
            sosButton.text = "SOS"
            sosButton.textSize = 34f
            sosHint.text = "Press and hold for 2 seconds"
            safeButton.visibility = View.GONE
        }
    }

    // If the parent marked the child as safe, show the normal button again
    private fun syncSos() {
        FirebaseFirestore.getInstance()
            .collection("devices").document(DeviceId.get(this))
            .get()
            .addOnSuccessListener { snap ->
                val sos = snap.get("sos") as? Map<*, *>
                val active = sos?.get("active") as? Boolean ?: false
                setSosActive(active)
                updateSosUI()
            }
    }

    @Suppress("DEPRECATION")
    private fun vibrate() {
        try {
            val vibrator = getSystemService(Vibrator::class.java) ?: return
            vibrator.vibrate(VibrationEffect.createOneShot(500, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (e: Exception) {
            // no vibration on this phone
        }
    }

    // ---------- Actions ----------

    private fun startServicesIfAllowed() {
        if (!hasLocationPermission()) return
        ContextCompat.startForegroundService(this, Intent(this, LocationService::class.java))
        if (!WebFilterService.running && VpnService.prepare(this) == null) {
            startWebFilter()
        }
    }

    private fun requestWebFilter() {
        val intent = VpnService.prepare(this)
        if (intent != null) {
            vpnLauncher.launch(intent)
        } else {
            startWebFilter()
        }
    }

    private fun startWebFilter() {
        startService(Intent(this, WebFilterService::class.java))
        statusList.postDelayed({ updateScreen() }, 1500)
    }

    private fun openAppSettings() {
        startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
        )
    }

    private fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
        return fine == PackageManager.PERMISSION_GRANTED || coarse == PackageManager.PERMISSION_GRANTED
    }

    // ---------- Small helpers ----------

    private fun margins(topDp: Int): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        p.topMargin = dp(topDp)
        return p
    }

    private fun dp(value: Int): Int = Ui.dp(this, value)
}