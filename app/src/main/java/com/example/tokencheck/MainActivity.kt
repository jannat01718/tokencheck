package com.example.tokencheck

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

private const val PORTAL_URL = "https://web.bpdbprepaid.gov.bd/en/token-check"
private const val METER_LENGTH = 12

// পেজ ঠিকমতো এলে true করে header/nav লুকানো যাবে।
private const val HIDE_CHROME = false

private val mainHandler = Handler(Looper.getMainLooper())

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // ক্র্যাশ হলে স্ট্যাক ট্রেস সেভ করে রাখে, পরের বার অ্যাপ খুললে স্ক্রিনে দেখায়
        val prefs = getSharedPreferences("diag", MODE_PRIVATE)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                prefs.edit().putString("crash", Log.getStackTraceString(e).take(2500)).commit()
            } catch (ignored: Throwable) {
            }
            previous?.uncaughtException(t, e)
        }
        val lastCrash = prefs.getString("crash", null)

        setContent {
            MaterialTheme {
                App(lastCrash) { prefs.edit().remove("crash").apply() }
            }
        }
    }
}

@Composable
fun App(lastCrash: String?, onClearCrash: () -> Unit) {
    var input by rememberSaveable { mutableStateOf("") }
    var meter by rememberSaveable { mutableStateOf<String?>(null) }
    var key by rememberSaveable { mutableStateOf(0) }
    var crash by remember { mutableStateOf(lastCrash) }
    val focusManager = LocalFocusManager.current

    val submit: () -> Unit = {
        if (input.length == METER_LENGTH) {
            meter = input
            key++
            focusManager.clearFocus()
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input,
                onValueChange = { v ->
                    if (v.length <= METER_LENGTH && v.all { it in '0'..'9' }) input = v
                },
                label = { Text("১২ ডিজিটের মিটার নম্বর") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Search
                ),
                keyboardActions = KeyboardActions(onSearch = { submit() }),
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Button(enabled = input.length == METER_LENGTH, onClick = submit) { Text("সার্চ") }
        }

        crash?.let { trace ->
            Column(
                Modifier
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp)
            ) {
                Text(
                    "আগেরবার অ্যাপ ক্র্যাশ করেছিল (নিচের লেখা কপি করে পাঠান):",
                    color = MaterialTheme.colorScheme.error
                )
                SelectionContainer {
                    Text(trace, style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = { crash = null; onClearCrash() }) { Text("মুছুন") }
            }
        }

        meter?.let { Portal(it, key) }
    }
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

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun Portal(meter: String, key: Int) {
    val current by rememberUpdatedState(meter)
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }

    BackHandler(enabled = canGoBack) { webView?.goBack() }

    Column(Modifier.fillMaxSize()) {
        if (progress in 1..99) {
            LinearProgressIndicator(
                progress = { progress / 100f },
                modifier = Modifier.fillMaxWidth()
            )
        }
        error?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }
        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            factory = { ctx ->
                try {
                    val wv = WebView(ctx)
                    wv.settings.javaScriptEnabled = true
                    wv.settings.domStorageEnabled = true
                    wv.settings.useWideViewPort = true
                    wv.settings.loadWithOverviewMode = true
                    wv.settings.userAgentString = wv.settings.userAgentString.replace("; wv", "")

                    wv.webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView, newProgress: Int) {
                            progress = newProgress
                        }
                    }
                    wv.webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                            error = null
                        }

                        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                            canGoBack = view.canGoBack()
                        }

                        override fun onReceivedError(
                            view: WebView, request: WebResourceRequest, err: WebResourceError
                        ) {
                            if (request.isForMainFrame) error = "লোড হয়নি: ${err.description}"
                        }

                        override fun onReceivedHttpError(
                            view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse
                        ) {
                            if (request.isForMainFrame) error = "সাইট এরর: HTTP ${errorResponse.statusCode}"
                        }

                        override fun onReceivedSslError(
                            view: WebView, handler: SslErrorHandler, e: SslError
                        ) {
                            handler.cancel()
                            error = "SSL সার্টিফিকেট সমস্যা, পেজ লোড হয়নি"
                        }

                        override fun onPageFinished(view: WebView, url: String?) {
                            view.evaluateJavascript(buildScript(current), null)
                        }
                    }
                    mainHandler.post { webView = wv }
                    wv as View
                } catch (t: Throwable) {
                    val msg = "WebView তৈরি হয়নি: ${t.javaClass.simpleName}: ${t.message}"
                    mainHandler.post { error = msg }
                    View(ctx)
                }
            },
            update = { v ->
                val wv = v as? WebView
                if (wv != null && wv.tag != key) {
                    wv.tag = key
                    wv.loadUrl(PORTAL_URL)
                }
            },
            onRelease = { v ->
                mainHandler.post { webView = null }
                (v as? WebView)?.destroy()
            }
        )
    }
}
