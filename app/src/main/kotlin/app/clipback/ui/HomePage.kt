package app.clipback.ui

import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.clipback.ListenService
import app.clipback.R
import app.clipback.Settings
import app.clipback.Status
import app.clipback.Status.Mode
import app.clipback.core.PhraseText

class HomePage(private val main: MainActivity) : Page {
    override val title = "ClipBack"

    private val ring = RingView(main)
    private lateinit var knob: LinearLayout
    private lateinit var knobIcon: ImageView
    private lateinit var knobText: TextView
    private lateinit var headline: TextView
    private lateinit var detail: TextView
    private lateinit var clipNow: TextView
    private var saved = Status.clipsSaved
    private val clock = Handler(Looper.getMainLooper())
    private val watcher: () -> Unit = { update() }

    override val view: View = main.page {
        gravity = Gravity.CENTER_HORIZONTAL
        val size = minOf(dp(320), (resources.displayMetrics.widthPixels * 0.82f).toInt(), (resources.displayMetrics.heightPixels * 0.44f).toInt())
        addView(FrameLayout(context).apply {
            addView(ring, FrameLayout.LayoutParams(MATCH, MATCH))
            knob = context.column {
                gravity = Gravity.CENTER
                knobIcon = context.icon(R.drawable.ic_mic, R.color.on_accent)
                addView(knobIcon, lp(dp(42), dp(42)))
                knobText = context.text("Start", 18f, R.color.on_accent, true).apply { gravity = Gravity.CENTER }
                addView(knobText, lp().margins(t = dp(6)))
                setOnClickListener { if (Status.mode == Mode.OFF) main.startListening() else main.stopListening() }
                asButton()
            }
            addView(knob, FrameLayout.LayoutParams((size * 0.56f).toInt(), (size * 0.56f).toInt(), Gravity.CENTER))
        }, lp(size, size).margins(t = dp(8)))

        headline = context.text("", 24f, bold = true).apply { gravity = Gravity.CENTER; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        addView(headline, lp().margins(t = dp(18)))
        detail = context.text("", 15f, R.color.ink2).apply { gravity = Gravity.CENTER }
        addView(detail, lp().margins(t = dp(6)))

        clipNow = context.button("Clip now", Look.SOFT) { ListenService.send(main, ListenService.CLIP) }
        addView(clipNow, lp(WRAP, WRAP).margins(t = dp(14)))

        addView(context.card {
            line("“${main.settings.phrase}”", phraseDetail()) { main.push(PhrasePage(main)) }
            line("Voice lock", if (main.settings.voiceLock) "On. Only your voice can save a clip" else "Off. Anyone saying the phrase can save a clip") { main.push(VoiceLockPage(main)) }
        }, lp().margins(t = dp(26)))
    }

    private fun phraseDetail() = when {
        main.settings.learned.isNotEmpty() -> "Your phrase, taught with your voice"
        PhraseText.strength(main.settings.phrase) == PhraseText.Strength.SHORT -> "Short phrases get missed more. Teach it or pick a longer one"
        else -> "Your phrase. Tap to change or teach it"
    }

    override fun shown() { Status.watch(watcher); saved = Status.clipsSaved; update(); tick() }
    override fun hidden() { Status.unwatch(watcher); clock.removeCallbacksAndMessages(null) }

    private fun tick() { clock.postDelayed({ update(); tick() }, 1000) }

    private fun update() {
        val mode = Status.mode
        val off = mode == Mode.OFF
        if (Status.clipsSaved != saved) { saved = Status.clipsSaved; ring.flash() }
        val on = mode == Mode.LISTENING
        knob.background = main.press(main.shape(if (off) R.color.accent else R.color.surface, 200).apply {
            shape = GradientDrawable.OVAL
            if (!off) setStroke(main.dp(2), main.getColor(R.color.line))
        }, 200)
        val fg = main.getColor(if (off) R.color.on_accent else R.color.ink)
        knobIcon.setImageResource(if (off) R.drawable.ic_mic else R.drawable.ic_stop)
        knobIcon.imageTintList = android.content.res.ColorStateList.valueOf(fg)
        knobText.text = if (off) "Start" else "Stop"
        knobText.setTextColor(fg)
        knob.contentDescription = if (off) "Start listening" else "Stop listening"

        set(headline, when (mode) {
            Mode.OFF -> "Not listening"
            Mode.STARTING -> "Getting ready…"
            Mode.LISTENING -> "Listening"
            Mode.BLOCKED -> "Can't hear right now"
            Mode.RETRYING -> "Reconnecting to the mic…"
        })
        val held = Status.heldSeconds
        set(detail, Status.error ?: when (mode) {
            Mode.OFF -> "The microphone is off and nothing is held."
            Mode.STARTING -> "Loading the speech model."
            Mode.LISTENING -> (if (held < Settings.BUFFER_SECONDS) "Holding the last $held seconds in memory." else "Holding the last 20 seconds in memory.") +
                (if (Status.othersIgnored > 0) "\nIgnored your phrase in another voice ${times(Status.othersIgnored)}." else "")
            Mode.BLOCKED -> "A call, another app or your phone's mic switch is blocking the microphone. Listening picks up again by itself."
            Mode.RETRYING -> "It'll keep trying until it works or you tap Stop."
        })
        clipNow.visibility = if (off) View.INVISIBLE else View.VISIBLE
        clipNow.setOn(on && held > 0)
        ring.invalidate()
    }

    private fun times(n: Int) = if (n == 1) "once" else "$n times"
    private fun set(v: TextView, s: String) { if (v.text.toString() != s) v.text = s }
}
