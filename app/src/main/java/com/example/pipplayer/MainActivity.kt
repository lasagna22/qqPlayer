package com.qq.qqplayer

import android.app.AlertDialog
import android.app.PictureInPictureParams
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Message
import android.provider.Settings
import android.util.Rational
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebViewDatabase
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import java.io.ByteArrayInputStream
import java.net.URI

class MainActivity : AppCompatActivity(), ComponentCallbacks2 {

    private lateinit var rootLayout: FrameLayout
    private lateinit var tabBar: LinearLayout
    private lateinit var contentContainer: FrameLayout
    private lateinit var urlInput: EditText
    private lateinit var loadButton: Button
    private lateinit var newTabButton: Button
    private lateinit var pipButton: Button
    private lateinit var floatButton: Button
    private lateinit var clearDataButton: Button
    private lateinit var lockButton: Button

    private data class Tab(val webView: WebView, var title: String)
    private val tabs = mutableListOf<Tab>()
    private var activeTabIndex = 0

    private var fullScreenVideoView: View? = null
    private var fullScreenCallback: WebChromeClient.CustomViewCallback? = null

    private lateinit var prefs: SharedPreferences

    private var pageLocked = false

    private val lockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val locked = intent?.getBooleanExtra("locked", false) ?: false
            applyLockState(locked)
        }
    }

    private val blockedDomains = setOf(
        "doubleclick.net",
        "googleadservices.com",
        "googlesyndication.com",
        "adservice.google.com",
        "ads.tracker.net",
        "analytics.adcompany.org",
        "cdn.adnetwork.com"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("pip_player", Context.MODE_PRIVATE)

        rootLayout = FrameLayout(this)
        val mainLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val inputRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        urlInput = EditText(this).apply {
            hint = "Search or paste URL..."
            setSingleLine()
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        inputRow.addView(urlInput)
        loadButton = Button(this).apply {
            text = "Go"
            setOnClickListener {
                if (pageLocked) return@setOnClickListener
                val input = urlInput.text.toString().trim()
                if (input.isNotEmpty() && tabs.isNotEmpty()) {
                    tabs[activeTabIndex].webView.loadUrl(resolveInput(input))
                }
            }
        }
        inputRow.addView(loadButton)
        mainLayout.addView(inputRow)

        val tabScroll = HorizontalScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        tabBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tabScroll.addView(tabBar)
        mainLayout.addView(tabScroll)

        val tabActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        newTabButton = Button(this).apply {
            text = "+ New Tab"
            setOnClickListener {
                if (pageLocked) return@setOnClickListener
                addTab("about:blank", "New Tab")
            }
        }
        tabActions.addView(newTabButton)
        pipButton = Button(this).apply {
            text = "PiP"
            setOnClickListener { enterPip() }
        }
        tabActions.addView(pipButton)
        floatButton = Button(this).apply {
            text = "Float"
            setOnClickListener { startFloatingPlayer() }
        }
        tabActions.addView(floatButton)
        clearDataButton = Button(this).apply {
            text = "Clear Data"
            setOnClickListener { confirmClearData() }
        }
        tabActions.addView(clearDataButton)

        // Lock toggle in the main app
        lockButton = Button(this).apply {
            text = "Lock"
            setOnClickListener {
                val newState = !pageLocked
                applyLockState(newState)
                // Broadcast so the float view stays in sync if it is running
                sendBroadcast(Intent("com.example.pipplayer.LOCK_STATE").apply {
                    putExtra("locked", newState)
                    setPackage(packageName)
                })
            }
        }
        tabActions.addView(lockButton)

        mainLayout.addView(tabActions)

        contentContainer = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        mainLayout.addView(contentContainer)

        rootLayout.addView(mainLayout)
        setContentView(rootLayout)

        restoreTabs()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val builder = PictureInPictureParams.Builder().setAutoEnterEnabled(true)
            setPictureInPictureParams(builder.build())
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { handleBack() }
        })

        val filter = IntentFilter("com.example.pipplayer.LOCK_STATE")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(lockReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(lockReceiver, filter)
        }
    }

    /**
     * Applies the lock state to every UI element that can cause navigation,
     * and updates the lock button label. Called both by the local lock button
     * and by the broadcast receiver when the float view toggles the lock.
     */
    private fun applyLockState(locked: Boolean) {
        pageLocked = locked
        urlInput.isEnabled = !locked
        loadButton.isEnabled = !locked
        newTabButton.isEnabled = !locked
        lockButton.text = if (locked) "Unlock" else "Lock"
        if (locked) {
            Toast.makeText(this, "Page locked: navigation disabled", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "Page unlocked", Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { handleBack() }

    private fun handleBack() {
        if (tabs.isEmpty()) { finish(); return }
        val webView = tabs[activeTabIndex].webView
        if (webView.canGoBack()) webView.goBack() else finish()
    }

    private fun resolveInput(input: String): String {
        val trimmed = input.trim()
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://") ||
            trimmed.startsWith("file://") || trimmed.startsWith("about:")) {
            return trimmed
        }
        if (trimmed.contains(".") && !trimmed.contains(" ")) {
            return "https://$trimmed"
        }
        return "https://duckduckgo.com/?q=" + Uri.encode(trimmed)
    }

    private fun createWebView(): WebView {
        val webView = WebView(this)
        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.setSupportZoom(true)
        settings.userAgentString = "Mozilla/5.0 (Linux; Android 13; SM-S901B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/112.0.0.0 Mobile Safari/537.36"
        settings.setGeolocationEnabled(false)

        webView.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(
                view: WebView,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message
            ): Boolean {
                if (!isUserGesture) return false
                if (pageLocked) return false
                val newWebView = createWebView()
                val transport = resultMsg.obj as WebView.WebViewTransport
                transport.webView = newWebView
                resultMsg.sendToTarget()
                newWebView.loadUrl("about:blank")
                tabs.add(Tab(newWebView, "Popup"))
                contentContainer.addView(newWebView, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                ))
                switchToTab(tabs.size - 1)
                return true
            }

            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                if (fullScreenVideoView != null) { callback.onCustomViewHidden(); return }
                fullScreenVideoView = view
                fullScreenCallback = callback
                val rootContent = findViewById<FrameLayout>(android.R.id.content)
                if (rootContent.childCount > 0) rootContent.getChildAt(0).visibility = View.GONE
                rootContent.addView(view, FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                ))
                updatePipParams()
            }

            override fun onHideCustomView() {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isInPictureInPictureMode) return
                fullScreenVideoView?.let { view ->
                    val rootContent = findViewById<FrameLayout>(android.R.id.content)
                    rootContent.removeView(view)
                }
                fullScreenVideoView = null
                fullScreenCallback?.onCustomViewHidden()
                fullScreenCallback = null
                val rootContent = findViewById<FrameLayout>(android.R.id.content)
                if (rootContent.childCount > 0) rootContent.getChildAt(0).visibility = View.VISIBLE
                updatePipParams()
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                super.onReceivedTitle(view, title)
                val index = tabs.indexOfFirst { it.webView == view }
                if (index >= 0 && title != null) {
                    tabs[index].title = title
                    updateTabBar()
                }
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                return pageLocked
            }

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val url = request?.url?.toString() ?: return super.shouldInterceptRequest(view, request)
                if (isBlockedAd(url)) {
                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                view?.evaluateJavascript(getFingerprintMitigationJs(), null)
            }
        }
        return webView
    }

    private fun isBlockedAd(url: String): Boolean {
        return try {
            val host = URI(url).host ?: return false
            blockedDomains.any { blocked -> host == blocked || host.endsWith(".$blocked") }
        } catch (e: Exception) { false }
    }

    private fun addTab(url: String, title: String) {
        val webView = createWebView()
        webView.loadUrl(url)
        tabs.add(Tab(webView, title))
        contentContainer.addView(webView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
        switchToTab(tabs.size - 1)
    }

    private fun switchToTab(index: Int) {
        if (index < 0 || index >= tabs.size) return
        activeTabIndex = index
        tabs.forEachIndexed { i, tab ->
            tab.webView.visibility = if (i == index) View.VISIBLE else View.GONE
        }
        urlInput.setText(tabs[index].webView.url ?: "")
        updateTabBar()
    }

    private fun updateTabBar() {
        tabBar.removeAllViews()
        tabs.forEachIndexed { i, tab ->
            val tabButton = Button(this).apply {
                text = tab.title
                setOnClickListener { switchToTab(i) }
                setOnLongClickListener { showTabContextMenu(i); true }
            }
            tabBar.addView(tabButton)
        }
    }

    private fun showTabContextMenu(index: Int) {
        if (index < 0 || index >= tabs.size) return
        val tab = tabs[index]
        val options = arrayOf("Copy Link", "Edit URL", "Close Tab")
        AlertDialog.Builder(this)
            .setTitle(tab.title)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> copyLink(tab)
                    1 -> if (!pageLocked) editTabUrl(index)
                    2 -> closeTab(index)
                }
            }
            .show()
    }

    private fun copyLink(tab: Tab) {
        val url = tab.webView.url ?: return
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("URL", url))
        Toast.makeText(this, "Link copied", Toast.LENGTH_SHORT).show()
    }

    private fun editTabUrl(index: Int) {
        if (index < 0 || index >= tabs.size) return
        val tab = tabs[index]
        val input = EditText(this).apply {
            setText(tab.webView.url ?: "")
            setSingleLine()
        }
        AlertDialog.Builder(this)
            .setTitle("Edit URL")
            .setView(input)
            .setPositiveButton("Go") { _, _ ->
                val newUrl = input.text.toString().trim()
                if (newUrl.isNotEmpty()) tab.webView.loadUrl(resolveInput(newUrl))
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun closeTab(index: Int) {
        if (tabs.size <= 1) return
        val tab = tabs.removeAt(index)
        (tab.webView.parent as? ViewGroup)?.removeView(tab.webView)
        tab.webView.stopLoading()
        tab.webView.clearHistory()
        tab.webView.destroy()
        if (activeTabIndex >= tabs.size) activeTabIndex = tabs.size - 1
        switchToTab(activeTabIndex)
    }

    private fun confirmClearData() {
        AlertDialog.Builder(this)
            .setTitle("Clear all browsing data?")
            .setMessage("This will delete cookies, cache, history, form data, and local storage for all tabs. It cannot be undone.")
            .setPositiveButton("Clear") { _, _ -> clearAllData() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun clearAllData() {
        val cookieManager = CookieManager.getInstance()
        cookieManager.removeAllCookies(null)
        cookieManager.flush()

        for (tab in tabs) {
            tab.webView.clearCache(true)
            tab.webView.clearHistory()
            tab.webView.clearFormData()
            tab.webView.clearSslPreferences()
        }

        WebStorage.getInstance().deleteAllData()
        WebViewDatabase.getInstance(this).clearHttpAuthUsernamePassword()
        WebViewDatabase.getInstance(this).clearFormData()

        prefs.edit().remove("tabs").apply()
        Toast.makeText(this, "All browsing data cleared", Toast.LENGTH_SHORT).show()
    }

    private fun saveTabs() {
        val urls = JSONArray()
        for (tab in tabs) urls.put(tab.webView.url ?: "about:blank")
        prefs.edit().putString("tabs", urls.toString()).apply()
    }

    private fun restoreTabs() {
        val stored = prefs.getString("tabs", null)
        if (stored.isNullOrEmpty()) { addTab("about:blank", "Tab 1"); return }
        try {
            val arr = JSONArray(stored)
            if (arr.length() == 0) { addTab("about:blank", "Tab 1"); return }
            for (i in 0 until arr.length()) {
                val webView = createWebView()
                webView.loadUrl(arr.getString(i))
                tabs.add(Tab(webView, "Tab ${i + 1}"))
                contentContainer.addView(webView, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                ))
            }
            switchToTab(0)
        } catch (e: Exception) { addTab("about:blank", "Tab 1") }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            tabs.forEach { it.webView.onPause() }
        }
    }

    private fun getFingerprintMitigationJs(): String = """
        (function() {
            Object.defineProperty(navigator, 'webdriver', { get: () => false, configurable: true });
            Object.defineProperty(navigator, 'userAgent', {
                get: () => 'Mozilla/5.0 (Linux; Android 13; SM-S901B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/112.0.0.0 Mobile Safari/537.36',
                configurable: true
            });
            const originalGetImageData = CanvasRenderingContext2D.prototype.getImageData;
            CanvasRenderingContext2D.prototype.getImageData = function() {
                const data = originalGetImageData.apply(this, arguments);
                for (let i = 0; i < data.data.length; i += 4) {
                    data.data[i] = data.data[i] ^ (Math.random() * 2 | 0);
                }
                return data;
            };
            if (window.RTCPeerConnection) {
                window.RTCPeerConnection = function() { throw new Error('WebRTC disabled'); };
            }
            Object.defineProperty(document, 'hidden', { value: false, configurable: true });
            Object.defineProperty(document, 'visibilityState', { value: 'visible', configurable: true });
            document.dispatchEvent(new Event('visibilitychange'));
        })();
    """.trimIndent()

    private fun updatePipParams() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val builder = PictureInPictureParams.Builder().setAutoEnterEnabled(true)
            if (fullScreenVideoView != null) {
                val width = fullScreenVideoView!!.width
                val height = fullScreenVideoView!!.height
                if (width > 0 && height > 0) builder.setAspectRatio(Rational(width, height))
            }
            setPictureInPictureParams(builder.build())
        }
    }

    private fun enterPip() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val builder = PictureInPictureParams.Builder()
            val aspectRatio = if (fullScreenVideoView != null) {
                val width = fullScreenVideoView!!.width
                val height = fullScreenVideoView!!.height
                if (width > 0 && height > 0) Rational(width, height) else Rational(16, 9)
            } else Rational(16, 9)
            builder.setAspectRatio(aspectRatio)
            val sourceRectHint = Rect()
            val targetView = fullScreenVideoView ?: tabs[activeTabIndex].webView
            targetView.getGlobalVisibleRect(sourceRectHint)
            builder.setSourceRectHint(sourceRectHint)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) builder.setAutoEnterEnabled(true)
            enterPictureInPictureMode(builder.build())
        }
    }

    private fun startFloatingPlayer() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            startActivity(intent)
            Toast.makeText(this, "Grant overlay permission, then tap Float again", Toast.LENGTH_LONG).show()
            return
        }
        val url = tabs.getOrNull(activeTabIndex)?.webView?.url ?: return
        val serviceIntent = Intent(this, FloatingPlayerService::class.java).apply { putExtra("url", url) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(serviceIntent)
        else startService(serviceIntent)
    }

    override fun onPause() {
        super.onPause()
        saveTabs()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (!isInPictureInPictureMode) tabs.forEach { it.webView.onPause() }
        } else { tabs.forEach { it.webView.onPause() } }
    }

    override fun onResume() {
        super.onResume()
        tabs.forEach { it.webView.onResume() }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean, newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        val visibility = if (isInPictureInPictureMode) View.GONE else View.VISIBLE
        urlInput.visibility = visibility
        loadButton.visibility = visibility
        newTabButton.visibility = visibility
        pipButton.visibility = visibility
        floatButton.visibility = visibility
        clearDataButton.visibility = visibility
        lockButton.visibility = visibility
        tabBar.visibility = visibility
    }

    override fun onDestroy() {
        super.onDestroy()
        try { unregisterReceiver(lockReceiver) } catch (_: Exception) {}
        saveTabs()
        for (tab in tabs) {
            (tab.webView.parent as? ViewGroup)?.removeView(tab.webView)
            tab.webView.stopLoading()
            tab.webView.clearHistory()
            tab.webView.destroy()
        }
        tabs.clear()
    }
}
