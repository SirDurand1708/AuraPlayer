package com.amurayada.music.ui.screens.settings

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.amurayada.music.data.auth.SiteCookiesManager
import com.amurayada.music.data.auth.SupportedCookieSite
import com.amurayada.music.ui.theme.LocalAuraPalette
import com.amurayada.music.utils.AuraLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Bottom sheet for managing optional encrypted login sessions for Instagram, TikTok, Facebook, and X.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SiteCookiesManagerSheet(
    connectedSiteIds: Set<String>,
    onSitesChanged: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val palette = LocalAuraPalette.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var activeLoginSite by remember { mutableStateOf<SupportedCookieSite?>(null) }
    var showClearAllConfirm by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.cardBg,
        contentColor = palette.textPrimary,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(palette.accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Sesiones de otros sitios",
                        color = palette.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Cookies cifradas en este dispositivo",
                        color = palette.textSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Surface(
                color = palette.accent.copy(alpha = 0.08f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, palette.border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Opcional: útil solo para publicaciones privadas o que piden iniciar sesión. Tus cookies se guardan cifradas en el dispositivo.",
                    color = palette.textSecondary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SupportedCookieSite.entries.forEach { site ->
                    val isConnected = site.id in connectedSiteIds
                    Surface(
                        color = if (isConnected) palette.cardBgActive else palette.chipUnselectedBg,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (isConnected) palette.accentGreen.copy(alpha = 0.45f) else palette.border
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = site.displayName,
                                    color = palette.textPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (isConnected) {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = null,
                                            tint = palette.accentGreen,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                    Text(
                                        text = if (isConnected) "Conectado" else "Sin sesión",
                                        color = if (isConnected) palette.accentGreen else palette.textSecondary,
                                        fontSize = 12.sp,
                                        fontWeight = if (isConnected) FontWeight.Medium else FontWeight.Normal,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }

                            if (isConnected) {
                                TextButton(
                                    onClick = {
                                        scope.launch {
                                            withContext(Dispatchers.IO) {
                                                SiteCookiesManager.clearSiteCookies(context, site.id)
                                            }
                                            onSitesChanged()
                                            Toast.makeText(
                                                context,
                                                "Sesión de ${site.displayName} cerrada",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    },
                                    colors = ButtonDefaults.textButtonColors(contentColor = palette.danger),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = "Cerrar sesión",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            } else {
                                FilledTonalButton(
                                    onClick = { activeLoginSite = site },
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = palette.accent.copy(alpha = 0.16f),
                                        contentColor = palette.accent
                                    ),
                                    shape = RoundedCornerShape(50),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = "Iniciar sesión",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (connectedSiteIds.isNotEmpty()) {
                OutlinedButton(
                    onClick = { showClearAllConfirm = true },
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, palette.danger.copy(alpha = 0.6f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.danger),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteSweep,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Borrar todas",
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }

    if (showClearAllConfirm) {
        AlertDialog(
            onDismissRequest = { showClearAllConfirm = false },
            containerColor = palette.cardBg,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            shape = RoundedCornerShape(20.dp),
            title = {
                Text(
                    text = "¿Borrar todas las sesiones?",
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
            },
            text = {
                Text(
                    text = "Se eliminarán las cookies guardadas de Instagram, TikTok, Facebook y X / Twitter en este dispositivo. Tu sesión de YouTube no se verá afectada.",
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearAllConfirm = false
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                SiteCookiesManager.clearAllSiteCookies(context)
                            }
                            onSitesChanged()
                            Toast.makeText(
                                context,
                                "Todas las sesiones fueron borradas",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = palette.danger)
                ) {
                    Text("Borrar todas", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showClearAllConfirm = false },
                    colors = ButtonDefaults.textButtonColors(contentColor = palette.textPrimary)
                ) {
                    Text("Cancelar")
                }
            }
        )
    }

    activeLoginSite?.let { site ->
        SiteLoginWebViewDialog(
            site = site,
            onSaved = {
                activeLoginSite = null
                onSitesChanged()
            },
            onDismiss = { activeLoginSite = null }
        )
    }
}

/**
 * Full-screen WebView dialog allowing the user to log in to a third-party site
 * and explicitly save its cookies to encrypted local storage.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SiteLoginWebViewDialog(
    site: SupportedCookieSite,
    onSaved: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val palette = LocalAuraPalette.current
    val scope = rememberCoroutineScope()

    var isLoading by remember { mutableStateOf(true) }
    var isSaving by remember { mutableStateOf(false) }
    var webViewCanGoBack by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var currentHost by remember { mutableStateOf(site.domains.firstOrNull().orEmpty()) }
    var loadErrorMessage by remember { mutableStateOf<String?>(null) }
    val allowedHosts = remember(site) {
        (site.domains + listOf("accounts.google.com", "appleid.apple.com", "m.facebook.com", "www.facebook.com", "oauth.vk.com"))
            .map { it.lowercase() }
            .toSet()
    }
    fun isHostAllowed(host: String?): Boolean {
        val h = host?.lowercase()?.trimEnd('.') ?: return false
        return allowedHosts.any { d -> h == d || h.endsWith(".$d") }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        BackHandler(enabled = webViewCanGoBack) {
            webViewRef?.goBack()
        }

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = palette.cardBg,
            topBar = {
                Column {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = palette.cardBg,
                            titleContentColor = palette.textPrimary,
                            navigationIconContentColor = palette.textPrimary
                        ),
                        navigationIcon = {
                            IconButton(onClick = onDismiss) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Cerrar"
                                )
                            }
                        },
                        title = {
                            Column {
                                Text(
                                    text = site.displayName,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (currentHost.isNotBlank()) {
                                    Text(
                                        text = "https://$currentHost",
                                        fontSize = 11.sp,
                                        color = palette.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        },
                        actions = {
                            Button(
                                onClick = {
                                    if (isSaving) return@Button
                                    val userAgent = try {
                                        webViewRef?.settings?.userAgentString
                                    } catch (_: Exception) {
                                        null
                                    }
                                    isSaving = true
                                    scope.launch {
                                        val saveResult = withContext(Dispatchers.IO) {
                                            val cm = CookieManager.getInstance()
                                            try { cm.flush() } catch (_: Exception) {}
                                            val cookiesByDomain = linkedMapOf<String, String>()
                                            for (domain in site.domains) {
                                                val cookie = cm.getCookie("https://$domain")
                                                if (!cookie.isNullOrBlank()) {
                                                    cookiesByDomain[domain] = cookie
                                                }
                                            }
                                            if (cookiesByDomain.isEmpty() || !SiteCookiesManager.hasValidSessionCookies(site, cookiesByDomain)) {
                                                return@withContext false
                                            }
                                            val ok = SiteCookiesManager.saveSiteCookies(
                                                context = context,
                                                siteId = site.id,
                                                cookiesByDomain = cookiesByDomain,
                                                userAgent = userAgent
                                            )
                                            if (ok) {
                                                // Purgar cookies del WebView global y WebStorage para no dejar sesión en SQLite plano
                                                SiteCookiesManager.clearWebViewCookiesForSite(site, cookiesByDomain)
                                                runCatching { android.webkit.WebStorage.getInstance().deleteAllData() }
                                            }
                                            ok
                                        }
                                        isSaving = false
                                        if (saveResult) {
                                            Toast.makeText(
                                                context,
                                                "Sesión de ${site.displayName} guardada",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                            onSaved()
                                        } else {
                                            Toast.makeText(
                                                context,
                                                "Inicia sesión completa en ${site.displayName} antes de guardar",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                },
                                enabled = !isSaving,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.accent,
                                    contentColor = palette.onAccent,
                                    disabledContainerColor = palette.accent.copy(alpha = 0.65f),
                                    disabledContentColor = palette.onAccent
                                ),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                modifier = Modifier.padding(end = 8.dp)
                            ) {
                                if (isSaving) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp,
                                        color = palette.onAccent
                                    )
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text(
                                    text = if (isSaving) "Guardando…" else "Guardar sesión",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    )
                    HorizontalDivider(color = palette.border)
                    Text(
                        text = loadErrorMessage ?: "Inicia sesión y luego pulsa Guardar sesión",
                        color = if (loadErrorMessage != null) palette.danger else palette.textSecondary,
                        fontSize = 12.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.cardBg)
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                    HorizontalDivider(color = palette.border.copy(alpha = 0.6f))
                }
            }
        ) { paddingValues ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            @SuppressLint("SetJavaScriptEnabled")
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE
                            @Suppress("DEPRECATION")
                            settings.saveFormData = false

                            val cm = CookieManager.getInstance()
                            cm.setAcceptCookie(true)
                            cm.setAcceptThirdPartyCookies(this, false)

                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean {
                                    val target = request?.url ?: return true
                                    val safeHost = com.amurayada.music.utils.SafeHttpUrlValidator.extractSafeHost(
                                        target.toString(),
                                        requireHttps = true
                                    ) ?: return true
                                    return !isHostAllowed(safeHost)
                                }

                                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                    isLoading = true
                                    loadErrorMessage = null
                                    url?.let {
                                        com.amurayada.music.utils.SafeHttpUrlValidator.extractSafeHost(it, requireHttps = true)?.let { h ->
                                            currentHost = h
                                        }
                                    }
                                    webViewCanGoBack = view?.canGoBack() == true
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    isLoading = false
                                    webViewCanGoBack = view?.canGoBack() == true
                                }

                                override fun onReceivedError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    error: android.webkit.WebResourceError?
                                ) {
                                    if (request?.isForMainFrame == true) {
                                        isLoading = false
                                        loadErrorMessage = "No se pudo cargar la página de inicio de sesión"
                                    }
                                }

                                override fun onReceivedHttpError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    errorResponse: android.webkit.WebResourceResponse?
                                ) {
                                    if (request?.isForMainFrame == true && (errorResponse?.statusCode ?: 0) >= 400) {
                                        isLoading = false
                                        loadErrorMessage = "Error HTTP ${errorResponse?.statusCode} al cargar ${site.displayName}"
                                    }
                                }

                                override fun onReceivedSslError(
                                    view: WebView?,
                                    handler: android.webkit.SslErrorHandler?,
                                    error: android.net.http.SslError?
                                ) {
                                    handler?.cancel()
                                    isLoading = false
                                    loadErrorMessage = "Certificado SSL no confiable; navegación bloqueada"
                                }

                                override fun doUpdateVisitedHistory(
                                    view: WebView?,
                                    url: String?,
                                    isReload: Boolean
                                ) {
                                    webViewCanGoBack = view?.canGoBack() == true
                                }
                            }

                            loadUrl(site.loginUrl)
                            webViewRef = this
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                    onRelease = { wv ->
                        try {
                            wv.stopLoading()
                            wv.webViewClient = WebViewClient()
                            wv.onPause()
                            wv.clearHistory()
                            wv.clearCache(true)
                            runCatching { android.webkit.WebStorage.getInstance().deleteAllData() }
                            wv.loadUrl("about:blank")
                            (wv.parent as? android.view.ViewGroup)?.removeView(wv)
                            wv.removeAllViews()
                            wv.destroy()
                        } catch (e: Exception) {
                            AuraLogger.w("SiteLoginWebViewDialog", e.message ?: "Error al liberar WebView", e)
                        } finally {
                            if (webViewRef === wv) {
                                webViewRef = null
                            }
                        }
                    }
                )

                if (isLoading) {
                    LinearProgressIndicator(
                        color = palette.accent,
                        trackColor = palette.trackBg,
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter)
                    )
                }
            }
        }
    }
}
