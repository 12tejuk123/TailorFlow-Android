package com.tailorflow.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.print.PrintAttributes
import android.print.PrintManager
import android.speech.tts.TextToSpeech
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.io.File
import java.util.Locale

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private lateinit var webView: WebView
    private var tts: TextToSpeech? = null
    private var ttsReady: Boolean = false
    private var pendingCallNumber: String? = null
    private val REQ_CALL_PHONE = 1001

    private val dataFile: File
        get() = File(filesDir, "tailorflow_local_db.json")

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        tts = TextToSpeech(this, this)

        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.allowContentAccess = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            addJavascriptInterface(AndroidBridge(), "AndroidBridge")
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    val uri = request?.url ?: return false
                    return handleExternalUri(uri)
                }

                @Deprecated("Deprecated in Java")
                override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                    if (url == null) return false
                    return handleExternalUri(Uri.parse(url))
                }
            }
        }

        setContentView(webView)
        webView.loadUrl("file:///android_asset/index.html")

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    finish()
                }
            }
        })
    }

    private fun handleExternalUri(uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
        return when {
            scheme == "tel" -> {
                makeSimCall(uri.schemeSpecificPart)
                true
            }
            scheme == "https" && (uri.host?.contains("wa.me") == true || uri.host?.contains("api.whatsapp.com") == true) -> {
                openWhatsApp(uri.toString())
                true
            }
            scheme == "http" || scheme == "https" || scheme == "mailto" -> {
                startActivity(Intent(Intent.ACTION_VIEW, uri))
                true
            }
            else -> false
        }
    }

    private fun formatIndianPhone(raw: String): String {
        val cleaned = raw.replace(Regex("[^\\d+]"), "")
        return if (cleaned.length == 10 && !cleaned.startsWith("+")) {
            "+91$cleaned"
        } else {
            cleaned
        }
    }

    private fun makeSimCall(rawNumber: String) {
        val phone = formatIndianPhone(rawNumber)
        if (phone.isEmpty()) {
            Toast.makeText(this, "Invalid phone number", Toast.LENGTH_SHORT).show()
            return
        }
        val uri = Uri.parse("tel:$phone")
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
            try {
                startActivity(Intent(Intent.ACTION_CALL, uri))
            } catch (e: Exception) {
                startActivity(Intent(Intent.ACTION_DIAL, uri))
            }
        } else {
            pendingCallNumber = phone
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CALL_PHONE), REQ_CALL_PHONE)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_CALL_PHONE) {
            val number = pendingCallNumber
            pendingCallNumber = null
            if (!number.isNullOrEmpty()) {
                val uri = Uri.parse("tel:$number")
                if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                    startActivity(Intent(Intent.ACTION_CALL, uri))
                } else {
                    startActivity(Intent(Intent.ACTION_DIAL, uri))
                }
            }
        }
    }

    private fun openWhatsApp(url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(this, "WhatsApp not installed on this phone", Toast.LENGTH_SHORT).show()
        }
    }

    private fun speakOffline(text: String, langCode: String) {
        if (!ttsReady || tts == null) {
            Toast.makeText(this, "Offline voice engine initializing...", Toast.LENGTH_SHORT).show()
            return
        }
        val locale = when {
            langCode.startsWith("mr") -> Locale("mr", "IN")
            langCode.startsWith("hi") -> Locale("hi", "IN")
            else -> Locale("en", "IN")
        }
        val res = tts?.setLanguage(locale)
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts?.setLanguage(Locale("en", "IN"))
        }
        tts?.setSpeechRate(0.95f)
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "tailorflow_notice")
    }

    private fun printCurrentPage(jobName: String) {
        val printManager = getSystemService(Context.PRINT_SERVICE) as PrintManager
        val adapter = webView.createPrintDocumentAdapter(jobName)
        printManager.print(jobName, adapter, PrintAttributes.Builder().build())
    }

    override fun onInit(status: Int) {
        ttsReady = (status == TextToSpeech.SUCCESS)
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }

    inner class AndroidBridge {
        @JavascriptInterface
        fun saveData(json: String): Boolean {
            return try {
                dataFile.writeText(json, Charsets.UTF_8)
                true
            } catch (e: Exception) {
                false
            }
        }

        @JavascriptInterface
        fun loadData(): String {
            return try {
                if (dataFile.exists()) dataFile.readText(Charsets.UTF_8) else ""
            } catch (e: Exception) {
                ""
            }
        }

        @JavascriptInterface
        fun callNumber(phone: String) {
            runOnUiThread { makeSimCall(phone) }
        }

        @JavascriptInterface
        fun openWhatsAppMessage(phone: String, message: String) {
            runOnUiThread {
                val clean = phone.replace(Regex("\\D"), "")
                val full = if (clean.length == 10) "91$clean" else clean
                val url = "https://wa.me/$full?text=${Uri.encode(message)}"
                openWhatsApp(url)
            }
        }

        @JavascriptInterface
        fun speak(text: String, lang: String) {
            runOnUiThread { speakOffline(text, lang) }
        }

        @JavascriptInterface
        fun printPage(title: String) {
            runOnUiThread { printCurrentPage(title.ifBlank { "TailorFlow_Document" }) }
        }


        @JavascriptInterface
        fun shareBackup(json: String, title: String) {
            runOnUiThread {
                try {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "application/json"
                        putExtra(Intent.EXTRA_SUBJECT, title.ifBlank { "TailorFlow_Backup" })
                        putExtra(Intent.EXTRA_TEXT, json)
                    }
                    startActivity(Intent.createChooser(shareIntent, "Save or Share TailorFlow Backup"))
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, "Could not open share sheet", Toast.LENGTH_SHORT).show()
                }
            }
        }

        @JavascriptInterface
        fun showToast(msg: String) {
            runOnUiThread { Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show() }
        }
    }
}
