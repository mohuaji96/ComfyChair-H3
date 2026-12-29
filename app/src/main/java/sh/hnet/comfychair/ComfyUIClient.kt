package sh.hnet.comfychair

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.JsonReader
import java.io.File
import java.io.FileOutputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import sh.hnet.comfychair.connection.CertificateIssue
import sh.hnet.comfychair.connection.ConnectionFailure
import sh.hnet.comfychair.connection.PendingCertificate
import sh.hnet.comfychair.connection.ServerTrust
import sh.hnet.comfychair.connection.ServerTrustStore
import sh.hnet.comfychair.model.AuthCredentials
import sh.hnet.comfychair.model.LoraTrigger
import sh.hnet.comfychair.model.LoraTriggerRead
import sh.hnet.comfychair.util.DebugLogger
import sh.hnet.comfychair.util.NodeErrors
import sh.hnet.comfychair.util.Obfuscator
import sh.hnet.comfychair.util.ProgressTrackingRequestBody
import sh.hnet.comfychair.util.ProgressTrackingResponseBody

/**
 * ComfyUIClient - Handles communication with ComfyUI server
 *
 * This class is responsible for:
 * 1. Testing HTTP/HTTPS connection to the server
 * 2. Auto-detecting whether to use HTTP or HTTPS
 * 3. Opening WebSocket connection for real-time updates
 *
 * @param context Application context for string resources
 * @param hostname The server hostname or IP address (e.g., "192.168.1.100")
 * @param port The server port number (default: 8188)
 * @param credentials Authentication credentials for the server
 */
class ComfyUIClient(
    private val context: Context? = null,
    private val hostname: String,
    private val port: Int,
    credentials: AuthCredentials = AuthCredentials.None
) {
    companion object {
        private const val TAG = "API"
        private const val MAX_IN_MEMORY_IMAGE_BYTES = 64L * 1024L * 1024L
        private const val MAX_IN_MEMORY_VIDEO_BYTES = 128L * 1024L * 1024L
        private const val STALL_TIMEOUT_MS = 30_000L          // 30 seconds without progress = stalled
        private const val STALL_CHECK_INTERVAL_MS = 5_000L    // Check every 5 seconds
    }

    // Trust decisions for this endpoint (accepted certificate fingerprint, last working protocol,
    // and whether the user agreed to send credentials unencrypted)
    private val trustStore = context?.let { ServerTrustStore(it) }

    // Auth interceptor for adding auth headers and detecting session expiry. It decides per request
    // whether these credentials belong on it: same endpoint, and encrypted unless the user said
    // otherwise for this endpoint.
    private val authInterceptor = AuthInterceptor(
        credentials = credentials,
        expectedHost = hostname,
        expectedPort = port,
        cleartextAllowed = { trustStore?.isCleartextCredentialsAllowed(hostname, port) == true }
    )

    // Owns background jobs of this client (transfer stall watchdogs); cancelled in shutdown()
    private val clientScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // TLS trust shared by all three OkHttp clients
    private val serverTrust = ServerTrust(hostname, port, trustStore)

    /**
     * Certificate rejected by the last connection test, waiting for the user's decision.
     */
    val pendingCertificate: PendingCertificate? get() = serverTrust.pendingCertificate

    // OkHttpClient for HTTP requests - short timeouts are fine
    private val httpClient = serverTrust.configure(
        OkHttpClient.Builder()
            .addInterceptor(authInterceptor)
            .connectTimeout(10, TimeUnit.SECONDS)  // Max time to establish connection
            .readTimeout(10, TimeUnit.SECONDS)     // Max time to read response
            .writeTimeout(10, TimeUnit.SECONDS)    // Max time to write request
    ).build()

    // The node definitions (/object_info, also per node for the model lists): ComfyUI builds the whole answer before
    // sending its first byte, and node packs that scan folders can take minutes for it. A separate client keeps the
    // longer read timeout and its own dispatcher off the short requests.
    private val objectInfoClient = sh.hnet.comfychair.connection.NodeRequestPolicy.client(httpClient)

    // Separate OkHttpClient for WebSocket connections
    // WebSockets need longer timeouts since data may not arrive for extended periods
    // pingInterval keeps the connection alive during long operations
    private val webSocketClient = serverTrust.configure(
        OkHttpClient.Builder()
            .addInterceptor(authInterceptor)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.SECONDS)      // No read timeout for WebSocket
            .writeTimeout(10, TimeUnit.SECONDS)
            .pingInterval(30, TimeUnit.SECONDS)    // Keep connection alive with pings
    ).build()

    // Client for large transfers (uploads/downloads) - timeouts disabled, stall detection handles them
    // This allows slow but progressing transfers to complete while detecting truly stalled connections
    private val transferClient = serverTrust.configure(
        OkHttpClient.Builder()
            .addInterceptor(authInterceptor)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.SECONDS)      // Disabled - stall detection handles this
            .writeTimeout(0, TimeUnit.SECONDS)     // Disabled - stall detection handles this
    ).build()

    // Store which protocol worked (http or https)
    private var workingProtocol: String? = null

    /**
     * Set the working protocol externally.
     * Used by ConnectionManager when creating a shared client instance.
     *
     * @param protocol Either "http" or "https"
     */
    fun setWorkingProtocol(protocol: String) {
        workingProtocol = protocol
    }

    /**
     * Get the current working protocol.
     * @return "http", "https", or null if not yet determined
     */
    fun getWorkingProtocol(): String? = workingProtocol

    /**
     * Update the credentials used for authentication.
     * Thread-safe - can be called from any thread.
     *
     * @param credentials The new credentials to use
     */
    fun setCredentials(credentials: AuthCredentials) {
        authInterceptor.setCredentials(credentials)
    }

    /**
     * Get the current credentials.
     * @return The current authentication credentials
     */
    fun getCredentials(): AuthCredentials = authInterceptor.getCredentials()

    /**
     * Register a callback to be invoked when a Cookie-authenticated session expires.
     * Called at most once per session; re-armed by [resetSessionExpiredFlag].
     */
    fun setOnSessionExpired(callback: () -> Unit) {
        authInterceptor.onSessionExpired = callback
    }

    /**
     * Re-arm session-expiry detection after a successful re-authentication.
     */
    fun resetSessionExpiredFlag() {
        authInterceptor.resetSessionExpiredFlag()
    }

    // Store the active WebSocket connection
    private var webSocket: WebSocket? = null

    // Client ID for tracking WebSocket messages
    // This must match the client_id used when submitting prompts
    // Can be overridden by ConnectionManager to ensure WebSocket and HTTP use the same ID
    private var clientId = "comfychair_android_${UUID.randomUUID()}"

    /**
     * Set the client ID externally.
     * Used by ConnectionManager to ensure WebSocket connection and prompt submission
     * use the same client ID.
     *
     * @param id The client ID to use
     */
    fun setClientId(id: String) {
        clientId = id
    }

    /**
     * Test connection to the ComfyUI server
     * Tries HTTPS first, then falls back to HTTP if HTTPS fails
     *
     * @param callback Called with the result:
     *                 - success: true if connected, false if failed
     *                 - errorMessage: error message if failed, null if success
     *                 - certIssue: the type of certificate issue detected (NONE, SELF_SIGNED, UNKNOWN_CA)
     *                 - failureType: the type of failure (NONE, AUTHENTICATION, NETWORK, INVALID_SERVER)
     */
    fun testConnection(
        preferKnownProtocol: Boolean = false,
        callback: (success: Boolean, errorMessage: String?, certIssue: CertificateIssue, failureType: ConnectionFailure) -> Unit
    ) {
        DebugLogger.i(TAG, "Testing connection to ${Obfuscator.hostname(hostname)}")
        serverTrust.clearPending()
        val knownProtocol = workingProtocol ?: trustStore?.getProtocol(hostname, port)
        // Reconnects on an already-verified HTTP session skip the wasted HTTPS timeout first.
        if (preferKnownProtocol && knownProtocol == "http") {
            tryConnection("http", httpsRequired = false, callback = callback)
            return
        }
        // Always try HTTPS first. Once HTTPS has worked for this endpoint, falling back to HTTP needs the user's consent.
        tryConnection("https", httpsRequired = knownProtocol == "https", callback = callback)
    }

    /**
     * Remember that the user agreed to use HTTP for this endpoint, although HTTPS worked before.
     * The dialog that asks for this says credentials become readable, so it also allows them.
     */
    fun allowHttp() {
        trustStore?.setProtocol(hostname, port, "http")
        trustStore?.allowCleartextCredentials(hostname, port)
        workingProtocol = null
    }

    /**
     * Remember that the user agreed to send this endpoint's credentials over HTTP, after the
     * server asked for them on an unencrypted connection.
     */
    fun allowCleartextCredentials() {
        trustStore?.allowCleartextCredentials(hostname, port)
    }

    /** Whether credentials are currently allowed to travel unencrypted to this endpoint. */
    fun isCleartextCredentialsAllowed(): Boolean =
        trustStore?.isCleartextCredentialsAllowed(hostname, port) == true

    private fun onProtocolWorks(protocol: String) {
        workingProtocol = protocol
        trustStore?.setProtocol(hostname, port, protocol)
    }

    /**
     * Try connecting with a specific protocol (http or https)
     *
     * @param protocol Either "http" or "https"
     * @param callback Called with result
     */
    private fun tryConnection(
        protocol: String,
        httpsRequired: Boolean = false,
        callback: (success: Boolean, errorMessage: String?, certIssue: CertificateIssue, failureType: ConnectionFailure) -> Unit
    ) {
        // Build the URL to test
        // ComfyUI provides /system_stats endpoint that returns server info
        val url = "$protocol://$hostname:$port/system_stats"

        // Create an HTTP GET request
        val request = Request.Builder()
            .url(url)
            .get()
            .build()

        // Execute the request asynchronously (in background thread)
        // We use enqueue instead of execute to avoid blocking the UI thread
        httpClient.newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                val pending = serverTrust.pendingCertificate
                if (protocol == "https" && pending != null) {
                    // TLS works, but the certificate needs the user's decision - never fall back to HTTP here
                    DebugLogger.w(TAG, "Certificate not trusted (${pending.issue})")
                    callback(false, e.message, pending.issue, ConnectionFailure.CERTIFICATE)
                } else if (protocol == "https") {
                    tryHttpFallback(httpsRequired, callback)
                } else {
                    // HTTP also failed - both protocols don't work
                    callback(false, "Connection failed: ${e.message}", CertificateIssue.NONE, ConnectionFailure.NETWORK)
                }
            }

            override fun onResponse(call: okhttp3.Call, response: Response) {
                response.use {
                    if (response.isSuccessful) {
                        // Validate this is actually a ComfyUI server by checking response content
                        try {
                            val body = response.body.string()
                            val json = JSONObject(body)
                            // ComfyUI's /system_stats returns a "system" object with "os" field
                            val system = json.optJSONObject("system")
                            if (system != null && system.has("os")) {
                                // Valid ComfyUI server
                                onProtocolWorks(protocol)
                                DebugLogger.i(TAG, "Connection successful (protocol: $protocol)")
                                callback(true, null, CertificateIssue.NONE, ConnectionFailure.NONE)
                            } else {
                                // Response doesn't match ComfyUI format
                                DebugLogger.w(TAG, "Invalid response: not a ComfyUI server")
                                if (protocol == "https") {
                                    tryHttpFallback(httpsRequired, callback)
                                } else {
                                    callback(false, context?.getString(R.string.error_not_comfyui_server)
                                        ?: "Not a ComfyUI server", CertificateIssue.NONE, ConnectionFailure.INVALID_SERVER)
                                }
                            }
                        } catch (e: Exception) {
                            // Response is not valid JSON - not a ComfyUI server
                            DebugLogger.w(TAG, "Invalid response: ${Obfuscator.error(e)}")
                            if (protocol == "https") {
                                tryHttpFallback(httpsRequired, callback)
                            } else {
                                callback(false, context?.getString(R.string.error_invalid_server_response)
                                    ?: "Invalid server response", CertificateIssue.NONE, ConnectionFailure.INVALID_SERVER)
                            }
                        }
                    } else {
                        // Got response but status code indicates error
                        val code = response.code

                        // Check for authentication errors - these should not fallback to HTTP
                        // since authentication is protocol-independent
                        if (code == 401 || code == 403) {
                            onProtocolWorks(protocol)  // Protocol works, auth doesn't
                            // Over cleartext the credentials were held back, so a refusal here means
                            // "this server wants them" rather than "they are wrong". Ask before sending.
                            val withheldCredentials = protocol == "http" &&
                                authInterceptor.getCredentials() !is AuthCredentials.None &&
                                !isCleartextCredentialsAllowed()
                            DebugLogger.w(TAG, "Authentication failed (protocol: $protocol, code: $code)")
                            callback(
                                false,
                                if (withheldCredentials) null else context?.getString(R.string.error_auth_unauthorized)
                                    ?: "Authentication failed. Please check your credentials.",
                                CertificateIssue.NONE,
                                if (withheldCredentials) ConnectionFailure.CLEARTEXT_AUTH
                                else ConnectionFailure.AUTHENTICATION
                            )
                        } else if (protocol == "https") {
                            // Try HTTP as fallback for other errors
                            tryHttpFallback(httpsRequired, callback)
                        } else {
                            // Both protocols failed
                            DebugLogger.w(TAG, "Connection failed: server error $code")
                            callback(false, "Server returned error: $code", CertificateIssue.NONE, ConnectionFailure.NETWORK)
                        }
                    }
                }
            }
        })
    }

    /**
     * HTTPS did not work. If this endpoint never had working HTTPS, try HTTP as before.
     * If it had, check whether HTTP works and report [ConnectionFailure.INSECURE_FALLBACK] instead of connecting,
     * so credentials and prompts are never sent unencrypted without the user's consent.
     */
    private fun tryHttpFallback(
        httpsRequired: Boolean,
        callback: (success: Boolean, errorMessage: String?, certIssue: CertificateIssue, failureType: ConnectionFailure) -> Unit
    ) {
        if (!httpsRequired) {
            tryConnection("http", callback = callback)
            return
        }
        val request = Request.Builder().url("http://$hostname:$port/system_stats").get().build()
        // Probe with a bare client: no auth interceptor, so credentials never go over HTTP before the user agrees
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .followRedirects(false)
            .build()
            .newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                callback(false, "Connection failed: ${e.message}", CertificateIssue.NONE, ConnectionFailure.NETWORK)
            }

            override fun onResponse(call: okhttp3.Call, response: Response) {
                // Only a ComfyUI answer counts (or an auth challenge, since the probe carries no credentials);
                // a redirect back to HTTPS or an unrelated page is an ordinary network failure.
                val comfyOverHttp = response.use {
                    when {
                        it.code == 401 || it.code == 403 -> true
                        it.isSuccessful -> try {
                            JSONObject(it.body.string()).optJSONObject("system")?.has("os") == true
                        } catch (e: Exception) {
                            false
                        }
                        else -> false
                    }
                }
                if (comfyOverHttp) {
                    DebugLogger.w(TAG, "HTTPS failed for an endpoint that used HTTPS before; HTTP responds")
                    callback(false, null, CertificateIssue.NONE, ConnectionFailure.INSECURE_FALLBACK)
                } else {
                    callback(false, "Connection failed: HTTPS unavailable", CertificateIssue.NONE, ConnectionFailure.NETWORK)
                }
            }
        })
    }

    /**
     * Open WebSocket connection to ComfyUI server
     * WebSocket allows real-time bi-directional communication
     * ComfyUI uses it to send progress updates and receive commands
     *
     * IMPORTANT: The client_id query parameter is required to receive
     * progress and preview events for this client's jobs
     *
     * @param listener WebSocket event listener
     * @return true if connection attempt started, false if no working protocol found
     */
    fun openWebSocket(listener: WebSocketListener): Boolean {
        return openWebSocket(clientId, listener)
    }

    /**
     * Open WebSocket connection with a specific client ID.
     * Used by ConnectionManager to provide a shared client ID across components.
     *
     * @param clientIdOverride The client ID to use for this WebSocket connection
     * @param listener WebSocket event listener
     * @return true if connection attempt started, false if no working protocol found
     */
    fun openWebSocket(clientIdOverride: String, listener: WebSocketListener): Boolean {
        // Make sure we have a working protocol from testConnection
        val protocol = workingProtocol ?: run {
            DebugLogger.w(TAG, "Cannot open WebSocket: no working protocol")
            return false
        }

        // Build WebSocket URL with clientId parameter
        // This is crucial - ComfyUI only sends progress/preview events to the matching client_id
        // ws:// for http, wss:// for https
        val wsProtocol = if (protocol == "https") "wss" else "ws"
        val wsUrl = "$wsProtocol://$hostname:$port/ws?clientId=$clientIdOverride"

        DebugLogger.i(TAG, "Opening WebSocket connection")

        // Create WebSocket request
        val request = Request.Builder()
            .url(wsUrl)
            .build()

        // Open WebSocket connection using dedicated WebSocket client with longer timeouts
        webSocket = webSocketClient.newWebSocket(request, listener)

        return true
    }

    /**
     * Check if the WebSocket connection is currently active.
     * @return true if connected, false otherwise
     */
    fun isWebSocketConnected(): Boolean {
        return webSocket != null
    }

    /**
     * Close the WebSocket connection
     * Should be called when done with the connection to free resources
     *
     * @param code Close code (1000 = normal closure)
     * @param reason Optional reason for closing
     */
    fun closeWebSocket(code: Int = 1000, reason: String? = null) {
        DebugLogger.i(TAG, "Closing WebSocket (code: $code)")
        val socket = webSocket
        webSocket = null
        socket?.close(code, reason)
        // close() only asks the peer to say goodbye: a half-dead socket (frozen in background,
        // Wi-Fi dropped without a FIN) never answers, and OkHttp then holds the connection until
        // its own close timeout. cancel() tears it down immediately so the reconnect starts clean.
        socket?.cancel()
    }

    /**
     * Send a message through the WebSocket
     *
     * @param message The message to send (usually JSON)
     * @return true if sent successfully, false if no connection
     */
    fun sendWebSocketMessage(message: String): Boolean {
        return webSocket?.send(message) ?: false
    }

    /**
     * Get the base URL for HTTP requests
     * Uses the protocol that was determined to work during testConnection
     *
     * @return The base URL (e.g., "https://192.168.1.100:8188")
     */
    fun getBaseUrl(): String? {
        return workingProtocol?.let { "$it://$hostname:$port" }
    }

    /**
     * Fetch all available node types from the ComfyUI server.
     * Uses the /object_info endpoint to get the complete node registry.
     *
     * @param callback Called with the result:
     *                 - nodeTypes: Set of available node class_type names, or null on error
     */
    fun fetchAllNodeTypes(callback: (nodeTypes: Set<String>?) -> Unit) {
        val baseUrl = getBaseUrl() ?: run {
            callback(null)
            return
        }

        val url = "$baseUrl/object_info"

        val request = Request.Builder()
            .url(url)
            .get()
            .build()

        objectInfoClient.newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                DebugLogger.w(TAG, "Failed to fetch node types: ${Obfuscator.error(e)}")
                callback(null)
            }

            override fun onResponse(call: okhttp3.Call, response: Response) {
                response.use {
                    val body = response.body
                    if (!response.isSuccessful) {
                        DebugLogger.w(TAG, "Node types request failed: ${response.code}")
                        callback(null)
                        return
                    }
                    // The keys of the object are the available node class_types; read only those
                    // and skip the definitions, which can amount to tens of MB
                    val nodeTypes = try {
                        val result = mutableSetOf<String>()
                        val reader = JsonReader(body.charStream())
                        reader.isLenient = true
                        reader.beginObject()
                        while (reader.hasNext()) {
                            result.add(reader.nextName())
                            reader.skipValue()
                        }
                        reader.endObject()
                        result
                    } catch (e: Exception) {
                        DebugLogger.w(TAG, "Failed to parse node types: ${Obfuscator.error(e)}")
                        null
                    }
                    callback(nodeTypes)
                }
            }
        })
    }

    /**
     * Fetch the full /object_info response from the ComfyUI server.
     * Returns the complete node type information including inputs/outputs.
     * Used for resolving slot types for edge coloring in workflow editor.
     *
     * The body is handed over as a stream because it can reach tens of MB; it must be consumed
     * synchronously inside the callback, as the response is closed when the callback returns.
     *
     * @param callback Called on the OkHttp dispatcher thread with the result:
     *                 - objectInfo: The response body stream, or null on error
     */
    fun fetchFullObjectInfo(callback: (objectInfo: InputStream?) -> Unit) {
        val baseUrl = getBaseUrl() ?: run {
            callback(null)
            return
        }

        val url = "$baseUrl/object_info"

        val request = Request.Builder()
            .url(url)
            .get()
            .build()

        objectInfoClient.newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                DebugLogger.w(TAG, "Failed to fetch object_info: ${Obfuscator.error(e)}")
                callback(null)
            }

            override fun onResponse(call: okhttp3.Call, response: Response) {
                response.use {
                    val body = response.body
                    if (response.isSuccessful) {
                        callback(body.byteStream())
                    } else {
                        DebugLogger.w(TAG, "object_info request failed: ${response.code}")
                        callback(null)
                    }
                }
            }
        })
    }

    /**
     * Fetch available checkpoints from the ComfyUI server
     * Retrieves the list of checkpoint models that can be used for generation
     *
     * @param callback Called with the result:
     *                 - checkpoints: List of checkpoint filenames, or empty list on error
     */
    fun fetchCheckpoints(callback: (checkpoints: List<String>) -> Unit) {
        DebugLogger.d(TAG, "Fetching checkpoints")
        val baseUrl = getBaseUrl() ?: run {
            DebugLogger.w(TAG, "Cannot fetch checkpoints: no connection")
            callback(emptyList())
            return
        }

        val url = "$baseUrl/object_info/CheckpointLoaderSimple"

        val request = Request.Builder()
            .url(url)
            .get()
            .build()

        objectInfoClient.newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                DebugLogger.w(TAG, "Failed to fetch checkpoints: ${Obfuscator.error(e)}")
                callback(emptyList())
            }

            override fun onResponse(call: okhttp3.Call, response: Response) {
                response.use {
                    if (response.isSuccessful) {
                        try {
                            val responseBody = response.body.string()
                            val json = JSONObject(responseBody)
                            // First get the CheckpointLoaderSimple object
                            val checkpointLoaderJson = json.optJSONObject("CheckpointLoaderSimple")
                            val inputJson = checkpointLoaderJson?.optJSONObject("input")
                            val requiredJson = inputJson?.optJSONObject("required")
                            val ckptNameArray = requiredJson?.optJSONArray("ckpt_name")

                            // The first element is the array of checkpoint names
                            val optionsArray = ckptNameArray?.optJSONArray(0)

                            val checkpoints = mutableListOf<String>()
                            if (optionsArray != null) {
                                for (i in 0 until optionsArray.length()) {
                                    val checkpoint = optionsArray.getString(i)
                                    checkpoints.add(checkpoint)
                                }
                            }
                            DebugLogger.d(TAG, "Fetched ${checkpoints.size} checkpoints")
                            callback(checkpoints)
                        } catch (e: Exception) {
                            DebugLogger.w(TAG, "Failed to parse checkpoints: ${Obfuscator.error(e)}")
                            callback(emptyList())
                        }
                    } else {
                        DebugLogger.w(TAG, "Checkpoint fetch failed: ${response.code}")
                        callback(emptyList())
                    }
                }
            }
        })
    }

    /**
     * Fetch available diffusion models (UNET) from the ComfyUI server
     * Retrieves the list of diffusion models that can be used for generation
     *
     * @param callback Called with the result:
     *                 - unets: List of UNET model filenames, or empty list on error
     */
    /**
     * How many `ref_images` sockets this server accepts for the H3 reference node.
     *
     * Read live from `/object_info/MiniMaxH3ReferenceToVideo` (`COMFY_AUTOGROW_V3.max`) instead of
     * trusting a cached definition, so the "add reference" button appears exactly when the node
     * allows another slot. Returns null when the node or the declaration is unavailable.
     */
    fun fetchRefImageCeiling(callback: (Int?) -> Unit) {
        val baseUrl = getBaseUrl() ?: run { callback(null); return }
        val request = Request.Builder().url("$baseUrl/object_info/MiniMaxH3ReferenceToVideo").get().build()
        objectInfoClient.newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                DebugLogger.w(TAG, "Ref ceiling failed: ${e.javaClass.simpleName}")
                callback(null)
            }

            override fun onResponse(call: okhttp3.Call, response: Response) {
                val value = response.use {
                    if (!response.isSuccessful) {
                        DebugLogger.w(TAG, "Ref ceiling HTTP ${response.code}")
                        return@use null
                    }
                    runCatching {
                        val node = JSONObject(response.body?.string() ?: "{}")
                            .optJSONObject("MiniMaxH3ReferenceToVideo")
                            ?: return@runCatching null
                        val input = node.optJSONObject("input")
                        // Declared under `optional` on the servers seen so far, but never assume it.
                        val decl = input?.optJSONObject("optional")?.optJSONArray("ref_images")
                            ?: input?.optJSONObject("required")?.optJSONArray("ref_images")
                            ?: return@runCatching null
                        (0 until decl.length())
                            .mapNotNull { i -> (decl.optJSONObject(i)?.opt("max") as? Number)?.toInt() }
                            .firstOrNull { it > 0 }
                    }.getOrNull()
                }
                if (value == null) DebugLogger.w(TAG, "Ref ceiling not declared by this server")
                callback(value)
            }
        })
    }

    fun fetchUNETs(callback: (unets: List<String>) -> Unit) {
        DebugLogger.d(TAG, "Fetching UNETs")
        val baseUrl = getBaseUrl() ?: run {
            callback(emptyList())
            return
        }

        val url = "$baseUrl/object_info/UNETLoader"

        val request = Request.Builder()
            .url(url)
            .get()
            .build()

        objectInfoClient.newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                DebugLogger.w(TAG, "Failed to fetch UNETs: ${Obfuscator.error(e)}")
                callback(emptyList())
            }

            override fun onResponse(call: okhttp3.Call, response: Response) {
                response.use {
                    if (response.isSuccessful) {
                        try {
                            val responseBody = response.body.string()
                            val json = JSONObject(responseBody)
                            // Get the UNETLoader object
                            val unetLoaderJson = json.optJSONObject("UNETLoader")
                            val inputJson = unetLoaderJson?.optJSONObject("input")
                            val requiredJson = inputJson?.optJSONObject("required")
                            val unetNameArray = requiredJson?.optJSONArray("unet_name")

                            // The first element is the array of UNET model names
                            val optionsArray = unetNameArray?.optJSONArray(0)

                            val unets = mutableListOf<String>()
                            if (optionsArray != null) {
                                for (i in 0 until optionsArray.length()) {
                                    val unet = optionsArray.getString(i)
                                    unets.add(unet)
                                }
                            }
                            DebugLogger.d(TAG, "Fetched ${unets.size} UNETs")
                            callback(unets)
                        } catch (e: Exception) {
                            DebugLogger.w(TAG, "Failed to parse UNETs: ${Obfuscator.error(e)}")
                            callback(emptyList())
                        }
                    } else {
                        callback(emptyList())
                    }
                }
            }
        })
    }

    /**
     * Fetch available VAE models from the ComfyUI server
     * Retrieves the list of VAE models that can be used for generation
     *
     * @param callback Called with the result:
     *                 - vaes: List of VAE model filenames, or empty list on error
     */
    fun fetchVAEs(callback: (vaes: List<String>) -> Unit) {
        DebugLogger.d(TAG, "Fetching VAEs")
        val baseUrl = getBaseUrl() ?: run {
            callback(emptyList())
            return
        }

        val url = "$baseUrl/object_info/VAELoader"

        val request = Request.Builder()
            .url(url)
            .get()
            .build()

        objectInfoClient.newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                DebugLogger.w(TAG, "Failed to fetch VAEs: ${Obfuscator.error(e)}")
                callback(emptyList())
            }

            override fun onResponse(call: okhttp3.Call, response: Response) {
                response.use {
                    if (response.isSuccessful) {
                        try {
                            val responseBody = response.body.string()
                            val json = JSONObject(responseBody)
                            // Get the VAELoader object
                            val vaeLoaderJson = json.optJSONObject("VAELoader")
                            val inputJson = vaeLoaderJson?.optJSONObject("input")
                            val requiredJson = inputJson?.optJSONObject("required")
                            val vaeNameArray = requiredJson?.optJSONArray("vae_name")

                            // The first element is the array of VAE model names
                            val optionsArray = vaeNameArray?.optJSONArray(0)

                            val vaes = mutableListOf<String>()
                            if (optionsArray != null) {
                                for (i in 0 until optionsArray.length()) {
                                    val vae = optionsArray.getString(i)
                                    vaes.add(vae)
                                }
                            }
                            DebugLogger.d(TAG, "Fetched ${vaes.size} VAEs")
                            callback(vaes)
                        } catch (e: Exception) {
                            DebugLogger.w(TAG, "Failed to parse VAEs: ${Obfuscator.error(e)}")
                            callback(emptyList())
                        }
                    } else {
                        DebugLogger.w(TAG, "VAE fetch failed: ${response.code}")
                        callback(emptyList())
                    }
                }
            }
        })
    }

    /**
     * Fetch available CLIP models from the ComfyUI server
     * Retrieves the list of CLIP models that can be used for generation
     *
     * @param callback Called with the result:
     *                 - clips: List of CLIP model filenames, or empty list on error
     */
    fun fetchCLIPs(callback: (clips: List<String>) -> Unit) {
        DebugLogger.d(TAG, "Fetching CLIPs")
        val baseUrl = getBaseUrl() ?: run {
            callback(emptyList())
            return
        }

        val url = "$baseUrl/object_info/CLIPLoader"

        val request = Request.Builder()
            .url(url)
            .get()
            .build()

        objectInfoClient.newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                DebugLogger.w(TAG, "Failed to fetch CLIPs: ${Obfuscator.error(e)}")
                callback(emptyList())
            }

            override fun onResponse(call: okhttp3.Call, response: Response) {
                response.use {
                    if (response.isSuccessful) {
                        try {
                            val responseBody = response.body.string()
                            val json = JSONObject(responseBody)
                            // Get the CLIPLoader object
                            val clipLoaderJson = json.optJSONObject("CLIPLoader")
                            val inputJson = clipLoaderJson?.optJSONObject("input")
                            val requiredJson = inputJson?.optJSONObject("required")
                            val clipNameArray = requiredJson?.optJSONArray("clip_name")

                            // The first element is the array of CLIP model names
                            val optionsArray = clipNameArray?.optJSONArray(0)

                            val clips = mutableListOf<String>()
                            if (optionsArray != null) {
                                for (i in 0 until optionsArray.length()) {
                                    val clip = optionsArray.getString(i)
                                    clips.add(clip)
                                }
                            }
                            DebugLogger.d(TAG, "Fetched ${clips.size} CLIPs")
                            callback(clips)
                        } catch (e: Exception) {
                            DebugLogger.w(TAG, "Failed to parse CLIPs: ${Obfuscator.error(e)}")
                            callback(emptyList())
                        }
                    } else {
                        DebugLogger.w(TAG, "CLIP fetch failed: ${response.code}")
                        callback(emptyList())
                    }
                }
            }
        })
    }

    /**
     * Fetch available LoRA models from the ComfyUI server
     * Retrieves the list of LoRA models that can be used for generation
     *
     * @param callback Called with the result:
     *                 - loras: List of LoRA model filenames, or empty list on error
     */
    fun fetchLoRAs(callback: (loras: List<String>) -> Unit) {
        DebugLogger.d(TAG, "Fetching LoRAs")
        val baseUrl = getBaseUrl() ?: run {
            callback(emptyList())
            return
        }

        val url = "$baseUrl/object_info/LoraLoaderModelOnly"

        val request = Request.Builder()
            .url(url)
            .get()
            .build()

        objectInfoClient.newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                DebugLogger.w(TAG, "Failed to fetch LoRAs: ${Obfuscator.error(e)}")
                callback(emptyList())
            }

            override fun onResponse(call: okhttp3.Call, response: Response) {
                response.use {
                    if (response.isSuccessful) {
                        try {
                            val responseBody = response.body.string()
                            val json = JSONObject(responseBody)
                            // Get the LoraLoaderModelOnly object
                            val loraLoaderJson = json.optJSONObject("LoraLoaderModelOnly")
                            val inputJson = loraLoaderJson?.optJSONObject("input")
                            val requiredJson = inputJson?.optJSONObject("required")
                            val loraNameArray = requiredJson?.optJSONArray("lora_name")

                            // The first element is the array of LoRA model names
                            val optionsArray = loraNameArray?.optJSONArray(0)

                            val loras = mutableListOf<String>()
                            if (optionsArray != null) {
                                for (i in 0 until optionsArray.length()) {
                                    val lora = optionsArray.getString(i)
                                    loras.add(lora)
                                }
                            }
                            DebugLogger.d(TAG, "Fetched ${loras.size} LoRAs")
                            callback(loras)
                        } catch (e: Exception) {
                            DebugLogger.w(TAG, "Failed to parse LoRAs: ${Obfuscator.error(e)}")
                            callback(emptyList())
                        }
                    } else {
                        DebugLogger.w(TAG, "LoRA fetch failed: ${response.code}")
                        callback(emptyList())
                    }
                }
            }
        })
    }

    /**
     * Read a LoRA's trigger words.
     *
     * Two sources, in the order that actually carries them:
     *  1. **LoRA Manager** (`/api/lm/loras/get-trigger-words`). It stores `civitai.trainedWords` in a
     *     `.metadata.json` sidecar next to the file — including words typed in by hand — and most
     *     installs have the plugin. This is the only source for a LoRA whose safetensors header is
     *     bare, which is the common case for downloaded files.
     *  2. **The file's own `__metadata__`** through ComfyUI's `/view_metadata`, for installs without
     *     that plugin. It answers 404 when the header has no metadata at all.
     *
     * @param fileName The LoRA as the server names it, e.g. `krea2/darkbrush.safetensors`
     */
    fun fetchLoraTrigger(fileName: String, callback: (LoraTriggerRead) -> Unit) {
        val baseUrl = getBaseUrl() ?: run {
            callback(LoraTriggerRead.Failed(LoraTriggerRead.Failed.Reason.OFFLINE))
            return
        }
        // A folder prefix is part of the name; the query value carries it percent-encoded
        val encoded = try {
            URLEncoder.encode(fileName, "UTF-8")
        } catch (e: Exception) {
            fileName
        }
        // LoRA Manager indexes by file name *without* the extension and matches either the exact
        // name or any path ending in `/<name>`; handing it `darkbrush.safetensors` matches nothing
        // and comes back as an empty list.
        val libraryName = try {
            URLEncoder.encode(fileName.substringBeforeLast('.'), "UTF-8")
        } catch (e: Exception) {
            fileName.substringBeforeLast('.')
        }
        // An empty answer means "no words here", not "the plugin is broken", so the file still gets read.
        readLoraManagerTrigger(baseUrl, libraryName) { words ->
            if (words != null) callback(LoraTriggerRead.Found(words)) else readLoraFileMetadata(baseUrl, encoded, callback)
        }
    }

    /** LoRA Manager, when installed; `null` means unusable here and the caller falls back. */
    private fun readLoraManagerTrigger(baseUrl: String, encodedName: String, done: (List<String>?) -> Unit) {
        val url = "$baseUrl/api/lm/loras/get-trigger-words?name=$encodedName"
        val request = Request.Builder().url(url).get().build()
        httpClient.newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                // No plugin, no server route: not an error the user needs to see
                done(null)
            }

            override fun onResponse(call: okhttp3.Call, response: Response) {
                response.use {
                    if (!it.isSuccessful) { done(null); return }
                    val words = runCatching { LoraTrigger.parseLoraManagerWords(it.body.string()) }.getOrNull()
                    done(words)
                }
            }
        })
    }

    /** The safetensors header, as read by ComfyUI itself. */
    private fun readLoraFileMetadata(baseUrl: String, encodedName: String, callback: (LoraTriggerRead) -> Unit) {
        val url = "$baseUrl/view_metadata/lora?filename=$encodedName"
        val request = Request.Builder().url(url).get().build()

        httpClient.newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                DebugLogger.w(TAG, "Failed to read LoRA metadata: ${Obfuscator.error(e)}")
                callback(LoraTriggerRead.Failed(LoraTriggerRead.Failed.Reason.IO, e.javaClass.simpleName))
            }

            override fun onResponse(call: okhttp3.Call, response: Response) {
                response.use {
                    when {
                        // The endpoint's own answer for a file that carries no __metadata__ block
                        it.code == 404 -> callback(LoraTriggerRead.Empty)
                        !it.isSuccessful -> {
                            DebugLogger.w(TAG, "LoRA metadata read failed: ${it.code}")
                            callback(LoraTriggerRead.Failed(LoraTriggerRead.Failed.Reason.HTTP, "HTTP ${it.code}"))
                        }
                        else -> callback(parseTriggerRead(it.body.string()))
                    }
                }
            }
        })
    }

    /** Metadata that can't be parsed is a failed read, not an empty one: retrying may still work. */
    private fun parseTriggerRead(body: String): LoraTriggerRead = try {
        val words = LoraTrigger.parseMetadata(body)
        if (words.isEmpty()) LoraTriggerRead.Empty else LoraTriggerRead.Found(words)
    } catch (e: Exception) {
        DebugLogger.w(TAG, "Failed to parse LoRA metadata: ${Obfuscator.error(e)}")
        LoraTriggerRead.Failed(LoraTriggerRead.Failed.Reason.PARSE, e.javaClass.simpleName)
    }

    /**
     * Submit a workflow (prompt) to the ComfyUI server for execution
     * This queues the workflow for generation
     *
     * @param workflowJson The workflow JSON (from WorkflowManager)
     * @param callback Called with the result:
     *                 - success: true if submitted successfully
     *                 - promptId: The prompt ID assigned by the server (for tracking)
     *                 - errorMessage: error message if failed
     *                 - failureType: type of failure (NONE for success, AUTHENTICATION for 401/403, NETWORK for other errors)
     *                 - skippedOutputs: on success, descriptions of nodes that failed validation; ComfyUI
     *                   still queues the job and runs the outputs that don't depend on them
     */
    fun submitPrompt(
        workflowJson: String,
        front: Boolean = false,
        requestId: String? = null,
        callback: (success: Boolean, promptId: String?, errorMessage: String?, failureType: ConnectionFailure, skippedOutputs: List<String>) -> Unit
    ) {
        DebugLogger.i(TAG, "Submitting prompt${if (front) " (front of queue)" else ""}")
        val baseUrl = getBaseUrl() ?: run {
            DebugLogger.w(TAG, "Submit failed: no connection")
            callback(false, null, context?.getString(R.string.error_no_connection) ?: "No connection to server", ConnectionFailure.NETWORK, emptyList())
            return
        }

        val url = "$baseUrl/prompt"

        // Both accepted shapes ({"nodes":{…}} and a bare node map) end up as {"prompt": …}.
        val promptRequest = runCatching { PromptBody.build(workflowJson, clientId, front, requestId) }.getOrElse {
            callback(false, null, it.message ?: "工作流 JSON 无效", ConnectionFailure.NETWORK, emptyList())
            return
        }

        val requestBody = promptRequest.toString()
            .toRequestBody("application/json".toMediaType())

        val request = Request.Builder()
            .url(url)
            .post(requestBody)
            .build()

        httpClient.newBuilder().retryOnConnectionFailure(false).build().newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                DebugLogger.e(TAG, "Submit failed: ${Obfuscator.error(e)}")
                callback(false, null, "Submission result unknown. Check the server queue/history before retrying.", ConnectionFailure.NETWORK, emptyList())
            }

            override fun onResponse(call: okhttp3.Call, response: Response) {
                response.use {
                    val responseBody = try { response.body.string() } catch (e: IOException) {
                        callback(false, null, "Submission result unknown. Check the server queue/history before retrying.", ConnectionFailure.NETWORK, emptyList())
                        return
                    }
                    if (response.isSuccessful) {
                        try {
                            val json = JSONObject(responseBody)
                            val promptId = json.optString("prompt_id").trim()
                            if (promptId.isEmpty() || promptId.equals("null", ignoreCase = true)) {
                                DebugLogger.e(TAG, "Submit response was successful but did not contain a valid prompt_id")
                                callback(false, null, "Server accepted no identifiable prompt_id; submission result is unknown. Check the server queue before retrying.", ConnectionFailure.NETWORK, emptyList())
                                return
                            }
                            DebugLogger.i(TAG, "Prompt submitted (promptId: ${Obfuscator.promptId(promptId)})")
                            runCatching { sh.hnet.comfychair.workflow.NodeTypeIndex.record(promptId, workflowJson) }
                            val skippedOutputs = NodeErrors.describe(json.optJSONObject("node_errors"))
                            skippedOutputs.forEach { DebugLogger.w(TAG, "Skipped by validation: $it") }
                            callback(true, promptId, null, ConnectionFailure.NONE, skippedOutputs)
                        } catch (e: Exception) {
                            DebugLogger.e(TAG, "Failed to parse submit response: ${Obfuscator.error(e)}")
                            callback(false, null, "Submission result unknown. Check the server queue/history before retrying.", ConnectionFailure.NETWORK, emptyList())
                        }
                    } else {
                        // Handle authentication errors with clean messages (avoid raw HTML)
                        if (response.code == 401 || response.code == 403) {
                            DebugLogger.e(TAG, "Authentication error ${response.code}")
                            callback(false, null, context?.getString(R.string.error_auth_unauthorized)
                                ?: "Authentication failed", ConnectionFailure.AUTHENTICATION, emptyList())
                        } else {
                            // Try to extract error details from response body
                            val errorDetail = try {
                                val errorJson = JSONObject(responseBody)
                                val message = errorJson.optJSONObject("error")?.optString("message")
                                    ?: errorJson.optString("error", "")
                                val nodes = NodeErrors.describe(errorJson.optJSONObject("node_errors"), withDetails = true)
                                // Counts only: the server echoes the received values (prompts, file names)
                                DebugLogger.e(TAG, "Validation failed: ${nodes.size} input(s)")
                                listOf(message).plus(nodes).filter { it.isNotEmpty() }.joinToString("\n")
                            } catch (e: Exception) {
                                responseBody.take(500) // Truncate long responses
                            }
                            DebugLogger.e(TAG, "Server error ${response.code}")
                            callback(false, null, "Server error ${response.code}: $errorDetail", ConnectionFailure.NETWORK, emptyList())
                        }
                    }
                }
            }
        })
    }

    /**
     * Fetch all execution history
     * Used to get all generation history for the gallery
     *
     * @param callback Called with the result:
     *                 - historyJson: The full history JSON object with all prompts, or null on error
     */
    fun fetchAllHistory(callback: (historyJson: JSONObject?) -> Unit) {
        val baseUrl = getBaseUrl() ?: run {
            callback(null)
            return
        }

        val url = "$baseUrl/history"

        val request = Request.Builder()
            .url(url)
            .get()
            .build()

        httpClient.newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                callback(null)
            }

            override fun onResponse(call: okhttp3.Call, response: Response) {
                response.use {
                    if (response.isSuccessful) {
                        try {
                            val body = response.body.string()
                            val historyJson = JSONObject(body)
                            callback(historyJson)
                        } catch (e: Exception) {
                            callback(null)
                        }
                    } else {
                        callback(null)
                    }
                }
            }
        })
    }

    /**
     * Fetch execution history for a prompt ID
     * Used to get information about generated images
     *
     * @param promptId The prompt ID to fetch history for
     * @param callback Called with the result:
     *                 - historyJson: The history JSON object, or null on error
     */
    fun fetchHistory(
        promptId: String,
        callback: (historyJson: JSONObject?) -> Unit
    ) {
        val baseUrl = getBaseUrl() ?: run {
            callback(null)
            return
        }

        val url = "$baseUrl/history/$promptId"

        val request = Request.Builder()
            .url(url)
            .get()
            .build()

        httpClient.newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                callback(null)
            }

            override fun onResponse(call: okhttp3.Call, response: Response) {
                response.use {
                    if (response.isSuccessful) {
                        try {
                            val historyJson = JSONObject(response.body.string())
                            callback(historyJson)
                        } catch (e: Exception) {
                            callback(null)
                        }
                    } else {
                        callback(null)
                    }
                }
            }
        })
    }

    /**
     * Find a prompt that may have been accepted when the POST response was lost. This only scans
     * the current running/pending queue and returns an ID when exactly one entry matches both the
     * persistent client_id and canonical workflow fingerprint.
     */
    fun findQueuedPromptId(
        expectedClientId: String,
        expectedFingerprint: String,
        expectedRequestId: String,
        callback: (promptId: String?, queueReadSucceeded: Boolean) -> Unit
    ) {
        fetchQueue { queueJson ->
            if (queueJson == null) {
                callback(null, false)
                return@fetchQueue
            }
            val matches = mutableListOf<String>()
            for (key in listOf("queue_running", "queue_pending")) {
                val entries = queueJson.optJSONArray(key) ?: continue
                for (index in 0 until entries.length()) {
                    val entry = entries.optJSONArray(index) ?: continue
                    val promptId = entry.optString(1).takeIf { it.isNotBlank() } ?: continue
                    val prompt = entry.optJSONObject(2) ?: continue
                    val extra = entry.optJSONObject(3)
                    val owner = extra?.optString("client_id")
                        ?.takeIf { it.isNotBlank() }
                        ?: prompt.optJSONObject("extra_data")?.optString("client_id")
                    if (owner != expectedClientId || extra?.optString("comfychair_request_id") != expectedRequestId) continue
                    if (PromptBody.fingerprint(prompt) == expectedFingerprint) matches += promptId
                }
            }
            callback(matches.singleOrNull(), true)
        }
    }

    /**
     * Reconcile a submit whose response was lost against recent ComfyUI history. This is a
     * bounded fallback after the live queue scan; it only returns an ID for one exact client and
     * workflow-fingerprint match, never for an ambiguous set of similar jobs.
     */
    fun findHistoricalPromptId(
        expectedClientId: String,
        expectedFingerprint: String,
        expectedRequestId: String,
        callback: (promptId: String?, historyReadSucceeded: Boolean) -> Unit
    ) {
        val baseUrl = getBaseUrl() ?: run {
            callback(null, false)
            return
        }
        val request = Request.Builder().url("$baseUrl/history?max_items=100").get().build()
        httpClient.newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) { callback(null, false) }
            override fun onResponse(call: okhttp3.Call, response: Response) {
                response.use {
                    if (!response.isSuccessful) {
                        callback(null, false)
                        return
                    }
                    val matches = runCatching {
                        val history = JSONObject(response.body.string())
                        history.keys().asSequence().mapNotNull { promptId ->
                            val item = history.optJSONObject(promptId) ?: return@mapNotNull null
                            val promptField = item.opt("prompt")
                            val prompt: JSONObject
                            val extra: JSONObject?
                            if (promptField is JSONArray) {
                                prompt = promptField.optJSONObject(1) ?: return@mapNotNull null
                                extra = promptField.optJSONObject(2)
                            } else {
                                prompt = promptField as? JSONObject ?: return@mapNotNull null
                                extra = item.optJSONObject("extra_data")
                            }
                            val owner = extra?.optString("client_id")
                                ?.takeIf { it.isNotBlank() }
                                ?: prompt.optJSONObject("extra_data")?.optString("client_id")
                            if (owner == expectedClientId && extra?.optString("comfychair_request_id") == expectedRequestId && PromptBody.fingerprint(prompt) == expectedFingerprint) promptId else null
                        }.toList()
                    }.getOrNull()
                    if (matches == null) callback(null, false)
                    else callback(matches.singleOrNull(), true)
                }
            }
        })
    }

    /**
     * Fetch the current queue status from the ComfyUI server
     * Returns both pending and running queue entries
     *
     * @param callback Called with the queue JSON containing "queue_running" and "queue_pending" arrays,
     *                 or null on error
     */
    fun fetchQueue(callback: (queueJson: JSONObject?) -> Unit) {
        val baseUrl = getBaseUrl() ?: run {
            callback(null)
            return
        }

        val url = "$baseUrl/queue"

        val request = Request.Builder()
            .url(url)
            .get()
            .build()

        httpClient.newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                callback(null)
            }

            override fun onResponse(call: okhttp3.Call, response: Response) {
                response.use {
                    if (response.isSuccessful) {
                        try {
                            val queueJson = JSONObject(response.body.string())
                            callback(queueJson)
                        } catch (e: Exception) {
                            callback(null)
                        }
                    } else {
                        callback(null)
                    }
                }
            }
        })
    }

    /**
     * Result of a download operation with stall detection.
     * Contains either the downloaded bytes or information about the failure.
     */
    private data class DownloadResult(
        val bytes: ByteArray?,
        val failureType: ConnectionFailure
    )

    /**
     * Downloads bytes from a response body with stall detection.
     * Creates a watchdog coroutine that monitors download progress and cancels
     * the call if no data is received within STALL_TIMEOUT_MS.
     *
     * @param call The OkHttp call (used for cancellation on stall)
     * @param body The response body to download
     * @param logTag Description for log messages (e.g., "Image", "Video")
     * @return DownloadResult containing bytes and failure type
     */
    private fun downloadWithStallDetection(
        call: okhttp3.Call,
        body: ResponseBody,
        logTag: String,
        maxBytes: Long = MAX_IN_MEMORY_VIDEO_BYTES
    ): DownloadResult {
        val trackedBody = ProgressTrackingResponseBody(body)
        val wasStalled = AtomicBoolean(false)

        val watchdogJob = clientScope.launch {
            while (isActive) {
                delay(STALL_CHECK_INTERVAL_MS)
                if (System.currentTimeMillis() - trackedBody.lastProgressTime > STALL_TIMEOUT_MS) {
                    DebugLogger.w(TAG, "$logTag download stalled - cancelling")
                    wasStalled.set(true)
                    call.cancel()
                    break
                }
            }
        }

        val tooLarge = AtomicBoolean(false)
        val bytes = try {
            val declaredLength = trackedBody.contentLength()
            if (declaredLength > maxBytes) {
                tooLarge.set(true)
                call.cancel()
                null
            } else {
                val initialCapacity = if (declaredLength in 1..(1024L * 1024L)) declaredLength.toInt() else 64 * 1024
                val output = ByteArrayOutputStream(initialCapacity)
                trackedBody.byteStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > maxBytes) {
                            tooLarge.set(true)
                            call.cancel()
                            break
                        }
                        output.write(buffer, 0, count)
                    }
                }
                if (tooLarge.get()) null else output.toByteArray()
            }
        } catch (e: IOException) {
            DebugLogger.d(TAG, "$logTag download interrupted: ${Obfuscator.error(e)}")
            null
        } finally {
            watchdogJob.cancel()
        }
        if (tooLarge.get()) DebugLogger.w(TAG, "$logTag exceeds the in-memory download limit ($maxBytes bytes); use disk-first cache mode")

        val failureType = when {
            bytes != null -> ConnectionFailure.NONE
            wasStalled.get() -> ConnectionFailure.STALLED
            else -> ConnectionFailure.NETWORK
        }

        return DownloadResult(bytes, failureType)
    }

    /**
     * Fetch a generated image from the ComfyUI server
     * Downloads and decodes the image into a Bitmap
     *
     * @param filename The filename of the generated image
     * @param subfolder The subfolder where the image is stored (usually empty or "")
     * @param type The image type (usually "output" or "temp")
     * @param callback Called with the result:
     *                 - bitmap: The decoded image, or null on error
     *                 - failureType: type of failure (NONE for success, STALLED if download stalled, NETWORK for other errors)
     */
    fun fetchImage(
        filename: String,
        subfolder: String = "",
        type: String = "output",
        callback: (bitmap: Bitmap?, failureType: ConnectionFailure) -> Unit
    ) {
        DebugLogger.d(TAG, "Fetching image: ${Obfuscator.filename(filename)}")
        val baseUrl = getBaseUrl() ?: run {
            callback(null, ConnectionFailure.NETWORK)
            return
        }

        val url = viewUrl(baseUrl, filename, subfolder, type)

        val request = Request.Builder()
            .url(url)
            .get()
            .build()

        val call = transferClient.newCall(request)

        call.enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                val failureType = if (call.isCanceled()) {
                    DebugLogger.w(TAG, "Image download stalled")
                    ConnectionFailure.STALLED
                } else {
                    ConnectionFailure.NETWORK
                }
                callback(null, failureType)
            }

            override fun onResponse(call: okhttp3.Call, response: Response) {
                response.use {
                    if (response.isSuccessful) {
                        val result = downloadWithStallDetection(call, response.body, "Image", MAX_IN_MEMORY_IMAGE_BYTES)
                        val bitmap = result.bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                        callback(bitmap, result.failureType)
                    } else {
                        callback(null, ConnectionFailure.NETWORK)
                    }
                }
            }
        })
    }

    /**
     * Fetch raw bytes from the ComfyUI server without decoding.
     * Used for metadata extraction where we need the original file bytes.
     *
     * @param filename The filename of the file
     * @param subfolder The subfolder where the file is stored
     * @param type The file type (usually "output" or "temp")
     * @param callback Called with the result:
     *                 - bytes: The raw file bytes, or null on error
     *                 - failureType: type of failure (NONE for success, STALLED if download stalled, NETWORK for other errors)
     */
    fun fetchRawBytes(
        filename: String,
        subfolder: String = "",
        type: String = "output",
        callback: (bytes: ByteArray?, failureType: ConnectionFailure) -> Unit
    ) {
        val baseUrl = getBaseUrl() ?: run {
            callback(null, ConnectionFailure.NETWORK)
            return
        }

        val url = viewUrl(baseUrl, filename, subfolder, type)

        val request = Request.Builder()
            .url(url)
            .get()
            .build()

        val call = transferClient.newCall(request)

        call.enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                val failureType = if (call.isCanceled()) {
                    DebugLogger.w(TAG, "Raw bytes download stalled")
                    ConnectionFailure.STALLED
                } else {
                    ConnectionFailure.NETWORK
                }
                callback(null, failureType)
            }

            override fun onResponse(call: okhttp3.Call, response: Response) {
                response.use {
                    if (response.isSuccessful) {
                        val result = downloadWithStallDetection(call, response.body, "Raw bytes")
                        callback(result.bytes, result.failureType)
                    } else {
                        callback(null, ConnectionFailure.NETWORK)
                    }
                }
            }
        })
    }

    /**
     * Fetch a generated video from the ComfyUI server
     * Downloads the video as raw bytes
     *
     * @param filename The filename of the generated video
     * @param subfolder The subfolder where the video is stored (usually empty or "video")
     * @param type The video type (usually "output" or "temp")
     * @param callback Called with the result:
     *                 - bytes: The raw video bytes, or null on error
     *                 - failureType: type of failure (NONE for success, STALLED if download stalled, NETWORK for other errors)
     */
    fun fetchVideo(
        filename: String,
        subfolder: String = "",
        type: String = "output",
        callback: (bytes: ByteArray?, failureType: ConnectionFailure) -> Unit
    ) {
        DebugLogger.d(TAG, "Fetching video: ${Obfuscator.filename(filename)}")
        val baseUrl = getBaseUrl() ?: run {
            callback(null, ConnectionFailure.NETWORK)
            return
        }

        val url = viewUrl(baseUrl, filename, subfolder, type)

        val request = Request.Builder()
            .url(url)
            .get()
            .build()

        val call = transferClient.newCall(request)

        call.enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                val failureType = if (call.isCanceled()) {
                    DebugLogger.w(TAG, "Video download stalled")
                    ConnectionFailure.STALLED
                } else {
                    ConnectionFailure.NETWORK
                }
                callback(null, failureType)
            }

            override fun onResponse(call: okhttp3.Call, response: Response) {
                response.use {
                    if (response.isSuccessful) {
                        val result = downloadWithStallDetection(call, response.body, "Video", MAX_IN_MEMORY_VIDEO_BYTES)
                        callback(result.bytes, result.failureType)
                    } else {
                        callback(null, ConnectionFailure.NETWORK)
                    }
                }
            }
        })
    }

    /**
     * Stream a generated video directly to a temporary file. Disk-first gallery paths use this
     * instead of materializing the entire video in a ByteArray. The caller owns the temp file and
     * must atomically move it into its cache after validating the container.
     */
    fun fetchVideoToFile(
        filename: String,
        subfolder: String = "",
        type: String = "output",
        destination: File,
        callback: (file: File?, failureType: ConnectionFailure) -> Unit
    ) {
        val baseUrl = getBaseUrl() ?: run {
            callback(null, ConnectionFailure.NETWORK)
            return
        }
        val url = viewUrl(baseUrl, filename, subfolder, type)
        val request = Request.Builder().url(url).get().build()
        val call = transferClient.newCall(request)
        call.enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                destination.delete()
                callback(null, if (call.isCanceled()) ConnectionFailure.STALLED else ConnectionFailure.NETWORK)
            }

            override fun onResponse(call: okhttp3.Call, response: Response) {
                response.use {
                    if (!response.isSuccessful) {
                        destination.delete()
                        callback(null, ConnectionFailure.NETWORK)
                        return
                    }
                    val tracked = ProgressTrackingResponseBody(response.body)
                    val stalled = AtomicBoolean(false)
                    val watchdog = clientScope.launch {
                        while (isActive) {
                            delay(STALL_CHECK_INTERVAL_MS)
                            if (System.currentTimeMillis() - tracked.lastProgressTime > STALL_TIMEOUT_MS) {
                                stalled.set(true)
                                call.cancel()
                                break
                            }
                        }
                    }
                    val written = runCatching {
                        destination.parentFile?.mkdirs()
                        FileOutputStream(destination).use { output ->
                            tracked.byteStream().use { input -> input.copyTo(output, 128 * 1024) }
                            output.flush()
                            output.fd.sync()
                        }
                        val expectedLength = tracked.contentLength()
                        destination.length() > 12L && (expectedLength < 0L || destination.length() == expectedLength)
                    }.getOrDefault(false)
                    watchdog.cancel()
                    if (written && !stalled.get()) {
                        callback(destination, ConnectionFailure.NONE)
                    } else {
                        destination.delete()
                        callback(null, if (stalled.get()) ConnectionFailure.STALLED else ConnectionFailure.NETWORK)
                    }
                }
            }
        })
    }

    /**
     * Interrupt/cancel the currently running execution
     * Posts to the /interrupt endpoint to stop the current generation
     *
     * @param promptId Interrupt only this job: the server then leaves another client's running job alone. Servers
     *   that don't know the field ignore it and interrupt whatever runs, as without it.
     * @param callback Called with the result: success true/false
     */
    fun interruptExecution(promptId: String? = null, callback: (success: Boolean) -> Unit) {
        DebugLogger.i(TAG, "Interrupting execution")
        val baseUrl = getBaseUrl() ?: run {
            DebugLogger.w(TAG, "Cannot interrupt: no connection")
            callback(false)
            return
        }

        val url = "$baseUrl/interrupt"

        val request = Request.Builder()
            .url(url)
            .post(
                (if (promptId != null) JSONObject().put("prompt_id", promptId).toString() else "{}")
                    .toRequestBody("application/json".toMediaType())
            )
            .build()

        httpClient.newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                DebugLogger.e(TAG, "Interrupt failed: ${Obfuscator.error(e)}")
                callback(false)
            }

            override fun onResponse(call: okhttp3.Call, response: Response) {
                response.use {
                    if (response.isSuccessful) {
                        DebugLogger.i(TAG, "Interrupt successful")
                    } else {
                        DebugLogger.w(TAG, "Interrupt failed: ${response.code}")
                    }
                    callback(response.isSuccessful)
                }
            }
        })
    }

    /**
     * Get system stats from the ComfyUI server
     * Returns server information like device name, OS, etc.
     *
     * @param callback Called with the result:
     *                 - statsJson: The system stats JSON object, or null on error
     */
    fun getSystemStats(callback: (statsJson: JSONObject?) -> Unit) {
        val baseUrl = getBaseUrl() ?: run {
            callback(null)
            return
        }

        val url = "$baseUrl/system_stats"

        val request = Request.Builder()
            .url(url)
            .get()
            .build()

        httpClient.newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                callback(null)
            }

            override fun onResponse(call: okhttp3.Call, response: Response) {
                response.use {
                    if (response.isSuccessful) {
                        try {
                            val statsJson = JSONObject(response.body.string())
                            callback(statsJson)
                        } catch (e: Exception) {
                            callback(null)
                        }
                    } else {
                        callback(null)
                    }
                }
            }
        })
    }

    /**
     * Clear all tasks from the queue
     * Removes all pending tasks from the execution queue
     *
     * @param callback Called with the result: success true/false
     */
    fun clearQueue(callback: (success: Boolean) -> Unit) {
        val baseUrl = getBaseUrl() ?: run {
            callback(false)
            return
        }

        val url = "$baseUrl/queue"

        val requestBody = JSONObject().apply {
            put("clear", true)
        }.toString().toRequestBody("application/json".toMediaType())

        val request = Request.Builder()
            .url(url)
            .post(requestBody)
            .build()

        httpClient.newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                callback(false)
            }

            override fun onResponse(call: okhttp3.Call, response: Response) {
                response.use {
                    callback(response.isSuccessful)
                }
            }
        })
    }

    /**
     * Remove waiting jobs from the server queue. A job that already runs is not affected (see [interruptExecution]).
     *
     * @param callback Called with the result: success true/false
     */
    fun deleteFromQueue(promptIds: List<String>, callback: (success: Boolean) -> Unit) {
        val baseUrl = getBaseUrl() ?: run {
            callback(false)
            return
        }
        val requestBody = JSONObject().put("delete", JSONArray(promptIds)).toString()
            .toRequestBody("application/json".toMediaType())
        val request = Request.Builder().url("$baseUrl/queue").post(requestBody).build()
        httpClient.newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                DebugLogger.w(TAG, "Removing from queue failed: ${e.javaClass.simpleName}")
                callback(false)
            }

            override fun onResponse(call: okhttp3.Call, response: Response) {
                response.use { callback(response.isSuccessful) }
            }
        })
    }

    /**
     * Same as [deleteFromQueue], for callers that hold a collection (the H3 queue cleanup) and
     * want an empty batch answered without a round trip.
     */
    fun deleteQueueItems(promptIds: Collection<String>, callback: (success: Boolean) -> Unit) {
        if (promptIds.isEmpty()) {
            callback(true)
            return
        }
        deleteFromQueue(promptIds.toList(), callback)
    }

    /**
     * Submit a workflow taken from the queue again, under the same job id, e.g. at the front after removing it.
     * Servers that don't accept a client-chosen id assign a new one, which is passed to [callback].
     *
     * @param prompt The workflow as /queue lists it (API format)
     */
    fun resubmitPrompt(
        prompt: JSONObject,
        promptId: String,
        front: Boolean,
        callback: (success: Boolean, promptId: String?) -> Unit
    ) {
        val baseUrl = getBaseUrl() ?: run {
            callback(false, null)
            return
        }
        val requestBody = JSONObject().apply {
            put("prompt", prompt)
            put("client_id", clientId)
            put("prompt_id", promptId)
            if (front) put("front", true)
        }.toString().toRequestBody("application/json".toMediaType())
        val request = Request.Builder().url("$baseUrl/prompt").post(requestBody).build()
        httpClient.newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                DebugLogger.w(TAG, "Resubmitting failed: ${e.javaClass.simpleName}")
                callback(false, null)
            }

            override fun onResponse(call: okhttp3.Call, response: Response) {
                response.use {
                    val newId = if (response.isSuccessful) {
                        try {
                            JSONObject(response.body.string()).optString("prompt_id").takeIf { it.isNotEmpty() }
                        } catch (e: Exception) {
                            null
                        }
                    } else {
                        DebugLogger.w(TAG, "Resubmitting failed: ${response.code}")
                        null
                    }
                    callback(newId != null, newId)
                }
            }
        })
    }

    /**
     * Clear the history of generated images
     * Removes all history entries
     *
     * @param callback Called with the result: success true/false
     */
    fun clearHistory(callback: (success: Boolean) -> Unit) {
        val baseUrl = getBaseUrl() ?: run {
            callback(false)
            return
        }

        val url = "$baseUrl/history"

        val requestBody = JSONObject().apply {
            put("clear", true)
        }.toString().toRequestBody("application/json".toMediaType())

        val request = Request.Builder()
            .url(url)
            .post(requestBody)
            .build()

        httpClient.newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                callback(false)
            }

            override fun onResponse(call: okhttp3.Call, response: Response) {
                response.use {
                    callback(response.isSuccessful)
                }
            }
        })
    }

    /**
     * Free memory on the server (POST /free): unload the models only, or also free the memory ComfyUI keeps cached
     * (which unloads the models too).
     *
     * @param unloadModelsOnly Unload the models but keep the other caches
     * @param callback Called with the result: success true/false
     */
    fun freeMemory(unloadModelsOnly: Boolean, callback: (success: Boolean) -> Unit) {
        val baseUrl = getBaseUrl() ?: run {
            callback(false)
            return
        }

        val requestBody = JSONObject().apply {
            if (unloadModelsOnly) put("unload_models", true) else put("free_memory", true)
        }.toString().toRequestBody("application/json".toMediaType())

        val request = Request.Builder()
            .url("$baseUrl/free")
            .post(requestBody)
            .build()

        httpClient.newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                callback(false)
            }

            override fun onResponse(call: okhttp3.Call, response: Response) {
                response.use { callback(response.isSuccessful) }
            }
        })
    }

    /**
     * Delete a single history item by prompt ID
     * Removes the specified entry from execution history
     *
     * @param promptId The prompt ID of the history item to delete
     * @param callback Called with the result: success true/false
     */
    fun deleteHistoryItem(promptId: String, callback: (success: Boolean) -> Unit) {
        val baseUrl = getBaseUrl() ?: run {
            callback(false)
            return
        }

        val url = "$baseUrl/history"

        val requestBody = JSONObject().apply {
            put("delete", org.json.JSONArray().put(promptId))
        }.toString().toRequestBody("application/json".toMediaType())

        val request = Request.Builder()
            .url(url)
            .post(requestBody)
            .build()

        httpClient.newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                callback(false)
            }

            override fun onResponse(call: okhttp3.Call, response: Response) {
                response.use {
                    callback(response.isSuccessful)
                }
            }
        })
    }

    /**
     * Upload an image to the ComfyUI server input folder
     * Used for Image-to-image to upload the source image with mask
     *
     * @param imageData The PNG image data as byte array
     * @param filename The desired filename for the uploaded image
     * @param subfolder The subfolder to upload to (default empty = root input folder)
     * @param overwrite Whether to overwrite existing file (default true)
     * @param reuseExisting [filename] names the content ([UuidUtils.contentUploadFilename]): when the input folder
     * already has it, it's used without transferring it again (issue #62); any other answer to that check uploads
     * @param callback Called with the result:
     *                 - success: true if uploaded successfully
     *                 - filename: The actual filename saved on the server
     *                 - errorMessage: error message if failed
     *                 - failureType: type of failure (NONE for success, AUTHENTICATION for 401/403, NETWORK for other errors)
     */
    fun uploadImage(
        imageData: ByteArray,
        filename: String,
        subfolder: String = "",
        overwrite: Boolean = true,
        // The H3 panel needs the path the server stored the file under ("subfolder/name"), not just the name
        returnFullPath: Boolean = false,
        // ComfyUI's /upload/image takes any input file, a source video too (Video to Video)
        mimeType: String = "image/png",
        reuseExisting: Boolean = false,
        callback: (success: Boolean, filename: String?, errorMessage: String?, failureType: ConnectionFailure) -> Unit
    ) {
        val baseUrl = getBaseUrl() ?: run {
            DebugLogger.w(TAG, "Upload failed: no connection")
            callback(false, null, context?.getString(R.string.error_no_connection) ?: "No connection to server", ConnectionFailure.NETWORK)
            return
        }
        if (!reuseExisting) {
            transferInput(baseUrl, imageData, filename, subfolder, overwrite, returnFullPath, mimeType, callback)
            return
        }
        // The same content uploaded before: the server has it under the same name. Uploaded, it doesn't replace a
        // file of that name (two jobs sending it at once; one may be running with it): the server's answer names it
        val url = "$baseUrl/view".toHttpUrl().newBuilder()
            .addQueryParameter("filename", filename)
            .addQueryParameter("type", "input")
            .addQueryParameter("subfolder", subfolder)
            .build()
        httpClient.newCall(Request.Builder().url(url).head().build()).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                transferInput(baseUrl, imageData, filename, subfolder, overwrite = false, returnFullPath, mimeType, callback)
            }

            override fun onResponse(call: okhttp3.Call, response: Response) {
                response.close()
                if (response.code == 200) {
                    DebugLogger.i(TAG, "Upload skipped: the server has this file (${imageData.size} bytes)")
                    val folder = subfolder.trim('/')
                    callback(true, if (returnFullPath && folder.isNotEmpty()) "$folder/$filename" else filename, null, ConnectionFailure.NONE)
                } else {
                    transferInput(baseUrl, imageData, filename, subfolder, overwrite = false, returnFullPath, mimeType, callback)
                }
            }
        })
    }

    /** The upload itself ([uploadImage]). */
    private fun transferInput(
        baseUrl: String,
        imageData: ByteArray,
        filename: String,
        subfolder: String,
        overwrite: Boolean,
        returnFullPath: Boolean,
        mimeType: String,
        callback: (success: Boolean, filename: String?, errorMessage: String?, failureType: ConnectionFailure) -> Unit
    ) {
        DebugLogger.i(TAG, "Uploading image: ${Obfuscator.filename(filename)} (${imageData.size} bytes)")

        val url = "$baseUrl/upload/image"

        // Build multipart form data request
        val requestBody = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "image",
                filename,
                imageData.toRequestBody(mimeType.toMediaType())
            )
            .addFormDataPart("subfolder", subfolder)
            .addFormDataPart("overwrite", overwrite.toString())
            .build()

        // Wrap with progress tracking for stall detection
        val progressBody = ProgressTrackingRequestBody(requestBody)

        val request = Request.Builder()
            .url(url)
            .post(progressBody)
            .build()

        val call = transferClient.newCall(request)

        // Watchdog coroutine to detect stalls
        val watchdogJob = clientScope.launch {
            while (isActive) {
                delay(STALL_CHECK_INTERVAL_MS)
                if (System.currentTimeMillis() - progressBody.lastProgressTime > STALL_TIMEOUT_MS) {
                    DebugLogger.w(TAG, "Upload stalled - cancelling")
                    call.cancel()
                    break
                }
            }
        }

        call.enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                watchdogJob.cancel()
                if (call.isCanceled()) {
                    // Stall detected - watchdog cancelled the call
                    DebugLogger.w(TAG, "Upload stalled")
                    callback(false, null, context?.getString(R.string.error_upload_stalled)
                        ?: "Upload stalled", ConnectionFailure.STALLED)
                } else {
                    DebugLogger.e(TAG, "Upload failed: ${Obfuscator.error(e)}")
                    callback(false, null, "Upload failed: ${e.message}", ConnectionFailure.NETWORK)
                }
            }

            override fun onResponse(call: okhttp3.Call, response: Response) {
                watchdogJob.cancel()
                response.use {
                    if (response.isSuccessful) {
                        try {
                            val json = JSONObject(response.body.string())
                            val savedName = json.optString("name", filename)
                            val savedFolder = json.optString("subfolder", subfolder).trim('/')
                            val savedFilename = if (returnFullPath && savedFolder.isNotEmpty()) "$savedFolder/$savedName" else savedName
                            DebugLogger.i(TAG, "Upload successful")
                            callback(true, savedFilename, null, ConnectionFailure.NONE)
                        } catch (e: Exception) {
                            DebugLogger.e(TAG, "Failed to parse upload response: ${Obfuscator.error(e)}")
                            callback(false, null, "Failed to parse response: ${e.message}", ConnectionFailure.NETWORK)
                        }
                    } else {
                        // Handle authentication errors with clean messages
                        if (response.code == 401 || response.code == 403) {
                            DebugLogger.e(TAG, "Upload auth error: ${response.code}")
                            callback(false, null, context?.getString(R.string.error_auth_unauthorized)
                                ?: "Authentication failed", ConnectionFailure.AUTHENTICATION)
                        } else {
                            DebugLogger.e(TAG, "Upload error: ${response.code}")
                            callback(false, null, "Server error: ${response.code}", ConnectionFailure.NETWORK)
                        }
                    }
                }
            }
        })
    }

    /** A GET answered as text, read up to a limit. */
    sealed interface TextResult {
        data class Ok(val text: String) : TextResult
        /**
         * A refusal. [body] is whatever the server sent with it, read just like a 200:
         * a 403 from a plugin says "the plugin is switched off", and throwing that away
         * leaves the user with a bare status number they cannot act on.
         */
        data class HttpError(val code: Int, val body: String? = null) : TextResult
        /** The answer is longer than the limit; reading stopped there. */
        data object TooLarge : TextResult
        /** No answer (network, TLS); [message] is for the user only, never logged. */
        data class Failed(val message: String?) : TextResult
    }

    /**
     * GETs [pathAndQuery] (starting with "/", already encoded) as text, reading at most [maxBytes]; cancelling the
     * coroutine cancels the request.
     */
    suspend fun getText(pathAndQuery: String, maxBytes: Long): TextResult {
        val baseUrl = getBaseUrl() ?: return TextResult.Failed(null)
        val request = Request.Builder().url(baseUrl + pathAndQuery).get().build()
        val call = httpClient.newCall(request)
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, e: IOException) {
                    if (continuation.isActive) continuation.resume(TextResult.Failed(e.message))
                }

                override fun onResponse(call: okhttp3.Call, response: Response) {
                    val result = response.use {
                        val body = response.body
                        when {
                            // The same rule as the POST path: a 4xx carries the reason in its
                            // body, so it is read rather than guessed at from the code.
                            !response.isSuccessful && response.code !in 400..499 ->
                                TextResult.HttpError(response.code)
                            !response.isSuccessful -> try {
                                val source = body.source()
                                if (source.request(maxBytes + 1)) TextResult.HttpError(response.code)
                                else TextResult.HttpError(response.code, source.readUtf8())
                            } catch (e: IOException) {
                                TextResult.HttpError(response.code)
                            }
                            else -> try {
                                val source = body.source()
                                // More than the limit buffered: too large, without reading the rest
                                if (source.request(maxBytes + 1)) TextResult.TooLarge else TextResult.Ok(source.readUtf8())
                            } catch (e: IOException) {
                                TextResult.Failed(e.message)
                            }
                        }
                    }
                    if (continuation.isActive) continuation.resume(result)
                }
            })
        }
    }

    /**
     * POSTs [body] to [pathAndQuery] (starting with "/") and reads the answer as text, at most
     * [maxBytes]. Same contract as [getText]: the caller sees the status code, so a plugin's
     * `{"error": ...}` body can be told apart from a transport failure.
     */
    suspend fun postJson(pathAndQuery: String, body: String, maxBytes: Long): TextResult {
        val baseUrl = getBaseUrl() ?: return TextResult.Failed(null)
        val request = Request.Builder()
            .url(baseUrl + pathAndQuery)
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        val call = httpClient.newCall(request)
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, e: IOException) {
                    if (continuation.isActive) continuation.resume(TextResult.Failed(e.message))
                }

                override fun onResponse(call: okhttp3.Call, response: Response) {
                    val result = response.use {
                        val payload = response.body
                        when {
                            // A refusal carries the reason in the body, so it is read like a 200.
                            !response.isSuccessful && response.code !in 400..499 ->
                                TextResult.HttpError(response.code)
                            else -> try {
                                val source = payload.source()
                                if (source.request(maxBytes + 1)) TextResult.TooLarge else TextResult.Ok(source.readUtf8())
                            } catch (e: IOException) {
                                TextResult.Failed(e.message)
                            }
                        }
                    }
                    if (continuation.isActive) continuation.resume(result)
                }
            })
        }
    }

    /**
     * DELETE, read the same way as the other two: a 4xx carries its reason in the body, so the
     * body is what gets returned and the code is only a fallback.
     */
    suspend fun deleteText(pathAndQuery: String, maxBytes: Long): TextResult {
        val baseUrl = getBaseUrl() ?: return TextResult.Failed(null)
        val request = Request.Builder().url(baseUrl + pathAndQuery).delete().build()
        val call = httpClient.newCall(request)
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, e: IOException) {
                    if (continuation.isActive) continuation.resume(TextResult.Failed(e.message))
                }

                override fun onResponse(call: okhttp3.Call, response: Response) {
                    val result = response.use {
                        val payload = response.body
                        when {
                            !response.isSuccessful && response.code !in 400..499 ->
                                TextResult.HttpError(response.code)
                            else -> try {
                                val source = payload.source()
                                if (source.request(maxBytes + 1)) TextResult.TooLarge else TextResult.Ok(source.readUtf8())
                            } catch (e: IOException) {
                                TextResult.Failed(e.message)
                            }
                        }
                    }
                    if (continuation.isActive) continuation.resume(result)
                }
            })
        }
    }

    /**
     * Clean up resources
     * Should be called when done with the client
     */
    fun shutdown() {
        closeWebSocket()
        clientScope.cancel()
        // The node definitions still on their way (they can take minutes) belong to a server no longer used; the short
        // requests are left to end on their own, so their failures aren't reported for a server just left
        objectInfoClient.dispatcher.cancelAll()
        // Note: We don't shutdown the httpClient here as it might be reused
        // In a real app, you might want to manage the client lifecycle differently
    }
}

private fun viewUrl(baseUrl: String, filename: String, subfolder: String, type: String): String =
    "$baseUrl/view".toHttpUrl().newBuilder()
        .addQueryParameter("filename", filename)
        .addQueryParameter("subfolder", subfolder)
        .addQueryParameter("type", type)
        .build().toString()

