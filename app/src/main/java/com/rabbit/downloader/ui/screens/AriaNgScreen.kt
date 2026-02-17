package com.rabbit.downloader.ui.screens

import android.annotation.SuppressLint
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.navigation.NavController

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AriaNgScreen(navController: NavController, rpcToken: String, localIp: String) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Console") },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground
                )
            )
        }
    ) { innerPadding ->
        AriaNgWebView(
            modifier = Modifier.padding(innerPadding),
            rpcToken = rpcToken,
            localIp = localIp
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun AriaNgWebView(modifier: Modifier = Modifier, rpcToken: String, localIp: String) {
    if (rpcToken.isBlank()) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val encodedSecret = android.util.Base64.encodeToString(rpcToken.toByteArray(), android.util.Base64.NO_WRAP)
    // Fallback URL if local asset fails - Use HTTPS for better compatibility
    val onlineUrl = "https://ariang.mayswind.net/latest/#!/settings/rpc/set/http/${localIp}/6800/jsonrpc/$encodedSecret"
    // Auto-configuration hash for AriaNg
    val hash = "#!/settings/rpc/set/http/${localIp}/6800/jsonrpc/$encodedSecret"
    val localUrl = "file:///android_asset/ariang.html$hash"

    AndroidView(
        modifier = modifier.fillMaxSize(),
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = true
                settings.allowContentAccess = true
                @Suppress("DEPRECATION")
                settings.allowUniversalAccessFromFileURLs = true
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW

                webChromeClient = WebChromeClient()
                webViewClient = object : WebViewClient() {
                    // Deprecated method for older devices
                    @Deprecated("Deprecated in Java")
                    override fun onReceivedError(
                        view: WebView?,
                        errorCode: Int,
                        description: String?,
                        failingUrl: String?
                    ) {
                        if (failingUrl?.startsWith("file:///android_asset") == true) {
                            view?.loadUrl(onlineUrl)
                        }
                    }

                    // Modern method for current devices
                    override fun onReceivedError(
                        view: WebView,
                        request: WebResourceRequest,
                        error: WebResourceError
                    ) {
                        val url = request.url.toString()
                        if (url.startsWith("file:///android_asset")) {
                            view.loadUrl(onlineUrl)
                        }
                    }
                }

                loadUrl(localUrl)
            }
        },
        update = { webView ->
            if (webView.url != localUrl) {
                webView.loadUrl(localUrl)
            }
        }
    )
}
