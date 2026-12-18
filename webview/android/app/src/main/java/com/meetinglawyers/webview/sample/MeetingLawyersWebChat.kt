package com.meetinglawyers.webview.sample

import android.Manifest
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import com.google.firebase.messaging.FirebaseMessaging
import org.json.JSONObject
import java.lang.ref.WeakReference

/**
 * Shows your web page with the MeetingLawyers Web SDK in a WebView, in one file you can copy into your app.
 * Your page signs the user in as it does in a browser; this file only passes push notifications to it.
 */
object MeetingLawyersWebChat {
    private const val EXTRA_PAYLOAD = "data"
    private const val CHANNEL_ID = "meetinglawyers_chat"

    internal var url: String? = null
        private set
    internal var allowedHosts: Set<String> = emptySet()
        private set
    internal var pushToken: String? = null
        private set
    internal var screen = WeakReference<MeetingLawyersWebChatActivity>(null)

    /** Sets the page to show. Hosts in [allowedHosts] (for example your sign-in) stay inside the chat too. */
    fun configure(url: String, allowedHosts: List<String> = emptyList()) {
        this.url = url
        this.allowedHosts = (allowedHosts + listOfNotNull(Uri.parse(url).host)).toSet()
    }

    /** Opens the chat screen. */
    fun open(activity: Activity) {
        open(activity, payload = null)
    }

    private fun open(activity: Activity, payload: String?) {
        if (url == null) return
        activity.startActivity(
            Intent(activity, MeetingLawyersWebChatActivity::class.java)
                .putExtra(EXTRA_PAYLOAD, payload)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
    }

    /** Keeps the FCM token and passes it to the page when it is open. Call it from `onNewToken`. */
    fun onNewToken(token: String) {
        pushToken = token
        screen.get()?.let { it.runOnUiThread { it.sendPushToken() } }
    }

    /**
     * Shows the notification of a MeetingLawyers push, unless the chat is on screen. Call it from
     * `onMessageReceived`; returns false for any other push, so your app handles it as usual.
     */
    fun onMessageReceived(context: Context, data: Map<String, String>): Boolean {
        val payload = data["data"]?.takeIf(::isMeetingLawyersPayload) ?: return false
        if (screen.get()?.isOnScreen == true) return true
        showNotification(context, payload)
        return true
    }

    /** Opens the chat of a tapped push. Call it from the launcher activity's `onCreate` and `onNewIntent`. */
    fun handleNotificationTap(activity: Activity, intent: Intent?) {
        val fromRecents = (intent?.flags ?: 0) and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        val payload = intent?.getStringExtra(EXTRA_PAYLOAD)?.takeIf(::isMeetingLawyersPayload) ?: return
        intent.removeExtra(EXTRA_PAYLOAD)
        if (!fromRecents) open(activity, payload)
    }

    /** The `data` string of a MeetingLawyers push holds the professional to open. */
    internal fun isMeetingLawyersPayload(payload: String): Boolean = runCatching {
        JSONObject(payload).getJSONObject("professional").getString("hash").isNotEmpty()
    }.getOrDefault(false)

    private fun showNotification(context: Context, payload: String) {
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) return
        val json = JSONObject(payload)
        val message = json.optJSONObject("message")
        val title = message?.optString("title").orEmpty().ifEmpty { "New message" }
        val body = message?.optString("body").orEmpty()
        val hash = json.getJSONObject("professional").getString("hash")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "Chat", NotificationManager.IMPORTANCE_HIGH)
            context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
        // Opens the launcher activity, which calls handleNotificationTap.
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
        launch.putExtra(EXTRA_PAYLOAD, payload)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        // One request code per professional, so each notification opens its own chat.
        val tap = PendingIntent.getActivity(
            context, hash.hashCode(), launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setContentIntent(tap)
            .build()
        NotificationManagerCompat.from(context).notify(hash.hashCode(), notification)
    }
}

/**
 * The WebView screen: keeps the page inside your hosts, opens the rest outside and passes pushes to the page.
 * Declare it in the manifest with `android:configChanges`, so rotating does not reload the chat.
 */
class MeetingLawyersWebChatActivity : AppCompatActivity() {
    private lateinit var webView: WebView
    private lateinit var errorView: View
    private var pageLoaded = false
    private var pendingPayload: String? = null
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    internal val isOnScreen get() = lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private val pickFiles = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        filePathCallback?.onReceiveValue(uris.toTypedArray())
        filePathCallback = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = MeetingLawyersWebChat.url ?: return finish()
        MeetingLawyersWebChat.screen = WeakReference(this)
        pendingPayload = intent.getStringExtra("data")
        WebView.setWebContentsDebuggingEnabled(applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
        layout()
        setUpWebView()
        webView.loadUrl(url)
        askNotificationPermission()
        FirebaseMessaging.getInstance().token.addOnSuccessListener { MeetingLawyersWebChat.onNewToken(it) }
        onBackPressedDispatcher.addCallback(this) {
            if (webView.canGoBack()) webView.goBack() else finish()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        pendingPayload = intent.getStringExtra("data") ?: return
        sendPendingNotification()
    }

    override fun onDestroy() {
        if (MeetingLawyersWebChat.screen.get() === this) MeetingLawyersWebChat.screen.clear()
        if (::webView.isInitialized) webView.destroy()
        super.onDestroy()
    }

    internal fun sendPushToken() {
        val token = MeetingLawyersWebChat.pushToken ?: return
        callPage("onNativePushToken", token)
    }

    private fun sendPendingNotification() {
        val payload = pendingPayload ?: return
        if (!pageLoaded) return
        pendingPayload = null
        callPage("onNativePushOpened", payload)
    }

    /** Calls the page only once loaded and only on your hosts, with `value` quoted as a JS string. */
    private fun callPage(function: String, value: String) {
        val host = webView.url?.let { Uri.parse(it).host }
        if (!pageLoaded || host !in MeetingLawyersWebChat.allowedHosts) return
        webView.evaluateJavascript("window.$function && window.$function(${JSONObject.quote(value)})", null)
    }

    private fun setUpWebView() {
        webView.settings.apply {
            javaScriptEnabled = true
            // The Web SDK keeps its state in localStorage, which WebView turns off by default.
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            // New windows (`target="_blank"`, `window.open`) come to shouldOverrideUrlLoading, which opens them outside.
            setSupportMultipleWindows(false)
        }
        webView.webViewClient = ChatWebViewClient()
        webView.webChromeClient = ChatChromeClient()
        webView.setDownloadListener { url, _, _, _, _ -> openOutside(Uri.parse(url)) }
    }

    private fun openOutside(uri: Uri) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (_: ActivityNotFoundException) {
            // No app can open it (for example tel: on a tablet).
        }
    }

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private inner class ChatWebViewClient : WebViewClient() {
        /** Your hosts stay in the page, other schemes (tel:, mailto:…) and other sites open outside. */
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val uri = request.url
            val scheme = uri.scheme?.lowercase()
            val isWeb = scheme == "http" || scheme == "https"
            if (scheme in listOf("about", "blob", "data", "javascript")) return false
            if (!isWeb || (request.isForMainFrame && uri.host !in MeetingLawyersWebChat.allowedHosts)) {
                openOutside(uri)
                return true
            }
            return false
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
            pageLoaded = false
        }

        override fun onPageFinished(view: WebView, url: String?) {
            pageLoaded = true
            sendPushToken()
            sendPendingNotification()
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) errorView.isVisible = true
        }

        /** The system ended the page's process: this WebView cannot be used again, so close the screen. */
        @RequiresApi(Build.VERSION_CODES.O)
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            (view.parent as? FrameLayout)?.removeView(view)
            view.destroy()
            finish()
            return true
        }
    }

    private inner class ChatChromeClient : WebChromeClient() {
        /** Opens the system file picker with the file types the page accepts. */
        override fun onShowFileChooser(
            webView: WebView,
            callback: ValueCallback<Array<Uri>>,
            params: FileChooserParams,
        ): Boolean {
            filePathCallback?.onReceiveValue(null)
            filePathCallback = callback
            val types = params.acceptTypes.flatMap { it.split(",") }.map { it.trim() }.filter { "/" in it }
            return try {
                pickFiles.launch(types.ifEmpty { listOf("*/*") }.toTypedArray())
                true
            } catch (_: ActivityNotFoundException) {
                filePathCallback = null
                false
            }
        }
    }

    private fun layout() {
        webView = WebView(this)
        val message = TextView(this).apply { text = "The chat could not be loaded." }
        val retry = Button(this).apply {
            text = "Retry"
            setOnClickListener {
                errorView.isVisible = false
                webView.reload()
            }
        }
        errorView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isVisible = false
            setBackgroundColor(0xFFFFFFFF.toInt())
            addView(message)
            addView(retry)
        }
        val root = FrameLayout(this).apply {
            addView(webView)
            addView(errorView)
        }
        // Keeps the page clear of the system bars and above the keyboard.
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        setContentView(root)
    }
}
