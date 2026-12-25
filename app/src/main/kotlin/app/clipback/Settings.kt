package app.clipback

import android.content.Context
import app.clipback.core.LockStrictness
import app.clipback.core.Sensitivity

enum class Quality(val label: String, val detail: String, val sampleRate: Int, val bitRate: Int) {
    COMPACT("Compact", "Fine for speech, about 0.2 MB a clip", 16_000, 64_000),
    HIGH("High", "Clear sound, about 0.4 MB a clip", 48_000, 160_000),
    LOSSLESS("Lossless", "Untouched WAV, about 2 MB a clip", 48_000, 0),
}

/** Preferences, kept in the app's private storage and excluded from backup. */
class Settings(context: Context) {
    private val p = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var phrase: String
        get() = p.getString("phrase", DEFAULT_PHRASE)!!
        set(v) {
            if (v != phrase) p.edit().putString("phrase", v).remove("learned").apply()
        }

    /** Text the model heard when the person said the phrase in "Teach it". Never audio. */
    var learned: Set<String>
        get() = p.getStringSet("learned", emptySet())!!.toSet()
        set(v) = p.edit().putStringSet("learned", v).apply()

    var sensitivity: Sensitivity
        get() = Sensitivity.entries.getOrElse(p.getInt("sensitivity", 1)) { Sensitivity.BALANCED }
        set(v) = p.edit().putInt("sensitivity", v.ordinal).apply()

    var quality: Quality
        get() = Quality.entries.getOrElse(p.getInt("quality", 1)) { Quality.HIGH }
        set(v) = p.edit().putInt("quality", v.ordinal).apply()

    /** Folder picked by the person, or null for the app's private storage. */
    var folder: String?
        get() = p.getString("folder", null)
        set(v) = p.edit().putString("folder", v).apply()

    /** Hours until listening stops by itself; 0 means never. */
    var autoStopHours: Int
        get() = p.getInt("autoStop", 0)
        set(v) = p.edit().putInt("autoStop", v).apply()

    var vibrate: Boolean
        get() = p.getBoolean("vibrate", true)
        set(v) = p.edit().putBoolean("vibrate", v).apply()

    var askedNotify: Boolean
        get() = p.getBoolean("askedNotify", false)
        set(v) = p.edit().putBoolean("askedNotify", v).apply()

    var voiceLock: Boolean
        get() = p.getBoolean("voiceLock", false)
        set(v) = p.edit().putBoolean("voiceLock", v).apply()

    var lockStrictness: LockStrictness
        get() = LockStrictness.entries.getOrElse(p.getInt("lockStrictness", 1)) { LockStrictness.BALANCED }
        set(v) = p.edit().putInt("lockStrictness", v.ordinal).apply()

    /** True from Start until Stop, so an interruption can offer to resume. */
    var shouldListen: Boolean
        get() = p.getBoolean("shouldListen", false)
        set(v) = p.edit().putBoolean("shouldListen", v).apply()

    /**
     * Only this app's own "Tap to start again" notification carries this, so another app opening the
     * screen can't switch the microphone on.
     */
    val resumeKey: String
        get() = p.getString("resumeKey", null)
            ?: java.util.UUID.randomUUID().toString().also { p.edit().putString("resumeKey", it).apply() }

    companion object {
        const val DEFAULT_PHRASE = "Clip that"
        const val BUFFER_SECONDS = 20
    }
}
