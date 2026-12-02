package tech.shaffersoftworks.remotescreens.server.service

import tech.shaffersoftworks.remotescreens.server.data.layout.LayoutRepository
import tech.shaffersoftworks.remotescreens.server.render.theme.ResolvedTheme
import tech.shaffersoftworks.remotescreens.server.render.theme.Themes
import tech.shaffersoftworks.remotescreens.server.service.validation.ThemeValidator
import tech.shaffersoftworks.remotescreens.shared.Theme
import io.ktor.server.plugins.BadRequestException

/** The built-in themes and the custom ones the editor stores. */
class ThemeService(private val layoutRepository: LayoutRepository) {

    /** The built-in themes and the stored custom ones, resolved to their colours. */
    fun allThemes(): List<ResolvedTheme> = Themes.all(layoutRepository.layout.value.themes)

    /**
     * Checks [theme] with [ThemeValidator] under [themeId], then adds it or replaces the stored one with that id.
     * Returns it resolved.
     */
    fun saveTheme(themeId: String, theme: Theme): ResolvedTheme {
        val validated = ThemeValidator.validate(
            theme.copy(id = themeId),
            layoutRepository.layout.value.themes,
        )

        layoutRepository.update { layout ->
            val themes = if (layout.themes.any { it.id == themeId }) {
                layout.themes.map { if (it.id == themeId) validated else it }
            } else {
                layout.themes + validated
            }

            layout.copy(themes = themes)
        }

        return allThemes().first { it.id == themeId }
    }

    /** Removes a custom theme. A built-in theme fails with a bad request; an unknown id does nothing. */
    fun deleteTheme(themeId: String) {
        if (Themes.isBuiltin(
                themeId,
            )) {
            throw BadRequestException("A built-in theme cannot be deleted")
        }

        layoutRepository.update { layout -> layout.copy(
            themes = layout.themes.filterNot { it.id == themeId },
        ) }
    }
}
