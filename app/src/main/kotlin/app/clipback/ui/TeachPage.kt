package app.clipback.ui

import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import app.clipback.ListenService
import app.clipback.R
import app.clipback.Status
import app.clipback.core.PhraseText
import app.clipback.core.VoiceMath
import app.clipback.voice.TeachSession
import app.clipback.voice.VoiceVault

/**
 * Guided recording of a few takes. Always learns how the phrase sounds from this person; with [lock]
 * it also builds the voiceprint. Nothing is stored until every take is in.
 */
class TeachPage(private val main: MainActivity, private val lock: Boolean, private val adding: Boolean = false) : Page, TeachSession.Events {
    override val title = if (lock) "Set up voice lock" else "Teach it your voice"
    override val sub = true

    private val phrase = main.settings.phrase
    private val goal = 5
    private val prints = ArrayList<FloatArray>()
    private val heardAs = LinkedHashSet<String>()
    private var takes = 0
    private var misses = 0
    private var session: TeachSession? = null
    private var resume = false
    private var done = false

    private lateinit var dots: LinearLayout
    private lateinit var count: TextView
    private lateinit var coach: TextView
    private lateinit var level: LevelView
    private lateinit var heard: TextView
    private lateinit var finish: TextView
    private lateinit var saying: TextView
    private lateinit var foot: TextView

    override val view: View = main.page {
        gravity = Gravity.CENTER_HORIZONTAL
        dots = context.row { gravity = Gravity.CENTER }
        addView(dots, lp(MATCH, dp(44)).margins(t = dp(10)))
        count = context.text("", 14f, R.color.ink2).apply { gravity = Gravity.CENTER }
        addView(count, lp().margins(t = dp(2)))
        saying = context.text("“$phrase”", 30f, bold = true).apply { gravity = Gravity.CENTER }
        addView(saying, lp().margins(t = dp(30)))
        coach = context.text("Getting ready…", 16f, R.color.ink2).apply {
            gravity = Gravity.CENTER
            minLines = 2
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        addView(coach, lp().margins(t = dp(12)))
        level = LevelView(context)
        addView(level, lp(MATCH, dp(96)).margins(dp(12), dp(18), dp(12)))
        heard = context.text("", 15f).apply { gravity = Gravity.CENTER; minLines = 2 }
        addView(heard, lp().margins(t = dp(14)))
        finish = context.button("Done") { main.pop() }.apply { visibility = View.GONE }
        addView(finish, lp().margins(t = dp(10)))
        foot = context.text(
            if (lock) "Each take is turned into a voiceprint in memory, then wiped. No recording is kept."
            else "Each take is turned into text in memory, then wiped. No recording is kept.", 13.5f, R.color.ink2,
        ).apply { gravity = Gravity.CENTER }
        addView(foot, lp().margins(t = dp(24)))
    }

    init { drawDots() }

    private fun drawDots() {
        dots.removeAllViews()
        for (i in 0 until goal) {
            val on = i < takes
            dots.addView(android.widget.FrameLayout(main).apply {
                background = main.shape(if (on) R.color.accent else R.color.surface2, 18)
                if (on) addView(main.icon(R.drawable.ic_check, R.color.on_accent), android.widget.FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
            }, lp(main.dp(36), main.dp(36)).margins(main.dp(5), 0, main.dp(5)))
        }
        count.text = if (takes == goal) "All $goal takes done" else "Take ${takes + 1} of $goal"
    }

    override fun shown() {
        if (done) return
        // The background listener would fight this screen for the microphone, so it pauses.
        if (Status.mode != Status.Mode.OFF) { resume = true; main.stopListening() }
        session = TeachSession(main, phrase, lock, this)
    }

    override fun hidden() {
        session?.stop()
        session = null
        level.active = false
        if (resume) { resume = false; main.startListening() }
    }

    override fun ready() { level.active = true; coach.text = prompt() }
    override fun level(level: Float) = this.level.push(level)
    override fun words(text: String) { if (text.isNotEmpty()) heard.text = "Hearing: “$text”" }

    private fun prompt() = when (takes) {
        0 -> "Say your phrase the way you normally would."
        1 -> "Got it. Say it again."
        2 -> "Now hold the phone further away, or put it on a table."
        3 -> "Say it a little quieter."
        else -> "Last one. Say it quickly, like you're in the moment."
    }

    override fun take(take: TeachSession.Take) {
        if (done) return
        val text = take.words.joinToString(" ")
        if (!take.usable || lock && take.print == null) {
            misses++
            heard.text = "Heard “$text”"
            coach.text = if (misses < 3) "That didn't sound like your phrase. Try again with only the phrase."
            else "Still not matching. Move somewhere quieter, or go back and pick a longer phrase."
            return
        }
        misses = 0
        take.print?.let { prints += it }
        if (!take.exact || text != PhraseText.words(phrase).joinToString(" ")) heardAs += text
        takes++
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        if (takes >= goal && lock) VoiceMath.outlier(prints, OUTLIER)?.let { bad ->
            prints.removeAt(bad)
            takes--
            drawDots()
            heard.text = ""
            coach.text = "One take didn't sound like the others. Say it once more."
            return
        }
        drawDots()
        heard.text = if (take.exact) "Heard you clearly" else "Heard “$text”. It'll accept that from now on"
        if (takes < goal) coach.text = prompt() else complete()
    }

    private fun complete() {
        done = true
        session?.stop()
        session = null
        level.active = false
        main.settings.learned = main.settings.learned + heardAs.take(8)
        if (lock) {
            val vault = VoiceVault(main)
            try {
                vault.save((if (adding) vault.load() else emptyList<FloatArray>()).plus(prints).takeLast(30))
                main.settings.voiceLock = true
            } catch (_: Exception) {
                coach.text = "Your phone couldn't store the voiceprint. Go back and try again."
                return
            }
        }
        saying.text = if (lock) "Voice lock is on" else "All set"
        coach.text = if (lock) "Only your voice can save a clip now. Use “Test it” on the next screen to make sure it knows you."
        else "ClipBack now knows how “$phrase” sounds from you."
        heard.text = ""
        level.visibility = View.GONE
        finish.visibility = View.VISIBLE
        foot.visibility = View.GONE
        if (resume) { resume = false; main.startListening() }
    }

    override fun failed(message: String) { level.active = false; coach.text = message }

    private companion object { const val OUTLIER = 0.25f }
}
