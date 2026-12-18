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
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.app.NotificationCompat
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class FloatingOverlayService : Service() {

    companion object {
        const val EXTRA_URL = "extra_url"
        private const val CHANNEL_ID = "liveon_overlay_channel"
        private const val NOTIF_ID = 7001
        private const val PILL_HIDE_MS = 5000L
        private const val BUBBLE_SIZE_DP = 44
    }

    private lateinit var windowManager: WindowManager
    private var rootView: FrameLayout? = null
    private var chatPanel: LinearLayout? = null
    private var resizeHandleView: TextView? = null
    private var bubbleContainer: LinearLayout? = null
    private var giftPill: TextView? = null
    private var commentPill: TextView? = null
    private var webView: WebView? = null
    private lateinit var layoutParams: WindowManager.LayoutParams

    private val mainHandler = Handler(Looper.getMainLooper())
    private val hideCommentRunnable = Runnable { commentPill?.visibility = View.GONE }
    private val hideGiftRunnable = Runnable { giftPill?.visibility = View.GONE }

    private var isBubbleMode = false
    private var savedW = 0
    private var savedH = 0
    private var savedX = 0
    private var savedY = 0

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun statusBarHeight(): Int {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else dp(28)
    }

    private fun clampX(rawX: Int, viewW: Int): Int {
        val screenW = resources.displayMetrics.widthPixels
        return max(0, min(max(0, screenW - viewW), rawX))
    }

    private fun clampY(rawY: Int, viewH: Int): Int {
        val screenH = resources.displayMetrics.heightPixels
        val minY = statusBarHeight()
        return max(minY, min(max(minY, screenH - viewH), rawY))
    }

    private fun makeCircleOutline(view: View) {
        view.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, outline: Outline) {
                outline.setOval(0, 0, v.width, v.height)
            }
        }
        view.clipToOutline = true
    }

    private fun createCircularIconView(sizeDp: Int, borderDp: Int): FrameLayout {
        val frame = FrameLayout(this)
        val img = ImageView(this).apply {
            setImageResource(R.drawable.ic_launcher)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        makeCircleOutline(img)
        val pad = dp(borderDp)
        val imgLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ).apply {
            setMargins(pad, pad, pad, pad)
        }
        frame.addView(img, imgLp)

        val ring = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#101012"))
            setStroke(pad, Color.argb(240, 244, 63, 94))
        }
        frame.background = ring
        frame.layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        return frame
    }

    private fun alignBubblePillsToScreen() {
        val wrap = bubbleContainer ?: return
        val screenW = resources.displayMetrics.widthPixels
        val centerX = layoutParams.x + dp(BUBBLE_SIZE_DP) / 2
        wrap.gravity = if (centerX < screenW / 2) Gravity.START else Gravity.END
    }

    private fun giftEmoji(name: String): String {
        val k = name.lowercase()
        return when {
            k.contains("rose") || k.contains("rosa") -> "🌹"
            k.contains("tiktok") -> "🎵"
            k.contains("finger") || k.contains("heart") || k.contains("coração") -> "🫰"
            k.contains("ice") || k.contains("sorvete") -> "🍦"
            k.contains("perfume") -> "💐"
            k.contains("galaxy") || k.contains("galáxia") -> "🌌"
            k.contains("lion") || k.contains("leão") -> "🦁"
            else -> "🎁"
        }
    }

    private inner class LiveOnBridge {
        @JavascriptInterface
        fun onComment(author: String, text: String) {
            val cleanText = text.trim()
            if (cleanText.isEmpty()) return
            val cleanAuthor = author.trim().ifEmpty { "Usuário" }
            mainHandler.post {
                if (!isBubbleMode) return@post
                val pill = commentPill ?: return@post
                alignBubblePillsToScreen()
                val ssb = SpannableStringBuilder()
                val authorPart = "$cleanAuthor: "
                ssb.append(authorPart)
                ssb.setSpan(ForegroundColorSpan(Color.parseColor("#FFFFFF")), 0, authorPart.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                ssb.setSpan(StyleSpan(Typeface.BOLD), 0, authorPart.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                ssb.append(cleanText)
                pill.text = ssb
                pill.visibility = View.VISIBLE
                mainHandler.removeCallbacks(hideCommentRunnable)
                mainHandler.postDelayed(hideCommentRunnable, PILL_HIDE_MS)
            }
        }

        @JavascriptInterface
        fun onGift(author: String, giftName: String, qty: Int) {
            val cleanGift = giftName.trim().ifEmpty { "Presente" }
            val cleanAuthor = author.trim().ifEmpty { "Usuário" }
            val count = max(1, qty)
            val emoji = giftEmoji(cleanGift)
            mainHandler.post {
                if (!isBubbleMode) return@post
                val pill = giftPill ?: return@post
                alignBubblePillsToScreen()
                val ssb = SpannableStringBuilder()
                val prefix = "$emoji $cleanAuthor "
                ssb.append(prefix)
                ssb.setSpan(StyleSpan(Typeface.BOLD), 0, prefix.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                ssb.setSpan(ForegroundColorSpan(Color.WHITE), 0, prefix.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)

                val mid = "enviou $cleanGift "
                ssb.append(mid)
                ssb.setSpan(ForegroundColorSpan(Color.parseColor("#E4E4E7")), prefix.length, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)

                val comboStart = ssb.length
                val combo = "x$count"
                ssb.append(combo)
                ssb.setSpan(StyleSpan(Typeface.BOLD), comboStart, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                ssb.setSpan(ForegroundColorSpan(Color.parseColor("#FB7185")), comboStart, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)

                pill.text = ssb
                pill.visibility = View.VISIBLE
                mainHandler.removeCallbacks(hideGiftRunnable)
                mainHandler.postDelayed(hideGiftRunnable, PILL_HIDE_MS)
            }
        }
    }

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

    private fun enterBubbleMode() {
        if (isBubbleMode) return
        isBubbleMode = true
        savedW = layoutParams.width
        savedH = layoutParams.height
        savedX = layoutParams.x
        savedY = layoutParams.y

        chatPanel?.visibility = View.GONE
        resizeHandleView?.visibility = View.GONE
        giftPill?.visibility = View.GONE
        commentPill?.visibility = View.GONE
        alignBubblePillsToScreen()
        bubbleContainer?.visibility = View.VISIBLE

        layoutParams.width = WindowManager.LayoutParams.WRAP_CONTENT
        layoutParams.height = WindowManager.LayoutParams.WRAP_CONTENT
        rootView?.let { windowManager.updateViewLayout(it, layoutParams) }
    }

    private fun exitBubbleMode() {
        if (!isBubbleMode) return
        isBubbleMode = false
        mainHandler.removeCallbacks(hideCommentRunnable)
        mainHandler.removeCallbacks(hideGiftRunnable)

        bubbleContainer?.visibility = View.GONE
        giftPill?.visibility = View.GONE
        commentPill?.visibility = View.GONE
        chatPanel?.visibility = View.VISIBLE
        resizeHandleView?.visibility = View.VISIBLE

        layoutParams.width = savedW
        layoutParams.height = savedH
        layoutParams.x = clampX(savedX, savedW)
        layoutParams.y = clampY(savedY, savedH)
        rootView?.let { windowManager.updateViewLayout(it, layoutParams) }
    }

    private fun injectSocketHooks(wv: WebView?) {
        val js = """
            (function(){
              if (window.__liveOnBubbleHooked) return;
              window.__liveOnBubbleHooked = true;
              function attach(){
                if (typeof socket !== 'undefined' && socket && typeof socket.on === 'function') {
                  socket.on('live_chat', function(d){
                    try {
                      if (d && d.text && window.LiveOnBridge) {
                        var who = d.name || d.handle || 'Usuário';
                        window.LiveOnBridge.onComment(String(who), String(d.text));
                      }
                    } catch(e){}
                  });
                  socket.on('live_gift', function(g){
                    try {
                      if (g && window.LiveOnBridge) {
                        var who = g.handle ? ('@' + g.handle) : (g.name || 'Usuário');
                        var gName = g.giftName || 'Presente';
                        var qty = parseInt(g.qty || 1, 10) || 1;
                        window.LiveOnBridge.onGift(String(who), String(gName), qty);
                      }
                    } catch(e){}
                  });
                } else {
                  setTimeout(attach, 400);
                }
              }
              attach();
            })();
        """.trimIndent()
        wv?.evaluateJavascript(js, null)
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun createOverlayView(url: String) {
        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels

        val initialW = min(dp(260), screenW - dp(24))
        val initialH = min(dp(235), screenH - dp(80))
        savedW = initialW
        savedH = initialH
        savedX = dp(12)
        savedY = max(statusBarHeight(), dp(12))

        layoutParams = WindowManager.LayoutParams(
            initialW,
            initialH,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = savedX
            y = savedY
        }

        val container = FrameLayout(this)

        val cardBg = GradientDrawable().apply {
            setColor(Color.argb(215, 18, 18, 22))
            cornerRadius = dp(16).toFloat()
            setStroke(dp(1), Color.argb(65, 255, 255, 255))
        }

        val vertical = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg
            clipToOutline = true
        }
        chatPanel = vertical

        // WebView com o chat compacto do LiveOn
        val wv = WebView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            addJavascriptInterface(LiveOnBridge(), "LiveOnBridge")
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                    super.onPageFinished(view, finishedUrl)
                    injectSocketHooks(view)
                }
            }
            webChromeClient = WebChromeClient()
            if (url.isNotEmpty()) loadUrl(url)
        }
        webView = wv

        // Barra inferior fina estilo PRISM: opacidade -> casinha vermelha -> bolinha LiveOn -> espaço arrastar
        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(5), dp(30), dp(6))
            setBackgroundColor(Color.argb(110, 0, 0, 0))
        }

        val opacityBar = SeekBar(this).apply {
            max = 65
            progress = 49 // 35 + 49 = 84%
            setPadding(dp(4), 0, dp(6), 0)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val alphaPct = (35 + progress) / 100f
                    cardBg.setColor(Color.argb((alphaPct * 255).toInt(), 18, 18, 22))
                    vertical.alpha = max(0.45f, 0.30f + alphaPct * 0.70f)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        bottomBar.addView(opacityBar, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        // Casinha vermelha: volta para o app normal
        val homeBtnBg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#EF4444"))
        }
        val homeBtn = TextView(this).apply {
            text = "⌂"
            setTextColor(Color.WHITE)
            textSize = 13f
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
        val homeLp = LinearLayout.LayoutParams(dp(26), dp(26)).apply { leftMargin = dp(4) }
        bottomBar.addView(homeBtn, homeLp)

        // Bolinha do LiveOn (do lado direito da casinha): minimiza para bolinha flutuante
        val bubbleToggleBtn = createCircularIconView(sizeDp = 26, borderDp = 1).apply {
            setOnClickListener { enterBubbleMode() }
        }
        val toggleLp = LinearLayout.LayoutParams(dp(26), dp(26)).apply { leftMargin = dp(8) }
        bottomBar.addView(bubbleToggleBtn, toggleLp)

        // Arrastar janela pela barra inferior
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        bottomBar.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = layoutParams.x
                    startY = layoutParams.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val w = if (layoutParams.width > 0) layoutParams.width else (rootView?.width ?: 0)
                    val h = if (layoutParams.height > 0) layoutParams.height else (rootView?.height ?: 0)
                    layoutParams.x = clampX(startX + (event.rawX - touchX).toInt(), w)
                    layoutParams.y = clampY(startY + (event.rawY - touchY).toInt(), h)
                    windowManager.updateViewLayout(rootView, layoutParams)
                    true
                }
                else -> false
            }
        }

        vertical.addView(wv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        vertical.addView(bottomBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        container.addView(
            vertical,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        )

        // Alça discreta de redimensionar no canto inferior direito
        val resizeHandle = TextView(this).apply {
            text = "⤡"
            setTextColor(Color.argb(190, 255, 255, 255))
            textSize = 13f
            gravity = Gravity.BOTTOM or Gravity.END
            setPadding(dp(4), dp(4), dp(6), dp(5))
        }
        resizeHandleView = resizeHandle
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
                    val maxW = min(dp(420), screenW - dp(12))
                    val maxH = min(dp(500), screenH - dp(30))
                    layoutParams.width = min(maxW, max(dp(190), rStartW + (event.rawX - rTouchX).toInt()))
                    layoutParams.height = min(maxH, max(dp(135), rStartH + (event.rawY - rTouchY).toInt()))
                    windowManager.updateViewLayout(rootView, layoutParams)
                    true
                }
                else -> false
            }
        }
        container.addView(resizeHandle, FrameLayout.LayoutParams(dp(28), dp(28), Gravity.BOTTOM or Gravity.END))

        // Modo bolinha flutuante (menor: 44dp) + balões de rosa/presente e comentário alinhados dentro da tela
        val bubbleWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.START
            visibility = View.GONE
        }
        bubbleContainer = bubbleWrap

        val bubbleIcon = createCircularIconView(sizeDp = BUBBLE_SIZE_DP, borderDp = 2)
        var bStartX = 0
        var bStartY = 0
        var bTouchX = 0f
        var bTouchY = 0f
        var bMoved = false
        val tapSlop = dp(10)

        bubbleIcon.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    bStartX = layoutParams.x
                    bStartY = layoutParams.y
                    bTouchX = event.rawX
                    bTouchY = event.rawY
                    bMoved = false
                    true                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - bTouchX).toInt()
                    val dy = (event.rawY - bTouchY).toInt()
                    if (abs(dx) > tapSlop || abs(dy) > tapSlop) bMoved = true
                    val bw = rootView?.width?.takeIf { it > 0 } ?: dp(BUBBLE_SIZE_DP)
                    val bh = rootView?.height?.takeIf { it > 0 } ?: dp(BUBBLE_SIZE_DP)
                    layoutParams.x = clampX(bStartX + dx, bw)
                    layoutParams.y = clampY(bStartY + dy, bh)
                    alignBubblePillsToScreen()
                    windowManager.updateViewLayout(rootView, layoutParams)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!bMoved) exitBubbleMode()
                    true
                }
                else -> false
            }
        }
        bubbleWrap.addView(bubbleIcon, LinearLayout.LayoutParams(dp(BUBBLE_SIZE_DP), dp(BUBBLE_SIZE_DP)))

        // Balão de presente/rosa com combo (ex: 🌹 @ana enviou Rosa x5)
        val giftBg = GradientDrawable().apply {
            setColor(Color.argb(225, 34, 18, 26))
            cornerRadius = dp(14).toFloat()
            setStroke(dp(1), Color.argb(180, 244, 63, 94))
        }
        val gPill = TextView(this).apply {
            background = giftBg
            setTextColor(Color.WHITE)
            textSize = 11.5f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(10), dp(5), dp(10), dp(5))
            maxWidth = dp(215)
            visibility = View.GONE
            setOnClickListener { exitBubbleMode() }
        }
        giftPill = gPill
        val gLp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(5) }
        bubbleWrap.addView(gPill, gLp)

        // Balão de comentário (só comentários, sem "entrou na live")
        val pillBg = GradientDrawable().apply {
            setColor(Color.argb(215, 18, 18, 22))
            cornerRadius = dp(14).toFloat()
            setStroke(dp(1), Color.argb(80, 255, 255, 255))
        }
        val cPill = TextView(this).apply {
            background = pillBg
            setTextColor(Color.WHITE)
            textSize = 11.5f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(10), dp(5), dp(10), dp(5))
            maxWidth = dp(215)
            visibility = View.GONE
            setOnClickListener { exitBubbleMode() }
        }
        commentPill = cPill
        val cLp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(4) }
        bubbleWrap.addView(cPill, cLp)

        container.addView(
            bubbleWrap,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT)
        )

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
        mainHandler.removeCallbacksAndMessages(null)
        webView?.destroy()
        webView = null
        rootView?.let {
            try { windowManager.removeView(it) } catch (_: Exception) {}
        }
        rootView = null
    }
}

  
