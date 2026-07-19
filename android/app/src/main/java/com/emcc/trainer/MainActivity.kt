package com.emcc.trainer

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import android.os.Build
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.addCallback
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.IOException

/**
 * Native shell for the EMCC trainer. The UI is the repo's web app served
 * from bundled assets in a WebView; NFC is done natively (WebViews have no
 * Web NFC) and bridged to the page:
 *
 *  JS -> native: window.EmccNative.hasNfc() / writeTag(payload) / cancelWrite()
 *  native -> JS: __emccNativeScan(cardId) | __emccNativeDefaultScan(cardId)
 *                __emccNativeScanError(msg)
 *                __emccNativeWriteResult(ok, msg)
 *
 * Assets are served by intercepting requests to a fake HTTPS origin and
 * answering them from the APK's assets directly — hand-rolled (rather than
 * WebViewAssetLoader) so both shouldInterceptRequest overloads are covered,
 * including the deprecated String one that some OEM WebViews still call,
 * and so failures surface as readable in-app diagnostics instead of the
 * browser's "webpage not available".
 */
class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private var nfcAdapter: NfcAdapter? = null

    // Set via the bridge while the writer page is waiting for a tag; the next
    // tag tapped is written with this payload instead of being read.
    @Volatile
    private var pendingWritePayload: String? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        nfcAdapter = NfcAdapter.getDefaultAdapter(this)

        webView = WebView(this)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.allowFileAccess = false
        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest,
            ): WebResourceResponse? = serveAsset(request.url)

            @Deprecated("Deprecated in Java")
            @Suppress("OverridingDeprecatedMember")
            override fun shouldInterceptRequest(
                view: WebView,
                url: String,
            ): WebResourceResponse? = serveAsset(Uri.parse(url))

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError,
            ) {
                if (request.isForMainFrame) {
                    showDiagnostic(view, request.url.toString(), error.errorCode, error.description?.toString())
                }
            }
        }
        webView.addJavascriptInterface(Bridge(), "EmccNative")
        setContentView(webView)

        onBackPressedDispatcher.addCallback(this) {
            if (webView.canGoBack()) webView.goBack() else finish()
        }

        webView.loadUrl(TRAINER_URL)
    }

    /** Serve app://-style requests for our fake origin from bundled assets. */
    private fun serveAsset(url: Uri): WebResourceResponse? {
        if (url.host != HOST) return null
        val path = url.path ?: return null
        if (!path.startsWith(ASSET_PREFIX)) return null
        val assetPath = path.removePrefix(ASSET_PREFIX)
        return try {
            val stream = assets.open(assetPath)
            WebResourceResponse(mimeFor(assetPath), "utf-8", stream)
        } catch (e: IOException) {
            val body = "Missing bundled asset: $assetPath".toByteArray(Charsets.UTF_8)
            WebResourceResponse(
                "text/plain", "utf-8", 404, "Not Found",
                mapOf("Content-Type" to "text/plain"), ByteArrayInputStream(body)
            )
        }
    }

    private fun mimeFor(path: String): String = when {
        path.endsWith(".html") -> "text/html"
        path.endsWith(".js") || path.endsWith(".mjs") -> "text/javascript"
        path.endsWith(".css") -> "text/css"
        path.endsWith(".json") -> "application/json"
        path.endsWith(".svg") -> "image/svg+xml"
        path.endsWith(".webmanifest") -> "application/manifest+json"
        path.endsWith(".png") -> "image/png"
        else -> "application/octet-stream"
    }

    private fun showDiagnostic(view: WebView, url: String, code: Int, description: String?) {
        val html = """
            <html><body style="background:#0a0a0a;color:#f5f5f5;font-family:sans-serif;padding:24px">
            <h2 style="color:#ffb700">EMCC Trainer — load error</h2>
            <p>The app shell failed to load its bundled page. Please report this exact info:</p>
            <pre style="white-space:pre-wrap;background:#171717;padding:12px;border-radius:8px">URL: $url
Error: $code ${description ?: ""}</pre>
            </body></html>
        """.trimIndent()
        view.post { view.loadDataWithBaseURL(null, html, "text/html", "utf-8", null) }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(Menu.NONE, MENU_TRAINER, 0, R.string.menu_trainer)
        menu.add(Menu.NONE, MENU_WRITER, 1, R.string.menu_writer)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        MENU_TRAINER -> {
            webView.loadUrl(TRAINER_URL); true
        }
        MENU_WRITER -> {
            webView.loadUrl(WRITER_URL); true
        }
        else -> super.onOptionsItemSelected(item)
    }

    override fun onResume() {
        super.onResume()
        val adapter = nfcAdapter ?: return
        val intent = Intent(this, javaClass).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        var flags = PendingIntent.FLAG_UPDATE_CURRENT
        if (Build.VERSION.SDK_INT >= 31) flags = flags or PendingIntent.FLAG_MUTABLE
        val pendingIntent = PendingIntent.getActivity(this, 0, intent, flags)
        adapter.enableForegroundDispatch(this, pendingIntent, null, null)
    }

    override fun onPause() {
        super.onPause()
        nfcAdapter?.disableForegroundDispatch(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val tag: Tag? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(NfcAdapter.EXTRA_TAG, Tag::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(NfcAdapter.EXTRA_TAG)
        }
        if (tag == null) return

        val fromIntent: NdefMessage? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES, NdefMessage::class.java)
                ?.firstOrNull()
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES)
                ?.firstOrNull() as? NdefMessage
        }

        // Tag I/O off the main thread.
        Thread { handleTag(tag, fromIntent) }.start()
    }

    private fun handleTag(tag: Tag, fromIntent: NdefMessage?) {
        val payload = pendingWritePayload
        if (payload != null) {
            pendingWritePayload = null
            writeTag(tag, payload)
        } else {
            readTag(tag, fromIntent)
        }
    }

    private fun readTag(tag: Tag, fromIntent: NdefMessage?) {
        try {
            val message = fromIntent ?: Ndef.get(tag)?.let { ndef ->
                ndef.connect()
                try {
                    ndef.ndefMessage
                } finally {
                    ndef.close()
                }
            }
            val text = message?.records?.firstNotNullOfOrNull { decodeText(it) }
            val match = text?.let { Regex("emcc:card:(\\d+)").find(it) }
            if (match != null) {
                val id = match.groupValues[1].toInt()
                runJs("(window.__emccNativeScan || window.__emccNativeDefaultScan || function(){})($id)")
            } else {
                notifyScanError("Tag read, but it isn't an EMCC card tag.")
            }
        } catch (e: Exception) {
            notifyScanError("Failed to read tag — try again.")
        }
    }

    private fun writeTag(tag: Tag, payload: String) {
        try {
            val message = NdefMessage(arrayOf(NdefRecord.createTextRecord("en", payload)))
            val ndef = Ndef.get(tag)
            if (ndef != null) {
                ndef.connect()
                try {
                    if (!ndef.isWritable) throw IOException("Tag is read-only")
                    if (ndef.maxSize < message.toByteArray().size) throw IOException("Tag is too small")
                    ndef.writeNdefMessage(message)
                } finally {
                    ndef.close()
                }
            } else {
                val formatable = NdefFormatable.get(tag)
                    ?: throw IOException("Tag doesn't support NDEF")
                formatable.connect()
                try {
                    formatable.format(message)
                } finally {
                    formatable.close()
                }
            }
            notifyWriteResult(true, "OK")
        } catch (e: Exception) {
            notifyWriteResult(false, e.message ?: "Write failed")
        }
    }

    private fun decodeText(record: NdefRecord): String? {
        if (record.tnf != NdefRecord.TNF_WELL_KNOWN) return null
        if (!record.type.contentEquals(NdefRecord.RTD_TEXT)) return null
        val payload = record.payload
        if (payload.isEmpty()) return null
        val langLength = payload[0].toInt() and 0x3F
        if (payload.size <= 1 + langLength) return null
        return String(payload, 1 + langLength, payload.size - 1 - langLength, Charsets.UTF_8)
    }

    private fun runJs(script: String) {
        runOnUiThread { webView.evaluateJavascript(script, null) }
    }

    private fun notifyScanError(msg: String) {
        runJs("window.__emccNativeScanError && window.__emccNativeScanError(${JSONObject.quote(msg)})")
    }

    private fun notifyWriteResult(ok: Boolean, msg: String) {
        runJs("window.__emccNativeWriteResult && window.__emccNativeWriteResult($ok, ${JSONObject.quote(msg)})")
    }

    private inner class Bridge {
        @JavascriptInterface
        fun hasNfc(): Boolean = nfcAdapter != null

        @JavascriptInterface
        fun writeTag(payload: String) {
            pendingWritePayload = payload
        }

        @JavascriptInterface
        fun cancelWrite() {
            if (pendingWritePayload != null) {
                pendingWritePayload = null
                notifyWriteResult(false, "cancelled")
            }
        }
    }

    companion object {
        private const val HOST = "appassets.androidx.dev"
        private const val ASSET_PREFIX = "/assets/"
        private const val BASE = "https://$HOST${ASSET_PREFIX}www"
        private const val TRAINER_URL = "$BASE/app/index.html"
        private const val WRITER_URL = "$BASE/nfc-writer/index.html"
        private const val MENU_TRAINER = 1
        private const val MENU_WRITER = 2
    }
}
