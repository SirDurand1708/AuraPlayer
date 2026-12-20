package com.amurayada.music.ui.screens.login

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.amurayada.music.data.auth.YouTubeAuthManager

/**
 * YouTube Music Login Screen using WebView.
 * 
 * Flow:
 * 1. Load Google login page.
 * 2. User enters credentials.
 * 3. On redirect to music.youtube.com, extract cookies.
 * 4. Save cookies and navigate back.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(
    onLoginSuccess: () -> Unit,
    onLoginFailed: (String) -> Unit,
    onNavigateBack: () -> Unit,
    authManager: YouTubeAuthManager,
    clearExistingCookies: Boolean = false
) {
    val scope = rememberCoroutineScope()
    var isLoading by remember { mutableStateOf(true) }
    
    val loginUrl = "https://accounts.google.com/ServiceLogin?ltmpl=music&service=youtube&uilel=3&passive=true&continue=https%3A%2F%2Fwww.youtube.com%2Fsignin%3Faction_handle_signin%3Dtrue%26app%3Ddesktop%26hl%3Den%26next%3Dhttps%253A%252F%252Fmusic.youtube.com%252F%26feature%3D__FEATURE__&hl=en"
    val targetUrl = "https://music.youtube.com/"
    
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Iniciar sesión en YouTube Music") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Volver")
                    }
                }
            )
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            // WebView
            AndroidView(
                factory = { context ->
                    WebView(context).apply {
                        @SuppressLint("SetJavaScriptEnabled")
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true

                        var loginHandled = false
                        var isDestroyed = false
                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        cm.setAcceptThirdPartyCookies(this, true)

                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                isLoading = true
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                isLoading = false
                                if (isDestroyed || loginHandled || url == null || !url.startsWith(targetUrl)) return

                                val cookies = cm.getCookie(url)
                                if (authManager.hasValidCookies(cookies) && cookies != null) {
                                    loginHandled = true
                                    view?.stopLoading()
                                    cm.flush()

                                    // Offload encrypted cookie saving to IO thread to prevent ANR
                                    scope.launch(Dispatchers.IO) {
                                        try {
                                            val saved = authManager.saveCookies(cookies)
                                            withContext(Dispatchers.Main) {
                                                if (!isDestroyed) {
                                                    if (saved) {
                                                        onLoginSuccess()
                                                    } else {
                                                        onLoginFailed("No se pudo guardar la sesión de forma segura")
                                                    }
                                                }
                                            }
                                        } catch (e: Exception) {
                                            com.amurayada.music.utils.AuraLogger.w("LoginScreen", e.message ?: "Error inesperado", e)
                                            withContext(Dispatchers.Main) {
                                                if (!isDestroyed) {
                                                    onLoginFailed("Error guardando sesión: ${e.message}")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (clearExistingCookies) {
                            cm.removeAllCookies {
                                if (!isDestroyed) post { loadUrl(loginUrl) }
                            }
                        } else {
                            loadUrl(loginUrl)
                        }
                        tag = { isDestroyed = true }
                    }
                },
                modifier = Modifier.fillMaxSize(),
                onRelease = { webView ->
                    try {
                        @Suppress("UNCHECKED_CAST")
                        (webView.tag as? () -> Unit)?.invoke()
                        webView.stopLoading()
                        webView.loadUrl("about:blank")
                        webView.removeAllViews()
                        webView.destroy()
                    } catch (e: Exception) {
                        com.amurayada.music.utils.AuraLogger.w("LoginScreen", e.message ?: "Error inesperado", e)
                    }
                }
            )
            
            // Loading indicator
            if (isLoading) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                )
            }
        }
    }
}
