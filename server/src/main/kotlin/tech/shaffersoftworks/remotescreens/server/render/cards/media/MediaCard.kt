@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.cards.media

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcContentScale
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcRowHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcTextAlign
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.clip
import androidx.compose.remote.creation.dsl.horizontalWeight
import androidx.compose.remote.creation.dsl.size
import androidx.compose.remote.creation.dsl.width
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.ControlVerb
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.MediaPlayerState
import tech.shaffersoftworks.remotescreens.server.data.pictures.PictureSource
import tech.shaffersoftworks.remotescreens.server.data.renderdata.PictureSlot
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.Vars
import tech.shaffersoftworks.remotescreens.server.render.cards.CardChrome
import tech.shaffersoftworks.remotescreens.server.render.cards.bar
import tech.shaffersoftworks.remotescreens.server.render.cards.cardWidth
import tech.shaffersoftworks.remotescreens.server.render.cards.entityAction
import tech.shaffersoftworks.remotescreens.server.render.cards.flowKeys
import tech.shaffersoftworks.remotescreens.server.render.cards.section
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.widgets.Type
import tech.shaffersoftworks.remotescreens.server.render.widgets.Weight
import tech.shaffersoftworks.remotescreens.server.render.widgets.icon
import tech.shaffersoftworks.remotescreens.server.render.widgets.key
import tech.shaffersoftworks.remotescreens.server.render.widgets.label
import tech.shaffersoftworks.remotescreens.server.render.widgets.rounded
import tech.shaffersoftworks.remotescreens.server.render.widgets.spacer
import tech.shaffersoftworks.remotescreens.server.render.widgets.withTapAction
import tech.shaffersoftworks.remotescreens.shared.VarValue

private const val MEDIA_ART_MAX_DP = 280f
internal const val PLAY_KEY_DP = 80f
private const val LIBRARY_TAKE = 20
private const val ART_REFRESH_S = 0

/**
 * Media player card. Reads `entity_picture`, `media_title`, `media_artist`, `media_album_name`, the play state,
 * `source_list` and `source`, and the player's library from render data. Taps `previous`, `play_pause` (predicted),
 * `next`, `volume` on a bar, `source` with a source, and `play_media` with `content_type|content_id`.
 */
internal fun DocContext.mediaCard(entityId: String, entityState: EntityState?, width: Float) {
    bindNowPlaying(entityId)
    registerPrediction(entityAction(entityId, "play_pause"), entityId)

    if (cardSizes.panelWidth == null) {
        nowPlaying(entityId, minOf(width, MEDIA_ART_MAX_DP))
    } else {
        panelNowPlaying(entityId, panelMediaArt(entityId, entityState))
    }

    section(i18n.t("ui.volume"))
    bar(entityId = entityId, verb = ControlVerb.VOLUME, width = width)
    mediaSources(entityId, entityState)
    mediaLibrary(entityId)
}

/** What the document and the session call the art of a card. */
internal fun artworkName(entityId: String): String = "art.card.$entityId"

private fun DocContext.requestArtwork(entityId: String, artDp: Float) {
    val px = units.px(artDp).toInt()

    requestPicture(
        PictureSlot(
            name = artworkName(entityId),
            source = PictureSource.Attribute.entityPicture(entityId),
            widthPx = px,
            heightPx = px,
            refreshSeconds = ART_REFRESH_S,
        ),
    )
}

private fun DocContext.bindNowPlaying(entityId: String) {
    bindValues(entityId) { states ->
        val current = states[entityId]
        val player = current?.mediaPlayer

        listOf(
            VarValue.string(Vars.entity(entityId, "title"), player?.mediaTitle.orEmpty()),
            VarValue.string(
                Vars.entity(entityId, "artist"),
                listOfNotNull(player?.mediaArtist, player?.mediaAlbumName).joinToString(" · "),
            ),
            VarValue.int(Vars.entity(entityId, "playing"), playbackVisibility(current, isPlaying = true)),
            VarValue.int(Vars.entity(entityId, "notplaying"), playbackVisibility(current, isPlaying = false)),
        )
    }
}

/** [Vars.VISIBLE] for the pause icon while playing ([isPlaying] true) or the play icon otherwise, else gone. */
internal fun playbackVisibility(current: EntityState?, isPlaying: Boolean): Int {
    val playing = current?.mediaPlayerState == MediaPlayerState.PLAYING
    val shown = if (isPlaying) playing else !playing

    return if (shown) Vars.VISIBLE else Vars.GONE
}

private fun DocContext.nowPlaying(entityId: String, artDp: Float) {
    val px = units.px(artDp).toInt()

    requestArtwork(entityId, artDp)

    rcScope.Column(cardWidth(), horizontal = RcHorizontalPositioning.Center) {
        val doc = this@nowPlaying

        Image(
            image = doc.image(name = artworkName(entityId), width = px, height = px),
            modifier = Modifier.size(
                doc.units.px(artDp),
                doc.units.px(artDp)
            ).clip(doc.rounded(CardChrome.PANEL_PAD_DP)),
            contentScale = RcContentScale.Crop,
        )

        doc.spacer(CardChrome.HEADER_GAP_DP)
        doc.songWords(entityId, RcTextAlign.Center)
        doc.spacer(CardChrome.HEADER_GAP_DP)
        doc.transport(entityId)
    }
}

/** As [nowPlaying], with [art] where an ESP32 panel has room for it: above the title, beside it, or not at all. */
private fun DocContext.panelNowPlaying(entityId: String, art: PanelMediaArt?) {
    if (art != null) requestArtwork(entityId, art.sizeDp)

    rcScope.Column(cardWidth(), horizontal = RcHorizontalPositioning.Center) {
        val doc = this@panelNowPlaying

        if (art == null || art.isAbove) {
            if (art != null) {
                doc.panelArtwork(entityId, art.sizeDp)
                doc.spacer(CardChrome.HEADER_GAP_DP)
            }

            doc.songWords(entityId, RcTextAlign.Center)
        } else {
            Row(doc.cardWidth(), vertical = RcVerticalPositioning.Center) {
                doc.panelArtwork(entityId, art.sizeDp)
                Spacer(Modifier.width(doc.units.px(CardChrome.SECTION_GAP_DP)))

                Column(Modifier.horizontalWeight(1f)) {
                    doc.songWords(entityId, RcTextAlign.Start)
                }
            }
        }

        doc.spacer(CardChrome.HEADER_GAP_DP)
        doc.transport(entityId)
    }
}

private fun DocContext.songWords(entityId: String, align: RcTextAlign) {
    label(
        text = text(Vars.entity(entityId, "title")),
        sp = Type.HEADLINE,
        color = role(Role.INK),
        weight = Weight.SEMI_BOLD,
        align = align,
    )

    label(
        text = text(Vars.entity(entityId, "artist")),
        sp = Type.BODY,
        color = role(Role.INK_SOFT),
        align = align,
    )
}

private fun DocContext.transport(entityId: String) {
    rcScope.Row(
        horizontal = RcRowHorizontalPositioning.Center,
        vertical = RcVerticalPositioning.Center,
    ) {
        val doc = this@transport
        doc.mediaKey(entityId = entityId, verb = "previous", icon = "skip-previous")
        Spacer(Modifier.width(doc.units.px(CardChrome.MEDIA_KEY_GAP_DP)))
        doc.playPauseKey(entityId)
        Spacer(Modifier.width(doc.units.px(CardChrome.MEDIA_KEY_GAP_DP)))
        doc.mediaKey(entityId = entityId, verb = "next", icon = "skip-next")
    }
}

private fun DocContext.mediaKey(entityId: String, verb: String, icon: String) {
    key(
        ref = entityAction(entityId, verb),
        icon = icon,
        heightDp = cardSizes.mediaKey,
        widthDp = cardSizes.mediaKey,
        round = true,
    )
}

private fun DocContext.playPauseKey(entityId: String) {
    rcScope.Box(
        modifier = withTapAction(
            Modifier.size(units.px(cardSizes.playKey), units.px(cardSizes.playKey))
                .clip(rounded(cardSizes.playKey / 2f))
                .background(role(Role.KEY_ON)),
            entityAction(entityId, "play_pause"),
        ),
        horizontal = RcHorizontalPositioning.Center,
        vertical = RcVerticalPositioning.Center,
    ) {
        val doc = this@playPauseKey

        doc.icon(
            name = "pause",
            sizeDp = CardChrome.CLOSE_KEY_DP,
            color = doc.role(Role.KEY_ON_INK),
            visible = doc.int(Vars.entity(entityId, "playing")),
        )

        doc.icon(
            name = "play",
            sizeDp = CardChrome.CLOSE_KEY_DP,
            color = doc.role(Role.KEY_ON_INK),
            visible = doc.int(Vars.entity(entityId, "notplaying")),
        )
    }
}

private fun DocContext.mediaSources(entityId: String, entityState: EntityState?) {
    val sources = entityState?.mediaPlayer?.sourceList.orEmpty()

    if (sources.isEmpty()) return

    rebuildWhenChanged(entityId) { it?.mediaPlayer?.sourceList?.joinToString().orEmpty() }
    section(i18n.t("ui.sources"))

    flowKeys(
        entityId = entityId,
        verb = "source",
        choices = sources.take(CardChrome.SOURCES_TAKE).map { it to it },
    ) { it.mediaPlayer.source }
}

private fun DocContext.mediaLibrary(entityId: String) {
    val library = data.browse[entityId].orEmpty().filter { it.canPlay }.take(LIBRARY_TAKE)

    if (library.isEmpty()) return

    section(i18n.t("ui.library"))

    for ((title, contentId, contentType) in library) {
        key(
            ref = entityAction(entityId = entityId, verb = "play_media", arg = "$contentType|$contentId"),
            text = title,
            icon = "play-circle-outline",
            heightDp = CardChrome.FLOW_KEY_H_DP,
            modifier = cardWidth(),
        )

        spacer(CardChrome.ROW_GAP_DP)
    }
}
