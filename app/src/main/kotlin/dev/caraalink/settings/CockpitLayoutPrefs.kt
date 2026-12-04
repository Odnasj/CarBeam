package dev.caraalink.settings

import android.content.Context
import org.json.JSONObject

enum class CockpitElementSize(
    val key: String,
    val scale: Float,
    val badge: String,
) {
    SMALL("small", 0.82f, "S"),
    MEDIUM("medium", 1.0f, "M"),
    LARGE("large", 1.24f, "L"),
    ;

    fun stepped(delta: Int): CockpitElementSize {
        val list = entries
        val idx = (ordinal + delta).coerceIn(0, list.lastIndex)
        return list[idx]
    }

    companion object {
        fun fromKey(raw: String?): CockpitElementSize =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: MEDIUM
    }
}

enum class InicioSplitPreset(
    val key: String,
    val roadWeight: Float,
    val stackWeight: Float,
    val ratioLabel: String,
) {
    COMPACT_ROAD("compact", 0.50f, 0.50f, "50 / 50"),
    BALANCED("balanced", 0.58f, 0.42f, "58 / 42"),
    WIDE_ROAD("wide", 0.66f, 0.34f, "66 / 34"),
    ;

    fun stepped(delta: Int): InicioSplitPreset {
        val list = entries
        val idx = (ordinal + delta).coerceIn(0, list.lastIndex)
        return list[idx]
    }

    companion object {
        fun fromKey(raw: String?): InicioSplitPreset =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: BALANCED
    }
}

enum class WidgetsSplitPreset(
    val key: String,
    val bentoWeight: Float,
    val studioWeight: Float,
    val ratioLabel: String,
) {
    COMPACT_BENTO("compact", 0.46f, 0.54f, "46 / 54"),
    BALANCED("balanced", 0.54f, 0.46f, "54 / 46"),
    WIDE_BENTO("wide", 0.62f, 0.38f, "62 / 38"),
    ;

    fun stepped(delta: Int): WidgetsSplitPreset {
        val list = entries
        val idx = (ordinal + delta).coerceIn(0, list.lastIndex)
        return list[idx]
    }

    companion object {
        fun fromKey(raw: String?): WidgetsSplitPreset =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: BALANCED
    }
}

enum class CockpitWidgetSlot {
    CLOCK,
    WEATHER,
    MUSIC,
    DRIVE,
}

/**
 * Persisted configurable dimensions & split proportions for the car display's `Inicio`
 * and `Widgets` panes, editable directly from both the car head unit and phone app.
 */
data class CockpitLayoutPrefs(
    val inicioSplit: InicioSplitPreset = InicioSplitPreset.BALANCED,
    val inicioCarSize: CockpitElementSize = CockpitElementSize.MEDIUM,
    val inicioHudSize: CockpitElementSize = CockpitElementSize.MEDIUM,
    val widgetsSplit: WidgetsSplitPreset = WidgetsSplitPreset.BALANCED,
    val clockSize: CockpitElementSize = CockpitElementSize.MEDIUM,
    val weatherSize: CockpitElementSize = CockpitElementSize.MEDIUM,
    val musicSize: CockpitElementSize = CockpitElementSize.MEDIUM,
    val driveSize: CockpitElementSize = CockpitElementSize.MEDIUM,
) {
    fun sizeOf(slot: CockpitWidgetSlot): CockpitElementSize = when (slot) {
        CockpitWidgetSlot.CLOCK -> clockSize
        CockpitWidgetSlot.WEATHER -> weatherSize
        CockpitWidgetSlot.MUSIC -> musicSize
        CockpitWidgetSlot.DRIVE -> driveSize
    }

    fun withWidgetSize(slot: CockpitWidgetSlot, size: CockpitElementSize): CockpitLayoutPrefs = when (slot) {
        CockpitWidgetSlot.CLOCK -> copy(clockSize = size)
        CockpitWidgetSlot.WEATHER -> copy(weatherSize = size)
        CockpitWidgetSlot.MUSIC -> copy(musicSize = size)
        CockpitWidgetSlot.DRIVE -> copy(driveSize = size)
    }

    fun stepWidgetSize(slot: CockpitWidgetSlot, delta: Int): CockpitLayoutPrefs =
        withWidgetSize(slot, sizeOf(slot).stepped(delta))

    fun row1CardWeights(): Pair<Float, Float> {
        val left = 1.12f * clockSize.scale
        val right = 0.88f * weatherSize.scale
        return left to right
    }

    fun row2CardWeights(): Pair<Float, Float> {
        val left = 1.12f * musicSize.scale
        val right = 0.88f * driveSize.scale
        return left to right
    }

    fun rowWeights(): Pair<Float, Float> {
        val top = maxOf(clockSize.scale, weatherSize.scale)
        val bottom = maxOf(musicSize.scale, driveSize.scale)
        return top to bottom
    }

    fun toJson(): String = JSONObject()
        .put("inicioSplit", inicioSplit.key)
        .put("inicioCarSize", inicioCarSize.key)
        .put("inicioHudSize", inicioHudSize.key)
        .put("widgetsSplit", widgetsSplit.key)
        .put("clockSize", clockSize.key)
        .put("weatherSize", weatherSize.key)
        .put("musicSize", musicSize.key)
        .put("driveSize", driveSize.key)
        .toString()

    companion object {
        fun default(): CockpitLayoutPrefs = CockpitLayoutPrefs()

        fun fromJson(raw: String?): CockpitLayoutPrefs {
            if (raw.isNullOrBlank()) return default()
            return runCatching {
                val obj = JSONObject(raw)
                CockpitLayoutPrefs(
                    inicioSplit = InicioSplitPreset.fromKey(obj.optString("inicioSplit")),
                    inicioCarSize = CockpitElementSize.fromKey(obj.optString("inicioCarSize")),
                    inicioHudSize = CockpitElementSize.fromKey(obj.optString("inicioHudSize")),
                    widgetsSplit = WidgetsSplitPreset.fromKey(obj.optString("widgetsSplit")),
                    clockSize = CockpitElementSize.fromKey(obj.optString("clockSize")),
                    weatherSize = CockpitElementSize.fromKey(obj.optString("weatherSize")),
                    musicSize = CockpitElementSize.fromKey(obj.optString("musicSize")),
                    driveSize = CockpitElementSize.fromKey(obj.optString("driveSize")),
                )
            }.getOrElse { default() }
        }

        fun load(context: Context): CockpitLayoutPrefs =
            fromJson(AppSettings.cockpitLayoutJson(context))

        fun save(context: Context, prefs: CockpitLayoutPrefs) {
            AppSettings.setCockpitLayoutJson(context, prefs.toJson())
        }
    }
}
