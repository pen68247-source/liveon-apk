package com.liveon.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private val prefs by lazy { getSharedPreferences("liveon_prefs", Context.MODE_PRIVATE) }

    // Altere aqui se quiser deixar o link do seu servidor Render fixo no APK
    private val defaultUrl = "https://liveon-servidor.onrender.com"

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 101)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#101012"))
        }

        webView = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#101012"))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            webViewClient = WebViewClient()
            webChromeClient = WebChromeClient()
            addJavascriptInterface(OverlayBridge(), "AndroidOverlay")
        }

        root.addView(
            webView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )
        setContentView(root)

        val savedUrl = prefs.getString("server_url", defaultUrl)?.trim().orEmpty()
        if (savedUrl.isNotEmpty()) {
            webView.loadUrl(savedUrl)
        } else {
            showUrlPrompt()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val savedUrl = prefs.getString("server_url", defaultUrl)?.trim().orEmpty()
        if (savedUrl.isNotEmpty() && webView.url.isNullOrEmpty()) {
            webView.loadUrl(savedUrl)
        }
    }

    private fun showUrlPrompt() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 32, 48, 12)
        }
        val info = TextView(this).apply {
            text = "Cole o link do seu servidor LiveOn (ex: https://seu-app.onrender.com):"
            setTextColor(Color.LTGRAY)
            textSize = 14f
        }
        val input = EditText(this).apply {
            hint = "https://seu-app.onrender.com"
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            setText(prefs.getString("server_url", ""))
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
        }
        box.addView(info)
        box.addView(input)

        val dialog = AlertDialog.Builder(this)
            .setTitle("Conectar LiveOn")
            .setView(box)
            .setCancelable(false)
            .setPositiveButton("Salvar e abrir") { _, _ ->
                var url = input.text.toString().trim()
                if (url.isNotEmpty() && !url.startsWith("http://") && !url.startsWith("https://")) {
                    url = "https://$url"
                }
                if (url.isNotEmpty()) {
                    prefs.edit().putString("server_url", url).apply()
                    webView.loadUrl(url)
                } else {
                    showUrlPrompt()
                }
            }
            .create()
        dialog.show()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }

    inner class OverlayBridge {

        @JavascriptInterface
        fun hasPermission(): Boolean {
            return Settings.canDrawOverlays(this@MainActivity)
        }

        @JavascriptInterface
        fun requestPermission() {
            runOnUiThread {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
                Toast.makeText(
                    this@MainActivity,
                    "Ative \"Exibir sobre outros apps\" para o LiveOn",
                    Toast.LENGTH_LONG
                ).show()
            }
        }

        @JavascriptInterface
        fun startOverlay(targetUrl: String) {
            runOnUiThread {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    requestPermission()
                    return@runOnUiThread
                }
                val url = targetUrl.ifBlank {
                    prefs.getString("server_url", defaultUrl)?.trim().orEmpty()
                }
                if (url.isBlank()) {
                    showUrlPrompt()
                    return@runOnUiThread
                }
                val serviceIntent = Intent(this@MainActivity, FloatingOverlayService::class.java).apply {
                    putExtra(FloatingOverlayService.EXTRA_URL, url)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(serviceIntent)
                } else {
                    startService(serviceIntent)
                }
                // Minimiza para a tela inicial do celular deixando só a janela flutuante
                moveTaskToBack(true)
            }
        }

        @JavascriptInterface
        fun stopOverlay() {
            runOnUiThread {
                stopService(Intent(this@MainActivity, FloatingOverlayService::class.java))
            }
        }

        @JavascriptInterface
        fun changeServerUrl() {
            runOnUiThread { showUrlPrompt() }
        }
    }
}
