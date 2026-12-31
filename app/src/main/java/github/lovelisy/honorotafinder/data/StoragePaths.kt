package github.lovelisy.honorotafinder.data

import android.app.Application
import android.os.Environment
import java.io.File

/**
 * 下载 / 提取输出目录的统一路径规则：
 * 全部存到公共 `Download/HonorOtaFinder/<版本>/`，版本文件夹按系统版本（OTA 版本号）自动创建；
 * 没有「所有文件访问」权限导致公共目录不可写时，自动回退到应用私有目录
 * `Android/data/github.lovelisy.honorotafinder/files/HonorOtaFinder/<版本>/`。
 * 不再提供自定义下载路径。
 */
object StoragePaths {

    /** 应用在 Download 下的固定文件夹名。 */
    const val ROOT_NAME = "HonorOtaFinder"

    /** 公共根目录：/storage/emulated/0/Download/HonorOtaFinder。 */
    fun publicRoot(): File =
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), ROOT_NAME)

    /** 回退根目录：应用私有外部存储下的 HonorOtaFinder。 */
    fun privateRoot(app: Application): File =
        File(app.getExternalFilesDir(null) ?: app.filesDir, ROOT_NAME)

    /** 当前可写的根目录（公共优先，不可写回退应用私有）。 */
    fun rootDir(app: Application): File =
        if (isWritable(publicRoot().absolutePath)) publicRoot() else privateRoot(app)

    /** 版本子目录（自动创建），同时返回是否落在公共目录。 */
    fun versionDir(app: Application, version: String): Pair<File, Boolean> {
        val pub = isWritable(publicRoot().absolutePath)
        val root = if (pub) publicRoot() else privateRoot(app)
        val dir = File(root, sanitizeVersion(version)).apply { mkdirs() }
        return dir to pub
    }

    /** 把版本号 / 文件名片段清理成安全的文件夹与文件名片段。 */
    fun sanitizeVersion(raw: String): String =
        raw.trim().replace(Regex("[^A-Za-z0-9._-]"), "_").ifEmpty { "firmware" }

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
}
