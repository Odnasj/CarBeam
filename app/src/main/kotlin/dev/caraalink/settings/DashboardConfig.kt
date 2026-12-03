package dev.caraalink.settings

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class HomeModule {
    PROFILES,
    STREAMING,
    TELEMETRY,
    QUICK_DIAGNOSTICS,
    TUTORIAL_CARD,
}

enum class ShortcutType {
    APP,
    WEB,
}

data class CustomShortcut(
    val id: String,
    val label: String,
    val type: ShortcutType,
    val target: String,
)

data class DashboardConfig(
    val moduleOrder: List<HomeModule> = HomeModule.entries.toList(),
    val enabledModules: Set<HomeModule> = HomeModule.entries.toSet(),
    val customShortcuts: List<CustomShortcut> = emptyList(),
) {
    fun visibleModules(): List<HomeModule> = moduleOrder.filter { it in enabledModules }

    fun toggleModule(module: HomeModule, enabled: Boolean): DashboardConfig = copy(
        enabledModules = if (enabled) enabledModules + module else enabledModules - module,
    )

    fun moveModule(module: HomeModule, delta: Int): DashboardConfig {
        val current = moduleOrder.toMutableList()
        val index = current.indexOf(module)
        if (index < 0) return this
        val target = (index + delta).coerceIn(0, current.lastIndex)
        if (target == index) return this
        current.removeAt(index)
        current.add(target, module)
        return copy(moduleOrder = current)
    }

    fun addShortcut(label: String, type: ShortcutType, target: String): DashboardConfig {
        val cleanLabel = label.trim().take(40)
        val cleanTarget = target.trim()
        if (cleanLabel.isEmpty() || cleanTarget.isEmpty()) return this
        val shortcut = CustomShortcut(
            id = UUID.randomUUID().toString(),
            label = cleanLabel,
            type = type,
            target = cleanTarget,
        )
        return copy(customShortcuts = customShortcuts + shortcut)
    }

    fun removeShortcut(id: String): DashboardConfig =
        copy(customShortcuts = customShortcuts.filterNot { it.id == id })

    fun toJson(): String {
        val root = JSONObject()
        root.put("order", JSONArray(moduleOrder.map { it.name }))
        root.put("enabled", JSONArray(enabledModules.map { it.name }))
        val shortcutsArr = JSONArray()
        for (shortcut in customShortcuts) {
            shortcutsArr.put(
                JSONObject()
                    .put("id", shortcut.id)
                    .put("label", shortcut.label)
                    .put("type", shortcut.type.name)
                    .put("target", shortcut.target),
            )
        }
        root.put("shortcuts", shortcutsArr)
        return root.toString()
    }

    companion object {
        fun default(): DashboardConfig = DashboardConfig()

        fun fromJson(raw: String?): DashboardConfig {
            if (raw.isNullOrBlank()) return default()
            return runCatching {
                val root = JSONObject(raw)
                val orderArr = root.optJSONArray("order")
                val parsedOrder = buildList {
                    if (orderArr != null) {
                        for (i in 0 until orderArr.length()) {
                            val name = orderArr.optString(i)
                            HomeModule.entries.firstOrNull { it.name == name }?.let { module ->
                                if (module !in this) add(module)
                            }
                        }
                    }
                    for (module in HomeModule.entries) {
                        if (module !in this) add(module)
                    }
                }

                val enabledArr = root.optJSONArray("enabled")
                val parsedEnabled = if (enabledArr == null) {
                    HomeModule.entries.toSet()
                } else {
                    buildSet {
                        for (i in 0 until enabledArr.length()) {
                            val name = enabledArr.optString(i)
                            HomeModule.entries.firstOrNull { it.name == name }?.let(::add)
                        }
                    }
                }

                val shortcutsArr = root.optJSONArray("shortcuts")
                val parsedShortcuts = buildList {
                    if (shortcutsArr != null) {
                        for (i in 0 until shortcutsArr.length()) {
                            val item = shortcutsArr.optJSONObject(i) ?: continue
                            val id = item.optString("id").ifBlank { UUID.randomUUID().toString() }
                            val label = item.optString("label").trim()
                            val type = ShortcutType.entries.firstOrNull { it.name == item.optString("type") }
                                ?: ShortcutType.WEB
                            val target = item.optString("target").trim()
                            if (label.isNotEmpty() && target.isNotEmpty()) {
                                add(CustomShortcut(id, label, type, target))
                            }
                        }
                    }
                }

                DashboardConfig(
                    moduleOrder = parsedOrder,
                    enabledModules = parsedEnabled,
                    customShortcuts = parsedShortcuts,
                )
            }.getOrElse { default() }
        }

        fun load(context: Context): DashboardConfig =
            fromJson(AppSettings.dashboardConfigJson(context))

        fun save(context: Context, config: DashboardConfig) {
            AppSettings.setDashboardConfigJson(context, config.toJson())
        }
    }
}
