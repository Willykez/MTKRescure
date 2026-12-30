package com.example

import com.example.core.mtk.LegacyDaCommandMap
import com.example.core.mtk.MtkErrorCatalog
import com.example.core.mtk.PartitionRiskTier
import com.example.core.mtk.PartitionTableFormat
import com.example.core.mtk.PartitionTableParser
import com.example.core.mtk.PreloaderEmiMatcher
import com.example.core.mtk.SeccfgInspector
import com.example.core.mtk.SlaKeyring
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPrivateCrtKey
import java.util.Base64
import java.util.zip.CRC32

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Prompt6ToolsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `MtkErrorCatalog pre-seeds strictly 3 verified codes and supports import and clear`() {
        val file = File(tempFolder.root, "mtk_errors.json")
        val catalog = MtkErrorCatalog(file)
        assertEquals(3, catalog.builtInCount())
        assertEquals(0, catalog.userEntryCount())
        assertTrue(catalog.describe(0x0000L).known)
        assertTrue(catalog.describe(0x1D18L).known)
        assertTrue(catalog.describe(0xC0020053L).known)

        val unknown = catalog.describe(0x00009999L)
        assertFalse(unknown.known)
        assertTrue(unknown.summaryLine.contains("LE="))
        assertTrue(unknown.summaryLine.contains("BE="))

        val json = """{"entries":[{"code":"0x9999","name":"TEST_ERR","description":"Synthetic test error"}]}"""
        assertTrue(catalog.importJson(json).isSuccess)
        assertEquals(1, catalog.userEntryCount())
        assertEquals("TEST_ERR", catalog.describe(0x9999L).name)

        catalog.clearUserEntries()
        assertEquals(0, catalog.userEntryCount())
        assertFalse(catalog.describe(0x9999L).known)
    }

    @Test
    fun `PartitionTableParser parses GPT at 512B and 4096B with CRC32 and RED locks`() {
        for (sectorSize in listOf(512, 4096)) {
            val disk = ByteArray(sectorSize * 6)
            // Protective MBR at LBA 0
            disk[446 + 4] = 0xEE.toByte()
            disk[510] = 0x55
            disk[511] = 0xAA.toByte()

            // Partition entry array at LBA 2 (2 entries x 128B)
            val entriesStart = sectorSize * 2
            val names = listOf("preloader", "boot_a", "userdata")
            names.forEachIndexed { idx, name ->
                val base = entriesStart + idx * 128
                disk[base] = 0x01 // non-zero type GUID
                val eb = ByteBuffer.wrap(disk, base, 128).slice().order(ByteOrder.LITTLE_ENDIAN)
                eb.putLong(32, 10L + idx * 100L)
                eb.putLong(40, 29L + idx * 100L)
                val nameBytes = name.toByteArray(Charsets.UTF_16LE)
                System.arraycopy(nameBytes, 0, disk, base + 56, nameBytes.size)
            }
            val arrayBytes = disk.copyOfRange(entriesStart, entriesStart + 128 * 4)
            val entriesCrc = CRC32().apply { update(arrayBytes) }.value

            // GPT header at LBA 1
            val hdr = ByteBuffer.wrap(disk, sectorSize, 92).slice().order(ByteOrder.LITTLE_ENDIAN)
            System.arraycopy("EFI PART".toByteArray(Charsets.US_ASCII), 0, disk, sectorSize, 8)
            hdr.putInt(12, 92)
            hdr.putLong(72, 2L)
            hdr.putInt(80, 4)
            hdr.putInt(84, 128)
            hdr.putInt(88, entriesCrc.toInt())
            val hdrCrc = CRC32().apply { update(disk.copyOfRange(sectorSize, sectorSize + 92)) }.value
            hdr.putInt(16, hdrCrc.toInt())

            val report = PartitionTableParser.parseBytes(disk, "disk_$sectorSize.img")
            assertEquals(PartitionTableFormat.GPT, report.format)
            assertEquals(sectorSize.toLong(), report.sectorSizeBytes)
            assertEquals(true, report.headerCrcValid)
            assertEquals(true, report.entriesCrcValid)
            assertEquals(3, report.partitions.size)
            assertEquals(PartitionRiskTier.RED, report.partitions[0].riskTier)
            assertEquals(PartitionRiskTier.YELLOW, report.partitions[1].riskTier)
            assertEquals(PartitionRiskTier.RED, report.partitions[2].riskTier)
            assertTrue(report.toCsv().contains("userdata"))
            assertTrue(report.toJson().contains("preloader"))
        }
    }

    @Test
    fun `PartitionTableParser guards against EBR chain loops`() {
        val disk = ByteArray(512 * 10)
        // MBR with extended slot pointing to LBA 2
        disk[510] = 0x55; disk[511] = 0xAA.toByte()
        disk[446 + 4] = 0x05
        ByteBuffer.wrap(disk, 446, 16).slice().order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(8, 2)
            putInt(12, 8)
        }
        // EBR at LBA 2 pointing back to itself (relNext = 0 is stop; make LBA 3 point back to LBA 2)
        val ebr2 = 512 * 2
        disk[ebr2 + 510] = 0x55; disk[ebr2 + 511] = 0xAA.toByte()
        disk[ebr2 + 446 + 4] = 0x83.toByte()
        ByteBuffer.wrap(disk, ebr2 + 446, 16).slice().order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(8, 1); putInt(12, 1)
        }
        disk[ebr2 + 446 + 16 + 4] = 0x05
        ByteBuffer.wrap(disk, ebr2 + 446 + 16, 16).slice().order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(8, 1) // extendedBase(2) + 1 = LBA 3
        }
        val ebr3 = 512 * 3
        disk[ebr3 + 510] = 0x55; disk[ebr3 + 511] = 0xAA.toByte()
        disk[ebr3 + 446 + 16 + 4] = 0x05
        ByteBuffer.wrap(disk, ebr3 + 446 + 16, 16).slice().order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(8, 0) // stop
        }
        val report = PartitionTableParser.parseBytes(disk, "ebr.img")
        assertEquals(PartitionTableFormat.MBR_EBR, report.format)
        assertTrue(report.partitions.any { it.isLogical })
    }

    @Test
    fun `SeccfgInspector reads v4 header and flags encrypted high-entropy blobs`() {
        val raw = ByteArray(128)
        ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(0x00, SeccfgInspector.SECCFG_MAGIC)
            putInt(0x04, 4)
            putInt(0x08, 128)
            putInt(0x0C, 3) // UNLOCKED
        }
        val okReport = SeccfgInspector.inspectBytes(raw, "seccfg_v4.bin")
        assertTrue(okReport.magicValid)
        assertEquals(4, okReport.version)
        assertTrue(okReport.lockStateLabel.contains("UNLOCKED"))

        val encrypted = ByteArray(256) { i -> ((i * 37 + 13) and 0xFF).takeIf { it != 0 }?.toByte() ?: 1 }
        val encReport = SeccfgInspector.inspectBytes(encrypted, "seccfg_enc.bin")
        assertFalse(encReport.magicValid)
        assertTrue(encReport.appearsEncryptedOrHwBound)
    }

    @Test
    fun `PreloaderEmiMatcher indexes folder, categorizes snippets, and ranks by HW_CODE`() {
        val dir = tempFolder.newFolder("preloaders")
        File(dir, "emi_mt6768_tiny.bin").writeBytes("MMM\u0001FILE_INFO_mt6768".toByteArray(Charsets.US_ASCII))
        File(dir, "preloader_other.bin").writeBytes(ByteArray(24 * 1024) { 0x41 })

        val matcher = PreloaderEmiMatcher(File(tempFolder.root, "preloader_index.json"))
        val countRes = matcher.indexLocalDirectory(dir)
        assertTrue(countRes.isSuccess)
        assertEquals(2, countRes.getOrNull())

        val ranked = matcher.rankMatches(hwCodeHex = "0x0707", chipFamily = "MT6768/Helio G85")
        assertEquals("emi_mt6768_tiny.bin", ranked.first().entry.fileName)
        assertEquals("EMI Snippet", ranked.first().entry.category)
        assertTrue(ranked.first().score > ranked.last().score)
    }

    @Test
    fun `LegacyDaCommandMap defaults all commands to UNSET`() {
        val map = LegacyDaCommandMap()
        assertFalse(map.isReady())
        assertEquals(8, map.missingCommands().size)
        val parsed = LegacyDaCommandMap.parseJson(LegacyDaCommandMap.templateJson())
        assertTrue(parsed.isSuccess)
        assertFalse(parsed.getOrThrow().isReady())
    }

    @Test
    fun `SlaKeyring starts empty and imports ephemeral RSA keys without leaking d`() {
        val keyring = SlaKeyring(File(tempFolder.root, "sla_keys.json"))
        assertEquals(0, keyring.count())

        val gen = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }
        val priv = gen.generateKeyPair().private as RSAPrivateCrtKey
        val pkcs8B64 = Base64.getEncoder().encodeToString(priv.encoded)

        val json = """
            {
              "keys": [
                {
                  "label": "EphemeralTest",
                  "vendorHint": "TestOEM",
                  "hwCodes": ["0x0707"],
                  "keyType": "DER_PRIVATE",
                  "pkcs8Base64": "$pkcs8B64"
                }
              ]
            }
        """.trimIndent()
        val importRes = keyring.importJson(json)
        assertTrue("Expected import success, got: ${importRes.exceptionOrNull()}", importRes.isSuccess)
        assertEquals(1, keyring.count())
        assertEquals(1, keyring.findByCode(0x0707).size)
        assertFalse(keyring.getEntries().first().slaKey.toString().contains(priv.privateExponent.toString(16)))

        keyring.clear()
        assertEquals(0, keyring.count())
    }
}
