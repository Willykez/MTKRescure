package com.example.core.mtk

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import com.example.core.model.formatByteSize
import com.example.core.model.parseFlexibleLong
import java.io.IOException
import java.util.Locale

enum class SafetyTier(val label: String, val description: String) {
    GREEN("GREEN", "Rescue-Safe"),
    YELLOW("YELLOW", "Caution / Firmware"),
    RED("RED", "Hard-Locked / Critical")
}

data class ScatterFirmwareIdentity(
    val platform: String = "Unknown",
    val project: String = "Unknown",
    val configVersion: String = "—",
    val storage: String = "Unknown",
    val scatterFileName: String = ""
)

data class ScatterPartition(
    val index: String,
    val name: String,
    val fileName: String,
    val region: String,
    val startAddrHex: String,
    val startAddrBytes: Long,
    val partitionSizeBytes: Long,
    val isDownload: Boolean,
    val tier: SafetyTier,
    val localUri: Uri? = null,
    val localSizeBytes: Long? = null,
    val localDisplayName: String? = null
) {
    val isFound: Boolean
        get() = localUri != null && localSizeBytes != null && localSizeBytes >= 0L

    val exceedsSlot: Boolean
        get() = isFound && partitionSizeBytes != 0L && (localSizeBytes ?: 0L).toULong() > partitionSizeBytes.toULong()

    val fitsSlot: Boolean
        get() = isFound && (partitionSizeBytes == 0L || (localSizeBytes ?: 0L).toULong() <= partitionSizeBytes.toULong())

    fun sizeBadgeText(): String {
        if (!isDownload) return "is_download: false • skipped"
        if (!isFound) return "Image missing: ${fileName.ifBlank { "$name.img" }}"
        val local = localSizeBytes ?: return "Image found"
        return when {
            partitionSizeBytes == 0L -> "Found (${formatByteSize(local)})"
            local.toULong() > partitionSizeBytes.toULong() -> "Exceeds slot! (${formatByteSize(local)} / ${formatByteSize(partitionSizeBytes)})"
            else -> "Fits (${formatByteSize(local)} / ${formatByteSize(partitionSizeBytes)})"
        }
    }
}

data class ScatterParseResult(
    val identity: ScatterFirmwareIdentity,
    val partitions: List<ScatterPartition>,
    val folderName: String? = null,
    val sourceTreeUri: Uri? = null,
    val scatterUri: Uri? = null
) {
    val foundCount: Int get() = partitions.count { it.isFound }
    val missingCount: Int get() = partitions.count { !it.isFound }
    val summaryChipText: String get() = "$foundCount found • $missingCount missing"
}

private data class SafChildFile(
    val uri: Uri,
    val displayName: String,
    val sizeBytes: Long,
    val mimeType: String
)

object ScatterParser {
    private val GREEN_PARTITIONS = setOf(
        "boot",
        "vendor_boot",
        "recovery",
        "dtbo",
        "vbmeta",
        "vbmeta_system",
        "vbmeta_vendor",
        "logo"
    )

    private val YELLOW_PARTITIONS = setOf(
        "super",
        "md1img",
        "lk",
        "scp",
        "sspm",
        "spmfw",
        "gz",
        "tee",
        "tkv",
        "tranfs"
    )

    private val RED_PARTITIONS = setOf(
        "preloader",
        "preloader_raw",
        "userdata",
        "metadata",
        "persist",
        "nvram",
        "nvdata",
        "seccfg",
        "md_udc",
        "proinfo",
        "protect1",
        "protect2",
        "otp"
    )

    private val SLOT_SUFFIX_REGEX = Regex("_(a|b)$")

    fun normalizeBasePartition(name: String): String {
        val clean = name.trim().lowercase(Locale.US)
        return clean.replace(SLOT_SUFFIX_REGEX, "")
    }

    fun classifySafetyTier(partitionName: String): SafetyTier {
        val lower = partitionName.trim().lowercase(Locale.US)
        val base = normalizeBasePartition(lower)
        return when {
            lower in RED_PARTITIONS || base in RED_PARTITIONS || lower.startsWith("preloader") -> SafetyTier.RED
            lower in GREEN_PARTITIONS || base in GREEN_PARTITIONS -> SafetyTier.GREEN
            lower in YELLOW_PARTITIONS || base in YELLOW_PARTITIONS -> SafetyTier.YELLOW
            else -> SafetyTier.YELLOW
        }
    }

    fun parseFromFolderTree(
        resolver: ContentResolver,
        treeUri: Uri
    ): Result<ScatterParseResult> = try {
        val children = listTreeChildren(resolver, treeUri)
        val folderName = resolveTreeDisplayName(resolver, treeUri)

        val scatterDoc = children.firstOrNull { child ->
            val lower = child.displayName.lowercase(Locale.US)
            lower.contains("scatter") && (lower.endsWith(".txt") || lower.endsWith(".xml"))
        } ?: throw IOException(
            "No MT*_Android_scatter.txt or scatter XML file found inside selected folder."
        )

        val text = readStreamText(resolver, scatterDoc.uri)
        val fileIndex = children
            .filter { it.mimeType != DocumentsContract.Document.MIME_TYPE_DIR }
            .associateBy { it.displayName.lowercase(Locale.US) }

        val parsed = parseTextInternal(text, scatterDoc.displayName)
        val matched = parsed.partitions.map { p ->
            val targetName = p.fileName.trim().lowercase(Locale.US)
            val fallbackName = "${p.name.trim().lowercase(Locale.US)}.img"
            val matchedFile = when {
                targetName.isNotEmpty() && targetName != "none" -> fileIndex[targetName]
                    ?: fileIndex[fallbackName]
                else -> null
            }
            if (matchedFile != null) {
                p.copy(
                    localUri = matchedFile.uri,
                    localSizeBytes = matchedFile.sizeBytes,
                    localDisplayName = matchedFile.displayName
                )
            } else {
                p
            }
        }

        Result.success(
            parsed.copy(
                partitions = matched,
                folderName = folderName,
                sourceTreeUri = treeUri,
                scatterUri = scatterDoc.uri
            )
        )
    } catch (se: SecurityException) {
        Result.failure(
            SecurityException("SAF folder permission was revoked — re-select the firmware folder.", se)
        )
    } catch (e: Exception) {
        Result.failure(e)
    }

    fun parseSingleFile(
        resolver: ContentResolver,
        scatterUri: Uri,
        displayName: String
    ): Result<ScatterParseResult> = try {
        val text = readStreamText(resolver, scatterUri)
        Result.success(parseTextInternal(text, displayName).copy(scatterUri = scatterUri))
    } catch (se: SecurityException) {
        Result.failure(
            SecurityException("SAF file permission was revoked — re-select the scatter file.", se)
        )
    } catch (e: Exception) {
        Result.failure(e)
    }

    internal fun parseTextInternal(
        rawText: String,
        scatterFileName: String
    ): ScatterParseResult {
        val trimmed = rawText.trimStart()
        return if (trimmed.startsWith("<")) {
            parseXmlScatter(rawText, scatterFileName)
        } else {
            parseYamlScatter(rawText, scatterFileName)
        }
    }

    private fun parseYamlScatter(
        rawText: String,
        scatterFileName: String
    ): ScatterParseResult {
        var platform = "Unknown"
        var project = "Unknown"
        var configVersion = "—"
        var storage = "Unknown"

        val blocks = mutableListOf<MutableMap<String, String>>()
        var current: MutableMap<String, String>? = null
        var inGeneral = false

        for (rawLine in rawText.lineSequence()) {
            val line = rawLine.substringBefore('#').trimEnd()
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("===")) continue

            if (trimmed.startsWith("- general:")) {
                inGeneral = true
                current = null
                continue
            }

            if (trimmed.startsWith("- partition_index:")) {
                inGeneral = false
                val map = mutableMapOf<String, String>()
                map["partition_index"] = trimmed.substringAfter(":").trim()
                blocks.add(map)
                current = map
                continue
            }

            val colonIdx = trimmed.indexOf(':')
            if (colonIdx <= 0) continue
            val key = trimmed.substring(0, colonIdx).trim().lowercase(Locale.US)
            val value = trimmed.substring(colonIdx + 1).trim().trim('"', '\'')

            if (current != null) {
                current[key] = value
            } else if (inGeneral || blocks.isEmpty()) {
                when (key) {
                    "platform" -> if (value.isNotEmpty()) platform = value
                    "project" -> if (value.isNotEmpty()) project = value
                    "config_version" -> if (value.isNotEmpty()) configVersion = value
                    "storage" -> if (value.isNotEmpty()) storage = value
                }
            }
        }

        val partitions = blocks.mapNotNull { b ->
            val name = b["partition_name"]?.trim().orEmpty()
            if (name.isEmpty()) return@mapNotNull null
            val fileName = b["file_name"]?.trim().orEmpty().let { if (it.equals("NONE", true)) "" else it }
            val region = b["region"]?.trim().orEmpty().ifBlank { "EMMC_USER" }
            val startRaw = b["linear_start_addr"] ?: b["physical_start_addr"] ?: "0x0"
            val startLong = parseFlexibleLong(startRaw) ?: 0L
            val sizeRaw = b["partition_size"] ?: "0x0"
            val sizeLong = parseFlexibleLong(sizeRaw) ?: 0L
            val isDownload = b["is_download"]?.equals("true", ignoreCase = true) ?: false
            val index = b["partition_index"]?.trim().orEmpty().ifBlank { "SYS" }
            val tier = classifySafetyTier(name)

            ScatterPartition(
                index = index,
                name = name,
                fileName = fileName,
                region = region,
                startAddrHex = formatAddrHex(startLong),
                startAddrBytes = startLong,
                partitionSizeBytes = sizeLong,
                isDownload = isDownload,
                tier = tier
            )
        }

        if (storage == "Unknown" && partitions.isNotEmpty()) {
            storage = when {
                partitions.any { it.region.contains("UFS", ignoreCase = true) } -> "UFS"
                partitions.any { it.region.contains("EMMC", ignoreCase = true) } -> "eMMC"
                else -> "Unknown"
            }
        }

        return ScatterParseResult(
            identity = ScatterFirmwareIdentity(
                platform = platform,
                project = project,
                configVersion = configVersion,
                storage = storage,
                scatterFileName = scatterFileName
            ),
            partitions = partitions
        )
    }

    private fun parseXmlScatter(
        rawText: String,
        scatterFileName: String
    ): ScatterParseResult {
        val platform = Regex("""<platform>\s*([^<]+?)\s*</platform>""", RegexOption.IGNORE_CASE)
            .find(rawText)?.groupValues?.get(1)?.trim() ?: "Unknown"
        val project = Regex("""<project>\s*([^<]+?)\s*</project>""", RegexOption.IGNORE_CASE)
            .find(rawText)?.groupValues?.get(1)?.trim() ?: "Unknown"
        val configVersion = Regex("""<config_version>\s*([^<]+?)\s*</config_version>""", RegexOption.IGNORE_CASE)
            .find(rawText)?.groupValues?.get(1)?.trim() ?: "—"
        val storage = Regex("""<storage>\s*([^<]+?)\s*</storage>""", RegexOption.IGNORE_CASE)
            .find(rawText)?.groupValues?.get(1)?.trim() ?: "Unknown"

        val partitions = mutableListOf<ScatterPartition>()
        val blockRegex = Regex("""<partition_index[^>]*name="([^"]+)"[^>]*>(.*?)</partition_index>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        fun tagVal(block: String, tag: String): String? =
            Regex("""<$tag>\s*([^<]*?)\s*</$tag>""", RegexOption.IGNORE_CASE).find(block)?.groupValues?.get(1)?.trim()

        blockRegex.findAll(rawText).forEach { m ->
            val index = m.groupValues[1]
            val body = m.groupValues[2]
            val name = tagVal(body, "partition_name").orEmpty()
            if (name.isEmpty()) return@forEach
            val fileName = tagVal(body, "file_name").orEmpty().let { if (it.equals("NONE", true)) "" else it }
            val region = tagVal(body, "region").orEmpty().ifBlank { "EMMC_USER" }
            val startLong = parseFlexibleLong(tagVal(body, "linear_start_addr") ?: tagVal(body, "physical_start_addr") ?: "0x0") ?: 0L
            val sizeLong = parseFlexibleLong(tagVal(body, "partition_size") ?: "0x0") ?: 0L
            val isDownload = tagVal(body, "is_download")?.equals("true", true) ?: false

            partitions.add(
                ScatterPartition(
                    index = index,
                    name = name,
                    fileName = fileName,
                    region = region,
                    startAddrHex = formatAddrHex(startLong),
                    startAddrBytes = startLong,
                    partitionSizeBytes = sizeLong,
                    isDownload = isDownload,
                    tier = classifySafetyTier(name)
                )
            )
        }

        return ScatterParseResult(
            identity = ScatterFirmwareIdentity(
                platform = platform,
                project = project,
                configVersion = configVersion,
                storage = storage,
                scatterFileName = scatterFileName
            ),
            partitions = partitions
        )
    }

    private fun formatAddrHex(addr: Long): String = "0x%016X".format(addr)

    private fun readStreamText(resolver: ContentResolver, uri: Uri): String {
        val stream = resolver.openInputStream(uri)
            ?: throw IOException("Could not open scatter file stream.")
        return stream.use { input ->
            val maxBytes = 2 * 1024 * 1024
            val buffer = ByteArray(16 * 1024)
            val sb = java.io.ByteArrayOutputStream()
            var total = 0
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                total += n
                if (total > maxBytes) throw IOException("Scatter file exceeds 2 MiB limit.")
                sb.write(buffer, 0, n)
            }
            sb.toString(Charsets.UTF_8.name())
        }
    }

    private fun resolveTreeDisplayName(resolver: ContentResolver, treeUri: Uri): String {
        return try {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            resolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getString(0) else null
            } ?: docId.substringAfterLast(':').ifBlank { "Selected Folder" }
        } catch (_: Exception) {
            treeUri.lastPathSegment?.substringAfterLast(':') ?: "Selected Folder"
        }
    }

    private fun listTreeChildren(resolver: ContentResolver, treeUri: Uri): List<SafChildFile> {
        val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        val results = mutableListOf<SafChildFile>()
        resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                val docId = if (idIdx >= 0 && !cursor.isNull(idIdx)) cursor.getString(idIdx) else continue
                val name = if (nameIdx >= 0 && !cursor.isNull(nameIdx)) cursor.getString(nameIdx) else continue
                val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else -1L
                val mime = if (mimeIdx >= 0 && !cursor.isNull(mimeIdx)) cursor.getString(mimeIdx) else ""
                val childUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                results.add(SafChildFile(childUri, name, size, mime))
            }
        }
        return results
    }
}
