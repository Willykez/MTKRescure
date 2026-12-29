package com.example.core.storage

import android.Manifest
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class FileMagicKind(val badge: String) {
    BOOT_IMG("BOOT v0-v4"),
    VENDOR_BOOT("VENDOR_BOOT"),
    SPARSE("SPARSE"),
    VBMETA("VBMETA"),
    DA_V5("DA V5"),
    DA_V6("DA V6"),
    SCATTER("SCATTER"),
    UNKNOWN("RAW / BIN")
}

data class MagicDetection(
    val kind: FileMagicKind,
    val badge: String,
    val headerVersion: Int? = null,
    val detail: String = ""
)

enum class FileFilterKind(val label: String) {
    ALL("ALL"),
    IMG(".img"),
    BIN(".bin"),
    AUTH(".auth"),
    SCATTER("scatter.txt")
}

enum class FileSortMode(val label: String) {
    NAME("Name"),
    MODIFIED("Modified"),
    SIZE("Size")
}

data class BrowserFileEntry(
    val path: String,
    val name: String,
    val parentFolder: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val magic: MagicDetection? = null,
    val mismatchWarning: String? = null,
    val uriString: String? = null
)

data class FileInspectReport(
    val name: String,
    val path: String,
    val sizeBytes: Long,
    val magic: MagicDetection,
    val sha256Hex: String,
    val mismatchWarning: String? = null
)

data class RecentFileRecord(
    val name: String,
    val path: String,
    val uriString: String,
    val sizeBytes: Long,
    val magicBadge: String,
    val lastUsedMs: Long
)

data class StorageVolumeInfo(
    val id: String,
    val label: String,
    val rootDir: File,
    val isRemovable: Boolean,
    val isPrimary: Boolean,
    val isUsbDrive: Boolean,
    val freeSpaceBytes: Long,
    val totalSpaceBytes: Long,
    val uuid: String?
)

object StorageManagerHelper {
    private const val PREFS_NAME = "mtk_rescue_recent_files"
    private const val KEY_RECENTS = "recent_files_json"
    private const val MAX_RECENTS = 12
    private const val HEADER_READ_BYTES = 256
    private const val HASH_CHUNK_BYTES = 65536

    private val dateFormatter = ThreadLocal.withInitial {
        SimpleDateFormat("MMM d, HH:mm", Locale.US)
    }

    fun formatModified(ms: Long): String {
        if (ms <= 0L) return "—"
        return dateFormatter.get()?.format(Date(ms)) ?: "—"
    }

    fun hasAllFilesAccess(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun buildAllFilesAccessIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val specific = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}")
            )
            if (specific.resolveActivity(context.packageManager) != null) {
                specific
            } else {
                Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
            }
        } else {
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            )
        }
    }

    fun storageRootDir(): File {
        @Suppress("DEPRECATION")
        return Environment.getExternalStorageDirectory()
    }

    fun downloadsDir(): File {
        @Suppress("DEPRECATION")
        val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        return if (dl.exists()) dl else storageRootDir()
    }

    /**
     * Lists mounted internal and removable storage volumes (microSD cards, USB flash drives, etc.)
     * using official Android StorageManager APIs with zero hidden reflection.
     */
    fun listMountedVolumes(context: Context): List<StorageVolumeInfo> {
        val result = mutableListOf<StorageVolumeInfo>()
        val seenPaths = mutableSetOf<String>()

        fun addIfValid(
            rawDir: File,
            description: String?,
            isRemovable: Boolean,
            isPrimary: Boolean,
            uuid: String?
        ) {
            val canonical = runCatching { rawDir.canonicalPath }.getOrDefault(rawDir.absolutePath)
            if (canonical in seenPaths) return
            if (!rawDir.exists() || !rawDir.isDirectory) return
            seenPaths.add(canonical)

            val (freeBytes, totalBytes) = runCatching {
                val stat = StatFs(canonical)
                stat.availableBytes to stat.totalBytes
            }.getOrDefault(0L to 0L)

            val descClean = description?.trim().orEmpty()
            val isUsb = descClean.contains("usb", ignoreCase = true) ||
                descClean.contains("otg", ignoreCase = true) ||
                descClean.contains("flash", ignoreCase = true)
            val label = when {
                isPrimary -> "Internal"
                descClean.isNotBlank() &&
                    !descClean.equals("External storage", ignoreCase = true) &&
                    !descClean.equals("SD card", ignoreCase = true) -> descClean
                isUsb -> "USB Drive"
                !uuid.isNullOrBlank() -> "SD ($uuid)"
                else -> "microSD"
            }

            result.add(
                StorageVolumeInfo(
                    id = if (isPrimary) "primary" else (uuid ?: canonical),
                    label = label,
                    rootDir = File(canonical),
                    isRemovable = isRemovable,
                    isPrimary = isPrimary,
                    isUsbDrive = isUsb,
                    freeSpaceBytes = freeBytes,
                    totalSpaceBytes = totalBytes,
                    uuid = uuid
                )
            )
        }

        val sm = context.getSystemService(StorageManager::class.java)
        val appExternalDirs = context.getExternalFilesDirs(null).filterNotNull()

        if (sm != null) {
            for (vol in sm.storageVolumes) {
                if (vol.state != Environment.MEDIA_MOUNTED &&
                    vol.state != Environment.MEDIA_MOUNTED_READ_ONLY
                ) {
                    continue
                }
                val dir: File? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    vol.directory
                } else {
                    when {
                        vol.isPrimary -> storageRootDir()
                        !vol.uuid.isNullOrBlank() -> {
                            val byUuid = File("/storage/${vol.uuid}")
                            if (byUuid.exists() && byUuid.isDirectory) byUuid
                            else appExternalDirs
                                .map { stripAndroidDataSuffix(it) }
                                .firstOrNull { it.absolutePath.contains(vol.uuid!!, ignoreCase = true) }
                        }
                        else -> null
                    }
                }
                if (dir != null) {
                    addIfValid(
                        rawDir = dir,
                        description = runCatching { vol.getDescription(context) }.getOrNull(),
                        isRemovable = vol.isRemovable,
                        isPrimary = vol.isPrimary,
                        uuid = vol.uuid
                    )
                }
            }
        }

        // Extra fallback: include any removable mount root inferred from app-specific external dirs
        for (extDir in appExternalDirs) {
            val root = stripAndroidDataSuffix(extDir)
            val isPrimary = root.absolutePath == storageRootDir().absolutePath
            addIfValid(
                rawDir = root,
                description = if (isPrimary) "Internal" else "microSD",
                isRemovable = !isPrimary,
                isPrimary = isPrimary,
                uuid = if (isPrimary) null else root.name.takeIf { it.isNotBlank() }
            )
        }

        if (result.isEmpty()) {
            addIfValid(
                rawDir = storageRootDir(),
                description = "Internal",
                isRemovable = false,
                isPrimary = true,
                uuid = null
            )
        }

        return result.sortedWith(compareBy<StorageVolumeInfo> { !it.isPrimary }.thenBy { it.label })
    }

    private fun stripAndroidDataSuffix(appExternalDir: File): File {
        val path = appExternalDir.absolutePath
        val marker = "/Android/data/"
        val idx = path.indexOf(marker)
        return if (idx > 0) File(path.substring(0, idx)) else appExternalDir
    }

    fun findVolumeRootForPath(volumes: List<StorageVolumeInfo>, dir: File): File? {
        val path = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
        return volumes
            .map { it.rootDir }
            .filter { root ->
                val rootPath = runCatching { root.canonicalPath }.getOrDefault(root.absolutePath)
                path == rootPath || path.startsWith("$rootPath/")
            }
            .maxByOrNull { it.absolutePath.length }
    }

    fun detectMagicFromBytes(bytes: ByteArray, fileName: String): MagicDetection {
        if (bytes.size >= 8) {
            val ascii8 = String(bytes, 0, 8, Charsets.US_ASCII)
            if (ascii8 == "ANDROID!") {
                val ver = if (bytes.size >= 44) {
                    ByteBuffer.wrap(bytes, 40, 4).order(ByteOrder.LITTLE_ENDIAN).int
                } else null
                val badge = if (ver != null && ver in 0..4) "BOOT v$ver" else "BOOT v0-v4"
                return MagicDetection(
                    kind = FileMagicKind.BOOT_IMG,
                    badge = badge,
                    headerVersion = ver,
                    detail = if (ver != null) "Android boot header v$ver (ANDROID!)" else "Android boot magic (ANDROID!)"
                )
            }
            if (ascii8 == "VNDRBOOT") {
                val ver = if (bytes.size >= 12) {
                    ByteBuffer.wrap(bytes, 8, 4).order(ByteOrder.LITTLE_ENDIAN).int
                } else null
                val badge = if (ver != null && ver in 1..4) "VNDRBOOT v$ver" else "VENDOR_BOOT"
                return MagicDetection(
                    kind = FileMagicKind.VENDOR_BOOT,
                    badge = badge,
                    headerVersion = ver,
                    detail = if (ver != null) "Vendor boot header v$ver (VNDRBOOT)" else "Vendor boot magic (VNDRBOOT)"
                )
            }
        }
        if (bytes.size >= 4) {
            val leMagic = ByteBuffer.wrap(bytes, 0, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
            if (leMagic == 0xED26FF3AL) {
                return MagicDetection(
                    kind = FileMagicKind.SPARSE,
                    badge = "SPARSE",
                    detail = "Android sparse image (0xED26FF3A)"
                )
            }
            val ascii4 = String(bytes, 0, 4, Charsets.US_ASCII)
            if (ascii4 == "AVB0") {
                return MagicDetection(
                    kind = FileMagicKind.VBMETA,
                    badge = "VBMETA",
                    detail = "Android Verified Boot metadata (AVB0)"
                )
            }
        }
        val asciiAll = String(bytes, 0, minOf(bytes.size, 128), Charsets.US_ASCII)
        if (asciiAll.contains("MTK_DA_v6")) {
            return MagicDetection(
                kind = FileMagicKind.DA_V6,
                badge = "DA V6",
                detail = "MediaTek Download Agent V6 (MTK_DA_v6)"
            )
        }
        if (asciiAll.contains("MTK_DOWNLOAD_AGENT")) {
            return MagicDetection(
                kind = FileMagicKind.DA_V5,
                badge = "DA V5",
                detail = "MediaTek Download Agent V5 (MTK_DOWNLOAD_AGENT)"
            )
        }
        val lowerName = fileName.lowercase(Locale.US)
        if (lowerName.contains("scatter") ||
            ((lowerName.endsWith(".txt") || lowerName.endsWith(".xml")) &&
                (asciiAll.contains("partition_name") || asciiAll.contains("MT6")))
        ) {
            return MagicDetection(
                kind = FileMagicKind.SCATTER,
                badge = "SCATTER",
                detail = "MediaTek scatter firmware map"
            )
        }
        return MagicDetection(
            kind = FileMagicKind.UNKNOWN,
            badge = when {
                lowerName.endsWith(".auth") -> "AUTH"
                lowerName.endsWith(".img") -> "RAW IMG"
                lowerName.endsWith(".bin") -> "BIN"
                else -> "FILE"
            },
            detail = "No known boot/sparse/AVB/DA header magic"
        )
    }

    fun detectHeaderMagic(file: File): MagicDetection {
        if (!file.isFile || !file.canRead()) {
            return MagicDetection(FileMagicKind.UNKNOWN, "FILE", detail = "Unreadable file")
        }
        return try {
            FileInputStream(file).use { input ->
                val buf = ByteArray(HEADER_READ_BYTES)
                val n = input.read(buf)
                if (n > 0) detectMagicFromBytes(buf.copyOf(n), file.name)
                else MagicDetection(FileMagicKind.UNKNOWN, "EMPTY", detail = "Empty file (0 B)")
            }
        } catch (_: IOException) {
            MagicDetection(FileMagicKind.UNKNOWN, "FILE", detail = "Failed to read header")
        } catch (_: SecurityException) {
            MagicDetection(FileMagicKind.UNKNOWN, "LOCKED", detail = "Permission denied")
        }
    }

    fun detectHeaderMagic(resolver: ContentResolver, uri: Uri, fileName: String): MagicDetection {
        return try {
            resolver.openInputStream(uri)?.use { input ->
                val buf = ByteArray(HEADER_READ_BYTES)
                val n = input.read(buf)
                if (n > 0) detectMagicFromBytes(buf.copyOf(n), fileName)
                else MagicDetection(FileMagicKind.UNKNOWN, "EMPTY", detail = "Empty file (0 B)")
            } ?: MagicDetection(FileMagicKind.UNKNOWN, "FILE", detail = "Could not open stream")
        } catch (_: IOException) {
            MagicDetection(FileMagicKind.UNKNOWN, "FILE", detail = "Failed to read header")
        } catch (_: SecurityException) {
            MagicDetection(FileMagicKind.UNKNOWN, "LOCKED", detail = "Permission denied")
        }
    }

    /**
     * Checks filename vs detected magic to prevent accidental cross-partition flashing.
     */
    fun checkMagicMismatch(fileName: String, magic: MagicDetection): String? {
        val lower = fileName.lowercase(Locale.US)
        return when {
            (lower.contains("recovery") || (lower.contains("boot") && !lower.contains("vendor"))) &&
                magic.kind == FileMagicKind.VENDOR_BOOT ->
                "Name says boot/recovery, header is VNDRBOOT"
            lower.contains("vendor_boot") && magic.kind == FileMagicKind.BOOT_IMG ->
                "Name says vendor_boot, header is ANDROID!"
            lower.contains("vbmeta") && magic.kind != FileMagicKind.VBMETA && magic.kind != FileMagicKind.SPARSE ->
                "Name says vbmeta, header is ${magic.badge} (expected AVB0)"
            magic.kind == FileMagicKind.VBMETA && (lower.contains("boot") || lower.contains("recovery")) ->
                "Header is AVB0 (vbmeta), not a boot/recovery image"
            else -> null
        }
    }

    fun checkPartitionMagicWarning(partition: String, magic: MagicDetection): String? {
        val p = partition.trim().lowercase(Locale.US)
        return when {
            p.startsWith("vendor_boot") && magic.kind != FileMagicKind.VENDOR_BOOT && magic.kind != FileMagicKind.SPARSE ->
                "Partition '$partition' expects VNDRBOOT magic, got ${magic.badge}."
            p.startsWith("vbmeta") && magic.kind != FileMagicKind.VBMETA && magic.kind != FileMagicKind.SPARSE ->
                "Partition '$partition' expects AVB0 magic, got ${magic.badge}."
            (p.startsWith("boot") || p.startsWith("recovery") || p.startsWith("init_boot")) &&
                magic.kind == FileMagicKind.VENDOR_BOOT ->
                "Partition '$partition' expects ANDROID! magic, got VNDRBOOT."
            else -> null
        }
    }

    fun listDirectory(
        dir: File,
        filter: FileFilterKind,
        sort: FileSortMode,
        query: String,
        maxDownloadSizeBytes: Long? = null
    ): Result<List<BrowserFileEntry>> {
        return try {
            val raw = dir.listFiles()
                ?: return Result.failure(IOException("Cannot list directory '${dir.absolutePath}' (permission or missing path)."))
            val q = query.trim().lowercase(Locale.US)
            val entries = mutableListOf<BrowserFileEntry>()
            for (f in raw) {
                val name = f.name
                if (name.startsWith(".") && q.isEmpty()) continue
                if (q.isNotEmpty() && !name.lowercase(Locale.US).contains(q)) continue
                val isDir = f.isDirectory
                if (!isDir && !matchesFilter(name, filter)) continue
                val magic = if (!isDir && shouldInspectHeader(name, f.length())) detectHeaderMagic(f) else null
                val mismatch = if (!isDir && magic != null) {
                    val m = checkMagicMismatch(name, magic)
                    when {
                        m != null -> m
                        maxDownloadSizeBytes != null && maxDownloadSizeBytes > 0L && f.length() > maxDownloadSizeBytes ->
                            "Exceeds max-download-size"
                        else -> null
                    }
                } else null
                entries.add(
                    BrowserFileEntry(
                        path = f.absolutePath,
                        name = name,
                        parentFolder = f.parentFile?.name ?: "",
                        isDirectory = isDir,
                        sizeBytes = if (isDir) 0L else f.length(),
                        lastModifiedMs = f.lastModified(),
                        magic = magic,
                        mismatchWarning = mismatch,
                        uriString = if (isDir) null else Uri.fromFile(f).toString()
                    )
                )
            }
            val comparator = when (sort) {
                FileSortMode.NAME -> compareBy<BrowserFileEntry> { !it.isDirectory }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
                FileSortMode.MODIFIED -> compareBy<BrowserFileEntry> { !it.isDirectory }
                    .thenByDescending { it.lastModifiedMs }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
                FileSortMode.SIZE -> compareBy<BrowserFileEntry> { !it.isDirectory }
                    .thenByDescending { it.sizeBytes }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            }
            Result.success(entries.sortedWith(comparator))
        } catch (se: SecurityException) {
            Result.failure(se)
        } catch (e: IOException) {
            Result.failure(e)
        }
    }

    private fun matchesFilter(name: String, filter: FileFilterKind): Boolean {
        val lower = name.lowercase(Locale.US)
        return when (filter) {
            FileFilterKind.ALL -> true
            FileFilterKind.IMG -> lower.endsWith(".img")
            FileFilterKind.BIN -> lower.endsWith(".bin")
            FileFilterKind.AUTH -> lower.endsWith(".auth") || lower.endsWith(".cert") || lower.endsWith(".cer")
            FileFilterKind.SCATTER -> lower.contains("scatter") && (lower.endsWith(".txt") || lower.endsWith(".xml"))
        }
    }

    private fun shouldInspectHeader(name: String, sizeBytes: Long): Boolean {
        if (sizeBytes <= 0L) return false
        val lower = name.lowercase(Locale.US)
        return lower.endsWith(".img") || lower.endsWith(".bin") || lower.contains("scatter")
    }

    fun computeSha256(file: File): Result<String> = runCatching {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(HASH_CHUNK_BYTES)
        FileInputStream(file).use { input ->
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    }

    fun computeSha256(resolver: ContentResolver, uri: Uri): Result<String> = runCatching {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(HASH_CHUNK_BYTES)
        val input = resolver.openInputStream(uri)
            ?: throw IOException("Could not open URI for SHA-256 hash.")
        input.use { stream ->
            while (true) {
                val n = stream.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Streams vbmeta to a temp cache file and flips AVB0 flags byte 0x7B ONLY on the copy.
     * Original user file on storage is NEVER modified.
     */
    fun createPatchedVbmetaCopy(
        resolver: ContentResolver,
        cacheDir: File,
        sourceUri: Uri,
        sourceName: String,
        disableVerity: Boolean,
        disableVerification: Boolean
    ): Result<File> = runCatching {
        val magic = detectHeaderMagic(resolver, sourceUri, sourceName)
        if (magic.kind != FileMagicKind.VBMETA) {
            throw IOException("Refusing to patch '$sourceName': expected AVB0 magic, found ${magic.badge}.")
        }
        val outFile = File(cacheDir, "vbmeta_patched_tmp.img")
        val flagsByte = (if (disableVerity) 0x01 else 0) or (if (disableVerification) 0x02 else 0)
        val input = resolver.openInputStream(sourceUri)
            ?: throw IOException("Unable to open '$sourceName' for vbmeta patching.")
        input.use { src ->
            FileOutputStream(outFile).use { dst ->
                val buf = ByteArray(HASH_CHUNK_BYTES)
                var totalRead = 0L
                while (true) {
                    val n = src.read(buf)
                    if (n <= 0) break
                    if (totalRead <= 0x7BL && totalRead + n > 0x7BL) {
                        val idx = (0x7BL - totalRead).toInt()
                        val existing = buf[idx].toInt() and 0xFF
                        buf[idx] = (existing or flagsByte).toByte()
                    }
                    dst.write(buf, 0, n)
                    totalRead += n
                }
                if (totalRead <= 0x7BL) {
                    outFile.delete()
                    throw IOException("vbmeta image too small (${totalRead}B) — missing AVB flags offset 0x7B.")
                }
            }
        }
        outFile
    }

    fun saveRecentFile(context: Context, record: RecentFileRecord) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existing = loadRecentFiles(context).filterNot { it.path == record.path && it.uriString == record.uriString }
        val updated = (listOf(record) + existing).take(MAX_RECENTS)
        val arr = JSONArray()
        for (item in updated) {
            arr.put(
                JSONObject()
                    .put("name", item.name)
                    .put("path", item.path)
                    .put("uri", item.uriString)
                    .put("size", item.sizeBytes)
                    .put("magic", item.magicBadge)
                    .put("ts", item.lastUsedMs)
            )
        }
        prefs.edit().putString(KEY_RECENTS, arr.toString()).apply()
    }

    fun loadRecentFiles(context: Context): List<RecentFileRecord> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_RECENTS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<RecentFileRecord>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    RecentFileRecord(
                        name = obj.optString("name"),
                        path = obj.optString("path"),
                        uriString = obj.optString("uri"),
                        sizeBytes = obj.optLong("size"),
                        magicBadge = obj.optString("magic", "FILE"),
                        lastUsedMs = obj.optLong("ts")
                    )
                )
            }
            list.filter { it.name.isNotBlank() }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun clearRecentFiles(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().remove(KEY_RECENTS).apply()
    }
}
