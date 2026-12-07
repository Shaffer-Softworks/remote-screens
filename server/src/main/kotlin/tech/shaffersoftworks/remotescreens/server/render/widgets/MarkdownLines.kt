package tech.shaffersoftworks.remotescreens.server.render.widgets

/** Length of the opening and closing `**` bold markers combined. */
private const val BOLD_MARKER_LENGTH = 4

/** Length of the opening and closing `~~` strikethrough markers combined. */
private const val STRIKE_MARKER_LENGTH = 4

/**
 * Splits constrained markdown into lines the free-form renderer can draw: plain text with optional bold, italic or
 * strikethrough for a whole line (a line that is wrapped in `**…**`, `*…*` or `~~…~~`). No HTML, links or nested
 * markup.
 */
object MarkdownLines {
    data class Line(
        val text: String,
        val bold: Boolean,
        val italic: Boolean,
        val isStruckThrough: Boolean = false,
    )

    fun parse(source: String): List<Line> =
        source.replace("\r\n", "\n").replace('\r', '\n').split('\n').map { raw ->
            when {
                raw.startsWith("**") && raw.endsWith("**") && raw.length >= BOLD_MARKER_LENGTH ->
                    Line(text = raw.removeSurrounding("**"), bold = true, italic = false)
                raw.startsWith(
                    "*",
                ) && raw.endsWith("*") && raw.length >= 2 && !raw.startsWith("**") ->
                    Line(text = raw.removeSurrounding("*"), bold = false, italic = true)
                raw.startsWith("~~") && raw.endsWith("~~") && raw.length >= STRIKE_MARKER_LENGTH ->
                    Line(text = raw.removeSurrounding("~~"), bold = false, italic = false, isStruckThrough = true)
                else -> Line(text = raw, bold = false, italic = false)
            }
        }
}
