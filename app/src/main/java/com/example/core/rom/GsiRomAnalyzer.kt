package com.example.core.rom

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.example.core.fastboot.AvbHeaderInfo
import com.example.core.fastboot.AvbPatcher
import com.example.core.fastboot.FastbootEngine
import com.example.core.fastboot.ImageFormat
import com.example.core.fastboot.SparseImageInfo
import com.example.core.fastboot.SparseImageParser
import com.example.core.model.formatByteSize
import com.example.core.mtk.SafetyTier
import com.example.core.storage.CompressedFormat
import com.example.core.storage.TempCacheManager
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class GsiVariantInfo(
    val fileName: String,
    val arch: String = "Unknown",
    val partitionLayout: String = "Unknown", // "A/B (System-as-Root)" | "A-only (Legacy)" | "Unknown"
    val isAbLayout: Boolean? = null,
    val appsBundle: String = "Unknown", // "Vanilla" | "GApps" | "Go" | "Unknown"
    val rootFlag: String = "Unknown", // "No superuser (N)" | "With superuser (S)" | "Unknown"
    val specialTags: List<String> = emptyList(),
    val compressedFormat: CompressedFormat = CompressedFormat.NONE,
    val warnings: List<String> = emptyList()
)

data class RomFolderImageItem(
    val name: String,
    val partitionName: String,
    val uri: Uri,
    val sizeBytes: Long,
    val headerBadge: String,
    val safetyTier: SafetyTier,
    val selectedByDefault: Boolean,
    val note: String = ""
)

data class RomFolderInspection(
    val folderName: String,
    val folderSourceLabel: String,
    val images: List<RomFolderImageItem>,
    val scatterFileName: String? = null,
    val flashScriptsFound: List<String> = emptyList(),
    val warnings: List<String> = emptyList()
)

enum class RomZipType(val label: String) {
    AB_PAYLOAD_OTA("A/B Payload OTA (payload.bin)"),
    LEGACY_BLOCK_OTA("Legacy Dynamic/Block OTA"),
    FASTBOOT_IMAGES_ZIP("Fastboot Images ZIP"),
    UNKNOWN("Unknown / Unsupported ZIP")
}

data class RomZipInspection(
    val fileName: String,
    val fileSizeBytes: Long,
    val zipType: RomZipType,
    val payloadVersion: Long? = null,
    val metadata: Map<String, String> = emptyMap(),
    val deviceCodename: String? = null,
    val androidVersion: String? = null,
    val buildFingerprint: String? = null,
    val entryCount: Int = 0,
    val detectedKeyFiles: List<String> = emptyList(),
    val codenameMismatchWarning: String? = null,
    val recoveryChecklist: List<String> = emptyList(),
    val executionNote: String = ""
)

/**
 * Pure Kotlin Treble GSI filename decoder, extracted Fastboot ROM folder detector,
 * and streaming Recovery ROM `.zip` inspector (never extracts GBs into RAM).
 */
object GsiRomAnalyzer {

    private val TREBLE_COMPACT_REGEX = Regex(
        """(?:^|[_.-])(arm64|a64|arm)[_-](b|ab|a)([vgo])([ns])(?:[_.-]|$)""",
        RegexOption.IGNORE_CASE
    )
    private val KNOWN_IMAGE_PARTITIONS = listOf(
        "vendor_boot", "init_boot", "boot", "dtbo",
        "vbmeta_system", "vbmeta_vendor", "vbmeta",
        "system_ext", "system", "product", "vendor",
        "odm", "super", "recovery", "preloader", "userdata", "metadata"
    )

    fun decodeGsiFilename(fileName: String): GsiVariantInfo {
        val compressed = TempCacheManager.detectCompressedFormat(fileName)
        val base = fileName.lowercase(Locale.US)
            .replace(Regex("\\.(img|gz|gzip|xz|lzma|zst|zstd|7z)$"), "")
            .replace(Regex("\\.img$"), "")

        val warnings = mutableListOf<String>()
        if (!compressed.supportedInApp) {
            warnings.add(compressed.userNote)
        }

        val compact = TREBLE_COMPACT_REGEX.find(base)
        var arch = "Unknown"
        var layoutLabel = "Unknown"
        var isAb: Boolean? = null
        var apps = "Unknown"
        var root = "Unknown"
        val tags = mutableListOf<String>()

        if (compact != null) {
            arch = when (compact.groupValues[1].lowercase(Locale.US)) {
                "arm64" -> "arm64 (64-bit)"
                "a64" -> "a64 (arm32_binder64)"
                else -> "arm (32-bit)"
            }
            when (compact.groupValues[2].lowercase(Locale.US)) {
                "b", "ab" -> {
                    layoutLabel = "A/B (System-as-Root)"
                    isAb = true
                }
                "a" -> {
                    layoutLabel = "A-only (Legacy)"
                    isAb = false
                }
            }
            apps = when (compact.groupValues[3].lowercase(Locale.US)) {
                "v" -> "Vanilla (No GApps)"
                "g" -> "GApps included"
                "o" -> "Android Go"
                else -> "Unknown"
            }
            root = when (compact.groupValues[4].lowercase(Locale.US)) {
                "n" -> "No superuser (N)"
                "s" -> "With superuser (S)"
                else -> "Unknown"
            }
            tags.add(compact.groupValues[2].lowercase(Locale.US) + compact.groupValues[3].lowercase(Locale.US) + compact.groupValues[4].uppercase(Locale.US))
        } else {
            // Loose fallback token parsing
            when {
                base.contains("arm64") -> arch = "arm64 (64-bit)"
                base.contains("a64") -> arch = "a64 (arm32_binder64)"
                Regex("(^|[_.-])arm([_.-]|$)").containsMatchIn(base) -> arch = "arm (32-bit)"
            }
            when {
                Regex("(^|[_.-])(ab|b[vgo][ns]|system[_-]?as[_-]?root)([_.-]|$)").containsMatchIn(base) -> {
                    layoutLabel = "A/B (System-as-Root)"
                    isAb = true
                }
                Regex("(^|[_.-])(aonly|a-only|a[vgo][ns])([_.-]|$)").containsMatchIn(base) -> {
                    layoutLabel = "A-only (Legacy)"
                    isAb = false
                }
            }
            when {
                base.contains("gapps") || base.contains("_g_") || base.contains("-g-") -> apps = "GApps included"
                base.contains("vanilla") || base.contains("_v_") || base.contains("-v-") -> apps = "Vanilla (No GApps)"
                base.contains("_go") || base.contains("-go") -> apps = "Android Go"
            }
        }

        listOf("vndklite", "slim", "treble", "personal", "mini", "micro", "pico", "foss", "microg", "ext4", "erofs").forEach { tag ->
            if (base.contains(tag) && !tags.contains(tag)) tags.add(tag)
        }

        if (isAb == false) {
            warnings.add("Filename indicates legacy A-only layout; most MediaTek Android 10+ devices require A/B (b/ab) GSIs.")
        }
        if (arch.startsWith("arm (32-bit)")) {
            warnings.add("32-bit 'arm' GSIs will not boot on 64-bit MediaTek SoCs (use 'arm64').")
        }

        return GsiVariantInfo(
            fileName = fileName,
            arch = arch,
            partitionLayout = layoutLabel,
            isAbLayout = isAb,
            appsBundle = apps,
            rootFlag = root,
            specialTags = tags,
            compressedFormat = compressed,
            warnings = warnings
        )
    }

    fun inspectImageFormatAndAvb(
        resolver: ContentResolver,
        uri: Uri,
        fileName: String,
        fileSize: Long
    ): Pair<SparseImageInfo?, AvbHeaderInfo?> {
        val sparse = SparseImageParser.inspect(resolver, uri, fileName, fileSize).getOrNull()
        val avb = if (fileName.lowercase(Locale.US).contains("vbmeta")) {
            AvbPatcher.inspect(resolver, uri).getOrNull()
        } else null
        return sparse to avb
    }

    private data class TreeDocEntry(
        val documentId: String,
        val uri: Uri,
        val displayName: String,
        val sizeBytes: Long,
        val isDirectory: Boolean
    )

    private fun queryTreeChildren(
        resolver: ContentResolver,
        treeUri: Uri,
        parentDocId: String
    ): List<TreeDocEntry> {
        val out = mutableListOf<TreeDocEntry>()
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                if (idIdx < 0 || nameIdx < 0) continue
                val docId = cursor.getString(idIdx) ?: continue
                val name = cursor.getString(nameIdx) ?: continue
                val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx).coerceAtLeast(0L) else 0L
                val mime = if (mimeIdx >= 0 && !cursor.isNull(mimeIdx)) cursor.getString(mimeIdx).orEmpty() else ""
                val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                out.add(TreeDocEntry(docId, docUri, name, size, isDir))
            }
        }
        return out
    }

    suspend fun inspectFastbootFolderFromTree(
        context: Context,
        treeUri: Uri
    ): Result<RomFolderInspection> = withContext(Dispatchers.IO) {
        try {
            val resolver = context.contentResolver
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val rootEntries = queryTreeChildren(resolver, treeUri, rootDocId)
            val images = mutableListOf<RomFolderImageItem>()
            var scatterName: String? = null
            val scripts = mutableListOf<String>()

            // Search root and optional nested "images/" directory
            val allDocs = mutableListOf<TreeDocEntry>()
            allDocs.addAll(rootEntries)
            rootEntries.firstOrNull { it.isDirectory && it.displayName.equals("images", ignoreCase = true) }?.let { imgDir ->
                allDocs.addAll(queryTreeChildren(resolver, treeUri, imgDir.documentId))
            }

            for (doc in allDocs) {
                if (doc.isDirectory) continue
                val name = doc.displayName
                val lower = name.lowercase(Locale.US)
                if (lower.endsWith("_scatter.txt") || lower == "scatter.txt") {
                    scatterName = name
                    continue
                }
                if (lower.startsWith("flash_all") && (lower.endsWith(".bat") || lower.endsWith(".sh"))) {
                    scripts.add(name)
                    continue
                }
                if (!lower.endsWith(".img") && !lower.endsWith(".bin")) continue
                val matchedPart = matchPartitionName(lower) ?: continue
                val header = detectMagicBadge(resolver, doc.uri)
                val tier = classifySafetyTier(matchedPart)
                images.add(
                    RomFolderImageItem(
                        name = name,
                        partitionName = matchedPart,
                        uri = doc.uri,
                        sizeBytes = doc.sizeBytes,
                        headerBadge = header,
                        safetyTier = tier,
                        selectedByDefault = tier == SafetyTier.GREEN && matchedPart != "super",
                        note = if (tier == SafetyTier.RED) "Protected — skipped unless explicitly unlocked" else ""
                    )
                )
            }

            images.sortWith(compareBy<RomFolderImageItem>({ it.safetyTier.ordinal }, { it.name.lowercase(Locale.US) }))
            val warnings = mutableListOf<String>()
            if (images.isEmpty()) {
                warnings.add("No standard Fastboot image files (.img) detected in this folder or its images/ subfolder.")
            }
            val folderName = rootDocId.substringAfterLast(':').substringAfterLast('/').ifBlank { "ROM Folder" }
            Result.success(
                RomFolderInspection(
                    folderName = folderName,
                    folderSourceLabel = "SAF Folder",
                    images = images,
                    scatterFileName = scatterName,
                    flashScriptsFound = scripts,
                    warnings = warnings
                )
            )
        } catch (se: SecurityException) {
            Result.failure(IOException("Folder permission revoked or denied: ${se.message}"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun inspectFastbootFolderFromPath(
        resolver: ContentResolver,
        folderPath: String
    ): Result<RomFolderInspection> = withContext(Dispatchers.IO) {
        try {
            val root = File(folderPath)
            if (!root.exists() || !root.isDirectory) {
                throw IOException("Folder does not exist or is unreadable: $folderPath")
            }
            val scanDirs = mutableListOf(root)
            File(root, "images").takeIf { it.isDirectory }?.let { scanDirs.add(it) }

            val images = mutableListOf<RomFolderImageItem>()
            var scatterName: String? = null
            val scripts = mutableListOf<String>()

            for (dir in scanDirs) {
                dir.listFiles()?.forEach { f ->
                    if (!f.isFile) return@forEach
                    val name = f.name
                    val lower = name.lowercase(Locale.US)
                    if (lower.endsWith("_scatter.txt") || lower == "scatter.txt") {
                        scatterName = name
                        return@forEach
                    }
                    if (lower.startsWith("flash_all") && (lower.endsWith(".bat") || lower.endsWith(".sh"))) {
                        scripts.add(name)
                        return@forEach
                    }
                    if (!lower.endsWith(".img") && !lower.endsWith(".bin")) return@forEach
                    val matchedPart = matchPartitionName(lower) ?: return@forEach
                    val uri = Uri.fromFile(f)
                    val header = detectMagicBadge(resolver, uri)
                    val tier = classifySafetyTier(matchedPart)
                    images.add(
                        RomFolderImageItem(
                            name = name,
                            partitionName = matchedPart,
                            uri = uri,
                            sizeBytes = f.length().coerceAtLeast(0L),
                            headerBadge = header,
                            safetyTier = tier,
                            selectedByDefault = tier == SafetyTier.GREEN && matchedPart != "super",
                            note = if (tier == SafetyTier.RED) "Protected — skipped unless explicitly unlocked" else ""
                        )
                    )
                }
            }
            images.sortWith(compareBy<RomFolderImageItem>({ it.safetyTier.ordinal }, { it.name.lowercase(Locale.US) }))
            val warnings = mutableListOf<String>()
            if (images.isEmpty()) {
                warnings.add("No standard Fastboot image files (.img) detected in $folderPath.")
            }
            Result.success(
                RomFolderInspection(
                    folderName = root.name,
                    folderSourceLabel = folderPath,
                    images = images,
                    scatterFileName = scatterName,
                    flashScriptsFound = scripts,
                    warnings = warnings
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Streaming ROM `.zip` inspection via `ZipInputStream` (never decompresses gigabytes into RAM).
     * Reads only `META-INF/com/android/metadata` and the first 16 bytes of `payload.bin` (`CrAU`).
     */
    suspend fun inspectRomZip(
        resolver: ContentResolver,
        uri: Uri,
        fileName: String,
        fileSizeBytes: Long,
        connectedProduct: String?
    ): Result<RomZipInspection> = withContext(Dispatchers.IO) {
        try {
            var entryCount = 0
            var hasPayload = false
            var payloadVersion: Long? = null
            var hasBlockOta = false
            var hasDynamicOps = false
            var fastbootImgCount = 0
            val keyFiles = mutableListOf<String>()
            val metadata = linkedMapOf<String, String>()

            val raw = resolver.openInputStream(uri)
                ?: throw IOException("Unable to open ZIP URI for streaming inspection.")
            ZipInputStream(BufferedInputStream(raw, 65536)).use { zin ->
                while (true) {
                    val entry = zin.nextEntry ?: break
                    entryCount++
                    val name = entry.name
                    val lower = name.lowercase(Locale.US)

                    when {
                        lower == "payload.bin" -> {
                            hasPayload = true
                            keyFiles.add(name)
                            val hdr = ByteArray(16)
                            var got = 0
                            while (got < 16) {
                                val n = zin.read(hdr, got, 16 - got)
                                if (n < 0) break
                                got += n
                            }
                            if (got >= 12 && String(hdr, 0, 4, Charsets.US_ASCII) == "CrAU") {
                                payloadVersion = ByteBuffer.wrap(hdr, 4, 8)
                                    .order(ByteOrder.BIG_ENDIAN)
                                    .long
                            }
                        }
                        lower == "meta-inf/com/android/metadata" -> {
                            keyFiles.add(name)
                            val buf = ByteArray(4096)
                            val n = zin.read(buf).coerceAtLeast(0)
                            val text = String(buf, 0, n, Charsets.UTF_8)
                            text.lineSequence().forEach { line ->
                                val idx = line.indexOf('=')
                                if (idx > 0) {
                                    val k = line.substring(0, idx).trim()
                                    val v = line.substring(idx + 1).trim()
                                    if (k.isNotEmpty()) metadata[k] = v
                                }
                            }
                        }
                        lower.endsWith(".new.dat.br") || lower.endsWith(".new.dat") || lower.endsWith(".transfer.list") -> {
                            hasBlockOta = true
                            if (keyFiles.size < 10) keyFiles.add(name)
                        }
                        lower == "dynamic_partitions_op_list" -> {
                            hasDynamicOps = true
                            keyFiles.add(name)
                        }
                        lower.endsWith(".img") -> {
                            fastbootImgCount++
                            if (keyFiles.size < 12) keyFiles.add(name)
                        }
                    }
                    zin.closeEntry()
                    if (entryCount > 25_000) break
                }
            }

            val zipType = when {
                hasPayload -> RomZipType.AB_PAYLOAD_OTA
                hasBlockOta || hasDynamicOps -> RomZipType.LEGACY_BLOCK_OTA
                fastbootImgCount >= 2 -> RomZipType.FASTBOOT_IMAGES_ZIP
                else -> RomZipType.UNKNOWN
            }

            val codename = metadata["pre-device"]?.takeIf { it.isNotBlank() }
                ?: metadata["post-device"]?.takeIf { it.isNotBlank() }
            val androidVer = metadata["post-sdk-level"]?.let { "API $it" }
            val fingerprint = metadata["post-build"] ?: metadata["pre-build"]

            val mismatch = if (!codename.isNullOrBlank() && !connectedProduct.isNullOrBlank()) {
                val expectedSet = codename.split(',', '|').map { it.trim().lowercase(Locale.US) }.filter { it.isNotEmpty() }
                val actual = connectedProduct.trim().lowercase(Locale.US)
                if (expectedSet.isNotEmpty() && expectedSet.none { actual.contains(it) || it.contains(actual) }) {
                    "Codename mismatch: ZIP targets '$codename' but connected device reports product='$connectedProduct'."
                } else null
            } else null

            val checklist = when (zipType) {
                RomZipType.AB_PAYLOAD_OTA -> listOf(
                    "1. Recovery OTA packages containing payload.bin cannot be flashed directly over raw USB Fastboot without extraction.",
                    "2. Option A (Recommended): Boot/flash matching custom Recovery (e.g. OrangeFox/TWRP/Lineage Recovery), then install this ZIP from microSD/internal storage or PC adb sideload.",
                    "3. Option B: Extract partition .img files from payload.bin on a PC (payload-dumper-go), then load them in the ROM Folder tab.",
                    "4. Confirm your active slot and bootloader unlock state before rebooting to Recovery."
                )
                RomZipType.LEGACY_BLOCK_OTA -> listOf(
                    "1. Block OTA ZIPs (*.new.dat.br / transfer.list) require custom Recovery scripting to apply.",
                    "2. Verify codename matches your device before flashing.",
                    "3. Reboot to Recovery (via Flash -> Reboot menu) and flash the ZIP directly from microSD or storage."
                )
                RomZipType.FASTBOOT_IMAGES_ZIP -> listOf(
                    "1. Extract this ZIP to a folder on Internal Storage or microSD.",
                    "2. Open the 'ROM Folder' sub-tab and select the extracted folder.",
                    "3. MtkRescue will validate every image header and build a chunked Fastboot install plan."
                )
                RomZipType.UNKNOWN -> listOf(
                    "1. Archive does not match standard A/B payload.bin, Block OTA, or Fastboot image layouts.",
                    "2. Verify the download is complete and not corrupted before flashing anything."
                )
            }

            val note = when (zipType) {
                RomZipType.AB_PAYLOAD_OTA -> "Honest notice: MtkRescue does not fake adb sideload or delta payload patching over USB Fastboot."
                RomZipType.LEGACY_BLOCK_OTA -> "Honest notice: Brotli block OTAs must be applied inside Recovery."
                RomZipType.FASTBOOT_IMAGES_ZIP -> "Extract first so images can be streamed via SparseSplitter without RAM extraction."
                RomZipType.UNKNOWN -> "No recognized Android ROM structure detected."
            }

            Result.success(
                RomZipInspection(
                    fileName = fileName,
                    fileSizeBytes = fileSizeBytes,
                    zipType = zipType,
                    payloadVersion = payloadVersion,
                    metadata = metadata,
                    deviceCodename = codename,
                    androidVersion = androidVer,
                    buildFingerprint = fingerprint,
                    entryCount = entryCount,
                    detectedKeyFiles = keyFiles,
                    codenameMismatchWarning = mismatch,
                    recoveryChecklist = checklist,
                    executionNote = note
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun matchPartitionName(lowerFileName: String): String? {
        val stem = lowerFileName.substringBeforeLast('.')
        return KNOWN_IMAGE_PARTITIONS.firstOrNull { p ->
            stem == p || stem == "${p}_a" || stem == "${p}_b" || stem.startsWith("${p}-") || stem.startsWith("${p}_")
        }
    }

    private fun classifySafetyTier(partition: String): SafetyTier {
        val p = partition.lowercase(Locale.US)
        return when {
            FastbootEngine.isProtectedPartition(p) || p.startsWith("preloader") || p == "userdata" || p == "metadata" -> SafetyTier.RED
            p == "boot" || p == "init_boot" || p == "vendor_boot" || p == "dtbo" || p.startsWith("vbmeta") || p == "recovery" -> SafetyTier.GREEN
            else -> SafetyTier.YELLOW
        }
    }

    private fun detectMagicBadge(resolver: ContentResolver, uri: Uri): String {
        return try {
            val head = ByteArray(16)
            val n = resolver.openInputStream(uri)?.use { it.read(head) } ?: 0
            if (n < 4) return "RAW"
            val ascii4 = String(head, 0, 4, Charsets.US_ASCII)
            val ascii8 = if (n >= 8) String(head, 0, 8, Charsets.US_ASCII) else ""
            val leMagic = ByteBuffer.wrap(head, 0, 4).order(ByteOrder.LITTLE_ENDIAN).int
            when {
                ascii8 == "ANDROID!" -> "ANDROID!"
                ascii8 == "VNDRBOOT" -> "VNDRBOOT"
                ascii4 == "AVB0" -> "AVB0"
                leMagic == SparseImageParser.SPARSE_HEADER_MAGIC -> "SPARSE"
                else -> "RAW"
            }
        } catch (_: Exception) {
            "FILE"
        }
    }
}
