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
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Message
import android.provider.Settings
import android.util.Rational
import android.view.Gravity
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
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import java.io.ByteArrayInputStream
import java.net.URI

class MainActivity : AppCompatActivity(), ComponentCallbacks2 {

    private lateinit var rootLayout: FrameLayout
    private lateinit var tabCountButton: Button
    private lateinit var actionButton: Button
    private lateinit var tabSwitcherOverlay: FrameLayout
    private lateinit var tabGrid: GridLayout
    private lateinit var contentContainer: FrameLayout
    private lateinit var urlInput: EditText
    private lateinit var loadButton: Button
    private lateinit var newTabButton: Button

    private data class Tab(val webView: WebView, var title: String, var url: String)
    private val tabs = mutableListOf<Tab>()
    private var activeTabIndex = 0

    private var fullScreenVideoView: View? = null
    private var fullScreenCallback: WebChromeClient.CustomViewCallback? = null

    private lateinit var prefs: SharedPreferences
    private var pageLocked = false

    private val lockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            applyLockState(intent?.getBooleanExtra("locked", false) ?: false)
        }
    }

    private val floatUrlReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val url = intent?.getStringExtra("url") ?: return
            if (tabs.isNotEmpty() && activeTabIndex in tabs.indices) {
                tabs[activeTabIndex].url = url
            }
        }
    }

    private val newTabUrlReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val url = intent?.getStringExtra("url") ?: return
            addTab(url, "Float")
        }
    }

    private val switchTabReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val index = intent?.getIntExtra("index", -1) ?: return
            if (index in tabs.indices) switchToTab(index)
        }
    }

    private val orientationReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            toggleOrientation()
        }
    }

    private val blockedDomains = setOf(
        "doubleclick.net", "googleadservices.com", "googlesyndication.com",
        "adservice.google.com", "ads.tracker.net", "analytics.adcompany.org",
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

        val tabActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tabCountButton = Button(this).apply {
            text = "Tabs: 1"
            setOnClickListener { showTabSwitcher() }
        }
        tabActions.addView(tabCountButton)
        newTabButton = Button(this).apply {
            text = "+ New Tab"
            setOnClickListener {
                if (pageLocked) return@setOnClickListener
                addTab("about:blank", "New Tab")
            }
        }
        tabActions.addView(newTabButton)
        actionButton = Button(this).apply {
            text = "Actions"
            setOnClickListener { showActionMenu(it) }
        }
        tabActions.addView(actionButton)
        mainLayout.addView(tabActions)

        contentContainer = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        mainLayout.addView(contentContainer)

        rootLayout.addView(mainLayout)
        setContentView(rootLayout)

        tabSwitcherOverlay = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(0xCC000000.toInt())
            visibility = View.GONE
        }

        val closeSwitcherButton = Button(this).apply {
            text = "Close"
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply { setMargins(16, 16, 16, 16) }
            setOnClickListener { hideTabSwitcher() }
        }
        tabSwitcherOverlay.addView(closeSwitcherButton)

        val scroll = ScrollView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        tabGrid = GridLayout(this).apply {
            columnCount = 2
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
            setPadding(24, 72, 24, 24)
        }
        scroll.addView(tabGrid)
        tabSwitcherOverlay.addView(scroll)
        rootLayout.addView(tabSwitcherOverlay)

        restoreTabs()
        updateTabCountButton()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val builder = PictureInPictureParams.Builder().setAutoEnterEnabled(true)
            setPictureInPictureParams(builder.build())
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (tabSwitcherOverlay.visibility == View.VISIBLE) {
                    hideTabSwitcher()
                } else {
                    handleBack()
                }
            }
        })

        val filter = IntentFilter("com.qq.qqplayer.LOCK_STATE")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(lockReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(lockReceiver, filter)
        }

        val floatFilter = IntentFilter("com.qq.qqplayer.FLOAT_URL")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(floatUrlReceiver, floatFilter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(floatUrlReceiver, floatFilter)
        }

        val newTabFilter = IntentFilter("com.qq.qqplayer.NEW_TAB_URL")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(newTabUrlReceiver, newTabFilter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(newTabUrlReceiver, newTabFilter)
        }

        val switchTabFilter = IntentFilter("com.qq.qqplayer.SWITCH_TAB")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(switchTabReceiver, switchTabFilter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(switchTabReceiver, switchTabFilter)
        }

        val orientFilter = IntentFilter("com.qq.qqplayer.TOGGLE_ORIENTATION")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(orientationReceiver, orientFilter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(orientationReceiver, orientFilter)
        }
    }

    private fun toggleOrientation() {
        val current = resources.configuration.orientation
        val target = if (current == Configuration.ORIENTATION_LANDSCAPE) {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
        requestedOrientation = target
    }

    private fun showActionMenu(anchor: View) {
        val popup = PopupMenu(this, anchor)
        popup.menu.add("PiP").setOnMenuItemClickListener {
            enterPip()
            true
        }
        popup.menu.add("Float").setOnMenuItemClickListener {
            startFloatingPlayer()
            true
        }
        popup.menu.add("Rotate").setOnMenuItemClickListener {
            toggleOrientation()
            true
        }
        popup.menu.add("Clear Data").setOnMenuItemClickListener {
            confirmClearData()
            true
        }
        popup.menu.add(if (pageLocked) "Unlock" else "Lock").setOnMenuItemClickListener {
            val newState = !pageLocked
            applyLockState(newState)
            sendBroadcast(Intent("com.qq.qqplayer.LOCK_STATE").apply {
                putExtra("locked", newState)
                setPackage(packageName)
            })
            true
        }
        popup.show()
    }

    private fun applyLockState(locked: Boolean) {
        pageLocked = locked
        urlInput.isEnabled = !locked
        loadButton.isEnabled = !locked
        newTabButton.isEnabled = !locked
        actionButton.text = if (locked) "Actions (Locked)" else "Actions"
        if (locked) Toast.makeText(this, "Page locked", Toast.LENGTH_SHORT).show()
        else Toast.makeText(this, "Page unlocked", Toast.LENGTH_SHORT).show()
    }

    private fun handleBack() {
        if (tabs.isEmpty()) { finish(); return }
        val webView = tabs[activeTabIndex].webView
        if (webView.canGoBack()) webView.goBack() else finish()
    }

    private fun resolveInput(input: String): String {
        val trimmed = input.trim()
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://") ||
            trimmed.startsWith("file://") || trimmed.startsWith("about:")) return trimmed
        if (trimmed.contains(".") && !trimmed.contains(" ")) return "https://$trimmed"
        return "https://duckduckgo.com/?q=" + Uri.encode(trimmed)
    }

    private fun showLinkMenu(anchor: View, url: String) {
        val popup = PopupMenu(this, anchor)
        popup.menu.add("Copy link").setOnMenuItemClickListener {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("URL", url))
            Toast.makeText(this, "Link copied", Toast.LENGTH_SHORT).show()
            true
        }
        popup.menu.add("Open link").setOnMenuItemClickListener {
            addTab(url, "Link")
            true
        }
        popup.menu.add("Open in new tab").setOnMenuItemClickListener {
            addTab(url, "Link")
            true
        }
        popup.show()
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

        webView.setOnLongClickListener { v ->
            val hit = webView.hitTestResult
            val linkUrl = when (hit.type) {
                WebView.HitTestResult.SRC_ANCHOR_TYPE,
                WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> hit.extra
                else -> null
            }
            if (linkUrl != null && !linkUrl.startsWith("javascript:")) {
                showLinkMenu(v, linkUrl)
                true
            } else false
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                if (!isUserGesture || pageLocked) return false
                val newWebView = createWebView()
                val transport = resultMsg.obj as WebView.WebViewTransport
                transport.webView = newWebView
                resultMsg.sendToTarget()
                newWebView.loadUrl("about:blank")
                tabs.add(Tab(newWebView, "Popup", "about:blank"))
                contentContainer.addView(newWebView, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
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
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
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
                    updateTabCountButton()
                }
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                return pageLocked
            }

            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                val url = request?.url?.toString() ?: return super.shouldInterceptRequest(view, request)
                if (isBlockedAd(url)) {
                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                val index = tabs.indexOfFirst { it.webView == view }
                if (index >= 0 && url != null) {
                    tabs[index].url = url
                    updateTabCountButton()
                }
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
        tabs.add(Tab(webView, title, url))
        contentContainer.addView(webView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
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
        updateTabCountButton()
    }

    private fun updateTabCountButton() {
        tabCountButton.text = "Tabs: ${tabs.size}"
    }

    private fun showTabSwitcher() {
        tabGrid.removeAllViews()
        tabs.forEachIndexed { index, tab ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(0xFF2A2A2A.toInt())
                setPadding(16, 16, 16, 16)
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(8, 8, 8, 8)
                }
            }
            val titleView = TextView(this).apply {
                text = tab.title
                setTextColor(0xFFFFFFFF.toInt())
                textSize = 14f
                maxLines = 2
            }
            card.addView(titleView)
            val urlView = TextView(this).apply {
                text = tab.url
                setTextColor(0xFFAAAAAA.toInt())
                textSize = 10f
                maxLines = 1
            }
            card.addView(urlView)

            card.setOnClickListener {
                switchToTab(index)
                hideTabSwitcher()
            }
            card.setOnLongClickListener {
                showTabCardMenu(card, index)
                true
            }
            tabGrid.addView(card)
        }
        tabSwitcherOverlay.visibility = View.VISIBLE
    }

    private fun hideTabSwitcher() {
        tabSwitcherOverlay.visibility = View.GONE
    }

    private fun showTabCardMenu(anchor: View, index: Int) {
        val tab = tabs[index]
        val popup = PopupMenu(this, anchor)
        popup.menu.add("Copy URL").setOnMenuItemClickListener {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("URL", tab.url))
            Toast.makeText(this, "URL copied", Toast.LENGTH_SHORT).show()
            true
        }
        popup.menu.add("Open in New Tab").setOnMenuItemClickListener {
            addTab(tab.url, tab.title)
            hideTabSwitcher()
            true
        }
        popup.menu.add("Close Tab").setOnMenuItemClickListener {
            closeTab(index)
            showTabSwitcher()
            true
        }
        popup.show()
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
            .setMessage("This will delete cookies, cache, history, form data, and local storage for all tabs.")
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
                val url = arr.getString(i)
                val webView = createWebView()
                webView.loadUrl(url)
                tabs.add(Tab(webView, "Tab ${i + 1}", url))
                contentContainer.addView(webView, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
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
        val serviceIntent = Intent(this, FloatingPlayerService::class.java).apply {
            putExtra("url", url)
            putStringArrayListExtra("tabTitles", ArrayList(tabs.map { it.title }))
            putStringArrayListExtra("tabUrls", ArrayList(tabs.map { it.url }))
            putExtra("activeTab", activeTabIndex)
        }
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
        val tab = tabs.getOrNull(activeTabIndex)
        if (tab != null && tab.url.isNotEmpty() && tab.webView.url != tab.url) {
            tab.webView.loadUrl(tab.url)
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        val visibility = if (isInPictureInPictureMode) View.GONE else View.VISIBLE
        urlInput.visibility = visibility
        loadButton.visibility = visibility
        tabCountButton.visibility = visibility
        newTabButton.visibility = visibility
        actionButton.visibility = visibility
    }

    override fun onDestroy() {
        super.onDestroy()
        try { unregisterReceiver(lockReceiver) } catch (_: Exception) {}
        try { unregisterReceiver(floatUrlReceiver) } catch (_: Exception) {}
        try { unregisterReceiver(newTabUrlReceiver) } catch (_: Exception) {}
        try { unregisterReceiver(switchTabReceiver) } catch (_: Exception) {}
        try { unregisterReceiver(orientationReceiver) } catch (_: Exception) {}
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
