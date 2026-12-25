package app.clipback.ui

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import app.clipback.R
import app.clipback.Status
import app.clipback.core.LockStrictness
import app.clipback.core.VoiceMath
import app.clipback.voice.TeachSession
import app.clipback.voice.VoiceVault

class VoiceLockPage(private val main: MainActivity) : Page, TeachSession.Events {
    override val title = "Voice lock"
    override val sub = true

    private val s = main.settings
    private val prints = VoiceVault(main).load()
    private var owner = if (prints.isEmpty()) null else VoiceMath.centroid(prints)
    private var session: TeachSession? = null
    private var resume = false
    private lateinit var testButton: TextView
    private lateinit var testText: TextView
    private lateinit var level: LevelView
    private lateinit var hearing: TextView

    override val view: View = main.page {
        if (owner == null) intro() else manage()
    }

    private fun LinearLayout.intro() {
        gravity = Gravity.CENTER_HORIZONTAL
        addView(android.widget.FrameLayout(context).apply {
            background = context.shape(R.color.accent_soft, 48)
            addView(context.icon(R.drawable.ic_lock, R.color.accent), android.widget.FrameLayout.LayoutParams(dp(42), dp(42), Gravity.CENTER))
        }, lp(dp(96), dp(96)).margins(t = dp(20)))
        addView(context.text("Only your voice", 26f, bold = true).apply { gravity = Gravity.CENTER }, lp().margins(t = dp(20)))
        addView(context.text("With voice lock on, ClipBack ignores your phrase when someone else says it.", 16f, R.color.ink2).apply { gravity = Gravity.CENTER }, lp().margins(t = dp(8)))
        addView(context.card {
            setPadding(dp(18), dp(16), dp(18), dp(16))
            listOf(
                "You'll say “${s.phrase}” five times. It takes under a minute.",
                "ClipBack keeps a voiceprint: numbers that describe your voice, not a recording. It's encrypted on this phone and you can delete it any time.",
                "It isn't perfect. It may miss you in noise or when you have a cold, and a recording or a very similar voice could get through.",
            ).forEachIndexed { i, t -> addView(context.text(t, 15f), lp().margins(t = if (i == 0) 0 else dp(12))) }
        }, lp().margins(t = dp(24)))
        addView(context.button("Set it up") { main.withMic { main.push(TeachPage(main, true)) } }, lp().margins(t = dp(22)))
    }

    private fun LinearLayout.manage() {
        addView(context.card {
            line("Voice lock", "Only your voice can save a clip", context.toggle(s.voiceLock, "Voice lock") { s.voiceLock = it; main.settingsChanged() })
            val details = listOf(
                "Rarely misses you, but lets some similar voices through",
                "A middle ground",
                "Blocks nearly everyone else, but misses you more often",
            )
            val detail = line("How strict to be", details[s.lockStrictness.ordinal])!!
            addView(context.choices(listOf("Lenient", "Balanced", "Strict"), s.lockStrictness.ordinal) {
                s.lockStrictness = LockStrictness.entries[it]; detail.text = details[it]; main.settingsChanged()
            }, lp().margins(dp(14), 0, dp(14), dp(16)))
        }, lp().margins(t = dp(8)))

        section("Test it")
        addView(context.card {
            setPadding(dp(18), dp(16), dp(18), dp(18))
            testText = context.text("Say “${s.phrase}” and see if it knows you. Then ask someone else to try.", 15f, R.color.ink2).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
            addView(testText)
            level = LevelView(context).apply { visibility = View.GONE }
            addView(level, lp(MATCH, dp(64)).margins(t = dp(12)))
            hearing = context.text("", 14f, R.color.ink2).apply { visibility = View.GONE; minLines = 2 }
            addView(hearing, lp().margins(t = dp(6)))
            testButton = context.button("Test it", Look.SOFT) { if (session == null) main.withMic { startTest() } else stopTest() }
            addView(testButton, lp().margins(t = dp(14)))
        })

        section("Your voiceprint")
        addView(context.card {
            line("Add more takes", "Made from ${prints.size} so far. Different rooms and moods help") { main.withMic { main.push(TeachPage(main, true, adding = true)) } }
            line("Start over", "Replace it with five new takes") { main.withMic { main.push(TeachPage(main, true)) } }
        })
        addView(context.button("Delete my voiceprint", Look.DANGER) {
            main.ask("Delete your voiceprint?", "It's erased from this phone and voice lock turns off. You can set it up again later.", "Delete") {
                s.voiceLock = false
                VoiceVault(main).delete()
                main.settingsChanged()
                main.toast("Voiceprint deleted")
                main.pop()
            }
        }, lp().margins(t = dp(18)))
    }

    private fun startTest() {
        if (Status.mode != Status.Mode.OFF) { resume = true; main.stopListening() }
        testText.text = "Getting ready…"
        testButton.text = "Stop test"
        level.visibility = View.VISIBLE
        hearing.text = ""
        hearing.visibility = View.VISIBLE
        session = TeachSession(main, s.phrase, true, this, owner)
    }

    private fun stopTest() {
        session?.stop()
        session = null
        if (owner != null) {
            level.active = false
            level.visibility = View.GONE
            hearing.visibility = View.GONE
            testButton.text = "Test it"
        }
        if (resume) { resume = false; main.startListening() }
    }

    override fun hidden() { if (session != null || resume) stopTest() }

    override fun ready() { level.active = true; testText.text = "Say “${s.phrase}”." }
    override fun level(level: Float) = this.level.push(level)
    override fun words(text: String) { if (text.isNotEmpty()) hearing.text = "Hearing: “$text”" }
    override fun take(take: TeachSession.Take) {
        val score = take.score
        val limit = VoiceMath.threshold(prints, s.lockStrictness)
        testText.text = when {
            score >= limit * 1.2f -> "That's you, clearly. This would save a clip."
            score >= limit -> "That's you, just about. Add more takes to make it surer."
            else -> "Not recognized as you. This would be ignored."
        }
        testText.setTextColor(main.getColor(if (score >= limit) R.color.accent else R.color.clip))
    }
    override fun failed(message: String) { stopTest(); testText.text = message }
}
