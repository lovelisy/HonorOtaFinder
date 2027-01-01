package github.lovelisy.honorotafinder

import github.lovelisy.honorotafinder.data.ProbeState
import github.lovelisy.honorotafinder.data.UpdateInfo
import github.lovelisy.honorotafinder.data.UpdatePhase
import github.lovelisy.honorotafinder.data.UpdateSources
import github.lovelisy.honorotafinder.data.UpdateState
import github.lovelisy.honorotafinder.data.UpdateUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 更新检测的纯函数：版本比较、GitHub Release 解析、镜像地址、说明清理、哈希与状态判定。 */
class UpdaterTest {

    private val releaseJson = """
        {
          "tag_name": "v2.9.0",
          "html_url": "https://github.com/lovelisy/HonorOtaFinder/releases/tag/v2.9.0",
          "body": "## 功能\n- 新增强制更新\n- 镜像测速加速下载\n\n**安装**：下载 APK",
          "assets": [
            {"name": "notes.txt", "browser_download_url": "https://example.com/notes.txt", "size": 12},
            {
              "name": "HonorOtaFinder-2.9.0.apk",
              "browser_download_url": "https://github.com/lovelisy/HonorOtaFinder/releases/download/v2.9.0/HonorOtaFinder-2.9.0.apk",
              "size": 2000000,
              "digest": "sha256:AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
            }
          ]
        }
    """.trimIndent()

    @Test
    fun comparesVersions() {
        assertTrue(UpdateUtil.compareVersions("2.9.0", "2.8.6") > 0)
        assertTrue(UpdateUtil.compareVersions("v2.10.0", "2.9.9") > 0)
        assertTrue(UpdateUtil.compareVersions("2.8.6", "2.9.0") < 0)
        assertEquals(0, UpdateUtil.compareVersions("2.9", "2.9.0"))
        assertEquals(0, UpdateUtil.compareVersions("v2.9.0", "2.9.0"))
        assertFalse(UpdateUtil.isNewer("2.9.0", "2.9.0"))
        assertTrue(UpdateUtil.isNewer("3.0.0", "2.9.0"))
        assertFalse(UpdateUtil.isNewer("2.8.6", "2.9.0"))
    }

    @Test
    fun parsesGithubReleaseJson() {
        val info = UpdateUtil.parseReleaseJson(releaseJson)
        assertNotNull(info)
        assertEquals("v2.9.0", info!!.tag)
        assertEquals("2.9.0", info.version)
        assertEquals("HonorOtaFinder-2.9.0.apk", info.apkName)
        assertEquals(2000000L, info.apkSize)
        assertEquals("https://github.com/lovelisy/HonorOtaFinder/releases/download/v2.9.0/HonorOtaFinder-2.9.0.apk", info.apkUrl)
        // digest 去掉 sha256: 前缀并转小写
        assertEquals("a".repeat(64), info.apkSha256)
        assertTrue(info.notes.contains("新增强制更新"))
        assertEquals("https://github.com/lovelisy/HonorOtaFinder/releases/tag/v2.9.0", info.releaseUrl)
    }

    @Test
    fun rejectsInvalidOrApklessReleaseJson() {
        assertNull(UpdateUtil.parseReleaseJson("not json"))
        assertNull(UpdateUtil.parseReleaseJson("""{"tag_name":"v3.0.0","assets":[]}"""))
        assertNull(UpdateUtil.parseReleaseJson("""{"assets":[]}"""))
        assertNull(UpdateUtil.parseReleaseJson("""{"tag_name":"v3.0.0"}"""))
        // digest 缺失或非法时不带校验值，但版本信息仍可用
        val info = UpdateUtil.parseReleaseJson(
            """{"tag_name":"v3.0.0","assets":[{"name":"app.apk","browser_download_url":"https://x/app.apk","size":10}]}"""
        )
        assertNotNull(info)
        assertEquals("", info!!.apkSha256)
        assertEquals(10L, info.apkSize)
    }

    @Test
    fun buildsMirrorProbesForAllSources() {
        val original = "https://github.com/lovelisy/HonorOtaFinder/releases/download/v2.9.0/app.apk"
        val probes = UpdateSources.mirrorProbes(original)
        assertEquals(UpdateSources.MIRRORS.size, probes.size)
        val byId = probes.associateBy { it.id }
        // GitHub 直连原样
        assertEquals(original, byId["github"]?.url)
        // 传统代理：原链接拼在前缀后面
        assertEquals(UpdateSources.GH_PROXY + original, byId["ghproxy"]?.url)
        assertEquals("https://gh-proxy.com/$original", byId["ghproxy"]?.url)
        assertEquals("https://ghfast.top/$original", byId["ghfast"]?.url)
        assertEquals("https://ghproxy.net/$original", byId["ghproxy-net"]?.url)
        assertEquals("https://github.moeyy.xyz/$original", byId["moeyy"]?.url)
        // xuc（Xget）：替换域名并加 /gh/ 平台前缀
        assertEquals(
            "https://xget.xi-xu.me/gh/lovelisy/HonorOtaFinder/releases/download/v2.9.0/app.apk",
            byId["xuc"]?.url,
        )
        // 非 GitHub 链接不被 Xget 改写，API 仍走直连
        assertEquals(
            UpdateSources.REPO_API,
            UpdateSources.mirrorById("xuc")!!.accelerate(UpdateSources.REPO_API),
        )
        assertEquals(
            UpdateSources.GH_PROXY + UpdateSources.REPO_API,
            UpdateSources.mirrorById("ghproxy")!!.accelerate(UpdateSources.REPO_API),
        )
        // API 候选：直连 + 镜像
        assertEquals(2, UpdateSources.API_CANDIDATES.size)
        assertTrue(UpdateSources.API_CANDIDATES[0].startsWith("https://api.github.com/"))
        assertTrue(UpdateSources.API_CANDIDATES[1].startsWith(UpdateSources.GH_PROXY))
        // 镜像选择：默认自动（auto 映射为 null），固定镜像按 id 查找
        assertNull(UpdateSources.mirrorById(UpdateSources.MIRROR_AUTO))
        assertNull(UpdateSources.mirrorById(null))
        assertNull(UpdateSources.mirrorById("not-exist"))
        assertEquals("gh-proxy 镜像", UpdateSources.mirrorById("ghproxy")?.label)
        assertEquals("xuc 镜像（Xget）", UpdateSources.mirrorById("xuc")?.label)
        assertEquals("自动", UpdateSources.mirrorLabel(UpdateSources.MIRROR_AUTO))
        assertEquals("ghfast 镜像", UpdateSources.mirrorLabel("ghfast"))
        assertEquals("自动", UpdateSources.mirrorLabel("not-exist"))
    }

    @Test
    fun cleansMarkdownNotesForMobile() {
        val raw = "## 功能\n- 新增**强制更新**\n- 修复 `bug`\n\n[链接](https://example.com)\n\n\n\n### 安装"
        val out = UpdateUtil.cleanNotes(raw)
        assertTrue(out.contains("▸ 功能"))
        assertTrue(out.contains("• 新增强制更新"))
        assertTrue(out.contains("• 修复 bug"))
        assertTrue(out.contains("链接"))
        assertFalse(out.contains("**"))
        assertFalse(out.contains("`"))
        assertFalse(out.contains("https://example.com"))
        assertFalse(out.contains("\n\n\n"))
        assertEquals("", UpdateUtil.cleanNotes("   "))
    }

    @Test
    fun noteEntriesKeepTopLevelBulletsAndSkipMetaSections() {
        val raw = "## 修复与优化\n- 第一条 **加粗** 改动\n  - 缩进子项\n- 第二条 `code` 改动\n\n## 验证\n- 单元测试 100 项通过\n\n## 校验\n- 签名证书 SHA-256：abc\n"
        val entries = UpdateUtil.noteEntries(raw)
        assertEquals(listOf("第一条 加粗 改动", "第二条 code 改动"), entries)
        assertTrue(UpdateUtil.noteEntries("").isEmpty())
        assertEquals(listOf("纯文本行"), UpdateUtil.noteEntries("纯文本行"))
    }

    @Test
    fun mirrorStatusTranslatesErrors() {
        fun probe(error: String?) = github.lovelisy.honorotafinder.data.MirrorProbe(
            "x", "X 镜像", "u", state = ProbeState.FAILED, error = error,
        )
        assertEquals("超时", github.lovelisy.honorotafinder.ui.mirrorStatus(probe("timeout")))
        assertEquals("解析失败", github.lovelisy.honorotafinder.ui.mirrorStatus(probe("Unable to resolve host")))
        assertEquals("连接失败", github.lovelisy.honorotafinder.ui.mirrorStatus(probe("failed to connect")))
        assertEquals("HTTP 502", github.lovelisy.honorotafinder.ui.mirrorStatus(probe("HTTP 502")))
        assertEquals("不可用", github.lovelisy.honorotafinder.ui.mirrorStatus(probe(null)))
    }

    @Test
    fun formatsSpeedAndBytes() {
        assertEquals("—", UpdateUtil.fmtSpeed(0))
        assertEquals("512 B/s", UpdateUtil.fmtSpeed(512))
        assertEquals("2 KB/s", UpdateUtil.fmtSpeed(2048))
        assertEquals("3.0 MB/s", UpdateUtil.fmtSpeed(3 * 1024 * 1024))
        assertEquals("0 B", UpdateUtil.fmtBytes(0))
        assertEquals("2.0 KB", UpdateUtil.fmtBytes(2048))
        assertEquals("1.64 MB", UpdateUtil.fmtBytes(1_718_081))
    }

    @Test
    fun hashesSha256BytesAndFile() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", UpdateUtil.sha256Hex("abc".toByteArray()))
        val f = java.io.File.createTempFile("upd-sha", ".bin")
        try {
            f.writeText("abc")
            assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", UpdateUtil.sha256Hex(f))
        } finally {
            f.delete()
        }
    }

    @Test
    fun mandatoryOnlyWhenUpdateAvailable() {
        val info = UpdateInfo(
            tag = "v2.9.0", version = "2.9.0", notes = "x",
            apkUrl = "https://x/app.apk", apkName = "app.apk", apkSize = 1,
        )
        assertFalse(UpdateState().mandatory)
        assertFalse(UpdateState(phase = UpdatePhase.CHECKING).mandatory)
        assertFalse(UpdateState(phase = UpdatePhase.UP_TO_DATE).mandatory)
        assertFalse(UpdateState(phase = UpdatePhase.FAILED).mandatory)
        // 检测到新版但测速未完成：等待所有加速节点测完，暂不显示强制更新弹窗
        val waiting = UpdateState(phase = UpdatePhase.AVAILABLE, info = info)
        assertFalse(waiting.mandatory)
        assertTrue(waiting.waitingProbes)
        // 测速完成（或已进入下载/就绪/失败）后必须显示不可取消的强制更新弹窗
        val probed = waiting.copy(probesDone = true)
        assertTrue(probed.mandatory)
        assertFalse(probed.waitingProbes)
        for (phase in listOf(UpdatePhase.PROBING, UpdatePhase.DOWNLOADING, UpdatePhase.READY, UpdatePhase.FAILED)) {
            assertTrue("phase=$phase 有新版时应强制更新", UpdateState(phase = phase, info = info).mandatory)
        }
        val st = UpdateState(
            phase = UpdatePhase.DOWNLOADING, info = info, chosenId = "ghproxy",
            probes = listOf(
                github.lovelisy.honorotafinder.data.MirrorProbe("github", "GitHub 直连", "u1", speed = 1, state = ProbeState.OK),
                github.lovelisy.honorotafinder.data.MirrorProbe("ghproxy", "gh-proxy 镜像", "u2", speed = 2, state = ProbeState.OK),
            ),
        )
        assertEquals("gh-proxy 镜像", st.chosen?.label)
    }
}
