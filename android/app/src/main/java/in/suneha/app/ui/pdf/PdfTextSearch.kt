package `in`.suneha.app.ui.pdf

import android.graphics.RectF
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import kotlin.math.abs

/**
 * A single search match inside a PDF document.
 * [bounds] contains PDF-point rectangles on API 35+ (from [android.graphics.pdf.PdfRenderer.Page.searchText]);
 * empty on the API 26–34 pure-Kotlin fallback, which highlights the matching page card instead.
 */
data class PdfSearchMatch(
    val pageIndex: Int,
    val matchIndexOnPage: Int,
    val bounds: List<RectF> = emptyList(),
)

/**
 * Extracted per-page normalized text from a PDF file (used for API 26–34 search fallback
 * and for detecting scanned/image-only PDFs).
 */
data class PdfTextIndex(
    val pageTexts: List<String>,
    val hasAnyText: Boolean,
    val isEncrypted: Boolean = false,
)

/**
 * Normalizes whitespace so multi-line or kerning-spaced roll numbers/names match reliably.
 */
fun normalizePdfSearchText(input: String): String {
    if (input.isEmpty()) return ""
    val sb = StringBuilder(input.length)
    var lastWasSpace = true
    for (ch in input) {
        if (ch.isWhitespace() || ch == '\u00A0' || ch == '\u200B') {
            if (!lastWasSpace) {
                sb.append(' ')
                lastWasSpace = true
            }
        } else {
            sb.append(ch)
            lastWasSpace = false
        }
    }
    if (sb.isNotEmpty() && sb[sb.length - 1] == ' ') {
        sb.deleteCharAt(sb.length - 1)
    }
    return sb.toString()
}

/**
 * Finds all non-overlapping case-insensitive matches across a [PdfTextIndex].
 */
fun searchInPdfTextIndex(index: PdfTextIndex, rawQuery: String): List<PdfSearchMatch> {
    val query = normalizePdfSearchText(rawQuery)
    if (query.isEmpty()) return emptyList()
    val results = ArrayList<PdfSearchMatch>()
    for (pageIndex in index.pageTexts.indices) {
        val text = index.pageTexts[pageIndex]
        if (text.isEmpty()) continue
        var start = 0
        var countOnPage = 0
        while (start <= text.length - query.length) {
            val found = text.indexOf(query, startIndex = start, ignoreCase = true)
            if (found < 0) break
            results.add(PdfSearchMatch(pageIndex = pageIndex, matchIndexOnPage = countOnPage))
            countOnPage++
            start = found + query.length
        }
    }
    return results
}

/**
 * Lightweight, zero-dependency pure-Kotlin PDF text extractor for API 26–34 devices.
 *
 * Supports:
 * - Offset-indexed object reading via [RandomAccessFile] (bounded heap on large scanned PDFs)
 * - PDF 1.5+ compressed object streams (`/Type /ObjStm`)
 * - `/FlateDecode` (with PNG predictor support), `/ASCIIHexDecode`, `/ASCII85Decode`
 * - Page tree traversal (`/Root` -> `/Pages` -> `/Kids`) with inherited `/Resources`
 * - Font `/ToUnicode` CMaps (`beginbfchar` / `beginbfrange`) and WinAnsi / `/Differences`
 * - Text operators (`BT`/`ET`, `Tj`, `TJ`, `'`, `"`, `Td`, `TD`, `T*`, `Tm`, `Tf`) and Form XObjects (`/Do`)
 */
object PdfTextExtractor {
    private const val MAX_STREAM_BYTES = 8 * 1024 * 1024
    private const val MAX_RAW_OBJECT_BYTES = 6 * 1024 * 1024
    private const val MAX_OBJSTM_TOTAL_BYTES = 16 * 1024 * 1024
    private const val MAX_FORM_DEPTH = 3

    private val WIN_ANSI_EXTRAS = mapOf(
        0x80 to '\u20AC', 0x82 to '\u201A', 0x83 to '\u0192', 0x84 to '\u201E',
        0x85 to '\u2026', 0x86 to '\u2020', 0x87 to '\u2021', 0x88 to '\u02C6',
        0x89 to '\u2030', 0x8A to '\u0160', 0x8B to '\u2039', 0x8C to '\u0152',
        0x8E to '\u017D', 0x91 to '\u2018', 0x92 to '\u2019', 0x93 to '\u201C',
        0x94 to '\u201D', 0x95 to '\u2022', 0x96 to '\u2013', 0x97 to '\u2014',
        0x98 to '\u02DC', 0x99 to '\u2122', 0x9A to '\u0161', 0x9B to '\u203A',
        0x9C to '\u0153', 0x9E to '\u017E', 0x9F to '\u0178',
    )

    private val GLYPH_NAME_MAP = mapOf(
        "space" to " ", "exclam" to "!", "quotedbl" to "\"", "numbersign" to "#",
        "dollar" to "$", "percent" to "%", "ampersand" to "&", "quotesingle" to "'",
        "parenleft" to "(", "parenright" to ")", "asterisk" to "*", "plus" to "+",
        "comma" to ",", "hyphen" to "-", "minus" to "-", "period" to ".", "slash" to "/",
        "zero" to "0", "one" to "1", "two" to "2", "three" to "3", "four" to "4",
        "five" to "5", "six" to "6", "seven" to "7", "eight" to "8", "nine" to "9",
        "colon" to ":", "semicolon" to ";", "less" to "<", "equal" to "=", "greater" to ">",
        "question" to "?", "at" to "@", "bracketleft" to "[", "backslash" to "\\",
        "bracketright" to "]", "asciicircum" to "^", "underscore" to "_", "grave" to "`",
        "braceleft" to "{", "bar" to "|", "braceright" to "}", "asciitilde" to "~",
        "fi" to "fi", "fl" to "fl", "ff" to "ff", "ffi" to "ffi", "ffl" to "ffl",
        "endash" to "\u2013", "emdash" to "\u2014", "bullet" to "\u2022",
        "quoteleft" to "\u2018", "quoteright" to "\u2019",
        "quotedblleft" to "\u201C", "quotedblright" to "\u201D",
        "ellipsis" to "\u2026", "nbspace" to " ", "nonbreakingspace" to " ",
    )

    fun extract(
        file: File,
        expectedPageCount: Int,
        shouldContinue: () -> Boolean = { true },
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): PdfTextIndex {
        if (!file.exists() || file.length() < 8) {
            return PdfTextIndex(emptyList(), hasAnyText = false)
        }
        return RandomAccessFile(file, "r").use { raf ->
            val reader = PdfFileReader(raf)
            reader.indexObjects(shouldContinue)
            if (!shouldContinue()) {
                return@use PdfTextIndex(emptyList(), hasAnyText = false)
            }
            if (reader.isEncrypted()) {
                return@use PdfTextIndex(emptyList(), hasAnyText = false, isEncrypted = true)
            }
            reader.loadObjectStreams(shouldContinue)
            val pages = reader.resolvePageObjects(expectedPageCount)
            if (pages.isEmpty()) {
                return@use PdfTextIndex(emptyList(), hasAnyText = false)
            }
            val total = pages.size
            val texts = ArrayList<String>(total)
            var hasAnyText = false
            for (i in 0 until total) {
                if (!shouldContinue()) break
                val rawText = reader.extractPageText(pages[i])
                val normalized = normalizePdfSearchText(rawText)
                if (normalized.isNotEmpty()) hasAnyText = true
                texts.add(normalized)
                if (i == total - 1 || i % 3 == 0) {
                    onProgress(i + 1, total)
                }
            }
            PdfTextIndex(pageTexts = texts, hasAnyText = hasAnyText)
        }
    }

    private class RawObj(val dict: String, val streamBytes: ByteArray?)

    private class PdfFontMap(
        val codeUnitLengths: IntArray, // descending, e.g. [2, 1]
        val toUnicode: Map<Long, String>,
        val singleByteDifferences: Map<Int, String>,
        val isTwoByteLikely: Boolean,
    ) {
        fun decode(bytes: ByteArray): String {
            if (bytes.isEmpty()) return ""
            val sb = StringBuilder(bytes.size)
            var i = 0
            while (i < bytes.size) {
                var matched = false
                if (toUnicode.isNotEmpty()) {
                    for (len in codeUnitLengths) {
                        if (i + len <= bytes.size) {
                            val code = packBytes(bytes, i, len)
                            val mapped = toUnicode[code]
                            if (mapped != null) {
                                sb.append(mapped)
                                i += len
                                matched = true
                                break
                            }
                        }
                    }
                    if (!matched && isTwoByteLikely && i + 2 <= bytes.size) {
                        val b0 = bytes[i].toInt() and 0xFF
                        val b1 = bytes[i + 1].toInt() and 0xFF
                        val ch = (b0 shl 8) or b1
                        if (ch in 0x20..0x7E || ch in 0xA0..0x024F || ch in 0x2000..0x206F) {
                            sb.append(ch.toChar())
                        }
                        i += 2
                        continue
                    }
                }
                if (!matched) {
                    val b = bytes[i].toInt() and 0xFF
                    val diff = singleByteDifferences[b]
                    if (diff != null) {
                        sb.append(diff)
                    } else if (b in 0x20..0x7E) {
                        sb.append(b.toChar())
                    } else if (b in 0x80..0x9F) {
                        WIN_ANSI_EXTRAS[b]?.let { sb.append(it) }
                    } else if (b in 0xA0..0xFF) {
                        sb.append(b.toChar())
                    } else if (b == 0x09 || b == 0x0A || b == 0x0D) {
                        sb.append(' ')
                    }
                    i++
                }
            }
            return sb.toString()
        }

        private fun packBytes(bytes: ByteArray, offset: Int, len: Int): Long {
            var code = 0L
            for (k in 0 until len) {
                code = (code shl 8) or (bytes[offset + k].toLong() and 0xFFL)
            }
            return code
        }
    }

    private class PageSpec(
        val dict: String,
        val inheritedResources: String?,
    )

    private class PdfFileReader(private val raf: RandomAccessFile) {
        private val fileLength = raf.length()
        private val objectOffsets = HashMap<Int, Long>()
        private val unpackedObjects = HashMap<Int, String>()
        private val fontCache = HashMap<Int, PdfFontMap>()
        private var rootObjNum: Int? = null
        private var encryptedFlag: Boolean = false

        fun isEncrypted(): Boolean = encryptedFlag

        /**
         * Scans the file for indirect object definitions (`N G obj`) while skipping over
         * binary `stream ... endstream` payloads so embedded images don't pollute the index.
         */
        fun indexObjects(shouldContinue: () -> Boolean) {
            val data = ByteArray(128 * 1024)
            var filePos = 0L
            var valid = 0
            var bufPos = 0

            // Inspect tail first for trailer /Root and /Encrypt
            inspectTrailerTail()

            fun ensureBytes(minNeeded: Int): Boolean {
                if (valid - bufPos >= minNeeded) return true
                val remaining = valid - bufPos
                if (remaining > 0 && bufPos > 0) {
                    System.arraycopy(data, bufPos, data, 0, remaining)
                }
                valid = remaining
                bufPos = 0
                while (valid < data.size && filePos < fileLength) {
                    val toRead = minOf((data.size - valid).toLong(), fileLength - filePos).toInt()
                    val read = raf.read(data, valid, toRead)
                    if (read <= 0) break
                    valid += read
                    filePos += read
                }
                return valid - bufPos >= minNeeded
            }

            fun currentFileOffset(): Long = filePos - (valid - bufPos)

            raf.seek(0L)
            while (ensureBytes(1)) {
                if (!shouldContinue()) return
                val b = data[bufPos].toInt() and 0xFF

                // Fast check for "stream" keyword to skip binary content
                if (b == 's'.code && ensureBytes(7) &&
                    matchesAscii(data, bufPos, "stream") &&
                    (data[bufPos + 6] == '\n'.code.toByte() || data[bufPos + 6] == '\r'.code.toByte())
                ) {
                    val prev = if (bufPos > 0) data[bufPos - 1].toInt() and 0xFF else ' '.code
                    if (isPdfDelimiter(prev) || prev == '>'.code || prev == ' '.code) {
                        bufPos += 6
                        if (ensureBytes(1) && data[bufPos] == '\r'.code.toByte()) bufPos++
                        if (ensureBytes(1) && data[bufPos] == '\n'.code.toByte()) bufPos++
                        // Scan forward for "endstream"
                        skipToEndStream(
                            ensureBytes = ::ensureBytes,
                            getBuf = { data },
                            getPos = { bufPos },
                            setPos = { bufPos = it },
                            getValid = { valid },
                        )
                        continue
                    }
                }

                // Check for indirect object header: "<objNum> <gen> obj"
                if (b in '0'.code..'9'.code) {
                    val prev = if (bufPos > 0) data[bufPos - 1].toInt() and 0xFF else '\n'.code
                    if (prev == '\n'.code || prev == '\r'.code || prev == ' '.code || prev == '\t'.code || prev == 0) {
                        ensureBytes(32)
                        val parsed = tryParseObjHeader(data, bufPos, valid)
                        if (parsed != null) {
                            val (objNum, headerLen) = parsed
                            objectOffsets[objNum] = currentFileOffset() + headerLen
                            bufPos += headerLen
                            continue
                        }
                    }
                }

                bufPos++
            }
        }

        private fun skipToEndStream(
            ensureBytes: (Int) -> Boolean,
            getBuf: () -> ByteArray,
            getPos: () -> Int,
            setPos: (Int) -> Unit,
            getValid: () -> Int,
        ) {
            val needle = "endstream".toByteArray(Charsets.US_ASCII)
            while (ensureBytes(needle.size)) {
                val buf = getBuf()
                var p = getPos()
                val limit = getValid() - needle.size
                var found = false
                while (p <= limit) {
                    if (buf[p] == needle[0] && matchesAscii(buf, p, "endstream")) {
                        val before = if (p > 0) buf[p - 1].toInt() and 0xFF else '\n'.code
                        val after = if (p + needle.size < getValid()) buf[p + needle.size].toInt() and 0xFF else '\n'.code
                        if ((before == '\n'.code || before == '\r'.code || before == ' '.code || before == '\t'.code) &&
                            isPdfDelimiter(after)
                        ) {
                            setPos(p + needle.size)
                            found = true
                            break
                        }
                    }
                    p++
                }
                if (found) return
                setPos(maxOf(getPos(), limit + 1))
            }
            setPos(getValid())
        }

        private fun inspectTrailerTail() {
            val tailSize = minOf(fileLength, 65536L).toInt()
            val tail = ByteArray(tailSize)
            raf.seek(fileLength - tailSize)
            raf.readFully(tail)
            val tailStr = String(tail, Charsets.ISO_8859_1)

            // Traditional trailer
            val lastTrailer = tailStr.lastIndexOf("trailer")
            if (lastTrailer >= 0) {
                val sub = tailStr.substring(lastTrailer)
                if (sub.contains("/Encrypt")) encryptedFlag = true
                parseIndirectRef(sub, "/Root")?.let { rootObjNum = it }
            }

            // PDF 1.5+ cross-reference stream (/Type /XRef) may hold /Root and /Encrypt
            if (rootObjNum == null || !encryptedFlag) {
                val xrefIdx = tailStr.lastIndexOf("/XRef")
                if (xrefIdx >= 0) {
                    val start = maxOf(0, tailStr.lastIndexOf("<<", xrefIdx))
                    val end = tailStr.indexOf(">>", xrefIdx).let { if (it < 0) tailStr.length else it + 2 }
                    val dict = tailStr.substring(start, end)
                    if (dict.contains("/Encrypt")) encryptedFlag = true
                    if (rootObjNum == null) {
                        parseIndirectRef(dict, "/Root")?.let { rootObjNum = it }
                    }
                }
            }
        }

        fun loadObjectStreams(shouldContinue: () -> Boolean) {
            var totalUnpacked = 0
            // Iterate snapshot of offsets since we only read dictionary prefixes
            for ((_, offset) in objectOffsets) {
                if (!shouldContinue()) return
                if (totalUnpacked >= MAX_OBJSTM_TOTAL_BYTES) break
                val prefix = readAsciiSlice(offset, 512)
                if (!prefix.contains("/ObjStm")) continue
                val obj = readObjectAtOffset(offset) ?: continue
                if (!isObjType(obj.dict, "ObjStm")) continue
                val rawStream = obj.streamBytes ?: continue
                val decoded = decodeStream(obj.dict, rawStream) ?: continue
                if (decoded.size > MAX_STREAM_BYTES) continue
                val n = parseIntEntry(obj.dict, "/N") ?: continue
                val first = parseIntEntry(obj.dict, "/First") ?: continue
                if (n <= 0 || first <= 0 || first >= decoded.size) continue
                totalUnpacked += decoded.size

                val header = String(decoded, 0, first, Charsets.ISO_8859_1)
                val nums = header.trim().split(Regex("\\s+"))
                if (nums.size < n * 2) continue
                val pairs = ArrayList<Pair<Int, Int>>(n)
                for (i in 0 until n) {
                    val id = nums[i * 2].toIntOrNull() ?: continue
                    val relOffset = nums[i * 2 + 1].toIntOrNull() ?: continue
                    pairs.add(id to relOffset)
                }
                for (i in pairs.indices) {
                    val (id, relStart) = pairs[i]
                    val start = first + relStart
                    val end = if (i + 1 < pairs.size) first + pairs[i + 1].second else decoded.size
                    if (start in 0..decoded.size && end in start..decoded.size) {
                        // Do not overwrite top-level incremental override objects
                        if (!objectOffsets.containsKey(id)) {
                            unpackedObjects[id] = String(decoded, start, end - start, Charsets.ISO_8859_1)
                        }
                    }
                }
            }
        }

        private fun getObject(objNum: Int): RawObj? {
            val offset = objectOffsets[objNum]
            if (offset != null) {
                return readObjectAtOffset(offset)
            }
            val unpacked = unpackedObjects[objNum] ?: return null
            return RawObj(unpacked, null)
        }

        private fun getObjectDict(objNum: Int): String? {
            val unpacked = unpackedObjects[objNum]
            if (unpacked != null) return unpacked
            val offset = objectOffsets[objNum] ?: return null
            val prefix = readAsciiSlice(offset, 8192)
            val endObjIdx = prefix.indexOf("endobj")
            val streamIdx = findStreamKeyword(prefix)
            val limit = listOf(endObjIdx, streamIdx).filter { it >= 0 }.minOrNull() ?: prefix.length
            return prefix.substring(0, limit)
        }

        private fun readObjectAtOffset(offset: Long): RawObj? {
            if (offset < 0 || offset >= fileLength) return null
            val maxRead = minOf(MAX_RAW_OBJECT_BYTES.toLong(), fileLength - offset).toInt()
            // Read prefix first to inspect dict and /Length without pulling huge images into heap
            val initialSize = minOf(maxRead, 16384)
            val initial = readBytes(offset, initialSize)
            val initialStr = String(initial, Charsets.ISO_8859_1)

            val streamPos = findStreamKeyword(initialStr)
            if (streamPos < 0) {
                val endIdx = initialStr.indexOf("endobj")
                if (endIdx >= 0) {
                    return RawObj(initialStr.substring(0, endIdx), null)
                }
                // Larger dict without stream
                val biggerSize = minOf(maxRead, 131072)
                val biggerStr = String(readBytes(offset, biggerSize), Charsets.ISO_8859_1)
                val sPos = findStreamKeyword(biggerStr)
                if (sPos < 0) {
                    val eIdx = biggerStr.indexOf("endobj")
                    return RawObj(if (eIdx >= 0) biggerStr.substring(0, eIdx) else biggerStr, null)
                }
                return readStreamObject(offset, biggerStr, sPos)
            }
            return readStreamObject(offset, initialStr, streamPos)
        }

        private fun readStreamObject(offset: Long, headerStr: String, streamPos: Int): RawObj? {
            val dict = headerStr.substring(0, streamPos)
            // Skip image streams completely so we never allocate huge JPEG/JP2 buffers
            if (dict.contains("/Subtype") && (dict.contains("/Image"))) {
                return RawObj(dict, null)
            }
            var dataStartRel = streamPos + 6 // "stream".length
            if (dataStartRel < headerStr.length && headerStr[dataStartRel] == '\r') dataStartRel++
            if (dataStartRel < headerStr.length && headerStr[dataStartRel] == '\n') dataStartRel++
            val dataStartAbs = offset + dataStartRel
            if (dataStartAbs >= fileLength) return RawObj(dict, null)

            val declaredLength = resolveLength(dict)
            if (declaredLength != null && declaredLength in 0..MAX_RAW_OBJECT_BYTES &&
                dataStartAbs + declaredLength <= fileLength
            ) {
                return RawObj(dict, readBytes(dataStartAbs, declaredLength))
            }
            // Fallback: read up to MAX_RAW_OBJECT_BYTES and locate endstream
            val avail = minOf(MAX_RAW_OBJECT_BYTES.toLong(), fileLength - dataStartAbs).toInt()
            val buf = readBytes(dataStartAbs, avail)
            val endStream = findEndStreamIndex(buf)
            val slice = if (endStream >= 0) buf.copyOfRange(0, endStream) else return RawObj(dict, null)
            return RawObj(dict, slice)
        }

        private fun resolveLength(dict: String): Int? {
            val indirect = parseIndirectRef(dict, "/Length")
            if (indirect != null) {
                val lenDict = getObjectDict(indirect)?.trim() ?: return null
                return lenDict.takeWhile { it.isDigit() }.toIntOrNull()
            }
            return parseIntEntry(dict, "/Length")
        }

        fun resolvePageObjects(expectedPageCount: Int): List<PageSpec> {
            val rootDict = rootObjNum?.let { getObjectDict(it) }
                ?: findObjectWithType("Catalog")?.let { getObjectDict(it) }
            val pagesRootId = rootDict?.let { parseIndirectRef(it, "/Pages") }

            val collected = ArrayList<PageSpec>(maxOf(expectedPageCount, 16))
            if (pagesRootId != null) {
                val visited = HashSet<Int>()
                walkPageTree(pagesRootId, inheritedResources = null, visited = visited, out = collected)
            }
            if (collected.isNotEmpty()) return collected

            // Fallback: scan all /Type /Page objects ordered by object number
            val pageIds = ArrayList<Int>()
            for (id in objectOffsets.keys.sorted()) {
                val dict = getObjectDict(id) ?: continue
                if (isObjType(dict, "Page")) pageIds.add(id)
            }
            for (id in unpackedObjects.keys.sorted()) {
                val dict = unpackedObjects[id] ?: continue
                if (isObjType(dict, "Page")) pageIds.add(id)
            }
            return pageIds.distinct().mapNotNull { id ->
                getObjectDict(id)?.let { PageSpec(it, null) }
            }
        }

        private fun findObjectWithType(typeName: String): Int? {
            for ((id, text) in unpackedObjects) {
                if (isObjType(text, typeName)) return id
            }
            for (id in objectOffsets.keys) {
                val dict = getObjectDict(id) ?: continue
                if (isObjType(dict, typeName)) return id
            }
            return null
        }

        private fun walkPageTree(
            nodeId: Int,
            inheritedResources: String?,
            visited: MutableSet<Int>,
            out: MutableList<PageSpec>,
        ) {
            if (!visited.add(nodeId)) return
            val dict = getObjectDict(nodeId) ?: return
            val nodeResources = extractResourcesDict(dict) ?: inheritedResources
            if (isObjType(dict, "Page")) {
                out.add(PageSpec(dict, nodeResources))
                return
            }
            val kids = parseIndirectRefArray(dict, "/Kids")
            for (kidId in kids) {
                walkPageTree(kidId, nodeResources, visited, out)
            }
        }

        private fun extractResourcesDict(dict: String): String? {
            val indirect = parseIndirectRef(dict, "/Resources")
            if (indirect != null) return getObjectDict(indirect)
            return extractInlineDict(dict, "/Resources")
        }

        fun extractPageText(spec: PageSpec): String {
            val contentIds = parseContentsRefs(spec.dict)
            if (contentIds.isEmpty()) return ""
            val combined = ByteArrayOutputStream()
            for (cid in contentIds) {
                val obj = getObject(cid) ?: continue
                val stream = obj.streamBytes ?: continue
                val decoded = decodeStream(obj.dict, stream) ?: continue
                if (combined.size() + decoded.size > MAX_STREAM_BYTES) break
                combined.write(decoded)
                combined.write('\n'.code)
            }
            val contentBytes = combined.toByteArray()
            if (contentBytes.isEmpty()) return ""

            val resources = extractResourcesDict(spec.dict) ?: spec.inheritedResources
            val fonts = loadFonts(resources)
            val xObjects = parseNameRefMap(resources, "/XObject")
            val out = StringBuilder()
            parseContentStream(contentBytes, fonts, xObjects, out, depth = 0)
            return out.toString()
        }

        private fun parseContentsRefs(pageDict: String): List<Int> {
            val single = parseIndirectRef(pageDict, "/Contents")
            if (single != null) return listOf(single)
            return parseIndirectRefArray(pageDict, "/Contents")
        }

        private fun loadFonts(resourcesDict: String?): Map<String, PdfFontMap> {
            if (resourcesDict == null) return emptyMap()
            val fontRefs = parseNameRefMap(resourcesDict, "/Font")
            if (fontRefs.isEmpty()) return emptyMap()
            val result = HashMap<String, PdfFontMap>(fontRefs.size)
            for ((name, objNum) in fontRefs) {
                val cached = fontCache[objNum]
                if (cached != null) {
                    result[name] = cached
                } else {
                    val fontMap = buildFontMap(objNum)
                    fontCache[objNum] = fontMap
                    result[name] = fontMap
                }
            }
            return result
        }

        private fun buildFontMap(fontObjNum: Int): PdfFontMap {
            val dict = getObjectDict(fontObjNum) ?: return PdfFontMap(intArrayOf(1), emptyMap(), emptyMap(), false)
            val toUnicodeMap = HashMap<Long, String>()
            val codeLens = LinkedHashSet<Int>()
            val toUnicodeRef = parseIndirectRef(dict, "/ToUnicode")
            if (toUnicodeRef != null) {
                val obj = getObject(toUnicodeRef)
                val decoded = obj?.streamBytes?.let { decodeStream(obj.dict, it) }
                if (decoded != null) {
                    parseToUnicodeCMap(String(decoded, Charsets.ISO_8859_1), toUnicodeMap, codeLens)
                }
            }
            val diffs = parseEncodingDifferences(dict)
            val isTwoByte = dict.contains("/Identity-H") ||
                dict.contains("/Identity-V") ||
                dict.contains("/Type0") ||
                codeLens.any { it >= 2 }
            val sortedLens = if (codeLens.isEmpty()) {
                intArrayOf(2, 1)
            } else {
                codeLens.sortedDescending().toIntArray()
            }
            return PdfFontMap(sortedLens, toUnicodeMap, diffs, isTwoByte)
        }

        private fun parseEncodingDifferences(fontDict: String): Map<Int, String> {
            val encDict = parseIndirectRef(fontDict, "/Encoding")?.let { getObjectDict(it) }
                ?: extractInlineDict(fontDict, "/Encoding")
                ?: return emptyMap()
            val diffIdx = encDict.indexOf("/Differences")
            if (diffIdx < 0) return emptyMap()
            val arrStart = encDict.indexOf('[', diffIdx)
            val arrEnd = encDict.indexOf(']', arrStart + 1)
            if (arrStart < 0 || arrEnd < 0) return emptyMap()
            val body = encDict.substring(arrStart + 1, arrEnd)
            val map = HashMap<Int, String>()
            var code = 0
            val tokenRegex = Regex("/([A-Za-z0-9._-]+)|(\\d+)")
            for (m in tokenRegex.findAll(body)) {
                val num = m.groupValues[2]
                val glyph = m.groupValues[1]
                if (num.isNotEmpty()) {
                    code = num.toIntOrNull() ?: 0
                } else if (glyph.isNotEmpty()) {
                    val mapped = glyphNameToText(glyph)
                    if (mapped != null) map[code] = mapped
                    code++
                }
            }
            return map
        }

        private fun glyphNameToText(name: String): String? {
            GLYPH_NAME_MAP[name]?.let { return it }
            if (name.length == 1) return name
            if (name.startsWith("uni") && name.length == 7) {
                val cp = name.substring(3).toIntOrNull(16) ?: return null
                return cp.toChar().toString()
            }
            return null
        }

        private fun parseToUnicodeCMap(
            cmap: String,
            out: MutableMap<Long, String>,
            codeLens: MutableSet<Int>,
        ) {
            // begincodespacerange
            val csRegex = Regex("begincodespacerange(.*?)endcodespacerange", RegexOption.DOT_MATCHES_ALL)
            val hexPair = Regex("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>")
            for (block in csRegex.findAll(cmap)) {
                for (m in hexPair.findAll(block.groupValues[1])) {
                    val len = m.groupValues[1].length / 2
                    if (len in 1..4) codeLens.add(len)
                }
            }

            // beginbfchar
            val charRegex = Regex("beginbfchar(.*?)endbfchar", RegexOption.DOT_MATCHES_ALL)
            for (block in charRegex.findAll(cmap)) {
                for (m in hexPair.findAll(block.groupValues[1])) {
                    val srcHex = m.groupValues[1]
                    val dstHex = m.groupValues[2]
                    val len = srcHex.length / 2
                    if (len in 1..4) codeLens.add(len)
                    val src = srcHex.toLongOrNull(16) ?: continue
                    val dst = hexToUtf16String(dstHex)
                    if (dst.isNotEmpty()) out[src] = dst
                }
            }

            // beginbfrange: <start> <end> <dstStart>  OR  <start> <end> [ <d1> <d2> ... ]
            val rangeRegex = Regex("beginbfrange(.*?)endbfrange", RegexOption.DOT_MATCHES_ALL)
            val rangeLineRegex = Regex("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>\\s*(<([0-9A-Fa-f]+)>|\\[([^\\]]*)\\])")
            val singleHex = Regex("<([0-9A-Fa-f]+)>")
            for (block in rangeRegex.findAll(cmap)) {
                for (m in rangeLineRegex.findAll(block.groupValues[1])) {
                    val startHex = m.groupValues[1]
                    val endHex = m.groupValues[2]
                    val len = startHex.length / 2
                    if (len in 1..4) codeLens.add(len)
                    val start = startHex.toLongOrNull(16) ?: continue
                    val end = endHex.toLongOrNull(16) ?: continue
                    if (end < start || end - start > 4096) continue

                    val directDst = m.groupValues[4]
                    val arrayDst = m.groupValues[5]
                    if (directDst.isNotEmpty()) {
                        var dstCode = directDst.toLongOrNull(16) ?: continue
                        val dstByteLen = maxOf(2, directDst.length)
                        for (code in start..end) {
                            val padded = dstCode.toString(16).padStart(dstByteLen, '0')
                            val str = hexToUtf16String(padded)
                            if (str.isNotEmpty()) out[code] = str
                            dstCode++
                        }
                    } else if (arrayDst.isNotEmpty()) {
                        var code = start
                        for (item in singleHex.findAll(arrayDst)) {
                            if (code > end) break
                            val str = hexToUtf16String(item.groupValues[1])
                            if (str.isNotEmpty()) out[code] = str
                            code++
                        }
                    }
                }
            }
        }

        private fun hexToUtf16String(rawHex: String): String {
            val hex = if (rawHex.length % 2 != 0) "0$rawHex" else rawHex
            val bytes = ByteArray(hex.length / 2)
            for (i in bytes.indices) {
                bytes[i] = hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
            return if (bytes.size >= 2 && bytes.size % 2 == 0) {
                String(bytes, Charsets.UTF_16BE)
            } else {
                String(bytes, Charsets.ISO_8859_1)
            }
        }

        private fun parseNameRefMap(resourcesDict: String?, key: String): Map<String, Int> {
            if (resourcesDict == null) return emptyMap()
            val subDict = parseIndirectRef(resourcesDict, key)?.let { getObjectDict(it) }
                ?: extractInlineDict(resourcesDict, key)
                ?: return emptyMap()
            val map = HashMap<String, Int>()
            val regex = Regex("/([^\\s/()<>\\[\\]{}%]+)\\s+(\\d+)\\s+\\d+\\s+R")
            for (m in regex.findAll(subDict)) {
                val id = m.groupValues[2].toIntOrNull() ?: continue
                map[m.groupValues[1]] = id
            }
            return map
        }

        private fun parseContentStream(
            data: ByteArray,
            fonts: Map<String, PdfFontMap>,
            xObjects: Map<String, Int>,
            out: StringBuilder,
            depth: Int,
        ) {
            if (depth > MAX_FORM_DEPTH) return
            val operands = ArrayList<Any>(8)
            var currentFont: PdfFontMap? = null
            var lastTy = Float.NaN
            var currentTy = 0f
            var i = 0
            val len = data.size

            fun appendSeparator(ch: Char) {
                if (out.isNotEmpty() && out[out.length - 1] != ch && out[out.length - 1] != '\n') {
                    out.append(ch)
                }
            }

            fun decodeBytes(bytes: ByteArray): String {
                val f = currentFont
                return if (f != null) {
                    f.decode(bytes)
                } else {
                    buildString(bytes.size) {
                        for (b in bytes) {
                            val v = b.toInt() and 0xFF
                            if (v in 0x20..0x7E) append(v.toChar())
                            else if (v in 0xA0..0xFF) append(v.toChar())
                        }
                    }
                }
            }

            while (i < len) {
                val c = data[i].toInt() and 0xFF
                when {
                    c <= 32 -> i++
                    c == '%'.code -> {
                        while (i < len && data[i] != '\n'.code.toByte() && data[i] != '\r'.code.toByte()) i++
                    }
                    c == '('.code -> {
                        val (bytes, nextIdx) = readLiteralString(data, i)
                        operands.add(bytes)
                        i = nextIdx
                    }
                    c == '<'.code -> {
                        if (i + 1 < len && data[i + 1] == '<'.code.toByte()) {
                            i += 2
                            var nest = 1
                            while (i + 1 < len && nest > 0) {
                                if (data[i] == '<'.code.toByte() && data[i + 1] == '<'.code.toByte()) {
                                    nest++; i += 2
                                } else if (data[i] == '>'.code.toByte() && data[i + 1] == '>'.code.toByte()) {
                                    nest--; i += 2
                                } else i++
                            }
                        } else {
                            val (bytes, nextIdx) = readHexString(data, i)
                            operands.add(bytes)
                            i = nextIdx
                        }
                    }
                    c == '['.code -> {
                        val (arr, nextIdx) = readArray(data, i)
                        operands.add(arr)
                        i = nextIdx
                    }
                    c == '/'.code -> {
                        val start = i + 1
                        var j = start
                        while (j < len && !isPdfDelimiter(data[j].toInt() and 0xFF)) j++
                        operands.add("/" + String(data, start, j - start, Charsets.ISO_8859_1))
                        i = j
                    }
                    c == '-'.code || c == '+'.code || c == '.'.code || c in '0'.code..'9'.code -> {
                        val start = i
                        i++
                        while (i < len) {
                            val ch = data[i].toInt() and 0xFF
                            if (ch in '0'.code..'9'.code || ch == '.'.code || ch == 'e'.code || ch == 'E'.code || ch == '-'.code || ch == '+'.code) {
                                i++
                            } else break
                        }
                        operands.add(String(data, start, i - start, Charsets.ISO_8859_1).toFloatOrNull() ?: 0f)
                    }
                    else -> {
                        val start = i
                        while (i < len && !isPdfDelimiter(data[i].toInt() and 0xFF)) i++
                        val op = String(data, start, i - start, Charsets.ISO_8859_1)
                        when (op) {
                            "Tf" -> {
                                if (operands.size >= 2) {
                                    val fontKey = (operands[operands.size - 2] as? String)?.removePrefix("/")
                                    if (fontKey != null) currentFont = fonts[fontKey]
                                }
                            }
                            "Td", "TD" -> {
                                if (operands.size >= 2) {
                                    val dy = operands[operands.size - 1] as? Float ?: 0f
                                    currentTy += dy
                                    if (abs(dy) > 1.0f) {
                                        appendSeparator('\n')
                                    } else {
                                        val dx = operands[operands.size - 2] as? Float ?: 0f
                                        if (dx > 2.0f) appendSeparator(' ')
                                    }
                                    lastTy = currentTy
                                }
                            }
                            "Tm" -> {
                                if (operands.size >= 6) {
                                    val ty = operands[operands.size - 1] as? Float ?: 0f
                                    if (!lastTy.isNaN() && abs(ty - lastTy) > 1.0f) {
                                        appendSeparator('\n')
                                    } else if (!lastTy.isNaN()) {
                                        appendSeparator(' ')
                                    }
                                    currentTy = ty
                                    lastTy = ty
                                }
                            }
                            "T*", "'" -> {
                                appendSeparator('\n')
                                if (op == "'") {
                                    (operands.lastOrNull() as? ByteArray)?.let { out.append(decodeBytes(it)) }
                                }
                            }
                            "\"" -> {
                                appendSeparator('\n')
                                (operands.lastOrNull() as? ByteArray)?.let { out.append(decodeBytes(it)) }
                            }
                            "Tj" -> {
                                (operands.lastOrNull() as? ByteArray)?.let { out.append(decodeBytes(it)) }
                            }
                            "TJ" -> {
                                val arr = operands.lastOrNull() as? List<*>
                                if (arr != null) {
                                    for (item in arr) {
                                        when (item) {
                                            is ByteArray -> out.append(decodeBytes(item))
                                            is Float -> if (item < -120f) appendSeparator(' ')
                                        }
                                    }
                                }
                            }
                            "ET" -> {
                                appendSeparator('\n')
                                lastTy = Float.NaN
                            }
                            "Do" -> {
                                val xObjName = (operands.lastOrNull() as? String)?.removePrefix("/")
                                val xObjId = xObjName?.let { xObjects[it] }
                                if (xObjId != null) {
                                    val xObj = getObject(xObjId)
                                    if (xObj != null && xObj.dict.contains("/Form") && xObj.streamBytes != null) {
                                        val formBytes = decodeStream(xObj.dict, xObj.streamBytes)
                                        if (formBytes != null && formBytes.size <= MAX_STREAM_BYTES) {
                                            val formRes = extractResourcesDict(xObj.dict)
                                            val formFonts = if (formRes != null) fonts + loadFonts(formRes) else fonts
                                            val formXObjs = if (formRes != null) xObjects + parseNameRefMap(formRes, "/XObject") else xObjects
                                            parseContentStream(formBytes, formFonts, formXObjs, out, depth + 1)
                                            appendSeparator('\n')
                                        }
                                    }
                                }
                            }
                        }
                        operands.clear()
                    }
                }
            }
        }

        private fun readLiteralString(data: ByteArray, startIdx: Int): Pair<ByteArray, Int> {
            val out = ByteArrayOutputStream()
            var i = startIdx + 1
            var depth = 1
            while (i < data.size && depth > 0) {
                val b = data[i].toInt() and 0xFF
                if (b == '\\'.code && i + 1 < data.size) {
                    i++
                    when (val esc = data[i].toInt() and 0xFF) {
                        'n'.code -> out.write('\n'.code)
                        'r'.code -> out.write('\r'.code)
                        't'.code -> out.write('\t'.code)
                        'b'.code -> out.write('\b'.code)
                        'f'.code -> out.write('\u000C'.code)
                        '('.code, ')'.code, '\\'.code -> out.write(esc)
                        '\r'.code -> if (i + 1 < data.size && data[i + 1] == '\n'.code.toByte()) i++
                        '\n'.code -> {}
                        in '0'.code..'7'.code -> {
                            var oct = esc - '0'.code
                            var digits = 1
                            while (digits < 3 && i + 1 < data.size) {
                                val next = data[i + 1].toInt() and 0xFF
                                if (next in '0'.code..'7'.code) {
                                    oct = oct * 8 + (next - '0'.code)
                                    i++
                                    digits++
                                } else break
                            }
                            out.write(oct and 0xFF)
                        }
                        else -> out.write(esc)
                    }
                } else if (b == '('.code) {
                    depth++
                    out.write(b)
                } else if (b == ')'.code) {
                    depth--
                    if (depth > 0) out.write(b)
                } else {
                    out.write(b)
                }
                i++
            }
            return out.toByteArray() to i
        }

        private fun readHexString(data: ByteArray, startIdx: Int): Pair<ByteArray, Int> {
            val hex = StringBuilder()
            var i = startIdx + 1
            while (i < data.size) {
                val ch = data[i].toInt() and 0xFF
                i++
                if (ch == '>'.code) break
                if (ch in '0'.code..'9'.code || ch in 'A'.code..'F'.code || ch in 'a'.code..'f'.code) {
                    hex.append(ch.toChar())
                }
            }
            if (hex.length % 2 != 0) hex.append('0')
            val bytes = ByteArray(hex.length / 2)
            for (k in bytes.indices) {
                bytes[k] = hex.substring(k * 2, k * 2 + 2).toInt(16).toByte()
            }
            return bytes to i
        }

        private fun readArray(data: ByteArray, startIdx: Int): Pair<List<Any>, Int> {
            val items = ArrayList<Any>()
            var i = startIdx + 1
            while (i < data.size) {
                val c = data[i].toInt() and 0xFF
                when {
                    c <= 32 -> i++
                    c == ']'.code -> return items to (i + 1)
                    c == '('.code -> {
                        val (bytes, next) = readLiteralString(data, i)
                        items.add(bytes)
                        i = next
                    }
                    c == '<'.code -> {
                        val (bytes, next) = readHexString(data, i)
                        items.add(bytes)
                        i = next
                    }
                    c == '-'.code || c == '+'.code || c == '.'.code || c in '0'.code..'9'.code -> {
                        val start = i
                        i++
                        while (i < data.size) {
                            val ch = data[i].toInt() and 0xFF
                            if (ch in '0'.code..'9'.code || ch == '.'.code) i++ else break
                        }
                        items.add(String(data, start, i - start, Charsets.ISO_8859_1).toFloatOrNull() ?: 0f)
                    }
                    else -> i++
                }
            }
            return items to i
        }

        private fun decodeStream(dict: String, raw: ByteArray): ByteArray? {
            val filters = parseFilters(dict)
            if (filters.isEmpty()) return raw
            var current = raw
            for (filter in filters) {
                current = when (filter) {
                    "FlateDecode", "Fl" -> {
                        val inflated = inflateBytes(current) ?: return null
                        val predictor = parseIntEntry(dict, "/Predictor") ?: 1
                        val columns = parseIntEntry(dict, "/Columns") ?: 1
                        if (predictor in 10..15 && columns > 0) {
                            applyPngPredictor(inflated, columns) ?: inflated
                        } else inflated
                    }
                    "ASCIIHexDecode", "AHx" -> decodeAsciiHex(current)
                    "ASCII85Decode", "A85" -> decodeAscii85(current) ?: return null
                    else -> return null
                }
                if (current.size > MAX_STREAM_BYTES) return null
            }
            return current
        }

        private fun parseFilters(dict: String): List<String> {
            val idx = dict.indexOf("/Filter")
            if (idx < 0) return emptyList()
            val after = dict.substring(idx + 7).trimStart()
            if (after.startsWith("/")) {
                val name = after.substring(1).takeWhile { !isPdfDelimiter(it.code) }
                return listOf(name)
            }
            if (after.startsWith("[")) {
                val end = after.indexOf(']')
                if (end < 0) return emptyList()
                return Regex("/([^\\s/()<>\\[\\]{}%]+)").findAll(after.substring(1, end))
                    .map { it.groupValues[1] }
                    .toList()
            }
            return emptyList()
        }

        private fun inflateBytes(input: ByteArray): ByteArray? {
            return inflateWithInflater(input, nowrap = false)
                ?: inflateWithInflater(input, nowrap = true)
        }

        private fun inflateWithInflater(input: ByteArray, nowrap: Boolean): ByteArray? {
            val inflater = Inflater(nowrap)
            return try {
                InflaterInputStream(ByteArrayInputStream(input), inflater).use { iis ->
                    val out = ByteArrayOutputStream(minOf(input.size * 3, 65536))
                    val buf = ByteArray(8192)
                    while (true) {
                        val read = iis.read(buf)
                        if (read <= 0) break
                        if (out.size() + read > MAX_STREAM_BYTES) return null
                        out.write(buf, 0, read)
                    }
                    out.toByteArray()
                }
            } catch (_: Exception) {
                null
            } finally {
                inflater.end()
            }
        }

        private fun applyPngPredictor(data: ByteArray, columns: Int): ByteArray? {
            val rowLen = columns + 1
            if (rowLen <= 1 || data.size < rowLen) return null
            val rows = data.size / rowLen
            val out = ByteArray(rows * columns)
            val prev = ByteArray(columns)
            for (r in 0 until rows) {
                val baseIn = r * rowLen
                val filter = data[baseIn].toInt() and 0xFF
                val baseOut = r * columns
                for (c in 0 until columns) {
                    val x = data[baseIn + 1 + c].toInt() and 0xFF
                    val a = if (c > 0) out[baseOut + c - 1].toInt() and 0xFF else 0
                    val b = prev[c].toInt() and 0xFF
                    val cc = if (c > 0) prev[c - 1].toInt() and 0xFF else 0
                    val decoded = when (filter) {
                        0 -> x
                        1 -> (x + a) and 0xFF
                        2 -> (x + b) and 0xFF
                        3 -> (x + ((a + b) ushr 1)) and 0xFF
                        4 -> (x + paeth(a, b, cc)) and 0xFF
                        else -> x
                    }
                    out[baseOut + c] = decoded.toByte()
                }
                System.arraycopy(out, baseOut, prev, 0, columns)
            }
            return out
        }

        private fun paeth(a: Int, b: Int, c: Int): Int {
            val p = a + b - c
            val pa = abs(p - a)
            val pb = abs(p - b)
            val pc = abs(p - c)
            return when {
                pa <= pb && pa <= pc -> a
                pb <= pc -> b
                else -> c
            }
        }

        private fun decodeAsciiHex(input: ByteArray): ByteArray {
            val hex = StringBuilder(input.size)
            for (b in input) {
                val c = b.toInt() and 0xFF
                if (c == '>'.code) break
                if (c in '0'.code..'9'.code || c in 'A'.code..'F'.code || c in 'a'.code..'f'.code) {
                    hex.append(c.toChar())
                }
            }
            if (hex.length % 2 != 0) hex.append('0')
            val out = ByteArray(hex.length / 2)
            for (k in out.indices) {
                out[k] = hex.substring(k * 2, k * 2 + 2).toInt(16).toByte()
            }
            return out
        }

        private fun decodeAscii85(input: ByteArray): ByteArray? {
            val out = ByteArrayOutputStream()
            val tuple = IntArray(5)
            var count = 0
            var i = 0
            while (i < input.size) {
                val c = input[i].toInt() and 0xFF
                i++
                if (c <= 32) continue
                if (c == '~'.code) break
                if (c == 'z'.code && count == 0) {
                    out.write(0); out.write(0); out.write(0); out.write(0)
                    continue
                }
                if (c !in 33..117) return null
                tuple[count++] = c - 33
                if (count == 5) {
                    var value = 0L
                    for (k in 0..4) value = value * 85L + tuple[k]
                    out.write(((value shr 24) and 0xFF).toInt())
                    out.write(((value shr 16) and 0xFF).toInt())
                    out.write(((value shr 8) and 0xFF).toInt())
                    out.write((value and 0xFF).toInt())
                    count = 0
                }
            }
            if (count > 1) {
                for (k in count..4) tuple[k] = 84
                var value = 0L
                for (k in 0..4) value = value * 85L + tuple[k]
                for (k in 0 until count - 1) {
                    out.write(((value shr (24 - k * 8)) and 0xFF).toInt())
                }
            }
            return out.toByteArray()
        }

        private fun readBytes(offset: Long, length: Int): ByteArray {
            val buf = ByteArray(length)
            raf.seek(offset)
            raf.readFully(buf)
            return buf
        }

        private fun readAsciiSlice(offset: Long, maxLen: Int): String {
            if (offset < 0 || offset >= fileLength) return ""
            val size = minOf(maxLen.toLong(), fileLength - offset).toInt()
            return String(readBytes(offset, size), Charsets.ISO_8859_1)
        }
    }

    private fun tryParseObjHeader(data: ByteArray, start: Int, valid: Int): Pair<Int, Int>? {
        var i = start
        var objNum = 0
        var digits = 0
        while (i < valid && data[i].toInt() in '0'.code..'9'.code) {
            if (digits >= 9) return null
            objNum = objNum * 10 + (data[i].toInt() - '0'.code)
            i++; digits++
        }
        if (digits == 0 || i >= valid || !isPdfWhitespace(data[i].toInt() and 0xFF)) return null
        while (i < valid && isPdfWhitespace(data[i].toInt() and 0xFF)) i++

        var genDigits = 0
        while (i < valid && data[i].toInt() in '0'.code..'9'.code) {
            if (genDigits >= 6) return null
            i++; genDigits++
        }
        if (genDigits == 0 || i >= valid || !isPdfWhitespace(data[i].toInt() and 0xFF)) return null
        while (i < valid && isPdfWhitespace(data[i].toInt() and 0xFF)) i++

        if (i + 3 > valid || !matchesAscii(data, i, "obj")) return null
        i += 3
        if (i < valid && !isPdfDelimiter(data[i].toInt() and 0xFF)) return null
        return objNum to (i - start)
    }

    private fun matchesAscii(data: ByteArray, offset: Int, needle: String): Boolean {
        if (offset + needle.length > data.size) return false
        for (k in needle.indices) {
            if (data[offset + k] != needle[k].code.toByte()) return false
        }
        return true
    }

    private fun findStreamKeyword(str: String): Int {
        var idx = 0
        while (idx < str.length) {
            val found = str.indexOf("stream", idx)
            if (found < 0) return -1
            val before = if (found > 0) str[found - 1] else ' '
            val after = if (found + 6 < str.length) str[found + 6] else ' '
            if ((before == '>' || before.isWhitespace()) && (after == '\r' || after == '\n')) {
                return found
            }
            idx = found + 6
        }
        return -1
    }

    private fun findEndStreamIndex(data: ByteArray): Int {
        val needle = "endstream"
        for (i in 0..data.size - needle.length) {
            if (data[i] == 'e'.code.toByte() && matchesAscii(data, i, needle)) {
                var end = i
                if (end > 0 && data[end - 1] == '\n'.code.toByte()) end--
                if (end > 0 && data[end - 1] == '\r'.code.toByte()) end--
                return end
            }
        }
        return -1
    }

    private fun isPdfWhitespace(b: Int): Boolean =
        b == ' '.code || b == '\t'.code || b == '\r'.code || b == '\n'.code || b == 0 || b == 12

    private fun isPdfDelimiter(b: Int): Boolean =
        isPdfWhitespace(b) ||
            b == '('.code || b == ')'.code || b == '<'.code || b == '>'.code ||
            b == '['.code || b == ']'.code || b == '{'.code || b == '}'.code ||
            b == '/'.code || b == '%'.code

    private fun isObjType(dict: String, typeName: String): Boolean =
        Regex("/Type\\s*/$typeName(?![A-Za-z0-9])").containsMatchIn(dict)

    private fun parseIndirectRef(dict: String, key: String): Int? =
        Regex("${Regex.escape(key)}\\s+(\\d+)\\s+\\d+\\s+R").find(dict)?.groupValues?.get(1)?.toIntOrNull()

    private fun parseIntEntry(dict: String, key: String): Int? =
        Regex("${Regex.escape(key)}\\s+(\\d+)(?!\\s+\\d+\\s+R)").find(dict)?.groupValues?.get(1)?.toIntOrNull()

    private fun parseIndirectRefArray(dict: String, key: String): List<Int> {
        val m = Regex("${Regex.escape(key)}\\s*\\[([^\\]]*)\\]").find(dict) ?: return emptyList()
        return Regex("(\\d+)\\s+\\d+\\s+R").findAll(m.groupValues[1])
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .toList()
    }

    private fun extractInlineDict(dict: String, key: String): String? {
        val idx = dict.indexOf(key)
        if (idx < 0) return null
        val start = dict.indexOf("<<", idx + key.length)
        if (start < 0) return null
        // Make sure only whitespace lies between key and "<<"
        val between = dict.substring(idx + key.length, start)
        if (between.any { !it.isWhitespace() }) return null
        var nest = 1
        var i = start + 2
        while (i + 1 < dict.length && nest > 0) {
            if (dict[i] == '<' && dict[i + 1] == '<') {
                nest++; i += 2
            } else if (dict[i] == '>' && dict[i + 1] == '>') {
                nest--; i += 2
            } else {
                i++
            }
        }
        return if (nest == 0) dict.substring(start, i) else null
    }
}
