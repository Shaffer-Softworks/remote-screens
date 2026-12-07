package tech.shaffersoftworks.remotescreens.server.render.widgets

import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.RemoteComposeBuffer
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistantConfig
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderData
import tech.shaffersoftworks.remotescreens.server.i18n.I18n
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.theme.Themes
import tech.shaffersoftworks.remotescreens.server.render.theme.Units
import java.io.ByteArrayInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

private const val DOCUMENT_PX = 200
private const val LABEL_SP = 14f

class MarkdownLinesTest {
    @Test
    fun wholeLineMarkersSetBoldItalicAndStrikethrough() {
        val lines = MarkdownLines.parse("**Bold**\n*Italic*\n~~Done~~\nPlain")

        assertEquals(
            listOf(
                MarkdownLines.Line(text = "Bold", bold = true, italic = false),
                MarkdownLines.Line(text = "Italic", bold = false, italic = true),
                MarkdownLines.Line(text = "Done", bold = false, italic = false, isStruckThrough = true),
                MarkdownLines.Line(text = "Plain", bold = false, italic = false),
            ),
            lines,
        )
    }

    @Test
    fun italicAndStrikethroughReachTheDocument() {
        val plain = labelDocument(isItalic = false, isStruckThrough = false)
        val italic = labelDocument(isItalic = true, isStruckThrough = false)
        val struck = labelDocument(isItalic = false, isStruckThrough = true)

        assertFalse(plain.contentEquals(italic), "italic is written to the text component")
        assertFalse(plain.contentEquals(struck), "strikethrough is written to the text component")

        for (bytes in listOf(italic, struck)) {
            CoreDocument().initFromBuffer(RemoteComposeBuffer.fromInputStream(ByteArrayInputStream(bytes)))
        }
    }

    private fun labelDocument(isItalic: Boolean, isStruckThrough: Boolean): ByteArray {
        val i18n = I18n("en", emptyMap(), emptyMap(), true)

        val (bytes, _) = DocContext.build(
            widthPx = DOCUMENT_PX,
            heightPx = DOCUMENT_PX,
            description = "label",
            newContext = {
                DocContext(
                    Units(1f),
                    Themes.RPI,
                    i18n,
                    emptyMap(),
                    HomeAssistantConfig(),
                    RenderData(),
                )
            },
        ) { doc ->
            doc.label(
                text = "Note",
                sp = LABEL_SP,
                color = doc.constantColor(0xFFFFFFFF.toInt()),
                isItalic = isItalic,
                isStruckThrough = isStruckThrough,
            )
        }

        return bytes
    }
}
