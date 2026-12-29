@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render

import androidx.compose.remote.creation.dsl.RcColor
import androidx.compose.remote.creation.dsl.RcFloat
import androidx.compose.remote.creation.dsl.RcImage
import androidx.compose.remote.creation.dsl.RcInteger
import androidx.compose.remote.creation.dsl.RcPath
import androidx.compose.remote.creation.dsl.RcScope
import androidx.compose.remote.creation.dsl.RcText
import androidx.compose.remote.creation.dsl.remoteNamedBitmap
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistantConfig
import tech.shaffersoftworks.remotescreens.server.data.renderdata.PictureSlot
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderData
import tech.shaffersoftworks.remotescreens.server.i18n.I18n
import tech.shaffersoftworks.remotescreens.server.render.cards.CardSizes
import tech.shaffersoftworks.remotescreens.server.render.freeform.accent
import tech.shaffersoftworks.remotescreens.server.render.overlay.LiveOverlay
import tech.shaffersoftworks.remotescreens.server.render.overlay.LiveVideo
import tech.shaffersoftworks.remotescreens.server.render.panels.intercom.IntercomView
import tech.shaffersoftworks.remotescreens.server.render.theme.Palette
import tech.shaffersoftworks.remotescreens.server.render.theme.Pastel
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.theme.Units
import tech.shaffersoftworks.remotescreens.server.render.theme.darkenAccent
import tech.shaffersoftworks.remotescreens.server.render.theme.softenAccent
import tech.shaffersoftworks.remotescreens.server.render.widgets.Icons
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.PlayerCapabilities
import tech.shaffersoftworks.remotescreens.shared.VarValue
import java.awt.image.BufferedImage

private const val HEX_RADIX = 16

/**
 * Everything a renderer needs while it writes one document, and what it leaves behind: the named variables it
 * declared, how to compute their values from Home Assistant's states, the pictures to send, and the actions whose
 * effect can be shown before Home Assistant answers. Every renderer extends it, so its functions stay on one class.
 *
 * A document is built in two passes ([build]), each with a fresh context. The player loses a variable, colour, path
 * or text that is declared inside a layout component, so the first pass only runs the renderer to record every
 * declaration it makes. The second pass replays those declarations at the top of the document, then runs the
 * renderer again; its declarations now hit the cache and return the same ids. Only the second context is kept, with
 * its bindings, pictures and predictions. A renderer must therefore draw the same thing both times: anything it
 * declares depends only on its inputs.
 *
 * See docs/SERVER.md for the two-pass build, vars and rebuilds.
 */
class DocContext(
    /** What the document is drawn from. The vals below read it, so renderers need not. */
    val inputs: DocInputs,
) {
    constructor(
        units: Units,
        palette: Palette,
        i18n: I18n,
        states: Map<String, EntityState>,
        homeAssistantConfig: HomeAssistantConfig,
        data: RenderData,
        capabilities: PlayerCapabilities = PlayerCapabilities.NONE,
        intercom: IntercomView? = null,
    ) : this(
        DocInputs(
            units = units,
            palette = palette,
            i18n = i18n,
            states = states,
            homeAssistantConfig = homeAssistantConfig,
            data = data,
            capabilities = capabilities,
            intercom = intercom,
        ),
    )

    /** What writing the document leaves for the session. The vals and functions below add to it. */
    val outputs = DocOutputs()

    val units: Units get() = inputs.units
    val palette: Palette get() = inputs.palette
    val i18n: I18n get() = inputs.i18n
    val states: Map<String, EntityState> get() = inputs.states
    val homeAssistantConfig: HomeAssistantConfig get() = inputs.homeAssistantConfig
    val data: RenderData get() = inputs.data

    /** See [DocInputs.capabilities]. */
    val capabilities: PlayerCapabilities get() = inputs.capabilities

    /** See [DocInputs.intercom]. */
    val intercom: IntercomView? get() = inputs.intercom

    /** The Remote Compose scope of the pass being written. Set by [build] before any renderer runs. */
    lateinit var rcScope: RcScope

    private val texts = HashMap<String, RcText>()
    private val ints = HashMap<String, RcInteger>()
    private val floats = HashMap<String, RcFloat>()
    private val colors = HashMap<String, RcColor>()
    private val images = HashMap<String, RcImage>()
    private val paths = HashMap<String, RcPath>()
    private val metas = HashMap<String, RcText>()
    private val literals = HashMap<String, RcText>()

    /** See [DocOutputs.bindings]. */
    val bindings: MutableList<Binding> get() = outputs.bindings

    /** See [DocOutputs.pictures] and [requestPicture]. */
    val pictures: MutableList<PictureSlot> get() = outputs.pictures

    /** See [DocOutputs.overlays]. A renderer adds one with `outputs.addOverlay`. */
    val overlays: List<LiveOverlay> get() = outputs.overlays
    /** Page index currently being drawn, so a search overlay can hide on the other pages. */
    var renderingPage: Int = 0

    /**
     * The tile colour being drawn, when the tile names one. [surfaceColor] uses it for the page and the accent marks.
     * Lettering stays on the theme. [withTileAccent] restores the previous value.
     */
    internal var tileAccentArgb: Int? = null

    /** The sizes of the card being drawn. Only an ESP32 panel's card has others than a tablet's. */
    internal var cardSizes: CardSizes = CardSizes.TABLET
    /** See [DocOutputs.predicted]. */
    val predicted: LinkedHashMap<String, Pair<ActionRef, String>> get() = outputs.predicted

    /** See [DocOutputs.drawnDependencies]. */
    val drawnDependencies: MutableList<Triple<String, (EntityState?) -> String, String>>
        get() = outputs.drawnDependencies

    /** See [DocOutputs.refreshSeconds]. */
    val refreshSeconds: Int get() = outputs.refreshSeconds

    /** Every declaration so far, in order, to replay at the top of the next build (see [build]). */
    private val declarations = mutableListOf<DocContext.() -> Unit>()

    private inline fun <T> declare(
        cache: HashMap<String, T>,
        key: String,
        noinline again: DocContext.() -> Unit,
        make: () -> T,
    ): T =
        cache.getOrPut(key) {
            declarations += again
            make()
        }

    /** A named text variable, empty until the session sends its value. Declared once per name. */
    fun text(name: String): RcText =
        declare(
            cache = texts,
            key = name,
            again = { text(name) }
        ) {
            rcScope.remoteNamedText(Rc.USER + name, "")
        }

    /** A named integer variable starting at [initial], such as a page index or a visibility flag. */
    fun int(name: String, initial: Int = 0): RcInteger =
        declare(
            cache = ints,
            key = name,
            again = { int(name, initial) },
        ) {
            rcScope.remoteNamedInteger(Rc.USER + name, initial)
        }

    /** A named float variable starting at [initial], such as a level from 0 to 1. */
    fun float(name: String, initial: Float = 0f): RcFloat =
        declare(
            cache = floats,
            key = name,
            again = { float(name, initial) },
        ) {
            rcScope.remoteNamedFloat(Rc.USER + name, initial)
        }

    /** A named colour variable starting at ARGB [initial], for colours that follow an entity's state. */
    fun color(name: String, initial: Int = 0): RcColor =
        declare(
            cache = colors,
            key = name,
            again = { color(name, initial) },
        ) {
            rcScope.remoteNamedColor(Rc.USER + name, initial)
        }

    /** A fixed text for canvas text operations, which take a declared text rather than a string. */
    fun constantText(s: String): RcText = declare(
        cache = literals,
        key = s,
        again = { constantText(s) }
    ) {
        rcScope.remoteText(s)
    }

    /**
     * A colour baked into the document. Use [role] or [pastel] for theme colours, so a theme change stays consistent.
     */
    fun constantColor(argb: Int): RcColor =
        declare(
            cache = colors,
            key = "#" + argb.toUInt().toString(HEX_RADIX),
            again = { constantColor(argb) },
        ) {
            rcScope.remoteColor(argb)
        }

    /** The theme colour for [r], baked into the document. */
    fun role(r: Role): RcColor = constantColor(palette[r])

    /** The theme's pastel [p], baked into the document. */
    fun pastel(p: Pastel): RcColor = constantColor(palette[p])

    /** A role or pastel in the screen's theme, so live colours sent later match the document. */
    val Role.argb: Int get() = palette[this]
    val Pastel.argb: Int get() = palette[this]

    /** The style a drawn map takes to sit well on the theme's page. */
    fun mapStyle(): String = if (palette.dark) "dark" else "light"

    /** Whether the document has a named variable [name], so a value for it is worth sending. */
    fun declares(name: String): Boolean = name in texts || name in ints || name in floats || name in colors

    /**
     * A named bitmap of [width] by [height] pixels, blank until the session sends the picture registered with
     * [requestPicture].
     */
    fun image(
        name: String,
        width: Int,
        height: Int,
    ): RcImage = declare(
        cache = images,
        key = name,
        again = {
            image(
                name = name,
                width = width,
                height = height
            )
        }
    ) {
        val placeholder = BufferedImage(
            width.coerceAtLeast(1),
            height.coerceAtLeast(1),
            BufferedImage.TYPE_INT_ARGB
        )

        rcScope.remoteNamedBitmap(Rc.USER + name, placeholder)
    }

    /**
     * MDI icon [icon], or raw SVG [rawSvg] (HA weather layers). Exactly one should be set.
     * [scale] writes the path in pixels (see [Rc.path]).
     */
    fun path(
        icon: String? = null,
        rawSvg: String? = null,
        scale: Float = 1f
    ): RcPath {
        val svg = rawSvg ?: Icons.path(icon)
        val key = "${scale.toRawBits()}:$svg"

        return declare(
            cache = paths,
            key = key,
            again = {
                path(
                    icon = icon,
                    rawSvg = rawSvg,
                    scale = scale
                )
            }
        ) {
            rcScope.remotePathData(Rc.path(svg, scale))
        }
    }

    /** Every tap this document can send, as encoded [ActionRef]s. */
    val tapActions: Set<String> get() = metas.keys

    /** The encoded tap action [ref], attached to a tappable area. The player sends it back when tapped. */
    fun actionMetadata(ref: ActionRef): RcText {
        val encoded = ref.encode()

        return declare(
            cache = metas,
            key = encoded,
            again = { actionMetadata(ref) }
        ) {
            rcScope.remoteText(encoded)
        }
    }

    /**
     * Registers how to compute variable values from Home Assistant states.
     * [entityId] is the entity they follow, or null when they follow several. Values change without a rebuild.
     */
    fun bindValues(entityId: String?, compute: (Map<String, EntityState>) -> List<VarValue>) {
        bindings += Binding(entityId, compute)
    }

    /**
     * Marks [ref] as a tap whose result on [entityId] can be shown before Home Assistant answers.
     * The session sends the predicted variable values with the document. See [RenderedDoc.predictions].
     */
    fun registerPrediction(ref: ActionRef, entityId: String) {
        predicted[ref.encode()] = ref to entityId
    }

    /**
     * Asks the session to fetch and send the bitmap for [slot] after the document. A second request for the same name
     * is ignored.
     */
    fun requestPicture(slot: PictureSlot) {
        if (pictures.none { it.name == slot.name }) pictures += slot
    }

    /** The component id to give the box [entityId]'s live video plays over, with `Modifier.componentId`. */
    fun liveVideo(entityId: String, crop: Boolean): Int = outputs.addOverlay(
        LiveVideo(
            entityId = entityId,
            componentId = LiveVideo.FIRST_COMPONENT_ID + outputs.overlaysOf<LiveVideo>().size,
            crop = crop,
            page = renderingPage,
        ),
    )

    /** The document is built again when [what] of the entity changes, such as its icon or its list of modes. */
    fun rebuildWhenChanged(entityId: String, what: (EntityState?) -> String) {
        drawnDependencies += Triple(
            first = entityId,
            second = what,
            third = what(states[entityId])
        )
    }

    /**
     * Builds the whole document again every [seconds], for drawn content with no variables (a forecast list, a
     * to-do list). The shortest interval asked for wins. Prefer variables: a rebuild can flash the screen.
     */
    fun rebuildEvery(seconds: Int) = outputs.rebuildEvery(seconds)

    companion object {
        /**
         * Builds a document twice. Variables, colours, paths and texts declared inside a layout component are lost
         * when the player reads the document (still true on alpha25; see `NestingProbeTest`). A first pass finds
         * what [content] declares and the second declares all of it at the top before laying anything out.
         */
        fun build(
            widthPx: Int,
            heightPx: Int,
            description: String,
            newContext: () -> DocContext,
            content: RcScope.(DocContext) -> Unit,
        ): Pair<ByteArray, DocContext> {
            val dry = newContext()

            Rc.document(
                widthPx = widthPx,
                heightPx = heightPx,
                description = description
            ) {
                dry.rcScope = this
                content(dry)
            }

            val docContext = newContext()

            val bytes = Rc.document(
                widthPx = widthPx,
                heightPx = heightPx,
                description = description
            ) {
                docContext.rcScope = this

                for (declaration in dry.declarations) {
                    declaration(docContext)
                }

                content(docContext)
            }

            return bytes to docContext
        }
    }
}

/**
 * Draws [block] in [colorKey] when the tile names a colour. [surfaceColor] surfaces inside the block follow that
 * colour. Lettering stays on the theme.
 */
internal inline fun <T> DocContext.withTileAccent(colorKey: String?, fallback: Pastel, block: DocContext.() -> T): T {
    if (colorKey == null) return block()

    val previous = tileAccentArgb
    tileAccentArgb = accent(colorKey, fallback)

    return try {
        block()
    } finally {
        tileAccentArgb = previous
    }
}

/** A surface. A colour chosen on the tile replaces the page and the accent marks. Lettering keeps [DocContext.role]. */
internal fun DocContext.surfaceColor(r: Role): RcColor = constantColor(surfaceArgb(r))

/** The ARGB [surfaceColor] uses for [r]: the tile's own colour, a darker or softer shade of it, or the theme's. */
internal fun DocContext.surfaceArgb(r: Role): Int {
    val chosen = tileAccentArgb ?: return palette[r]

    return when (r) {
        Role.PAGE, Role.HOME, Role.ACCENT -> chosen
        Role.STRIP, Role.ACCENT_DARK -> darkenAccent(chosen)
        Role.ACCENT_SOFT -> softenAccent(chosen)
        else -> palette[r]
    }
}

/** The overlays of kind [T] this document has so far. See [DocOutputs.overlaysOf]. */
inline fun <reified T : LiveOverlay> DocContext.overlaysOf(): List<T> = outputs.overlaysOf<T>()
