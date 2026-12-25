package app.clipback.ui

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Insets
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import app.clipback.ListenService
import app.clipback.R
import app.clipback.Settings
import app.clipback.Status
import app.clipback.store.Clip
import app.clipback.store.ClipStore
import java.util.concurrent.Executors

/** One screen. [Main] hosts the pages and passes them lifecycle events. */
interface Page {
    val view: View
    val title: String?
    /** Pages opened on top of a tab get a back arrow and hide the tabs. */
    val sub: Boolean get() = false
    fun shown() {}
    fun hidden() {}
}

class MainActivity : Activity() {
    lateinit var settings: Settings
        private set
    lateinit var store: ClipStore
        private set
    val io = Executors.newSingleThreadExecutor()

    private lateinit var body: FrameLayout
    private lateinit var titleBar: LinearLayout
    private lateinit var tabs: LinearLayout
    private val stack = ArrayList<Page>()
    private var tab = 0
    private var visible = false
    private var afterPermission: (() -> Unit)? = null
    private var exporting: Clip? = null
    private var back: Any? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        settings = Settings(this)
        store = ClipStore(this)
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        titleBar = row { setPadding(dp(8), dp(8), dp(20), dp(4)); minimumHeight = dp(60) }
        body = FrameLayout(this)
        tabs = row { setBackgroundColor(getColor(R.color.surface)) }
        val root = column {
            addView(titleBar, lp())
            addView(body, lp(MATCH, 0, 1f))
            addView(tabs, lp())
        }
        root.setBackgroundColor(getColor(R.color.bg))
        root.setOnApplyWindowInsetsListener { _, w -> applyInsets(w); w }
        setContentView(root)
        tab = state?.getInt("tab") ?: 0
        openTab(tab)
        when (state?.getString("sub")) {
            "phrase" -> push(PhrasePage(this))
            "lock" -> push(VoiceLockPage(this))
        }
        if (state == null) handle(intent)
    }

    @Suppress("DEPRECATION")
    private fun applyInsets(w: WindowInsets) {
        val i = if (Build.VERSION.SDK_INT >= 30) {
            w.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
        } else Insets.of(w.systemWindowInsetLeft, w.systemWindowInsetTop, w.systemWindowInsetRight, w.systemWindowInsetBottom)
        titleBar.setPadding(dp(8) + i.left, dp(8) + i.top, dp(20) + i.right, dp(4))
        body.setPadding(i.left, 0, i.right, if (tabs.visibility == View.VISIBLE) 0 else i.bottom)
        tabs.setPadding(i.left, 0, i.right, i.bottom)
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handle(intent) }

    private fun handle(i: Intent?) {
        when (i?.action) {
            LIBRARY -> openTab(1)
            HOME -> openTab(0)
            RESUME -> { openTab(0); if (i.getStringExtra("key") == settings.resumeKey) startListening() }
        }
    }

    override fun onStart() { super.onStart(); visible = true; stack.lastOrNull()?.shown() }
    override fun onStop() { stack.lastOrNull()?.hidden(); visible = false; super.onStop() }
    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out)
        out.putInt("tab", tab)
        out.putString("sub", when (stack.getOrNull(1)) { is PhrasePage -> "phrase"; is VoiceLockPage, is TeachPage -> "lock"; else -> null })
    }
    override fun onDestroy() { io.shutdown(); super.onDestroy() }

    // Pages

    fun openTab(at: Int) {
        tab = at
        if (visible) stack.lastOrNull()?.hidden()
        stack.clear()
        stack += when (at) { 1 -> LibraryPage(this); 2 -> SettingsPage(this); else -> HomePage(this) }
        show()
    }

    fun push(p: Page) { if (visible) stack.last().hidden(); stack += p; show() }

    fun pop() {
        if (visible) stack.last().hidden()
        stack.removeAt(stack.size - 1)
        // Rebuild the page underneath so it shows whatever just changed.
        if (stack.size == 1) openTab(tab) else {
            val under = stack.removeAt(stack.size - 1)
            stack += if (under is VoiceLockPage) VoiceLockPage(this) else under
            show()
        }
    }

    private fun show() {
        val p = stack.last()
        currentFocus?.let { getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(it.windowToken, 0) }
        body.removeAllViews()
        body.addView(p.view, FrameLayout.LayoutParams(MATCH, MATCH))
        titleBar.removeAllViews()
        if (p.sub) titleBar.addView(iconButton(R.drawable.ic_back, "Back") { pop() }, lp(dp(48), dp(48)))
        titleBar.addView(text(p.title.orEmpty(), if (p.sub) 20f else 28f, bold = true).apply {
            isAccessibilityHeading = true
        }, lp(0, WRAP, 1f).margins(dp(if (p.sub) 4 else 14)))
        tabs.visibility = if (p.sub) View.GONE else View.VISIBLE
        drawTabs()
        body.rootWindowInsets?.let { applyInsets(it) }
        if (visible) p.shown()
        trapBack(p.sub || tab != 0)
    }

    private fun drawTabs() {
        tabs.removeAllViews()
        listOf(R.drawable.ic_mic to "Listen", R.drawable.ic_library to "Library", R.drawable.ic_settings to "Settings").forEachIndexed { i, (img, label) ->
            val on = i == tab
            tabs.addView(column {
                gravity = Gravity.CENTER
                minimumHeight = dp(68)
                addView(FrameLayout(context).apply {
                    if (on) background = shape(R.color.accent_soft, 16)
                    addView(icon(img, if (on) R.color.accent else R.color.ink2), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
                }, lp(dp(60), dp(32)))
                addView(text(label, 12.5f, if (on) R.color.ink else R.color.ink2, on).apply { gravity = Gravity.CENTER; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }, lp().margins(t = dp(3)))
                contentDescription = label
                isSelected = on
                background = press(null, 0)
                setOnClickListener { if (!on) openTab(i) }
                asButton()
            }, lp(0, WRAP, 1f))
        }
    }

    private fun goBack() { if (stack.size > 1) pop() else if (tab != 0) openTab(0) else finish() }

    private fun trapBack(trap: Boolean) {
        if (Build.VERSION.SDK_INT < 33) return
        val d = onBackInvokedDispatcher
        if (trap && back == null) {
            back = OnBackInvokedCallback { goBack() }.also { d.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, it) }
        } else if (!trap && back != null) {
            d.unregisterOnBackInvokedCallback(back as OnBackInvokedCallback)
            back = null
        }
    }

    @Deprecated("Used before Android 13")
    override fun onBackPressed() = goBack()

    // Actions shared by pages

    fun startListening() = withMic { ListenService.send(this, ListenService.START) }
    fun stopListening() = ListenService.send(this, ListenService.STOP)

    /** Applies changed settings to a session that is already running. */
    fun settingsChanged() { if (Status.mode != Status.Mode.OFF) ListenService.send(this, ListenService.RESTART) }

    fun withMic(then: () -> Unit) {
        val want = buildList {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33 && !settings.askedNotify && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                add(Manifest.permission.POST_NOTIFICATIONS)
                settings.askedNotify = true
            }
        }
        if (want.isEmpty()) return then()
        afterPermission = then
        requestPermissions(want.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(code: Int, names: Array<out String>, results: IntArray) {
        val then = afterPermission ?: return
        afterPermission = null
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) return then()
        if (results.isEmpty()) return
        if (!shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            ask("Microphone is off for ClipBack", "ClipBack can't hear anything without it. You can allow it in your phone's settings, under Permissions.", "Open settings") { openAppSettings() }
        } else toast("ClipBack needs the microphone to listen")
    }

    fun openAppSettings() = startActivity(Intent(ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))

    fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    fun ask(title: String, message: String, yes: String, act: () -> Unit) {
        AlertDialog.Builder(this).setTitle(title).setMessage(message)
            .setPositiveButton(yes) { _, _ -> act() }.setNegativeButton("Cancel", null).show()
    }

    fun share(clip: Clip) {
        val uri = store.uri(clip)
        val send = Intent(Intent.ACTION_SEND).setType(ClipStore.mime(clip.ext)).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = android.content.ClipData.newRawUri(null, uri)
        startActivity(Intent.createChooser(send, null))
    }

    fun export(clip: Clip) {
        exporting = clip
        launch(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(ClipStore.mime(clip.ext)).putExtra(Intent.EXTRA_TITLE, clip.name), EXPORT)
    }

    fun pickFolder() = launch(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).putExtra(Intent.EXTRA_LOCAL_ONLY, true), FOLDER)

    private fun launch(i: Intent, code: Int) {
        try { startActivityForResult(i, code) } catch (_: android.content.ActivityNotFoundException) { toast("This phone has no file picker") }
    }

    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        val uri = data?.data
        if (result != RESULT_OK || uri == null) return
        if (code == EXPORT) {
            val clip = exporting ?: return
            io.execute { val ok = store.copyTo(clip, uri); runOnUiThread { toast(if (ok) "Copy saved" else "Couldn't save the copy") } }
        } else if (code == FOLDER) {
            // Cloud drives also appear as folders. Only storage on the phone itself is accepted.
            if (uri.authority != "com.android.externalstorage.documents") {
                return ask("That folder isn't on your phone", "Clips saved there would be uploaded. Choose a folder on the phone instead.", "Choose again") { pickFolder() }
            }
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
                .onSuccess { settings.folder = uri.toString(); openTab(2) }
                .onFailure { toast("Android didn't allow that folder. Try another one") }
        }
    }

    fun folderLabel(): String = settings.folder?.let {
        runCatching { DocumentsContract.getTreeDocumentId(Uri.parse(it)).substringAfter(':').ifEmpty { "Phone storage" } + "/" + ClipStore.FOLDER }.getOrNull()
    } ?: "Inside the app (private)"

    companion object {
        const val HOME = "app.clipback.HOME"
        const val LIBRARY = "app.clipback.LIBRARY"
        const val RESUME = "app.clipback.RESUME"
        private const val EXPORT = 10
        private const val FOLDER = 11
    }
}
