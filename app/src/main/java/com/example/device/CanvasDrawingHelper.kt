package com.example.device

import com.example.model.CanvasBounds
import com.example.model.ScreenPoint
import kotlin.math.roundToInt

/**
 * Pure geometry and vector-glyph renderer for Accessibility gesture dispatch.
 * Contains zero hardcoded drawing templates or prompt-rewriting heuristics.
 */
object CanvasDrawingHelper {

    private typealias NormPoint = Pair<Float, Float>
    private typealias NormStroke = List<NormPoint>

    fun sanitizeStroke(stroke: List<ScreenPoint>, bounds: CanvasBounds? = null): List<ScreenPoint> {
        if (stroke.isEmpty()) return emptyList()
        val clamped = stroke.map { pt ->
            if (bounds != null) {
                ScreenPoint(
                    x = pt.x.coerceIn(bounds.left, bounds.right),
                    y = pt.y.coerceIn(bounds.top, bounds.bottom)
                )
            } else {
                pt
            }
        }
        val filtered = ArrayList<ScreenPoint>(clamped.size)
        for (pt in clamped) {
            if (filtered.isEmpty()) {
                filtered.add(pt)
            } else {
                val prev = filtered.last()
                val dx = pt.x - prev.x
                val dy = pt.y - prev.y
                if (dx * dx + dy * dy >= 9) {
                    filtered.add(pt)
                }
            }
        }
        if (filtered.size == 1 && clamped.size >= 2) {
            val first = filtered.first()
            val last = clamped.last()
            if (first == last) {
                val maxX = bounds?.right ?: Int.MAX_VALUE
                val maxY = bounds?.bottom ?: Int.MAX_VALUE
                val nudgedX = if (first.x + 3 <= maxX) first.x + 3 else (first.x - 3).coerceAtLeast(0)
                val nudgedY = if (first.y + 3 <= maxY) first.y + 3 else (first.y - 3).coerceAtLeast(0)
                filtered.add(ScreenPoint(nudgedX, nudgedY))
            } else {
                filtered.add(last)
            }
        }
        return filtered
    }

    fun normalizeStrokeList(
        strokes: List<List<ScreenPoint>>,
        bounds: CanvasBounds? = null
    ): List<List<ScreenPoint>> {
        return strokes.mapNotNull { raw ->
            val clean = sanitizeStroke(raw, bounds)
            if (clean.size >= 2) clean else null
        }
    }

    fun mapNormalizedStrokesToBounds(
        normalizedStrokes: List<List<ScreenPoint>>,
        bounds: CanvasBounds
    ): List<List<ScreenPoint>> {
        val w = bounds.width.toFloat()
        val h = bounds.height.toFloat()
        val mapped = normalizedStrokes.map { stroke ->
            stroke.map { pt ->
                val nx = (pt.x.coerceIn(0, 1000) / 1000f)
                val ny = (pt.y.coerceIn(0, 1000) / 1000f)
                ScreenPoint(
                    x = (bounds.left + nx * w).roundToInt().coerceIn(bounds.left, bounds.right),
                    y = (bounds.top + ny * h).roundToInt().coerceIn(bounds.top, bounds.bottom)
                )
            }
        }
        return normalizeStrokeList(mapped, bounds)
    }

    fun buildTextStrokes(
        rawText: String,
        bounds: CanvasBounds,
        cx: Int? = null,
        cy: Int? = null,
        fontSize: Int? = null
    ): List<List<ScreenPoint>> {
        val rawParagraphs = transliterateToDrawable(rawText)
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .split('\n')
            .map { line -> line.replace(Regex("\\s+"), " ").trim().uppercase() }
            .filter { it.isNotEmpty() }
        if (rawParagraphs.isEmpty()) return emptyList()
        val totalChars = rawParagraphs.sumOf { it.length }

        val maxBoxW = (bounds.width * 0.90f).toInt().coerceAtLeast(80)
        val maxBoxH = (bounds.height * 0.88f).toInt().coerceAtLeast(60)
        val minCharH = if (totalChars > 40) 24 else 38

        var charH = when {
            fontSize != null -> fontSize.coerceIn(minCharH, (maxBoxH * 0.45f).toInt().coerceAtLeast(64))
            totalChars <= 5 -> (maxBoxW * 0.24f).toInt().coerceIn(96, 220)
            totalChars <= 14 -> (maxBoxW * 0.16f).toInt().coerceIn(76, 150)
            totalChars <= 45 -> (maxBoxW * 0.11f).toInt().coerceIn(52, 100)
            else -> (maxBoxW * 0.06f).toInt().coerceIn(30, 64)
        }

        var lines: List<String> = emptyList()
        for (attempt in 0 until 12) {
            val charW = (charH * 0.56f).toInt().coerceAtLeast(14)
            val gap = (charW * 0.30f).toInt().coerceAtLeast(5)
            val stepX = charW + gap
            val maxCharsPerLine = ((maxBoxW + gap) / stepX).coerceAtLeast(1)
            lines = rawParagraphs.flatMap { para -> wrapWords(para, maxCharsPerLine) }
            val lineStepY = (charH * 1.38f).toInt().coerceAtLeast(charH + 8)
            val totalH = charH + (lines.size - 1) * lineStepY
            if (totalH <= maxBoxH || charH <= minCharH) break
            charH = (charH * 0.84f).toInt().coerceAtLeast(minCharH)
        }

        val charW = (charH * 0.56f).toInt().coerceAtLeast(14)
        val gap = (charW * 0.30f).toInt().coerceAtLeast(5)
        val stepX = charW + gap
        val lineStepY = (charH * 1.38f).toInt().coerceAtLeast(charH + 8)
        val totalH = charH + (lines.size - 1) * lineStepY
        val maxLineChars = lines.maxOfOrNull { it.length } ?: 1
        val totalW = (maxLineChars * stepX - gap).coerceAtLeast(charW)

        val anchorX = (cx ?: bounds.centerX)
            .coerceIn(bounds.left + totalW / 2, (bounds.right - totalW / 2).coerceAtLeast(bounds.left + totalW / 2))
        val anchorY = (cy ?: bounds.centerY)
            .coerceIn(bounds.top + totalH / 2, (bounds.bottom - totalH / 2).coerceAtLeast(bounds.top + totalH / 2))

        val startTop = (anchorY - totalH / 2).coerceIn(bounds.top, (bounds.bottom - totalH).coerceAtLeast(bounds.top))
        val result = ArrayList<List<ScreenPoint>>()

        lines.forEachIndexed { lineIdx, line ->
            val lineW = (line.length * stepX - gap).coerceAtLeast(charW)
            val lineLeft = (anchorX - lineW / 2).coerceIn(bounds.left, (bounds.right - lineW).coerceAtLeast(bounds.left))
            val lineTop = startTop + lineIdx * lineStepY
            line.forEachIndexed { colIdx, ch ->
                val strokes = GLYPHS[ch] ?: return@forEachIndexed
                val gx = lineLeft + colIdx * stepX
                for (normStroke in strokes) {
                    val pts = normStroke.map { (nx, ny) ->
                        ScreenPoint(
                            x = (gx + nx * charW).roundToInt().coerceIn(bounds.left, bounds.right),
                            y = (lineTop + ny * charH).roundToInt().coerceIn(bounds.top, bounds.bottom)
                        )
                    }
                    val clean = sanitizeStroke(pts, bounds)
                    if (clean.size >= 2) result.add(clean)
                }
            }
        }
        return result
    }

    private fun wrapWords(text: String, maxChars: Int): List<String> {
        val words = text.split(" ").filter { it.isNotEmpty() }
        if (words.isEmpty()) return listOf("")
        val lines = mutableListOf<String>()
        val current = StringBuilder()

        for (word in words) {
            if (word.length > maxChars) {
                if (current.isNotEmpty()) {
                    lines.add(current.toString())
                    current.clear()
                }
                var i = 0
                while (i < word.length) {
                    val end = (i + maxChars).coerceAtMost(word.length)
                    lines.add(word.substring(i, end))
                    i = end
                }
            } else if (current.isEmpty()) {
                current.append(word)
            } else if (current.length + 1 + word.length <= maxChars) {
                current.append(' ').append(word)
            } else {
                lines.add(current.toString())
                current.clear()
                current.append(word)
            }
        }
        if (current.isNotEmpty()) {
            lines.add(current.toString())
        }
        return lines
    }

    private val GLYPHS: Map<Char, List<NormStroke>> = mapOf(
        'A' to listOf(
            listOf(0.08f to 0.96f, 0.50f to 0.04f, 0.92f to 0.96f),
            listOf(0.24f to 0.62f, 0.76f to 0.62f)
        ),
        'B' to listOf(
            listOf(0.14f to 0.04f, 0.14f to 0.96f),
            listOf(0.14f to 0.04f, 0.66f to 0.04f, 0.84f to 0.16f, 0.84f to 0.36f, 0.66f to 0.48f, 0.14f to 0.48f),
            listOf(0.14f to 0.48f, 0.70f to 0.48f, 0.88f to 0.62f, 0.88f to 0.84f, 0.70f to 0.96f, 0.14f to 0.96f)
        ),
        'C' to listOf(
            listOf(0.88f to 0.20f, 0.68f to 0.04f, 0.34f to 0.04f, 0.12f to 0.24f, 0.10f to 0.50f, 0.12f to 0.76f, 0.34f to 0.96f, 0.68f to 0.96f, 0.88f to 0.80f)
        ),
        'D' to listOf(
            listOf(0.14f to 0.04f, 0.14f to 0.96f),
            listOf(0.14f to 0.04f, 0.56f to 0.04f, 0.82f to 0.22f, 0.88f to 0.50f, 0.82f to 0.78f, 0.56f to 0.96f, 0.14f to 0.96f)
        ),
        'E' to listOf(
            listOf(0.86f to 0.04f, 0.14f to 0.04f, 0.14f to 0.96f, 0.86f to 0.96f),
            listOf(0.14f to 0.50f, 0.70f to 0.50f)
        ),
        'F' to listOf(
            listOf(0.86f to 0.04f, 0.14f to 0.04f, 0.14f to 0.96f),
            listOf(0.14f to 0.50f, 0.70f to 0.50f)
        ),
        'G' to listOf(
            listOf(0.86f to 0.20f, 0.66f to 0.04f, 0.34f to 0.04f, 0.12f to 0.24f, 0.10f to 0.50f, 0.12f to 0.76f, 0.34f to 0.96f, 0.68f to 0.96f, 0.86f to 0.80f, 0.86f to 0.54f, 0.52f to 0.54f)
        ),
        'H' to listOf(
            listOf(0.14f to 0.04f, 0.14f to 0.96f),
            listOf(0.86f to 0.04f, 0.86f to 0.96f),
            listOf(0.14f to 0.50f, 0.86f to 0.50f)
        ),
        'I' to listOf(
            listOf(0.24f to 0.04f, 0.76f to 0.04f),
            listOf(0.50f to 0.04f, 0.50f to 0.96f),
            listOf(0.24f to 0.96f, 0.76f to 0.96f)
        ),
        'J' to listOf(
            listOf(0.26f to 0.04f, 0.82f to 0.04f),
            listOf(0.74f to 0.04f, 0.74f to 0.74f, 0.58f to 0.94f, 0.32f to 0.94f, 0.14f to 0.76f)
        ),
        'K' to listOf(
            listOf(0.16f to 0.04f, 0.16f to 0.96f),
            listOf(0.86f to 0.04f, 0.16f to 0.52f, 0.88f to 0.96f)
        ),
        'L' to listOf(
            listOf(0.16f to 0.04f, 0.16f to 0.96f, 0.86f to 0.96f)
        ),
        'M' to listOf(
            listOf(0.10f to 0.96f, 0.10f to 0.04f, 0.50f to 0.58f, 0.90f to 0.04f, 0.90f to 0.96f)
        ),
        'N' to listOf(
            listOf(0.14f to 0.96f, 0.14f to 0.04f, 0.86f to 0.96f, 0.86f to 0.04f)
        ),
        'O' to listOf(
            listOf(0.50f to 0.04f, 0.78f to 0.14f, 0.90f to 0.50f, 0.78f to 0.86f, 0.50f to 0.96f, 0.22f to 0.86f, 0.10f to 0.50f, 0.22f to 0.14f, 0.50f to 0.04f)
        ),
        'P' to listOf(
            listOf(0.14f to 0.96f, 0.14f to 0.04f, 0.68f to 0.04f, 0.86f to 0.18f, 0.86f to 0.40f, 0.68f to 0.54f, 0.14f to 0.54f)
        ),
        'Q' to listOf(
            listOf(0.50f to 0.04f, 0.78f to 0.14f, 0.90f to 0.50f, 0.78f to 0.86f, 0.50f to 0.96f, 0.22f to 0.86f, 0.10f to 0.50f, 0.22f to 0.14f, 0.50f to 0.04f),
            listOf(0.56f to 0.66f, 0.92f to 0.98f)
        ),
        'R' to listOf(
            listOf(0.14f to 0.96f, 0.14f to 0.04f, 0.68f to 0.04f, 0.86f to 0.18f, 0.86f to 0.38f, 0.68f to 0.50f, 0.14f to 0.50f),
            listOf(0.48f to 0.50f, 0.88f to 0.96f)
        ),
        'S' to listOf(
            listOf(0.84f to 0.16f, 0.64f to 0.04f, 0.32f to 0.04f, 0.14f to 0.18f, 0.14f to 0.36f, 0.34f to 0.48f, 0.68f to 0.54f, 0.86f to 0.68f, 0.86f to 0.84f, 0.66f to 0.96f, 0.30f to 0.96f, 0.12f to 0.82f)
        ),
        'T' to listOf(
            listOf(0.08f to 0.04f, 0.92f to 0.04f),
            listOf(0.50f to 0.04f, 0.50f to 0.96f)
        ),
        'U' to listOf(
            listOf(0.14f to 0.04f, 0.14f to 0.72f, 0.30f to 0.94f, 0.70f to 0.94f, 0.86f to 0.72f, 0.86f to 0.04f)
        ),
        'V' to listOf(
            listOf(0.10f to 0.04f, 0.50f to 0.96f, 0.90f to 0.04f)
        ),
        'W' to listOf(
            listOf(0.06f to 0.04f, 0.26f to 0.96f, 0.50f to 0.44f, 0.74f to 0.96f, 0.94f to 0.04f)
        ),
        'X' to listOf(
            listOf(0.12f to 0.04f, 0.88f to 0.96f),
            listOf(0.88f to 0.04f, 0.12f to 0.96f)
        ),
        'Y' to listOf(
            listOf(0.12f to 0.04f, 0.50f to 0.52f, 0.88f to 0.04f),
            listOf(0.50f to 0.52f, 0.50f to 0.96f)
        ),
        'Z' to listOf(
            listOf(0.12f to 0.04f, 0.88f to 0.04f, 0.12f to 0.96f, 0.88f to 0.96f)
        ),
        '0' to listOf(
            listOf(0.50f to 0.04f, 0.78f to 0.16f, 0.88f to 0.50f, 0.78f to 0.84f, 0.50f to 0.96f, 0.22f to 0.84f, 0.12f to 0.50f, 0.22f to 0.16f, 0.50f to 0.04f),
            listOf(0.24f to 0.82f, 0.76f to 0.18f)
        ),
        '1' to listOf(
            listOf(0.26f to 0.22f, 0.54f to 0.04f, 0.54f to 0.96f),
            listOf(0.24f to 0.96f, 0.80f to 0.96f)
        ),
        '2' to listOf(
            listOf(0.14f to 0.24f, 0.34f to 0.04f, 0.68f to 0.04f, 0.86f to 0.20f, 0.84f to 0.42f, 0.14f to 0.96f, 0.88f to 0.96f)
        ),
        '3' to listOf(
            listOf(0.16f to 0.16f, 0.38f to 0.04f, 0.72f to 0.04f, 0.86f to 0.22f, 0.70f to 0.46f, 0.38f to 0.48f),
            listOf(0.46f to 0.48f, 0.74f to 0.52f, 0.88f to 0.72f, 0.72f to 0.96f, 0.34f to 0.96f, 0.14f to 0.82f)
        ),
        '4' to listOf(
            listOf(0.70f to 0.96f, 0.70f to 0.04f, 0.12f to 0.66f, 0.90f to 0.66f)
        ),
        '5' to listOf(
            listOf(0.84f to 0.04f, 0.20f to 0.04f, 0.16f to 0.44f, 0.64f to 0.44f, 0.86f to 0.58f, 0.86f to 0.82f, 0.64f to 0.96f, 0.28f to 0.96f, 0.14f to 0.84f)
        ),
        '6' to listOf(
            listOf(0.78f to 0.12f, 0.54f to 0.04f, 0.26f to 0.18f, 0.14f to 0.52f, 0.18f to 0.82f, 0.42f to 0.96f, 0.72f to 0.92f, 0.86f to 0.72f, 0.72f to 0.52f, 0.42f to 0.48f, 0.16f to 0.60f)
        ),
        '7' to listOf(
            listOf(0.12f to 0.04f, 0.88f to 0.04f, 0.36f to 0.96f)
        ),
        '8' to listOf(
            listOf(0.50f to 0.46f, 0.22f to 0.34f, 0.18f to 0.16f, 0.36f to 0.04f, 0.64f to 0.04f, 0.82f to 0.16f, 0.78f to 0.34f, 0.50f to 0.46f, 0.18f to 0.62f, 0.14f to 0.82f, 0.36f to 0.96f, 0.64f to 0.96f, 0.86f to 0.82f, 0.82f to 0.62f, 0.50f to 0.46f)
        ),
        '9' to listOf(
            listOf(0.84f to 0.42f, 0.58f to 0.54f, 0.26f to 0.48f, 0.14f to 0.28f, 0.26f to 0.08f, 0.56f to 0.04f, 0.82f to 0.20f, 0.86f to 0.54f, 0.74f to 0.84f, 0.46f to 0.96f, 0.22f to 0.88f)
        ),
        '.' to listOf(listOf(0.44f to 0.84f, 0.56f to 0.84f, 0.56f to 0.96f, 0.44f to 0.96f, 0.44f to 0.84f)),
        ',' to listOf(listOf(0.56f to 0.78f, 0.56f to 0.90f, 0.40f to 1.00f)),
        '!' to listOf(
            listOf(0.50f to 0.04f, 0.50f to 0.68f),
            listOf(0.44f to 0.84f, 0.56f to 0.84f, 0.56f to 0.96f, 0.44f to 0.96f, 0.44f to 0.84f)
        ),
        '?' to listOf(
            listOf(0.18f to 0.22f, 0.38f to 0.04f, 0.68f to 0.04f, 0.84f to 0.20f, 0.78f to 0.40f, 0.50f to 0.56f, 0.50f to 0.68f),
            listOf(0.44f to 0.84f, 0.56f to 0.84f, 0.56f to 0.96f, 0.44f to 0.96f, 0.44f to 0.84f)
        ),
        '-' to listOf(listOf(0.20f to 0.50f, 0.80f to 0.50f)),
        '+' to listOf(listOf(0.20f to 0.50f, 0.80f to 0.50f), listOf(0.50f to 0.24f, 0.50f to 0.76f)),
        ':' to listOf(
            listOf(0.44f to 0.28f, 0.56f to 0.28f, 0.56f to 0.40f, 0.44f to 0.40f, 0.44f to 0.28f),
            listOf(0.44f to 0.80f, 0.56f to 0.80f, 0.56f to 0.92f, 0.44f to 0.92f, 0.44f to 0.80f)
        ),
        '/' to listOf(listOf(0.18f to 0.94f, 0.82f to 0.06f)),
        '(' to listOf(listOf(0.66f to 0.04f, 0.38f to 0.28f, 0.34f to 0.50f, 0.38f to 0.72f, 0.66f to 0.96f)),
        ')' to listOf(listOf(0.34f to 0.04f, 0.62f to 0.28f, 0.66f to 0.50f, 0.62f to 0.72f, 0.34f to 0.96f)),
        '\'' to listOf(listOf(0.52f to 0.04f, 0.46f to 0.26f)),
        '_' to listOf(listOf(0.10f to 0.94f, 0.90f to 0.94f)),
        '=' to listOf(listOf(0.18f to 0.38f, 0.82f to 0.38f), listOf(0.18f to 0.62f, 0.82f to 0.62f)),
        '*' to listOf(
            listOf(0.50f to 0.20f, 0.50f to 0.80f),
            listOf(0.22f to 0.36f, 0.78f to 0.64f),
            listOf(0.78f to 0.36f, 0.22f to 0.64f)
        )
    )

    internal fun transliterateToDrawable(raw: String): String {
        val decomposed = java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFD)
        val out = StringBuilder(decomposed.length)
        var i = 0
        while (i < decomposed.length) {
            val ch = decomposed[i]
            val type = Character.getType(ch)
            if (type == Character.NON_SPACING_MARK.toInt()) {
                if (ch !in '\u0900'..'\u097F') {
                    i += 1
                    continue
                }
            }
            val devaMapped = DEVANAGARI_MAP[ch]
            if (devaMapped != null) {
                val next = decomposed.getOrNull(i + 1)
                if (ch in DEVANAGARI_CONSONANTS && next == '\u094D') {
                    out.append(devaMapped)
                    i += 2
                    continue
                }
                if (ch in DEVANAGARI_CONSONANTS && (next == null || next !in DEVANAGARI_MATRAS)) {
                    out.append(devaMapped)
                    val isWordEnd = next == null || next.isWhitespace() || next !in '\u0900'..'\u097F'
                    if (!isWordEnd) {
                        out.append('A')
                    }
                    i += 1
                    continue
                }
                out.append(devaMapped)
                i += 1
                continue
            }
            if (ch == '\u094D' || ch == '\u093C') {
                i += 1
                continue
            }
            if (ch == '।' || ch == '॥') {
                out.append('.')
                i += 1
                continue
            }
            out.append(ch)
            i += 1
        }
        return out.toString()
    }

    private val DEVANAGARI_CONSONANTS = setOf(
        'क', 'ख', 'ग', 'घ', 'ङ', 'च', 'छ', 'ज', 'झ', 'ञ',
        'ट', 'ठ', 'ड', 'ढ', 'ण', 'त', 'थ', 'द', 'ध', 'न',
        'प', 'फ', 'ब', 'भ', 'म', 'य', 'र', 'ल', 'व', 'श',
        'ष', 'स', 'ह'
    )

    private val DEVANAGARI_MATRAS = setOf(
        'ा', 'ि', 'ी', 'ु', 'ू', 'े', 'ै', 'ो', 'ौ', 'ृ', '्'
    )

    private val DEVANAGARI_MAP = mapOf(
        'अ' to "A", 'आ' to "AA", 'इ' to "I", 'ई' to "EE", 'उ' to "U", 'ऊ' to "OO",
        'ए' to "E", 'ऐ' to "AI", 'ओ' to "O", 'औ' to "AU",
        'ा' to "A", 'ि' to "I", 'ी' to "EE", 'ु' to "U", 'ू' to "OO",
        'े' to "E", 'ै' to "AI", 'ो' to "O", 'ौ' to "AU", 'ं' to "N", 'ः' to "H",
        'क' to "K", 'ख' to "KH", 'ग' to "G", 'घ' to "GH", 'ङ' to "N",
        'च' to "CH", 'छ' to "CHH", 'ज' to "J", 'झ' to "JH", 'ञ' to "N",
        'ट' to "T", 'ठ' to "TH", 'ड' to "D", 'ढ' to "DH", 'ण' to "N",
        'त' to "T", 'थ' to "TH", 'द' to "D", 'ध' to "DH", 'न' to "N",
        'प' to "P", 'फ' to "PH", 'ब' to "B", 'भ' to "BH", 'म' to "M",
        'य' to "Y", 'र' to "R", 'ल' to "L", 'व' to "V", 'श' to "SH",
        'ष' to "SH", 'स' to "S", 'ह' to "H",
        '०' to "0", '१' to "1", '२' to "2", '३' to "3", '४' to "4",
        '५' to "5", '६' to "6", '७' to "7", '८' to "8", '९' to "9"
    )
}
