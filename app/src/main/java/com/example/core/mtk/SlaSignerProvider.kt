package com.example.core.mtk

import java.util.Locale

enum class SlaChallengeStage(val label: String) {
    BROM_SLA("BROM SLA"),
    DA_SLA_V5("DA SLA (V5 XFlash)"),
    DA_SLA_V6("DA SLA (V6 XML)")
}

data class SlaChallengeContext(
    val stage: SlaChallengeStage,
    val hwCodeHex: String,
    val meIdHex: String,
    val socIdHex: String,
    val challengeBytes: ByteArray,
    val expectedResponseLength: Int? = null
) {
    val challengeHex: String
        get() = challengeBytes.joinToString("") { "%02X".format(it) }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SlaChallengeContext) return false
        return stage == other.stage &&
            hwCodeHex == other.hwCodeHex &&
            meIdHex == other.meIdHex &&
            socIdHex == other.socIdHex &&
            challengeBytes.contentEquals(other.challengeBytes) &&
            expectedResponseLength == other.expectedResponseLength
    }

    override fun hashCode(): Int {
        var result = stage.hashCode()
        result = 31 * result + hwCodeHex.hashCode()
        result = 31 * result + meIdHex.hashCode()
        result = 31 * result + socIdHex.hashCode()
        result = 31 * result + challengeBytes.contentHashCode()
        result = 31 * result + (expectedResponseLength ?: 0)
        return result
    }
}

/**
 * Authorized pluggable SLA challenge-response interface.
 * Returning `null` indicates the user cancelled the challenge prompt and MUST be
 * mapped to `MtkError.UserCancelled("SLA_CHALLENGE")`.
 */
interface SlaSignerProvider {
    val providerName: String
    suspend fun signChallenge(context: SlaChallengeContext): ByteArray?
}

/**
 * Offline manual hex/file SLA signer validation helpers.
 */
object ManualHexSlaSigner {
    fun parseAndValidateHex(
        rawInput: String,
        expectedLength: Int? = null
    ): Result<ByteArray> {
        val cleaned = rawInput
            .replace("0x", "", ignoreCase = true)
            .replace(" ", "")
            .replace("\n", "")
            .replace("\r", "")
            .replace("\t", "")
            .replace(":", "")
            .trim()
            .uppercase(Locale.US)

        if (cleaned.isEmpty()) {
            return Result.failure(IllegalArgumentException("Signed SLA hex response is empty."))
        }
        if (cleaned.length % 2 != 0) {
            return Result.failure(IllegalArgumentException("Hex string must have an even number of characters (got ${cleaned.length})."))
        }
        if (!cleaned.all { it in '0'..'9' || it in 'A'..'F' }) {
            return Result.failure(IllegalArgumentException("Hex string contains invalid non-hexadecimal characters."))
        }
        val bytes = ByteArray(cleaned.length / 2) { i ->
            cleaned.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        if (expectedLength != null && expectedLength > 0 && bytes.size != expectedLength) {
            return Result.failure(
                IllegalArgumentException("Expected $expectedLength signed bytes, but decoded ${bytes.size} bytes.")
            )
        }
        return Result.success(bytes)
    }

    fun validateBinaryBytes(
        bytes: ByteArray,
        expectedLength: Int? = null
    ): Result<ByteArray> {
        if (bytes.isEmpty()) {
            return Result.failure(IllegalArgumentException("Selected signed response file is empty."))
        }
        if (bytes.size > 64 * 1024) {
            return Result.failure(IllegalArgumentException("Signed response file exceeds safe 64 KiB cap."))
        }
        if (expectedLength != null && expectedLength > 0 && bytes.size != expectedLength) {
            return Result.failure(
                IllegalArgumentException("Expected $expectedLength signed bytes, but file contains ${bytes.size} bytes.")
            )
        }
        return Result.success(bytes)
    }
}
