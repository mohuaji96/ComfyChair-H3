package sh.hnet.comfychair

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import sh.hnet.comfychair.model.ApiFormat
import sh.hnet.comfychair.model.ApiProvider
import sh.hnet.comfychair.storage.ApiProviderStore

/**
 * A provider key belongs to one address. Restoring a backup keeps provider ids, so this is what
 * stops a key from being sent to whatever address the backup happened to bring with it.
 */
class ApiProviderKeyBindingTest {

    private fun provider(url: String, apiPath: String = ""): ApiProvider =
        ApiProvider.create(id = "p1", name = "", systemPrompt = "").copy(
            baseUrl = url,
            apiPath = apiPath,
            format = ApiFormat.OPENAI_CHAT,
            model = "m"
        )

    private fun key(url: String, apiPath: String = "") =
        ApiProviderStore.endpointKey(url, apiPath)

    @Test
    fun `bare host and its default https port are the same endpoint`() {
        assertEquals(key("https://api.example.com"), key("https://api.example.com:443"))
    }

    @Test
    fun `a scheme without one means https, as when the url is read`() {
        assertEquals(key("api.example.com"), "https://api.example.com:443")
    }

    @Test
    fun `a trailing slash is not a different endpoint`() {
        assertEquals(key("https://api.example.com/v1/"), key("https://api.example.com/v1"))
    }

    @Test
    fun `another host is another endpoint`() {
        assertNotEquals(key("https://api.example.com"), key("https://api.example.org"))
    }

    @Test
    fun `another port is another endpoint`() {
        assertNotEquals(key("http://192.168.1.100:8188"), key("http://192.168.1.100:8189"))
    }

    @Test
    fun `another scheme is another endpoint`() {
        assertNotEquals(key("http://api.example.com"), key("https://api.example.com"))
    }

    @Test
    fun `another path is another endpoint`() {
        // Azure puts the deployment in the path, so a path is part of where the key goes.
        assertNotEquals(key("https://api.example.com/v1"), key("https://api.example.com/v2"))
    }

    @Test
    fun `host case does not matter`() {
        assertEquals(key("HTTPS://API.Example.COM"), key("https://api.example.com"))
    }

    @Test
    fun `a hand-written path belongs to the endpoint`() {
        assertNotEquals(key("https://openai.azure.com", "/deployments/a"), key("https://openai.azure.com", "/deployments/b"))
    }

    @Test
    fun `an empty url has no endpoint`() {
        assertEquals("", key("   "))
    }

    @Test
    fun `the provider's own fields are what is compared`() {
        assertEquals(key("https://api.example.com", "/v1"), ApiProviderStore.endpointOf(provider("https://api.example.com", "/v1")))
    }
}
