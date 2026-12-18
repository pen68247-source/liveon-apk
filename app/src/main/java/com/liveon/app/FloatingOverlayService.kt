package com.liveon.app

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.app.NotificationCompat
import kotlin.math.max
import kotlin.math.min

class FloatingOverlayService : Service() {

    companion object {
        const val EXTRA_URL = "extra_url"
        private const val CHANNEL_ID = "liveon_overlay_channel"
        private const val NOTIF_ID = 7001
    }

    private lateinit var windowManager: WindowManager
    private var rootView: FrameLayout? = null
    private var webView: WebView? = null
    private lateinit var layoutParams: WindowManager.LayoutParams

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIF_ID, buildNotification())
        val url = intent?.getStringExtra(EXTRA_URL).orEmpty()
        if (rootView == null) {
            createOverlayView(url)
        } else if (url.isNotEmpty()) {
            webView?.loadUrl(url)
        }
        return START_STICKY
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun createOverlayView(url: String) {
        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels

        val initialW = min(dp(290), screenW - dp(24))
        val initialH = min(dp(360), screenH - dp(120))

        layoutParams = WindowManager.LayoutParams(
            initialW,
            initialH,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (screenW - initialW) / 2
            y = dp(90)
        }

        val container = FrameLayout(this)

        val cardBg = GradientDrawable().apply {
            setColor(Color.argb(225, 16, 16, 20))
            cornerRadius = dp(16).toFloat()
            setStroke(dp(1), Color.argb(70, 255, 255, 255))
        }

        val vertical = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg
            clipToOutline = true
        }

        // Barra superior (arrastar + casinha vermelha + transparência)
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setBackgroundColor(Color.argb(120, 0, 0, 0))
        }

        // Casinha vermelha: fecha a janela flutuante e volta ao app normal
        val homeBtnBg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#EF4444"))
        }
        val homeBtn = TextView(this).apply {
            text = "⌂"
            setTextColor(Color.WHITE)
            textSize = 15f
            gravity = Gravity.CENTER
            background = homeBtnBg
            setOnClickListener {
                val openMain = Intent(this@FloatingOverlayService, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                startActivity(openMain)
                stopSelf()
            }
        }
        topBar.addView(homeBtn, LinearLayout.LayoutParams(dp(28), dp(28)))

        // Controle de transparência ao lado da casinha (35% a 100%)
        val opacityBar = SeekBar(this).apply {
            max = 65
            progress = 53 // 35 + 53 = 88%
            setPadding(dp(8), 0, dp(8), 0)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val alphaPct = (35 + progress) / 100f
                    cardBg.setColor(Color.argb((alphaPct * 255).toInt(), 16, 16, 20))
                    container.alpha = max(0.45f, 0.30f + alphaPct * 0.70f)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        val sliderLp = LinearLayout.LayoutParams(dp(110), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            leftMargin = dp(8)
        }
        topBar.addView(opacityBar, sliderLp)

        // Espaçador para arrastar
        val dragSpacer = View(this)
        topBar.addView(dragSpacer, LinearLayout.LayoutParams(0, dp(24), 1f))

        // Arrastar janela pela barra superior
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f

        topBar.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = layoutParams.x
                    startY = layoutParams.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    layoutParams.x = startX + (event.rawX - touchX).toInt()
                    layoutParams.y = startY + (event.rawY - touchY).toInt()
                    windowManager.updateViewLayout(rootView, layoutParams)
                    true
                }
                else -> false
            }
        }

        // WebView com o chat do LiveOn
        val wv = WebView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = WebViewClient()
            webChromeClient = WebChromeClient()
            if (url.isNotEmpty()) loadUrl(url)
        }
        webView = wv

        vertical.addView(topBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        vertical.addView(wv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        container.addView(
            vertical,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // Alça de redimensionar no canto inferior direito
        val resizeHandle = TextView(this).apply {
            text = "⤡"
            setTextColor(Color.argb(190, 255, 255, 255))
            textSize = 14f
            gravity = Gravity.BOTTOM or Gravity.END
            setPadding(dp(4), dp(4), dp(6), dp(4))
        }
        var rStartW = 0
        var rStartH = 0
        var rTouchX = 0f
        var rTouchY = 0f
        resizeHandle.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    rStartW = layoutParams.width
                    rStartH = layoutParams.height
                    rTouchX = event.rawX
                    rTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val maxW = min(dp(440), screenW - dp(12))
                    val maxH = min(dp(580), screenH - dp(40))
                    layoutParams.width = min(maxW, max(dp(190), rStartW + (event.rawX - rTouchX).toInt()))
                    layoutParams.height = min(maxH, max(dp(150), rStartH + (event.rawY - rTouchY).toInt()))
                    windowManager.updateViewLayout(rootView, layoutParams)
                    true
                }
                else -> false
            }
        }
        val resizeLp = FrameLayout.LayoutParams(dp(30), dp(30), Gravity.BOTTOM or Gravity.END)
        container.addView(resizeHandle, resizeLp)

        rootView = container
        windowManager.addView(container, layoutParams)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "LiveOn Flutuante",
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("LiveOn")
            .setContentText("Janela flutuante ativa")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        super.onDestroy()
        webView?.destroy()
        webView = null
        rootView?.let {
            try { windowManager.removeView(it) } catch (_: Exception) {}
        }
        rootView = null
    }
}
