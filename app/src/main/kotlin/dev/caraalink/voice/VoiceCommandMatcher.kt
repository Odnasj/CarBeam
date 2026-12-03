package dev.caraalink.voice

import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.util.Locale

enum class VoiceActionType {
    NAVIGATE_HOME,
    NAVIGATE_WORK,
    OPEN_ANDROID_AUTO,
    OPEN_COCKPIT,
    OPEN_WEB_URL,
    OPEN_APP_PACKAGE,
    MEDIA_PLAY_PAUSE,
    MEDIA_NEXT,
    MEDIA_PREV,
    MEDIA_MUTE,
    TOGGLE_AUDIO_ROUTE,
    DAY_MODE,
    NIGHT_MODE,
    DIM_SCREEN,
    DISCONNECT_CAR,
}

data class CustomVoiceCommand(
    val id: String,
    val phrase: String,
    val actionType: VoiceActionType,
    val target: String = "",
)

data class MatchedVoiceCommand(
    val actionType: VoiceActionType,
    val target: String = "",
    val matchedPhrase: String,
    val isCustom: Boolean = false,
)

/**
 * Pure Kotlin deterministic voice command parser supporting user-defined custom triggers
 * and built-in Spanish/English driving presets without external API calls.
 */
object VoiceCommandMatcher {

    fun normalize(raw: String): String {
        val decomposed = Normalizer.normalize(raw.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        return decomposed
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun parseCustomJson(json: String): List<CustomVoiceCommand> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val phrase = obj.optString("phrase").trim().takeIf { it.isNotBlank() } ?: continue
                    val action = runCatching { VoiceActionType.valueOf(obj.optString("actionType")) }.getOrNull() ?: continue
                    add(
                        CustomVoiceCommand(
                            id = id,
                            phrase = phrase,
                            actionType = action,
                            target = obj.optString("target", ""),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun toJson(commands: List<CustomVoiceCommand>): String {
        val arr = JSONArray()
        for (cmd in commands) {
            arr.put(
                JSONObject()
                    .put("id", cmd.id)
                    .put("phrase", cmd.phrase)
                    .put("actionType", cmd.actionType.name)
                    .put("target", cmd.target),
            )
        }
        return arr.toString()
    }

    fun match(spokenText: String, customCommands: List<CustomVoiceCommand>): MatchedVoiceCommand? {
        val norm = normalize(spokenText)
        if (norm.isEmpty()) return null

        // Custom user commands take priority, matching longer phrases first.
        val customMatch = customCommands
            .map { it to normalize(it.phrase) }
            .filter { (_, p) -> p.isNotEmpty() && (norm == p || norm.contains(p)) }
            .maxByOrNull { (_, p) -> p.length }
        if (customMatch != null) {
            val (cmd, _) = customMatch
            return MatchedVoiceCommand(
                actionType = cmd.actionType,
                target = cmd.target,
                matchedPhrase = cmd.phrase,
                isCustom = true,
            )
        }

        // Built-in bilingual (Spanish / English) presets.
        return PRESET_RULES.firstOrNull { rule ->
            rule.keywords.any { kw -> norm == kw || norm.contains(kw) }
        }?.let { rule ->
            MatchedVoiceCommand(
                actionType = rule.actionType,
                target = rule.target,
                matchedPhrase = spokenText.trim(),
                isCustom = false,
            )
        }
    }

    private data class PresetRule(
        val keywords: List<String>,
        val actionType: VoiceActionType,
        val target: String = "",
    )

    private val PRESET_RULES = listOf(
        PresetRule(listOf("ir a casa", "llevame a casa", "navegar a casa", "go home", "drive home"), VoiceActionType.NAVIGATE_HOME),
        PresetRule(listOf("ir al trabajo", "llevame al trabajo", "navegar al trabajo", "go to work", "drive to work"), VoiceActionType.NAVIGATE_WORK),
        PresetRule(listOf("youtube music", "abrir youtube music", "musica youtube"), VoiceActionType.OPEN_WEB_URL, "https://music.youtube.com"),
        PresetRule(listOf("abrir youtube", "pon youtube", "open youtube", "youtube"), VoiceActionType.OPEN_WEB_URL, "https://m.youtube.com"),
        PresetRule(listOf("abrir twitch", "open twitch", "twitch"), VoiceActionType.OPEN_WEB_URL, "https://m.twitch.tv"),
        PresetRule(listOf("abrir plex", "open plex", "plex"), VoiceActionType.OPEN_WEB_URL, "https://app.plex.tv"),
        PresetRule(listOf("android auto", "abrir android auto", "volver a android auto", "open android auto"), VoiceActionType.OPEN_ANDROID_AUTO),
        PresetRule(listOf("abrir cabina", "ir a cabina", "mostrar cabina", "open cockpit", "cockpit"), VoiceActionType.OPEN_COCKPIT),
        PresetRule(listOf("siguiente cancion", "siguiente pista", "siguiente", "next track", "next song", "skip"), VoiceActionType.MEDIA_NEXT),
        PresetRule(listOf("cancion anterior", "pista anterior", "anterior", "previous track", "previous song"), VoiceActionType.MEDIA_PREV),
        PresetRule(listOf("silenciar", "quitar silencio", "mutear", "mute", "unmute"), VoiceActionType.MEDIA_MUTE),
        PresetRule(listOf("pausar", "detener musica", "reproducir", "reanudar", "play music", "pause music", "play", "pause"), VoiceActionType.MEDIA_PLAY_PAUSE),
        PresetRule(listOf("cambiar audio", "usar bluetooth", "altavoz", "switch audio", "bluetooth audio"), VoiceActionType.TOGGLE_AUDIO_ROUTE),
        PresetRule(listOf("modo noche", "modo oscuro", "night mode", "dark mode"), VoiceActionType.NIGHT_MODE),
        PresetRule(listOf("modo dia", "modo claro", "day mode", "light mode"), VoiceActionType.DAY_MODE),
        PresetRule(listOf("atenuar pantalla", "oscurecer pantalla", "dim screen"), VoiceActionType.DIM_SCREEN),
        PresetRule(listOf("desconectar auto", "desconectar", "disconnect"), VoiceActionType.DISCONNECT_CAR),
    )
}
