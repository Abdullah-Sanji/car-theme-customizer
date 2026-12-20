package app.songhome.launcher.layout

import kotlinx.serialization.Serializable

@Serializable
enum class NavApp { MAPS, WAZE }

@Serializable
data class Place(
    val label: String,
    val icon: String = "📍",
    val query: String,
    val app: NavApp = NavApp.MAPS,
) {
    companion object {
        const val MAX = 4
        const val MAX_LABEL = 24
        const val MAX_QUERY = 200
        val ICONS = listOf("🏠", "🏢", "🕌", "⛽", "🛒", "🏥", "🎓", "📍")
    }
}
