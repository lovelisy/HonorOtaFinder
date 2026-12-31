package github.lovelisy.honorotafinder

import github.lovelisy.honorotafinder.data.ZipNaming
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** ZIP 命名规则：机型-内核版本前缀、旧命名回退与目录识别。 */
class ZipNamingTest {

    private val kernel = "Linux version 6.12.38-android16-6-gabcdef123 (build-user@build-host) clang version 14.0.7 #1 SMP PREEMPT"

    @Test
    fun shortensKernelToMainVersionAndAndroid() {
        assertEquals("6.12.38-android16", ZipNaming.kernelShort(kernel))
        assertEquals("5.15.194-android13", ZipNaming.kernelShort("5.15.194-android13-8-00038-g853eb7b6b965-ab15936612"))
        assertEquals("5.15.194", ZipNaming.kernelShort("5.15.194"))
        assertEquals("6.12", ZipNaming.kernelShort("6.12"))
        assertEquals("", ZipNaming.kernelShort(""))
        assertEquals("", ZipNaming.kernelShort("garbage"))
    }

    @Test
    fun prefixNeedsBothModelAndKernel() {
        assertEquals("LGN-AN00-6.12.38-android16", ZipNaming.prefix("LGN-AN00", kernel))
        assertEquals("HEY4-LGRP8-OVS-5.15.194-android13", ZipNaming.prefix("HEY4-LGRP8-OVS", "Linux version 5.15.194-android13-8-00038-g853eb"))
        // 缺任一项回退旧命名，不生成半截前缀
        assertEquals("", ZipNaming.prefix("", kernel))
        assertEquals("", ZipNaming.prefix("LGN-AN00", ""))
        assertEquals("", ZipNaming.prefix("LGN-AN00", "garbage"))
    }

    @Test
    fun partitionZipNames() {
        assertEquals(
            "LGN-AN00-6.12.38-android16_boot-vendor.zip",
            ZipNaming.partitionZipName("LGN-AN00", kernel, "11.0.0.127", listOf("boot", "vendor")),
        )
        assertEquals(
            "LGN-AN00-6.12.38-android16_boot.zip",
            ZipNaming.partitionZipName("LGN-AN00", kernel, "11.0.0.127", listOf("boot")),
        )
        // 未知机型内核回退旧命名
        assertEquals("11.0.0.127_boot.zip", ZipNaming.partitionZipName("", "", "11.0.0.127", listOf("boot")))
        // 分区名过长时退化
        val many = listOf("system", "system_ext", "vendor", "product", " odm", "vendor_dlkm", "system_dlkm", "boot")
        assertEquals("11.0.0.127_8_partitions.zip", ZipNaming.partitionZipName("", "", "11.0.0.127", many))
    }

    @Test
    fun packageZipNames() {
        assertEquals(
            "LGN-AN00-6.12.38-android16_11.0.0.127_983710.zip",
            ZipNaming.packageZipName("LGN-AN00", kernel, "11.0.0.127", 983710),
        )
        assertEquals("11.0.0.127_983710.zip", ZipNaming.packageZipName("", "", "11.0.0.127", 983710))
    }

    @Test
    fun recognizesPrefixedZipsOnly() {
        assertTrue(ZipNaming.isPrefixedZip("LGN-AN00-6.12.38-android16_boot-vendor.zip"))
        assertTrue(ZipNaming.isPrefixedZip("HEY4-LGRP8-OVS-5.15.194-android13_11.0.0.127_983710.zip"))
        assertFalse(ZipNaming.isPrefixedZip("someone_else.zip"))
        assertFalse(ZipNaming.isPrefixedZip("other_thing.zip"))
        assertFalse(ZipNaming.isPrefixedZip("11.0.0.127_boot.zip"))
    }

    @Test
    fun sanitizesUnsafeCharacters() {
        assertEquals("LGN_AN00-6.12.38-android16", ZipNaming.prefix("LGN AN00/", kernel))
        assertEquals("AB-CD", ZipNaming.clean(" AB-CD "))
    }

    @Test
    fun splitNameIntoSegments() {
        // 分区包：机型（含连字符）/ 内核简写 / 分区列表
        assertEquals(
            ZipNaming.NameParts("WKL-LGRP1-ENT", "6.18.21-android17", "xbl-boot.zip"),
            ZipNaming.splitName("WKL-LGRP1-ENT-6.18.21-android17_xbl-boot.zip"),
        )
        // 整包：尾段为版本与 vid
        assertEquals(
            ZipNaming.NameParts("LGN-AN00", "6.12.38-android16", "11.0.0.127_983710.zip"),
            ZipNaming.splitName("LGN-AN00-6.12.38-android16_11.0.0.127_983710.zip"),
        )
        // 内核无 -android 段
        assertEquals(
            ZipNaming.NameParts("HEY4-LGRP8-OVS", "5.15.194", "boot.zip"),
            ZipNaming.splitName("HEY4-LGRP8-OVS-5.15.194_boot.zip"),
        )
        // 旧命名不拆分，保持整串显示
        assertEquals(null, ZipNaming.splitName("11.0.0.127_xbl-boot.zip"))
        assertEquals(null, ZipNaming.splitName("10.0.0.150_940120.zip"))
        assertEquals(null, ZipNaming.splitName("boot.zip"))
    }
}
