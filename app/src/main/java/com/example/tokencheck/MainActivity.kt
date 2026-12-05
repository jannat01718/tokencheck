package com.example.tokencheck

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.http.SslError
import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.util.Log
import android.view.Gravity
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

private const val PORTAL_URL = "https://web.bpdbprepaid.gov.bd/en/token-check"
private const val METER_LENGTH = 12

// পেজ ঠিকমতো এলে true করে header/nav লুকানো যাবে।
private const val HIDE_CHROME = false

class MainActivity : Activity() {

    private var webView: WebView? = null
    private lateinit var input: EditText
    private lateinit var searchButton: Button
    private lateinit var progressBar: ProgressBar
    private lateinit var messageView: TextView
    private var meter = ""

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // ক্র্যাশ হলে কারণ সেভ হয়, পরের বার অ্যাপ খুললে স্ক্রিনে দেখায়
        val prefs = getSharedPreferences("diag", MODE_PRIVATE)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                prefs.edit().putString("crash", Log.getStackTraceString(e).take(2500)).commit()
            } catch (ignored: Throwable) {
            }
            previous?.uncaughtException(t, e)
        }

        val density = resources.displayMetrics.density
        fun px(v: Int) = (v * density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
        }

        // উপরের সারি: নম্বরের ঘর + সার্চ বাটন
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(12), px(12), px(12), px(8))
        }
        val digitsOnly = InputFilter { source, _, _, _, _, _ ->
            val filtered = source.filter { it in '0'..'9' }
            if (filtered.length == source.length) null else filtered
        }
        input = EditText(this).apply {
            hint = "১২ ডিজিটের মিটার নম্বর"
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            filters = arrayOf(digitsOnly, InputFilter.LengthFilter(METER_LENGTH))
        }
        searchButton = Button(this).apply {
            text = "সার্চ"
            isEnabled = false
        }
        row.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(
            searchButton,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        root.addView(
            row,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = android.view.View.GONE
        }
        root.addView(progressBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(4)))

        messageView = TextView(this).apply {
            setTextColor(Color.parseColor("#B3261E"))
            setPadding(px(12), px(6), px(12), px(6))
            setTextIsSelectable(true)
            visibility = android.view.View.GONE
        }
        root.addView(
            messageView,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        // ওয়েবভিউ নিচের বাকি পুরো জায়গা নেয়
        try {
            val wv = WebView(this)
            wv.settings.javaScriptEnabled = true
            wv.settings.domStorageEnabled = true
            wv.settings.useWideViewPort = true
            wv.settings.loadWithOverviewMode = true
            wv.settings.userAgentString = wv.settings.userAgentString.replace("; wv", "")
            wv.webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, newProgress: Int) {
                    progressBar.progress = newProgress
                    progressBar.visibility =
                        if (newProgress in 1..99) android.view.View.VISIBLE else android.view.View.GONE
                }
            }
            wv.webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                    showMessage(null)
                }

                override fun onReceivedError(
                    view: WebView, request: WebResourceRequest, err: WebResourceError
                ) {
                    if (request.isForMainFrame) showMessage("লোড হয়নি: ${err.description}")
                }

                override fun onReceivedHttpError(
                    view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse
                ) {
                    if (request.isForMainFrame) showMessage("সাইট এরর: HTTP ${errorResponse.statusCode}")
                }

                override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, e: SslError) {
                    handler.cancel()
                    showMessage("SSL সার্টিফিকেট সমস্যা, পেজ লোড হয়নি")
                }

                override fun onPageFinished(view: WebView, url: String?) {
                    view.evaluateJavascript(buildScript(meter), null)
                }
            }
            webView = wv
            root.addView(wv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        } catch (t: Throwable) {
            showMessage("WebView তৈরি হয়নি: ${t.javaClass.simpleName}: ${t.message}")
        }

        setContentView(root)

        // আগের ক্র্যাশের রিপোর্ট থাকলে দেখাও
        prefs.getString("crash", null)?.let {
            showMessage("আগেরবার ক্র্যাশ হয়েছিল:\n$it")
            prefs.edit().remove("crash").apply()
        }

        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                searchButton.isEnabled = (s?.length ?: 0) == METER_LENGTH
            }
        })
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                search()
                true
            } else false
        }
        searchButton.setOnClickListener { search() }
    }

    private fun search() {
        val text = input.text.toString()
        if (text.length != METER_LENGTH) return
        meter = text
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(input.windowToken, 0)
        input.clearFocus()
        showMessage(null)
        webView?.loadUrl(PORTAL_URL)
    }

    private fun showMessage(text: String?) {
        runOnUiThread {
            if (text == null) {
                messageView.visibility = android.view.View.GONE
            } else {
                messageView.text = text
                messageView.visibility = android.view.View.VISIBLE
            }
        }
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        val wv = webView
        if (wv != null && wv.canGoBack()) wv.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        webView?.destroy()
        super.onDestroy()
    }

    private fun buildScript(meter: String): String {
        val hide = if (HIDE_CHROME) {
            """
            document.querySelectorAll('header,nav,footer,.navbar').forEach(function(el){
              if(!el.querySelector('input')){ el.style.display='none'; }
            });
            """
        } else ""
        return """
            (function(){
              if(window.__tcTimer){ clearInterval(window.__tcTimer); }
              var tries=0;
              window.__tcTimer=setInterval(function(){
                $hide
                var i=document.querySelector('input[placeholder*="12 digit"]');
                if(i){
                  clearInterval(window.__tcTimer);
                  if(!i.value){
                    var set=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set;
                    set.call(i,'$meter');
                    i.dispatchEvent(new Event('input',{bubbles:true}));
                  }
                } else if(++tries>30){
                  clearInterval(window.__tcTimer);
                }
              },300);
            })();
        """.trimIndent()
    }
}
