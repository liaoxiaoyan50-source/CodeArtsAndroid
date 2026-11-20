package dev.codearts.mobile

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.HttpAuthHandler
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceResponse
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.app.AlertDialog
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import java.io.ByteArrayInputStream
import java.io.File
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
    private lateinit var logText: TextView
    private lateinit var logScroll: ScrollView
    private lateinit var retryButton: Button
    private lateinit var credentialButton: Button
    private lateinit var workspaceTrustButton: Button
    private lateinit var modeButton: TextView
    private lateinit var modeBar: LinearLayout
    private var localMode = false
    private var attachSession: CodeArtsAttachSession? = null
    private var localTerminalLoaded = false
    private val terminalBridge = LocalTerminalBridge()
    private val polling = AtomicBoolean(false)
    private val installing = AtomicBoolean(false)
    private val liveLog = RuntimeLogBuffer(MAX_VISIBLE_LOG_LINES)
    private var fileChooserCallback: android.webkit.ValueCallback<Array<Uri>>? = null

    private val openDocuments = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        fileChooserCallback?.onReceiveValue(uris.toTypedArray())
        fileChooserCallback = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        RuntimeLayout.ensureDirectories(this)
        buildUi()
        loadOfficialWorkWeb()
    }

    private fun buildUi() {
        root = FrameLayout(this).apply { setBackgroundColor(Color.rgb(17, 24, 39)) }
        webView = WebView(this).apply {
            visibility = View.GONE
            setBackgroundColor(Color.rgb(11, 18, 32))
        }
        configureWebView()
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            visibility = View.GONE
        }

        statusPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.TOP
            setPadding(dp(20), dp(28), dp(20), dp(20))
        }
        statusTitle = TextView(this).apply {
            text = "正在检查本地运行环境"
            textSize = 21f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        statusMessage = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.rgb(203, 213, 225))
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(14))
        }

        val logHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val logTitle = TextView(this).apply {
            text = "初始化实时日志"
            textSize = 13f
            setTextColor(Color.rgb(226, 232, 240))
            typeface = Typeface.DEFAULT_BOLD
        }
        val copyButton = TextView(this).apply {
            text = "复制全部日志"
            textSize = 12f
            setTextColor(Color.rgb(147, 197, 253))
            setPadding(dp(12), dp(8), dp(4), dp(8))
            setOnClickListener { copyRuntimeLogs() }
        }
        logHeader.addView(logTitle, LinearLayout.LayoutParams(0, -2, 1f))
        logHeader.addView(copyButton, LinearLayout.LayoutParams(-2, -2))

        logText = TextView(this).apply {
            text = "等待初始化输出…"
            textSize = 11f
            setTextColor(Color.rgb(203, 213, 225))
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setLineSpacing(dp(2).toFloat(), 1f)
        }
        logScroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            setBackgroundColor(Color.rgb(8, 13, 24))
            addView(logText, ViewGroup.LayoutParams(-1, -2))
        }

        credentialButton = Button(this).apply {
            text = "配置 / 更新 CodeArts AK、SK"
            setOnClickListener { showCredentialDialog() }
        }
        workspaceTrustButton = Button(this).apply {
            text = "只信任 /workspace 并继续"
            visibility = View.GONE
            setOnClickListener { showWorkspaceTrustDialog() }
        }
        retryButton = Button(this).apply {
            text = "重新加载官方工作台"
            setOnClickListener {
                if (localMode) beginStartup() else loadOfficialWorkWeb()
            }
        }
        modeButton = TextView(this).apply {
            text = "本地 CLI"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setPadding(dp(16), dp(11), dp(16), dp(11))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
                setColor(Color.rgb(24, 48, 65))
                setStroke(dp(1), Color.rgb(69, 214, 188))
            }
            elevation = dp(6).toFloat()
            contentDescription = "切换官方云端工作台和本地 CodeArts CLI"
            setOnClickListener { toggleProductMode() }
        }

        statusPanel.addView(statusTitle, LinearLayout.LayoutParams(-1, -2))
        statusPanel.addView(statusMessage, LinearLayout.LayoutParams(-1, -2))
        statusPanel.addView(logHeader, LinearLayout.LayoutParams(-1, -2))
        statusPanel.addView(credentialButton, LinearLayout.LayoutParams(-1, -2))
        statusPanel.addView(workspaceTrustButton, LinearLayout.LayoutParams(-1, -2))
        statusPanel.addView(
            logScroll,
            LinearLayout.LayoutParams(-1, 0, 1f).apply {
                topMargin = dp(4)
                bottomMargin = dp(12)
            },
        )
        statusPanel.addView(retryButton, LinearLayout.LayoutParams(-1, -2))

        modeBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            setPadding(dp(12), 0, dp(12), 0)
            setBackgroundColor(Color.rgb(13, 20, 34))
            addView(modeButton, LinearLayout.LayoutParams(-2, -2))
        }
        root.addView(
            webView,
            FrameLayout.LayoutParams(-1, -1).apply { bottomMargin = dp(56) },
        )
        root.addView(
            statusPanel,
            FrameLayout.LayoutParams(-1, -1).apply { bottomMargin = dp(56) },
        )
        root.addView(progress, FrameLayout.LayoutParams(-1, dp(3), Gravity.TOP))
        root.addView(modeBar, FrameLayout.LayoutParams(-1, dp(56), Gravity.BOTTOM))
        setContentView(root)
        appendLog("CodeArtsAndroid 已启动，默认加载华为云官方 CodeArts WorkWeb。")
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
        android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)

        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val uri = request.url
                val frontendRoute = CodeArtsFrontendRouter.resolve(
                    method = request.method,
                    scheme = uri.scheme.orEmpty(),
                    host = uri.host.orEmpty(),
                    port = uri.port,
                    path = uri.path.orEmpty(),
                )
                if (frontendRoute != null) {
                    return serveCodeArtsWorkbenchRoute(frontendRoute)
                }

                // Preserve the narrow PTY compatibility response for the official CodeArts API.
                if (!PtyShellApiCompatibility.shouldIntercept(
                        method = request.method,
                        scheme = uri.scheme.orEmpty(),
                        host = uri.host.orEmpty(),
                        port = uri.port,
                        path = uri.path.orEmpty(),
                    )
                ) {
                    return super.shouldInterceptRequest(view, request)
                }

                val body = runCatching {
                    org.json.JSONArray().apply {
                        PtyShellCatalog.list(RuntimeLayout.from(this@MainActivity).rootfs).forEach { shell ->
                            put(
                                org.json.JSONObject()
                                    .put("path", shell.path)
                                    .put("name", shell.name)
                                    .put("acceptable", shell.acceptable),
                            )
                        }
                    }.toString()
                }.getOrElse { error ->
                    runOnUiThread {
                        appendLog("PTY SHELL CATALOG ERROR: ${error.javaClass.simpleName}: ${error.message}")
                    }
                    "[]"
                }

                return WebResourceResponse(
                    "application/json",
                    "UTF-8",
                    200,
                    "OK",
                    mapOf("Cache-Control" to "no-store"),
                    ByteArrayInputStream(body.toByteArray(Charsets.UTF_8)),
                )
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                if (isLocalTerminal(uri)) return false
                if (isLocalServer(uri)) return false
                if (OfficialWorkWebPolicy.shouldKeepInWebView(uri.scheme.orEmpty(), uri.host.orEmpty())) {
                    removeLocalTerminalBridge()
                    return false
                }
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
                val current = url?.let(Uri::parse)
                if (current != null && !isLocalTerminal(current)) {
                    stopLocalAttachSession()
                    removeLocalTerminalBridge()
                }
            }

            override fun onPageFinished(view: WebView, url: String?) {
                progress.visibility = View.GONE
                val currentUrl = url?.let(Uri::parse)
                if (currentUrl != null &&
                    (isLocalServer(currentUrl) ||
                        isLocalTerminal(currentUrl) ||
                        OfficialWorkWebPolicy.shouldKeepInWebView(
                            currentUrl.scheme.orEmpty(),
                            currentUrl.host.orEmpty(),
                        ))
                ) {
                    view.visibility = View.VISIBLE
                }
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError) {
                if (request.isForMainFrame) {
                    removeLocalTerminalBridge()
                    val title = if (localMode) "本地 CodeArts TUI 加载失败" else "官方 CodeArts WorkWeb 加载失败"
                    showStatus(title, "${error.description}\n请检查网络后重试。")
                    appendLog("WEBVIEW ERROR: ${error.description}")
                }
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

    private fun serveCodeArtsWorkbenchRoute(route: CodeArtsFrontendRoute): WebResourceResponse {
        val headers = mapOf("Cache-Control" to "no-store")
        return when (route) {
            CodeArtsFrontendRoute.INDEX ->
                assetResponse("codearts/index.html", "text/html", headers)
            CodeArtsFrontendRoute.STYLESHEET ->
                assetResponse("codearts/codearts.css", "text/css", headers)
            CodeArtsFrontendRoute.SCRIPT ->
                assetResponse("codearts/codearts.js", "application/javascript", headers)
            CodeArtsFrontendRoute.FAVICON ->
                WebResourceResponse(
                    "image/x-icon", null, 200, "OK", headers, ByteArrayInputStream(ByteArray(0)),
                )
            CodeArtsFrontendRoute.OPENAPI_DOCUMENT -> {
                val paths = RuntimeLayout.from(this)
                val document = CodeArtsOpenApiFiles.documentFile(paths.rootfs)
                if (document.isFile && document.length() > 0L) {
                    WebResourceResponse(
                        "text/plain",
                        "UTF-8",
                        200,
                        "OK",
                        headers,
                        document.inputStream().buffered(),
                    )
                } else {
                    val missing = """{"error":"CodeArts API description is not available yet. The service launcher runs codearts generate before starting the server."}"""
                    WebResourceResponse(
                        "application/json",
                        "UTF-8",
                        503,
                        "Service Unavailable",
                        headers,
                        ByteArrayInputStream(missing.toByteArray(Charsets.UTF_8)),
                    )
                }
            }
            CodeArtsFrontendRoute.OPENAPI_SUMMARY -> {
                val paths = RuntimeLayout.from(this)
                val document = CodeArtsOpenApiFiles.documentFile(paths.rootfs)
                val summary = if (document.isFile && document.length() > 0L) {
                    runCatching {
                        CodeArtsOpenApiSummary.parse(document.readText(Charsets.UTF_8))
                    }.getOrNull()
                } else {
                    null
                }
                if (summary != null) {
                    WebResourceResponse(
                        "application/json",
                        "UTF-8",
                        200,
                        "OK",
                        headers,
                        ByteArrayInputStream(summary.toJson().toByteArray(Charsets.UTF_8)),
                    )
                } else {
                    val missing = """{"error":"The installed CodeArts CLI did not provide a parseable OpenAPI description."}"""
                    WebResourceResponse(
                        "application/json",
                        "UTF-8",
                        503,
                        "Service Unavailable",
                        headers,
                        ByteArrayInputStream(missing.toByteArray(Charsets.UTF_8)),
                    )
                }
            }
            CodeArtsFrontendRoute.LOCAL_TERMINAL -> assetResponse("terminal/index.html", "text/html", headers)
            CodeArtsFrontendRoute.TERMINAL_SCRIPT -> assetResponse("terminal/terminal.js", "application/javascript", headers)
            CodeArtsFrontendRoute.TERMINAL_STYLESHEET -> assetResponse("terminal/terminal.css", "text/css", headers)
            CodeArtsFrontendRoute.XTERM_SCRIPT -> assetResponse("terminal/xterm.js", "application/javascript", headers)
            CodeArtsFrontendRoute.XTERM_STYLESHEET -> assetResponse("terminal/xterm.css", "text/css", headers)
        }
    }

    private fun assetResponse(
        assetPath: String,
        mimeType: String,
        headers: Map<String, String>,
    ): WebResourceResponse {
        val stream = assets.open(assetPath)
        return WebResourceResponse(mimeType, "UTF-8", 200, "OK", headers, stream)
    }

    private fun loadOfficialWorkWeb() {
        localMode = false
        localTerminalLoaded = false
        stopLocalAttachSession()
        removeLocalTerminalBridge()
        modeButton.text = "本地 CLI"
        retryButton.text = "重新加载官方工作台"
        statusPanel.visibility = View.GONE
        webView.visibility = View.VISIBLE
        progress.visibility = View.VISIBLE
        appendLog("加载华为云官方 CodeArts WorkWeb：${OfficialWorkWebPolicy.HOME_URL}")
        webView.loadUrl(OfficialWorkWebPolicy.HOME_URL)
    }

    private fun loadLocalTerminal() {
        if (!localMode) return
        statusPanel.visibility = View.GONE
        progress.visibility = View.VISIBLE
        localTerminalLoaded = true
        webView.removeJavascriptInterface(TERMINAL_BRIDGE_NAME)
        webView.addJavascriptInterface(terminalBridge, TERMINAL_BRIDGE_NAME)
        webView.visibility = View.VISIBLE
        appendLog("启动华为云官方 CodeArts attach TUI，连接手机本机 127.0.0.1:4096。")
        webView.loadUrl(LOCAL_TERMINAL_URL)
    }

    private fun isLocalTerminal(uri: Uri): Boolean =
        isLocalServer(uri) && uri.path == LOCAL_TERMINAL_PATH

    private fun removeLocalTerminalBridge() {
        webView.removeJavascriptInterface(TERMINAL_BRIDGE_NAME)
        localTerminalLoaded = false
    }

    private fun stopLocalAttachSession() {
        attachSession?.stop()
        attachSession = null
    }

    private fun appendTerminalOutput(value: String) {
        if (!localMode || !localTerminalLoaded || isFinishing || isDestroyed) return
        val quoted = org.json.JSONObject.quote(value)
        runOnUiThread {
            if (localMode && localTerminalLoaded && !isFinishing && !isDestroyed) {
                webView.evaluateJavascript("window.codeartsTerminalWrite($quoted)", null)
            }
        }
    }

    private fun startLocalAttachSession() {
        if (!localMode || !localTerminalLoaded || attachSession?.isRunning == true) return
        val session = CodeArtsAttachSession(
            context = this,
            onOutput = ::appendTerminalOutput,
            onExit = { exitCode ->
                appendTerminalOutput("\r\n\\u001b[90mCodeArts TUI 已退出（exit=$exitCode）。点击“重新连接”可再次进入。\\u001b[0m\r\n")
            },
        )
        attachSession = session
        runCatching {
            session.start()
        }.onFailure { error ->
            appendTerminalOutput("\r\n\\u001b[31m无法启动官方 CodeArts TUI：${error.message}\\u001b[0m\r\n")
            appendLog("CODEARTS ATTACH ERROR: ${error.javaClass.simpleName}: ${error.message}")
        }
    }

    private fun restartLocalAttachSession() {
        val previous = attachSession
        attachSession = null
        previous?.stop()
        Thread({
            Thread.sleep(650)
            runOnUiThread {
                if (localMode && localTerminalLoaded) startLocalAttachSession()
            }
        }, "codearts-attach-restart").start()
    }

    private inner class LocalTerminalBridge {
        @android.webkit.JavascriptInterface
        fun onReady() {
            runOnUiThread {
                progress.visibility = View.GONE
                startLocalAttachSession()
            }
        }

        @android.webkit.JavascriptInterface
        fun sendInput(value: String) {
            attachSession?.sendInput(value)
        }

        @android.webkit.JavascriptInterface
        fun restart() {
            runOnUiThread { restartLocalAttachSession() }
        }
    }

    private fun toggleProductMode() {
        if (localMode) {
            loadOfficialWorkWeb()
            return
        }
        localMode = true
        modeButton.text = "官方工作台"
        retryButton.text = "重新检测并启动本地 CLI"
        Toast.makeText(
            this,
            "本地 CLI 使用手机内 Ubuntu 环境；官方 WorkWeb 使用华为云云端服务，两者独立运行。",
            Toast.LENGTH_LONG,
        ).show()
        beginStartup()
    }

    private fun beginStartup() {
        if (!localMode || polling.get() || installing.get()) return
        retryButton.text = "重新检测并启动本地 CLI"
        val paths = RuntimeLayout.ensureDirectories(this)
        val missing = RuntimeLayout.missingRequirements(paths)
        if (missing.isNotEmpty()) {
            installRuntime(paths)
            return
        }

        try {
            GuestNetworkConfig.refresh(this, paths.rootfs)
            appendLog("Ubuntu DNS 配置已刷新。")
        } catch (error: Exception) {
            showStatus("无法配置 Ubuntu 网络", error.message ?: error.javaClass.simpleName)
            appendLog("NETWORK ERROR: ${error.javaClass.simpleName}: ${error.message}")
            return
        }

        if (CodeArtsCredentialVault.load(this) == null) {
            showStatus(
                "需要配置 CodeArts 认证",
                "CLI 已成功启动，但当前缺少 CODEARTS_CLI_AK / CODEARTS_CLI_SK。点击下方“配置 / 更新 CodeArts AK、SK”，保存后即可继续启动。",
            )
            appendLog("未配置 CLI AK/SK，暂停服务启动。")
            return
        }

        val settingsFile = CodeArtsWorkspaceTrustSettings.settingsFile(paths.rootfs)
        val trustConfirmationRequired = try {
            CodeArtsWorkspaceTrustSettings.requiresTrustConfirmation(
                settingsFile,
                CodeArtsWorkspaceTrustSettings.GUEST_WORKSPACE_PATH,
            )
        } catch (error: Exception) {
            showStatus(
                "无法读取 CodeArts 工作区信任设置",
                "${error.message ?: error.javaClass.simpleName}\n请检查设置文件后重试。",
            )
            appendLog("WORKSPACE TRUST CONFIG ERROR: ${error.javaClass.name}: ${error.message}")
            return
        }
        if (trustConfirmationRequired) {
            workspaceTrustButton.visibility = View.VISIBLE
            val reason = if (!settingsFile.exists()) {
                "settings.json 尚不存在"
            } else {
                val legacyRestricted = CodeArtsWorkspaceTrustSettings.isRestrictedModeEnabled(settingsFile)
                val folderTrustEnabled = CodeArtsWorkspaceTrustSettings.isFolderTrustEnabled(settingsFile)
                val workspaceTrusted = CodeArtsWorkspaceTrustSettings.isWorkspaceTrusted(
                    settingsFile,
                    CodeArtsWorkspaceTrustSettings.GUEST_WORKSPACE_PATH,
                )
                when {
                    legacyRestricted -> "旧版受限模式 enabled=true"
                    folderTrustEnabled && !workspaceTrusted ->
                        "security.folderTrust.enabled=true，但 security.trustedFolders 尚未包含 /workspace"
                    else -> "工作区信任配置尚未完成"
                }
            }
            showStatus(
                "CodeArts 工作区尚未获信任",
                "原因：$reason。旧版顶层 enabled=false 不会自动把新版 CLI 的 /workspace 加入 trustedFolders。点击下方按钮，只信任应用工作目录 /workspace。",
            )
            appendLog("工作区信任配置未就绪：$reason")
            appendLog("配置文件：${settingsFile.absolutePath}")
            return
        } else {
            workspaceTrustButton.visibility = View.GONE
        }

        polling.set(true)
        RuntimeStatus.lastError = null
        RuntimeStatus.lastExitCode = null
        showStatus("正在启动 CodeArts 本地服务", "正在通过 PRoot 启动 codearts serve，等待本机 Web 服务就绪。")
        appendLog("正在启动 codearts serve…")
        progress.visibility = View.VISIBLE
        try {
            ContextCompat.startForegroundService(
                this,
                Intent(this, CodeArtsRuntimeService::class.java).setAction(CodeArtsRuntimeService.ACTION_START),
            )
        } catch (error: Exception) {
            polling.set(false)
            progress.visibility = View.GONE
            showStatus("无法启动后台服务", error.message ?: error.javaClass.simpleName)
            appendLog("SERVICE ERROR: ${error.javaClass.simpleName}: ${error.message}")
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
                progress.visibility = View.GONE
                if (!localMode) {
                    appendLog("本地 CLI 后台启动检查已结束；当前仍显示官方 WorkWeb。")
                    return@runOnUiThread
                }
                if (connected) {
                    appendLog("CodeArts CLI 服务已在 127.0.0.1:4096 监听，启动官方 TUI 客户端。")
                    loadLocalTerminal()
                } else {
                    val detail = RuntimeStatus.lastError
                        ?: "120 秒内未检测到 127.0.0.1:4096。日志：${paths.log.absolutePath}"
                    showStatus("CodeArts 服务未就绪", detail)
                    appendLog("SERVICE NOT READY: $detail")
                    appendFileTail(paths.log, "CodeArts 服务日志")
                }
            }
        }, "codearts-server-readiness").start()
    }

    private fun showCredentialDialog() {
        val existing = CodeArtsCredentialVault.load(this)
        val akInput = EditText(this).apply {
            hint = "CodeArts CLI AK"
            setSingleLine(true)
            setText(existing?.accessKey.orEmpty())
        }
        val skInput = EditText(this).apply {
            hint = if (existing != null) "输入新的 SK（更新认证时必填）" else "CodeArts CLI SK"
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(akInput, LinearLayout.LayoutParams(-1, -2))
            addView(skInput, LinearLayout.LayoutParams(-1, -2))
        }
        AlertDialog.Builder(this)
            .setTitle("配置华为云码道 CLI 认证")
            .setMessage("请在华为云码道 CLI 认证页面申请 AK/SK。AK 会显示在本地表单，SK 不会回显；两项保存后使用 Android Keystore 加密存储，不写入日志。")
            .setView(form)
            .setNeutralButton("获取 AK/SK") { _, _ ->
                runCatching {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(CLI_AUTH_URL)))
                }.onFailure {
                    Toast.makeText(this, "无法打开认证页面：${it.message}", Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("取消", null)
            .setPositiveButton("加密保存并启动") { _, _ ->
                val credentials = CodeArtsCredentials.create(akInput.text.toString(), skInput.text.toString())
                if (credentials == null) {
                    Toast.makeText(this, "AK 和 SK 都不能为空", Toast.LENGTH_LONG).show()
                    showCredentialDialog()
                    return@setPositiveButton
                }
                CodeArtsCredentialVault.save(this, credentials)
                appendLog("CodeArts CLI AK/SK 已加密保存（日志不显示密钥值）。")
                beginStartup()
            }
            .show()
    }

    private fun showWorkspaceTrustDialog() {
        val paths = RuntimeLayout.from(this)
        val settingsFile = CodeArtsWorkspaceTrustSettings.settingsFile(paths.rootfs)
        val workspacePath = CodeArtsWorkspaceTrustSettings.GUEST_WORKSPACE_PATH
        val currentState = if (!settingsFile.exists()) {
            "当前 settings.json 不存在。"
        } else {
            runCatching {
                val legacyRestricted = CodeArtsWorkspaceTrustSettings.isRestrictedModeEnabled(settingsFile)
                val folderTrustEnabled = CodeArtsWorkspaceTrustSettings.isFolderTrustEnabled(settingsFile)
                val trusted = CodeArtsWorkspaceTrustSettings.isWorkspaceTrusted(settingsFile, workspacePath)
                "旧版受限模式 enabled=$legacyRestricted；security.folderTrust.enabled=$folderTrustEnabled；/workspace 已信任=$trusted。"
            }.getOrElse { error ->
                showStatus("无法解析 CodeArts 设置文件", error.message ?: error.javaClass.simpleName)
                return
            }
        }
        AlertDialog.Builder(this)
            .setTitle("只信任 CodeArts 应用工作目录？")
            .setMessage(
                "$currentState\n\n" +
                    "根因：当前 CLI 有两套独立设置。顶层 enabled=false 只处理旧版受限模式；新版 folder-trust-middleware 还会检查 security.folderTrust.enabled 与 security.trustedFolders。\n\n" +
                    "确认后，本 APK 会把 guest 路径 $workspacePath 合并到 security.trustedFolders，并保留 security.folderTrust.enabled=true（若原来已显式关闭则保持关闭）。不会把 /、/root 或手机共享存储加入信任列表，也不会关闭新版目录信任机制。若旧版顶层 enabled=true，会同时按华为云 CLI FAQ 将它改为 false。\n\n" +
                    "设置文件：\n${settingsFile.absolutePath}"
            )
            .setNegativeButton("保持不变", null)
            .setPositiveButton("只信任 /workspace 并继续") { _, _ ->
                runCatching {
                    CodeArtsWorkspaceTrustSettings.trustWorkspace(settingsFile, workspacePath)
                }.onSuccess {
                    workspaceTrustButton.visibility = View.GONE
                    appendLog("已将 $workspacePath 合并到 security.trustedFolders。")
                    appendLog("security.folderTrust.enabled 保持开启（除非原配置已显式关闭）。")
                    appendLog("旧版顶层 enabled=false，并已校验新旧两套设置。")
                    appendLog("配置文件：${settingsFile.absolutePath}")
                    beginStartup()
                }.onFailure { error ->
                    showStatus("保存 CodeArts 工作区信任设置失败", error.message ?: error.javaClass.simpleName)
                    appendLog("WORKSPACE TRUST SAVE ERROR: ${error.javaClass.name}: ${error.message}")
                }
            }
            .show()
    }

    private fun installRuntime(paths: RuntimeLayout.Paths) {
        if (!installing.compareAndSet(false, true)) return
        retryButton.isEnabled = false
        liveLog.replace("")
        logText.text = ""
        showStatus(
            "正在准备 CodeArts 本地运行环境",
            "安装阶段和官方 CLI 输出会实时显示在下方。发生错误时，点击“复制全部日志”即可发送完整诊断信息。",
        )
        progress.visibility = View.VISIBLE
        appendLog("========== 开始初始化 ==========")
        Thread({
            try {
                RuntimeInstaller(this).install { message ->
                    runOnUiThread {
                        statusMessage.text = message
                        appendLog(message)
                    }
                }
                runOnUiThread {
                    installing.set(false)
                    retryButton.isEnabled = true
                    progress.visibility = View.GONE
                    if (!localMode) {
                        appendLog("本地运行环境安装已完成；当前仍显示官方 WorkWeb。")
                        return@runOnUiThread
                    }
                    val remaining = RuntimeLayout.missingRequirements(paths)
                    if (remaining.isEmpty()) {
                        appendLog("========== 初始化完成 ==========")
                        showStatus("CodeArts 运行环境已就绪", "正在启动本机 Web 管理服务…")
                        beginStartup()
                    } else {
                        showStatus(
                            "运行环境尚未完全就绪",
                            remaining.joinToString("\n") + "\n\n修复问题后可以重新检测并继续安装。",
                        )
                        appendLog("仍缺少组件：${remaining.joinToString("；")}")
                    }
                }
            } catch (error: Exception) {
                runOnUiThread {
                    installing.set(false)
                    retryButton.isEnabled = true
                    progress.visibility = View.GONE
                    if (!localMode) {
                        appendLog("本地运行环境安装失败（已保留日志）；当前仍显示官方 WorkWeb。")
                        appendFileTail(paths.installLog, "安装日志")
                        return@runOnUiThread
                    }
                    val detail = (error.message ?: error.javaClass.simpleName) +
                        "\n\n完整输出已载入下方日志。"
                    showStatus("CodeArts 环境初始化失败", detail)
                    appendFileTail(paths.installLog, "安装日志")
                    appendLog("INSTALLATION FAILED: ${error.javaClass.name}: ${error.message}")
                }
            }
        }, "codearts-runtime-installer").start()
    }

    private fun appendLog(line: String) {
        liveLog.append(line)
        logText.text = liveLog.snapshot().ifBlank { "等待初始化输出…" }
        logScroll.post { logScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun appendFileTail(file: File, heading: String) {
        if (!file.isFile) {
            appendLog("$heading：文件不存在（${file.absolutePath}）")
            return
        }
        runCatching {
            val content = file.readText(Charsets.UTF_8)
            liveLog.replace(content)
            logText.text = liveLog.snapshot().ifBlank { "$heading：暂无输出" }
            logScroll.post { logScroll.fullScroll(View.FOCUS_DOWN) }
        }.onFailure {
            appendLog("$heading 读取失败：${it.message}")
        }
    }

    private fun copyRuntimeLogs() {
        val paths = RuntimeLayout.from(this)
        val text = buildString {
            appendLine("=== Runtime installation log ===")
            if (paths.installLog.isFile) appendLine(paths.installLog.readText(Charsets.UTF_8))
            appendLine()
            appendLine("=== CodeArts service log ===")
            if (paths.log.isFile) appendLine(paths.log.readText(Charsets.UTF_8))
        }
        val clipboard = getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText("CodeArts runtime logs", text))
        Toast.makeText(this, "完整日志已复制，可以直接粘贴发送", Toast.LENGTH_SHORT).show()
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
        retryButton.text = if (localMode) "重新检测并启动本地 CLI" else "重新加载官方工作台"
        statusPanel.visibility = View.VISIBLE
        retryButton.visibility = View.VISIBLE
        webView.visibility = View.GONE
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
        stopLocalAttachSession()
        removeLocalTerminalBridge()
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
        private const val LOCAL_TERMINAL_URL = "http://127.0.0.1:4096/__codearts/terminal"
        private const val LOCAL_TERMINAL_PATH = "/__codearts/terminal"
        private const val TERMINAL_BRIDGE_NAME = "AndroidTerminal"
        private const val CLI_AUTH_URL = "https://codearts.huaweicloud.com/portal/settings/cli-auth"
        private const val MAX_VISIBLE_LOG_LINES = 260
    }
}
