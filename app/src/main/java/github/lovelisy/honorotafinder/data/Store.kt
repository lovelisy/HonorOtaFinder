package github.lovelisy.honorotafinder.data

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class Announcement(
    val id: String,
    val title: String,
    val date: String,
    val tag: String,
    val body: String,
    val html: String,
) {
    val key: String get() = Ann.keyOf(id, date, title, tag, html.ifEmpty { body })
    val meta: String get() = listOf(date, tag).filter { it.isNotEmpty() }.joinToString(" · ")
}

/** 底部导航的两个页面。 */
enum class MainTab { HOME, DOWNLOAD }

class AppStore(private val app: Application) {

    private val prefs = app.getSharedPreferences("honor", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** 当前底部页签；点列表里的「下载」会自动切到下载页。 */
    var tab by mutableStateOf(MainTab.HOME)

    /** payload 解析与分区提取。 */
    val ex: ExController = ExController(
        app, scope,
        onShow = { tab = MainTab.DOWNLOAD },
        snack = { msg -> snack(msg) },
        onExtracted = { dl.refreshFiles() },
    )

    /** 应用内下载（多连接 / 断点续传）；下载完成且勾选「下载并解析」时自动打开解析页。 */
    val dl: DlController = DlController(
        app, scope,
        onShow = { tab = MainTab.DOWNLOAD },
        snack = { msg -> snack(msg) },
        onDownloaded = { f, v, model, kernel -> ex.open(f, v, model, kernel) },
    )

    /** 从 GitHub Releases 检查更新、镜像测速并下载 APK。 */
    val updater: UpdateController = UpdateController(
        app, scope,
        snack = { msg -> snack(msg) },
    )

    /** 点「下载」后待确认的包（询问是否下载后解析全量包）。 */
    var dlAsk by mutableStateOf<Pkg?>(null); private set

    fun askDownload(p: Pkg) {
        dlAsk = p
    }

    fun dismissDownloadAsk() {
        dlAsk = null
    }

    fun startDownload(p: Pkg, parseAfter: Boolean) {
        dlAsk = null
        dl.start(p, parseAfter)
    }

    /** 直接解析包链接（不下载整包）：只读清单，解析后按需提取所选分区。 */
    fun parseLink(p: Pkg) {
        dlAsk = null
        ex.openUrl(p.url, p.verText, p.dev, p.kernel)
    }

    // ---------- 数据 ----------
    var pkgs by mutableStateOf<List<Pkg>>(emptyList()); private set
    var ready by mutableStateOf(false); private set
    var loading by mutableStateOf(false); private set
    var progressBytes by mutableStateOf(0L); private set
    var totalBytes by mutableStateOf(-1L); private set
    var fromCache by mutableStateOf(false); private set
    var generatedAt by mutableStateOf(0L); private set
    var loadError by mutableStateOf<String?>(null); private set
    private var newInited = false

    // ---------- 筛选 / 视图状态 ----------
    var q by mutableStateOf("")
    var major by mutableStateOf<String?>(null)
    var devs by mutableStateOf(setOf<String>())
    var kandroids by mutableStateOf(setOf<String>())
    var kstate by mutableStateOf(KState.ANY)
    var favOnly by mutableStateOf(false)
    var newOnly by mutableStateOf(false)
    var sort by mutableStateOf(SortKey.VERSION_DESC)
    var view by mutableStateOf(ViewMode.GROUP)
    var openGroups by mutableStateOf(setOf<String>())
    var limit by mutableStateOf(80)
    var groupLimit by mutableStateOf(60)
    var perGroup by mutableStateOf(24)
    var newBannerOn by mutableStateOf(false)
    var sel by mutableStateOf<Pkg?>(null)

    // ---------- 本地偏好 ----------
    var favs by mutableStateOf<Set<Int>>(emptySet())
    var newSince by mutableStateOf(0)
    var themeMode by mutableStateOf("auto")
    var accent by mutableStateOf("phone")
    var insOpen by mutableStateOf(true)

    // ---------- 公告 ----------
    var ann by mutableStateOf<Announcement?>(null); private set
    var annOpen by mutableStateOf(false); private set
    var annMute by mutableStateOf(false)

    // ---------- 提示 ----------
    var snackMsg by mutableStateOf<String?>(null); private set
    var snackId by mutableStateOf(0); private set

    fun snack(msg: String) {
        snackMsg = msg
        snackId++
    }

    fun clearSnack() {
        snackMsg = null
    }

    fun boot() {
        prefs.edit().apply {
            for (k in Ann.legacyKeys()) remove(k)
        }.apply()
        favs = prefs.getString("favs", "")!!.split(",").mapNotNull { it.trim().toIntOrNull() }.toSet()
        themeMode = prefs.getString("theme.mode", "auto") ?: "auto"
        accent = prefs.getString("accent", "phone") ?: "phone"
        insOpen = prefs.getBoolean("ins.open", true)
        dl.restore()
        scope.launch {
            // 1) 先读缓存
            val cache = File(app.filesDir, "packages.json")
            if (cache.exists() && cache.length() > 1024) {
                val list = withContext(Dispatchers.IO) {
                    runCatching { parsePkgs(cache.readText()) }.getOrNull()
                }
                if (!list.isNullOrEmpty()) {
                    applyPkgs(list, cache.lastModified(), cached = true)
                }
            }
            // 2) 公告 + 检查更新（有新版会弹不可取消的强制更新弹窗）
            launch { fetchAnnouncement() }
            launch { updater.check() }
            // 3) 网络刷新
            refresh()
        }
    }

    private fun parsePkgs(text: String): List<Pkg> {
        val arr = JSONArray(text)
        val out = ArrayList<Pkg>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            runCatching { out.add(PkgParser.normalize(o)) }
        }
        out.sortWith { a, b ->
            val d = PkgParser.cmpVer(b.vk, a.vk)
            if (d != 0) d else b.vid - a.vid
        }
        return out
    }

    private fun applyPkgs(list: List<Pkg>, ts: Long, cached: Boolean) {
        pkgs = list
        generatedAt = ts
        fromCache = cached
        ready = true
        if (!newInited) {
            newInited = true
            initNewSince(list)
        }
    }

    private fun initNewSince(list: List<Pkg>) {
        val max = list.maxOfOrNull { it.vid } ?: 0
        var prev = prefs.getInt("lastMax", 0)
        if (prev == 0 && list.size > 14) {
            prev = list.sortedByDescending { it.vid }[12].vid
        }
        if (prev > 0 && max > prev) {
            newSince = prev
            if (list.any { it.vid > prev }) newBannerOn = true
        }
        prefs.edit().putInt("lastMax", max).apply()
    }

    data class Fetched(val list: List<Pkg>, val ts: Long)

    private fun fetchPackages(): Fetched? {
        for (url in SOURCES) {
            try {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000
                    readTimeout = 30000
                    instanceFollowRedirects = true
                    useCaches = false
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", "HonorOtaFinder-Android/1.0")
                }
                if (conn.responseCode !in 200..299) {
                    conn.disconnect()
                    continue
                }
                val total = conn.contentLengthLong
                totalBytes = total
                progressBytes = 0
                val bytes = conn.inputStream.use { ins ->
                    val bos = ByteArrayOutputStream(if (total in 1..Int.MAX_VALUE) total.toInt() else 1 shl 20)
                    val buf = ByteArray(65536)
                    var got = 0L
                    var lastTick = 0L
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        bos.write(buf, 0, n)
                        got += n
                        if (got - lastTick > 262144) {
                            lastTick = got
                            progressBytes = got
                        }
                    }
                    progressBytes = got
                    bos.toByteArray()
                }
                val ts = conn.lastModified.takeIf { it > 0 } ?: System.currentTimeMillis()
                conn.disconnect()
                val list = parsePkgs(String(bytes, Charsets.UTF_8))
                if (list.isEmpty()) continue
                // 写缓存
                runCatching {
                    val tmp = File(app.filesDir, "packages.json.tmp")
                    tmp.writeBytes(bytes)
                    tmp.renameTo(File(app.filesDir, "packages.json"))
                }
                return Fetched(list, ts)
            } catch (_: Throwable) {
                // 尝试下一个源
            }
        }
        return null
    }

    fun refresh(force: Boolean = true) {
        if (loading) return
        loading = true
        loadError = null
        scope.launch {
            val res = withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) { fetchPackages() }
            if (res != null) {
                applyPkgs(res.list, res.ts, cached = false)
                if (force) snack("已更新 · 共 ${fmtCount(res.list.size)} 个包")
            } else {
                if (pkgs.isEmpty()) {
                    ready = true
                    loadError = "网络不可用，且没有本地缓存"
                } else {
                    snack("刷新失败，仍显示缓存数据")
                }
            }
            loading = false
        }
    }

    private fun fetchAnnouncement() {
        scope.launch {
            val a = withContext(Dispatchers.IO) {
                runCatching {
                    val conn = (URL(BASE + "announcement.json?t=" + System.currentTimeMillis()).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 6000
                        readTimeout = 8000
                        useCaches = false
                        setRequestProperty("Cache-Control", "no-store")
                    }
                    val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    conn.disconnect()
                    val o = JSONObject(text)
                    val title = o.optString("title", "")
                    if (title.isEmpty()) null else Announcement(
                        id = o.optString("id", ""),
                        title = title,
                        date = o.optString("date", ""),
                        tag = o.optString("tag", ""),
                        body = o.optString("body", ""),
                        html = o.optString("html", ""),
                    )
                }.getOrNull()
            } ?: DEMO_ANN
            ann = a
            if (!isAnnMuted(a)) {
                delay(900)
                if (!annOpen) {
                    annMute = false
                    annOpen = true
                }
            }
        }
    }

    /** 测试 / 预览用：直接注入数据，不触发网络。 */
    fun preloadForTest(list: List<Pkg>) {
        applyPkgs(list, System.currentTimeMillis(), false)
    }

    /** 测试用：注入公告并设置是否自动打开。 */
    fun setAnnouncementForTest(a: Announcement, open: Boolean = false) {
        ann = a
        annMute = false
        annOpen = open
    }

    private fun isAnnMuted(a: Announcement): Boolean = prefs.getString("ann.muted", null) == a.key

    fun openAnn() {
        val a = ann ?: return
        annMute = isAnnMuted(a)
        annOpen = true
    }

    fun closeAnn() {
        val a = ann
        if (a != null) {
            if (annMute) prefs.edit().putString("ann.muted", a.key).apply()
            else prefs.edit().remove("ann.muted").apply()
        }
        annOpen = false
    }

    // ---------- 偏好写入 ----------
    fun toggleTheme(resolvedDark: Boolean) {
        themeMode = if (resolvedDark) "light" else "dark"
        prefs.edit().putString("theme.mode", themeMode).apply()
    }

    fun chooseAccent(id: String) {
        accent = id
        prefs.edit().putString("accent", id).apply()
    }

    fun chooseInsOpen(open: Boolean) {
        insOpen = open
        prefs.edit().putBoolean("ins.open", open).apply()
    }

    fun toggleFav(p: Pkg) {
        val next = favs.toMutableSet()
        if (!next.add(p.vid)) next.remove(p.vid) else snack("已收藏 #${p.vid}")
        favs = next
        prefs.edit().putString("favs", next.joinToString(",")).apply()
    }

    // ---------- 筛选 / 排序 ----------
    fun resetListWindow() {
        limit = 80; groupLimit = 60; perGroup = 24
    }

    fun chooseView(v: ViewMode) {
        view = v
        resetListWindow()
    }

    fun cycleView() {
        val order = listOf(ViewMode.GROUP, ViewMode.FLAT, ViewMode.GRID)
        chooseView(order[(order.indexOf(view) + 1) % order.size])
    }

    fun chooseMajor(v: String?) {
        major = when {
            v == null -> null
            major == v -> null
            else -> v
        }
        resetListWindow()
    }

    fun pickMajor(v: String?) {
        major = v
        resetListWindow()
    }

    fun toggleFavOnly() {
        favOnly = !favOnly
        newOnly = false
        resetListWindow()
    }

    fun toggleNewOnly() {
        newOnly = !newOnly
        favOnly = false
        resetListWindow()
    }

    fun toggleDev(d: String) {
        devs = if (d in devs) devs - d else devs + d
        resetListWindow()
    }

    fun toggleKAndroid(k: String) {
        kandroids = if (k in kandroids) kandroids - k else kandroids + k
        resetListWindow()
    }

    fun setKState(s: KState) {
        kstate = s
        resetListWindow()
    }

    fun resetFilters() {
        major = null; devs = emptySet(); kandroids = emptySet(); kstate = KState.ANY
        resetListWindow()
    }

    fun resetAll() {
        q = ""; major = null; devs = emptySet(); kandroids = emptySet(); kstate = KState.ANY
        favOnly = false; newOnly = false
        resetListWindow()
    }

    fun currentFilters() = Filters(
        q = q, major = major, devs = devs, kandroids = kandroids, kstate = kstate,
        favOnly = favOnly, newOnly = newOnly, favs = favs, newSince = newSince,
    )

    fun filtered(): List<Pkg> = pkgs.applyFilters(currentFilters())

    fun sortedFiltered(): List<Pkg> = filtered().sortedByKey(sort)

    fun jumpModel(p: Pkg) {
        q = p.model
        view = ViewMode.GROUP
        openGroups = setOf(p.model)
        major = null; devs = emptySet(); kandroids = emptySet(); kstate = KState.ANY
        favOnly = false; newOnly = false
        resetListWindow()
    }

    fun filterBadge(): Int =
        (if (major != null) 1 else 0) + devs.size + kandroids.size + (if (kstate != KState.ANY) 1 else 0)

    fun select(p: Pkg?) {
        sel = p
    }

    companion object {
        const val BASE = "https://lovelisy.github.io/HonorOtaFinder/"
        val SOURCES = listOf(
            BASE + "packages.json",
            "https://raw.githubusercontent.com/lovelisy/HonorOtaFinder/gh-pages/packages.json",
            "https://raw.githubusercontent.com/lovelisy/HonorOtaFinder/master/packages.json",
        )
        val DEMO_ANN = Announcement(
            id = "release-2026-12-27",
            title = "界面统一升级",
            date = "2026-12-27",
            tag = "更新",
            body = "全站界面已按 Material 3 统一重写，桌面与手机端共用同一套视觉语言：\n" +
                "• 轻卡片流列表；手机端底部悬浮快捷栏，一键筛选、排序、切视图与找包\n" +
                "• 顶部为搜索 + 一键找包，快捷版本芯片改为筛选标签\n" +
                "• 数据概览改为轻量指标卡与图表；工具栏改为筛选、排序弹层与视图分段按钮\n" +
                "• 详情面板、筛选、找包、排序、命令面板、配色与公告全部重绘\n" +
                "数据仍为每日自动扫描更新，点击任意条目可查看详情、复制直链或 curl 下载命令。",
            html = "",
        )
    }
}

fun formatTime(ts: Long): String {
    if (ts <= 0) return ""
    val sdf = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US)
    return sdf.format(java.util.Date(ts))
}
