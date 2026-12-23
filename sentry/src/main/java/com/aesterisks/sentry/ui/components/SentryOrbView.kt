package com.aesterisks.sentry.ui.components

import android.annotation.SuppressLint
import android.graphics.Color
import android.view.View
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

/**
 * Port of Aesterisk's AuraOrbView: hosts the original particle orb
 * (assets/orb/orb.html — sphere <-> pyramid morph with hue-shifting colors)
 * in a transparent WebView. Timing, easing and state logic are the original
 * code; only the default theme was switched to dark.
 *
 * @param mode one of: idle, listening, thinking, working, speaking
 * @param isPaused freeze the animation (also auto-pauses when the app is backgrounded)
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SentryOrbView(
    mode: String,
    modifier: Modifier = Modifier,
    isPaused: Boolean = false,
) {
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var lastSentMode by remember { mutableStateOf("") }
    var appPaused by remember { mutableStateOf(false) }

    // Pause whenever the app leaves the foreground; resume on return.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            appPaused = when (event) {
                Lifecycle.Event.ON_PAUSE -> true
                Lifecycle.Event.ON_RESUME -> false
                else -> appPaused
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val paused = isPaused || appPaused

    // Pause/resume only this WebView — never the process-global WebView timers.
    LaunchedEffect(paused, webViewRef) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (paused) {
            wv.evaluateJavascript("if (window.pauseOrb) window.pauseOrb();", null)
            wv.onPause()
        } else {
            wv.onResume()
            wv.evaluateJavascript("if (window.resumeOrb) window.resumeOrb();", null)
        }
    }

    DisposableEffect(webViewRef) {
        onDispose {
            webViewRef?.evaluateJavascript("if (window.pauseOrb) window.pauseOrb();", null)
            webViewRef?.onPause()
        }
    }

    // Sync state into the orb (deduplicated so repeats don't spam JS).
    LaunchedEffect(mode, webViewRef) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (mode == lastSentMode) return@LaunchedEffect
        lastSentMode = mode
        wv.evaluateJavascript(
            "if (window.setAuraMode) { window.setAuraMode('$mode'); } else if (window.JarvisOrb && window.JarvisOrb.setState) { window.JarvisOrb.setState('$mode'); }",
            null,
        )
    }

    Box(modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = android.view.ViewGroup.LayoutParams(
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    setBackgroundColor(Color.TRANSPARENT)
                    setLayerType(WebView.LAYER_TYPE_NONE, null)
                    isVerticalScrollBarEnabled = false
                    isHorizontalScrollBarEnabled = false
                    overScrollMode = View.OVER_SCROLL_NEVER
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        allowFileAccess = true
                        allowContentAccess = true
                        @Suppress("DEPRECATION")
                        allowFileAccessFromFileURLs = true
                        @Suppress("DEPRECATION")
                        allowUniversalAccessFromFileURLs = true
                        loadWithOverviewMode = true
                        useWideViewPort = true
                        cacheMode = WebSettings.LOAD_NO_CACHE
                    }
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            view?.evaluateJavascript(
                                "if (window.setAuraMode) { window.setAuraMode('$mode'); } else if (window.JarvisOrb && window.JarvisOrb.setState) { window.JarvisOrb.setState('$mode'); }",
                                null,
                            )
                        }
                    }
                    setOnTouchListener { v, event ->
                        when (event.actionMasked) {
                            android.view.MotionEvent.ACTION_DOWN,
                            android.view.MotionEvent.ACTION_MOVE,
                            -> v.parent?.requestDisallowInterceptTouchEvent(true)
                            android.view.MotionEvent.ACTION_UP,
                            android.view.MotionEvent.ACTION_CANCEL,
                            -> v.parent?.requestDisallowInterceptTouchEvent(false)
                        }
                        false
                    }
                    loadUrl("file:///android_asset/orb/orb.html")
                    webViewRef = this
                }
            },
            update = { wv -> webViewRef = wv },
        )
    }
}
