package com.example.security

import java.security.SecureRandom

data class QrMatrix(
    val size: Int,
    private val modules: BooleanArray,
) {
    operator fun get(x: Int, y: Int): Boolean = modules[y * size + x]

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is QrMatrix) return false
        return size == other.size && modules.contentEquals(other.modules)
    }

    override fun hashCode(): Int = 31 * size + modules.contentHashCode()
}

object QrCodeGenerator {

    private const val URL_SAFE_ALPHABET =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    private val tokenRng = SecureRandom()

    /** Generates a URL-safe 192-bit cryptographic session token (32 chars). */
    fun generateSessionToken(byteCount: Int = 24): String {
        val raw = ByteArray(byteCount)
        tokenRng.nextBytes(raw)
        val out = StringBuilder((byteCount * 4 + 2) / 3)
        var i = 0
        while (i < raw.size) {
            val b0 = raw[i++].toInt() and 0xFF
            out.append(URL_SAFE_ALPHABET[b0 ushr 2])
            if (i < raw.size) {
                val b1 = raw[i++].toInt() and 0xFF
                out.append(URL_SAFE_ALPHABET[((b0 and 0x03) shl 4) or (b1 ushr 4)])
                if (i < raw.size) {
                    val b2 = raw[i++].toInt() and 0xFF
                    out.append(URL_SAFE_ALPHABET[((b1 and 0x0F) shl 2) or (b2 ushr 6)])
                    out.append(URL_SAFE_ALPHABET[b2 and 0x3F])
                } else {
                    out.append(URL_SAFE_ALPHABET[(b1 and 0x0F) shl 2])
                }
            } else {
                out.append(URL_SAFE_ALPHABET[(b0 and 0x03) shl 4])
            }
        }
        return out.toString()
    }

    // ISO/IEC 18004 EC Level M parameters for Versions 1..12:
    // totalCodewords, ecPerBlock, g1Blocks, g1Data, g2Blocks, g2Data
    private data class VersionSpec(
        val version: Int,
        val totalCodewords: Int,
        val ecPerBlock: Int,
        val g1Blocks: Int,
        val g1Data: Int,
        val g2Blocks: Int = 0,
        val g2Data: Int = 0,
    ) {
        val totalDataBytes: Int get() = g1Blocks * g1Data + g2Blocks * g2Data
        val countBitsByteMode: Int get() = if (version <= 9) 8 else 16
        val alignmentCenters: IntArray get() = ALIGNMENT_CENTERS[version]
    }

    private val VERSION_SPECS = listOf(
        VersionSpec(1, 26, 10, 1, 16),
        VersionSpec(2, 44, 16, 1, 28),
        VersionSpec(3, 70, 26, 1, 44),
        VersionSpec(4, 100, 18, 2, 32),
        VersionSpec(5, 134, 24, 2, 43),
        VersionSpec(6, 172, 16, 4, 27),
        VersionSpec(7, 196, 18, 4, 31),
        VersionSpec(8, 242, 22, 2, 38, 2, 39),
        VersionSpec(9, 292, 22, 3, 36, 2, 37),
        VersionSpec(10, 346, 26, 4, 43, 1, 44),
        VersionSpec(11, 404, 30, 1, 50, 4, 51),
        VersionSpec(12, 466, 22, 6, 36, 2, 37),
    )

    private val ALIGNMENT_CENTERS = arrayOf(
        intArrayOf(),
        intArrayOf(),
        intArrayOf(6, 18),
        intArrayOf(6, 22),
        intArrayOf(6, 26),
        intArrayOf(6, 30),
        intArrayOf(6, 34),
        intArrayOf(6, 22, 38),
        intArrayOf(6, 24, 42),
        intArrayOf(6, 26, 46),
        intArrayOf(6, 28, 50),
        intArrayOf(6, 30, 54),
        intArrayOf(6, 32, 58),
    )

    private val GF_EXP = IntArray(512)
    private val GF_LOG = IntArray(256)

    init {
        var x = 1
        for (i in 0 until 255) {
            GF_EXP[i] = x
            GF_LOG[x] = i
            x = x shl 1
            if (x and 0x100 != 0) x = x xor 0x11D
        }
        for (i in 255 until 512) {
            GF_EXP[i] = GF_EXP[i - 255]
        }
    }

    private fun gfMul(a: Int, b: Int): Int {
        if (a == 0 || b == 0) return 0
        return GF_EXP[GF_LOG[a] + GF_LOG[b]]
    }

    private fun rsGeneratorPoly(ecCount: Int): IntArray {
        var poly = intArrayOf(1)
        for (i in 0 until ecCount) {
            val root = GF_EXP[i]
            val next = IntArray(poly.size + 1)
            for (j in poly.indices) {
                next[j] = next[j] xor poly[j]
                next[j + 1] = next[j + 1] xor gfMul(poly[j], root)
            }
            poly = next
        }
        return poly
    }

    private fun rsComputeEc(data: IntArray, ecCount: Int): IntArray {
        val gen = rsGeneratorPoly(ecCount)
        val buf = IntArray(data.size + ecCount)
        System.arraycopy(data, 0, buf, 0, data.size)
        for (i in data.indices) {
            val factor = buf[i]
            if (factor != 0) {
                for (j in 1..ecCount) {
                    buf[i + j] = buf[i + j] xor gfMul(gen[j], factor)
                }
            }
        }
        return buf.copyOfRange(data.size, data.size + ecCount)
    }

    fun encode(text: String): QrMatrix {
        val payload = text.toByteArray(Charsets.UTF_8)
        val spec = VERSION_SPECS.firstOrNull { spec ->
            val headerBits = 4 + spec.countBitsByteMode
            val neededBytes = (headerBits + payload.size * 8 + 7) / 8
            neededBytes <= spec.totalDataBytes
        } ?: error("Payload too long for QR code (${payload.size} bytes)")

        val dataBytes = buildDataCodewords(payload, spec)
        val interleaved = interleaveBlocks(dataBytes, spec)
        return buildBestMatrix(interleaved, spec)
    }

    private fun buildDataCodewords(payload: ByteArray, spec: VersionSpec): IntArray {
        val bits = ArrayList<Int>(spec.totalDataBytes * 8)
        fun appendBits(value: Int, count: Int) {
            for (shift in count - 1 downTo 0) {
                bits.add((value ushr shift) and 1)
            }
        }

        // Byte mode = 0100
        appendBits(0b0100, 4)
        appendBits(payload.size, spec.countBitsByteMode)
        for (b in payload) {
            appendBits(b.toInt() and 0xFF, 8)
        }

        val maxBits = spec.totalDataBytes * 8
        val terminator = minOf(4, maxBits - bits.size)
        repeat(terminator) { bits.add(0) }
        while (bits.size % 8 != 0) bits.add(0)

        val out = IntArray(spec.totalDataBytes)
        var byteIdx = 0
        var bitPos = 0
        while (bitPos + 8 <= bits.size && byteIdx < out.size) {
            var v = 0
            for (k in 0 until 8) {
                v = (v shl 1) or bits[bitPos + k]
            }
            out[byteIdx++] = v
            bitPos += 8
        }

        var padToggle = true
        while (byteIdx < out.size) {
            out[byteIdx++] = if (padToggle) 0xEC else 0x11
            padToggle = !padToggle
        }
        return out
    }

    private fun interleaveBlocks(data: IntArray, spec: VersionSpec): IntArray {
        val dataBlocks = ArrayList<IntArray>(spec.g1Blocks + spec.g2Blocks)
        val ecBlocks = ArrayList<IntArray>(spec.g1Blocks + spec.g2Blocks)
        var offset = 0
        repeat(spec.g1Blocks) {
            val blk = data.copyOfRange(offset, offset + spec.g1Data)
            offset += spec.g1Data
            dataBlocks.add(blk)
            ecBlocks.add(rsComputeEc(blk, spec.ecPerBlock))
        }
        repeat(spec.g2Blocks) {
            val blk = data.copyOfRange(offset, offset + spec.g2Data)
            offset += spec.g2Data
            dataBlocks.add(blk)
            ecBlocks.add(rsComputeEc(blk, spec.ecPerBlock))
        }

        val result = IntArray(spec.totalCodewords)
        var idx = 0
        val maxDataLen = maxOf(spec.g1Data, spec.g2Data)
        for (i in 0 until maxDataLen) {
            for (blk in dataBlocks) {
                if (i < blk.size) result[idx++] = blk[i]
            }
        }
        for (i in 0 until spec.ecPerBlock) {
            for (ec in ecBlocks) {
                result[idx++] = ec[i]
            }
        }
        return result
    }

    private fun buildBestMatrix(codewords: IntArray, spec: VersionSpec): QrMatrix {
        val size = spec.version * 4 + 17
        val base = BooleanArray(size * size)
        val isFunction = BooleanArray(size * size)

        fun setFunc(x: Int, y: Int, dark: Boolean) {
            if (x in 0 until size && y in 0 until size) {
                val p = y * size + x
                base[p] = dark
                isFunction[p] = true
            }
        }

        fun drawFinder(ox: Int, oy: Int) {
            for (dy in -1..7) {
                for (dx in -1..7) {
                    val x = ox + dx
                    val y = oy + dy
                    if (x !in 0 until size || y !in 0 until size) continue
                    val dark = if (dx in 0..6 && dy in 0..6) {
                        dx == 0 || dx == 6 || dy == 0 || dy == 6 || (dx in 2..4 && dy in 2..4)
                    } else {
                        false
                    }
                    setFunc(x, y, dark)
                }
            }
        }

        drawFinder(0, 0)
        drawFinder(size - 7, 0)
        drawFinder(0, size - 7)

        // Timing patterns
        for (i in 8 until size - 8) {
            val dark = (i % 2 == 0)
            if (!isFunction[6 * size + i]) setFunc(i, 6, dark)
            if (!isFunction[i * size + 6]) setFunc(6, i, dark)
        }

        // Alignment patterns
        val centers = spec.alignmentCenters
        for (cy in centers) {
            for (cx in centers) {
                if ((cx <= 8 && cy <= 8) || (cx >= size - 9 && cy <= 8) || (cx <= 8 && cy >= size - 9)) {
                    continue
                }
                for (dy in -2..2) {
                    for (dx in -2..2) {
                        val dist = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                        setFunc(cx + dx, cy + dy, dist != 1)
                    }
                }
            }
        }

        // Dark module
        setFunc(8, size - 8, true)

        // Reserve format info cells
        for (i in 0..8) {
            if (i != 6) {
                isFunction[8 * size + i] = true
                isFunction[i * size + 8] = true
            }
        }
        for (i in size - 8 until size) {
            isFunction[8 * size + i] = true
        }
        for (i in size - 7 until size) {
            isFunction[i * size + 8] = true
        }

        // Version info (versions 7+)
        if (spec.version >= 7) {
            val vBits = computeVersionBits(spec.version)
            for (i in 0 until 18) {
                val dark = ((vBits ushr i) and 1) != 0
                val a = size - 11 + (i % 3)
                val b = i / 3
                setFunc(a, b, dark)
                setFunc(b, a, dark)
            }
        }

        // Place data bits in zig-zag columns from right to left
        var bitIdx = 0
        val totalBits = codewords.size * 8
        var right = size - 1
        var upward = true
        while (right >= 1) {
            if (right == 6) right--
            for (step in 0 until size) {
                val y = if (upward) size - 1 - step else step
                for (dx in 0..1) {
                    val x = right - dx
                    val p = y * size + x
                    if (!isFunction[p]) {
                        val dark = if (bitIdx < totalBits) {
                            val cw = codewords[bitIdx ushr 3]
                            ((cw ushr (7 - (bitIdx and 7))) and 1) != 0
                        } else {
                            false
                        }
                        base[p] = dark
                        bitIdx++
                    }
                }
            }
            right -= 2
            upward = !upward
        }

        var bestMask = 0
        var bestScore = Int.MAX_VALUE
        var bestGrid = base
        for (mask in 0..7) {
            val candidate = base.copyOf()
            applyMask(candidate, isFunction, size, mask)
            writeFormatInfo(candidate, size, mask)
            val score = computePenaltyScore(candidate, size)
            if (score < bestScore) {
                bestScore = score
                bestMask = mask
                bestGrid = candidate
            }
        }

        return QrMatrix(size = size, modules = bestGrid)
    }

    private fun applyMask(grid: BooleanArray, isFunction: BooleanArray, size: Int, mask: Int) {
        for (y in 0 until size) {
            for (x in 0 until size) {
                val p = y * size + x
                if (isFunction[p]) continue
                val invert = when (mask) {
                    0 -> (y + x) % 2 == 0
                    1 -> y % 2 == 0
                    2 -> x % 3 == 0
                    3 -> (y + x) % 3 == 0
                    4 -> ((y / 2) + (x / 3)) % 2 == 0
                    5 -> ((y * x) % 2) + ((y * x) % 3) == 0
                    6 -> (((y * x) % 2) + ((y * x) % 3)) % 2 == 0
                    else -> (((y + x) % 2) + ((y * x) % 3)) % 2 == 0
                }
                if (invert) grid[p] = !grid[p]
            }
        }
    }

    private fun writeFormatInfo(grid: BooleanArray, size: Int, mask: Int) {
        // EC Level M = 00
        val data = mask and 0x7
        var rem = data shl 10
        for (shift in 4 downTo 0) {
            if ((rem ushr (shift + 10)) != 0) {
                rem = rem xor (0x537 shl shift)
            }
        }
        val bits = ((data shl 10) or rem) xor 0x5412

        for (i in 0..14) {
            val dark = ((bits ushr i) and 1) != 0
            // Copy 1: top-left around finder
            when {
                i < 6 -> grid[i * size + 8] = dark
                i < 8 -> grid[(i + 1) * size + 8] = dark
                i == 8 -> grid[8 * size + 7] = dark
                else -> grid[8 * size + (14 - i)] = dark
            }
            // Copy 2: top-right (bits 0..7) and bottom-left (bits 8..14)
            if (i <= 7) {
                grid[8 * size + (size - 1 - i)] = dark
            } else {
                grid[(size - 15 + i) * size + 8] = dark
            }
        }
    }

    private fun computeVersionBits(version: Int): Int {
        var rem = version shl 12
        for (shift in 5 downTo 0) {
            if ((rem ushr (shift + 12)) != 0) {
                rem = rem xor (0x1F25 shl shift)
            }
        }
        return (version shl 12) or rem
    }

    private fun computePenaltyScore(grid: BooleanArray, size: Int): Int {
        var penalty = 0

        // N1: 5+ consecutive same-color modules in row/col
        for (y in 0 until size) {
            var runColor = grid[y * size]
            var runLen = 1
            for (x in 1 until size) {
                val c = grid[y * size + x]
                if (c == runColor) {
                    runLen++
                } else {
                    if (runLen >= 5) penalty += 3 + (runLen - 5)
                    runColor = c
                    runLen = 1
                }
            }
            if (runLen >= 5) penalty += 3 + (runLen - 5)
        }
        for (x in 0 until size) {
            var runColor = grid[x]
            var runLen = 1
            for (y in 1 until size) {
                val c = grid[y * size + x]
                if (c == runColor) {
                    runLen++
                } else {
                    if (runLen >= 5) penalty += 3 + (runLen - 5)
                    runColor = c
                    runLen = 1
                }
            }
            if (runLen >= 5) penalty += 3 + (runLen - 5)
        }

        // N2: 2x2 same-color blocks
        for (y in 0 until size - 1) {
            for (x in 0 until size - 1) {
                val c = grid[y * size + x]
                if (c == grid[y * size + x + 1] &&
                    c == grid[(y + 1) * size + x] &&
                    c == grid[(y + 1) * size + x + 1]
                ) {
                    penalty += 3
                }
            }
        }

        // N3: 1:1:3:1:1 finder-like ratio with 4 light modules on either side
        fun countFinderPatternsLine(isRow: Boolean) {
            val len = size
            for (a in 0 until len) {
                for (b in 0..len - 11) {
                    fun at(k: Int): Boolean = if (isRow) grid[a * size + b + k] else grid[(b + k) * size + a]
                    val matchLeftLight = !at(0) && !at(1) && !at(2) && !at(3) &&
                        at(4) && !at(5) && at(6) && at(7) && at(8) && !at(9) && at(10)
                    val matchRightLight = at(0) && !at(1) && at(2) && at(3) && at(4) && !at(5) &&
                        at(6) && !at(7) && !at(8) && !at(9) && !at(10)
                    if (matchLeftLight || matchRightLight) penalty += 40
                }
            }
        }
        countFinderPatternsLine(isRow = true)
        countFinderPatternsLine(isRow = false)

        // N4: proportion of dark modules
        var darkCount = 0
        for (m in grid) if (m) darkCount++
        val total = size * size
        val percent = (darkCount * 100) / total
        val prev5 = kotlin.math.abs((percent / 5) * 5 - 50) / 5
        val next5 = kotlin.math.abs(((percent / 5) * 5 + 5) - 50) / 5
        penalty += minOf(prev5, next5) * 10

        return penalty
    }
}
