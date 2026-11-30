package com.liteboard.ime

import android.content.Context
import android.content.SharedPreferences

enum class VietnameseMode(val code: Int, val label: String, val shortLabel: String) {
    TELEX(0, "Tiếng Việt · Telex", "TELEX"),
    VNI(1, "Tiếng Việt · VNI", "VNI"),
    OFF(2, "English", "EN");

    companion object {
        fun fromCode(code: Int): VietnameseMode =
            entries.firstOrNull { it.code == code } ?: TELEX
    }
}

enum class OneHandMode(val code: Int, val label: String) {
    OFF(0, "Đầy đủ"),
    LEFT(1, "Một tay trái"),
    RIGHT(2, "Một tay phải");

    companion object {
        fun fromCode(code: Int): OneHandMode =
            entries.firstOrNull { it.code == code } ?: OFF
    }
}

class Prefs(context: Context) {
    private val sp: SharedPreferences =
        context.getSharedPreferences("liteboard_prefs", Context.MODE_PRIVATE)

    var themeId: String
        get() = sp.getString("theme_id", "liteboard_signature") ?: "liteboard_signature"
        set(value) = sp.edit().putString("theme_id", value).apply()

    var customAccent: Int
        get() = sp.getInt("custom_accent", 0)
        set(value) = sp.edit().putInt("custom_accent", value).apply()

    var bgImagePath: String
        get() = sp.getString("bg_image_path", "") ?: ""
        set(value) = sp.edit().putString("bg_image_path", value).apply()

    var bgDimPercent: Int
        get() = sp.getInt("bg_dim_percent", 55).coerceIn(20, 85)
        set(value) = sp.edit().putInt("bg_dim_percent", value.coerceIn(20, 85)).apply()

    var heightPercent: Int
        get() = sp.getInt("height_percent", 100).coerceIn(80, 130)
        set(value) = sp.edit().putInt("height_percent", value.coerceIn(80, 130)).apply()

    var landscapeHeightPercent: Int
        get() = sp.getInt("landscape_height_percent", 90).coerceIn(60, 130)
        set(value) = sp.edit().putInt("landscape_height_percent", value.coerceIn(60, 130)).apply()

    var keyTextScalePercent: Int
        get() = sp.getInt("key_text_scale", 105).coerceIn(80, 140)
        set(value) = sp.edit().putInt("key_text_scale", value.coerceIn(80, 140)).apply()

    var showNumberRow: Boolean
        get() = sp.getBoolean("show_number_row", false)
        set(value) = sp.edit().putBoolean("show_number_row", value).apply()

    var showEmojiKey: Boolean
        get() = sp.getBoolean("show_emoji_key", false)
        set(value) = sp.edit().putBoolean("show_emoji_key", value).apply()

    var showKeyBorders: Boolean
        get() = sp.getBoolean("show_key_borders", true)
        set(value) = sp.edit().putBoolean("show_key_borders", value).apply()

    var showKeyPopup: Boolean
        get() = sp.getBoolean("show_key_popup", true)
        set(value) = sp.edit().putBoolean("show_key_popup", value).apply()

    var hapticEnabled: Boolean
        get() = sp.getBoolean("haptic_enabled", true)
        set(value) = sp.edit().putBoolean("haptic_enabled", value).apply()

    var hapticMs: Int
        get() = sp.getInt("haptic_ms", 10).coerceIn(4, 35)
        set(value) = sp.edit().putInt("haptic_ms", value.coerceIn(4, 35)).apply()

    var soundEnabled: Boolean
        get() = sp.getBoolean("sound_enabled", false)
        set(value) = sp.edit().putBoolean("sound_enabled", value).apply()

    var vietnameseMode: VietnameseMode
        get() = VietnameseMode.fromCode(sp.getInt("vi_mode", VietnameseMode.TELEX.code))
        set(value) = sp.edit().putInt("vi_mode", value.code).apply()

    var autoCap: Boolean
        get() = sp.getBoolean("auto_cap", true)
        set(value) = sp.edit().putBoolean("auto_cap", value).apply()

    var doubleSpacePeriod: Boolean
        get() = sp.getBoolean("double_space_period", true)
        set(value) = sp.edit().putBoolean("double_space_period", value).apply()

    var spaceCursorSwipe: Boolean
        get() = sp.getBoolean("space_cursor_swipe", true)
        set(value) = sp.edit().putBoolean("space_cursor_swipe", value).apply()

    var showSuggestions: Boolean
        get() = sp.getBoolean("show_suggestions", true)
        set(value) = sp.edit().putBoolean("show_suggestions", value).apply()

    var autoCorrectEnabled: Boolean
        get() = sp.getBoolean("auto_correct", false)
        set(value) = sp.edit().putBoolean("auto_correct", value).apply()

    var smartLearningEnabled: Boolean
        get() = sp.getBoolean("smart_learning", true)
        set(value) = sp.edit().putBoolean("smart_learning", value).apply()

    var dynamicHitboxEnabled: Boolean
        get() = sp.getBoolean("dynamic_hitbox", true)
        set(value) = sp.edit().putBoolean("dynamic_hitbox", value).apply()

    var smartEnglishDetect: Boolean
        get() = sp.getBoolean("smart_english_detect", true)
        set(value) = sp.edit().putBoolean("smart_english_detect", value).apply()

    var shorthandEnabled: Boolean
        get() = sp.getBoolean("shorthand_enabled", true)
        set(value) = sp.edit().putBoolean("shorthand_enabled", value).apply()

    fun getCustomShortcuts(): Map<String, String> {
        val raw = sp.getString("custom_shortcuts_v1", "") ?: ""
        if (raw.isBlank()) return emptyMap()
        val map = LinkedHashMap<String, String>()
        raw.split('\n').forEach { line ->
            val idx = line.indexOf('\t')
            if (idx > 0 && idx < line.length - 1) {
                val k = line.substring(0, idx).trim().lowercase()
                val v = line.substring(idx + 1).trim()
                if (k.isNotEmpty() && v.isNotEmpty()) map[k] = v
            }
        }
        return map
    }

    fun addCustomShortcut(trigger: String, expansion: String) {
        val k = trigger.trim().lowercase().replace("\t", "").replace("\n", "")
        val v = expansion.trim().replace("\t", " ").replace("\n", " ")
        if (k.isEmpty() || v.isEmpty()) return
        val current = LinkedHashMap(getCustomShortcuts())
        current[k] = v
        saveCustomShortcuts(current)
    }

    fun removeCustomShortcut(trigger: String) {
        val current = LinkedHashMap(getCustomShortcuts())
        current.remove(trigger.trim().lowercase())
        saveCustomShortcuts(current)
    }

    private fun saveCustomShortcuts(map: Map<String, String>) {
        val payload = map.entries.joinToString("\n") { "${it.key}\t${it.value}" }
        sp.edit().putString("custom_shortcuts_v1", payload).apply()
    }

    var quickClipboardChip: Boolean
        get() = sp.getBoolean("quick_clip_chip", true)
        set(value) = sp.edit().putBoolean("quick_clip_chip", value).apply()

    var translateSourceLang: String
        get() = sp.getString("translate_src_lang", "vi") ?: "vi"
        set(value) = sp.edit().putString("translate_src_lang", value).apply()

    var translateTargetLang: String
        get() = sp.getString("translate_dst_lang", "en") ?: "en"
        set(value) = sp.edit().putString("translate_dst_lang", value).apply()

    var myMemoryEmail: String
        get() = sp.getString("mymemory_email", "") ?: ""
        set(value) = sp.edit().putString("mymemory_email", value.trim()).apply()

    var oneHandMode: OneHandMode
        get() = OneHandMode.fromCode(sp.getInt("one_hand_mode", OneHandMode.OFF.code))
        set(value) = sp.edit().putInt("one_hand_mode", value.code).apply()

    fun cycleVietnameseMode(): VietnameseMode {
        val next = when (vietnameseMode) {
            VietnameseMode.TELEX -> VietnameseMode.VNI
            VietnameseMode.VNI -> VietnameseMode.OFF
            VietnameseMode.OFF -> VietnameseMode.TELEX
        }
        vietnameseMode = next
        return next
    }

    fun cycleOneHandMode(): OneHandMode {
        val next = when (oneHandMode) {
            OneHandMode.OFF -> OneHandMode.RIGHT
            OneHandMode.RIGHT -> OneHandMode.LEFT
            OneHandMode.LEFT -> OneHandMode.OFF
        }
        oneHandMode = next
        return next
    }
}
