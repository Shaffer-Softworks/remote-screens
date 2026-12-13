package tech.shaffersoftworks.remotescreens.player.ui.screens.player.remote

import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.RcProfiles
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.core.operations.Header
import androidx.compose.remote.core.operations.layout.Component
import androidx.compose.remote.core.operations.layout.LayoutComponent
import androidx.compose.remote.core.operations.layout.managers.StateLayout
import androidx.compose.remote.creation.JvmRcPlatformServices
import androidx.compose.remote.creation.RemoteComposeWriter
import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcHeaderTag
import androidx.compose.remote.creation.dsl.RcProfile
import androidx.compose.remote.creation.dsl.createRcBuffer
import androidx.compose.remote.creation.dsl.size
import androidx.compose.remote.creation.profile.Profile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.ByteArrayInputStream

class DocumentStatesTest {
    @Test
    fun aNewDocumentOpensOnItsPageInsteadOfAnimatingFromTheFirst() {
        val root = parse(pagesDocument())
        val pages = stateLayouts(root).single()

        // What the library does on its own: state 0 until the first paint, which then animates to the page.
        assertEquals(0, pages.currentLayoutIndex)

        DocumentStates.settle(root) { SHOWN_PAGE }

        assertEquals(SHOWN_PAGE, pages.currentLayoutIndex)
        assertEquals(SHOWN_PAGE, pages.previousLayoutIndex)
        assertEquals(SHOWN_PAGE, pages.measuredLayoutIndex)
        assertFalse(pages.inTransition)
    }

    private fun parse(bytes: ByteArray): Component {
        val document = CoreDocument()
        document.initFromBuffer(RemoteComposeBuffer.fromInputStream(ByteArrayInputStream(bytes)))

        return checkNotNull(document.rootLayoutComponent)
    }

    private fun stateLayouts(root: Component): List<StateLayout> {
        val found = mutableListOf<StateLayout>()

        fun walk(component: Component) {
            if (component is StateLayout) found += component

            for (operation in component.mList) {
                val nested = operation as? Component ?: continue
                walk(nested)
            }

            val laidOut = (component as? LayoutComponent)?.childrenComponents ?: return

            for (child in laidOut) walk(child)
        }

        walk(root)

        return found.distinct()
    }

    private fun pagesDocument(): ByteArray = createRcBuffer(
        profile = RcProfile(profile),
        RcHeaderTag.docWidth(WIDTH),
        RcHeaderTag.docHeight(HEIGHT),
        RcHeaderTag.contentDescription("pages"),
        RcHeaderTag.raw(tag = Header.DOC_PROFILES, value = PROFILES),
    ) {
        StateLayout(remoteNamedInteger(PAGE_NAME, SHOWN_PAGE), Modifier.size(PAGE_SIZE, PAGE_SIZE)) {
            repeat(PAGE_COUNT) {
                Box(Modifier.size(PAGE_SIZE, PAGE_SIZE))
            }
        }
    }

    private companion object {
        const val WIDTH = 200
        const val HEIGHT = 200
        const val PAGE_SIZE = 100f
        const val PAGE_COUNT = 3
        const val SHOWN_PAGE = 2
        const val PAGE_NAME = "USER:page"
        const val PROFILES = RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL

        val profile: Profile = Profile(
            CoreDocument.DOCUMENT_API_LEVEL,
            PROFILES,
            JvmRcPlatformServices(),
        ) { info, writerProfile, callback ->
            RemoteComposeWriter(info, null, writerProfile, callback)
        }
    }
}
