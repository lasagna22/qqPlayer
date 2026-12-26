package com.qq.qqplayer

import android.app.AlertDialog
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentCallbacks2
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import androidx.core.app.NotificationCompat

class FloatingPlayerService : Service(), ComponentCallbacks2 {

    private lateinit var windowManager: WindowManager
    private lateinit var floatingView: FrameLayout
    private lateinit var webView: WebView
    private lateinit var layoutParams: WindowManager.LayoutParams
    private lateinit var bottomBar: LinearLayout
    private var menuView: View? = null
    private var fullscreenHandleBar: LinearLayout? = null

    private var windowWidth = 800
    private var windowHeight = 450
    private var pendingUrl: String = "about:blank"

    private var initialX = 0
    private var initialY = 0
    private var initialTouchX = 0f
    private var initialTouchY = 0f
    private var initialWidth = 0
    private var initialHeight = 0
    private var isResizing = false
    private var locked = false
    private var keyboardLocked = false

    private var tabTitles: ArrayList<String> = arrayListOf()
    private var tabUrls: ArrayList<String> = arrayListOf()
    private var activeTab = 0

    private val pinnableActions = listOf(
        "lock" to "🔒",
        "keyboard" to "⌨",
        "rotate" to "↻",
        "refresh" to "⟳",
        "back" to "←",
        "app" to "⌂",
        "copyurl" to "⎘",
        "newtab" to "＋"
    )
    private val pinnedActions = mutableSetOf("move", "resize")

    private var fullscreenView: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intent?.getStringExtra("url")?.let { pendingUrl = it }
        intent?.getStringArrayListExtra("tabTitles")?.let { tabTitles = it }
        intent?.getStringArrayListExtra("tabUrls")?.let { tabUrls = it }
        intent?.getIntExtra("activeTab", 0)?.let { activeTab = it }
        if (::webView.isInitialized) webView.loadUrl(pendingUrl) else createFloatingWindow()
        return START_NOT_STICKY
    }

    override fun onCreate() {
        super.onCreate()
        startForeground(1, createNotification())
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
    }

    private fun createNotification(): Notification {
        val channelId = "floating_player_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "Floating Player", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val returnIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(this, 0, returnIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, channelId)
            .setContentTitle("Floating Player Active")
            .setContentText("Tap to return to the app")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentIntent(pendingIntent)
            .build()
    }

    private fun createFloatingWindow() {
        floatingView = FrameLayout(this)
        val outerLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        webView = WebView(this)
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

        webView.isFocusable = true
        webView.isFocusableInTouchMode = true
        webView.setOnTouchListener { v, event ->
            if (event.action == MotionEvent.ACTION_DOWN && !v.hasFocus()) v.requestFocus()
            false
        }
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean = locked

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (url != null) {
                    sendBroadcast(Intent("com.qq.qqplayer.FLOAT_URL").apply {
                        putExtra("url", url); setPackage(packageName)
                    })
                }
            }
        }
        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                if (fullscreenView != null) { callback.onCustomViewHidden(); return }
                fullscreenView = view; fullscreenCallback = callback
                floatingView.addView(view, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
                view.bringToFront()
                val handleBar = LinearLayout(this@FloatingPlayerService).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setBackgroundColor(Color.argb(90, 0, 0, 0))
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT, 40).apply {
                        gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; setMargins(0, 0, 0, 4)
                    }
                }
                val fsMove = TextView(this@FloatingPlayerService).apply {
                    text = "✥"; setTextColor(Color.WHITE); textSize = 12f; gravity = Gravity.CENTER
                    setBackgroundColor(Color.argb(36, 255, 255, 255))
                    layoutParams = LinearLayout.LayoutParams(56, 40)
                    setOnTouchListener { _, e -> handleMoveTouch(e) }
                }
                handleBar.addView(fsMove)
                val fsResize = TextView(this@FloatingPlayerService).apply {
                    text = "⤡"; setTextColor(Color.WHITE); textSize = 12f; gravity = Gravity.CENTER
                    setBackgroundColor(Color.argb(36, 255, 255, 255))
                    layoutParams = LinearLayout.LayoutParams(56, 40)
                    setOnTouchListener { _, e -> handleResizeTouch(e) }
                }
                handleBar.addView(fsResize)
                floatingView.addView(handleBar); handleBar.bringToFront()
                fullscreenHandleBar = handleBar
            }
            override fun onHideCustomView() {
                fullscreenHandleBar?.let { floatingView.removeView(it) }
                fullscreenHandleBar = null
                fullscreenView?.let { floatingView.removeView(it) }
                fullscreenView = null; fullscreenCallback?.onCustomViewHidden(); fullscreenCallback = null
            }
        }
        outerLayout.addView(webView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.argb(200, 40, 40, 40))
            minimumHeight = 48
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
        }
        val waffleButton = Button(this).apply {
            text = "☰"; textSize = 16f; setPadding(4, 0, 4, 0)
            layoutParams = LinearLayout.LayoutParams(48, 48)
            setOnClickListener { toggleMenu() }
        }
        bottomBar.addView(waffleButton)
        rebuildActionButtons()

        outerLayout.addView(bottomBar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        floatingView.addView(outerLayout, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        layoutParams = WindowManager.LayoutParams(
            windowWidth, windowHeight,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        )
        layoutParams.gravity = Gravity.TOP or Gravity.START
        layoutParams.x = 100; layoutParams.y = 200
        layoutParams.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
        if (keyboardLocked) {
            layoutParams.flags = layoutParams.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        webView.loadUrl(pendingUrl)
        windowManager.addView(floatingView, layoutParams)
    }

    private fun rebuildActionButtons() {
        while (bottomBar.childCount > 1) bottomBar.removeViewAt(1)
        for (action in pinnedActions) {
            val symbol = when (action) {
                "move" -> "✥"
                "resize" -> "⤡"
                else -> pinnableActions.firstOrNull { it.first == action }?.second ?: "?"
            }
            val btn = Button(this).apply {
                text = symbol; textSize = 16f; setPadding(4, 0, 4, 0)
                layoutParams = LinearLayout.LayoutParams(48, 48)
            }
            when (action) {
                "move" -> btn.setOnTouchListener { _, e -> handleMoveTouch(e) }
                "resize" -> btn.setOnTouchListener { _, e -> handleResizeTouch(e) }
                else -> btn.setOnClickListener { performAction(action) }
            }
            bottomBar.addView(btn)
        }
    }

    private fun performAction(action: String) {
        when (action) {
            "move", "resize" -> { }
            "lock" -> toggleLock()
            "keyboard" -> toggleKeyboardLock()
            "rotate" -> sendBroadcast(Intent("com.qq.qqplayer.TOGGLE_ORIENTATION").apply { setPackage(packageName) })
            "refresh" -> webView.reload()
            "back" -> goBack()
            "app" -> {
                startActivity(Intent(this, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                })
                stopSelf()
            }
            "copyurl" -> webView.url?.let {
                getSystemService(android.content.ClipboardManager::class.java)
                    .setPrimaryClip(android.content.ClipData.newPlainText("URL", it))
                android.widget.Toast.makeText(this, "URL copied", android.widget.Toast.LENGTH_SHORT).show()
            }
            "newtab" -> webView.url?.let {
                sendBroadcast(Intent("com.qq.qqplayer.NEW_TAB_URL").apply {
                    putExtra("url", it); setPackage(packageName)
                })
                stopSelf()
            }
        }
    }

    private fun toggleMenu() {
        if (menuView != null) { windowManager.removeView(menuView); menuView = null; return }
        val menu = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(230, 20, 20, 20))
            setPadding(8, 8, 8, 8)
        }
        val items = listOf(
            Triple("tabs", "Tabs", "Switch to another tab"),
            Triple("pin", "Pin actions", "Choose which actions appear on the bar"),
            Triple("lock", if (locked) "Unlock" else "Lock", "Block navigation and redirects"),
            Triple("keyboard", if (keyboardLocked) "Unlock Keyboard" else "Lock Keyboard", "Stop the float from stealing the keyboard"),
            Triple("rotate", "Rotate", "Switch portrait and landscape"),
            Triple("refresh", "Refresh", "Reload the current page"),
            Triple("back", "Back", "Go back one page"),
            Triple("app", "App", "Return to the main app"),
            Triple("copyurl", "Copy URL", "Copy the current page URL"),
            Triple("newtab", "Open in New Tab", "Open this page in a new tab"),
            Triple("close", "Close", "Stop the floating player")
        )
        items.forEach { (key, title, subtitle) ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setPadding(16, 8, 16, 8)
                setOnClickListener {
                    windowManager.removeView(menu); menuView = null
                    when (key) {
                        "close" -> stopSelf()
                        "tabs" -> showTabsDialog()
                        "pin" -> showPinDialog()
                        "app" -> {
                            startActivity(Intent(this@FloatingPlayerService, MainActivity::class.java).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                            }); stopSelf()
                        }
                        "back" -> goBack()
                        "lock" -> toggleLock()
                        "keyboard" -> toggleKeyboardLock()
                        "rotate" -> sendBroadcast(Intent("com.qq.qqplayer.TOGGLE_ORIENTATION").apply { setPackage(packageName) })
                        "refresh" -> webView.reload()
                        "copyurl" -> performAction("copyurl")
                        "newtab" -> performAction("newtab")
                    }
                }
            }
            row.addView(TextView(this).apply { text = title; setTextColor(Color.WHITE); textSize = 13f })
            row.addView(TextView(this).apply { text = subtitle; setTextColor(0xFFAAAAAA.toInt()); textSize = 10f })
            menu.addView(row)
        }
        val menuParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = layoutParams.x + 16; y = layoutParams.y - 300 }
        windowManager.addView(menu, menuParams); menuView = menu
    }

    private fun showTabsDialog() {
        if (tabTitles.isEmpty()) return
        val dialog = AlertDialog.Builder(this)
            .setTitle("Tabs")
            .setSingleChoiceItems(tabTitles.toTypedArray(), activeTab) { _, which ->
                sendBroadcast(Intent("com.qq.qqplayer.SWITCH_TAB").apply {
                    putExtra("index", which); setPackage(packageName)
                })
                stopSelf()
            }
            .setNegativeButton("Cancel", null)
            .create()

        dialog.window?.setType(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                WindowManager.LayoutParams.TYPE_TOAST
        )
        dialog.show()
    }

    private fun showPinDialog() {
        val actions = pinnableActions.map { it.first }
        val labels = pinnableActions.map { "${it.second}  ${it.first}" }.toTypedArray()
        val checked = BooleanArray(actions.size) { actions[it] in pinnedActions }

        val dialog = AlertDialog.Builder(this)
            .setTitle("Pin actions to the bar")
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                if (isChecked) pinnedActions.add(actions[which])
                else pinnedActions.remove(actions[which])
            }
            .setPositiveButton("OK") { _, _ -> rebuildActionButtons() }
            .setNegativeButton("Cancel", null)
            .create()

        dialog.window?.setType(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                WindowManager.LayoutParams.TYPE_TOAST
        )
        dialog.show()
    }

    private fun showLinkMenu(anchor: View, url: String) {
        val popup = PopupMenu(this, anchor)
        popup.menu.add("Copy link").setOnMenuItemClickListener {
            getSystemService(android.content.ClipboardManager::class.java)
                .setPrimaryClip(android.content.ClipData.newPlainText("URL", url))
            android.widget.Toast.makeText(this, "Link copied", android.widget.Toast.LENGTH_SHORT).show()
            true
        }
        popup.menu.add("Open in new tab").setOnMenuItemClickListener {
            sendBroadcast(Intent("com.qq.qqplayer.NEW_TAB_URL").apply {
                putExtra("url", url); setPackage(packageName)
            }); stopSelf(); true
        }
        popup.show()
    }

    private fun handleMoveTouch(event: MotionEvent): Boolean {
        when (event.action and MotionEvent.ACTION_MASK) {
            MotionEvent.ACTION_DOWN -> {
                initialX = layoutParams.x; initialY = layoutParams.y
                initialTouchX = event.rawX; initialTouchY = event.rawY; return true
            }
            MotionEvent.ACTION_MOVE -> {
                layoutParams.x = initialX + (event.rawX - initialTouchX).toInt()
                layoutParams.y = initialY + (event.rawY - initialTouchY).toInt()
                windowManager.updateViewLayout(floatingView, layoutParams); return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> return true
        }
        return false
    }

    private fun handleResizeTouch(event: MotionEvent): Boolean {
        when (event.action and MotionEvent.ACTION_MASK) {
            MotionEvent.ACTION_DOWN -> {
                isResizing = true; initialWidth = layoutParams.width; initialHeight = layoutParams.height
                initialTouchX = event.rawX; initialTouchY = event.rawY; return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (isResizing) {
                    layoutParams.width = (initialWidth + (event.rawX - initialTouchX).toInt()).coerceIn(300, 1600)
                    layoutParams.height = (initialHeight + (event.rawY - initialTouchY).toInt()).coerceIn(200, 1200)
                    windowManager.updateViewLayout(floatingView, layoutParams)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { isResizing = false; return true }
        }
        return false
    }

    private fun toggleLock() {
        locked = !locked
        sendBroadcast(Intent("com.qq.qqplayer.LOCK_STATE").apply { putExtra("locked", locked); setPackage(packageName) })
    }

    private fun toggleKeyboardLock() {
        keyboardLocked = !keyboardLocked
        layoutParams.flags = if (keyboardLocked) layoutParams.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        else layoutParams.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        if (keyboardLocked) webView.clearFocus()
        windowManager.updateViewLayout(floatingView, layoutParams)
    }

    private fun goBack() { if (webView.canGoBack()) webView.goBack() }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN && ::webView.isInitialized) webView.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
        menuView?.let { windowManager.removeView(it) }
        if (::floatingView.isInitialized) windowManager.removeView(floatingView)
        if (::webView.isInitialized) {
            (webView.parent as? android.view.ViewGroup)?.removeView(webView)
            webView.stopLoading(); webView.clearHistory(); webView.destroy()
        }
    }
}
