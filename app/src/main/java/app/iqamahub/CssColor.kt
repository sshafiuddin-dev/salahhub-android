package app.iqamahub

/** Reads the colors the web page reports (#rgb, #rrggbb, rgb(), rgba()) as ARGB ints; null when it is not a color or is see-through. */
object CssColor {
    private val fn = Regex("""rgba?\(\s*(\d{1,3})[\s,]+(\d{1,3})[\s,]+(\d{1,3})(?:[\s,/]+([\d.]+%?))?\s*\)""", RegexOption.IGNORE_CASE)

    fun parse(css: String?): Int? {
        val s = css?.trim() ?: return null
        if (s.startsWith("#")) {
            val h = s.drop(1)
            val full = when (h.length) { 3 -> h.map { "$it$it" }.joinToString(""); 6 -> h; else -> return null }
            val v = full.toIntOrNull(16) ?: return null
            return 0xFF000000.toInt() or v
        }
        val m = fn.matchEntire(s) ?: return null
        val (r, g, b) = m.groupValues.subList(1, 4).map { it.toInt().coerceIn(0, 255) }
        val a = m.groupValues[4].let { if (it.isEmpty()) 1.0 else if (it.endsWith("%")) it.dropLast(1).toDouble() / 100 else it.toDouble() }
        if (a < 0.5) return null // transparent: the caller falls back to another color
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /** True when dark text/icons read well on this color. */
    fun isLight(argb: Int): Boolean {
        val r = (argb shr 16) and 0xFF; val g = (argb shr 8) and 0xFF; val b = argb and 0xFF
        return (0.299 * r + 0.587 * g + 0.114 * b) > 140
    }
}
