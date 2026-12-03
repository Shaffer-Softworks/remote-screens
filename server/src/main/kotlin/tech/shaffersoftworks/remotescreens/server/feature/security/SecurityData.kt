package tech.shaffersoftworks.remotescreens.server.feature.security

/**
 * The security feature's data: each security page's [ui] state (the chosen section). `RenderDataRepository` copies it
 * into `RenderData.securityUi`; [SecurityActions] changes it.
 *
 * One instance serves the whole add-on, so every tablet shares it (see [SecurityUiStore]).
 */
class SecurityData(
    val ui: SecurityUiStore = SecurityUiStore(),
)
