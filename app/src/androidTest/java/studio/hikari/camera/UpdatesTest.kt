package studio.hikari.camera

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(AndroidJUnit4::class)
class UpdatesTest {
    private val digest="ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    private fun release(v:String)="""{"tag_name":"v$v","draft":false,"prerelease":true,"assets":[{
        "name":"QingJuan-$v.apk","state":"uploaded","size":3,"digest":"sha256:$digest",
        "browser_download_url":"https://github.com/collgreen/QingJuan/releases/download/v$v/QingJuan-$v.apk"}]}"""

    @Test fun prioritizesNumericVersionAndIgnoresIncompleteOrUntrustedAssets() {
        val list=listOf(release("0.7.9"), release("0.7.10"),release("1.0.0").replace("false","true"),
            release("3.0.0").replace("uploaded","open"),release("4.0.0").replace(digest,""),
            release("5.0.0").replace("github.com","example.org"),release("0.7.8"),release("../6.0.0"))
        assertEquals("0.7.10",latestRelease(list.joinToString(",","[","]")).version)
        assertTrue(newer("0.10.0","0.9.12"))
        assertFalse(newer("0.7.4","0.7.4"))
        assertFalse(newer("0.7.3","0.7.4"))
        assertFalse(newer("1.0.0/other","0.7.4"))
        assertTrue(runCatching { latestRelease("[]") }.isFailure)
    }

    @Test fun rejectsPartialOverlongAndAlteredTransfers()=runBlocking {
        val release=AppRelease("1.0.0",3,digest)
        val saved=ByteArrayOutputStream()
        AppUpdates.verifyStream("abc".byteInputStream(),saved,release) {}
        assertEquals("abc",saved.toString())
        for (payload in listOf("ab","abcd","abd")) {
            val result=runCatching { AppUpdates.verifyStream(payload.byteInputStream(),null,release) {} }
            assertTrue(result.exceptionOrNull() is InvalidUpdate)
        }
    }

    @Test fun rejectsSameBuildAndAnotherPackageEvenWhenSignedByTheSameKey() {
        val runner=InstrumentationRegistry.getInstrumentation()
        val context=runner.targetContext
        for (app in listOf(context,runner.context)) {
            val file=File(app.applicationInfo.sourceDir)
            val offered=AppRelease("999.0.0",file.length(),digest)
            val result=runCatching { AppUpdates.verifyPackage(context,file,offered) }
            assertTrue(result.exceptionOrNull() is InvalidUpdate)
        }
    }
}
