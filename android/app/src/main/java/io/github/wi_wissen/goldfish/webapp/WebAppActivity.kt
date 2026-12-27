package io.github.wi_wissen.goldfish.webapp

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.admin.DevicePolicyManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.IntentFilter
import android.content.RestrictionsManager
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.os.Message
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.HttpAuthHandler
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SafeBrowsingResponse
import android.webkit.ServiceWorkerController
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.classroom.Blocks
import io.github.wi_wissen.goldfish.config.WebAddress
import io.github.wi_wissen.goldfish.ui.GuppyTheme
import io.github.wi_wissen.goldfish.ui.PageProblem
import io.github.wi_wissen.goldfish.ui.WebAppActions
import io.github.wi_wissen.goldfish.ui.WebAppScreen
import io.github.wi_wissen.goldfish.ui.WebAppState
import io.github.wi_wissen.goldfish.ui.hideSystemBars
import io.github.wi_wissen.goldfish.ui.showSystemBars
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.IOException

/**
 * One website in a window of its own, without controls, like an installed web app: Android's back gesture leads through
 * the pages and at the first one to the start screen, pulling down loads the page again. It shows the pages of the listed
 * websites and no others.
 *
 * Android asks about a page in three places, and none of them sees everything: before the navigation (not for forms
 * that are sent with POST), at the request (not after a redirect), and when a page starts. So [SiteRules] are asked in
 * all three.
 *
 * Runs in the process ":web" and must not touch the parts of the app (`context.graph`), which live in the main one.
 */
class WebAppActivity : ComponentActivity() {
    private lateinit var frame: FrameLayout

    /** The page of the window and above it those it has opened, for example to sign in. */
    private val views = mutableListOf<WebView>()

    /**
     * New ones without a page yet. They lie below the others until then, not invisible: an old WebView would take no
     * touches afterwards (seen with 83).
     */
    private val empty = mutableSetOf<WebView>()

    /** The page a person sees. */
    private val top: WebView? get() = views.lastOrNull { it !in empty }

    private var url = ""
    private var key = ""
    private var further = emptyList<String>()

    @Volatile
    private var rules = SiteRules("", emptyList(), emptyList(), emptyList())

    /** The last page that was asked for, to tell its errors from those of a picture. */
    @Volatile
    private var asked = ""

    private var state by mutableStateOf(WebAppState())
    private var dark by mutableStateOf<Boolean?>(null)
    private val messages = SnackbarHostState()
    private var message: Job? = null
    private var auth: HttpAuthHandler? = null
    private var files: ValueCallback<Array<Uri>>? = null
    private var full: Pair<View, WebChromeClient.CustomViewCallback>? = null
    private var slipped = 0L

    /** So often a page was asked for again that only WebView's own copy of the web filter still refused. */
    private var again = 0

    private val chooser = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        val clip = data?.clipData
        val chosen = if (clip != null) (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri } else listOfNotNull(data?.data)
        // Only what the file dialog hands out, never a path into this app.
        files?.onReceiveValue(chosen.filter { result.resultCode == RESULT_OK && it.scheme == "content" }.toTypedArray().ifEmpty { null })
        files = null
    }

    private val filterChanged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = readRules()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        frame = FrameLayout(this).apply { setBackgroundColor(Color.WHITE) }
        ServiceWorkerController.getInstance().serviceWorkerWebSettings.apply {
            allowContentAccess = false
            allowFileAccess = false
        }
        registerReceiver(filterChanged, IntentFilter(Intent.ACTION_APPLICATION_RESTRICTIONS_CHANGED))
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = back()
        })
        if (!read(intent)) return finishAndRemoveTask()
        openStart()
        setContent {
            val ground = state.color
            val night = dark ?: isSystemInDarkTheme()
            LaunchedEffect(ground, night) {
                val light = ground?.let(IconPicture::isLight) ?: !night
                WindowCompat.getInsetsController(window, window.decorView).run {
                    isAppearanceLightStatusBars = light
                    isAppearanceLightNavigationBars = light
                }
            }
            GuppyTheme(dark ?: isSystemInDarkTheme(), intent.getIntExtra(SEED, -1).takeIf { it >= 0 }) {
                WebAppScreen(state, actions, messages) { modifier -> AndroidView({ frame }, modifier) }
            }
        }
    }

    /** The same website was opened again: the window stays where it is, but the school may have changed its rules. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        read(intent)
    }

    private fun read(intent: Intent): Boolean {
        url = intent.getStringExtra(URL)?.takeIf { SiteRules.hostOf(it) != null } ?: return false
        key = WebAddress.key(url)
        further = intent.getStringArrayExtra(HOSTS).orEmpty().toList()
        dark = if (intent.hasExtra(DARK)) intent.getBooleanExtra(DARK, false) else null
        val name = intent.getStringExtra(NAME).orEmpty()
        val icon = IconPicture.rounded(SiteIcons.picture(this, name, key))
        state = state.copy(name = name, icon = icon.asImageBitmap(), color = state.color ?: SiteIcons.color(this, key))
        @Suppress("DEPRECATION") // the replacement takes no picture that was drawn
        setTaskDescription(ActivityManager.TaskDescription(name, icon))
        title = name // TalkBack reads it when the window opens
        readRules()
        return true
    }

    /** The web filter of the classroom stands in the managed configuration of this app, as in Chrome's. */
    private fun readRules() {
        val policy = getSystemService(RestrictionsManager::class.java).applicationRestrictions
        fun list(name: String) = policy?.getStringArray(Blocks.WEBVIEW + name).orEmpty().toList()
        rules = SiteRules(url, further, list("URLBlocklist"), list("URLAllowlist"))
        val shown = top?.url ?: return
        val filtered = rules.page(shown) == Verdict.FILTERED
        if (filtered && state.problem == null) {
            show(PageProblem.FILTERED)
        } else if (!filtered && state.problem == PageProblem.FILTERED) {
            reload()
        }
    }

    // --- The pages

    @SuppressLint("SetJavaScriptEnabled") // the websites of a school need it; no part of this app is reachable from it
    private fun newView(): WebView = PageView(this, { state = state.copy(pull = it) }, ::reload).apply {
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            safeBrowsingEnabled = true
            setGeolocationEnabled(false)
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
        }
        // As in a browser: sign-ins and videos of a listed website may sit in a frame.
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        webViewClient = Pages()
        webChromeClient = Windows()
        setDownloadListener { address, agent, disposition, type, _ -> download(address, agent, disposition, type) }
    }

    private fun openStart() {
        views.reversed().forEach(::drop)
        state = state.copy(splash = true)
        val view = try {
            newView()
        } catch (e: RuntimeException) {
            // The web view is an app of its own. While Android updates it, or if somebody has removed it, there is none.
            Log.w("Guppy", "no web view: ${e.javaClass.simpleName}")
            return show(PageProblem.NO_WEB_VIEW)
        }
        add(view)
        load(view, url)
    }

    private fun load(view: WebView, address: String) {
        state = state.copy(problem = null)
        when (rules.page(address)) {
            Verdict.OPEN -> {
                view.loadUrl(address)
                watch()
            }
            Verdict.FILTERED -> show(PageProblem.FILTERED)
            else -> show(PageProblem.FOREIGN)
        }
    }

    /**
     * With the internet blocked, or behind a bad Wi-Fi, nothing answers for minutes. Then the window says so. If the page
     * comes after all, it is shown.
     */
    private fun watch() {
        waiting?.cancel()
        waiting = lifecycleScope.launch {
            delay(PATIENCE_MS)
            show(PageProblem.OFFLINE)
        }
    }

    private var waiting: Job? = null

    private fun add(view: WebView) {
        views += view
        closeMenus()
        frame.addView(view, if (view in empty) 0 else -1, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        readTopOnly()
    }

    private fun drop(view: WebView) {
        views -= view
        empty -= view
        frame.removeView(view)
        view.destroy()
        readTopOnly()
    }

    /** TalkBack must not read a page that lies below another one. */
    private fun readTopOnly() {
        val top = top
        views.forEach {
            it.importantForAccessibility = if (it === top) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
    }

    private val actions = WebAppActions(
        again = ::reload,
        signIn = { user, password ->
            auth?.proceed(user, password)
            endSignIn()
        },
        cancelSignIn = {
            auth?.cancel()
            endSignIn()
        },
    )

    private fun endSignIn() {
        auth = null
        state = state.copy(asking = null)
    }

    private fun back() {
        val top = top
        when {
            full != null -> endFullScreen()
            top?.canGoBack() == true -> {
                state = state.copy(problem = null)
                top.goBack()
            }
            top != null && views.indexOf(top) > 0 -> drop(top)
            // Not only out of the way: below it could be another app.
            else -> startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun reload() {
        val top = top ?: return openStart()
        val address = top.url?.takeIf { it != SiteRules.BLANK && rules.page(it) == Verdict.OPEN }
        state = state.copy(problem = null)
        // After an error WebView would show its own page again.
        if (address == null) {
            load(top, asked.takeIf { rules.page(it) == Verdict.OPEN } ?: url)
        } else {
            state = state.copy(reloading = true)
            top.reload()
            watch()
        }
    }

    @SuppressLint("RestrictedApi") // public in Android; only the one of androidx in between is marked
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val again = event.keyCode == KeyEvent.KEYCODE_F5 || event.keyCode == KeyEvent.KEYCODE_REFRESH || event.keyCode == KeyEvent.KEYCODE_R && event.isCtrlPressed
        if (!again) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_UP) reload()
        return true
    }

    private fun show(problem: PageProblem) {
        waiting?.cancel()
        state = state.copy(problem = problem, splash = false, reloading = false)
    }

    /** Something the browser can do and this window cannot. The way there is shown only where it is open anyway. */
    private fun tellMissing(text: Int) {
        val page = top?.url?.takeIf { rules.page(it) == Verdict.OPEN } ?: url
        val browser = Intent(Intent.ACTION_VIEW, Uri.parse(page)).addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val possible = !inKiosk && rules.page(page) == Verdict.OPEN && browser.resolveActivity(packageManager) != null
        tell(getString(text), if (possible) getString(R.string.web_in_browser) else null) {
            runCatching { startActivity(browser) }.onFailure { tell(getString(R.string.start_app_failed)) }
        }
    }

    private val inKiosk get() = getSystemService(ActivityManager::class.java).lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE

    /** Selected text could be sent to other apps, or searched for in the browser. Some of them would open in this very window. */
    private fun closeMenus() = views.forEach { view ->
        view.settings.disabledActionModeMenuItems =
            if (inKiosk) WebSettings.MENU_ITEM_SHARE or WebSettings.MENU_ITEM_WEB_SEARCH or WebSettings.MENU_ITEM_PROCESS_TEXT else WebSettings.MENU_ITEM_NONE
    }

    private fun tell(text: String, action: String? = null, onAction: () -> Unit = {}) {
        message?.cancel()
        message = lifecycleScope.launch {
            val duration = if (action == null) SnackbarDuration.Short else SnackbarDuration.Long
            if (messages.showSnackbar(text, action, duration = duration) == SnackbarResult.ActionPerformed) onAction()
        }
    }

    /** Why a link does not open. */
    private fun refuse(address: String, verdict: Verdict) {
        val host = SiteRules.hostOf(address.removePrefix("blob:")).orEmpty()
        when {
            verdict == Verdict.FILTERED -> tell(getString(R.string.web_filtered))
            verdict == Verdict.NO_PAGE -> tell(getString(R.string.web_no_page))
            host == GOOGLE -> tellMissing(R.string.web_no_google)
            else -> tell(getString(R.string.web_not_part, host, state.name))
        }
    }

    private inner class Pages : WebViewClient() {
        /** Links, scripts and redirects. Not called for POST and, for frames, only with addresses that are not http. */
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val address = request.url.toString()
            if (!request.isForMainFrame) return SiteRules.hostOf(address) == null && rules.frame(address, true, null) != Verdict.OPEN
            val verdict = rules.page(address)
            if (verdict == Verdict.OPEN) {
                asked = address
                return false
            }
            refuse(address, verdict)
            closeIfEmpty(view)
            return true
        }

        /** Every request, also of forms and frames, but only the first address before a redirect. Not on the main thread. */
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val address = request.url.toString()
            val verdict = when {
                request.isForMainFrame -> rules.page(address)
                isFrame(request) -> rules.frame(address, request.hasGesture(), header(request, "Referer"))
                else -> return null
            }
            if (verdict == Verdict.OPEN) {
                if (request.isForMainFrame) asked = address
                return null
            }
            runOnUiThread {
                refuse(address, verdict)
                if (request.isForMainFrame) closeIfEmpty(view)
            }
            // "No content" leaves the page as it is.
            return WebResourceResponse("text/plain", "utf-8", 204, "No Content", emptyMap(), ByteArrayInputStream(ByteArray(0)))
        }

        private fun isFrame(request: WebResourceRequest): Boolean {
            val kind = header(request, "Sec-Fetch-Dest")
            if (kind != null) return kind in FRAMES
            // What Chromium sends for documents and for nothing else.
            return header(request, "Accept").orEmpty().startsWith("text/html,application/xhtml+xml")
        }

        private fun header(request: WebResourceRequest, name: String): String? =
            request.requestHeaders.entries.find { it.key.equals(name, ignoreCase = true) }?.value

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            val verdict = rules.page(url)
            if (verdict != Verdict.OPEN) return slippedThrough(view, url, verdict)
            if (url == SiteRules.BLANK) return
            PageFiles.prepare(view)
            if (empty.remove(view)) {
                view.bringToFront()
                view.requestFocus()
                readTopOnly()
            }
            state = state.copy(problem = null)
            auth?.cancel()
            endSignIn()
            // Google shows its refusal only in a web view, and does not say what helps.
            if (SiteRules.hostOf(url) == GOOGLE) tellMissing(R.string.web_no_google)
        }

        override fun onPageCommitVisible(view: WebView, url: String) {
            PageFiles.prepare(view)
            if (view !== top) return
            waiting?.cancel()
            again = 0
            state = state.copy(splash = false)
            view.evaluateJavascript(THEME_COLOR) { answer ->
                val color = IconLinks.color(answer?.trim('"'))
                if (color != null && view === top) state = state.copy(color = color)
            }
        }

        override fun onPageFinished(view: WebView, url: String) {
            if (view === top) state = state.copy(splash = false, reloading = false)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame || state.problem != null) return
            if (error.description?.contains(BY_POLICY) != true) return show(PageProblem.OFFLINE)
            show(PageProblem.FILTERED)
            // A newer WebView also follows the web filter itself, but hears of a change a moment later than this window.
            if (rules.page(request.url.toString()) == Verdict.OPEN && again < MAX_AGAIN) {
                again++
                view.postDelayed({ if (state.problem == PageProblem.FILTERED && view in views) load(view, request.url.toString()) }, AGAIN_MS / 5)
            }
        }

        /** Never passed over: in a school network everybody could stand in between. */
        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            if (SiteRules.hostOf(error.url) == SiteRules.hostOf(asked)) show(PageProblem.CERTIFICATE)
        }

        override fun onSafeBrowsingHit(view: WebView, request: WebResourceRequest, threatType: Int, callback: SafeBrowsingResponse) {
            callback.backToSafety(false)
            tell(getString(R.string.web_dangerous))
        }

        override fun onReceivedHttpAuthRequest(view: WebView, handler: HttpAuthHandler, host: String, realm: String?) {
            auth?.cancel()
            // A picture or frame from elsewhere must not ask for passwords.
            if (!rules.isOwn(host)) return handler.cancel()
            auth = handler
            state = state.copy(asking = host)
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            endFullScreen()
            openStart()
            return true
        }
    }

    /** A page that came by a way Android does not ask about, such as the redirect of a form. */
    private fun slippedThrough(view: WebView, address: String, verdict: Verdict) {
        view.stopLoading()
        refuse(address, verdict)
        val again = android.os.SystemClock.elapsedRealtime() - slipped < AGAIN_MS
        slipped = android.os.SystemClock.elapsedRealtime()
        when {
            views.indexOf(view) > 0 -> drop(view)
            again -> { // it would go round and round
                view.loadUrl(SiteRules.BLANK)
                show(PageProblem.FOREIGN)
            }
            view.canGoBack() -> view.goBack()
            else -> openStart()
        }
    }

    /** A new window that was to show a refused page, and nothing else, closes. */
    private fun closeIfEmpty(view: WebView) {
        if (view in empty) view.post { if (view in empty) drop(view) }
    }

    private inner class Windows : WebChromeClient() {
        /** For sign-ins, which talk to the page that opened them, and for links with a window of their own. */
        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            if (!isUserGesture || views.size >= MAX_VIEWS) return false
            val child = newView()
            empty += child
            add(child)
            (resultMsg.obj as WebView.WebViewTransport).webView = child
            resultMsg.sendToTarget()
            return true
        }

        override fun onCloseWindow(window: WebView) {
            if (views.indexOf(window) > 0) drop(window)
        }

        override fun onShowFileChooser(webView: WebView, filePathCallback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
            files?.onReceiveValue(null)
            files = filePathCallback
            // The file dialog that also has the drives of "Meine Dateien".
            val types = params.acceptTypes.orEmpty().flatMap { it.split(',') }.map(String::trim).filter { '/' in it }
            val open = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(types.singleOrNull() ?: "*/*")
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.mode == FileChooserParams.MODE_OPEN_MULTIPLE)
            // Endings such as ".pdf" have no type here. Then every file can be chosen; the page checks it anyway.
            if (types.size > 1 && types.size == params.acceptTypes.orEmpty().flatMap { it.split(',') }.size) open.putExtra(Intent.EXTRA_MIME_TYPES, types.toTypedArray())
            if (isOutOfUse(open)) {
                files = null
                filePathCallback.onReceiveValue(null) // as if nothing was chosen: the page can ask again
                tell(getString(R.string.web_no_files))
                return true
            }
            try {
                chooser.launch(open)
            } catch (_: ActivityNotFoundException) {
                files = null
                return false
            }
            return true
        }

        /** Guppy has no right to camera and microphone, and does not want one. */
        override fun onPermissionRequest(request: PermissionRequest) {
            request.deny()
            tellMissing(R.string.web_no_camera)
        }

        override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) = callback.invoke(origin, false, false)

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            endFullScreen()
            full = view to callback
            view.setBackgroundColor(Color.BLACK)
            (window.decorView as ViewGroup).addView(view, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            hideSystemBars()
        }

        override fun onHideCustomView() = endFullScreen()
    }

    private fun endFullScreen() {
        val (view, callback) = full ?: return
        full = null
        (window.decorView as ViewGroup).removeView(view)
        callback.onCustomViewHidden()
        showSystemBars()
    }

    // --- Files

    private val making = Mutex()

    private fun download(address: String, agent: String?, disposition: String?, type: String?) {
        empty.lastOrNull()?.let(::closeIfEmpty) // the window that was only opened for the file
        if (isOutOfUse(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"))) return tell(getString(R.string.web_no_files))
        val made = address.startsWith("blob:")
        val inAddress = address.startsWith("data:")
        if (!made && !inAddress && SiteRules.hostOf(address) == null) return tellMissing(R.string.web_download_impossible)
        tell(getString(R.string.web_downloading))
        lifecycleScope.launch {
            val done = try {
                val loader = PageDownload(applicationContext)
                if (made) {
                    // One after the other: a page holds one file ready at a time.
                    making.withLock {
                        val file = PageFiles.find(views.toList(), address) ?: return@launch tellMissing(R.string.web_download_impossible)
                        loader.keep(file.named, file.type, file.size) { at -> withContext(Dispatchers.Main) { file.read(at) } }
                    }
                } else {
                    loader.load(address, agent, disposition, type, if (inAddress) making.withLock { PageFiles.nameOf(views.toList(), address) } else null)
                }
            } catch (_: IOException) {
                return@launch tell(getString(R.string.web_download_failed))
            }
            val file = done.uri?.takeIf(::opens)
            tell(getString(R.string.web_downloaded, done.name), file?.let { getString(R.string.web_open) }) { file?.let(::openFile) }
        }
    }

    /**
     * While pupils have only certain apps and "Meine Dateien" is none of them, Android's file app is suspended. This
     * process sees no more of that rule. Android itself would show its own page about a suspended app.
     */
    private fun isOutOfUse(intent: Intent): Boolean =
        packageManager.resolveActivity(intent, 0)?.activityInfo?.applicationInfo?.let { it.flags and ApplicationInfo.FLAG_SUSPENDED != 0 } ?: false

    private fun view(file: Uri) = Intent(Intent.ACTION_VIEW).setDataAndType(file, contentResolver.getType(file))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)

    /** In the kiosk only an app that belongs to it, and Android's question which one never does. */
    private fun opens(file: Uri): Boolean = !inKiosk || view(file).resolveActivity(packageManager)
        ?.let { getSystemService(DevicePolicyManager::class.java).isLockTaskPermitted(it.packageName) } ?: false

    private fun openFile(file: Uri) {
        try {
            startActivity(view(file))
        } catch (_: ActivityNotFoundException) {
            tell(getString(R.string.files_no_app))
        } catch (_: SecurityException) {
            tell(getString(R.string.files_no_app))
        }
    }

    // --- The window

    override fun onStart() {
        super.onStart()
        views.forEach(WebView::onResume)
    }

    override fun onResume() {
        super.onResume()
        closeMenus()
    }

    override fun onStop() {
        views.forEach(WebView::onPause)
        CookieManager.getInstance().flush()
        super.onStop()
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(filterChanged) }
        files?.onReceiveValue(null)
        endFullScreen()
        views.reversed().forEach(::drop)
        super.onDestroy()
    }

    companion object {
        const val URL = "url"
        const val NAME = "name"
        const val HOSTS = "hosts"
        const val DARK = "dark"

        /** The colour of the theme, 0xRRGGBB. */
        const val SEED = "seed"
        private const val GOOGLE = "accounts.google.com"

        /** Only asks the page, like the developer tools of a browser would; nothing of this app is reachable from it. */
        private const val THEME_COLOR = "(function(){var m=document.querySelector('meta[name=theme-color]');return m?m.content:''})()"
        private const val MAX_VIEWS = 5
        private const val AGAIN_MS = 5_000L
        private const val MAX_AGAIN = 5
        private const val PATIENCE_MS = 20_000L

        /** Chromium's name of the error (net::ERR_BLOCKED_BY_ADMINISTRATOR); Android has no number for it. */
        private const val BY_POLICY = "BLOCKED_BY_ADMINISTRATOR"
        private val FRAMES = setOf("iframe", "frame", "object", "embed", "document")
    }
}
