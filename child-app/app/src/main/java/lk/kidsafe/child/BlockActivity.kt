package lk.kidsafe.child

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration

class BlockActivity : AppCompatActivity() {

    private var appName = "This app"
    private var pkg = ""
    private var answerListener: ListenerRegistration? = null
    private lateinit var askBox: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        appName = intent.getStringExtra("appName") ?: "This app"
        pkg = intent.getStringExtra("package") ?: ""
        val reason = intent.getStringExtra("reason") ?: ""
        // kind: "blocked", "limit", "bedtime" or "study"
        val kind = intent.getStringExtra("kind") ?: if (reason.contains("limit")) "limit" else "blocked"
        val isSchedule = kind == "bedtime" || kind == "study"

        val layout = LinearLayout(this)
        layout.orientation = LinearLayout.VERTICAL
        layout.gravity = Gravity.CENTER
        layout.setBackgroundColor(Ui.BG)
        layout.setPadding(dp(32), dp(48), dp(32), dp(48))

        // Big round icon
        val emoji = when (kind) {
            "limit" -> "\u23F0"           // alarm clock
            "bedtime" -> "\uD83C\uDF19"   // moon
            "study" -> "\uD83D\uDCDA"     // books
            else -> "\u26D4"              // no entry
        }
        val circle = GradientDrawable()
        circle.shape = GradientDrawable.OVAL
        circle.setColor(if (isSchedule) Ui.PRIMARY_SOFT else Ui.DANGER_SOFT)
        val icon = Ui.text(this, emoji, 52f, Color.WHITE)
        icon.gravity = Gravity.CENTER
        icon.background = circle
        layout.addView(icon, LinearLayout.LayoutParams(dp(120), dp(120)))

        // Small label
        val labelText = when (kind) {
            "limit" -> "TIME'S UP"
            "bedtime" -> "BEDTIME"
            "study" -> "STUDY TIME"
            else -> "APP BLOCKED"
        }
        val labelColor = if (isSchedule) Color.parseColor("#C4B5FD") else Ui.DANGER_TEXT
        val label = Ui.text(this, labelText, 12f, labelColor, true)
        label.letterSpacing = 0.12f
        label.background = Ui.rounded(this, if (isSchedule) Ui.PRIMARY_SOFT else Ui.DANGER_SOFT, 999)
        label.setPadding(dp(14), dp(6), dp(14), dp(6))
        layout.addView(label, wrap(28))

        // Title
        val titleText = when (kind) {
            "bedtime" -> "Time to sleep"
            "study" -> "Time to study"
            else -> appName
        }
        val title = Ui.text(this, titleText, 28f, Ui.TEXT, true)
        title.gravity = Gravity.CENTER
        layout.addView(title, wrap(16))

        // Reason
        val message = Ui.text(this, reason, 16f, Ui.MUTED)
        message.gravity = Gravity.CENTER
        message.setLineSpacing(0f, 1.3f)
        layout.addView(message, wrap(10))

        // Friendly tip
        val tipText = when (kind) {
            "bedtime" -> "Put the phone away and get some rest. Good night!"
            "study" -> "Focus on your homework now. You can play after study time."
            else -> "Take a short break, go outside, or talk to your parent if you need more time."
        }
        val tip = Ui.text(this, tipText, 14f, Color.parseColor("#6B6B80"))
        tip.gravity = Gravity.CENTER
        tip.setLineSpacing(0f, 1.3f)
        layout.addView(tip, wrap(24))

        // "Ask for more time" (only when the daily limit is over)
        askBox = LinearLayout(this)
        askBox.orientation = LinearLayout.VERTICAL
        askBox.gravity = Gravity.CENTER_HORIZONTAL
        if (kind == "limit" && pkg.isNotEmpty()) {
            askBox.background = Ui.rounded(this, Ui.CARD, 20)
            askBox.setPadding(dp(18), dp(18), dp(18), dp(18))
            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            params.topMargin = dp(28)
            layout.addView(askBox, params)
            showAskState()
        }

        // Button
        val button = Ui.button(this, "Go to home screen") { goHome() }
        button.textSize = 16f
        button.setPadding(dp(16), dp(16), dp(16), dp(16))
        val buttonParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        buttonParams.topMargin = dp(28)
        layout.addView(button, buttonParams)

        // Scroll on small screens
        val scroll = ScrollView(this)
        scroll.isFillViewport = true
        scroll.setBackgroundColor(Ui.BG)
        scroll.addView(layout, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.MATCH_PARENT
        ))
        setContentView(scroll)

        // Back button also goes to the home screen
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                goHome()
            }
        })
    }

    // ---------- Ask for more time ----------

    private val prefs by lazy { getSharedPreferences("kidsafe_requests", Context.MODE_PRIVATE) }
    private val prefKey get() = "pending_$pkg"

    // Shows the right part: choose minutes, or waiting for the parent
    private fun showAskState() {
        // Saved as "requestId|date|minutes"
        val saved = prefs.getString(prefKey, null)?.split("|")
        if (saved != null && saved.size == 3 && saved[1] == AppBlocker.today()) {
            showWaiting(saved[0], saved[2].toLongOrNull() ?: 0L)
        } else {
            showChoices()
        }
    }

    private fun showChoices() {
        askBox.removeAllViews()
        val heading = Ui.text(this, "Need a little more time?", 16f, Ui.TEXT, true)
        heading.gravity = Gravity.CENTER
        askBox.addView(heading)

        val sub = Ui.text(this, "Ask your parent. They will get a message.", 13f, Ui.MUTED)
        sub.gravity = Gravity.CENTER
        askBox.addView(sub, wrap(4))

        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        for ((minutes, text) in listOf(15L to "15 min", 30L to "30 min", 60L to "1 hour")) {
            val chip = Ui.text(this, text, 15f, Color.WHITE, true)
            chip.gravity = Gravity.CENTER
            chip.setPadding(0, dp(12), 0, dp(12))
            val bg = GradientDrawable()
            bg.cornerRadius = dp(14).toFloat()
            bg.setColor(Ui.CARD2)
            bg.setStroke(dp(1), Ui.PRIMARY)
            chip.background = bg
            chip.setOnClickListener { sendRequest(minutes) }
            val p = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            p.marginStart = dp(4)
            p.marginEnd = dp(4)
            row.addView(chip, p)
        }
        val rowParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        rowParams.topMargin = dp(14)
        askBox.addView(row, rowParams)
    }

    private fun showWaiting(requestId: String, minutes: Long) {
        askBox.removeAllViews()
        val heading = Ui.text(this, "\u23F3  Waiting for your parent...", 16f, Ui.TEXT, true)
        heading.gravity = Gravity.CENTER
        askBox.addView(heading)

        val sub = Ui.text(this, "You asked for ${minutesText(minutes)} more on $appName.", 13f, Ui.MUTED)
        sub.gravity = Gravity.CENTER
        askBox.addView(sub, wrap(4))

        listenForAnswer(requestId, minutes)
    }

    private fun showResult(text: String, color: Int) {
        askBox.removeAllViews()
        val result = Ui.text(this, text, 16f, color, true)
        result.gravity = Gravity.CENTER
        askBox.addView(result)
    }

    private fun sendRequest(minutes: Long) {
        val code = DeviceId.get(this)
        val db = FirebaseFirestore.getInstance()
        val device = db.collection("devices").document(code)
        val ref = device.collection("requests").document()
        val now = System.currentTimeMillis()

        val request = hashMapOf(
            "package" to pkg,
            "appName" to appName,
            "minutes" to minutes,
            "date" to AppBlocker.today(),
            "time" to now
        )
        val alert = hashMapOf(
            "type" to "request",
            "message" to "Asked for ${minutesText(minutes)} more on $appName.",
            "requestId" to ref.id,
            "time" to now
        )

        ref.set(request).addOnFailureListener {
            Toast.makeText(this, "Could not send. Check the internet.", Toast.LENGTH_SHORT).show()
            prefs.edit().remove(prefKey).apply()
            showChoices()
        }
        device.collection("alerts").add(alert)

        prefs.edit().putString(prefKey, "${ref.id}|${AppBlocker.today()}|$minutes").apply()
        showWaiting(ref.id, minutes)
    }

    // The parent's answer is saved in the device document: answers.{requestId}.status
    private fun listenForAnswer(requestId: String, minutes: Long) {
        answerListener?.remove()
        answerListener = FirebaseFirestore.getInstance()
            .collection("devices").document(DeviceId.get(this))
            .addSnapshotListener { snap, _ ->
                val answers = snap?.get("answers") as? Map<*, *> ?: return@addSnapshotListener
                val answer = answers[requestId] as? Map<*, *> ?: return@addSnapshotListener
                when (answer["status"]) {
                    "approved" -> {
                        prefs.edit().remove(prefKey).apply()
                        answerListener?.remove()
                        showResult("\u2705  Your parent said yes! ${minutesText(minutes)} more.", Color.parseColor("#4ADE80"))
                        Handler(Looper.getMainLooper()).postDelayed({ openApp() }, 1500L)
                    }
                    "denied" -> {
                        prefs.edit().remove(prefKey).apply()
                        answerListener?.remove()
                        showResult("Your parent said no this time.", Ui.MUTED)
                    }
                }
            }
    }

    private fun openApp() {
        if (isFinishing) return
        val launch = packageManager.getLaunchIntentForPackage(pkg)
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(launch)
        }
        finish()
    }

    private fun minutesText(minutes: Long): String =
        if (minutes >= 60 && minutes % 60 == 0L) "${minutes / 60} hour" + (if (minutes > 60) "s" else "") else "$minutes minutes"

    // ---------- Helpers ----------

    private fun goHome() {
        val home = Intent(Intent.ACTION_MAIN)
        home.addCategory(Intent.CATEGORY_HOME)
        home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(home)
        finish()
    }

    override fun onDestroy() {
        answerListener?.remove()
        super.onDestroy()
    }

    private fun wrap(topDp: Int): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        p.topMargin = dp(topDp)
        return p
    }

    private fun dp(value: Int): Int = Ui.dp(this, value)
}