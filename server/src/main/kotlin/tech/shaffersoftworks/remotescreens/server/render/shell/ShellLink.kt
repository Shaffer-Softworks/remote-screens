package tech.shaffersoftworks.remotescreens.server.render.shell

import tech.shaffersoftworks.remotescreens.shared.ActionRef

internal data class ShellLink(val title: String, val icon: String, val ref: ActionRef, val isCurrent: Boolean)
