package app.clipback.ui

import android.app.AlertDialog
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioFocusRequest
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.PopupMenu
import android.widget.SeekBar
import android.widget.TextView
import app.clipback.R
import app.clipback.Status
import app.clipback.store.Clip
import java.util.Date

class LibraryPage(private val main: MainActivity) : Page {
    override val title = "Library"

    private class Row(val header: String?, val clip: Clip?, val length: Long)

    private var rows = emptyList<Row>()
    private var loaded = false
    private var player: MediaPlayer? = null
    private var playing: Clip? = null
    private var focus: AudioFocusRequest? = null
    private val clock = Handler(Looper.getMainLooper())
    private val watcher: () -> Unit = { load() }

    private val list = ListView(main).apply {
        divider = null
        selector = main.getDrawable(android.R.color.transparent)
        clipToPadding = false
        setPadding(dp(12), 0, dp(12), dp(16))
        isVerticalScrollBarEnabled = false
    }
    private val empty = main.column(32) {
        gravity = Gravity.CENTER
        addView(context.text("No clips yet", 20f, bold = true).apply { gravity = Gravity.CENTER })
        addView(context.text("Start listening, then say “${main.settings.phrase}” right after something you want to keep.", 15f, R.color.ink2).apply { gravity = Gravity.CENTER }, lp().margins(t = dp(8)))
    }
    private lateinit var barTitle: TextView
    private lateinit var barTime: TextView
    private lateinit var barSeek: SeekBar
    private lateinit var barPlay: ImageButton
    private val bar = main.column {
        background = main.shape(R.color.surface, 22)
        setPadding(dp(8), dp(8), dp(8), dp(10))
        addView(context.row {
            barPlay = context.iconButton(R.drawable.ic_pause, "Pause", R.color.accent) { toggle() }
            addView(barPlay, lp(dp(48), dp(48)))
            barTitle = context.text("", 15f, bold = true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
            addView(barTitle, lp(0, WRAP, 1f).margins(dp(4)))
            barTime = context.text("", 13f, R.color.ink2)
            addView(barTime, lp(WRAP, WRAP))
            addView(context.iconButton(R.drawable.ic_close, "Close player", R.color.ink2) { stop() }, lp(dp(48), dp(48)))
        })
        barSeek = SeekBar(context).apply {
            contentDescription = "Position in clip"
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, at: Int, user: Boolean) { if (user) { player?.seekTo(at.toLong(), MediaPlayer.SEEK_CLOSEST); showTime() } }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {}
            })
        }
        addView(barSeek, lp(MATCH, dp(32)))
        visibility = View.GONE
    }
    private val adapter = object : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(at: Int) = rows[at]
        override fun getItemId(at: Int) = at.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(at: Int) = if (rows[at].clip == null) 0 else 1
        override fun areAllItemsEnabled() = false
        override fun isEnabled(at: Int) = false
        override fun getView(at: Int, old: View?, parent: ViewGroup): View {
            val r = rows[at]
            return if (r.clip == null) header(r.header!!) else clipRow(r.clip, r.length)
        }
    }

    override val view: View = main.column {
        addView(FrameLayout(context).apply { addView(list); addView(empty) }, lp(MATCH, 0, 1f))
        addView(bar, lp().margins(dp(12), dp(4), dp(12), dp(12)))
    }

    init { list.adapter = adapter; empty.visibility = View.GONE }

    private fun header(s: String) = main.text(s, 14f, R.color.ink2, true).apply {
        setPadding(dp(10), dp(18), dp(10), dp(6))
        isAccessibilityHeading = true
    }

    private fun clipRow(clip: Clip, length: Long): View = FrameLayout(main).apply {
        setPadding(0, 0, 0, dp(8))
        addView(context.row {
            val now = clip.key == playing?.key
            background = context.press(context.shape(if (now) R.color.accent_soft else R.color.surface, 20), 20)
            setPadding(dp(6), dp(8), dp(4), dp(8))
            val on = now && player?.isPlaying == true
            addView(context.iconButton(if (on) R.drawable.ic_pause else R.drawable.ic_play, (if (on) "Pause " else "Play ") + name(clip), R.color.accent) { play(clip) }, lp(dp(52), dp(52)))
            addView(context.column {
                addView(context.text(name(clip), 16f, bold = true).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
                val size = Formatter.formatShortFileSize(context, clip.bytes)
                val time = if (custom(clip)) time(clip) + "  ·  " else ""
                addView(context.text("$time${clock(length)}  ·  $size", 13.5f, R.color.ink2), lp().margins(t = dp(1)))
            }, lp(0, WRAP, 1f).margins(dp(6)))
            addView(context.iconButton(R.drawable.ic_more, "More for " + name(clip), R.color.ink2) { menu(it, clip) }, lp(dp(48), dp(48)))
            setOnClickListener { play(clip) }
        }, FrameLayout.LayoutParams(MATCH, WRAP))
    }

    private fun custom(c: Clip) = !Regex("Clip \\d{4}-\\d\\d-\\d\\d \\d\\d\\.\\d\\d\\.\\d\\d( \\(\\d+\\))?").matches(c.title)
    private fun time(c: Clip) = DateFormat.getTimeFormat(main).format(Date(c.time))
    private fun name(c: Clip) = if (custom(c)) c.title else "Clip at " + time(c)
    private fun clock(ms: Long): String { val s = (ms + 500) / 1000; return "%d:%02d".format(s / 60, s % 60) }

    override fun shown() { Status.watch(watcher); load() }
    override fun hidden() { Status.unwatch(watcher); stop() }

    private fun load() {
        main.io.execute {
            val clips = runCatching { main.store.list() }.getOrDefault(emptyList())
            val out = ArrayList<Row>()
            var day = ""
            for (c in clips) {
                val d = if (DateUtils.isToday(c.time)) "Today" else if (DateUtils.isToday(c.time + DateUtils.DAY_IN_MILLIS)) "Yesterday"
                else DateUtils.formatDateTime(main, c.time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY)
                if (d != day) { day = d; out += Row(d, null, 0) }
                out += Row(null, c, main.store.durationMs(c))
            }
            main.runOnUiThread {
                rows = out
                loaded = true
                empty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
                adapter.notifyDataSetChanged()
            }
        }
    }

    // Playback

    private fun play(clip: Clip) {
        if (clip.key == playing?.key) return toggle()
        stop()
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        try {
            player = MediaPlayer().apply {
                setAudioAttributes(attrs)
                if (clip.file != null) setDataSource(clip.file.path) else setDataSource(main, clip.doc!!)
                setOnCompletionListener { it.seekTo(0); drop(); sync() }
                prepare()
            }
        } catch (_: Exception) {
            player?.release(); player = null
            return main.toast("This clip won't play. It may have been moved or damaged")
        }
        playing = clip
        barTitle.text = name(clip)
        barSeek.max = player!!.duration
        bar.visibility = View.VISIBLE
        start(attrs)
    }

    private fun start(attrs: AudioAttributes) {
        val r = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener { if (it < 0) { player?.takeIf { p -> p.isPlaying }?.pause(); sync() } }.build()
        if (main.getSystemService(AudioManager::class.java).requestAudioFocus(r) == AudioManager.AUDIOFOCUS_REQUEST_FAILED) {
            main.toast("Something else is using the speaker")
        } else {
            focus = r
            player?.start()
        }
        sync()
    }

    private fun toggle() {
        val p = player ?: return
        if (p.isPlaying) { p.pause(); drop(); sync() } else start(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
    }

    private fun drop() { focus?.let { main.getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }; focus = null }

    private fun stop() {
        clock.removeCallbacksAndMessages(null)
        drop()
        Status.playing = false
        player?.release()
        player = null
        playing = null
        bar.visibility = View.GONE
        adapter.notifyDataSetChanged()
    }

    private fun sync() {
        val on = player?.isPlaying == true
        Status.playing = on
        barPlay.setImageResource(if (on) R.drawable.ic_pause else R.drawable.ic_play)
        barPlay.contentDescription = if (on) "Pause" else "Play"
        adapter.notifyDataSetChanged()
        showTime()
        clock.removeCallbacksAndMessages(null)
        if (on) clock.post(object : Runnable { override fun run() { showTime(); clock.postDelayed(this, 100) } })
    }

    private fun showTime() {
        val p = player ?: return
        barSeek.progress = p.currentPosition
        barTime.text = clock(p.currentPosition.toLong()) + " / " + clock(p.duration.toLong())
    }

    // Managing

    private fun menu(at: View, clip: Clip) = PopupMenu(main, at).apply {
        listOf("Share", "Save a copy", "Rename", "Delete").forEachIndexed { i, s -> menu.add(0, i, i, s) }
        setOnMenuItemClickListener {
            when (it.itemId) {
                0 -> main.share(clip)
                1 -> main.export(clip)
                2 -> rename(clip)
                3 -> main.ask("Delete this clip?", "“${name(clip)}” will be gone for good.", "Delete") {
                    if (clip.key == playing?.key) stop()
                    main.io.execute { val ok = main.store.delete(clip); main.runOnUiThread { if (!ok) main.toast("Couldn't delete it") }; load() }
                }
            }
            true
        }
        show()
    }

    private fun rename(clip: Clip) {
        val field = EditText(main).apply {
            setText(if (custom(clip)) clip.title else "")
            hint = name(clip)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setSelection(text.length)
        }
        val box = FrameLayout(main).apply { setPadding(dp(22), dp(8), dp(22), 0); addView(field) }
        val d = AlertDialog.Builder(main).setTitle("Rename clip").setView(box).setPositiveButton("Rename", null).setNegativeButton("Cancel", null).show()
        field.requestFocus()
        d.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val typed = field.text.toString()
            main.io.execute {
                val problem = main.store.rename(clip, typed)
                main.runOnUiThread { if (problem != null) field.error = problem else { stop(); d.dismiss(); load() } }
            }
        }
    }
}
