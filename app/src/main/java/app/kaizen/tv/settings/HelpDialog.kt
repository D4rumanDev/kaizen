package app.kaizen.tv.settings

import android.view.KeyEvent
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogProperties
import app.kaizen.tv.ui.Dialog
import app.kaizen.tv.ui.theme.Background

/** «Configuración › Ayuda»: la página `assets/ayuda.html` a pantalla completa. Arriba y abajo la mueven; Atrás la cierra. Sin red, sin código y sin enlaces. */
@Composable
internal fun HelpDialog(onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Background)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                onRelease = { it.destroy() },
                factory = { context ->
                    WebView(context).apply {
                        setBackgroundColor(android.graphics.Color.TRANSPARENT)
                        settings.javaScriptEnabled = false
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                        }
                        // Con el mando, media pantalla por pulsación.
                        setOnKeyListener { _, key, event ->
                            if (key != KeyEvent.KEYCODE_DPAD_UP && key != KeyEvent.KEYCODE_DPAD_DOWN) return@setOnKeyListener false
                            if (event.action == KeyEvent.ACTION_DOWN) { if (key == KeyEvent.KEYCODE_DPAD_UP) pageUp(false) else pageDown(false) }
                            true
                        }
                        isFocusable = true
                        isFocusableInTouchMode = true
                        requestFocus()
                        loadUrl("file:///android_asset/ayuda.html")
                    }
                }
            )
        }
    }
}
