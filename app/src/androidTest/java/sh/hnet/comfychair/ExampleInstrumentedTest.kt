package sh.hnet.comfychair

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4

import org.junit.Test
import org.junit.runner.RunWith

import org.junit.Assert.*

/**
 * Instrumented test, which will execute on an Android device.
 *
 * See [testing documentation](http://d.android.com/tools/testing).
 */
@RunWith(AndroidJUnit4::class)
class ExampleInstrumentedTest {
    @Test
    fun useAppContext() {
        // Context of the app under test.
        val appContext = InstrumentationRegistry.getInstrumentation().targetContext
        // 断言写的是 applicationId，不是 namespace：两者在 572 底座合并后已经不同，
        // 旧断言永远不可能成立，这条测试从来没真正跑过。
        assertEquals(BuildConfig.APPLICATION_ID, appContext.packageName)
    }
}