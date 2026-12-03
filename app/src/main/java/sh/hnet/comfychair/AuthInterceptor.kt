package sh.hnet.comfychair

import okhttp3.Credentials
import okhttp3.Interceptor
import okhttp3.Response
import sh.hnet.comfychair.model.AuthCredentials
import java.util.concurrent.atomic.AtomicBoolean

/**
 * OkHttp interceptor that adds authentication headers to requests.
 * Supports HTTP Basic Auth, Bearer token, and browser-session Cookie authentication.
 *
 * For Cookie auth, detects session expiry (401/403 responses, or a redirect that lands
 * outside the expected server host) and fires [onSessionExpired] at most once per session.
 * Call [resetSessionExpiredFlag] after re-authentication to re-arm detection.
 *
 * @param credentials Initial credentials to use
 * @param expectedHost Server hostname used to detect cross-domain SSO redirects;
 *                     null disables redirect-based expiry detection
 * @param expectedPort Server port the credentials belong to; a request to another port on
 *                     the same host does not get them
 * @param cleartextAllowed Whether the user already agreed to use HTTP for this endpoint.
 *                     Read on every request, so consent granted later takes effect without
 *                     rebuilding the client.
 */
class AuthInterceptor(
    credentials: AuthCredentials = AuthCredentials.None,
    private val expectedHost: String? = null,
    private val expectedPort: Int? = null,
    private val cleartextAllowed: () -> Boolean = { false }
) : Interceptor {

    @Volatile
    private var currentCredentials: AuthCredentials = credentials

    private val sessionExpiredFired = AtomicBoolean(false)

    /**
     * Invoked once when a Cookie-authenticated session expires.
     * Reset with [resetSessionExpiredFlag] after re-authentication.
     */
    var onSessionExpired: (() -> Unit)? = null

    fun setCredentials(newCredentials: AuthCredentials) {
        currentCredentials = newCredentials
    }

    fun getCredentials(): AuthCredentials = currentCredentials

    /**
     * Re-arm session-expiry detection after a successful re-authentication.
     */
    fun resetSessionExpiredFlag() {
        sessionExpiredFired.set(false)
    }

    private fun fireSessionExpiredOnce() {
        if (sessionExpiredFired.compareAndSet(false, true)) {
            onSessionExpired?.invoke()
        }
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val creds = currentCredentials
        val originalRequest = chain.request()
        val url = originalRequest.url

        // One place decides whether these credentials may travel with this request. Every
        // client built on this interceptor inherits that decision, including the plain-HTTP
        // probe that used to hand a stored password to whatever answered first.
        val request = if (!shouldAttachCredentials(
                hasCredentials = creds !is AuthCredentials.None,
                scheme = url.scheme,
                host = url.host,
                port = url.port,
                expectedHost = expectedHost,
                expectedPort = expectedPort,
                cleartextAllowed = cleartextAllowed()
            )
        ) originalRequest else when (creds) {
            is AuthCredentials.None -> originalRequest
            is AuthCredentials.Basic -> originalRequest.newBuilder()
                .header("Authorization", Credentials.basic(creds.username, creds.password))
                .build()
            is AuthCredentials.Bearer -> originalRequest.newBuilder()
                .header("Authorization", "Bearer ${creds.token}")
                .build()
            is AuthCredentials.Cookie -> originalRequest.newBuilder()
                .header("Cookie", creds.cookies)
                .build()
        }

        val response = chain.proceed(request)
        if (creds is AuthCredentials.Cookie) {
            val isAuthFailure = response.code == 401 || response.code == 403
            // OkHttp follows redirects and sets response.request to the final URL.
            // A redirect to a different host indicates an SSO provider intercepted the request.
            val isRedirectedToSso = expectedHost != null &&
                response.request.url.host.isNotEmpty() &&
                response.request.url.host != expectedHost
            if (isAuthFailure || isRedirectedToSso) {
                fireSessionExpiredOnce()
            }
        }

        return response
    }
}

/**
 * Whether a stored credential may be attached to one request.
 *
 * Two questions, both about the endpoint rather than about the app having the credential:
 *
 * - Does the request go to the endpoint the credential was saved for? Host, and the port when
 *   the caller knows it. OkHttp fills in 80 or 443 for a URL without one, so an endpoint stored
 *   with an explicit port only matches a request that carries the same port.
 * - Is the connection encrypted? Cleartext carries no credential unless the user explicitly
 *   agreed to it for this endpoint. The plain-HTTP probe runs before that consent exists, so it
 *   stays anonymous: a hostname that answers in place of the intended server learns nothing.
 */
internal fun shouldAttachCredentials(
    hasCredentials: Boolean,
    scheme: String,
    host: String,
    port: Int,
    expectedHost: String?,
    expectedPort: Int?,
    cleartextAllowed: Boolean
): Boolean {
    if (!hasCredentials) return false
    if (expectedHost == null || !host.equals(expectedHost, ignoreCase = true)) return false
    if (expectedPort != null && port != expectedPort) return false
    if (!scheme.equals("https", ignoreCase = true) && !cleartextAllowed) return false
    return true
}
