package com.example.core.model

enum class ConnectionStepState {
    PENDING,
    ACTIVE,
    COMPLETED,
    CANCELLED,
    ERROR
}

data class ConnectionStepperState(
    val usbDetected: ConnectionStepState = ConnectionStepState.PENDING,
    val handshake: ConnectionStepState = ConnectionStepState.PENDING,
    val sendingDa: ConnectionStepState = ConnectionStepState.PENDING,
    val ready: ConnectionStepState = ConnectionStepState.PENDING,
    val readyLabel: String = "Ready",
    val statusNote: String = "Connect a MediaTek or Fastboot device via USB OTG."
)

data class AbSlotInfo(
    val suffix: String,
    val priority: String = "—",
    val triesRemaining: String = "—",
    val successfulBoot: String = "—",
    val bootable: String = "—",
    val unbootable: String = "—",
    val verity: String = "—"
)

enum class BootControlSource(val label: String) {
    NONE("DISCONNECTED"),
    FASTBOOT("FASTBOOT"),
    DA("DA SESSION")
}

data class BootControlStatus(
    val source: BootControlSource = BootControlSource.NONE,
    val offsetHex: String = "0x800",
    val slotCount: String = "—",
    val currentSlotSuffix: String = "—",
    val nextBootSlot: String = "—",
    val crc32Hex: String = "—",
    val slotA: AbSlotInfo = AbSlotInfo(suffix = "a"),
    val slotB: AbSlotInfo = AbSlotInfo(suffix = "b"),
    val bootloaderUnlocked: String = "—",
    val verifiedBootState: String = "—",
    val secureBoot: String = "—",
    val flashLockNote: String = "—",
    val infoMessage: String = "Connect in Fastboot for live A/B slot status, or start a DA session for BootControl metadata.",
    val lastVerifiedAt: String? = null
)

enum class TerminalLineKind {
    BANNER,
    COMMAND,
    OKAY,
    FAIL,
    INFO,
    WARN,
    TX,
    CANCEL,
    LOCAL
}

data class TerminalLine(
    val id: Long,
    val timeText: String,
    val kind: TerminalLineKind,
    val text: String,
    val isProgress: Boolean = false
)

data class AttachedTerminalFile(
    val alias: String,
    val name: String,
    val path: String,
    val uriString: String,
    val sizeBytes: Long,
    val magicBadge: String,
    val mismatchWarning: String? = null
)

enum class ScatterFlashMode(val label: String) {
    DOWNLOAD_ONLY("Download Only"),
    FIRMWARE_UPGRADE("Firmware Upgrade")
}

enum class ScatterFilter(val label: String) {
    FOUND_ONLY("Found Only"),
    ALL("All"),
    GREEN("GREEN"),
    YELLOW("YELLOW"),
    RED("RED")
}
