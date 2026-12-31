package github.lovelisy.honorotafinder.data

import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import java.io.File

/** 下载目录 / 提取输出目录的路径工具（纯函数，便于单元测试）。 */
object StoragePaths {

    /** 默认下载目录：公共 Download（/storage/emulated/0/Download）。 */
    fun defaultDownloadDir(): String =
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath

    /**
     * 规范化用户输入的绝对路径：
     *  - 去掉首尾空白与多余斜杠；
     *  - 必须用 `/` 开头，不接受空段与 `..`（避免误写到上级目录）；
     *  - 结果不带结尾斜杠（根目录除外）。
     * 非法输入返回 null。
     */
    fun normalize(raw: String): String? {
        val t = raw.trim()
        if (!t.startsWith("/")) return null
        val segs = ArrayList<String>()
        for (s in t.split('/')) {
            when {
                s.isEmpty() || s == "." -> continue
                s == ".." -> return null
                else -> segs.add(s)
            }
        }
        return if (segs.isEmpty()) "/" else "/" + segs.joinToString("/")
    }

    /** 展示用：目录末尾补一个斜杠，看起来更像文件夹。 */
    fun display(path: String): String {
        val t = path.trim()
        return when {
            t.isEmpty() -> "/"
            t.endsWith("/") -> t
            else -> "$t/"
        }
    }

    /** 目录是否真的可写（能建目录、能落盘再删掉探针文件）。 */
    fun isWritable(path: String): Boolean = runCatching {
        val f = File(path)
        if (!f.isDirectory && !f.mkdirs()) return@runCatching false
        if (!f.canWrite()) return@runCatching false
        val probe = File(f, ".ota_probe_${System.nanoTime()}")
        probe.writeText("ok")
        probe.delete()
    }.getOrDefault(false)

    /**
     * 把 SAF 返回的 tree documentId（如 `primary:Download/OTA`）映射为真实路径。
     * `primary` → 主存储根目录；其它卷（如 SD 卡 `1A2B-3C4D`）→ `/storage/<卷 ID>`。
     * 非 externalstorage 提供方无法映射，返回 null。
     */
    fun docIdToPath(docId: String): String? {
        val idx = docId.indexOf(':')
        if (idx < 0) return null
        val vol = docId.substring(0, idx)
        if (vol.isEmpty()) return null
        val rel = docId.substring(idx + 1).trim('/')
        val root = if (vol.equals("primary", ignoreCase = true)) {
            Environment.getExternalStorageDirectory().absolutePath
        } else {
            "/storage/$vol"
        }
        val p = if (rel.isEmpty()) root else "$root/$rel"
        return normalize(p)
    }

    /** 文件管理器（ACTION_OPEN_DOCUMENT_TREE）返回的 URI → 真实路径；不支持则 null。 */
    fun treeUriToPath(uri: Uri?): String? {
        if (uri == null) return null
        if (uri.authority != "com.android.externalstorage.documents") return null
        val id = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return null
        return docIdToPath(id)
    }
}
