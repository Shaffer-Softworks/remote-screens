package tech.shaffersoftworks.remotescreens.player.ui.views

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import tech.shaffersoftworks.remotescreens.player.R
import tech.shaffersoftworks.remotescreens.player.ui.theme.RemoteScreensTheme
import tech.shaffersoftworks.remotescreens.shared.ServerMessage

private const val ICON_VIEWPORT = 24f
private const val TAB_END_DP = 40
private const val NEEDS_YOU_DOT_DP = 10

/** Material Design Icons `bell-outline`, on its 24 × 24 grid. */
private const val BELL_PATH =
    "M10 21H14C14 22.1 13.1 23 12 23S10 22.1 10 21M21 19V20H3V19L5 17V11C5 7.9 7 5.2 10 4.3V4C10 2.9 10.9 2 12 2" +
        "S14 2.9 14 4V4.3C17 5.2 19 7.9 19 11V17L21 19M17 11C17 8.2 14.8 6 12 6S7 8.2 7 11V18H17V11Z"

/** How near the top edge a drag must start to pull the shade, and how far down it must go. */
val SHADE_EDGE: Dp = 32.dp
val SHADE_PULL: Dp = 56.dp

/**
 * The notification pull tab at the top right: the unread count, with a red dot while an alert still needs someone.
 * It stays while anything is unread; a tap opens the shade. With nothing unread only the swipe down from the top
 * edge opens it.
 */
@Composable
fun NotificationPullTab(
    tab: ServerMessage.NotificationTab,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (tab.unread <= 0 && !tab.needsYou) return

    val description = if (tab.needsYou) {
        stringResource(R.string.open_notifications_needs_you, tab.unread)
    } else {
        stringResource(R.string.open_notifications, tab.unread)
    }

    val bell = remember { PathParser().parsePathString(BELL_PATH).toPath() }

    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopEnd) {
        Surface(
            modifier = Modifier
                .padding(end = TAB_END_DP.dp)
                .heightIn(min = 44.dp)
                .semantics {
                    contentDescription = description
                    role = Role.Button
                }
                .clickable(onClick = onOpen),
            shape = RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            shadowElevation = 4.dp,
        ) {
            Row(
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (tab.needsYou) {
                    Box(
                        Modifier
                            .size(NEEDS_YOU_DOT_DP.dp)
                            .background(MaterialTheme.colorScheme.error, CircleShape),
                    )
                }

                val ink = MaterialTheme.colorScheme.onSurface

                Canvas(Modifier.size(20.dp)) {
                    scale(size.width / ICON_VIEWPORT, pivot = Offset.Zero) {
                        drawPath(bell, ink)
                    }
                }

                if (tab.unread > 0) {
                    Text(tab.unread.toString(), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

/**
 * Calls [onPull] when a drag that starts within [SHADE_EDGE] of the top goes [SHADE_PULL] down. It watches before the
 * document does and takes only that drag, so taps and other drags near the top still reach the page.
 */
suspend fun PointerInputScope.detectShadePull(onPull: () -> Unit) {
    val edge = SHADE_EDGE.toPx()
    val pull = SHADE_PULL.toPx()

    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)

        if (down.position.y > edge) return@awaitEachGesture

        var isTracking = true

        while (isTracking) {
            val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
            val isPulled = change != null && change.pressed && change.position.y - down.position.y > pull

            if (isPulled) {
                change.consume()
                onPull()
            }

            isTracking = change != null && change.pressed && !isPulled
        }
    }
}

/** Only touches the top edge region; the rest of the screen is left alone. */
fun Modifier.shadePull(isEnabled: Boolean, onPull: () -> Unit): Modifier =
    if (isEnabled) pointerInput(onPull) { detectShadePull(onPull) } else this

@Preview(name = "Unread", widthDp = 800, heightDp = 480)
@Composable
private fun NotificationPullTabUnreadPreview() {
    RemoteScreensTheme {
        NotificationPullTab(
            tab = ServerMessage.NotificationTab(visible = true, unread = 2),
            onOpen = {},
        )
    }
}

@Preview(name = "Needs you", widthDp = 800, heightDp = 480)
@Composable
private fun NotificationPullTabPreview() {
    RemoteScreensTheme {
        NotificationPullTab(
            tab = ServerMessage.NotificationTab(visible = true, unread = 4, needsYou = true),
            onOpen = {},
        )
    }
}
