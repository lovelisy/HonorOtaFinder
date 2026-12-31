package github.lovelisy.honorotafinder

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import github.lovelisy.honorotafinder.data.StoragePaths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StorageTest {

    @Test
    fun publicRootIsFixedUnderDownload() {
        val root = StoragePaths.publicRoot()
        assertTrue(root.absolutePath.endsWith("/Download/HonorOtaFinder"))
        assertEquals("HonorOtaFinder", root.name)
    }

    @Test
    fun versionDirCreatesVersionFolderAndReportsPublic() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val (dir, pub) = StoragePaths.versionDir(app, "11.0.0.127")
        assertTrue(pub)
        assertTrue(dir.isDirectory)
        assertEquals(StoragePaths.publicRoot().absolutePath + "/11.0.0.127", dir.absolutePath)
        dir.delete()
    }

    @Test
    fun sanitizeVersionKeepsSafeChars() {
        assertEquals("11.0.0.127", StoragePaths.sanitizeVersion("11.0.0.127"))
        assertEquals("OTA_2.5_fix", StoragePaths.sanitizeVersion("OTA 2.5/fix"))
        assertEquals("firmware", StoragePaths.sanitizeVersion("   "))
    }

    @Test
    fun displayAddsTrailingSlash() {
        assertEquals("/storage/emulated/0/Download/", StoragePaths.display("/storage/emulated/0/Download"))
        assertEquals("/storage/emulated/0/Download/", StoragePaths.display("/storage/emulated/0/Download/"))
        assertEquals("/", StoragePaths.display(""))
    }
}
