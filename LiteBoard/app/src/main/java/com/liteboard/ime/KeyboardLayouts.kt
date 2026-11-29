package com.liteboard.ime

enum class KeyAction {
    CHAR,
    SHIFT,
    BACKSPACE,
    ENTER,
    SPACE,
    SWITCH_SYMBOLS,
    SWITCH_SYMBOLS_2,
    SWITCH_LETTERS,
    EMOJI
}

data class KeyDef(
    val label: String,
    val code: String = label,
    val weight: Float = 1f,
    val action: KeyAction = KeyAction.CHAR,
    val altChar: String? = null
)

object KeyboardLayouts {

    val numberRow: List<KeyDef> = listOf(
        KeyDef("1"), KeyDef("2"), KeyDef("3"), KeyDef("4"), KeyDef("5"),
        KeyDef("6"), KeyDef("7"), KeyDef("8"), KeyDef("9"), KeyDef("0")
    )

    val lettersRows: List<List<KeyDef>> = listOf(
        listOf(
            KeyDef("q", altChar = "1"), KeyDef("w", altChar = "2"), KeyDef("e", altChar = "3"),
            KeyDef("r", altChar = "4"), KeyDef("t", altChar = "5"), KeyDef("y", altChar = "6"),
            KeyDef("u", altChar = "7"), KeyDef("i", altChar = "8"), KeyDef("o", altChar = "9"),
            KeyDef("p", altChar = "0")
        ),
        listOf(
            KeyDef("a", altChar = "@"), KeyDef("s", altChar = "#"), KeyDef("d", altChar = "$"),
            KeyDef("f", altChar = "_"), KeyDef("g", altChar = "&"), KeyDef("h", altChar = "-"),
            KeyDef("j", altChar = "+"), KeyDef("k", altChar = "("), KeyDef("l", altChar = ")")
        ),
        listOf(
            KeyDef("⇧", weight = 1.5f, action = KeyAction.SHIFT),
            KeyDef("z", altChar = "*"), KeyDef("x", altChar = "\""), KeyDef("c", altChar = "'"),
            KeyDef("v", altChar = ":"), KeyDef("b", altChar = ";"), KeyDef("n", altChar = "!"),
            KeyDef("m", altChar = "?"),
            KeyDef("⌫", weight = 1.5f, action = KeyAction.BACKSPACE)
        ),
        listOf(
            KeyDef("?123", weight = 1.4f, action = KeyAction.SWITCH_SYMBOLS),
            KeyDef(",", weight = 0.9f, altChar = ";"),
            KeyDef("☺", weight = 0.9f, action = KeyAction.EMOJI),
            KeyDef("Space", code = " ", weight = 4.3f, action = KeyAction.SPACE),
            KeyDef(".", weight = 0.9f, altChar = "?"),
            KeyDef("↵", weight = 1.6f, action = KeyAction.ENTER)
        )
    )

    val symbols1Rows: List<List<KeyDef>> = listOf(
        listOf(
            KeyDef("1"), KeyDef("2"), KeyDef("3"), KeyDef("4"), KeyDef("5"),
            KeyDef("6"), KeyDef("7"), KeyDef("8"), KeyDef("9"), KeyDef("0")
        ),
        listOf(
            KeyDef("@"), KeyDef("#"), KeyDef("$"), KeyDef("_"), KeyDef("&"),
            KeyDef("-"), KeyDef("+"), KeyDef("("), KeyDef(")"), KeyDef("/")
        ),
        listOf(
            KeyDef("=\\<", weight = 1.5f, action = KeyAction.SWITCH_SYMBOLS_2),
            KeyDef("*"), KeyDef("\""), KeyDef("'"), KeyDef(":"), KeyDef(";"),
            KeyDef("!"), KeyDef("?"),
            KeyDef("⌫", weight = 1.5f, action = KeyAction.BACKSPACE)
        ),
        listOf(
            KeyDef("ABC", weight = 1.5f, action = KeyAction.SWITCH_LETTERS),
            KeyDef(",", weight = 1.0f),
            KeyDef("Space", code = " ", weight = 4.9f, action = KeyAction.SPACE),
            KeyDef(".", weight = 1.0f),
            KeyDef("↵", weight = 1.6f, action = KeyAction.ENTER)
        )
    )

    val symbols2Rows: List<List<KeyDef>> = listOf(
        listOf(
            KeyDef("~"), KeyDef("`"), KeyDef("|"), KeyDef("•"), KeyDef("√"),
            KeyDef("π"), KeyDef("÷"), KeyDef("×"), KeyDef("¶"), KeyDef("Δ")
        ),
        listOf(
            KeyDef("₫"), KeyDef("€"), KeyDef("£"), KeyDef("¥"), KeyDef("^"),
            KeyDef("°"), KeyDef("="), KeyDef("{"), KeyDef("}"), KeyDef("\\")
        ),
        listOf(
            KeyDef("?123", weight = 1.5f, action = KeyAction.SWITCH_SYMBOLS),
            KeyDef("%"), KeyDef("©"), KeyDef("®"), KeyDef("™"), KeyDef("✓"),
            KeyDef("["), KeyDef("]"),
            KeyDef("⌫", weight = 1.5f, action = KeyAction.BACKSPACE)
        ),
        listOf(
            KeyDef("ABC", weight = 1.5f, action = KeyAction.SWITCH_LETTERS),
            KeyDef("<", weight = 1.0f),
            KeyDef("Space", code = " ", weight = 4.9f, action = KeyAction.SPACE),
            KeyDef(">", weight = 1.0f),
            KeyDef("↵", weight = 1.6f, action = KeyAction.ENTER)
        )
    )

    val emojiCategories: List<Pair<String, List<String>>> = listOf(
        "😀" to listOf(
            "😀", "😃", "😄", "😁", "😆", "😅", "😂", "🤣", "😊", "😇",
            "🙂", "😉", "😍", "🥰", "😘", "😋", "😎", "🤩", "🥳", "🤔",
            "🤗", "😐", "😑", "🙄", "😏", "😮", "😢", "😭", "😤", "😡",
            "🤯", "😴", "🤒", "🥺", "🥹", "😬"
        ),
        "👍" to listOf(
            "👍", "👎", "👏", "🙌", "🤝", "🙏", "✌️", "🤞", "🤟", "🤘",
            "👌", "🤌", "👋", "🤚", "✋", "💪", "🫡", "🫶", "✍️", "👀",
            "🧠", "🎉", "🔥", "✨", "⭐", "💯", "🚀", "⚡"
        ),
        "❤️" to listOf(
            "❤️", "🧡", "💛", "💚", "💙", "💜", "🖤", "🤍", "🤎", "💔",
            "❤️‍🔥", "💕", "💞", "💓", "💗", "💖", "💘", "💝", "🌸", "🌹",
            "🌻", "🍀", "🌈", "☀️", "🌙", "☕", "🧋", "🍜"
        ),
        "💼" to listOf(
            "📱", "💻", "⌨️", "🖥️", "📊", "📈", "📉", "📝", "📌", "📎",
            "📅", "⏰", "✅", "❌", "⚠️", "❓", "💡", "🔒", "🔑", "📁",
            "📧", "📞", "🏠", "🚗", "✈️", "🇻🇳", "🇺🇸", "🇯🇵"
        )
    )
}
