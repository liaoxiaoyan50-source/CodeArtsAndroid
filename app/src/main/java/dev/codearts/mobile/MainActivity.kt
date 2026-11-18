package dev.codearts.mobile

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.webkit.HttpAuthHandler
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : ComponentActivity() {
    private lateinit var root: FrameLayout
    private lateinit var webView: WebView
    private lateinit var progress: ProgressBar
    private lateinit var statusPanel: LinearLayout
    private lateinit var statusTitle: TextView
    private lateinit var statusMessage: TextView
    private lateinit var retryButton: Button
    private val polling = AtomicBoolean(false)
    private val installing = AtomicBoolean(false)
    private var fileChooserCallback: android.webkit.ValueCallback<Array<Uri>>? = null

    private val openDocuments = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        fileChooserCallback?.onReceiveValue(uris.toTypedArray())
        fileChooserCallback = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        RuntimeLayout.ensureDirectories(this)
        buildUi()
        beginStartup()
    }

    private fun buildUi() {
        root = FrameLayout(this).apply { setBackgroundColor(Color.rgb(17, 24, 39)) }
        webView = WebView(this).apply {
            visibility = View.GONE
            setBackgroundColor(Color.WHITE)
        }
        configureWebView()
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            visibility = View.GONE
        }
        statusPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(28), dp(28), dp(28))
        }
        statusTitle = TextView(this).apply {
            text = "正在检查本地运行环境"
            textSize = 20f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        statusMessage = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.rgb(203, 213, 225))
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, dp(20))
        }
        retryButton = Button(this).apply {
            text = "重新检测并启动"
            setOnClickListener { beginStartup() }
        }
        statusPanel.addView(statusTitle, LinearLayout.LayoutParams(-1, -2))
        statusPanel.addView(statusMessage, LinearLayout.LayoutParams(-1, -2))
        statusPanel.addView(retryButton, LinearLayout.LayoutParams(-1, -2))
        root.addView(webView, FrameLayout.LayoutParams(-1, -1))
        root.addView(statusPanel, FrameLayout.LayoutParams(-1, -1))
        root.addView(progress, FrameLayout.LayoutParams(-1, dp(3), Gravity.TOP))
        setContentView(root)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            safeBrowsingEnabled = true
        }
        android.webkit.CookieManager.getInstance().setAcceptCookie(true)
        android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(webView, false)
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                if (isLocalServer(uri)) return false
                if (uri.scheme == "https") {
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                    return true
                }
                return true
            }

            override fun onReceivedHttpAuthRequest(view: WebView, handler: HttpAuthHandler, host: String, realm: String?) {
                if (host == "127.0.0.1" || host == "localhost") {
                    val user = ServerSession.username
                    val pass = ServerSession.password
                    if (user != null && pass != null) handler.proceed(user, pass) else handler.cancel()
                } else handler.cancel()
            }

            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                handler.cancel()
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                progress.visibility = View.VISIBLE
            }

            override fun onPageFinished(view: WebView, url: String?) {
                progress.visibility = View.GONE
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError) {
                if (request.isForMainFrame) showStatus("本地 Web 页面加载失败", "${error.description}\n请检查 CodeArts 服务日志并重试。")
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                view: WebView,
                callback: android.webkit.ValueCallback<Array<Uri>>,
                params: FileChooserParams,
            ): Boolean {
                fileChooserCallback?.onReceiveValue(null)
                fileChooserCallback = callback
                return try {
                    openDocuments.launch(arrayOf("*/*"))
                    true
                } catch (_: Exception) {
                    fileChooserCallback = null
                    false
                }
            }

            override fun onPermissionRequest(request: android.webkit.PermissionRequest) {
                request.deny()
            }
        }
    }

    private fun beginStartup() {
        if (polling.get()) return
        val paths = RuntimeLayout.ensureDirectories(this)
        val missing = RuntimeLayout.missingRequirements(paths)
        if (missing.isNotEmpty()) {
            installRuntime(paths)
            return
        }

        try {
            GuestNetworkConfig.refresh(this, paths.rootfs)
        } catch (error: Exception) {
            showStatus("无法配置 Ubuntu 网络", error.message ?: error.javaClass.simpleName)
            return
        }

        polling.set(true)
        RuntimeStatus.lastError = null
        RuntimeStatus.lastExitCode = null
        showStatus("正在启动 CodeArts 本地服务", "首次启动可能需要一些时间，请保持应用打开。")
        try {
            ContextCompat.startForegroundService(
                this,
                Intent(this, CodeArtsRuntimeService::class.java).setAction(CodeArtsRuntimeService.ACTION_START),
            )
        } catch (error: Exception) {
            polling.set(false)
            showStatus("无法启动后台服务", error.message ?: error.javaClass.simpleName)
            return
        }

        Thread({
            var connected = false
            for (attempt in 0 until 120) {
                if (isFinishing || isDestroyed) return@Thread
                if (RuntimeStatus.lastExitCode != null || RuntimeStatus.lastError != null) break
                if (checkLocalPort()) {
                    connected = true
                    break
                }
                Thread.sleep(1000)
            }
            runOnUiThread {
                polling.set(false)
                if (connected) {
                    statusPanel.visibility = View.GONE
                    webView.visibility = View.VISIBLE
                    webView.loadUrl(SERVER_URL)
                } else {
                    val detail = RuntimeStatus.lastError
                        ?: "120 秒内未检测到 127.0.0.1:4096。日志：${paths.log.absolutePath}"
                    showStatus("CodeArts 服务未就绪", detail)
                }
            }
        }, "codearts-server-readiness").start()
    }

    private fun installRuntime(paths: RuntimeLayout.Paths) {
        if (!installing.compareAndSet(false, true)) return
        retryButton.isEnabled = false
        showStatus(
            "正在准备 CodeArts 本地运行环境",
            "将检查并安装 Android ARM64 PRoot、Ubuntu 24.04 ARM64，以及华为云官方 CodeArts CLI。首次初始化需要下载和解压运行时，请保持应用打开。",
        )
        Thread({
            try {
                RuntimeInstaller(this).install { message ->
                    runOnUiThread { statusMessage.text = message }
                }
                runOnUiThread {
                    installing.set(false)
                    retryButton.isEnabled = true
                    val remaining = RuntimeLayout.missingRequirements(paths)
                    if (remaining.isEmpty()) {
                        showStatus("CodeArts 运行环境已就绪", "正在启动本机 Web 管理服务…")
                        beginStartup()
                    } else {
                        showStatus(
                            "运行环境尚未完全就绪",
                            remaining.joinToString("\n") + "\n\n修复网络或存储问题后，可以重新检测并继续安装。",
                        )
                    }
                }
            } catch (error: Exception) {
                runOnUiThread {
                    installing.set(false)
                    retryButton.isEnabled = true
                    val detail = (error.message ?: error.javaClass.simpleName) +
                        "\n\n详细安装输出：${paths.installLog.absolutePath}"
                    showStatus("CodeArts 环境初始化失败", detail)
                }
            }
        }, "codearts-runtime-installer").start()
    }

    private fun checkLocalPort(): Boolean = try {
        Socket().use { it.connect(InetSocketAddress("127.0.0.1", SERVER_PORT), 500) }
        true
    } catch (_: Exception) {
        false
    }

    private fun showStatus(title: String, message: String) {
        statusTitle.text = title
        statusMessage.text = message
        statusPanel.visibility = View.VISIBLE
        retryButton.visibility = View.VISIBLE
        webView.visibility = View.GONE
        progress.visibility = View.GONE
    }

    private fun isLocalServer(uri: Uri): Boolean =
        uri.scheme == "http" &&
            (uri.host == "127.0.0.1" || uri.host == "localhost") &&
            uri.port == SERVER_PORT

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    @Deprecated("Retained for WebView back navigation compatibility")
    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) webView.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        polling.set(false)
        if (::webView.isInitialized) {
            webView.stopLoading()
            webView.webChromeClient = null
            webView.webViewClient = WebViewClient()
            webView.destroy()
        }
        super.onDestroy()
    }

    companion object {
        private const val SERVER_URL = "http://127.0.0.1:4096/"
        private const val SERVER_PORT = 4096
    }
}
