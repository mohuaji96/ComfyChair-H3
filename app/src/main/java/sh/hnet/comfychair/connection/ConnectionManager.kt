package sh.hnet.comfychair.connection

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.SystemClock
import android.util.Base64
import android.widget.Toast
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import java.nio.ByteBuffer
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import sh.hnet.comfychair.burst.BurstWatchService
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject
import sh.hnet.comfychair.ComfyUIClient
import sh.hnet.comfychair.R
import sh.hnet.comfychair.cache.MediaCache
import sh.hnet.comfychair.cache.MediaStateHolder
import sh.hnet.comfychair.cache.ResultThumbnails
import sh.hnet.comfychair.model.AuthCredentials
import sh.hnet.comfychair.queue.JobFailure
import sh.hnet.comfychair.queue.JobRegistry
import sh.hnet.comfychair.queue.QueueSnapshot
import sh.hnet.comfychair.repository.GalleryRepository
import sh.hnet.comfychair.storage.AppSettings
import sh.hnet.comfychair.storage.ObjectInfoCache
import sh.hnet.comfychair.util.AppErrors
import sh.hnet.comfychair.util.DebugLogger
import sh.hnet.comfychair.util.Obfuscator
import sh.hnet.comfychair.workflow.NodeTypeRegistry
import sh.hnet.comfychair.workflow.TemplateKeyRegistry

/**
 * Connection state representing whether the app is connected to a ComfyUI server.
 */
sealed class ConnectionState {
    data object Disconnected : ConnectionState()
    data class Connected(
        val serverId: String,
        val hostname: String,
        val port: Int,
        val protocol: String,
        val clientId: String
    ) : ConnectionState()
    /** Offline mode - using cached data without actual server connection */
    data class OfflineConnected(
        val serverId: String
    ) : ConnectionState()
}

/**
 * Central manager for ComfyUI server connection.
 *
 * This singleton provides:
 * - Single source of truth for connection state
 * - Shared ComfyUIClient instance for all components
 * - Centralized WebSocket lifecycle management with event broadcasting
 * - Automatic cache invalidation on disconnect
 *
 * WebSocket Architecture:
 * - ConnectionManager owns the WebSocket listener and broadcasts parsed events via SharedFlow
 * - Multiple GenerationViewModels can subscribe without conflict
 * - Handles keepalive pings and automatic reconnection
 *
 * Usage:
 * 1. Call [connect] after successful connection test in LoginScreen
 * 2. Call [openWebSocket] to establish WebSocket connection
 * 3. Subscribe to [webSocketMessages] for parsed events
 * 4. Subscribe to [webSocketState] for connection status
 * 5. Call [disconnect] on logout or connection change
 */
object ConnectionManager {
    private const val TAG = "Connection"
    const val CLIENT_ID_PREFS = "ConnectionClientIds"
    private const val KEEPALIVE_INTERVAL_MS = 30000L
    private val MAX_RECONNECT_ATTEMPTS = ConnectionPolicy.MAX_RECONNECT_ATTEMPTS
    /**
     * Preview payloads this app can turn into a picture or short clip: stills, animated WebP,
     * fragmented MP4 (which `ModelPreviewOverrideKJ` prefers whenever PyAV/x264 is available on the
     * server), and the empty mime sent on step 0's initial noise frame.
     */
    private val PREVIEW_MIMES = setOf("", "image/jpeg", "image/png", "image/webp", "video/mp4")

    /**
     * An animated WebP needs the platform decoder; below API 28 the bytes fall through to
     * [BitmapFactory], which paints the first frame — a still, but never a blank card.
     */
    private fun decodeAnimated(bytes: ByteArray): Drawable? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        return runCatching {
            ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(bytes)))
                .takeIf { it is AnimatedImageDrawable }
        }.getOrNull()
    }

    /** Extracts a poster frame from an in-memory MP4 preview clip so the card never flashes black. */
    private fun decodeVideoPoster(bytes: ByteArray): Bitmap? = runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(object : MediaDataSource() {
                override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                    if (position >= bytes.size) return -1
                    val count = minOf(size, (bytes.size - position).toInt())
                    System.arraycopy(bytes, position.toInt(), buffer, offset, count)
                    return count
                }
                override fun getSize(): Long = bytes.size.toLong()
                override fun close() {}
            })
            retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(0)
        } finally {
            runCatching { retriever.release() }
        }
    }.getOrNull()

    // Connection state
    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    // WebSocket state - observable by subscribers
    private val _webSocketState = MutableStateFlow<WebSocketState>(WebSocketState.Disconnected)
    val webSocketState: StateFlow<WebSocketState> = _webSocketState.asStateFlow()

    // WebSocket messages - parsed and broadcast to all subscribers
    private val _webSocketMessages = MutableSharedFlow<WebSocketMessage>(
        replay = 0,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val webSocketMessages: SharedFlow<WebSocketMessage> = _webSocketMessages.asSharedFlow()

    // Connection alert dialog state - single source of truth
    private val _connectionAlertState = MutableStateFlow<ConnectionAlertState?>(null)
    val connectionAlertState: StateFlow<ConnectionAlertState?> = _connectionAlertState.asStateFlow()

    // Connection check in progress (for "Connecting..." button state)
    private val _isConnecting = MutableStateFlow(false)
    val isConnecting: StateFlow<Boolean> = _isConnecting.asStateFlow()

    // Reconnection in progress (for "Reconnecting..." dialog button state)
    private val _isReconnecting = MutableStateFlow(false)
    val isReconnecting: StateFlow<Boolean> = _isReconnecting.asStateFlow()

    // Session expired signal for browser-based (Cookie) authentication.
    // Set by the AuthInterceptor when a 401/403 or an SSO redirect is detected.
    private val _sessionExpired = MutableStateFlow(false)
    val sessionExpired: StateFlow<Boolean> = _sessionExpired.asStateFlow()

    private var _client: ComfyUIClient? = null

    // Bumped by each /object_info fetch and by every change of server, so an older fetch's answer is dropped
    @Volatile
    private var objectInfoFetch = 0
    private var _clientId: String? = null
    private var _applicationContext: Context? = null

    /**
     * 服务端当下正在执行的那笔任务号。
     *
     * 采样预览帧本身不带任务号（预览节点不报它），可它一定属于正在跑的那一笔——记下
     * 「谁在跑」，帧就跟着有了归属。没有这一层，别的客户端（或别的页面）正在跑的画面
     * 会被当成自己的进度画上来。
     */
    @Volatile
    var executingPromptId: String? = null
        private set

    // Shared node type registry (populated from /object_info)
    val nodeTypeRegistry = NodeTypeRegistry()

    // Shared model cache (populated from /object_info)
    private val _modelCache = MutableStateFlow(ModelCache())
    val modelCache: StateFlow<ModelCache> = _modelCache.asStateFlow()

    // WebSocket management
    private var reconnectAttempts = 0
    // Last queue_remaining seen in a WS status message and when we last polled /queue on a mismatch, for throttling
    private var lastStatusQueueRemaining: Int? = null
    private var lastStaleQueuePollAt = 0L
    // A connection lost while the app was in the background, reconnected when it's back (see scheduleReconnect)
    @Volatile
    var isReconnectPostponed = false
        private set
    private var keepaliveJob: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // Reconnection coordination - prevents race conditions between multiple reconnection paths
    private var reconnectionSessionId = 0L
    private var pendingReconnectJob: Job? = null
    // The delayed retry scheduled by scheduleReconnect(). Kept apart from pendingReconnectJob so a successful open can
    // cancel just that retry without cancelling the reconnect loop that opened the socket.
    private var scheduledReconnectJob: Job? = null
    // Stamps of the sockets: only the socket opened last may still change state (see ConnectionPolicy.SocketAttempts)
    private val socketAttempts = ConnectionPolicy.SocketAttempts()
    // Elapsed realtime of last confirmed WebSocket open or inbound message, for stale-socket probing on resume
    @Volatile
    private var lastWsActivityAtMs: Long = 0L
    // System network callback so Wi-Fi/cellular switches and recovery trigger immediate reconnect
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    @Volatile
    private var activeNetworkHandle: Long? = null
    @Volatile
    private var networkLostSeen: Boolean = false

    /**
     * Flag indicating that the user explicitly logged out.
     * Used to prevent auto-connect on the login screen after logout.
     */
    var isUserInitiatedLogout: Boolean = false
        private set

    /**
     * Clear the logout flag. Called after login screen checks it.
     */
    fun clearLogoutFlag() {
        isUserInitiatedLogout = false
        // A fresh login starts with a fresh retry budget: logout parks it at its limit so no auto-reconnect follows
        reconnectAttempts = ConnectionPolicy.attemptsAfterConnect(reconnectAttempts)
    }

    /**
     * Acknowledge that the session-expiry event has been handled.
     * Call this after presenting the re-authentication UI to the user.
     * Also re-arms the AuthInterceptor so it can detect the next expiry.
     */
    fun resetSessionExpired() {
        _sessionExpired.value = false
        _client?.resetSessionExpiredFlag()
        DebugLogger.d(TAG, "Session expiry acknowledged, detection re-armed")
    }

    /**
     * Update the credentials used for subsequent requests without reconnecting.
     * Intended for refreshing browser-session cookies after re-authentication.
     * Also re-arms session-expiry detection.
     *
     * @param credentials New credentials (typically [AuthCredentials.Cookie])
     */
    fun updateCredentials(credentials: AuthCredentials) {
        _client?.setCredentials(credentials)
        _client?.resetSessionExpiredFlag()
        DebugLogger.d(TAG, "Credentials updated")
    }

    /**
     * Get the shared ComfyUIClient instance.
     * @throws IllegalStateException if not connected
     */
    val client: ComfyUIClient
        get() = _client ?: throw IllegalStateException("ConnectionManager: Not connected to server")

    /**
     * Get the shared ComfyUIClient instance, or null if not connected.
     */
    val clientOrNull: ComfyUIClient?
        get() = _client

    /**
     * Current hostname, or empty string if not connected.
     */
    val hostname: String
        get() = (connectionState.value as? ConnectionState.Connected)?.hostname ?: ""

    /**
     * Current port, or 8188 if not connected.
     */
    val port: Int
        get() = (connectionState.value as? ConnectionState.Connected)?.port ?: 8188

    /**
     * Current protocol ("http" or "https"), or "http" if not connected.
     */
    val protocol: String
        get() = (connectionState.value as? ConnectionState.Connected)?.protocol ?: "http"

    /**
     * Current server ID, or null if not connected (includes offline mode).
     */
    val currentServerId: String?
        get() = when (val state = connectionState.value) {
            is ConnectionState.Connected -> state.serverId
            is ConnectionState.OfflineConnected -> state.serverId
            else -> null
        }

    /**
     * Current client ID for WebSocket communication.
     */
    val clientId: String
        get() = _clientId ?: ""

    /**
     * Whether currently connected to a server.
     */
    val isConnected: Boolean
        get() = connectionState.value is ConnectionState.Connected

    /**
     * Whether WebSocket is currently connected.
     */
    val isWebSocketConnected: Boolean
        get() = webSocketState.value is WebSocketState.Connected

    /**
     * Establish connection to a ComfyUI server.
     *
     * This should be called after a successful connection test in LoginScreen.
     * If already connected to the same server, this is a no-op.
     * If connected to a different server, caches are invalidated first.
     *
     * @param context Application context
     * @param serverId Server UUID for per-server storage scoping
     * @param hostname Server hostname
     * @param port Server port
     * @param protocol Detected protocol ("http" or "https")
     * @param credentials Authentication credentials for the server
     */
    @Synchronized
    fun connect(
        context: Context,
        serverId: String,
        hostname: String,
        port: Int,
        protocol: String,
        credentials: AuthCredentials = AuthCredentials.None
    ) {
        DebugLogger.i(TAG, "Connecting to ${Obfuscator.hostname(hostname)} (protocol: $protocol, serverId: $serverId)")
        // A fresh connection must be able to auto-reconnect when its first drop comes (logout parked the budget)
        reconnectAttempts = ConnectionPolicy.attemptsAfterConnect(reconnectAttempts)
        lastStatusQueueRemaining = null
        lastStaleQueuePollAt = 0L
        val current = connectionState.value

        // Check if already connected to the same server with unchanged settings. An edited server
        // entry keeps its ID, so the connection parameters must match as well; otherwise the old
        // client would keep sending requests to the previous host.
        if (current is ConnectionState.Connected &&
            current.serverId == serverId &&
            current.hostname == hostname &&
            current.port == port &&
            current.protocol == protocol &&
            _client?.getCredentials() == credentials) {
            DebugLogger.d(TAG, "Already connected to same server, skipping")
            return
        }

        // Disconnect from previous server (or previous settings of the same server) if any
        if (current is ConnectionState.Connected) {
            DebugLogger.d(TAG, "Disconnecting from previous server")
            objectInfoFetch++
            closeWebSocketInternal()
            invalidateAll()
            _client?.shutdown()
        }

        // The server sends a job's progress and completion only to the client ID that queued it: keep one per server, so
        // jobs restored after a restart are still reported to this app
        _clientId = clientIdFor(context, serverId)

        // Store application context for offline cache operations
        _applicationContext = context.applicationContext

        // Create shared client with detected protocol, shared client ID, and credentials
        _client = ComfyUIClient(context.applicationContext, hostname, port, credentials).apply {
            setWorkingProtocol(protocol)
            setClientId(_clientId!!)
            setOnSessionExpired {
                DebugLogger.w(TAG, "Browser auth session expired — notifying UI")
                _sessionExpired.value = true
            }
        }

        _connectionState.value = ConnectionState.Connected(
            serverId = serverId,
            hostname = hostname,
            port = port,
            protocol = protocol,
            clientId = _clientId!!
        )
        DebugLogger.i(TAG, "Connected successfully")
        registerNetworkCallback(context.applicationContext)

        // Fetch server data (node types and model lists) after connection
        fetchServerData()
    }

    /** This app's client ID for a server: random, kept across restarts (as ComfyUI's own frontend keeps it per tab). */
    private fun clientIdFor(context: Context, serverId: String): String {
        val prefs = context.getSharedPreferences(CLIENT_ID_PREFS, Context.MODE_PRIVATE)
        val key = "client_id_$serverId"
        return prefs.getString(key, null) ?: "comfychair_android_${UUID.randomUUID()}".also {
            prefs.edit().putString(key, it).apply()
        }
    }

    /**
     * Disconnect from the current server and clear all caches.
     * Called on logout or when connection needs to be reset.
     */
    @Synchronized
    fun disconnect() {
        if (connectionState.value is ConnectionState.Disconnected) {
            return
        }

        DebugLogger.i(TAG, "Disconnecting")
        unregisterNetworkCallback()
        lastWsActivityAtMs = 0L
        pendingReconnectJob?.cancel()
        pendingReconnectJob = null
        isReconnectPostponed = false
        lastStatusQueueRemaining = null
        lastStaleQueuePollAt = 0L
        objectInfoFetch++
        closeWebSocketInternal()
        invalidateAll()
        _client?.shutdown()
        _client = null
        _clientId = null
        _sessionExpired.value = false
        _connectionState.value = ConnectionState.Disconnected
        DebugLogger.i(TAG, "Disconnected")
    }

    /**
     * Logout from the server. Sets the logout flag to prevent auto-reconnect.
     * Called when user explicitly logs out via the UI.
     */
    fun logout() {
        DebugLogger.i(TAG, "User initiated logout")
        isUserInitiatedLogout = true
        pendingReconnectJob?.cancel()
        pendingReconnectJob = null
        reconnectAttempts = ConnectionPolicy.attemptsAfterLogout()  // Prevent reconnection attempts
        disconnect()
    }

    /**
     * Reset reconnection attempt counter and state.
     * Called when user chooses to retry connection from the connection alert dialog.
     */
    fun resetReconnectAttempts() {
        DebugLogger.i(TAG, "Resetting reconnect attempts")
        reconnectAttempts = 0
        _webSocketState.value = WebSocketState.Disconnected
    }

    /**
     * Start a new reconnection session.
     * Cancels any pending auto-reconnect and returns a new session ID.
     * Call at the start of any reconnection entry point (manual retry, silent reconnect, or ensureConnection).
     */
    private fun startNewReconnectionSession(): Long {
        pendingReconnectJob?.cancel()
        pendingReconnectJob = null
        scheduledReconnectJob?.cancel()
        scheduledReconnectJob = null
        isReconnectPostponed = false
        return ++reconnectionSessionId
    }

    /**
     * Check if a reconnection session is still valid.
     * Used in callbacks to detect and ignore stale results.
     */
    private fun isSessionValid(sessionId: Long): Boolean {
        return sessionId == reconnectionSessionId
    }

    /**
     * Show the connection alert dialog.
     * This is the single entry point for showing connection dialogs from anywhere in the app.
     *
     * @param context Context for checking offline cache availability
     * @param failureType The type of connection failure
     */
    fun showConnectionAlert(context: Context, failureType: ConnectionFailure) {
        val hasCache = when {
            failureType == ConnectionFailure.STALLED -> false
            failureType == ConnectionFailure.AUTHENTICATION -> false
            failureType == ConnectionFailure.CERTIFICATE -> false
            AppSettings.isMemoryFirstCache(context) -> false
            else -> hasOfflineCache(context, currentServerId ?: "")
        }
        DebugLogger.d(TAG, "showConnectionAlert: failureType=$failureType, hasCache=$hasCache")
        _connectionAlertState.value = ConnectionAlertState(failureType, hasCache)
    }

    /**
     * Clear the connection alert dialog.
     * Called when user dismisses the dialog or takes an action (retry, go offline, etc.).
     */
    fun clearConnectionAlert() {
        DebugLogger.d(TAG, "clearConnectionAlert")
        _connectionAlertState.value = null
    }

    /**
     * Ensure connection is ready before an operation.
     * Always verifies with HTTP test - don't trust cached WebSocket state.
     * Sets isConnecting state for UI feedback (e.g., "Connecting..." button).
     *
     * @param context Context for dialog
     * @param onResult Callback with success (true) or failure (false).
     *                 On failure, dialog is already shown via showConnectionAlert.
     */
    fun ensureConnection(context: Context, onResult: (success: Boolean) -> Unit) {
        DebugLogger.d(TAG, "ensureConnection: verifying connection")
        _isConnecting.value = true

        val client = _client
        if (client == null) {
            DebugLogger.w(TAG, "ensureConnection: no client")
            _isConnecting.value = false
            showConnectionAlert(context, ConnectionFailure.NETWORK)
            onResult(false)
            return
        }

        val sessionId = startNewReconnectionSession()  // Cancel any pending auto-reconnect

        // Always verify with HTTP test - don't trust cached state
        client.testConnection(preferKnownProtocol = true) { success, _, _, failureType ->
            scope.launch {
                // Ignore stale callback if another reconnection started
                if (!isSessionValid(sessionId)) {
                    DebugLogger.d(TAG, "ensureConnection: ignoring stale callback (session $sessionId)")
                    return@launch
                }

                if (success) {
                    DebugLogger.d(TAG, "ensureConnection: server reachable")
                    // Server reachable - ensure WebSocket is connected
                    if (isWebSocketConnected) {
                        _isConnecting.value = false
                        onResult(true)
                    } else {
                        DebugLogger.i(TAG, "ensureConnection: opening WebSocket")
                        openWebSocket()
                        val finalState = withTimeoutOrNull(10000L) {
                            _webSocketState.first { it is WebSocketState.Connected || it is WebSocketState.Failed }
                        }
                        _isConnecting.value = false
                        when (finalState) {
                            is WebSocketState.Connected -> {
                                DebugLogger.i(TAG, "ensureConnection: WebSocket connected")
                                onResult(true)
                            }
                            else -> {
                                DebugLogger.w(TAG, "ensureConnection: WebSocket failed")
                                showConnectionAlert(context, ConnectionFailure.NETWORK)
                                onResult(false)
                            }
                        }
                    }
                } else {
                    _isConnecting.value = false
                    DebugLogger.w(TAG, "ensureConnection: server unreachable, failureType=$failureType")
                    showConnectionAlert(context, failureType)
                    onResult(false)
                }
            }
        }
    }

    /**
     * Retry connection with a single attempt, triggered by user tapping "Reconnect" in the dialog.
     * Sets isReconnecting state for UI feedback (spinner on button).
     * Shows Toast and keeps dialog open on failure.
     * Closes dialog on success.
     */
    fun retrySingleAttempt(context: Context) {
        DebugLogger.d(TAG, "retrySingleAttempt: called, _client=${if (_client != null) "exists" else "NULL"}")
        _isReconnecting.value = true

        val sessionId = startNewReconnectionSession()  // Cancel any pending auto-reconnect

        val client = _client ?: run {
            DebugLogger.w(TAG, "retrySingleAttempt: aborting - client is null")
            _isReconnecting.value = false
            AppErrors.report(context, R.string.error_reconnect_failed)
            return
        }

        DebugLogger.i(TAG, "User initiated single retry attempt (session $sessionId)")
        _webSocketState.value = WebSocketState.Disconnected

        // Retire the socket being replaced so its close doesn't read as a new drop
        socketAttempts.next()
        client.closeWebSocket()
        DebugLogger.d(TAG, "retrySingleAttempt: closed WebSocket, calling testConnection")
        client.testConnection(preferKnownProtocol = true) { success, errorMessage, _, failureType ->
            scope.launch {
                // Ignore stale callback if session has changed
                if (!isSessionValid(sessionId)) {
                    DebugLogger.d(TAG, "retrySingleAttempt: ignoring stale callback (session $sessionId)")
                    _isReconnecting.value = false
                    return@launch
                }

                DebugLogger.d(TAG, "retrySingleAttempt: testConnection callback - success=$success, failureType=$failureType")
                if (success) {
                    DebugLogger.i(TAG, "Single retry succeeded, opening WebSocket")
                    reconnectAttempts = 0
                    openWebSocket()

                    // Wait for WebSocket to actually connect before clearing dialog
                    val finalState = withTimeoutOrNull(10000L) {
                        _webSocketState.first { it is WebSocketState.Connected || it is WebSocketState.Failed }
                    }

                    _isReconnecting.value = false
                    if (finalState is WebSocketState.Connected) {
                        DebugLogger.i(TAG, "WebSocket connected, clearing dialog")
                        clearConnectionAlert()
                    } else {
                        DebugLogger.w(TAG, "WebSocket failed to connect after successful HTTP test")
                        AppErrors.report(context, R.string.error_reconnect_failed)
                    }
                } else {
                    _isReconnecting.value = false
                    DebugLogger.w(TAG, "Single retry failed: $failureType")
                    _webSocketState.value = WebSocketState.Failed(
                        reason = errorMessage,
                        failureType = failureType
                    )
                    AppErrors.report(context, R.string.error_reconnect_failed)
                }
            }
        }
    }

    /**
     * Attempt a silent reconnection when app returns from background or network recovers.
     * - If already Connected and traffic arrived recently, invokes [onConnected] immediately.
     * - If Connected but idle past [ConnectionPolicy.RESUME_STALE_THRESHOLD_MS], actively probes so
     *   half-open background sockets are caught and rebuilt right away.
     * - Retries gently ([ConnectionPolicy.SILENT_RECONNECT_DELAYS_MS]) to give waking networks time.
     */
    fun attemptSilentReconnect(onConnected: (() -> Unit)? = null) {
        val state = _webSocketState.value
        if (state is WebSocketState.Connecting) {
            DebugLogger.d(TAG, "attemptSilentReconnect: state=$state, waiting for the active attempt")
            // Do not swallow the foreground resync callback: fire it once this attempt settles.
            scope.launch {
                val settled = _webSocketState.first { it is WebSocketState.Connected || it is WebSocketState.Failed }
                if (settled is WebSocketState.Connected) onConnected?.invoke()
            }
            return
        }

        val client = _client ?: run {
            DebugLogger.w(TAG, "attemptSilentReconnect: client is null")
            return
        }

        if (state is WebSocketState.Connected) {
            val now = SystemClock.elapsedRealtime()
            if (!ConnectionPolicy.shouldProbeOnResume(state, lastWsActivityAtMs, now)) {
                DebugLogger.d(TAG, "attemptSilentReconnect: fresh Connected socket, skipping")
                onConnected?.invoke()
                return
            }
            val sessionId = startNewReconnectionSession()
            DebugLogger.i(TAG, "Probing potentially stale Connected socket on resume")
            pendingReconnectJob = scope.launch {
                val (ok, _, failureType) = testConnectionAsync(client, preferKnownProtocol = true)
                if (!isSessionValid(sessionId)) return@launch
                if (ok && client.sendWebSocketMessage("{\"type\":\"ping\"}")) {
                    lastWsActivityAtMs = SystemClock.elapsedRealtime()
                    DebugLogger.d(TAG, "Resume probe confirmed live socket")
                    onConnected?.invoke()
                    return@launch
                }
                DebugLogger.i(TAG, "Resume probe detected stale socket (ok=$ok, failure=$failureType), rebuilding")
                runSilentReconnectLoop(client, sessionId, onConnected)
            }
            return
        }

        val sessionId = startNewReconnectionSession()
        DebugLogger.i(TAG, "Attempting gentle silent reconnect (session $sessionId)")
        pendingReconnectJob = scope.launch {
            runSilentReconnectLoop(client, sessionId, onConnected)
        }
    }

    private suspend fun testConnectionAsync(
        client: ComfyUIClient,
        preferKnownProtocol: Boolean
    ): Triple<Boolean, String?, ConnectionFailure> = suspendCancellableCoroutine { cont ->
        client.testConnection(preferKnownProtocol = preferKnownProtocol) { success, errorMessage, _, failureType ->
            if (cont.isActive) cont.resume(Triple(success, errorMessage, failureType))
        }
    }

    private suspend fun runSilentReconnectLoop(
        client: ComfyUIClient,
        sessionId: Long,
        onConnected: (() -> Unit)?
    ) {
        var lastError: String? = null
        var lastFailureType = ConnectionFailure.NETWORK
        var attempt = 0
        while (true) {
            val delayMs = ConnectionPolicy.silentReconnectDelayMs(attempt) ?: break
            if (delayMs > 0L) delay(delayMs)
            if (!isSessionValid(sessionId)) return

            _webSocketState.value = WebSocketState.Disconnected
            // Retire the socket before replacing it: its close callback must not look like a fresh drop
            socketAttempts.next()
            client.closeWebSocket()
            val (success, errorMessage, failureType) = testConnectionAsync(client, preferKnownProtocol = true)
            if (!isSessionValid(sessionId)) return

            if (success) {
                DebugLogger.i(TAG, "Silent reconnect attempt ${attempt + 1} reached server, opening WebSocket")
                reconnectAttempts = 0
                openWebSocket()
                val wsResult = withTimeoutOrNull(8_000L) {
                    _webSocketState.first { it is WebSocketState.Connected || it is WebSocketState.Failed }
                }
                if (!isSessionValid(sessionId)) return
                if (wsResult is WebSocketState.Connected) {
                    onConnected?.invoke()
                    return
                }
                lastError = (wsResult as? WebSocketState.Failed)?.reason ?: "WebSocket connect timed out"
                lastFailureType = ConnectionFailure.NETWORK
            } else if (failureType == ConnectionFailure.AUTHENTICATION || failureType == ConnectionFailure.CERTIFICATE) {
                DebugLogger.w(TAG, "Silent reconnect rejected: $failureType")
                _webSocketState.value = WebSocketState.Failed(reason = errorMessage, failureType = failureType)
                return
            } else {
                lastError = errorMessage
                lastFailureType = failureType
            }
            attempt++
        }

        if (!isSessionValid(sessionId)) return
        DebugLogger.w(TAG, "Silent reconnect exhausted retries: $lastFailureType")
        _webSocketState.value = WebSocketState.Failed(reason = lastError, failureType = lastFailureType)
    }

    private fun registerNetworkCallback(appContext: Context) {
        if (networkCallback != null) return
        val cm = appContext.getSystemService(ConnectivityManager::class.java) ?: return
        activeNetworkHandle = null
        networkLostSeen = false
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val handle = network.networkHandle
                val previous = activeNetworkHandle
                activeNetworkHandle = handle
                if (networkLostSeen || (previous != null && previous != handle)) {
                    networkLostSeen = false
                    onNetworkRecovered()
                }
            }

            override fun onLost(network: Network) {
                if (activeNetworkHandle == network.networkHandle) {
                    networkLostSeen = true
                }
            }
        }
        runCatching {
            cm.registerDefaultNetworkCallback(cb)
            networkCallback = cb
        }.onFailure {
            DebugLogger.w(TAG, "Could not register network callback: ${Obfuscator.error(it)}")
        }
    }

    private fun unregisterNetworkCallback() {
        val cb = networkCallback ?: return
        networkCallback = null
        activeNetworkHandle = null
        networkLostSeen = false
        val cm = _applicationContext?.getSystemService(ConnectivityManager::class.java) ?: return
        runCatching { cm.unregisterNetworkCallback(cb) }
    }

    private fun onNetworkRecovered() {
        DebugLogger.i(TAG, "System network recovered/switched")
        BurstWatchService.wake()
        val ctx = _applicationContext ?: return
        if (_client == null || AppSettings.isOfflineMode(ctx)) return
        val hasActiveWork = JobRegistry.queueState.value.ownActiveJobCount > 0 || BurstWatchService.hasLiveBurst(ctx)
        if (!isAppStarted() && !hasActiveWork) return
        scope.launch {
            reconnectAttempts = 0
            attemptSilentReconnect {
                pollQueueStatus()
            }
        }
    }

    /**
     * Clear all connection-dependent caches.
     */
    private fun invalidateAll() {
        GalleryRepository.getInstance().reset()
        MediaStateHolder.clearAll()
        MediaCache.reset()
        ResultThumbnails.clear()
        JobRegistry.clear()
        // Clear model cache and node registry
        _modelCache.value = ModelCache()
        nodeTypeRegistry.clear()
    }

    // WebSocket management

    fun ensureWebSocket(): Boolean {
        val state = _webSocketState.value
        if (state is WebSocketState.Connected || state is WebSocketState.Connecting) return true
        DebugLogger.i(TAG, "ensureWebSocket: re-opening, was=$state")
        reconnectAttempts = 0
        _isConnecting.value = false
        _isReconnecting.value = false
        return openWebSocket()
    }

    /**
     * Open WebSocket connection with centralized event handling.
     * Events are parsed and broadcast via [webSocketMessages] SharedFlow.
     * @return true if connection attempt started
     */
    fun openWebSocket(): Boolean {
        DebugLogger.d(TAG, "openWebSocket: called, currentState=${_webSocketState.value}")
        val client = _client ?: run {
            DebugLogger.w(TAG, "Cannot open WebSocket: client is null")
            return false
        }
        val id = _clientId ?: run {
            DebugLogger.w(TAG, "Cannot open WebSocket: clientId is null")
            return false
        }

        // Already connected or connecting
        if (_webSocketState.value is WebSocketState.Connected ||
            _webSocketState.value is WebSocketState.Connecting) {
            DebugLogger.d(TAG, "WebSocket already connected/connecting - skipping open")
            return true
        }

        DebugLogger.i(TAG, "Opening WebSocket connection")
        _webSocketState.value = WebSocketState.Connecting
        // Only the socket opened last may report: a replaced or deliberately closed one keeps an older token, and its
        // late failure used to be taken for a fresh drop (the dialog then flashed every 2 s as each retry closed the
        // socket that had just connected).
        val attempt = socketAttempts.next()

        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (!socketAttempts.accepts(attempt)) {
                    DebugLogger.d(TAG, "Ignoring onOpen from a replaced socket")
                    return
                }
                DebugLogger.i(TAG, "WebSocket connected")
                reconnectAttempts = 0
                // The link is live: a retry that was already scheduled would close it again in a moment
                scheduledReconnectJob?.cancel()
                scheduledReconnectJob = null
                lastWsActivityAtMs = SystemClock.elapsedRealtime()
                _webSocketState.value = WebSocketState.Connected

                // Clear any pending connection dialog and reset flags
                // This handles the case where auto-reconnect succeeds while dialog is open
                if (_connectionAlertState.value != null) {
                    DebugLogger.i(TAG, "WebSocket connected, clearing dialog")
                    _connectionAlertState.value = null
                }
                _isReconnecting.value = false
                _isConnecting.value = false

                startKeepalive()
                GalleryRepository.getInstance().startBackgroundPreload()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                lastWsActivityAtMs = SystemClock.elapsedRealtime()
                parseAndEmitMessage(text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                lastWsActivityAtMs = SystemClock.elapsedRealtime()
                parseAndEmitBinaryMessage(bytes)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (!socketAttempts.accepts(attempt)) {
                    DebugLogger.d(TAG, "Ignoring failure from a replaced socket: ${t::class.simpleName}")
                    return
                }
                DebugLogger.e(TAG, "WebSocket connection failed: ${t::class.simpleName}")
                // Leave Connecting right away: scheduleReconnect may skip (manual connect/reconnect in progress), and a
                // socket that is gone while still marked Connecting locks every later reopen out.
                _webSocketState.value = ConnectionPolicy.stateOnWebSocketFailure(t.message)
                stopKeepalive()
                scheduleReconnect()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (!socketAttempts.accepts(attempt)) {
                    DebugLogger.d(TAG, "Ignoring close from a replaced socket (code: $code)")
                    return
                }
                DebugLogger.i(TAG, "WebSocket closed (code: $code)")
                // No longer connected, never left as Connecting; a non-clean close schedules a retry below.
                _webSocketState.value = ConnectionPolicy.stateOnWebSocketClosed(code)
                stopKeepalive()
                if (code != 1000) {
                    scheduleReconnect()
                }
            }
        }

        val opened = client.openWebSocket(id, listener)
        if (!opened) {
            // No working protocol (or the client refused): don't leave the state stuck at Connecting
            DebugLogger.w(TAG, "WebSocket could not be opened")
            _webSocketState.value = ConnectionPolicy.stateOnWebSocketFailure("WebSocket could not be opened")
        }
        return opened
    }

    /**
     * Close the active WebSocket connection.
     */
    fun closeWebSocket() {
        DebugLogger.i(TAG, "Closing WebSocket connection")
        closeWebSocketInternal()
    }

    /**
     * Internal close without logging (used during disconnect)
     */
    private fun closeWebSocketInternal() {
        // Closing on purpose retires the socket: whatever it still reports back must not count as a drop
        socketAttempts.next()
        scheduledReconnectJob?.cancel()
        scheduledReconnectJob = null
        stopKeepalive()
        _client?.closeWebSocket()
        _webSocketState.value = WebSocketState.Disconnected
    }

    /**
     * Parse text WebSocket message and emit typed event
     */
    private fun parseAndEmitMessage(text: String) {
        try {
            val message = JSONObject(text)
            val messageType = message.optString("type")

            val wsMessage: WebSocketMessage? = when (messageType) {
                "executing" -> {
                    val data = message.optJSONObject("data")
                    val promptId = data?.optString("prompt_id")
                    val node = data?.optString("node")
                    val isComplete = data?.isNull("node") == true

                    if (isComplete && !promptId.isNullOrEmpty()) {
                        DebugLogger.i(TAG, "WS: executing complete (promptId: ${Obfuscator.promptId(promptId)})")
                        // Notify JobRegistry of completion (JobRegistry handles gallery refresh)
                        JobRegistry.markCompleted(promptId)
                        if (executingPromptId == promptId) executingPromptId = null
                        WebSocketMessage.ExecutionComplete(promptId)
                    } else {
                        // 「谁在跑」跟着 executing 走：节点名一出现就说明这笔任务上了卡。
                        if (!promptId.isNullOrBlank() && !node.isNullOrBlank()) executingPromptId = promptId
                        WebSocketMessage.Executing(promptId, node)
                    }
                }
                "progress" -> {
                    val data = message.optJSONObject("data")
                    val value = data?.optInt("value", 0) ?: 0
                    val max = data?.optInt("max", 0) ?: 0
                    val promptId = data?.optString("prompt_id")?.takeIf { it.isNotBlank() }
                    if (max > 0) WebSocketMessage.Progress(value, max, promptId) else null
                }
                "execution_start" -> {
                    val data = message.optJSONObject("data")
                    val promptId = data?.optString("prompt_id") ?: ""
                    DebugLogger.i(TAG, "WS: execution_start (promptId: ${Obfuscator.promptId(promptId)})")
                    // Notify JobRegistry that this job is now executing
                    if (promptId.isNotEmpty()) {
                        JobRegistry.markExecuting(promptId)
                        executingPromptId = promptId
                    }
                    WebSocketMessage.ExecutionStart(promptId)
                }
                "execution_error" -> {
                    val data = message.optJSONObject("data")
                    val promptId = data?.optString("prompt_id")
                    val errorMsg = data?.optString("exception_message", "Unknown error") ?: "Unknown error"
                    DebugLogger.e(TAG, "WS: execution_error (promptId: ${Obfuscator.promptId(promptId)})")
                    val nodeType = data?.optString("node_type")?.takeIf { it.isNotEmpty() }
                    val nodeId = data?.optString("node_id")?.takeIf { it.isNotEmpty() }
                    val exceptionType = data?.optString("exception_type")?.takeIf { it.isNotEmpty() }
                    val traceback = data?.optJSONArray("traceback")?.let { lines ->
                        (0 until lines.length()).map { lines.optString(it) }
                    }.orEmpty()
                    // Ours, before the registry forgets it; then notify JobRegistry of the failure with the details the
                    // queue sheet's last-failure card and the H3 status line show
                    val pid = promptId?.takeIf { it.isNotEmpty() }
                    val ownerId = pid?.let { JobRegistry.findOwner(it) }
                    val isOwn = ownerId != null
                    if (pid != null) {
                        JobRegistry.markFailed(
                            pid,
                            JobFailure(
                                promptId = pid,
                                ownerId = ownerId,
                                nodeId = nodeId,
                                nodeType = nodeType,
                                message = errorMsg,
                                exceptionType = exceptionType
                            )
                        )
                    }
                    WebSocketMessage.ExecutionError(
                        promptId = promptId,
                        message = errorMsg,
                        nodeType = nodeType,
                        nodeId = nodeId,
                        exceptionType = exceptionType,
                        traceback = traceback,
                        isOwn = isOwn
                    )
                }
                "execution_success" -> {
                    val data = message.optJSONObject("data")
                    val promptId = data?.optString("prompt_id") ?: ""
                    DebugLogger.i(TAG, "WS: execution_success (promptId: ${Obfuscator.promptId(promptId)})")
                    // Also notify JobRegistry - execution_success is another completion signal, and the only one
                    // that means the job produced its results (it arrives before "executing" with no node)
                    if (promptId.isNotEmpty()) {
                        JobRegistry.notifyReady(promptId)
                        JobRegistry.markCompleted(promptId)
                    }
                    WebSocketMessage.ExecutionSuccess(promptId)
                }
                "execution_cached" -> {
                    val data = message.optJSONObject("data")
                    val nodes = data?.optJSONArray("nodes")?.length() ?: 0
                    WebSocketMessage.ExecutionCached(nodes)
                }
                "status" -> {
                    val data = message.optJSONObject("data")
                    val status = data?.optJSONObject("status")
                    val execInfo = status?.optJSONObject("exec_info")
                    val queueRemaining = execInfo?.optInt("queue_remaining") ?: 0
                    // Update JobRegistry with queue size
                    JobRegistry.updateFromStatus(queueRemaining)
                    // More of our jobs tracked (pending + executing) than the server queue holds (pending + running):
                    // some left it without us hearing (e.g. queued before a restart); check them against the server's
                    // queue. Throttled: status messages arrive every second while a job runs.
                    val previousRemaining = lastStatusQueueRemaining
                    lastStatusQueueRemaining = queueRemaining
                    val now = android.os.SystemClock.elapsedRealtime()
                    val elapsedSincePoll = if (lastStaleQueuePollAt == 0L) null else now - lastStaleQueuePollAt
                    if (ConnectionPolicy.shouldPollQueueOnStatus(
                            ownActiveJobCount = JobRegistry.queueState.value.ownActiveJobCount,
                            queueRemaining = queueRemaining,
                            previousQueueRemaining = previousRemaining,
                            elapsedSinceLastPollMs = elapsedSincePoll
                        )) {
                        lastStaleQueuePollAt = now
                        pollQueueStatus()
                    }
                    WebSocketMessage.Status(queueRemaining)
                }
                "previewing", "executed" -> null  // Don't emit for these types
                // The preview override node reports its own step: a still or short clip per denoise step
                // plus the step index and timing. When `preview_frames > 1` and PyAV/x264 is available on
                // the server, it encodes fragmented MP4 (`video/mp4`); otherwise animated WebP
                // (`image/webp`), or a single JPEG (`image/jpeg`, or empty mime on step 0).
                "kj_preview_override" -> {
                    val data = message.optJSONObject("data")
                    val mime = data?.optString("mime").orEmpty().lowercase()
                    if (data == null || mime !in PREVIEW_MIMES) {
                        null
                    } else {
                        val encoded = data.optString("image")
                        val bytes = if (encoded.isEmpty()) null else
                            runCatching { Base64.decode(encoded, Base64.DEFAULT) }.getOrNull()
                        if (bytes == null) {
                            null
                        } else {
                            val isVideo = mime == "video/mp4"
                            val animated = if (mime == "image/webp") decodeAnimated(bytes) else null
                            val bitmap = when {
                                isVideo -> decodeVideoPoster(bytes)
                                animated != null -> runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
                                else -> BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            }
                            if (!isVideo && animated == null && bitmap == null) {
                                null
                            } else {
                                val avgMillis = data.optDouble("avg_step_ms", 0.0).takeIf { it > 0 }
                                    ?: data.optDouble("step_ms", 0.0)
                                WebSocketMessage.SamplingPreview(
                                    bitmap = bitmap,
                                    step = data.optInt("step", 0),
                                    total = data.optInt("total", 0),
                                    stepMillis = if (avgMillis > 0) avgMillis.toLong() else null,
                                    animated = animated,
                                    videoBytes = if (isVideo) bytes else null,
                                    width = data.optInt("w", bitmap?.width ?: 0),
                                    height = data.optInt("h", bitmap?.height ?: 0),
                                    promptId = executingPromptId
                                )
                            }
                        }
                    }
                }
                else -> {
                    if (messageType.isNotEmpty()) WebSocketMessage.Unknown(messageType) else null
                }
            }

            wsMessage?.let {
                scope.launch { _webSocketMessages.emit(it) }
            }
        } catch (e: Exception) {
            DebugLogger.w(TAG, "WS: failed to parse message: ${Obfuscator.error(e)}")
        }
    }

    /**
     * Parse binary WebSocket message (preview images) and emit.
     * Supports both legacy event type 1 (8-byte header) and event type 4
     * (`PREVIEW_IMAGE_WITH_METADATA`, 8-byte header + JSON metadata length).
     */
    private fun parseAndEmitBinaryMessage(bytes: ByteString) {
        if (bytes.size > 8) {
            try {
                val eventType = ((bytes[0].toInt() and 0xFF) shl 24) or
                    ((bytes[1].toInt() and 0xFF) shl 16) or
                    ((bytes[2].toInt() and 0xFF) shl 8) or
                    (bytes[3].toInt() and 0xFF)
                val secondWord = ((bytes[4].toInt() and 0xFF) shl 24) or
                    ((bytes[5].toInt() and 0xFF) shl 16) or
                    ((bytes[6].toInt() and 0xFF) shl 8) or
                    (bytes[7].toInt() and 0xFF)
                val headerSize = if (eventType == 4 && secondWord > 0 && 8 + secondWord < bytes.size) {
                    8 + secondWord
                } else {
                    8
                }
                val pngBytes = bytes.substring(headerSize).toByteArray()
                val bitmap = BitmapFactory.decodeByteArray(pngBytes, 0, pngBytes.size)
                if (bitmap != null) {
                    scope.launch { _webSocketMessages.emit(WebSocketMessage.PreviewImage(bitmap)) }
                }
            } catch (e: Exception) {
                DebugLogger.w(TAG, "WS: failed to decode preview: ${Obfuscator.error(e)}")
            }
        }
    }

    /**
     * Start keepalive ping mechanism
     */
    private fun startKeepalive() {
        keepaliveJob?.cancel()
        keepaliveJob = scope.launch {
            while (isActive && _webSocketState.value is WebSocketState.Connected) {
                delay(KEEPALIVE_INTERVAL_MS)
                if (_webSocketState.value is WebSocketState.Connected) {
                    _client?.sendWebSocketMessage("{\"type\":\"ping\"}")
                }
            }
        }
    }

    /**
     * Stop keepalive ping mechanism
     */
    private fun stopKeepalive() {
        keepaliveJob?.cancel()
        keepaliveJob = null
    }

    private fun isAppStarted() =
        ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    fun isAppInForeground(): Boolean = isAppStarted()

    /**
     * Schedule WebSocket reconnection with exponential backoff
     */
    private fun scheduleReconnect() {
        // Don't auto-reconnect if manual retry or ensureConnection is in progress. The drop already moved the state
        // off Connecting; make sure a stale Connecting can't survive the skip either.
        if (_isReconnecting.value || _isConnecting.value) {
            val kept = ConnectionPolicy.stateWhenReconnectSkipped(_webSocketState.value)
            if (kept != _webSocketState.value) _webSocketState.value = kept
            DebugLogger.d(TAG, "scheduleReconnect: skipped (manual reconnection in progress)")
            return
        }

        // Android cuts the network of an app in the background, so retrying there only uses up the attempts and ends
        // in the connection lost dialog: wait until the app is back (MainContainerActivity.onResume)
        if (!isAppStarted()) {
            // On the main thread, so this check and onResume can't pass each other
            scope.launch {
                if (isAppStarted()) {
                    scheduleReconnect()
                } else {
                    DebugLogger.d(TAG, "scheduleReconnect: app in the background, reconnecting when it's back")
                    isReconnectPostponed = true
                    _webSocketState.value = WebSocketState.Disconnected
                }
            }
            return
        }

        if (reconnectAttempts >= MAX_RECONNECT_ATTEMPTS) {
            DebugLogger.w(TAG, "Max reconnect attempts reached")
            _webSocketState.value = WebSocketState.Failed(
                reason = "Max reconnect attempts reached",
                failureType = ConnectionFailure.NETWORK
            )
            return
        }

        reconnectAttempts++
        _webSocketState.value = WebSocketState.Reconnecting(reconnectAttempts, MAX_RECONNECT_ATTEMPTS)

        // Linear delay: 2s, 4s, ..., capped at 16s
        val delayMs = (reconnectAttempts * 2000L).coerceAtMost(16_000L)
        val sessionId = reconnectionSessionId  // Capture current session

        // Only one retry may be waiting at a time: two overlapping ones each closed the other's fresh socket
        scheduledReconnectJob?.cancel()
        scheduledReconnectJob = scope.launch {
            delay(delayMs)
            // Only proceed if session still valid (wasn't cancelled by manual retry)
            if (isSessionValid(sessionId)) {
                reconnectWebSocket(sessionId)
            } else {
                DebugLogger.d(TAG, "scheduleReconnect: cancelled (session invalidated)")
            }
        }
    }

    /**
     * Attempt to reconnect WebSocket
     * @param sessionId The reconnection session ID for stale callback detection
     */
    private fun reconnectWebSocket(sessionId: Long) {
        val client = _client ?: return

        // Replaced on purpose: retire the old socket first so its late failure can't schedule another retry
        socketAttempts.next()
        client.closeWebSocket()

        client.testConnection(preferKnownProtocol = true) { success, errorMessage, _, failureType ->
            // Ignore stale callback if session has changed
            if (!isSessionValid(sessionId)) {
                DebugLogger.d(TAG, "reconnectWebSocket: ignoring stale callback (session $sessionId)")
                return@testConnection
            }

            if (success) {
                openWebSocket()
            } else if (failureType == ConnectionFailure.AUTHENTICATION || failureType == ConnectionFailure.CERTIFICATE) {
                // Auth or certificate failure - retrying won't help, the user decides on the login screen
                DebugLogger.w(TAG, "Reconnection rejected: $failureType")
                reconnectAttempts = MAX_RECONNECT_ATTEMPTS  // Prevent further retries
                _webSocketState.value = WebSocketState.Failed(
                    reason = errorMessage,
                    failureType = failureType
                )
            } else {
                // Network error - schedule retry
                scheduleReconnect()
            }
        }
    }

    /**
     * Poll the server queue and update JobRegistry.
     * Used to validate jobs on app restart and sync state.
     */
    fun pollQueueStatus() {
        val client = _client ?: return
        client.fetchQueue { queueJson ->
            if (queueJson != null) {
                JobRegistry.updateFromServerQueue(QueueSnapshot.parse(queueJson))
                // Stale jobs dropped here mustn't come back at the next start
                _applicationContext?.let { JobRegistry.saveState(it) }
            }
        }
    }

    // Model cache and node registry management

    /**
     * Fetch server data (node types and model lists) from /object_info.
     * Called automatically on connection and can be triggered manually via [refreshServerData].
     */
    private fun fetchServerData() {
        val client = _client ?: run {
            DebugLogger.w(TAG, "fetchServerData: Client not available")
            return
        }

        DebugLogger.i(TAG, "Fetching server data from /object_info")
        _modelCache.value = _modelCache.value.copy(
            isLoading = true, lastError = null,
            nodeDefinitionsLoading = true, nodeDefinitionsError = null
        )

        val serverId = currentServerId
        // An answer for a server left meanwhile, or overtaken by a newer fetch (it can take minutes and its parsing
        // seconds), mustn't replace the current nodes and models: checked again before each of them is replaced
        val fetch = ++objectInfoFetch
        val isCurrent = { objectInfoFetch == fetch }

        client.fetchFullObjectInfo { objectInfo ->
            if (!isCurrent()) {
                DebugLogger.d(TAG, "fetchServerData: ignoring the answer of a server no longer used")
                return@fetchFullObjectInfo
            }
            val ctx = _applicationContext
            val parse: (java.io.Reader) -> Unit = { reader -> nodeTypeRegistry.parseObjectInfo(reader, isCurrent) }
            // Cache object_info to disk for offline mode, then parse node definitions for the
            // workflow editor from that copy, so the response is never held in memory as a whole
            val fetched = objectInfo != null && ctx != null && serverId != null &&
                    ObjectInfoCache.saveObjectInfo(ctx, serverId, objectInfo, parse)
            if (!isCurrent()) return@fetchFullObjectInfo
            // A failed request must not empty the advanced settings: every cell there asks this
            // registry whether it is a fixed list, and an empty registry turns the whole panel
            // (sampler, schedulers, upscale quality, sparse mode, attention backend) into plain
            // text boxes. The last good response is already on disk for offline mode, so read that
            // instead — one refresh behind beats a screen that looks like the options were removed.
            val loaded = fetched || (ctx != null && serverId != null &&
                    ObjectInfoCache.loadObjectInfo(ctx, serverId, parse))
            if (!isCurrent()) return@fetchFullObjectInfo
            if (!fetched && loaded) {
                DebugLogger.w(TAG, "Object info request failed; node definitions restored from cache")
            }

            // The last check and the models' write under the lock connect() and disconnect() take, so a change of server
            // can't come between them
            synchronized(ConnectionManager) {
                if (!isCurrent()) return@fetchFullObjectInfo
                if (loaded) {
                    // Extract model lists for generation screens (field-name-based discovery)
                    val models = extractModelLists()
                    _modelCache.value = models.copy(
                        isLoaded = true, isLoading = false,
                        // The H3 panel keys its options off this revision: it must move once per parsed
                        // /object_info. Count from the value in place, not from the fresh snapshot, which
                        // always starts at 0 and would pin this at 1 forever.
                        nodeDefinitionsRevision = _modelCache.value.nodeDefinitionsRevision + 1,
                        nodeDefinitionsLoading = false, nodeDefinitionsError = null
                    )
                    DebugLogger.i(TAG, "Server data loaded: ${models.checkpoints.size} checkpoints, " +
                            "${models.unets.size} unets, ${models.vaes.size} vaes, ${models.clips.size} clips, ${models.loras.size} loras")
                } else {
                    DebugLogger.w(TAG, "Failed to fetch server data")
                    _modelCache.value = _modelCache.value.copy(
                        isLoading = false,
                        lastError = "Failed to fetch server data",
                        nodeDefinitionsLoading = false,
                        nodeDefinitionsError = "节点定义请求失败或超时，模型文件刷新独立继续"
                    )
                }
            }
        }
    }

    /**
     * Refresh server data (node types and model lists).
     * Can be called by the user to update model lists without reconnecting.
     */
    fun refreshServerData() {
        if (_client == null) {
            DebugLogger.w(TAG, "refreshServerData: Not connected")
            return
        }
        DebugLogger.i(TAG, "Refreshing server data")
        fetchServerData()
    }

    /**
     * Load server data from offline cache.
     * Used when offline mode is enabled to populate node registry and model lists.
     *
     * @param context Application context for cache access
     * @param serverId Server ID to load cache for
     * @return true if cache was loaded successfully, false otherwise
     */
    fun loadFromOfflineCache(context: Context, serverId: String): Boolean {
        DebugLogger.i(TAG, "Loading server data from offline cache for server: $serverId")

        if (!ObjectInfoCache.hasCache(context, serverId)) {
            DebugLogger.w(TAG, "No offline cache available for server: $serverId")
            return false
        }

        // Parse node definitions for workflow editor
        if (!ObjectInfoCache.loadObjectInfo(context, serverId, nodeTypeRegistry::parseObjectInfo)) {
            DebugLogger.e(TAG, "Failed to load offline cache for server: $serverId")
            return false
        }

        // Store application context for cache operations
        _applicationContext = context.applicationContext

        // Set offline connected state so currentServerId is available
        _connectionState.value = ConnectionState.OfflineConnected(serverId = serverId)

         // Extract model lists for generation screens
         val models = extractModelLists()
         _modelCache.value = models.copy(
             isLoaded = true, isLoading = false,
             // Same revision move as a live fetch: the H3 panel reads definitions from this cache,
             // and it counts from the value in place so the panel is told about every reload
             nodeDefinitionsRevision = _modelCache.value.nodeDefinitionsRevision + 1,
             nodeDefinitionsLoading = false, nodeDefinitionsError = null
         )

        DebugLogger.i(TAG, "Offline cache loaded: ${models.checkpoints.size} checkpoints, " +
                "${models.unets.size} unets, ${models.vaes.size} vaes, " +
                "${models.clips.size} clips, ${models.loras.size} loras")

        // Initialize MediaCache with context and set cache mode from user preferences
        // This must happen BEFORE gallery preload so images can be fetched from disk cache
        val isMemoryFirst = AppSettings.isMemoryFirstCache(context)
        MediaCache.ensureInitialized(context)
        MediaCache.setMemoryFirstMode(isMemoryFirst)
        DebugLogger.d(TAG, "MediaCache initialized for offline mode (memoryFirst=$isMemoryFirst)")

        // Trigger gallery preload from cache
        GalleryRepository.getInstance().apply {
            initialize(context)
            startBackgroundPreload()
        }

        return true
    }

    /**
     * Check if offline cache is available for a server.
     *
     * @param context Application context for cache access
     * @param serverId Server ID to check
     * @return true if cache exists, false otherwise
     */
    fun hasOfflineCache(context: Context, serverId: String): Boolean {
        return ObjectInfoCache.hasCache(context, serverId)
    }

    /**
     * Extract model lists from NodeTypeRegistry by field name.
     * Automatically discovers models from any loader node (standard, GGUF, future plugins).
     *
     * Uses TemplateKeyRegistry to translate placeholder names to actual ComfyUI field names.
     * For example, "text_encoder_name" placeholder maps to "text_encoder" field in LTXAVTextEncoderLoader.
     */
    private fun extractModelLists(): ModelCache {
        return ModelCache(
            checkpoints = nodeTypeRegistry.getOptionsForField(
                TemplateKeyRegistry.getJsonKeyForPlaceholder("ckpt_name")
            ),
            unets = nodeTypeRegistry.getOptionsForField(
                TemplateKeyRegistry.getJsonKeyForPlaceholder("unet_name")
            ),
            vaes = nodeTypeRegistry.getOptionsForField(
                TemplateKeyRegistry.getJsonKeyForPlaceholder("vae_name")
            ),
            clips = nodeTypeRegistry.getOptionsForFieldPrefix("clip_name"),
            loras = nodeTypeRegistry.getOptionsForField(
                TemplateKeyRegistry.getJsonKeyForPlaceholder("lora_name")
            ),
            upscaleMethods = nodeTypeRegistry.getOptionsForField(
                TemplateKeyRegistry.getJsonKeyForPlaceholder("upscale_method")
            ),
            textEncoders = nodeTypeRegistry.getOptionsForField(
                TemplateKeyRegistry.getJsonKeyForPlaceholder("text_encoder_name")
            ),
            // Use node-specific extraction for latent upscale models because "model_name"
            // is a generic field used by multiple unrelated nodes (UpscaleModelLoader, KlingOmniPro*, etc.)
            // Both latent upscalers are asked: the older H3 pair loads through
            // LatentUpscaleModelLoader, the ErosMax pair through MinimaxH3LatentUpscalerNode2D,
            // and a template only carries one of them. Merged, so either pair can pick a file.
            latentUpscaleModels = listOf(
                "LatentUpscaleModelLoader",
                "MinimaxH3LatentUpscalerNode2D"
            ).flatMap { cls ->
                nodeTypeRegistry.getOptionsForNodeInput(
                    cls,
                    TemplateKeyRegistry.getJsonKeyForPlaceholder("latent_upscale_model")
                )
            }.distinct().sorted(),
            samplers = nodeTypeRegistry.getOptionsForField(
                TemplateKeyRegistry.getJsonKeyForPlaceholder("sampler_name")
            ),
            schedulers = nodeTypeRegistry.getOptionsForField(
                TemplateKeyRegistry.getJsonKeyForPlaceholder("scheduler")
            )
        )
    }
}
