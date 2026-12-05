package com.example.tokencheck

import android.annotation.SuppressLint
import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { App() } }
    }
}

@Composable
fun App() {
    // rememberSaveable: রোটেট করলে বা প্রসেস রিস্টার্টে মান হারাবে না
    var input by rememberSaveable { mutableStateOf("") }
    var meter by rememberSaveable { mutableStateOf<String?>(null) }
    var key by rememberSaveable { mutableStateOf(0) }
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
                // শুধু ইংরেজি ০-৯ (0-9); বাংলা অঙ্ক বা অন্য ইউনিকোড ডিজিট নেবে না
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
        meter?.let { Portal(it, key) }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun Portal(meter: String, key: Int) {
    val current by rememberUpdatedState(meter)
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }

    // ব্যাক চাপলে ওয়েবের আগের পেজে যাবে; না থাকলে স্বাভাবিকভাবে অ্যাপ থেকে বের হবে
    BackHandler(enabled = canGoBack) { webView?.goBack() }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                webViewClient = object : WebViewClient() {
                    override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                        canGoBack = view.canGoBack()
                    }

                    override fun onPageFinished(view: WebView, url: String?) {
                        // SPA হলে ফর্ম দেরিতে রেন্ডার হতে পারে, তাই পোলিং করে ইনপুট খোঁজা হয়।
                        // মিটার নম্বর শুধু অঙ্ক, তাই '$current' ইনজেকশন-নিরাপদ।
                        view.evaluateJavascript(
                            """
                            (function(){
                              if(!document.getElementById('__tc_style')){
                                var s=document.createElement('style');
                                s.id='__tc_style';
                                s.innerHTML='.__tc_hide{display:none!important}';
                                document.head.appendChild(s);
                              }
                              if(window.__tcTimer){ clearInterval(window.__tcTimer); }
                              var tries=0;
                              window.__tcTimer=setInterval(function(){
                                // যে header/nav/footer-এর ভেতরে input নেই শুধু সেগুলো লুকাও
                                document.querySelectorAll('header,nav,footer,.navbar').forEach(function(el){
                                  if(!el.querySelector('input')){ el.classList.add('__tc_hide'); }
                                });
                                var i=document.querySelector('input[placeholder*="12 digit"]');
                                if(i){
                                  clearInterval(window.__tcTimer);
                                  if(!i.value){
                                    var set=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set;
                                    set.call(i,'$current');
                                    i.dispatchEvent(new Event('input',{bubbles:true}));
                                  }
                                } else if(++tries>30){
                                  clearInterval(window.__tcTimer);
                                }
                              },300);
                            })();
                            """.trimIndent(), null
                        )
                    }
                }
                webView = this
            }
        },
        update = { wv ->
            if (wv.tag != key) {
                wv.tag = key
                wv.loadUrl(PORTAL_URL)
            }
        },
        onRelease = { wv ->
            webView = null
            wv.destroy()
        }
    )
}
