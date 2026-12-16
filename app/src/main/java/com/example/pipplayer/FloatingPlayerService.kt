package com.qq.qqplayer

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
import android.widget.TextView
import androidx.core.app.NotificationCompat

class FloatingPlayerService : Service(), ComponentCallbacks2 {

    private lateinit var windowManager: WindowManager
    private lateinit var floatingView: FrameLayout
    private lateinit var webView: WebView
    private lateinit var layoutParams: WindowManager.LayoutParams
    private lateinit var bottomBar: LinearLayout
    private lateinit var activeSlot: FrameLayout
    private lateinit var lockButton: Button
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
    private var activeControl: String = "move"

    private var fullscreenView: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intent?.getStringExtra("url")?.let { pendingUrl = it }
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
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean = locked

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (url != null) {
                    sendBroadcast(Intent("com.qq.qqplayer.FLOAT_URL").apply {
                        putExtra("url", url)
                        setPackage(packageName)
                    })
                }
            }
        }
        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                if (fullscreenView != null) {
                    callback.onCustomViewHidden()
                    return
                }
                fullscreenView = view
                fullscreenCallback = callback

                floatingView.addView(view, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                ))
                view.bringToFront()

                // Small bar at the very bottom of the overlay, under the video's
                // own control strip. Contains both handles side by side.
                val handleBar = LinearLayout(this@FloatingPlayerService).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setBackgroundColor(Color.argb(90, 0, 0, 0))
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT, 40
                    ).apply {
                        gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                        setMargins(0, 0, 0, 4)
                    }
                }

                val fsMoveHandle = TextView(this@FloatingPlayerService).apply {
                    text = "✥"
                    setTextColor(Color.WHITE)
                    textSize = 12f
                    gravity = Gravity.CENTER
                    setBackgroundColor(Color.argb(36, 255, 255, 255))
                    layoutParams = LinearLayout.LayoutParams(56, 40)
                    setOnTouchListener(object : View.OnTouchListener {
                        override fun onTouch(v: View, event: MotionEvent): Boolean {
                            return handleMoveTouch(event)
                        }
                    })
                }
                handleBar.addView(fsMoveHandle)

                val fsResizeHandle = TextView(this@FloatingPlayerService).apply {
                    text = "⤡"
                    setTextColor(Color.WHITE)
                    textSize = 12f
                    gravity = Gravity.CENTER
                    setBackgroundColor(Color.argb(36, 255, 255, 255))
                    layoutParams = LinearLayout.LayoutParams(56, 40)
                    setOnTouchListener(object : View.OnTouchListener {
                        override fun onTouch(v: View, event: MotionEvent): Boolean {
                            return handleResizeTouch(event)
                        }
                    })
                }
                handleBar.addView(fsResizeHandle)

                floatingView.addView(handleBar)
                handleBar.bringToFront()
                fullscreenHandleBar = handleBar
            }

            override fun onHideCustomView() {
                fullscreenHandleBar?.let { floatingView.removeView(it) }
                fullscreenHandleBar = null
                fullscreenView?.let { view ->
                    floatingView.removeView(view)
                }
                fullscreenView = null
                fullscreenCallback?.onCustomViewHidden()
                fullscreenCallback = null
            }
        }
        outerLayout.addView(webView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))

        bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.argb(200, 40, 40, 40))
            minimumHeight = 48
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
        }

        val waffleButton = Button(this).apply {
            text = "☰"
            textSize = 16f
            setPadding(12, 0, 12, 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, 48
            )
            setOnClickListener { toggleMenu() }
        }
        bottomBar.addView(waffleButton)

        activeSlot = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, 48
            )
        }
        bottomBar.addView(activeSlot)

        outerLayout.addView(bottomBar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        floatingView.addView(outerLayout, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))

        layoutParams = WindowManager.LayoutParams(
            windowWidth, windowHeight,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT
        )
        layoutParams.gravity = Gravity.TOP or Gravity.START
        layoutParams.x = 100
        layoutParams.y = 200

        renderActiveControl()
        webView.loadUrl(pendingUrl)
        windowManager.addView(floatingView, layoutParams)
    }

    private fun toggleMenu() {
        if (menuView != null) {
            windowManager.removeView(menuView)
            menuView = null
            return
        }
        val menu = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(230, 20, 20, 20))
            setPadding(8, 8, 8, 8)
        }
        val items = listOf(
            Triple("move", "Move", "Drag the ☰ handle"),
            Triple("resize", "Resize", "Drag the bar to resize"),
            Triple("lock", if (locked) "Unlock" else "Lock", "Block navigation"),
            Triple("back", "Back", "Go back one page"),
            Triple("app", "App", "Return to the main app"),
            Triple("close", "Close", "Stop the floating player")
        )
        items.forEach { (key, title, subtitle) ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(16, 8, 16, 8)
                setOnClickListener {
                    windowManager.removeView(menu)
                    menuView = null
                    when (key) {
                        "close" -> stopSelf()
                        "app" -> {
                            val intent = Intent(this@FloatingPlayerService, MainActivity::class.java).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                            }
                            startActivity(intent)
                            stopSelf()
                        }
                        "back" -> goBack()
                        "lock" -> toggleLock()
                        else -> setActiveControl(key)
                    }
                }
            }
            row.addView(TextView(this).apply {
                text = title
                setTextColor(Color.WHITE)
                textSize = 13f
            })
            row.addView(TextView(this).apply {
                text = subtitle
                setTextColor(0xFFAAAAAA.toInt())
                textSize = 10f
            })
            menu.addView(row)
        }
        val menuParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = layoutParams.x + 16
            y = layoutParams.y - 300
        }
        windowManager.addView(menu, menuParams)
        menuView = menu
    }

    private fun setActiveControl(control: String) {
        activeControl = control
        renderActiveControl()
    }

    private fun renderActiveControl() {
        activeSlot.removeAllViews()
        activeSlot.setOnTouchListener(null)

        when (activeControl) {
            "move" -> {
                activeSlot.addView(TextView(this).apply {
                    text = "Move"
                    setTextColor(Color.WHITE)
                    textSize = 11f
                    gravity = Gravity.CENTER
                    setPadding(12, 0, 12, 0)
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT, 48
                    )
                })
                activeSlot.setOnTouchListener(object : View.OnTouchListener {
                    override fun onTouch(v: View, event: MotionEvent): Boolean {
                        return handleMoveTouch(event)
                    }
                })
            }
            "resize" -> {
                activeSlot.addView(TextView(this).apply {
                    text = "⤡ Resize"
                    setTextColor(Color.WHITE)
                    textSize = 11f
                    gravity = Gravity.CENTER
                    setBackgroundColor(Color.argb(120, 255, 255, 255))
                    layoutParams = FrameLayout.LayoutParams(120, 48)
                })
                activeSlot.setOnTouchListener(object : View.OnTouchListener {
                    override fun onTouch(v: View, event: MotionEvent): Boolean {
                        return handleResizeTouch(event)
                    }
                })
            }
            "lock" -> {
                lockButton = Button(this).apply {
                    text = if (locked) "Unlock" else "Lock"
                    textSize = 10f
                    setPadding(8, 0, 8, 0)
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT, 48
                    )
                    setOnClickListener { toggleLock() }
                }
                activeSlot.addView(lockButton)
            }
            "back" -> {
                activeSlot.addView(Button(this).apply {
                    text = "Back"
                    textSize = 10f
                    setPadding(8, 0, 8, 0)
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT, 48
                    )
                    setOnClickListener { goBack() }
                })
            }
            "app" -> {
                activeSlot.addView(Button(this).apply {
                    text = "App"
                    textSize = 10f
                    setPadding(8, 0, 8, 0)
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT, 48
                    )
                    setOnClickListener {
                        val intent = Intent(this@FloatingPlayerService, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        }
                        startActivity(intent)
                        stopSelf()
                    }
                })
            }
        }
    }

    private fun handleMoveTouch(event: MotionEvent): Boolean {
        when (event.action and MotionEvent.ACTION_MASK) {
            MotionEvent.ACTION_DOWN -> {
                initialX = layoutParams.x
                initialY = layoutParams.y
                initialTouchX = event.rawX
                initialTouchY = event.rawY
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                layoutParams.x = initialX + (event.rawX - initialTouchX).toInt()
                layoutParams.y = initialY + (event.rawY - initialTouchY).toInt()
                windowManager.updateViewLayout(floatingView, layoutParams)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> return true
        }
        return false
    }

    private fun handleResizeTouch(event: MotionEvent): Boolean {
        when (event.action and MotionEvent.ACTION_MASK) {
            MotionEvent.ACTION_DOWN -> {
                isResizing = true
                initialWidth = layoutParams.width
                initialHeight = layoutParams.height
                initialTouchX = event.rawX
                initialTouchY = event.rawY
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (isResizing) {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    layoutParams.width = (initialWidth + dx).coerceIn(300, 1600)
                    layoutParams.height = (initialHeight + dy).coerceIn(200, 1200)
                    windowManager.updateViewLayout(floatingView, layoutParams)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isResizing = false
                return true
            }
        }
        return false
    }

    private fun toggleLock() {
        locked = !locked
        activeControl = "lock"
        if (::lockButton.isInitialized) {
            lockButton.text = if (locked) "Unlock" else "Lock"
        }
        sendBroadcast(Intent("com.qq.qqplayer.LOCK_STATE").apply {
            putExtra("locked", locked)
            setPackage(packageName)
        })
        renderActiveControl()
    }

    private fun goBack() {
        if (webView.canGoBack()) webView.goBack()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN && ::webView.isInitialized) {
            webView.onPause()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        menuView?.let { windowManager.removeView(it) }
        if (::floatingView.isInitialized) windowManager.removeView(floatingView)
        if (::webView.isInitialized) {
            (webView.parent as? android.view.ViewGroup)?.removeView(webView)
            webView.stopLoading()
            webView.clearHistory()
            webView.destroy()
        }
    }
}
