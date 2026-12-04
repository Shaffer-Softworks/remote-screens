package tech.shaffersoftworks.remotescreens.server.render.freeform

import tech.shaffersoftworks.remotescreens.shared.LayoutData

/** The prop of a free-form `text` that holds a Home Assistant template to show instead of its `text`. */
const val TEMPLATE_PROP = "template"

/**
 * The templates of every unbound free-form `text` on every screen. The add-on has Home Assistant render these while
 * they are in the layout (`HomeAssistant.followTemplates`).
 */
fun LayoutData.liveTemplates(): Set<String> = screens.asSequence()
    .flatMap { screen -> screen.pages }
    .mapNotNull { page -> page.root }
    .flatMap { root -> root.walk() }
    .filter { node -> node.type == "text" && node.bind == null }
    .mapNotNull { node -> node.props[TEMPLATE_PROP]?.takeIf { it.isNotBlank() } }
    .toSet()
