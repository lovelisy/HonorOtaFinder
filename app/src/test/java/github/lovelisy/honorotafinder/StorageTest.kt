package github.lovelisy.honorotafinder

import android.net.Uri
import android.os.Environment
import github.lovelisy.honorotafinder.data.StoragePaths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StorageTest {

    @Test
    fun normalizeAcceptsAbsoluteAndTrimsSlashes() {
        assertEquals("/storage/emulated/0/Download", StoragePaths.normalize("  /storage/emulated/0/Download/ "))
        assertEquals("/storage/emulated/0/Download/OTA", StoragePaths.normalize("//storage///emulated/0/./Download/OTA/"))
        assertEquals("/", StoragePaths.normalize("/"))
        assertEquals("/Download", StoragePaths.normalize("/Download"))
        // 相对路径、点段、空串都算非法
        assertNull(StoragePaths.normalize(""))
        assertNull(StoragePaths.normalize("Download"))
        assertNull(StoragePaths.normalize("/storage/../etc"))
        assertNull(StoragePaths.normalize("/storage/emulated/0/../../etc"))
    }

    @Test
    fun displayAddsTrailingSlash() {
        assertEquals("/storage/emulated/0/Download/", StoragePaths.display("/storage/emulated/0/Download"))
        assertEquals("/storage/emulated/0/Download/", StoragePaths.display("/storage/emulated/0/Download/"))
        assertEquals("/", StoragePaths.display(""))
    }

    @Test
    fun defaultDirIsPublicDownload() {
        val def = StoragePaths.defaultDownloadDir()
        assertEquals(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath, def)
        assertTrue(def.endsWith("/Download"))
    }

    @Test
    fun treeDocIdMapsToRealPath() {
        val root = Environment.getExternalStorageDirectory().absolutePath
        assertEquals("$root/Download", StoragePaths.docIdToPath("primary:Download"))
        assertEquals("$root/Download/OTA", StoragePaths.docIdToPath("primary:Download/OTA"))
        assertEquals(root, StoragePaths.docIdToPath("primary:"))
        assertEquals("/storage/1A2B-3C4D/OTA", StoragePaths.docIdToPath("1A2B-3C4D:OTA"))
        assertNull(StoragePaths.docIdToPath("nodocid"))
    }

    @Test
    fun treeUriMapsOnlyExternalStorageProvider() {
        val root = Environment.getExternalStorageDirectory().absolutePath
        val ok = Uri.parse("content://com.android.externalstorage.documents/tree/primary%3ADownload")
        assertEquals("$root/Download", StoragePaths.treeUriToPath(ok))
        val other = Uri.parse("content://com.google.android.apps.docs.storage/document/acc%3D1")
        assertNull(StoragePaths.treeUriToPath(other))
        assertNull(StoragePaths.treeUriToPath(null))
    }
}
