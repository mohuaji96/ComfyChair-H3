package sh.hnet.comfychair

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Whether a stored credential goes out with a request. A password that follows a request to an
 * address it was not entered for - or over an unencrypted one - cannot be taken back, so every
 * combination the connection code can produce has a case here.
 */
class AuthEndpointGateTest {

    private fun allowed(
        hasCredentials: Boolean = true,
        scheme: String = "https",
        host: String = "192.168.1.100",
        port: Int = 8188,
        expectedHost: String? = "192.168.1.100",
        expectedPort: Int? = 8188,
        cleartextAllowed: Boolean = false
    ) = shouldAttachCredentials(
        hasCredentials = hasCredentials,
        scheme = scheme,
        host = host,
        port = port,
        expectedHost = expectedHost,
        expectedPort = expectedPort,
        cleartextAllowed = cleartextAllowed
    )

    @Test
    fun `encrypted request to the configured endpoint carries the credential`() {
        assertTrue(allowed())
    }

    @Test
    fun `a first plain http probe stays anonymous`() {
        // The probe that finds out whether a new server speaks HTTP: nothing is known about what
        // answers, so the stored password waits for the user's decision.
        assertFalse(allowed(scheme = "http"))
    }

    @Test
    fun `plain http carries the credential once the user allowed it for this endpoint`() {
        assertTrue(allowed(scheme = "http", cleartextAllowed = true))
    }

    @Test
    fun `another host does not get the credential`() {
        assertFalse(allowed(host = "192.168.1.101"))
    }

    @Test
    fun `another port on the same host does not get the credential`() {
        assertFalse(allowed(port = 8189))
    }

    @Test
    fun `host comparison ignores case`() {
        assertTrue(allowed(host = "NAS.Local", expectedHost = "nas.local"))
    }

    @Test
    fun `scheme comparison ignores case`() {
        assertTrue(allowed(scheme = "HTTPS"))
    }

    @Test
    fun `no credential is ever attached`() {
        assertFalse(allowed(hasCredentials = false))
        assertFalse(allowed(hasCredentials = false, cleartextAllowed = true))
    }

    @Test
    fun `without a known endpoint nothing is attached`() {
        assertFalse(allowed(expectedHost = null))
    }

    @Test
    fun `an unknown port still lets the credential through when the host matches`() {
        // Callers that build their own URL cannot state the port; the host check is then the only one.
        assertTrue(allowed(expectedPort = null))
    }

    @Test
    fun `scheme other than http and https is not treated as encrypted`() {
        assertFalse(allowed(scheme = "ws"))
    }
}
