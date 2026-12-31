package github.lovelisy.honorotafinder.data

import java.io.File

/**
 * 读取本机设备信息。只用不需要任何权限就能读到的来源，
 * 读不到时返回空串，由界面提示用户手动填写。
 */
object DeviceInfo {

    /** 本机内核 release，等价于终端 `uname -r`。 */
    fun kernelRelease(): String = kernelRelease(
        read = { path -> runCatching { File(path).readText() }.getOrNull() },
        osVersion = runCatching { System.getProperty("os.version") }.getOrNull(),
    )

    /**
     * 依次尝试 /proc/sys/kernel/osrelease → System.getProperty("os.version") → /proc/version，
     * 取第一段（去掉 `Linux version ` 前缀与空白之后的构建信息）。
     */
    internal fun kernelRelease(read: (String) -> String?, osVersion: String?): String {
        for (raw in listOf(read("/proc/sys/kernel/osrelease"), osVersion, read("/proc/version"))) {
            val rel = FindKit.relOf(raw.orEmpty())
            if (rel.isNotEmpty() && rel != "Linux" && rel.all { it.isLetterOrDigit() || it in "._-+" }) return rel
        }
        return ""
    }
}
