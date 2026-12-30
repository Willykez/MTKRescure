package com.example.core.mtk

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.Locale

data class PreloaderIndexEntry(
    val uriString: String,
    val fileName: String,
    val sizeBytes: Long,
    val sha256Hex: String? = null,
    val category: String, // "EMI Snippet" (<=16KB) vs "Full Preloader" (>16KB)
    val hwCodeHint: String = "",
    val headerTokens: List<String> = emptyList(),
    val hasMmmHeader: Boolean = false,
    val hasFileInfo: Boolean = false
)

data class EmiMatchCandidate(
    val entry: PreloaderIndexEntry,
    val score: Int,
    val rationale: String
)

/**
 * Indexes an external user-selected Preloader/EMI folder (SAF tree or local dir)
 * and ranks candidates against a connected chip `HW_CODE` and scatter `project:` token.
 * Never bundles vendor preloader binaries; all files remain on the user's storage.
 */
class PreloaderEmiMatcher(private val cacheFile: File) {

    @Volatile
    private var entries: List<PreloaderIndexEntry> = emptyList()

    init {
        reload()
    }

    fun getEntries(): List<PreloaderIndexEntry> = entries

    fun getCount(): Int = entries.size

    fun reload() {
        if (!cacheFile.exists()) {
            entries = emptyList()
            return
        }
        runCatching {
            if (cacheFile.length() > MAX_CACHE_BYTES) return
            val root = JSONObject(cacheFile.readText(Charsets.UTF_8))
            val arr = root.optJSONArray("entries") ?: return
            val out = mutableListOf<PreloaderIndexEntry>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val tokensArr = obj.optJSONArray("headerTokens")
                val tokens = buildList {
                    if (tokensArr != null) {
                        for (j in 0 until tokensArr.length()) {
                            tokensArr.optString(j).takeIf { it.isNotBlank() }?.let(::add)
                        }
                    }
                }
                out.add(
                    PreloaderIndexEntry(
                        uriString = obj.optString("uriString"),
                        fileName = obj.optString("fileName"),
                        sizeBytes = obj.optLong("sizeBytes"),
                        sha256Hex = obj.optString("sha256Hex").takeIf { it.isNotBlank() },
                        category = obj.optString("category", categorize(obj.optLong("sizeBytes"))),
                        hwCodeHint = obj.optString("hwCodeHint"),
                        headerTokens = tokens,
                        hasMmmHeader = obj.optBoolean("hasMmmHeader"),
                        hasFileInfo = obj.optBoolean("hasFileInfo")
                    )
                )
            }
            entries = out
        }
    }

    fun clear() {
        if (cacheFile.exists()) runCatching { cacheFile.delete() }
        entries = emptyList()
    }

    /** Indexes a SAF document tree URI safely, handling SecurityException gracefully. */
    fun indexSafTree(resolver: ContentResolver, treeUri: Uri): Result<Int> = runCatching {
        val docId = DocumentsContract.getTreeDocumentId(treeUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        val indexed = mutableListOf<PreloaderIndexEntry>()
        resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext() && indexed.size < MAX_FILES) {
                val mime = if (mimeCol >= 0) cursor.getString(mimeCol).orEmpty() else ""
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
                val name = if (nameCol >= 0) cursor.getString(nameCol).orEmpty() else continue
                val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                val childDocId = if (idCol >= 0) cursor.getString(idCol) else continue
                val childUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childDocId)
                val header = runCatching {
                    resolver.openInputStream(childUri)?.use { stream ->
                        val buf = ByteArray(HEADER_SAMPLE_BYTES)
                        val n = stream.read(buf)
                        if (n > 0) buf.copyOf(n) else ByteArray(0)
                    } ?: ByteArray(0)
                }.getOrDefault(ByteArray(0))
                indexed.add(buildEntry(childUri.toString(), name, size, header))
            }
        }
        save(indexed)
        entries = indexed
        indexed.size
    }

    /** Indexes a local filesystem directory (useful for JVM tests and All Files Access). */
    fun indexLocalDirectory(dir: File): Result<Int> = runCatching {
        require(dir.isDirectory && dir.canRead()) { "Directory is missing or not readable: ${dir.path}" }
        val files = dir.listFiles()?.filter { it.isFile }?.sortedBy { it.name.lowercase(Locale.US) }.orEmpty()
        val indexed = files.take(MAX_FILES).map { f ->
            val header = runCatching {
                FileInputStream(f).use { inp ->
                    val buf = ByteArray(HEADER_SAMPLE_BYTES)
                    val n = inp.read(buf)
                    if (n > 0) buf.copyOf(n) else ByteArray(0)
                }
            }.getOrDefault(ByteArray(0))
            buildEntry(Uri.fromFile(f).toString(), f.name, f.length(), header)
        }
        save(indexed)
        entries = indexed
        indexed.size
    }

    /** Computes SHA-256 lazily for a chosen candidate and updates the cache. */
    fun computeSha256Lazy(resolver: ContentResolver, entry: PreloaderIndexEntry): Result<String> = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        val uri = Uri.parse(entry.uriString)
        val input = if (uri.scheme == "file" && uri.path != null) {
            FileInputStream(File(uri.path!!))
        } else {
            resolver.openInputStream(uri) ?: error("Unable to open stream for ${entry.fileName}")
        }
        input.use { inp ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = inp.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        val hex = digest.digest().joinToString("") { "%02x".format(it) }
        val updated = entries.map { if (it.uriString == entry.uriString) it.copy(sha256Hex = hex) else it }
        entries = updated
        save(updated)
        hex
    }

    /** Ranks indexed candidates by HW_CODE hex/platform name and scatter project token. */
    fun rankMatches(
        hwCodeHex: String? = null,
        chipFamily: String? = null,
        scatterProject: String? = null
    ): List<EmiMatchCandidate> = rankFromEntries(entries, hwCodeHex, chipFamily, scatterProject)

    private fun save(list: List<PreloaderIndexEntry>) {
        cacheFile.parentFile?.mkdirs()
        val arr = JSONArray()
        list.forEach { e ->
            arr.put(
                JSONObject()
                    .put("uriString", e.uriString)
                    .put("fileName", e.fileName)
                    .put("sizeBytes", e.sizeBytes)
                    .put("sha256Hex", e.sha256Hex ?: "")
                    .put("category", e.category)
                    .put("hwCodeHint", e.hwCodeHint)
                    .put("headerTokens", JSONArray(e.headerTokens))
                    .put("hasMmmHeader", e.hasMmmHeader)
                    .put("hasFileInfo", e.hasFileInfo)
            )
        }
        cacheFile.writeText(
            JSONObject().put("schema", "mtkrescue-preloader-index-v1").put("entries", arr).toString(2),
            Charsets.UTF_8
        )
    }

    companion object {
        const val CACHE_FILE_NAME = "preloader_index.json"
        const val EMI_MAX_BYTES = 16 * 1024L
        private const val HEADER_SAMPLE_BYTES = 4096
        private const val MAX_CACHE_BYTES = 2 * 1024 * 1024
        private const val MAX_FILES = 500

        private val HW_NAME_REGEX = Regex("""(mt\d{4}|0x[0-9a-fA-F]{4})""", RegexOption.IGNORE_CASE)
        private val TOKEN_REGEX = Regex("""(preloader_[a-zA-Z0-9_\-]+|FILE_INFO|MTK_BLOADER_INFO_v\d+|MMM)""")

        fun categorize(sizeBytes: Long): String =
            if (sizeBytes in 1..EMI_MAX_BYTES) "EMI Snippet" else "Full Preloader"

        fun buildEntry(uriString: String, fileName: String, sizeBytes: Long, headerSample: ByteArray): PreloaderIndexEntry {
            val ascii = buildString(headerSample.size) {
                for (b in headerSample) {
                    val v = b.toInt() and 0xFF
                    append(if (v in 0x20..0x7E) v.toChar() else ' ')
                }
            }
            val tokens = TOKEN_REGEX.findAll(ascii).map { it.value }.distinct().take(12).toList()
            val hasMmm = headerSample.size >= 3 &&
                headerSample[0] == 0x4D.toByte() && headerSample[1] == 0x4D.toByte() && headerSample[2] == 0x4D.toByte() ||
                ascii.contains("MMM")
            val hasFileInfo = ascii.contains("FILE_INFO")
            val hwHint = HW_NAME_REGEX.find(fileName)?.value?.uppercase(Locale.US)
                ?: HW_NAME_REGEX.find(ascii)?.value?.uppercase(Locale.US).orEmpty()
            return PreloaderIndexEntry(
                uriString = uriString,
                fileName = fileName,
                sizeBytes = sizeBytes,
                category = categorize(sizeBytes),
                hwCodeHint = hwHint,
                headerTokens = tokens,
                hasMmmHeader = hasMmm,
                hasFileInfo = hasFileInfo
            )
        }

        fun rankFromEntries(
            list: List<PreloaderIndexEntry>,
            hwCodeHex: String? = null,
            chipFamily: String? = null,
            scatterProject: String? = null
        ): List<EmiMatchCandidate> {
            val hwNorm = hwCodeHex?.trim()?.lowercase(Locale.US).orEmpty()
            val hwBare = hwNorm.removePrefix("0x")
            val familyTokens = chipFamily?.lowercase(Locale.US)
                ?.split('/', ' ', '-', '_', ',')
                ?.map { it.trim() }
                ?.filter { it.length >= 4 }
                .orEmpty()
            val projNorm = scatterProject?.trim()?.lowercase(Locale.US).orEmpty()

            return list.map { e ->
                val nameLow = e.fileName.lowercase(Locale.US)
                val hintLow = e.hwCodeHint.lowercase(Locale.US)
                val tokenBlob = e.headerTokens.joinToString(" ").lowercase(Locale.US)
                var score = 0
                val reasons = mutableListOf<String>()

                if (hwBare.isNotEmpty() && (nameLow.contains(hwBare) || hintLow.contains(hwBare))) {
                    score += 50
                    reasons.add("HW_CODE $hwCodeHex match")
                }
                val matchedFam = familyTokens.firstOrNull { nameLow.contains(it) || hintLow.contains(it) || tokenBlob.contains(it) }
                if (matchedFam != null) {
                    score += 35
                    reasons.add("SoC family '$matchedFam'")
                }
                if (projNorm.length >= 3 && (nameLow.contains(projNorm) || tokenBlob.contains(projNorm))) {
                    score += 45
                    reasons.add("Project '$scatterProject'")
                }
                if (e.hasMmmHeader || e.hasFileInfo) {
                    score += 10
                    reasons.add("MTK header verified")
                }
                if (e.category == "EMI Snippet") {
                    score += 5
                    reasons.add("Compact EMI snippet")
                }
                if (reasons.isEmpty()) reasons.add("Unmatched — inspect tokens manually")
                EmiMatchCandidate(e, score, reasons.joinToString(" + "))
            }.sortedWith(compareByDescending<EmiMatchCandidate> { it.score }.thenBy { it.entry.fileName.lowercase(Locale.US) })
        }
    }
}
