package github.lovelisy.honorotafinder.data

import org.json.JSONObject
import java.util.Locale

/** 一条全量包记录（字段语义与网页版保持一致）。 */
class Pkg(
    val vid: Int,
    val version: String,
    val dev: String,
    val spath: String,
    val url: String,
    val size: Long,
    val patch: String,
    val kernel: String,
    val kernelBuilt: String,
    val kbuilder: String,
    val kdate: String,
    val kandroid: String,
    val osAndroid: String,
    val major: String,
    val vk: IntArray,
    val idx: String,
) {
    /** 分组键：系统版本 */
    val model: String get() = version.ifEmpty { "未知版本" }
    val verText: String get() = if (VER_RE.containsMatchIn(version.trim())) version else "—"
    val kernelKeyText: String get() = kernel
}

private val VER_RE = Regex("^\\d+\\.\\d+")
private val NUM_RE = Regex("\\d+")
private val MAJOR_RE = Regex("^(\\d+)\\.")
private val PAREN_RE = Regex("\\(([^()]*)\\)")
private val DATE_RE = Regex("#\\d+\\s+(?:SMP\\s+)?(?:PREEMPT(?:_[A-Z]+)?\\s+)?(.+)$")
private val KANDROID_RE = Regex("android(\\d+)")
private val KERNEL_KEY_RE = Regex("Linux version\\s+([0-9]+\\.[0-9]+(?:\\.[0-9]+)?)")
private val SP_RE = Regex("SP\\d+", RegexOption.IGNORE_CASE)
private val V3_RE = Regex("\\d+\\.\\d+\\.\\d+")
private val V4_RE = Regex("\\d+\\.\\d+\\.\\d+\\.\\d+")

object PkgParser {

    /** MagicOS 版本 -> 系统真实 Android 版本（官方对照表）。 */
    private val OS_ANDROID = mapOf(
        4 to "11", 5 to "11", 6 to "12", 7 to "13", 8 to "14",
        9 to "15", 10 to "16", 11 to "17", 12 to "18"
    )

    fun osAndroid(version: String): String {
        val m = Regex("^(\\d+)\\.(\\d+)").find(version.trim()) ?: return ""
        return OS_ANDROID[m.groupValues[1].toIntOrNull() ?: 0] ?: ""
    }

    fun verKey(v: String): IntArray {
        val s = v.trim()
        if (!VER_RE.containsMatchIn(s)) return intArrayOf(-1, -1, -1, -1, -1, -9)
        val nums = NUM_RE.findAll(s).map { it.value.toIntOrNull() ?: 0 }.take(5).toMutableList()
        while (nums.size < 5) nums.add(0)
        val low = s.lowercase(Locale.ROOT)
        val rank = when {
            low.contains("log") -> -1
            low.contains("sp") -> 1
            else -> 0
        }
        return intArrayOf(nums[0], nums[1], nums[2], nums[3], nums[4], rank)
    }

    fun cmpVer(a: IntArray, b: IntArray): Int {
        for (i in 0..5) {
            val d = a[i] - b[i]
            if (d != 0) return d
        }
        return 0
    }

    /** Linux version 6.12.81-android16-... (builder) [clang...] #1 SMP PREEMPT <date> -> [版本, 简短构建串, 构建者, 构建日期] */
    fun parseBanner(banner: String?): Array<String> {
        if (banner.isNullOrEmpty()) return arrayOf("", "", "", "")
        val body = banner.replace(Regex("^Linux version\\s+"), "").trim()
        val ver = body.split(" ").firstOrNull() ?: ""
        val builder = PAREN_RE.find(body)?.groupValues?.get(1) ?: ""
        val date = DATE_RE.find(body)?.groupValues?.get(1)?.trim() ?: ""
        val short = listOf(ver, builder, "#1", date).filter { it.isNotEmpty() }.joinToString(" ")
        return arrayOf(ver, short, builder, date)
    }

    fun normalize(o: JSONObject): Pkg {
        val vid = o.optInt("version_id", o.optInt("vid", 0))
        val version = o.optString("version", "")
        val dev = o.optString("model", "").trim()
        var url = o.optString("url", "")
        var spath = o.optString("spath", "")
        if (spath.isEmpty() && url.isNotEmpty()) {
            spath = url.substringBefore("?").substringAfterLast("/")
        }
        if (url.isEmpty()) {
            url = "https://update-mobile.hihonorcdn.com/TDS/data/bl/files/v$vid/f1/full/$spath"
        }
        val banner = o.optString("kernel", "")
        val kernel: String
        val kernelBuilt: String
        val kbuilder: String
        val kdate: String
        if (banner.isNotEmpty() && !banner.startsWith("Linux version", ignoreCase = true)) {
            kernel = banner
            kernelBuilt = o.optString("kernel_built", banner)
            kbuilder = ""
            kdate = ""
        } else {
            val p = parseBanner(banner)
            kernel = p[0]
            val kb = o.optString("kernel_built", "")
            kernelBuilt = if (kb.isNotEmpty()) kb else p[1]
            kbuilder = p[2]
            kdate = p[3]
        }
        val kandroid = KANDROID_RE.find(banner)?.groupValues?.get(1) ?: ""
        val osAndroid = osAndroid(version)
        val major = MAJOR_RE.find(version)?.groupValues?.get(1) ?: ""
        val idx = buildString {
            append(vid).append(' ')
            append(version).append(' ')
            append(version).append(' ')
            append(dev).append(' ')
            append(version).append(' ')
            append(version).append(' ')
            append(kernel).append(' ')
            append(kernelBuilt).append(' ')
            if (kandroid.isNotEmpty()) append("kernel android").append(kandroid).append(' ')
            if (osAndroid.isNotEmpty()) append("android").append(osAndroid).append(" android ").append(osAndroid)
        }.trim().lowercase(Locale.ROOT)
        return Pkg(
            vid = vid,
            version = version,
            dev = dev,
            spath = spath,
            url = url,
            size = o.optLong("size", 0L),
            patch = o.optString("patch", ""),
            kernel = kernel,
            kernelBuilt = kernelBuilt,
            kbuilder = kbuilder,
            kdate = kdate,
            kandroid = kandroid,
            osAndroid = osAndroid,
            major = major,
            vk = verKey(version),
            idx = idx,
        )
    }
}

enum class SortKey(val value: String, val label: String) {
    VERSION_DESC("version-desc", "版本 新→旧"),
    VERSION_ASC("version-asc", "版本 旧→新"),
    VID_DESC("vid-desc", "versionID 新→旧"),
    VID_ASC("vid-asc", "versionID 旧→新"),
    SIZE_DESC("size-desc", "体积 大→小"),
    SIZE_ASC("size-asc", "体积 小→大"),
    PATCH_DESC("patch-desc", "补丁日期 新→旧"),
    PATCH_ASC("patch-asc", "补丁日期 旧→新"),
    MODEL_ASC("model-asc", "版本 A→Z"),
    ANDROID_DESC("android-desc", "系统 Android 新→旧"),
    KERNEL_DESC("kernel-desc", "内核版本 新→旧");

    companion object {
        fun of(v: String?) = entries.firstOrNull { it.value == v } ?: VERSION_DESC
    }
}

enum class KState { ANY, HAS, MISSING }

enum class ViewMode { GROUP, FLAT, GRID }

/** 过滤条件（与网页版 S 对应）。 */
data class Filters(
    val q: String = "",
    val major: String? = null,
    val devs: Set<String> = emptySet(),
    val kandroids: Set<String> = emptySet(),
    val kstate: KState = KState.ANY,
    val favOnly: Boolean = false,
    val newOnly: Boolean = false,
    val favs: Set<Int> = emptySet(),
    val newSince: Int = 0,
)

fun List<Pkg>.applyFilters(f: Filters): List<Pkg> {
    val toks = f.q.trim().lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotEmpty() }
    return filter { p ->
        if (f.major != null && p.major != f.major) return@filter false
        if (f.devs.isNotEmpty() && !f.devs.contains(p.dev)) return@filter false
        if (f.kandroids.isNotEmpty() && !f.kandroids.contains(p.osAndroid.ifEmpty { "__none" })) return@filter false
        if (f.kstate == KState.HAS && p.kernel.isEmpty()) return@filter false
        if (f.kstate == KState.MISSING && p.kernel.isNotEmpty()) return@filter false
        if (f.favOnly && !f.favs.contains(p.vid)) return@filter false
        if (f.newOnly && !(f.newSince > 0 && p.vid > f.newSince)) return@filter false
        for (t in toks) if (!p.idx.contains(t)) return@filter false
        true
    }
}

fun List<Pkg>.sortedByKey(key: SortKey): List<Pkg> {
    val c = toMutableList()
    when (key) {
        SortKey.VERSION_ASC -> c.sortWith { a, b -> PkgParser.cmpVer(a.vk, b.vk).let { if (it != 0) it else a.vid - b.vid } }
        SortKey.VID_DESC -> c.sortWith { a, b -> b.vid - a.vid }
        SortKey.VID_ASC -> c.sortWith { a, b -> a.vid - b.vid }
        SortKey.SIZE_DESC -> c.sortWith { a, b -> b.size.compareTo(a.size) }
        SortKey.SIZE_ASC -> c.sortWith { a, b -> a.size.compareTo(b.size).let { if (it != 0) it else b.vid - a.vid } }
        SortKey.PATCH_DESC -> c.sortWith { a, b -> b.patch.compareTo(a.patch).let { if (it != 0) it else b.vid - a.vid } }
        SortKey.PATCH_ASC -> c.sortWith { a, b -> a.patch.compareTo(b.patch).let { if (it != 0) it else b.vid - a.vid } }
        SortKey.MODEL_ASC -> c.sortWith { a, b -> a.model.compareTo(b.model).let { if (it != 0) it else PkgParser.cmpVer(b.vk, a.vk) } }
        SortKey.ANDROID_DESC -> c.sortWith { a, b ->
            val d = (b.osAndroid.toIntOrNull() ?: 0) - (a.osAndroid.toIntOrNull() ?: 0)
            if (d != 0) d else PkgParser.cmpVer(b.vk, a.vk)
        }
        SortKey.KERNEL_DESC -> c.sortWith { a, b ->
            val d = PkgParser.cmpVer(kernelKeyArr(a.kernel), kernelKeyArr(b.kernel))
            if (d != 0) d else b.vid - a.vid
        }
        SortKey.VERSION_DESC -> c.sortWith { a, b -> PkgParser.cmpVer(b.vk, a.vk).let { if (it != 0) it else b.vid - a.vid } }
    }
    return c
}

/**
 * 分组视图用：先按当前排序键排好整表，再按机型分组（LinkedHashMap 保留顺序），
 * 这样分组顺序和组内顺序都跟随「排序方式」，不会出现换了排序但分组顺序不变的情况。
 */
fun List<Pkg>.groupSorted(key: SortKey): List<Pair<String, List<Pkg>>> =
    sortedByKey(key).groupBy { it.model }.map { (m, arr) -> m to arr }

private fun kernelKeyArr(k: String): IntArray {
    val m = KERNEL_KEY_RE.find(k) ?: return IntArray(6) { -1 }.also { it[5] = -9 }
    return PkgParser.verKey(m.groupValues[1])
}

/** 一键找包索引 */
class FindIndex(pkgs: List<Pkg>) {
    val byRel: Map<String, List<Pkg>>
    val rels: List<String>
    val modelCodes: List<ModelCode>

    init {
        val m = LinkedHashMap<String, MutableList<Pkg>>()
        val byCode = LinkedHashMap<String, MutableList<String>>()
        for (p in pkgs) {
            val rel = p.kernel.trim().split(Regex("\\s+")).firstOrNull() ?: ""
            if (rel.isNotEmpty()) {
                m.getOrPut(rel) { ArrayList() }.add(p)
                val code = p.dev.split("-").firstOrNull()?.uppercase(Locale.ROOT) ?: ""
                if (code.isNotEmpty()) {
                    byCode.getOrPut(code) { ArrayList() }.add(p.dev)
                }
            }
        }
        byRel = m
        rels = m.keys.toList()
        modelCodes = byCode.map { (code, names) ->
            val counts = names.groupingBy { it }.eachCount()
            val main = counts.maxByOrNull { it.value }?.key ?: code
            ModelCode(code, main, names.size, counts.size)
        }.sortedWith(compareByDescending<ModelCode> { it.count }.thenBy { it.code })
    }
}

data class ModelCode(val code: String, val name: String, val count: Int, val variants: Int)

object FindKit {
    fun relOf(s: String): String {
        var t = s.trim()
        if (t.isEmpty()) return ""
        t = t.replace(Regex("^Linux\\s+version\\s+", RegexOption.IGNORE_CASE), "")
        return t.split(Regex("\\s+")).firstOrNull() ?: ""
    }

    fun spOf(s: String): String = SP_RE.find(s)?.value?.uppercase(Locale.ROOT) ?: ""
    fun v3Of(s: String): String = V3_RE.find(s)?.value ?: ""
    fun v4Of(s: String): String = V4_RE.find(s)?.value ?: ""
    fun mcOf(s: String): String = s.trim().split(Regex("[-\\s]")).firstOrNull()?.uppercase(Locale.ROOT) ?: ""

    /** 版本号是否带 (log) 后缀（日志构建，同版本时普通版优先）。 */
    fun isLogVer(s: String): Boolean = s.contains("(log)", ignoreCase = true)

    /** 打分权重：完整四段版本 > 前三段版本，机型权重最高。 */
    const val SCORE_MODEL = 100
    const val SCORE_SP = 50
    const val SCORE_V3 = 30
    const val SCORE_V4 = 120
    const val SCORE_EXACT = 60
    const val SCORE_LOG = -10

    /** 排序键：依次比较 机型 > SP > 完整四段版本 > 版本字符串完全一致 > 前三段版本 > 非 log 版 > versionID。 */
    private data class Rank(
        val model: Int,
        val sp: Int,
        val v4: Int,
        val exact: Int,
        val v3: Int,
        val nonLog: Int,
        val vid: Int,
    ) : Comparable<Rank> {
        override fun compareTo(other: Rank): Int = compareValuesBy(
            this, other,
            { it.model }, { it.sp }, { it.v4 }, { it.exact }, { it.v3 }, { it.nonLog }, { it.vid },
        )
    }

    class Match(
        val pkg: Pkg,
        val total: Int,
        val mc: String,
        val sp: String,
        val v3: String,
        val v4: String,
        val chkModel: Boolean,
        val chkSp: Boolean,
        val chkV3: Boolean,
        val chkV4: Boolean,
        val exact: Boolean,
        val isLog: Boolean,
        val wantLog: Boolean,
        val score: Int,
    )

    fun match(pkgs: List<Pkg>, index: FindIndex, kernelInput: String, modelInput: String, verInput: String): Match? {
        val rel = relOf(kernelInput)
        val list = index.byRel[rel] ?: return null
        val mc = mcOf(modelInput)
        val sp = spOf(verInput)
        val v3 = v3Of(verInput)
        val v4 = v4Of(verInput)
        val wantLog = isLogVer(verInput)
        val inputText = verInput.trim()
        var best: Pkg? = null
        var bestRank: Rank? = null
        var bestScore = -1
        var cm = false
        var cs = false
        var cv = false
        var c4 = false
        var exactBest = false
        var logBest = false
        for (p in list) {
            val code = p.dev.split("-").firstOrNull()?.uppercase(Locale.ROOT) ?: ""
            val a = mc.isNotEmpty() && code == mc
            val b = sp.isNotEmpty() && spOf(p.version) == sp
            val c = v3.isNotEmpty() && v3Of(p.version) == v3
            val d = v4.isNotEmpty() && v4Of(p.version) == v4
            val exact = inputText.isNotEmpty() && p.version.trim().equals(inputText, ignoreCase = true)
            val log = isLogVer(p.version)
            var score = 0
            if (a) score += SCORE_MODEL
            if (b) score += SCORE_SP
            if (c) score += SCORE_V3
            if (d) score += SCORE_V4
            if (exact) score += SCORE_EXACT
            if (log && !wantLog) score += SCORE_LOG
            val rank = Rank(
                model = if (a) 1 else 0,
                sp = if (b) 1 else 0,
                v4 = if (d) 1 else 0,
                exact = if (exact) 1 else 0,
                v3 = if (c) 1 else 0,
                nonLog = if (!wantLog && log) 0 else 1,
                vid = p.vid,
            )
            if (bestRank == null || rank > bestRank) {
                best = p; bestRank = rank; bestScore = score
                cm = a; cs = b; cv = c; c4 = d; exactBest = exact; logBest = log
            }
        }
        val b = best ?: return null
        return Match(b, list.size, mc, sp, v3, v4, cm, cs, cv, c4, exactBest, logBest, wantLog, bestScore)
    }

    fun nearOf(rels: List<String>, rel: String): Pair<List<String>, Boolean> {
        val m = Regex("^(\\d+\\.\\d+)").find(rel)
        val base = if (m != null) m.groupValues[1] + "." else ""
        var near = if (base.isNotEmpty()) rels.filter { it != rel && it.startsWith(base) } else emptyList()
        val sameBase = near.isNotEmpty()
        if (near.isEmpty()) near = rels.take(3)
        return near.sortedBy { it.length }.take(3) to sameBase
    }

    fun filterModels(models: List<ModelCode>, q: String): List<ModelCode> {
        val raw = q.trim().uppercase(Locale.ROOT)
        if (raw.isEmpty()) return models
        val code = raw.split(Regex("[-\\s]")).firstOrNull() ?: ""
        return models.filter {
            it.code.startsWith(raw) || (code.isNotEmpty() && it.code.startsWith(code)) ||
                it.name.uppercase(Locale.ROOT).contains(raw)
        }
    }
}

object Ann {
    private val LEGACY_KEYS = listOf("honor.ann.seen")

    /** 公告指纹 = id + 内容摘要（djb2），内容改版即使 id 不变也会重新提醒 */
    fun keyOf(id: String?, date: String?, title: String?, tag: String?, body: String?): String {
        val s = listOf(id ?: "", date ?: "", title ?: "", tag ?: "", body ?: "").joinToString("|")
        var h = 5381L
        for (ch in s) h = ((h * 33) xor ch.code.toLong()) and 0xFFFFFFFFL
        val base = if (!id.isNullOrEmpty()) id else (date?.ifEmpty { null } ?: title?.ifEmpty { null } ?: "ann")
        return "$base#" + h.toString(36)
    }

    fun legacyKeys() = LEGACY_KEYS
}

fun fmtSize(n: Long): String {
    if (n <= 0) return "—"
    val g = n / 1e9
    return if (g >= 1) String.format(Locale.US, "%.2f GB", g) else String.format(Locale.US, "%.1f MB", n / 1e6)
}

fun fmtCount(n: Int): String = String.format(Locale.US, "%,d", n)

fun csvEscape(v: String?): String = "\"" + (v ?: "").replace("\"", "\"\"") + "\""

fun exportCsv(rows: List<Pkg>): String {
    val sb = StringBuilder()
    sb.append("\uFEFF")
    sb.append("version_id,model,version,kernel,url")
    for (p in rows) {
        sb.append("\r\n")
        sb.append(csvEscape(p.vid.toString())).append(',')
        sb.append(csvEscape(p.dev)).append(',')
        sb.append(csvEscape(p.version)).append(',')
        sb.append(csvEscape(p.kernel)).append(',')
        sb.append(csvEscape(p.url))
    }
    return sb.toString()
}
