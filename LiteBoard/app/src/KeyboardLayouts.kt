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

    private val letterRow1 = listOf(
        KeyDef("q", altChar = "1"), KeyDef("w", altChar = "2"), KeyDef("e", altChar = "3"),
        KeyDef("r", altChar = "4"), KeyDef("t", altChar = "5"), KeyDef("y", altChar = "6"),
        KeyDef("u", altChar = "7"), KeyDef("i", altChar = "8"), KeyDef("o", altChar = "9"),
        KeyDef("p", altChar = "0")
    )

    private val letterRow2 = listOf(
        KeyDef("a", altChar = "@"), KeyDef("s", altChar = "#"), KeyDef("d", altChar = "$"),
        KeyDef("f", altChar = "_"), KeyDef("g", altChar = "&"), KeyDef("h", altChar = "-"),
        KeyDef("j", altChar = "+"), KeyDef("k", altChar = "("), KeyDef("l", altChar = ")")
    )

    private val letterRow3 = listOf(
        KeyDef("", weight = 1.5f, action = KeyAction.SHIFT),
        KeyDef("z", altChar = "*"), KeyDef("x", altChar = "\""), KeyDef("c", altChar = "'"),
        KeyDef("v", altChar = ":"), KeyDef("b", altChar = ";"), KeyDef("n", altChar = "!"),
        KeyDef("m", altChar = "?"),
        KeyDef("", weight = 1.5f, action = KeyAction.BACKSPACE)
    )

    fun lettersRows(showNumberRow: Boolean, showEmojiKey: Boolean): List<List<KeyDef>> {
        val bottomRow = if (showEmojiKey) {
            listOf(
                KeyDef("?123", weight = 1.5f, action = KeyAction.SWITCH_SYMBOLS),
                KeyDef(",", weight = 1.0f, altChar = ";"),
                KeyDef("", weight = 1.0f, action = KeyAction.EMOJI),
                KeyDef("Space", code = " ", weight = 4.0f, action = KeyAction.SPACE),
                KeyDef(".", weight = 1.0f, altChar = "?"),
                KeyDef("", weight = 1.5f, action = KeyAction.ENTER)
            )
        } else {
            listOf(
                KeyDef("?123", weight = 1.5f, action = KeyAction.SWITCH_SYMBOLS),
                KeyDef(",", weight = 1.0f, altChar = ";"),
                KeyDef("Space", code = " ", weight = 5.0f, action = KeyAction.SPACE),
                KeyDef(".", weight = 1.0f, altChar = "?"),
                KeyDef("", weight = 1.5f, action = KeyAction.ENTER)
            )
        }
        return if (showNumberRow) {
            listOf(numberRow, letterRow1, letterRow2, letterRow3, bottomRow)
        } else {
            listOf(letterRow1, letterRow2, letterRow3, bottomRow)
        }
    }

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
            KeyDef("", weight = 1.5f, action = KeyAction.BACKSPACE)
        ),
        listOf(
            KeyDef("ABC", weight = 1.5f, action = KeyAction.SWITCH_LETTERS),
            KeyDef(",", weight = 1.0f),
            KeyDef("Space", code = " ", weight = 5.0f, action = KeyAction.SPACE),
            KeyDef(".", weight = 1.0f),
            KeyDef("", weight = 1.5f, action = KeyAction.ENTER)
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
            KeyDef("", weight = 1.5f, action = KeyAction.BACKSPACE)
        ),
        listOf(
            KeyDef("ABC", weight = 1.5f, action = KeyAction.SWITCH_LETTERS),
            KeyDef("<", weight = 1.0f),
            KeyDef("Space", code = " ", weight = 5.0f, action = KeyAction.SPACE),
            KeyDef(">", weight = 1.0f),
            KeyDef("", weight = 1.5f, action = KeyAction.ENTER)
        )
    )

    val numpadRows: List<List<KeyDef>> = listOf(
        listOf(
            KeyDef("1", weight = 1.25f), KeyDef("2", weight = 1.25f),
            KeyDef("3", weight = 1.25f), KeyDef("-", weight = 0.9f, altChar = "+")
        ),
        listOf(
            KeyDef("4", weight = 1.25f), KeyDef("5", weight = 1.25f),
            KeyDef("6", weight = 1.25f), KeyDef(",", weight = 0.9f, altChar = "*")
        ),
        listOf(
            KeyDef("7", weight = 1.25f), KeyDef("8", weight = 1.25f),
            KeyDef("9", weight = 1.25f), KeyDef("", weight = 0.9f, action = KeyAction.BACKSPACE)
        ),
        listOf(
            KeyDef("ABC", weight = 1.25f, action = KeyAction.SWITCH_LETTERS),
            KeyDef("0", weight = 1.25f, altChar = "+"),
            KeyDef(".", weight = 1.25f, altChar = "#"),
            KeyDef("", weight = 0.9f, action = KeyAction.ENTER)
        )
    )

    val emojiCategories: List<Pair<String, List<String>>> = listOf(
        "Cảm xúc" to (
            "😀 😃 😄 😁 😆 😅 😂 🤣 😊 😇 🙂 🙃 😉 😌 😍 🥰 😘 😗 😙 😚 😋 😛 😝 😜 🤪 🤨 🧐 🤓 😎 🥸 🤩 🥳 " +
            "😏 😒 😞 😔 😟 😕 🙁 ☹️ 😣 😖 😫 😩 🥺 😢 😭 😤 😠 😡 🤬 🤯 😳 🥵 🥶 😱 😨 😰 😥 😓 🤗 🤔 🫣 🤭 " +
            "🫢 🫡 🤫 🫠 🤥 😶 🫥 😐 🫤 😑 🫨 😬 🙄 😯 😦 😧 😮 😲 🥱 😴 🤤 😪 😵 😵‍💫 🤐 🥴 🤢 🤮 🤧 😷 🤒 🤕 " +
            "🤑 🤠 😈 👿 👹 👺 🤡 💩 👻 💀 ☠️ 👽 👾 🤖 🎃 😺 😸 😹 😻 😼 😽 🙀 😿 😾 🥹 🫶 🩷 🩵 🩶"
        ).split(" "),
        "Con người" to (
            "👋 🤚 🖐️ ✋ 🖖 🫱 🫲 🫳 🫴 🫷 🫸 👌 🤌 🤏 ✌️ 🤞 🫰 🤟 🤘 🤙 👈 👉 👆 🖕 👇 ☝️ 🫵 👍 👎 ✊ 👊 🤛 " +
            "🤜 👏 🙌 🫶 👐 🤲 🤝 🙏 ✍️ 💅 🤳 💪 🦾 🦵 🦶 👂 🦻 👃 🧠 🫀 🫁 🦷 🦴 👀 👁️ 👅 👄 🫦 💋 👶 🧒 👦 " +
            "👧 🧑 👱 👨 🧔 👩 🧓 👴 👵 🙍 🙎 🙅 🙆 💁 🙋 🧏 🙇 🤦 🤷 👨‍🎓 👩‍🎓 👨‍💻 👩‍💻 👨‍⚕️ 👩‍⚕️ 👨‍🍳 👩‍🍳 👮 🕵️ 💂 🥷 " +
            "👷 🤴 👸 👼 🎅 🤶 🦸 🦹 🧙 🧚 🧛 🧜 🧝 🧞 🧟 💃 🕺 🏃 🚶 🧘 🛌 🫂 👤 👥 🗣️"
        ).split(" "),
        "Động vật" to (
            "🐶 🐱 🐭 🐹 🐰 🦊 🐻 🐼 🐻‍❄️ 🐨 🐯 🦁 🐮 🐷 🐽 🐸 🐵 🙈 🙉 🙊 🐒 🐔 🐧 🐦 🐤 🐣 🐥 🦆 🦅 🦉 🦇 🐺 " +
            "🐗 🐴 🦄 🐝 🪱 🐛 🦋 🐌 🐞 🐜 🪰 🪲 🪳 🦟 🦗 🕷️ 🦂 🐢 🐍 🦎 🦖 🦕 🐙 🦑 🦐 🦞 🦀 🐡 🐠 🐟 🐬 🐳 " +
            "🐋 🦈 🐊 🐅 🐆 🦓 🦍 🦧 🦣 🐘 🦛 🦏 🐪 🐫 🦒 🦘 🦬 🐃 🐂 🐄 🐎 🐖 🐏 🐑 🦙 🐐 🦌 🐕 🐩 🐈 🐓 🦃 " +
            "🦚 🦜 🦢 🦩 🕊️ 🐇 🦝 🦨 🦡 🦫 🦦 🦥 🐁 🐀 🐿️ 🦔 🌸 💐 🌷 🌹 🥀 🌺 🌻 🌼 🪷 🌱 🪴 🌲 🌳 🌴 🌵 🍀 " +
            "🍁 🍂 🍃 🍄 🌾 ☀️ 🌤️ ⛅ 🌥️ ☁️ 🌦️ 🌧️ ⛈️ 🌩️ 🌨️ ❄️ 🌬️ 🌪️ 🌈 🌊 💧 🔥 ⚡ 🌟 ⭐ 🌙 🌕 🌍"
        ).split(" "),
        "Đồ ăn" to (
            "🍏 🍎 🍐 🍊 🍋 🍌 🍉 🍇 🍓 🫐 🍈 🍒 🍑 🥭 🍍 🥥 🥝 🍅 🍆 🥑 🥦 🥬 🥒 🌶️ 🫑 🌽 🥕 🫒 🧄 🧅 🥔 🍠 " +
            "🥐 🥯 🍞 🥖 🥨 🧀 🥚 🍳 🧈 🥞 🧇 🥓 🥩 🍗 🍖 🦴 🌭 🍔 🍟 🍕 🫓 🥪 🥙 🧆 🌮 🌯 🫔 🥗 🥘 🫕 🥫 🍝 " +
            "🍜 🍲 🍛 🍣 🍱 🥟 🦪 🍤 🍙 🍚 🍘 🍥 🥠 🥮 🍢 🍡 🍧 🍨 🍦 🥧 🧁 🍰 🎂 🍮 🍭 🍬 🍫 🍿 🍩 🍪 🌰 🥜 " +
            "🍯 🥛 🍼 ☕ 🫖 🍵 🧃 🥤 🧋 🍶 🍺 🍻 🥂 🍷 🥃 🍸 🍹 🧉 🍾 🧊 🥢 🍽️ 🍴 🥄"
        ).split(" "),
        "Du lịch" to (
            "🚗 🚕 🚙 🚌 🚎 🏎️ 🚓 🚑 🚒 🚐 🛻 🚚 🚛 🚜 🦯 🦽 🦼 🛴 🚲 🛵 🏍️ 🛺 🚨 🚔 🚍 🚘 🚖 🚡 🚠 🚟 🚃 🚋 " +
            "🚞 🚝 🚄 🚅 🚈 🚂 🚆 🚇 🚊 🚉 ✈️ 🛫 🛬 🛩️ 💺 🛰️ 🚀 🛸 🚁 🛶 ⛵ 🚤 🛥️ 🛳️ ⛴️ 🚢 ⚓ ⛽ 🚧 🚦 🚥 🗺️ " +
            "🗿 🗽 🗼 🏰 🏯 🏟️ 🎡 🎢 🎠 ⛲ ⛱️ 🏖️ 🏝️ 🏜️ 🌋 ⛰️ 🏔️ 🗻 🏕️ ⛺ 🏠 🏡 🏘️ 🏚️ 🏗️ 🏭 🏢 🏬 🏣 🏤 🏥 🏦 " +
            "🏨 🏪 🏫 🏩 💒 🏛️ ⛪ 🕌 🕍 🛕 🕋 ⛩️ 🛤️ 🛣️ 🌅 🌄 🌠 🎇 🎆 🌇 🌆 🏙️ 🌃 🌌 🌉 🌁"
        ).split(" "),
        "Giải trí" to (
            "⚽ 🏀 🏈 ⚾ 🥎 🎾 🏐 🏉 🥏 🎱 🪀 🏓 🏸 🏒 🏑 🥍 🏏 🪃 🥅 ⛳ 🪁 🏹 🎣 🤿 🥊 🥋 🎽 🛹 🛼 🛷 ⛸️ 🥌 " +
            "🎿 ⛷️ 🏂 🪂 🏋️ 🤼 🤸 🤺 ⛹️ 🤾 🏌️ 🏇 🧘 🏄 🏊 🤽 🚣 🧗 🚵 🚴 🏆 🥇 🥈 🥉 🏅 🎖️ 🏵️ 🎗️ 🎫 🎟️ 🎪 🤹 " +
            "🎭 🩰 🎨 🎬 🎤 🎧 🎼 🎹 🥁 🪘 🎷 🎺 🪗 🎸 🪕 🎻 🎲 ♟️ 🎯 🎳 🎮 🎰 🧩 🎉 🎊 🎈 🎁 🎀 🪅 🪩 🎄 🧧"
        ).split(" "),
        "Đồ vật" to (
            "⌚ 📱 📲 💻 ⌨️ 🖥️ 🖨️ 🖱️ 🖲️ 🕹️ 🗜️ 💽 💾 💿 📀 📼 📷 📸 📹 🎥 📽️ 🎞️ 📞 ☎️ 📟 📠 📺 📻 🎙️ 🎚️ 🎛️ 🧭 " +
            "⏱️ ⏲️ ⏰ 🕰️ ⌛ ⏳ 📡 🔋 🪫 🔌 💡 🔦 🕯️ 🧯 🛢️ 💸 💵 💴 💶 💷 🪙 💰 💳 💎 ⚖️ 🪜 🧰 🪛 🔧 🔨 ⚒️ 🛠️ " +
            "⛏️ 🪚 🔩 ⚙️ 🧱 ⛓️ 🧲 🔫 💣 🧨 🪓 🔪 🗡️ ⚔️ 🛡️ 🚬 ⚰️ 🪦 ⚱️ 🏺 🔮 📿 🧿 💈 ⚗️ 🔭 🔬 🕳️ 🩹 🩺 💊 💉 " +
            "🩸 🧬 🦠 🧫 🧪 🌡️ 🧹 🪠 🧺 🧻 🚽 🚰 🚿 🛁 🧼 🪥 🪒 🧽 🪣 🧴 🛎️ 🔑 🗝️ 🚪 🪑 🛋️ 🛏️ 🧸 🪆 🖼️ 🪞 🪟 " +
            "🛍️ 🛒 🎁 🎈 🎏 🎀 🪄 ✉️ 📩 📨 📧 💌 📥 📤 📦 🏷️ 🪧 📪 📫 📬 📭 📮 📯 📜 📃 📄 📑 🧾 📊 📈 📉 🗒️ 🗓️ " +
            "📆 📅 🗑️ 📇 🗃️ 🗳️ 🗄️ 📋 📁 📂 🗂️ 🗞️ 📰 📓 📔 📒 📕 📗 📘 📙 📚 📖 🔖 🧷 🔗 📎 🖇️ 📐 📏 🧮 📌 📍 ✂️ " +
            "🖊️ 🖋️ ✒️ 🖌️ 🖍️ 📝 ✏️ 🔍 🔎 🔏 🔐 🔒 🔓"
        ).split(" "),
        "Biểu tượng" to (
            "❤️ 🧡 💛 💚 💙 💜 🖤 🤍 🤎 💔 ❤️‍🔥 ❤️‍🩹 ❣️ 💕 💞 💓 💗 💖 💘 💝 💟 ☮️ ✝️ ☪️ 🕉️ ☸️ ✡️ 🔯 🕎 ☯️ ☦️ 🛐 " +
            "⛎ ♈ ♉ ♊ ♋ ♌ ♍ ♎ ♏ ♐ ♑ ♒ ♓ 🆔 ⚛️ 🉑 ☢️ ☣️ 📴 📳 🈶 🈚 🈸 🈺 🈷️ ✴️ 🆚 💮 🉐 ㊙️ ㊗️ 🈴 🈵 🈹 禁 " +
            "🅰️ 🅱️ 🆎 🆑 🅾️ 🆘 ❌ ⭕ 🛑 ⛔ 📛 🚫 💯 💢 ♨️ 🚷 🚯 🚳 🚱 🔞 📵 🚭 ❗ ❕ ❓ ❔ ‼️ ⁉️ 🔅 🔆 〽️ ⚠️ " +
            "🚸 🔱 ⚜️ 🔰 ♻️ ✅ 🈯 💹 ❇️ ✳️ ❎ 🌐 💠 Ⓜ️ 🌀 💤 🏧 🚾 ♿ 🅿️ 🈳 🈂️ 🛂 🛃 🛄 🛅 🚹 🚺 🚼 ⚧️ 🚻 🚮 " +
            "🎦 📶 🈁 🔣 ℹ️ 🔤 🔡 🔠 NG 🆗 🆙 🆒 🆕 🆓 0️⃣ 1️⃣ 2️⃣ 3️⃣ 4️⃣ 5️⃣ 6️⃣ 7️⃣ 8️⃣ 9️⃣ 🔟 🔢 #️⃣ *️⃣ ⏏️ ▶️ ⏸️ " +
            "⏯️ ⏹️ ⏺️ ⏭️ ⏮️ ⏩ ⏪ ⏫ ⏬ ◀️ 🔼 🔽 ➡️ ⬅️ ⬆️ ⬇️ ↗️ ↘️ ↙️ ↖️ ↕️ ↔️ ↪️ ↩️ ⤴️ ⤵️ 🔀 🔁 🔂 🔄 🔃 🎵 🎶 " +
            "➕ ➖ ➗ ✖️ ♾️ 💲 💱 ™️ ©️ ®️ 👁️‍🗨️ 🔚 🔙 🔛 🔝 🔜 〰️ ➰ ➿ ✔️ ☑️ 🔘 🔴 🟠 🟡 🟢 🔵 🟣 ⚫ ⚪ 🟤 🔺 🔻 " +
            "🔸 🔹 🔶 🔷 🔳 🔲 ▪️ ▫️ ◾ ◽ ◼️ ◻️ 🟥 🟧 🟨 🟩 🟦 🟪 ⬛ ⬜ 🟫 🔈 🔇 🔉 🔊 🔔 🔕 📣 📢 💬 💭 🗯️ ♠️ " +
            "♣️ ♥️ ♦️ 🃏 🎴 🀄 🕐 🕑 🕒 🕓 🇻🇳 🇺🇸 🇬🇧 🇯🇵 🇰🇷 🇨🇳 🇫🇷 🇩🇪 🇸🇬 🇹🇭 🇦🇺 🇨🇦 🇪🇺 🏳️‍🌈"
        ).split(" ")
    )
}
