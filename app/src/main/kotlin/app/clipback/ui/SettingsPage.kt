package app.clipback.ui

import android.view.View
import android.widget.LinearLayout
import app.clipback.Quality
import app.clipback.R
import app.clipback.core.Sensitivity

class SettingsPage(private val main: MainActivity) : Page {
    override val title = "Settings"
    private val s = main.settings

    override val view: View = main.page {
        section("Your phrase")
        addView(context.card {
            line("“${s.phrase}”", if (s.learned.isEmpty()) "Tap to change it or teach it your voice" else "Taught with your voice. Tap to change it") { main.push(PhrasePage(main)) }
            option("How forgiving to be", listOf("Strict", "Balanced", "Forgiving"), s.sensitivity.ordinal, SENSITIVITY) {
                s.sensitivity = Sensitivity.entries[it]; main.settingsChanged()
            }
            line("Voice lock", if (s.voiceLock) "On. Only your voice can save a clip" else "Off") { main.push(VoiceLockPage(main)) }
        })

        section("Clips")
        addView(context.card {
            option("Sound quality", Quality.entries.map { it.label }, s.quality.ordinal, Quality.entries.map { it.detail }) {
                s.quality = Quality.entries[it]; main.settingsChanged()
            }
            line("Where clips are saved", main.folderLabel()) { folder() }
            line("Vibrate when a clip is saved", null, context.toggle(s.vibrate, "Vibrate when a clip is saved") { s.vibrate = it; main.settingsChanged() })
        })

        section("Listening")
        addView(context.card {
            val hours = listOf(0, 1, 4, 8)
            option("Stop by itself", listOf("Never", "1 hour", "4 hours", "8 hours"), maxOf(0, hours.indexOf(s.autoStopHours)),
                listOf("Listens until you tap Stop") + hours.drop(1).map { "Stops $it ${if (it == 1) "hour" else "hours"} after you tap Start" }) {
                s.autoStopHours = hours[it]; main.settingsChanged()
            }
            line("Phone settings for ClipBack", "Permissions, battery and notifications") { main.openAppSettings() }
        })

        section("Privacy")
        addView(context.card {
            setPadding(dp(18), dp(16), dp(18), dp(16))
            listOf(
                "While listening, the last 20 seconds sit in memory and are overwritten as you go. They reach storage only when a clip is saved.",
                "This app has no internet permission, so Android blocks it from sending anything.",
                "Clips leave the app only when you share or copy them. Backups skip everything in it.",
                "Android's green dot shows when the microphone is on.",
                "Laws on recording other people differ from place to place. Check yours.",
            ).forEachIndexed { i, t -> addView(context.text(t, 14.5f, R.color.ink2), lp().margins(t = if (i == 0) 0 else dp(10))) }
        })

        section("About")
        addView(context.card { line("Open-source credits", "ClipBack 1.0") { credits() } })
    }

    private fun LinearLayout.option(title: String, labels: List<String>, at: Int, details: List<String>, pick: (Int) -> Unit) {
        val detail = line(title, details[at])!!
        addView(context.choices(labels, at) { detail.text = details[it]; pick(it) }.apply { contentDescription = title }, lp().margins(dp(14), 0, dp(14), dp(14)))
    }

    private fun folder() {
        if (s.folder == null) return main.ask(
            "Save clips somewhere else?",
            "Clips are private to ClipBack now. In a phone folder, other apps can see them, and a backup app that watches that folder could upload them.",
            "Choose a folder",
        ) { main.pickFolder() }
        android.app.AlertDialog.Builder(main).setTitle("Where clips are saved")
            .setMessage("Clips already saved stay where they are. ClipBack only lists the ones inside the app and in the folder in use.")
            .setPositiveButton("Choose another") { _, _ -> main.pickFolder() }
            .setNeutralButton("Keep inside the app") { _, _ -> s.folder = null; main.openTab(2) }
            .setNegativeButton("Cancel", null).show()
    }

    private fun credits() = android.app.AlertDialog.Builder(main).setTitle("Open-source credits")
        .setMessage(main.assets.open("credits.txt").bufferedReader().use { it.readText() }).setPositiveButton("Close", null).show()

    private companion object {
        val SENSITIVITY = listOf(
            "Needs the exact words. Fewest accidental clips",
            "Allows a small mishearing",
            "Allows bigger mishearings. Catches more, with a few more accidents",
        )
    }
}
