package github.lovelisy.honorotafinder

import github.lovelisy.honorotafinder.data.DeviceInfo
import github.lovelisy.honorotafinder.data.FindIndex
import github.lovelisy.honorotafinder.data.FindKit
import github.lovelisy.honorotafinder.data.Filters
import github.lovelisy.honorotafinder.data.KState
import github.lovelisy.honorotafinder.data.Pkg
import github.lovelisy.honorotafinder.data.PkgParser
import github.lovelisy.honorotafinder.data.SortKey
import github.lovelisy.honorotafinder.data.ViewMode
import github.lovelisy.honorotafinder.data.applyFilters
import github.lovelisy.honorotafinder.data.exportCsv
import github.lovelisy.honorotafinder.data.groupSorted
import github.lovelisy.honorotafinder.data.sortedByKey
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

class ModelsTest {

    companion object {
        private lateinit var pkgs: List<Pkg>
        private lateinit var index: FindIndex

        @JvmStatic
        @BeforeClass
        fun load() {
            val text = ModelsTest::class.java.classLoader!!.getResourceAsStream("packages.json")!!
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            val arr = JSONArray(text)
            val list = ArrayList<Pkg>(arr.length())
            for (i in 0 until arr.length()) list.add(PkgParser.normalize(arr.getJSONObject(i)))
            list.sortWith { a, b ->
                val d = PkgParser.cmpVer(b.vk, a.vk)
                if (d != 0) d else b.vid - a.vid
            }
            pkgs = list
            index = FindIndex(list)
        }
    }

    @Test
    fun parsesRealDataset() {
        assertEquals(11367, pkgs.size)
        assertEquals(983710, pkgs.maxOf { it.vid })
        // 与网页统计一致：MagicOS 大版本分布
        val expected = mapOf("6" to 421, "7" to 1104, "8" to 3702, "9" to 2750, "10" to 2474, "11" to 916)
        val actual = pkgs.mapNotNull { it.major.toIntOrNull() }.filter { it in 5..20 }
            .groupingBy { it.toString() }.eachCount()
        assertEquals(expected, actual)
        // 内核全部已解析
        assertEquals(pkgs.size, pkgs.count { it.kernel.isNotEmpty() })
        assertEquals(0, pkgs.count { it.dev.isEmpty() })
        // 版本数（去重）
        assertEquals(2676, pkgs.map { it.model }.toSet().size)
    }

    @Test
    fun normalizesKernelAndAndroid() {
        val p = pkgs.first { it.version == "11.0.0.127" && it.dev == "HEY4-LGRP8-OVS" }
        assertEquals(983710, p.vid)
        assertEquals("5.15.194-android13-8-00038-g853eb7b6b965-ab15936612", p.kernel)
        assertEquals("17", p.osAndroid)
        assertEquals("13", p.kandroid)
        assertEquals("11", p.major)
        assertEquals("update_full_base.zip", p.spath)
        assertTrue(p.url.startsWith("https://update-mobile.hihonorcdn.com/TDS/data/bl/files/v983710/"))
        assertTrue(p.kernelBuilt.contains("build-user@build-host"))
        assertTrue(p.kernelBuilt.contains("#1"))
        assertTrue(p.kernelBuilt.contains("Fri Jul 24 14:10:46 UTC 2026"))
        // 搜索索引包含机型 / 内核 Android / 系统 Android
        assertTrue(p.idx.contains("hey4-lgrp8-ovs"))
        assertTrue(p.idx.contains("android17"))
        assertTrue(p.idx.contains("kernel android13"))
    }

    @Test
    fun osAndroidTable() {
        assertEquals("11", PkgParser.osAndroid("4.0.0.1"))
        assertEquals("11", PkgParser.osAndroid("5.0.0.1"))
        assertEquals("12", PkgParser.osAndroid("6.0.0.1"))
        assertEquals("13", PkgParser.osAndroid("7.0.0.1"))
        assertEquals("14", PkgParser.osAndroid("8.0.0.1"))
        assertEquals("15", PkgParser.osAndroid("9.0.0.1"))
        assertEquals("16", PkgParser.osAndroid("10.0.0.1"))
        assertEquals("17", PkgParser.osAndroid("11.0.0.1"))
        assertEquals("18", PkgParser.osAndroid("12.0.0.1"))
        assertEquals("", PkgParser.osAndroid("abc"))
    }

    @Test
    fun verKeyRanking() {
        // log 版本 < 普通版本 < sp 版本
        assertTrue(PkgParser.cmpVer(PkgParser.verKey("9.0.0.100log"), PkgParser.verKey("9.0.0.100")) < 0)
        assertTrue(PkgParser.cmpVer(PkgParser.verKey("9.0.0.100"), PkgParser.verKey("9.0.0.100(SP2)")) < 0)
        assertTrue(PkgParser.cmpVer(PkgParser.verKey("9.0.0.100"), PkgParser.verKey("9.0.0.120")) < 0)
        assertTrue(PkgParser.cmpVer(PkgParser.verKey("10.0.0.1"), PkgParser.verKey("9.0.0.999")) > 0)
        assertTrue(PkgParser.cmpVer(PkgParser.verKey("8.0.0.1(SP1)"), PkgParser.verKey("8.0.0.1(SP2)")) < 0)
    }

    @Test
    fun filtersAndSorts() {
        val p = pkgs.first { it.version == "11.0.0.127" }
        // 搜索：机型
        val byDev = pkgs.applyFilters(Filters(q = "HEY4-LGRP8-OVS"))
        assertTrue(byDev.isNotEmpty() && byDev.all { it.idx.contains("hey4-lgrp8-ovs") })
        // 搜索：versionID
        assertEquals(1, pkgs.applyFilters(Filters(q = "983710")).count { it.vid == 983710 })
        // 大版本
        val m11 = pkgs.applyFilters(Filters(major = "11"))
        assertEquals(916, m11.size)
        // 内核状态
        assertEquals(0, pkgs.applyFilters(Filters(kstate = KState.MISSING)).size)
        assertEquals(11367, pkgs.applyFilters(Filters(kstate = KState.HAS)).size)
        // 收藏 / 新增
        assertEquals(1, pkgs.applyFilters(Filters(favOnly = true, favs = setOf(p.vid))).size)
        val newer = pkgs.applyFilters(Filters(newOnly = true, newSince = p.vid - 5))
        assertTrue(newer.isNotEmpty() && newer.all { it.vid > p.vid - 5 })
        // 排序
        val desc = pkgs.sortedByKey(SortKey.VERSION_DESC)
        assertEquals(pkgs.size, desc.size)
        for (i in 1 until desc.size) {
            assertTrue(PkgParser.cmpVer(desc[i - 1].vk, desc[i].vk) >= 0)
        }
        val asc = pkgs.sortedByKey(SortKey.VID_ASC)
        assertEquals(pkgs.minOf { it.vid }, asc.first().vid)
        val bySize = pkgs.applyFilters(Filters()).sortedByKey(SortKey.SIZE_DESC)
        assertEquals(11367, bySize.size)
    }

    @Test
    fun findMatchPrefersExactSystemVersion() {
        // 用户填 8.0.0.218 时，同内核下必须选中 8.0.0.218，而不是同前缀的 8.0.0.620(log)
        val rel = "5.10.252-android12-9-g839eb53a56c3"
        val m = FindKit.match(pkgs, index, rel, "ALT", "8.0.0.218")
        assertNotNull(m)
        assertEquals("8.0.0.218", m!!.pkg.version)
        assertEquals(921188, m.pkg.vid)
        assertTrue(m.chkV4)
        assertTrue(m.exact)
        assertTrue(!m.isLog)
        assertEquals("https://update-mobile.hihonorcdn.com/TDS/data/bl/files/v921188/f1/full/update_full_base.zip", m.pkg.url)

        // 同版本存在普通版与 (log) 版时，未指定 log 优先普通版
        val m2 = FindKit.match(pkgs, index, rel, "ALT", "8.0.0.620")
        assertEquals("8.0.0.620", m2!!.pkg.version)
        assertEquals(922021, m2.pkg.vid)
        assertTrue(!m2.isLog)

        // 明确输入带 (log) 的版本时按输入选中 log 版
        val m4 = FindKit.match(pkgs, index, rel, "ALT", "8.0.0.620(log)")
        assertEquals(929208, m4!!.pkg.vid)
        assertTrue(m4.isLog && m4.wantLog && m4.exact)

        // 不存在的版本：兜底非 log 版并标记完整版本未命中（界面会给出提示）
        val m3 = FindKit.match(pkgs, index, rel, "ALT", "8.0.0.999")
        assertNotNull(m3)
        assertTrue(!m3!!.chkV4)
        assertTrue(!m3.isLog)
        assertTrue(m3.score < m.score)
    }

    @Test
    fun findIndexAndMatch() {
        assertTrue(index.rels.isNotEmpty())
        assertTrue(index.modelCodes.isNotEmpty())
        // 模型代码按数量降序
        assertEquals(index.modelCodes.map { it.count }.sortedDescending(), index.modelCodes.map { it.count })

        val sample = pkgs.first { it.version == "11.0.0.127" }
        val rel = sample.kernel
        val list = index.byRel[rel]
        assertNotNull(list)
        val m = FindKit.match(pkgs, index, rel, sample.dev, "")
        assertNotNull(m)
        assertTrue(m!!.chkModel)
        assertEquals(sample.dev.split("-")[0], m.pkg.dev.split("-")[0])
        assertEquals(100, m.score)

        // 完整 banner 输入（含 Linux version 前缀）也能解析出 release
        assertEquals(rel, FindKit.relOf("Linux version $rel (builder) #1 SMP PREEMPT"))

        // 机型代码不存在 -> 兜底同内核最新包，score 0
        val fallback = FindKit.match(pkgs, index, rel, "ZZZZ", "")
        assertNotNull(fallback)
        assertEquals(list!!.maxOf { it.vid }, fallback!!.pkg.vid)
        assertTrue(!fallback.chkModel)

        // SP 与版本号打分
        val spSample = pkgs.firstOrNull { it.version.contains("SP") }
        if (spSample != null) {
            val sp = FindKit.spOf(spSample.version)
            val m2 = FindKit.match(pkgs, index, spSample.kernel, "", spSample.version)
            assertNotNull(m2)
            assertTrue(m2!!.sp == sp)
        }

        // 不存在的内核
        assertNull(FindKit.match(pkgs, index, "9.9.9-android99-none", "", ""))
        val (near, sameBase) = FindKit.nearOf(index.rels, "5.15.999-android13-none")
        assertTrue(near.isNotEmpty() && near.size <= 3)
        assertTrue(sameBase)
        // 相近列表按长度排序（更短更接近）
        assertEquals(near.sortedBy { it.length }, near)
    }

    @Test
    fun csvExport() {
        val rows = pkgs.take(2)
        val csv = exportCsv(rows)
        assertTrue(csv.startsWith("\uFEFFversion_id,model,version,kernel,url"))
        assertTrue(csv.contains("\r\n"))
        assertEquals(3, csv.trim().split("\r\n").size)
        // 引号转义
        assertTrue(csv.contains("\"${rows[0].url}\""))
    }

    @Test
    fun groupOrderFollowsSortKey() {
        val asc = pkgs.groupSorted(SortKey.VID_ASC)
        // 分组数 = 去重机型数，且第一组就是全表 versionID 最小包所在机型
        assertEquals(pkgs.map { it.model }.distinct().size, asc.size)
        assertEquals(pkgs.sortedByKey(SortKey.VID_ASC).first().model, asc.first().first)
        // 组内顺序同样跟随排序键
        for ((_, arr) in asc) {
            assertEquals(arr.sortedByKey(SortKey.VID_ASC).map { it.vid }, arr.map { it.vid })
        }
        // 换成版本倒序，第一组变成最新版本所在机型（旧实现分组顺序恒定，这里会失败）
        val desc = pkgs.groupSorted(SortKey.VERSION_DESC)
        assertEquals(pkgs.sortedByKey(SortKey.VERSION_DESC).first().model, desc.first().first)
        assertTrue(asc.first().first != desc.first().first)
        // 大小倒序：第一组应是包含最大包的机型
        val maxPkg = pkgs.maxByOrNull { it.size }!!
        assertEquals(maxPkg.model, pkgs.groupSorted(SortKey.SIZE_DESC).first().first)
    }

    @Test
    fun deviceKernelReleaseSources() {
        val rel = "6.6.139-android15-8-ga812a1946391-4k"
        // 优先 /proc/sys/kernel/osrelease，末尾换行会被去掉
        assertEquals(rel, DeviceInfo.kernelRelease({ p -> if (p == "/proc/sys/kernel/osrelease") "$rel\n" else null }, "5.15.104-perf+"))
        // 取不到文件时回落 os.version
        assertEquals("5.15.104-perf+", DeviceInfo.kernelRelease({ null }, "5.15.104-perf+"))
        // 再回落 /proc/version，剥掉 Linux version 前缀与构建信息
        assertEquals("4.19.157-perf+", DeviceInfo.kernelRelease({ p -> if (p == "/proc/version") "Linux version 4.19.157-perf+ (buildd@host) #1 SMP PREEMPT" else null }, " "))
        // 全部不可用时返回空串，由界面提示手动填写
        assertEquals("", DeviceInfo.kernelRelease({ "Linux version " }, null))
        assertEquals("", DeviceInfo.kernelRelease({ "" }, ""))
        // 带非法字符的异常值不当作内核版本
        assertEquals("", DeviceInfo.kernelRelease({ "bad;kernel!" }, null))
    }
}
