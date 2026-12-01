package lk.kidsafe.child

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity

class BlockActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        val appName = intent.getStringExtra("appName") ?: "This app"
        val reason = intent.getStringExtra("reason") ?: ""
        val isLimit = reason.contains("limit")

        val layout = LinearLayout(this)
        layout.orientation = LinearLayout.VERTICAL
        layout.gravity = Gravity.CENTER
        layout.setBackgroundColor(Ui.BG)
        layout.setPadding(dp(32), dp(32), dp(32), dp(32))

        // Big round icon
        val circle = GradientDrawable()
        circle.shape = GradientDrawable.OVAL
        circle.setColor(Ui.DANGER_SOFT)
        val icon = Ui.text(this, if (isLimit) "\u23F0" else "\u26D4", 52f, Color.WHITE)
        icon.gravity = Gravity.CENTER
        icon.background = circle
        layout.addView(icon, LinearLayout.LayoutParams(dp(120), dp(120)))

        // Small red label
        val label = Ui.text(this, if (isLimit) "TIME'S UP" else "APP BLOCKED", 12f, Ui.DANGER_TEXT, true)
        label.letterSpacing = 0.12f
        label.background = Ui.rounded(this, Ui.DANGER_SOFT, 999)
        label.setPadding(dp(14), dp(6), dp(14), dp(6))
        layout.addView(label, wrap(28))

        // App name
        val title = Ui.text(this, appName, 28f, Ui.TEXT, true)
        title.gravity = Gravity.CENTER
        layout.addView(title, wrap(16))

        // Reason
        val message = Ui.text(this, reason, 16f, Ui.MUTED)
        message.gravity = Gravity.CENTER
        message.setLineSpacing(0f, 1.3f)
        layout.addView(message, wrap(10))

        // Friendly tip
        val tip = Ui.text(
            this,
            "Take a short break, go outside, or talk to your parent if you need more time.",
            14f, Color.parseColor("#6B6B80")
        )
        tip.gravity = Gravity.CENTER
        tip.setLineSpacing(0f, 1.3f)
        layout.addView(tip, wrap(24))

        // Button
        val button = Ui.button(this, "Go to home screen") { goHome() }
        button.textSize = 16f
        button.setPadding(dp(16), dp(16), dp(16), dp(16))
        val buttonParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        buttonParams.topMargin = dp(40)
        layout.addView(button, buttonParams)

        setContentView(layout)

        // Back button also goes to the home screen
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                goHome()
            }
        })
    }

    private fun goHome() {
        val home = Intent(Intent.ACTION_MAIN)
        home.addCategory(Intent.CATEGORY_HOME)
        home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(home)
        finish()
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