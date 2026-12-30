package com.example

import com.example.core.mtk.DaSafetyGuard
import com.example.core.mtk.ManualHexSlaSigner
import com.example.core.mtk.XFlashCommandMap
import com.example.core.mtk.XmlV6Schema
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Prompt5ProtocolTest {

    @Test
    fun xflashDefaultsKeepOnlyVerifiedMagicAndWriteData() {
        val map = XFlashCommandMap()
        assertEquals(0xFEEEEEEF.toInt(), map.magic)
        assertEquals(0x010004, map.writeData)
        assertNull(map.sync)
        assertNull(map.readData)
        assertNull(map.writePartition)
        assertNull(map.sendEmi)
        assertNull(map.slaChallenge)
        assertTrue(map.missingCommands().contains("SYNC"))
        assertTrue(map.missingCommands().contains("DATA_TYPE_PROTOCOL_FLOW"))
    }

    @Test
    fun xflashJsonRoundTripAndLegacyCompatibility() {
        val json = """
            {
              "WRITE_DATA": "0x010004",
              "SYNC": "0x010001",
              "DATA_TYPE_PROTOCOL_FLOW": 1,
              "STORAGE_TYPES": { "UFS": "0x03" }
            }
        """.trimIndent()
        val parsed = XFlashCommandMap.fromJson(json).getOrThrow()
        assertEquals(0x010004, parsed.writeData)
        assertEquals(0x010001, parsed.sync)
        assertEquals(1, parsed.protocolFlowDataType)
        assertEquals(3, parsed.storageTypes["UFS"])
        val reParsed = XFlashCommandMap.fromJson(parsed.toJson()).getOrThrow()
        assertEquals(parsed, reParsed)
    }

    @Test
    fun xmlV6SchemaDefaultsAllCommandsUnset() {
        val schema = XmlV6Schema()
        assertEquals(0xFEEEEEEF.toInt(), schema.magic)
        assertNull(schema.dataTypeProtocol)
        assertNull(schema.dataTypeData)
        XmlV6Schema.REQUIRED_KEYS.forEach { key ->
            assertNull("Expected $key to be UNSET by default", schema.templateFor(key))
        }
        assertTrue(schema.missingCommands().contains("readPartition"))
    }

    @Test
    fun xmlV6TemplateEscapesXmlSpecialChars() {
        val rendered = XmlV6Schema.renderTemplate(
            template = "<da><part>{{partition}}</part></da>",
            params = mapOf("partition" to "boot<>&\"'")
        )
        assertEquals("<da><part>boot&lt;&gt;&amp;&quot;&apos;</part></da>", rendered)
    }

    @Test
    fun daSafetyGuardProtectsCriticalPartitions() {
        assertTrue(DaSafetyGuard.isProtected("userdata"))
        assertTrue(DaSafetyGuard.isProtected("preloader_a"))
        assertTrue(DaSafetyGuard.isProtected("NVRAM"))
        assertTrue(DaSafetyGuard.isProtected("seccfg"))
        assertFalse(DaSafetyGuard.isProtected("boot_a"))
        assertFalse(DaSafetyGuard.isProtected("vendor_boot"))
    }

    @Test
    fun manualHexSlaSignerValidatesInputStrictly() {
        val ok = ManualHexSlaSigner.parseAndValidateHex("0xDE AD:BE EF", expectedLength = 4).getOrThrow()
        assertArrayEquals(byteArrayOf(0xDE.toByte(), 0xAD.toByte(), 0xBE.toByte(), 0xEF.toByte()), ok)
        assertTrue(ManualHexSlaSigner.parseAndValidateHex("ABC").isFailure)
        assertTrue(ManualHexSlaSigner.parseAndValidateHex("ZZ00").isFailure)
        assertTrue(ManualHexSlaSigner.parseAndValidateHex("AABB", expectedLength = 4).isFailure)
        assertTrue(ManualHexSlaSigner.validateBinaryBytes(ByteArray(0)).isFailure)
    }
}
