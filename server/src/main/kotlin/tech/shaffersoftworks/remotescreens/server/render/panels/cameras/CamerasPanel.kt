@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.panels.cameras

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcComponentId
import androidx.compose.remote.creation.dsl.RcContentScale
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.componentId
import androidx.compose.remote.creation.dsl.fillMaxHeight
import androidx.compose.remote.creation.dsl.fillMaxSize
import androidx.compose.remote.creation.dsl.fillMaxWidth
import androidx.compose.remote.creation.dsl.height
import androidx.compose.remote.creation.dsl.horizontalWeight
import androidx.compose.remote.creation.dsl.padding
import androidx.compose.remote.creation.dsl.size
import androidx.compose.remote.creation.dsl.verticalWeight
import androidx.compose.remote.creation.dsl.visibility
import androidx.compose.remote.creation.dsl.width
import tech.shaffersoftworks.remotescreens.server.data.pictures.PictureSource
import tech.shaffersoftworks.remotescreens.server.data.renderdata.PictureSlot
import tech.shaffersoftworks.remotescreens.server.feature.cameras.CameraEntry
import tech.shaffersoftworks.remotescreens.server.feature.cameras.CamerasUiState
import tech.shaffersoftworks.remotescreens.server.feature.cameras.cameraEntries
import tech.shaffersoftworks.remotescreens.server.feature.cameras.displayName
import tech.shaffersoftworks.remotescreens.server.feature.cameras.selectedCamera
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.Vars
import tech.shaffersoftworks.remotescreens.server.render.keptVerticalScroll
import tech.shaffersoftworks.remotescreens.server.render.surfaceColor
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.tiles.TileBox
import tech.shaffersoftworks.remotescreens.server.render.widgets.label
import tech.shaffersoftworks.remotescreens.server.render.widgets.spinner
import tech.shaffersoftworks.remotescreens.server.render.widgets.withTapAction
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.Tile
import tech.shaffersoftworks.remotescreens.shared.Verb
import tech.shaffersoftworks.remotescreens.server.render.panels.cameras.CamerasMetrics as M

private const val ALPHA_SHIFT = 24
private const val RGB_MASK = 0xFFFFFF

/** How often the list's stills are fetched again while the page is on show. */
private const val LIST_REFRESH_S = 10

/** The page's scale, and its size in dp. */
internal class CamerasLayout(val scale: Float, val pageW: Float, val pageH: Float) {
    fun dp(value: Float): Float = value * scale
    fun sp(value: Float): Float = maxOf(value * scale, M.SMALL_LABEL_MIN_SP)

    val listW: Float get() = dp(M.LIST_W_DP)

    /** The right pane's width and the height under the camera's name, which the video fills. */
    val videoW: Float get() = pageW - listW - 2 * dp(M.DETAIL_PAD_DP)
    val videoH: Float
        get() = pageH - 2 * dp(M.DETAIL_PAD_DP) - sp(M.DETAIL_NAME_SP) * M.LINE_HEIGHT_RATIO - dp(M.DETAIL_GAP_DP)
}

/**
 * RPI's cameras page (`CamerasScreen`): the tile's cameras in a list on the left, and the live stream of the one
 * chosen on the right. Nothing is chosen until a row is tapped.
 */
fun DocContext.camerasPanel(tile: Tile, box: TileBox) {
    val ui = data.camerasUi[tile.id] ?: CamerasUiState()
    val cameras = tile.cameraEntries()
    val selected = cameras.selectedCamera(ui.selectedCamera)
    val layout = CamerasLayout(scale = pageScale(box), pageW = box.w, pageH = box.h)

    rcScope.Row(Modifier.fillMaxSize().background(surfaceColor(Role.PAGE))) {
        val doc = this@camerasPanel
        doc.cameraList(tileId = tile.id, cameras = cameras, layout = layout)
        doc.selectedCameraPane(selected, layout)
    }
}

private fun pageScale(box: TileBox): Float =
    minOf(box.w / M.BASE_W, box.h / M.BASE_H).coerceIn(M.LAYOUT_SCALE_MIN, M.LAYOUT_SCALE_MAX)

/** The grey list: RPI's teal bar, "CAMERAS", and a row per camera. */
private fun DocContext.cameraList(tileId: String, cameras: List<CameraEntry>, layout: CamerasLayout) {
    rcScope.Column(
        Modifier.width(units.px(layout.listW)).fillMaxHeight().background(surfaceColor(Role.STRIP))
            .padding(start = 0f, top = units.px(layout.dp(M.LIST_TOP_DP)), end = 0f, bottom = 0f),
    ) {
        val doc = this@cameraList

        Row {
            Spacer(Modifier.width(doc.units.px(layout.dp(M.ACCENT_BAR_START_DP))))

            Box(
                Modifier.size(
                    doc.units.px(layout.dp(M.ACCENT_BAR_W_DP - M.ACCENT_BAR_START_DP)),
                    doc.units.px(layout.dp(M.ACCENT_BAR_H_DP)),
                ).background(doc.surfaceColor(Role.ACCENT_DARK)),
            )
        }

        Spacer(Modifier.height(doc.units.px(layout.dp(M.TITLE_GAP_DP))))

        doc.label(
            text = doc.i18n.t("ui.cameras_title"),
            sp = layout.sp(M.TITLE_SP),
            color = doc.role(Role.INK),
            modifier = Modifier.padding(
                start = doc.units.px(layout.dp(M.TITLE_START_DP)),
                top = 0f,
                end = 0f,
                bottom = 0f,
            ),
        )

        val pad = doc.units.px(layout.dp(M.LIST_PAD_DP))

        Column(
            Modifier.fillMaxWidth()
                .verticalWeight(1f)
                .keptVerticalScroll("cameras.$tileId")
                .padding(start = pad, top = pad, end = pad, bottom = pad),
        ) {
            cameras.forEachIndexed { index, camera ->
                if (index > 0) Spacer(Modifier.height(doc.units.px(layout.dp(M.ITEM_GAP_DP))))

                doc.cameraRow(tileId = tileId, camera = camera, layout = layout)
            }
        }
    }
}

/**
 * RPI's `CameraListItemView`: the camera's still cropped to fill the row, a half-transparent teal bar along its
 * bottom, and the name on the bar.
 */
private fun DocContext.cameraRow(tileId: String, camera: CameraEntry, layout: CamerasLayout) {
    // Named by tile: the same camera on two pages is two pictures, each refreshed on its own page.
    val pictureName = "cam.list.$tileId.${camera.entityId}"
    val imageW = units.px(layout.dp(M.ITEM_IMAGE_W_DP))
    val rowH = units.px(layout.dp(M.ITEM_H_DP))

    requestPicture(
        PictureSlot(
            name = pictureName,
            source = PictureSource.Camera(camera.entityId),
            widthPx = imageW.toInt().coerceAtLeast(1),
            heightPx = rowH.toInt().coerceAtLeast(1),
            refreshSeconds = LIST_REFRESH_S,
            refreshPage = renderingPage,
        ),
    )

    val barColor = constantColor((M.ITEM_BAR_ALPHA shl ALPHA_SHIFT) or (palette[Role.ACCENT_DARK] and RGB_MASK))

    rcScope.Box(
        modifier = withTapAction(
            Modifier.fillMaxWidth().height(rowH),
            ActionRef(tile = tileId, verb = Verb.CAMERAS_SELECT, arg = camera.entityId),
        ),
        horizontal = RcHorizontalPositioning.Center,
        vertical = RcVerticalPositioning.Bottom,
    ) {
        val doc = this@cameraRow

        Image(
            image = doc.image(
                name = pictureName,
                width = imageW.toInt().coerceAtLeast(1),
                height = rowH.toInt().coerceAtLeast(1)
            ),
            modifier = Modifier.size(imageW, rowH),
            contentScale = RcContentScale.Crop,
        )

        Box(
            Modifier.width(imageW).height(doc.units.px(layout.dp(M.ITEM_BAR_H_DP))).background(barColor),
            vertical = RcVerticalPositioning.Center,
        ) {
            doc.label(
                text = camera.displayName(doc.states[camera.entityId]),
                sp = layout.sp(M.ITEM_LABEL_SP),
                color = doc.role(Role.INK),
                modifier = Modifier.padding(
                    start = doc.units.px(layout.dp(M.ITEM_LABEL_START_DP)),
                    top = 0f,
                    end = 0f,
                    bottom = 0f,
                ),
            )
        }
    }
}

/** The chosen camera's name over its live video; blank until a camera is chosen, as RPI's right pane is. */
private fun DocContext.selectedCameraPane(selected: CameraEntry?, layout: CamerasLayout) {
    val pad = units.px(layout.dp(M.DETAIL_PAD_DP))

    rcScope.Column(
        Modifier.horizontalWeight(1f).fillMaxHeight().padding(start = pad, top = pad, end = pad, bottom = pad),
    ) {
        val doc = this@selectedCameraPane

        if (selected == null) return@Column

        doc.label(
            text = selected.displayName(doc.states[selected.entityId]),
            sp = layout.sp(M.DETAIL_NAME_SP),
            color = doc.role(Role.INK),
            modifier = Modifier.padding(
                start = doc.units.px(layout.dp(M.DETAIL_NAME_START_DP)),
                top = 0f,
                end = 0f,
                bottom = 0f,
            ),
        )

        Spacer(Modifier.height(doc.units.px(layout.dp(M.DETAIL_GAP_DP))))
        doc.liveVideoBox(selected.entityId, layout)
    }
}

/**
 * Where the camera's live video plays: the same spinner then video, falling back to a still, as the camera card.
 * The still is only shown when the stream fails (`cam_still`), and the spinner hides then (`cam_waiting`).
 */
private fun DocContext.liveVideoBox(entityId: String, layout: CamerasLayout) {
    val pictureName = "cam.card.$entityId"
    val pictureW = units.px(layout.videoW).toInt().coerceAtLeast(1)
    val pictureH = units.px(layout.videoH).toInt().coerceAtLeast(1)

    requestPicture(
        PictureSlot(
            name = pictureName,
            source = PictureSource.Camera(entityId),
            widthPx = pictureW,
            heightPx = pictureH,
            refreshSeconds = 0,
            crop = false,
        ),
    )

    val video = liveVideo(entityId, crop = false)
    val waiting = int(Vars.entity(entityId, Vars.KEY_CAM_WAITING), Vars.VISIBLE)
    val still = int(Vars.entity(entityId, Vars.KEY_CAM_STILL), Vars.GONE)

    rcScope.Box(
        modifier = Modifier.fillMaxWidth()
            .verticalWeight(1f)
            .background(role(Role.TRACK))
            .componentId(RcComponentId.of(video)),
        horizontal = RcHorizontalPositioning.Center,
        vertical = RcVerticalPositioning.Center,
    ) {
        val doc = this@liveVideoBox

        Image(
            image = doc.image(name = pictureName, width = pictureW, height = pictureH),
            modifier = Modifier.fillMaxSize().visibility(still),
            contentScale = RcContentScale.Fit,
        )

        doc.spinner(sizeDp = M.SPINNER_DP * layout.scale, color = doc.role(Role.ACCENT), visible = waiting)
    }
}
