package lk.kidsafe.child

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.TextView

// All colours and small design helpers used by the app screens
object Ui {
    val BG = Color.parseColor("#0D0D17")
    val CARD = Color.parseColor("#161622")
    val CARD2 = Color.parseColor("#1E1E2D")
    val BORDER = Color.parseColor("#2A2A3C")
    val PRIMARY = Color.parseColor("#7C3AED")
    val PRIMARY_DARK = Color.parseColor("#5B21B6")
    val PRIMARY_SOFT = Color.parseColor("#2D1F4F")
    val TEXT = Color.parseColor("#ECECF3")
    val MUTED = Color.parseColor("#9A9AB0")
    val SUCCESS_SOFT = Color.parseColor("#14321F")
    val SUCCESS_TEXT = Color.parseColor("#4ADE80")
    val DANGER_SOFT = Color.parseColor("#3A1A1F")
    val DANGER_TEXT = Color.parseColor("#F87171")

    fun dp(context: Context, value: Int): Int {
        return (value * context.resources.displayMetrics.density).toInt()
    }

    // A box with rounded corners (and an optional border)
    fun rounded(context: Context, color: Int, radiusDp: Int, borderColor: Int? = null): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(color)
        d.cornerRadius = dp(context, radiusDp).toFloat()
        if (borderColor != null) d.setStroke(dp(context, 1), borderColor)
        return d
    }

    // Purple gradient box
    fun gradient(context: Context, radiusDp: Int): GradientDrawable {
        val d = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(PRIMARY_DARK, PRIMARY)
        )
        d.cornerRadius = dp(context, radiusDp).toFloat()
        return d
    }

    fun text(context: Context, value: String, sizeSp: Float, color: Int, bold: Boolean = false): TextView {
        val t = TextView(context)
        t.text = value
        t.textSize = sizeSp
        t.setTextColor(color)
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        return t
    }

    // Purple rounded button
    fun button(context: Context, label: String, onClick: () -> Unit): TextView {
        val b = text(context, label, 14f, Color.WHITE, true)
        b.gravity = Gravity.CENTER
        b.background = rounded(context, PRIMARY, 12)
        b.setPadding(dp(context, 16), dp(context, 10), dp(context, 16), dp(context, 10))
        b.isClickable = true
        b.setOnClickListener { onClick() }
        return b
    }
}