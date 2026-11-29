package com.example.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.ui.components.NucleoIcons
import com.example.ui.theme.AccentAmber
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.AccentEmerald
import com.example.ui.theme.AccentIndigo
import com.example.ui.theme.AccentRose

object Routes {
    const val CHAT = "chat"
    const val ASSISTANTS = "assistants"
    const val MODELS = "models"
    const val INFERENCE_SETTINGS = "inference_settings"
    const val SETTINGS = "settings"
}

enum class TopDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    CHAT(
        route = Routes.CHAT,
        label = "Chat",
        selectedIcon = NucleoIcons.ChatBubble,
        unselectedIcon = NucleoIcons.ChatBubbleOutline,
        testTag = "nav_tab_chat"
    ),
    ASSISTANTS(
        route = Routes.ASSISTANTS,
        label = "Assistentes",
        selectedIcon = NucleoIcons.Psychology,
        unselectedIcon = NucleoIcons.PsychologyOutlined,
        testTag = "nav_tab_assistants"
    ),
    MODELS(
        route = Routes.MODELS,
        label = "Modelos",
        selectedIcon = NucleoIcons.Memory,
        unselectedIcon = NucleoIcons.MemoryOutlined,
        testTag = "nav_tab_models"
    ),
    SETTINGS(
        route = Routes.SETTINGS,
        label = "Ajustes",
        selectedIcon = Icons.Filled.Settings,
        unselectedIcon = NucleoIcons.SettingsOutlined,
        testTag = "nav_tab_settings"
    )
}

object AssistantStyleRegistry {
    val iconOptions = listOf(
        "ATOM" to "Núcleo",
        "CODE" to "Código",
        "EDIT" to "Redação",
        "SCHOOL" to "Tutor",
        "SUMMARIZE" to "Resumo"
    )

    val accentOptions = listOf(
        "CYAN" to "Ciano",
        "EMERALD" to "Esmeralda",
        "AMBER" to "Âmbar",
        "INDIGO" to "Índigo",
        "ROSE" to "Rosa"
    )

    fun iconFor(key: String): ImageVector = when (key) {
        "CODE" -> NucleoIcons.Code
        "EDIT" -> NucleoIcons.EditNote
        "SCHOOL" -> NucleoIcons.School
        "SUMMARIZE" -> NucleoIcons.Description
        else -> NucleoIcons.AutoAwesome
    }

    fun accentColorFor(tag: String): Color = when (tag) {
        "EMERALD" -> AccentEmerald
        "AMBER" -> AccentAmber
        "INDIGO" -> AccentIndigo
        "ROSE" -> AccentRose
        else -> AccentCyan
    }
}
