package app.clipback.ui

import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import app.clipback.R
import app.clipback.core.PhraseText
import app.clipback.core.PhraseText.Strength

class PhrasePage(private val main: MainActivity) : Page {
    override val title = "Your phrase"
    override val sub = true

    private lateinit var field: EditText
    private lateinit var advice: TextView
    private lateinit var save: TextView
    private lateinit var teach: TextView

    override val view: View = main.page {
        addView(context.text("Say this right after something you want to keep.", 15f, R.color.ink2), lp().margins(dp(4), dp(4), dp(4), dp(14)))
        field = EditText(context).apply {
            setText(main.settings.phrase)
            textSize = 22f
            typeface = medium
            setTextColor(context.getColor(R.color.ink))
            hint = "Type your phrase"
            setHintTextColor(context.getColor(R.color.ink2))
            background = context.shape(R.color.surface, 18, R.color.line)
            setPadding(dp(18), dp(16), dp(18), dp(16))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            setSelection(text.length)
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) = check()
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
            setOnEditorActionListener { _, _, _ -> if (save.isEnabled) keep(); true }
        }
        addView(field, lp())
        advice = context.text("", 14.5f, R.color.ink2)
        addView(advice, lp().margins(dp(6), dp(10), dp(6)))
        save = context.button("Save phrase") { keep() }
        addView(save, lp().margins(t = dp(18)))

        section("Teach it your voice")
        addView(context.card {
            setPadding(dp(18), dp(16), dp(18), dp(18))
            addView(context.text("Say the phrase five times so ClipBack learns how it sounds from you. Worth doing for short phrases, names and made-up words.", 15f, R.color.ink2))
            teach = context.button("Teach it", Look.SOFT) { main.withMic { main.push(TeachPage(main, false)) } }
            addView(teach, lp().margins(t = dp(14)))
            val learned = main.settings.learned
            if (learned.isNotEmpty()) {
                addView(context.text("Also accepts: " + learned.sorted().joinToString(", ") { "“$it”" }, 14f, R.color.ink2), lp().margins(t = dp(14)))
                addView(context.button("Forget what it learned", Look.PLAIN) {
                    main.settings.learned = emptySet(); main.settingsChanged(); main.pop(); main.push(PhrasePage(main))
                }, lp().margins(t = dp(4)))
            }
        })
    }

    init { check() }

    private fun typed() = field.text.toString().trim().replace(Regex("\\s+"), " ")

    private fun check() {
        val t = typed()
        val problem = PhraseText.problem(t)
        advice.text = problem ?: when (PhraseText.strength(t)) {
            Strength.SHORT -> "Short. It'll be missed more often, especially with noise around. A few more words help a lot."
            Strength.OK -> "Good length."
            Strength.STRONG -> "Strong. Longer phrases like this are heard the most reliably."
        }
        advice.setTextColor(main.getColor(if (problem != null && t.isNotEmpty()) R.color.danger else R.color.ink2))
        val changed = t != main.settings.phrase
        save.setOn(problem == null && changed)
        teach.setOn(!changed)
        teach.text = if (changed) "Save the phrase first" else "Teach it"
    }

    private fun keep() {
        main.settings.phrase = typed()
        main.settingsChanged()
        main.toast("Phrase saved")
        main.pop()
        main.push(PhrasePage(main))
    }
}
