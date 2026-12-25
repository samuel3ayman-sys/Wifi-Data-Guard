package com.samuel.wifidataguard

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils

/**
 * The pop-up window that appears on top of ANY app (Facebook, YouTube, home screen ...)
 * the moment a limit is reached. It is a real overlay window, so it does not depend on
 * the phone letting a background app start an activity.
 */
object OverlayAlert {
    private val main = Handler(Looper.getMainLooper())
    private var root: FrameLayout? = null
    private var statusView: TextView? = null
    private var cancelBtn: Button? = null
    private var unblockBtn: Button? = null
    private var openBtn: Button? = null
    private var autoClose: Runnable? = null

    fun canShow(ctx: Context): Boolean = Settings.canDrawOverlays(ctx)

    private fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

    /** Returns false when the overlay permission is missing (caller should use the fallback). */
    fun show(ctx: Context, level: Int, bytes: Long, s: AppSettings, willStop: Boolean, preview: Boolean = false): Boolean {
        if (!canShow(ctx)) return false
        val app = ctx.applicationContext
        main.post {
            try {
                removeNow()
                addNow(app, level, bytes, s, willStop, preview)
            } catch (e: Exception) {
                removeNow()
                try {
                    app.startActivity(Alerts.alertIntent(app, level, bytes))
                } catch (_: Exception) {
                }
            }
        }
        return true
    }

    private fun addNow(app: Context, level: Int, bytes: Long, s: AppSettings, willStop: Boolean, preview: Boolean) {
        Pal.dark = resolveDark(app, s.themeMode)
        val isMax = level == Alerts.LEVEL_MAX
        val accent = (if (isMax) Pal.Red else Pal.Amber).toArgb()
        val usedMB = bytes / 1048576.0
        val frac = (usedMB / s.maxMB).coerceIn(0.0, 1.0)

        val frame = FrameLayout(app)
        frame.layoutDirection = if (Lang.isArabic()) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        frame.setBackgroundColor(0xCC000000.toInt())

        val card = LinearLayout(app)
        card.orientation = LinearLayout.VERTICAL
        card.gravity = Gravity.CENTER_HORIZONTAL
        card.setPadding(dp(app, 24), dp(app, 24), dp(app, 24), dp(app, 16))
        card.background = GradientDrawable().apply {
            setColor(Pal.Card.toArgb())
            cornerRadius = dp(app, 28).toFloat()
        }
        val cardLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER
        ).apply { setMargins(dp(app, 24), dp(app, 24), dp(app, 24), dp(app, 24)) }

        val icon = TextView(app).apply {
            text = "!"
            textSize = 32f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(accent)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ColorUtils.setAlphaComponent(accent, 48))
            }
        }
        card.addView(icon, LinearLayout.LayoutParams(dp(app, 64), dp(app, 64)))

        val title = TextView(app).apply {
            text = if (isMax) tr("Wi-Fi limit reached", "تم الوصول لحد الواي فاي") else tr("Wi-Fi usage warning", "تحذير استهلاك الواي فاي")
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(Pal.Text.toArgb())
        }
        card.addView(title, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(app, 12) })

        val msg = TextView(app).apply {
            text = if (isMax)
                tr(
                    "You have used ${formatMB(usedMB)} today. The maximum of ${formatMB(s.maxMB.toDouble())} is reached.",
                    "استهلكت ${formatMB(usedMB)} اليوم. تم الوصول للحد الأقصى ${formatMB(s.maxMB.toDouble())}."
                )
            else
                tr(
                    "You have used ${formatMB(usedMB)} today. You passed your warning limit of ${formatMB(s.warnMB.toDouble())}.",
                    "استهلكت ${formatMB(usedMB)} اليوم. تجاوزت حد التحذير ${formatMB(s.warnMB.toDouble())}."
                )
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(Pal.Muted.toArgb())
        }
        card.addView(msg, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(app, 8) })

        // usage bar
        val bar = LinearLayout(app).apply {
            orientation = LinearLayout.HORIZONTAL
            background = GradientDrawable().apply {
                setColor(Pal.Track.toArgb())
                cornerRadius = dp(app, 5).toFloat()
            }
        }
        val fill = View(app).apply {
            background = GradientDrawable().apply {
                setColor(accent)
                cornerRadius = dp(app, 5).toFloat()
            }
        }
        val fillW = (frac * 1000).toInt().coerceIn(1, 1000)
        bar.addView(fill, LinearLayout.LayoutParams(0, -1, fillW.toFloat()))
        bar.addView(View(app), LinearLayout.LayoutParams(0, -1, (1000 - fillW).toFloat()))
        card.addView(bar, LinearLayout.LayoutParams(-1, dp(app, 10)).apply { topMargin = dp(app, 16) })

        val status = TextView(app).apply {
            textSize = 14f
            gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(accent)
            visibility = if (willStop) View.VISIBLE else View.GONE
            text = if (willStop) tr("Preparing to stop Wi-Fi...", "جارٍ التحضير لإيقاف الواي فاي...") else ""
        }
        card.addView(status, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(app, 14) })

        fun button(label: String, bg: Int, fg: Int, outline: Boolean = false): Button = Button(app).apply {
            text = label
            isAllCaps = false
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(fg)
            stateListAnimator = null
            background = GradientDrawable().apply {
                cornerRadius = dp(app, 24).toFloat()
                if (outline) {
                    setColor(0)
                    setStroke(dp(app, 1), Pal.Track.toArgb())
                } else {
                    setColor(bg)
                }
            }
        }

        val cancel = button(tr("Keep Wi-Fi on", "إبقاء الواي فاي يعمل"), accent, Pal.OnAccent.toArgb()).apply {
            visibility = View.GONE
            setOnClickListener {
                Enforcer.cancel()
            }
        }
        card.addView(cancel, LinearLayout.LayoutParams(-1, dp(app, 48)).apply { topMargin = dp(app, 12) })

        val unblock = button(tr("Unblock internet", "إلغاء حظر الإنترنت"), accent, Pal.OnAccent.toArgb()).apply {
            visibility = View.GONE
            setOnClickListener {
                BlockVpnService.stop(app)
                dismiss()
            }
        }
        card.addView(unblock, LinearLayout.LayoutParams(-1, dp(app, 48)).apply { topMargin = dp(app, 12) })

        val openWifi = button(tr("Open Wi-Fi settings", "فتح إعدادات الواي فاي"), accent, Pal.OnAccent.toArgb()).apply {
            visibility = View.GONE
            setOnClickListener { openWifiSettings(app) }
        }
        card.addView(openWifi, LinearLayout.LayoutParams(-1, dp(app, 48)).apply { topMargin = dp(app, 12) })

        val dismissButton = button(tr("Dismiss", "إغلاق"), 0, Pal.Text.toArgb(), outline = true).apply {
            setOnClickListener { dismiss() }
        }
        card.addView(dismissButton, LinearLayout.LayoutParams(-1, dp(app, 48)).apply { topMargin = dp(app, 12) })

        frame.addView(card, cardLp)

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        wm.addView(frame, lp)

        root = frame
        statusView = status
        cancelBtn = cancel
        unblockBtn = unblock
        openBtn = openWifi

        // warnings close themselves after a while; the limit pop-up stays until you dismiss it
        if (!isMax) {
            val r = Runnable { dismiss() }
            autoClose = r
            main.postDelayed(r, 30_000L)
        }
    }

    /** Update the text under the usage bar (called by the Enforcer). */
    fun setStatus(text: String, pending: Boolean = false, showUnblock: Boolean = false, showOpenWifi: Boolean = false) {
        main.post {
            statusView?.let {
                it.text = text
                it.visibility = View.VISIBLE
            }
            cancelBtn?.visibility = if (pending) View.VISIBLE else View.GONE
            unblockBtn?.visibility = if (showUnblock) View.VISIBLE else View.GONE
            openBtn?.visibility = if (showOpenWifi) View.VISIBLE else View.GONE
        }
    }

    fun dismiss() {
        main.post { removeNow() }
        SoundPlayer.stop()
    }

    private fun removeNow() {
        autoClose?.let { main.removeCallbacks(it) }
        autoClose = null
        val r = root ?: return
        root = null
        statusView = null
        cancelBtn = null
        unblockBtn = null
        openBtn = null
        try {
            val wm = r.context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            wm.removeView(r)
        } catch (_: Exception) {
        }
    }
}
