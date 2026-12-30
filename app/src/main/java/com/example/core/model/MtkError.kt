package com.example.core.model

enum class AttemptStatus(val label: String) {
    OK("OK"),
    CANCELLED("CANCELLED"),
    BLOCKED_AUTH("BLOCKED / AUTH"),
    ERROR("ERROR")
}

/**
 * Strict sealed error model separating every real hardware, authorization, USB,
 * Fastboot, and user-cancellation failure cause.
 *
 * Hard invariant: UserCancelled and CancellationException must NEVER be rewritten
 * into NoSignerAvailable, AuthRejected, or UsbIoError.
 */
sealed class MtkError(
    val code: String,
    val title: String,
    val detail: String,
    val nextStep: String,
    val stage: String,
    val status: AttemptStatus
) {
    data class UserCancelled(
        val atStage: String,
        val reason: String = "Operation cancelled by user"
    ) : MtkError(
        code = "USER_CANCELLED",
        title = "Cancelled by User",
        detail = reason,
        nextStep = "No hardware state was modified after abort. Tap Connect or retry when ready.",
        stage = atStage,
        status = AttemptStatus.CANCELLED
    )

    data class MissingDaFile(
        val reason: String = "No external MediaTek Download Agent (.bin) file was selected via SAF.",
        val atStage: String = "DA_SELECTION"
    ) : MtkError(
        code = "MISSING_DA_FILE",
        title = "Missing DA Binary",
        detail = reason,
        nextStep = "Open the DA tab and pick a matching real MTK Download Agent (.bin) file via SAF.",
        stage = atStage,
        status = AttemptStatus.ERROR
    )

    data class MissingAuthFile(
        val atStage: String = "AUTH_PROMPT",
        val reason: String = "Device requires AUTH/SLA credentials and no .auth/cert file was supplied."
    ) : MtkError(
        code = "MISSING_AUTH_FILE",
        title = "Auth File Required",
        detail = reason,
        nextStep = "Supply an authorized external .auth or cert binary via SAF, or switch to a supported unauthenticated flow.",
        stage = atStage,
        status = AttemptStatus.BLOCKED_AUTH
    )

    data class AuthRejected(
        val statusCode: Int? = null,
        val atStage: String = "SEND_AUTH",
        val reason: String = "Target rejected the supplied .auth or certificate payload."
    ) : MtkError(
        code = "AUTH_REJECTED",
        title = "Authorization Rejected",
        detail = if (statusCode != null) "$reason (status=${statusCode.toHex32()})" else reason,
        nextStep = "Verify the .auth/cert matches this exact chipset HW_CODE and OEM signing key.",
        stage = atStage,
        status = AttemptStatus.BLOCKED_AUTH
    )

    data class SlaChallengeRequired(
        val statusCode: Int? = null,
        val challengeHex: String? = null,
        val atStage: String = "SLA_CHALLENGE",
        val reason: String = "Device requested a live Serial Link Authentication (SLA) challenge response that static local files cannot sign."
    ) : MtkError(
        code = "SLA_CHALLENGE_REQUIRED",
        title = "SLA Challenge Required",
        detail = buildString {
            append(reason)
            if (statusCode != null) append(" (status=${statusCode.toHex32()})")
            if (!challengeHex.isNullOrBlank()) append(" nonce=$challengeHex")
        },
        nextStep = "An authorized OEM live SLA signer is required on this Preloader/BROM, or use Fastboot if accessible.",
        stage = atStage,
        status = AttemptStatus.BLOCKED_AUTH
    )

    data class DaaRejected(
        val statusCode: Int? = null,
        val atStage: String = "SEND_DA",
        val reason: String = "Preloader/BROM refused the Download Agent signature under DAA (target_config & 0x04)."
    ) : MtkError(
        code = "DAA_REJECTED",
        title = "DA Signature Rejected (DAA)",
        detail = if (statusCode != null) "$reason (status=${statusCode.toHex32()})" else reason,
        nextStep = "Supply an OEM-signed DA for this device or verify whether BROM mode (0E8D:0003) is unpatched.",
        stage = atStage,
        status = AttemptStatus.BLOCKED_AUTH
    )

    data class PreloaderPatched0x1d18(
        val statusCode: Int = 0x1D18,
        val atStage: String = "SEND_DA",
        val reason: String = "Patched Preloader / upload rejected (0x1D18) — firmware security blocked unauthenticated DA upload."
    ) : MtkError(
        code = "PRELOADER_PATCHED_0X1D18",
        title = "Preloader Patched (0x1D18)",
        detail = reason,
        nextStep = "Standard Preloader DA upload is locked. Check Fastboot/fastbootd access or use an OEM-signed DA/.auth bundle.",
        stage = atStage,
        status = AttemptStatus.BLOCKED_AUTH
    )

    data class AntiRollback0xc0020053(
        val statusCode: Long = 0xC0020053L,
        val atStage: String = "SEND_DA",
        val reason: String = "DA blocked by anti-rollback (0xC0020053)."
    ) : MtkError(
        code = "ANTI_ROLLBACK_0XC0020053",
        title = "Anti-Rollback Blocked (0xC0020053)",
        detail = reason,
        nextStep = "Use a newer DA/image matching or exceeding the device's fused anti-rollback index.",
        stage = atStage,
        status = AttemptStatus.BLOCKED_AUTH
    )

    /**
     * ONLY emitted when a signing hook is explicitly invoked with zero signer configured
     * AND the user did NOT cancel the operation.
     */
    data class NoSignerAvailable(
        val atStage: String
    ) : MtkError(
        code = "NO_SIGNER_AVAILABLE",
        title = "No Signer Configured",
        detail = "Reached signing hook at stage $atStage with no external signer configured.",
        nextStep = "Supply an external .auth/cert file via SAF or cancel this authenticated step.",
        stage = atStage,
        status = AttemptStatus.BLOCKED_AUTH
    )

    data class UsbPermissionDenied(
        val atStage: String = "USB_PERMISSION",
        val reason: String = "Android USB permission prompt was denied or timed out."
    ) : MtkError(
        code = "USB_PERMISSION_DENIED",
        title = "USB Permission Denied",
        detail = reason,
        nextStep = "Tap Connect again and accept the Android USB permission dialog.",
        stage = atStage,
        status = AttemptStatus.ERROR
    )

    data class UsbDisconnected(
        val atStage: String,
        val reason: String = "Target USB device disconnected or dropped off the bus."
    ) : MtkError(
        code = "USB_DISCONNECTED",
        title = "USB Disconnected",
        detail = reason,
        nextStep = "Check the OTG cable, reconnect the target in BROM/Preloader/Fastboot mode, and tap Rescan.",
        stage = atStage,
        status = AttemptStatus.ERROR
    )

    data class UsbIoError(
        val atStage: String,
        val reason: String
    ) : MtkError(
        code = "USB_IO_ERROR",
        title = "USB I/O Error",
        detail = reason,
        nextStep = "Reconnect the USB OTG cable, ensure no other host app claimed the interface, and retry.",
        stage = atStage,
        status = AttemptStatus.ERROR
    )

    data class FastbootProtocolError(
        val command: String,
        val deviceMessage: String,
        val atStage: String = "FASTBOOT_CMD"
    ) : MtkError(
        code = "FASTBOOT_PROTOCOL_ERROR",
        title = "Fastboot Command Failed",
        detail = "Command '$command' failed: $deviceMessage",
        nextStep = "Verify bootloader unlock state, active slot, and image size vs max-download-size.",
        stage = atStage,
        status = AttemptStatus.ERROR
    )

    data class InvalidImageOrSparse(
        val reason: String,
        val atStage: String = "IMAGE_INSPECT"
    ) : MtkError(
        code = "INVALID_IMAGE_OR_SPARSE",
        title = "Invalid Image / Sparse Header",
        detail = reason,
        nextStep = "Re-download or regenerate the .img file and verify sparse header integrity before flashing.",
        stage = atStage,
        status = AttemptStatus.ERROR
    )

    data class ProtocolError(
        val atStage: String,
        val statusCode: Long? = null,
        val reason: String
    ) : MtkError(
        code = "PROTOCOL_ERROR",
        title = "Protocol Error",
        detail = if (statusCode != null) "$reason (status=${statusCode.toHex32()})" else reason,
        nextStep = "Inspect the Recent Events log for the exact byte/echo mismatch or non-zero status code.",
        stage = atStage,
        status = AttemptStatus.ERROR
    )

    data class SchemaIncomplete(
        val protocol: String,
        val missingKeys: List<String>,
        val atStage: String = "SCHEMA_CHECK"
    ) : MtkError(
        code = "SCHEMA_INCOMPLETE",
        title = "$protocol Map Incomplete",
        detail = "Required command/template key(s) unset: ${missingKeys.joinToString(", ")}.",
        nextStep = "Import a verified JSON map/schema inside DA & Protocol before sending this command.",
        stage = atStage,
        status = AttemptStatus.ERROR
    )

    data class XmlProtocolError(
        val atStage: String,
        val reason: String
    ) : MtkError(
        code = "XML_PROTOCOL_ERROR",
        title = "XML V6 Protocol Error",
        detail = reason,
        nextStep = "Inspect the TX/RX XML trace in Logs and confirm the imported xml_v6_schema.json matches this DA version.",
        stage = atStage,
        status = AttemptStatus.ERROR
    )

    data class SlaResponseInvalid(
        val reason: String,
        val atStage: String = "SLA_CHALLENGE"
    ) : MtkError(
        code = "SLA_RESPONSE_INVALID",
        title = "Invalid SLA Response",
        detail = reason,
        nextStep = "Provide valid even-length hexadecimal bytes or a readable signed .bin file matching the target's requirement.",
        stage = atStage,
        status = AttemptStatus.BLOCKED_AUTH
    )
}

data class AttemptSummary(
    val attemptId: Long,
    val status: AttemptStatus,
    val code: String,
    val title: String,
    val detail: String,
    val nextStep: String,
    val stage: String,
    val timestampText: String,
    val durationMs: Long? = null,
    val firstTxLatencyMs: Long? = null
)
