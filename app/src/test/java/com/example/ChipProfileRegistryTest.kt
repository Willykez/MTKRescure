package com.example

import com.example.core.mtk.ChipProfileRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ChipProfileRegistryTest {

    @After
    fun tearDown() {
        ChipProfileRegistry.clearCustomProfiles()
    }

    @Test
    fun `matches built-in 0x0707 and returns generic UNKNOWN_MTK with null addresses`() {
        val mt6768 = ChipProfileRegistry.findByHwCode(0x0707)
        assertNotNull(mt6768)
        assertTrue(mt6768!!.isVerifiedBuiltIn)
        assertEquals(0x10007000L, mt6768.watchdog)
        assertEquals(0x00201000L, mt6768.daPayloadAddr)

        val unknown = ChipProfileRegistry.resolveOrGeneric(0x0989)
        assertTrue(unknown.isGenericUnknown)
        assertTrue(unknown.name.contains("0x0989", ignoreCase = true))
        assertNull(unknown.watchdog)
        assertNull(unknown.uart)
        assertNull(unknown.bromPayloadAddr)
        assertNull(unknown.daPayloadAddr)
        assertNull(unknown.plPayloadAddr)
        assertNull(unknown.var1)
    }

    @Test
    fun `imports valid JSON shapes safely without inventing missing registers`() {
        val keyedJson = """
            {
              "0x0816": {
                "name": "MT6877",
                "family": "Dimensity 900",
                "watchdog": "0x10007000"
              }
            }
        """.trimIndent()
        val importRes = ChipProfileRegistry.importFromJson(keyedJson)
        assertTrue(importRes.isSuccess)
        assertEquals(1, importRes.getOrNull())

        val loaded = ChipProfileRegistry.findByHwCode(0x0816)
        assertNotNull(loaded)
        assertTrue(loaded!!.isCustomImported)
        assertEquals("MT6877", loaded.name)
        assertEquals(0x10007000L, loaded.watchdog)
        assertNull(loaded.uart)
        assertNull(loaded.daPayloadAddr)

        val exported = ChipProfileRegistry.exportToJson(includeBuiltIn = true)
        assertFalse(exported.contains("\"uart\": null"))
        assertTrue(exported.contains("0x0816"))
        assertTrue(exported.contains("0x0707"))
    }

    @Test
    fun `rejects malformed or invalid JSON gracefully`() {
        assertTrue(ChipProfileRegistry.parseProfilesJson("").isFailure)
        assertTrue(ChipProfileRegistry.parseProfilesJson("{not valid json").isFailure)
        assertTrue(ChipProfileRegistry.parseProfilesJson("""[{"name":"MissingHwCode"}]""").isFailure)
        assertTrue(ChipProfileRegistry.parseProfilesJson("""{"0x1FFFF":{"name":"Overflow"}}""").isFailure)
    }
}
