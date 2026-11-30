package io.github.artcraftandroid.pdfcraft

/** How a PDF is made smaller: the images' resolution and quality. */
object PdfCompression {
    /** The smallest target worth offering (10 KB). */
    const val MIN_TARGET_BYTES = 10L * 1024

    data class Settings(val ppi: Int, val abovePpi: Int, val quality: Int)

    /** The three presets Compress offers (0 high, 1 medium, 2 low compression). */
    fun preset(level: Int): Settings = when (level) {
        0 -> Settings(72, 108, 40)
        2 -> Settings(300, 450, 80)
        else -> Settings(150, 225, 60)
    }

    /** The settings tried for a chosen size, from the best looking to the smallest. */
    fun attempts(): List<Settings> = listOf(
        Settings(300, 450, 80),
        Settings(150, 225, 60),
        Settings(72, 108, 40),
        Settings(72, 108, 30),
        Settings(50, 75, 20),
    )

    /** [text] as a number of bytes, in KB or MB. Null when it isn't a number. */
    fun parseSize(text: String, kb: Boolean): Long? {
        val value = text.trim().replace(',', '.').toDoubleOrNull() ?: return null
        if (!value.isFinite() || value <= 0) return null
        val unit = if (kb) 1024.0 else 1024.0 * 1024.0
        return (value * unit).toLong().takeIf { it > 0 }
    }

    /** Whether [bytes] is a target worth trying: at least the minimum, and smaller than the file. */
    fun validTarget(bytes: Long?, current: Long): Boolean =
        bytes != null && bytes >= MIN_TARGET_BYTES && bytes < current
}
